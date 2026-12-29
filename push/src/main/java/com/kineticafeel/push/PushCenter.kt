package com.kineticafeel.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

object PushCenter {
    private val serviceTimerPolicy = MutableStateFlow<PushTimerPolicy?>(null)
    internal val residentTimerPolicy = serviceTimerPolicy.asStateFlow()

    @Volatile
    private var runtime: Runtime? = null

    @Synchronized
    fun install(
        context: Context,
        options: PushInstallOptions,
        candidateProvider: PushCandidateProvider,
        lifecycleListener: PushLifecycleListener,
        assetResolver: PushAssetResolver,
        badgeEligibilityProvider: PushBadgeEligibilityProvider = PushBadgeEligibilityProvider.NONE,
        remoteConfigProvider: PushRemoteConfigProvider? = null,
        reporter: PushReporter = PushReporter.NONE,
        cashOutMarketingDataProvider: CashOutMarketingDataProvider? = null,
    ) {
        if (runtime != null) return
        NotificationTracking.install(context, reporter)
        runtime = pushAttempt {
            Runtime(
                context = context.appContext(),
                options = options,
                candidateProvider = candidateProvider,
                lifecycleListener = lifecycleListener,
                assetResolver = assetResolver,
                badgeEligibilityProvider = badgeEligibilityProvider,
                remoteConfigProvider = remoteConfigProvider,
                reporter = reporter,
                cashOutMarketingDataProvider = cashOutMarketingDataProvider,
            )
        }.onFailure {
            PushDebugLogger(options.logTag).d("install_error", "error" to "${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
        runtime?.start()
    }

    /** The single public dispatch entry used by app-background, device-unlock and FCM adapters. */
    fun trigger(trigger: PushTrigger) {
        runtime?.enqueue(trigger)
    }

    /** Workers and service timers await the same dispatch path, retaining caller cancellation. */
    internal suspend fun triggerAndAwait(trigger: PushTrigger): PushDispatchResult? =
        runtime?.dispatchAndAwait(trigger)

    /** Dev-only FCM simulation. It shares the real FCM logging and synchronous dispatch path. */
    fun triggerFcmForTesting(externalEventId: String) {
        if (!PushDebugSettings.isEnabled()) return
        runtime?.handleFcmForTesting(externalEventId)
    }

    fun consumeOpenIntent(intent: Intent?): PushOpen? {
        if (intent == null) return null
        val pushId = intent.getStringExtra(PushNotificationRenderer.EXTRA_PUSH_ID)?.takeIf { it.isNotBlank() }
            ?: return null
        val typeId = intent.getStringExtra(PushNotificationRenderer.EXTRA_PUSH_TYPE).orEmpty()
        val destination = PushDestination.fromWire(
            intent.getStringExtra(PushNotificationRenderer.EXTRA_PUSH_DESTINATION)
        ) ?: return null
        val trigger = intent.getStringExtra(PushNotificationRenderer.EXTRA_PUSH_TRIGGER)
        val variant = intent.getStringExtra(PushNotificationRenderer.EXTRA_PUSH_VARIANT)
        val recallStage = intent.getStringExtra(PushNotificationRenderer.EXTRA_RECALL_STAGE)
        val pushLanguage = intent.getStringExtra(PushNotificationRenderer.EXTRA_PUSH_LANGUAGE)
        val notificationTag = intent.getStringExtra(PushNotificationRenderer.EXTRA_NOTIFICATION_TAG)
        val notificationId = intent.getIntExtra(PushNotificationRenderer.EXTRA_NOTIFICATION_ID, -1)
        if (!notificationTag.isNullOrBlank() && notificationId >= 0) {
            runtime?.cancelNotification(notificationTag, notificationId)
        }
        runtime?.reportOpen(
            pushId = pushId,
            typeId = typeId,
            destination = destination,
            trigger = trigger,
            variant = variant,
            recallStage = recallStage,
            pushLanguage = pushLanguage,
        )
        NotificationTracking.opened(intent, NotificationTrackingValues(
            type = if (trigger == PushTriggerSource.FCM.name) 3 else 1,
            priority = if (Build.VERSION.SDK_INT >= 33) "high" else "default",
            eventId = "reward_v1", title = "", text = "",
        ))
        intent.removeExtra(PushNotificationRenderer.EXTRA_PUSH_ID)
        intent.removeExtra(PushNotificationRenderer.EXTRA_PUSH_TYPE)
        intent.removeExtra(PushNotificationRenderer.EXTRA_PUSH_DESTINATION)
        intent.removeExtra(PushNotificationRenderer.EXTRA_PUSH_TRIGGER)
        intent.removeExtra(PushNotificationRenderer.EXTRA_PUSH_VARIANT)
        intent.removeExtra(PushNotificationRenderer.EXTRA_RECALL_STAGE)
        intent.removeExtra(PushNotificationRenderer.EXTRA_PUSH_LANGUAGE)
        intent.removeExtra(PushNotificationRenderer.EXTRA_NOTIFICATION_TAG)
        intent.removeExtra(PushNotificationRenderer.EXTRA_NOTIFICATION_ID)
        return PushOpen(pushId, typeId, destination)
    }

    internal fun configuredMinIntervalSeconds(): Long =
        runtime?.configuredMinIntervalSeconds() ?: DEFAULT_MIN_INTERVAL_SECONDS

    internal fun clearDeliveryRecords(): Boolean =
        runtime?.clearDeliveryRecords() ?: false

    internal fun onNewFcmToken(token: String) {
        runtime?.fcmClient?.onNewToken(token)
    }

    internal fun onFcmMessage(message: RemoteMessage) {
        runtime?.handleFcm(message)
    }

    @Suppress("UNUSED_PARAMETER")
    internal fun onNotificationDismissed(intent: Intent) = Unit

    private class Runtime(
        private val context: Context,
        options: PushInstallOptions,
        private val candidateProvider: PushCandidateProvider,
        private val lifecycleListener: PushLifecycleListener,
        assetResolver: PushAssetResolver,
        badgeEligibilityProvider: PushBadgeEligibilityProvider,
        private val remoteConfigProvider: PushRemoteConfigProvider?,
        private val reporter: PushReporter,
        cashOutMarketingDataProvider: CashOutMarketingDataProvider?,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val dispatchCoordinator = PushDispatchCoordinator(SystemClock::elapsedRealtime)
        private val ledger = PushLedger(context)
        private val configRepository = PushConfigRepository(context)
        private val renderer = PushNotificationRenderer(context, options, assetResolver)
        private val badgeController = PushBadgeController(context, badgeEligibilityProvider)
        private val logger = PushDebugLogger(options.logTag)
        private val cashOutMarketingConfig = CashOutMarketingConfigRepository(context, logger)
        private val cashOutMarketing = cashOutMarketingDataProvider?.let { CashOutMarketingPushController(context, it) }
        val fcmClient = FcmClient(context, options.fcmUpload, logger, reporter)

        @Volatile
        private var lifecycleReady = false

        @Volatile
        private var foreground = false

        @Volatile
        private var hasEnteredForeground = false

        private val processObserver = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                foreground = true
                hasEnteredForeground = true
                val badgeCleared = attempt("badge_clear") { badgeController.clearOnAppForeground() }.getOrDefault(false)
                logger.d("scene", "name" to "app_foreground")
                if (badgeCleared) logger.d("badge_cleared")
                attempt("foreground_callback") { lifecycleListener.onAppForegrounded(System.currentTimeMillis()) }
            }

            override fun onStop(owner: LifecycleOwner) {
                val now = System.currentTimeMillis()
                foreground = false
                logger.d("scene", "name" to "app_background")
                attempt("background_callback") { lifecycleListener.onAppBackgrounded(now) }
                enqueue(PushTrigger(PushTriggerSource.APP_BACKGROUND))
            }
        }

        private val unlockReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_USER_PRESENT) {
                    logger.d("scene", "name" to "device_unlock")
                    enqueue(PushTrigger(PushTriggerSource.DEVICE_UNLOCK))
                }
            }
        }

        fun start() {
            logger.d("install", "sdk" to Build.VERSION.SDK_INT)
            attempt("notification_channels") { renderer.createChannels() }
            if (attempt("lifecycle_observer") {
                ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
            }.isFailure) return // Without visibility tracking, fail closed instead of pushing in foreground.
            lifecycleReady = true
            attempt("unlock_receiver") {
                ContextCompat.registerReceiver(
                    context,
                    unlockReceiver,
                    IntentFilter(Intent.ACTION_USER_PRESENT),
                    ContextCompat.RECEIVER_EXPORTED,
                )
            }
            attempt("fcm_initialize") { fcmClient.initialize() }
            val initialGlobal = configRepository.snapshot().global
            updateServiceTimerPolicy(initialGlobal)
            updatePeriodicSchedule(initialGlobal)
            scope.launch {
                attempt("config_refresh") {
                    val before = configRepository.snapshot().global
                    configRepository.refreshRemote(remoteConfigProvider)
                    val after = configRepository.snapshot().global
                    updateServiceTimerPolicy(after)
                    if (before.enabled != after.enabled) updatePeriodicSchedule(after)
                }
            }
            scope.launch {
                attempt("marketing_config_refresh") { cashOutMarketingConfig.refreshRemote(remoteConfigProvider) }
            }
        }

        private inline fun <T> attempt(operation: String, block: () -> T): Result<T> =
            pushAttempt(block).onFailure {
                logger.d("runtime_error", "operation" to operation,
                    "error" to "${it.javaClass.simpleName}: ${it.message}")
            }

        private fun updateServiceTimerPolicy(global: PushGlobalPolicy) {
            serviceTimerPolicy.value = global.timer.copy(enabled = global.enabled && global.timer.enabled)
        }

        private fun updatePeriodicSchedule(global: PushGlobalPolicy) {
            runCatching { PushPeriodicScheduler.schedule(context, global) }
                .onSuccess {
                    logger.d("work_configured", "enabled" to global.enabled,
                        "interval_minutes" to PushPeriodicScheduler.INTERVAL_MINUTES)
                }
                .onFailure { logger.d("work_config_error", "error" to it.message) }
        }

        fun enqueue(trigger: PushTrigger) {
            val receivedAt = dispatchCoordinator.receivedAt()
            logTrigger(trigger)
            scope.launch { dispatch(trigger, receivedAt) }
        }

        suspend fun dispatchAndAwait(trigger: PushTrigger): PushDispatchResult {
            val receivedAt = dispatchCoordinator.receivedAt()
            logTrigger(trigger)
            return dispatch(trigger, receivedAt)
        }

        private fun logTrigger(trigger: PushTrigger) {
            logger.d(
                "trigger_received",
                "source" to trigger.source,
                "event_id" to trigger.externalEventId,
                "foreground" to foreground,
            )
        }

        fun configuredMinIntervalSeconds(): Long =
            configRepository.snapshot().global.minPushGapMinutes * 60L

        fun cancelNotification(notificationTag: String, notificationId: Int) {
            renderer.cancel(notificationTag, notificationId)
        }

        fun reportOpen(
            pushId: String,
            typeId: String,
            destination: PushDestination,
            trigger: String?,
            variant: String?,
            recallStage: String?,
            pushLanguage: String?,
        ) {
            report(
                PushReportEvents.CLICK,
                "push_id" to pushId,
                "push_type" to typeId,
                "trigger" to trigger,
                "copy_variant" to variant,
                "push_language" to pushLanguage,
                "recall_stage" to recallStage,
                "target_page" to destination.wire,
                "app_state" to appState(),
            )
        }

        fun clearDeliveryRecords(): Boolean = runBlocking(Dispatchers.IO) {
            dispatchCoordinator.withLock {
                val cleared = ledger.clearAll()
                if (cleared) dispatchCoordinator.clear()
                logger.d("delivery_records_cleared", "success" to cleared)
                cleared
            }
        }

        fun handleFcm(message: RemoteMessage) {
            handleFcmTrigger(
                messageId = message.messageId,
                recallStage = message.data[PushNotificationRenderer.TRACKING_RECALL_STAGE],
                priority = message.priority,
                originalPriority = message.originalPriority,
                entry = "remote",
                topic = message.from?.takeIf { it.startsWith("/topics/") }?.removePrefix("/topics/").orEmpty(),
            )
        }

        fun handleFcmForTesting(externalEventId: String) {
            val messageId = externalEventId.trim().takeIf { it.isNotEmpty() } ?: return
            handleFcmTrigger(
                messageId = messageId,
                recallStage = null,
                priority = RemoteMessage.PRIORITY_HIGH,
                originalPriority = RemoteMessage.PRIORITY_HIGH,
                entry = "dev_exact_alarm",
            )
        }

        private fun handleFcmTrigger(
            messageId: String?,
            recallStage: String?,
            priority: Int,
            originalPriority: Int,
            entry: String,
            topic: String = "",
        ) {
            logger.d(
                "fcm_received",
                "fcm_entry" to entry,
                "message_id" to messageId,
                "priority" to priority,
                "original_priority" to originalPriority,
            )
            NotificationTracking.report(NotificationTracking.PULL, mapOf("topic" to topic))
            report(
                PushReportEvents.FCM_RECEIVE,
                "message_id" to messageId,
                "recall_stage" to recallStage,
                "app_state" to appState(),
            )
            val trigger = PushTrigger(
                source = PushTriggerSource.FCM,
                externalEventId = messageId?.takeIf { it.isNotBlank() },
            )
            logger.d(
                "trigger_received",
                "source" to trigger.source,
                "event_id" to trigger.externalEventId,
                "foreground" to foreground,
            )
            // Firebase gives onMessageReceived only a short execution window. Complete local evaluation
            // and notification rendering before returning instead of detaching work from the service.
            val receivedAt = dispatchCoordinator.receivedAt()
            runBlocking(Dispatchers.IO) {
                dispatch(trigger, receivedAt)
            }
        }

        private suspend fun dispatch(trigger: PushTrigger, receivedAt: Long): PushDispatchResult = dispatchPushSafely(
            onFailure = { logger.d("dispatch_error", "source" to trigger.source,
                "error" to "${it.javaClass.simpleName}: ${it.message}") },
        ) { dispatchUnchecked(trigger, receivedAt) }

        private suspend fun dispatchUnchecked(trigger: PushTrigger, receivedAt: Long): PushDispatchResult = dispatchCoordinator.withLock {
            if (!lifecycleReady) return@withLock skipped("runtime_unavailable", trigger)
            // Let Activity visibility settle after unlock so an app revealed by the lock screen never alerts itself.
            if (trigger.source == PushTriggerSource.DEVICE_UNLOCK) delay(500L)
            if (foreground) {
                NotificationTracking.failed(trigger.notificationType, "foreground")
                return@withLock skipped("foreground", trigger)
            }
            if (!PushPermission.isGranted(context)) {
                reportIntercept(trigger, "permission_denied")
                NotificationTracking.permissionDenied(context, trigger.notificationType)
                return@withLock skipped("permission", trigger)
            }

            val baseBundle = configRepository.snapshot()
            val bundle = runCatching {
                if (cashOutMarketing != null) {
                    val marketing = cashOutMarketingConfig.snapshot()
                    if (marketing == null) {
                        logger.d("fallback_config_error", "error" to "cash_out_marketing config unavailable")
                        baseBundle
                    } else baseBundle.withMarketingContent(marketing)
                } else baseBundle
            }.getOrElse {
                logger.d("fallback_config_error", "error" to it.message)
                baseBundle
            }
            val policy = bundle.policy
            if (!bundle.global.enabled) {
                NotificationTracking.failed(trigger.notificationType, "disabled")
                return@withLock skipped("disabled", trigger)
            }
            // A service timer already queued during a config change must honor the latest switch.
            if (trigger.source == PushTriggerSource.SERVICE_TIMER && !bundle.global.timer.enabled) {
                return@withLock skipped("timer_disabled", trigger)
            }
            val badgeNumber = if (trigger.source == PushTriggerSource.FCM) {
                badgeController.numberForFcm()
            } else {
                null
            }
            val now = System.currentTimeMillis()
            if (isQuietHour(now, bundle.global)) {
                reportIntercept(trigger, "quiet_hours")
                NotificationTracking.failed(trigger.notificationType, "quiet_hours")
                return@withLock skipped("quiet_hours", trigger)
            }
            val configuredMinIntervalSeconds = bundle.global.minPushGapMinutes * 60L
            val debugMinIntervalSeconds = PushDebugSettings.minIntervalOverrideSeconds(context)
            val minIntervalSeconds = debugMinIntervalSeconds ?: configuredMinIntervalSeconds
            logger.d(
                "policy",
                "source" to trigger.source,
                "min_interval_seconds" to minIntervalSeconds,
                "configured_interval_seconds" to configuredMinIntervalSeconds,
                "debug_override" to (debugMinIntervalSeconds != null),
            )

            val eventId = trigger.externalEventId
            if (eventId != null) {
                if (ledger.hasExternalEvent(eventId)) return@withLock skipped("duplicate", trigger)
                ledger.markExternalEvent(eventId)
            }

            val displayed = mutableListOf<String>()
            val displayedByFlow = mutableMapOf<String, Int>()
            var cooldownReported = false
            var badgeRecorded = false
            policy.flows.forEach { flow ->
                if (foreground) return@forEach
                if (!flow.canRunAfter(displayedByFlow)) {
                    logger.d("flow_skip", "flow" to flow.id, "types" to flow.typeIds.joinToString(","),
                        "reason" to "prior_flow_already_sent")
                    return@forEach
                }
                if (trigger.source !in flow.triggers) {
                    logger.d(
                        "flow_skip",
                        "flow" to flow.id,
                        "types" to flow.typeIds.joinToString(","),
                        "source" to trigger.source,
                        "reason" to "trigger_not_allowed",
                    )
                    return@forEach
                }
                val cooldownRemaining = ledger.cooldownRemainingMillis(now, minIntervalSeconds)
                if (cooldownRemaining > 0L) {
                    if (!cooldownReported && displayed.isEmpty()) {
                        reportIntercept(trigger, "frequency_5m")
                        NotificationTracking.failed(trigger.notificationType, "frequency_5m")
                        cooldownReported = true
                    }
                    logger.d(
                        "flow_skip",
                        "flow" to flow.id,
                        "types" to flow.typeIds.joinToString(","),
                        "source" to trigger.source,
                        "reason" to "cooldown",
                        "remaining_seconds" to ((cooldownRemaining + 999L) / 1_000L),
                        "interval_seconds" to minIntervalSeconds,
                    )
                    return@forEach
                }

                var sentInFlow = 0
                for (typeId in flow.typeIds) {
                    if (sentInFlow >= flow.maxPerTrigger || foreground) break
                    val typePolicy = policy.types[typeId]
                    if (typePolicy == null) {
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "policy_missing")
                        continue
                    }
                    if (!typePolicy.enabled) {
                        NotificationTracking.failed(trigger.notificationType, "disabled")
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "disabled")
                        continue
                    }
                    if (trigger.source !in typePolicy.triggers) {
                        logger.d(
                            "type_skip",
                            "flow" to flow.id,
                            "type" to typeId,
                            "reason" to "trigger_not_allowed",
                        )
                        continue
                    }
                    if (typePolicy.dailyLimit == 0) {
                        NotificationTracking.failed(trigger.notificationType, "daily_disabled")
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "daily_disabled")
                        continue
                    }

                    if (dispatchCoordinator.isDuplicate(typeId, receivedAt)) {
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "concurrent_duplicate")
                        continue
                    }

                    val candidateResult = runCatching {
                        val request = PushEvaluationRequest(
                            trigger.source, now, typePolicy.rules,
                            typePolicy.variantIds ?: bundle.content.types[typeId]?.variants?.keys?.toList().orEmpty(),
                        )
                        if (typeId == PushTypeIds.CASH_OUT_MARKETING) {
                            cashOutMarketing?.evaluate(request) ?: PushCandidateResult.Ineligible("marketing_data_unavailable")
                        } else candidateProvider.evaluate(typeId, request)
                    }
                    candidateResult.exceptionOrNull()?.let {
                        if (it is CancellationException) throw it
                        logger.d(
                            "type_skip",
                            "flow" to flow.id,
                            "type" to typeId,
                            "reason" to "candidate_error",
                            "error" to it.message,
                        )
                    }
                    val evaluation = candidateResult.getOrNull() ?: continue
                    val candidate = when (evaluation) {
                        is PushCandidateResult.Eligible -> evaluation.candidate
                        is PushCandidateResult.Ineligible -> {
                            NotificationTracking.failed(trigger.notificationType, evaluation.reason)
                            logger.d(
                                "type_skip",
                                "flow" to flow.id,
                                "type" to typeId,
                                "reason" to evaluation.reason,
                            )
                            continue
                        }
                    }

                    val quotaKey = candidate.quotaKey ?: typeId
                    val pushId = UUID.randomUUID().toString()
                    val dailyCount = ledger.dailyCount(quotaKey, now)
                    if (typePolicy.dailyQuotaReached(dailyCount)) {
                        NotificationTracking.failed(trigger.notificationType, "daily_limit")
                        reportIntercept(
                            trigger = trigger,
                            reason = "daily_limit",
                            pushId = pushId,
                            typeId = typeId,
                            candidate = candidate,
                            destination = typePolicy.destination,
                        )
                        logger.d(
                            "type_skip",
                            "flow" to flow.id,
                            "type" to typeId,
                            "reason" to "daily_limit",
                            "daily_count" to dailyCount,
                            "daily_limit" to typePolicy.dailyLimit,
                            "quota_key" to quotaKey,
                        )
                        continue
                    }
                    if (candidate.onceKey?.let(ledger::hasSeenOnce) == true) {
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "stage_already_sent")
                        continue
                    }
                    val resolved = bundle.content.resolve(
                        typeId = typeId,
                        variant = candidate.variant,
                        localeTag = candidate.localeTag,
                        arguments = candidate.arguments,
                    )
                    if (resolved == null) {
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "content_missing")
                        continue
                    }
                    if (foreground) {
                        NotificationTracking.failed(trigger.notificationType, "foreground_changed")
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "foreground_changed")
                        break
                    }

                    if (PushPermission.channelStatus(context) == PushChannelStatus.DISABLED) {
                        NotificationTracking.failed(trigger.notificationType, "channel_disabled")
                        reportIntercept(
                            trigger = trigger,
                            reason = "channel_disabled",
                            pushId = pushId,
                            typeId = typeId,
                            candidate = candidate,
                            destination = typePolicy.destination,
                        )
                        logger.d(
                            "type_skip",
                            "flow" to flow.id,
                            "type" to typeId,
                            "reason" to "channel_disabled",
                        )
                        continue
                    }
                    // Service shutdown cancels a tick even if business evaluation swallowed cancellation.
                    currentCoroutineContext().ensureActive()
                    val notificationTracking = NotificationTrackingValues(
                        type = trigger.notificationType,
                        priority = if (Build.VERSION.SDK_INT >= 33) "high" else "default",
                        eventId = resolved.first.template,
                        title = resolved.second.title,
                        text = resolved.second.body,
                    )
                    val shownNotification = renderer.show(
                        pushId = pushId,
                        typeId = typeId,
                        slot = typePolicy.slot,
                        destination = typePolicy.destination,
                        triggerSource = trigger.source,
                        variant = candidate.variant,
                        trackingValues = candidate.trackingValues + (PushNotificationRenderer.TRACKING_PUSH_LANGUAGE to candidate.localeTag),
                        contentType = resolved.first,
                        copy = resolved.second,
                        badgeNumber = badgeNumber,
                        notificationTracking = notificationTracking,
                    )
                    if (shownNotification == null) {
                        if (!PushPermission.isGranted(context)) {
                            reportIntercept(
                                trigger = trigger,
                                reason = "permission_denied",
                                pushId = pushId,
                                typeId = typeId,
                                candidate = candidate,
                                destination = typePolicy.destination,
                            )
                            NotificationTracking.permissionDenied(context, trigger.notificationType)
                        }
                        logger.d("type_skip", "flow" to flow.id, "type" to typeId, "reason" to "display_failed")
                        continue
                    }
                    // The app can enter the foreground between the last state check and notify().
                    // Cancel immediately instead of leaving a foreground notification or badge.
                    if (foreground) {
                        renderer.cancel(shownNotification.tag, shownNotification.id)
                        badgeController.onNotificationShown(shownNotification, badgeNumber = null)
                        NotificationTracking.failed(trigger.notificationType, "foreground_changed")
                        logger.d(
                            "type_skip",
                            "flow" to flow.id,
                            "type" to typeId,
                            "reason" to "foreground_changed_after_display",
                        )
                        break
                    }
                    badgeController.onNotificationShown(shownNotification, badgeNumber)
                    // Close the remaining window where onStart may have cleared before the badge
                    // tracking record was committed.
                    if (foreground) {
                        renderer.cancel(shownNotification.tag, shownNotification.id)
                        badgeController.onNotificationShown(shownNotification, badgeNumber = null)
                        NotificationTracking.failed(trigger.notificationType, "foreground_changed")
                        logger.d(
                            "type_skip",
                            "flow" to flow.id,
                            "type" to typeId,
                            "reason" to "foreground_changed_after_tracking",
                        )
                        break
                    }
                    logger.d(
                        "type_eligible",
                        "source" to trigger.source,
                        "flow" to flow.id,
                        "type" to typeId,
                        "variant" to candidate.variant,
                        "daily_count" to dailyCount,
                        "daily_limit" to typePolicy.dailyLimit,
                    )
                    dispatchCoordinator.recordShown(typeId)
                    ledger.recordShown(quotaKey, candidate.onceKey, now)
                    runCatching {
                        if (typeId == PushTypeIds.CASH_OUT_MARKETING) cashOutMarketing?.onShown(candidate)
                    }.onFailure {
                        logger.d("delivery_callback_error", "type" to typeId, "error" to it.message)
                    }
                    if (badgeNumber != null && !badgeRecorded) {
                        badgeRecorded = true
                        logger.d(
                            "badge_set",
                            "badge_number" to badgeNumber,
                        )
                    }
                    displayed += typeId
                    sentInFlow++
                    logger.d(
                        "display",
                        "push_id" to pushId,
                        "flow" to flow.id,
                        "type" to typeId,
                        "variant" to candidate.variant,
                        "slot" to typePolicy.slot,
                        "source" to trigger.source,
                        "body" to resolved.second.body,
                        "locale" to candidate.localeTag,
                        "destination" to typePolicy.destination.wire,
                    )
                    NotificationTracking.shown(notificationTracking)
                    report(
                        PushReportEvents.SEND,
                        "push_id" to pushId,
                        "push_type" to typeId,
                        "trigger" to trigger.source,
                        "copy_variant" to candidate.variant,
                        "push_language" to candidate.localeTag,
                        "recall_stage" to candidate.trackingValues[PushNotificationRenderer.TRACKING_RECALL_STAGE],
                        "target_page" to typePolicy.destination.wire,
                    )
                }
                logger.d(
                    "flow_complete",
                    "flow" to flow.id,
                    "source" to trigger.source,
                    "displayed_count" to sentInFlow,
                )
                displayedByFlow[flow.id] = sentInFlow
            }
            logger.d(
                "trigger_complete",
                "source" to trigger.source,
                "displayed_types" to displayed.joinToString(",").ifEmpty { "none" },
                "reason" to if (displayed.isEmpty()) when {
                    foreground -> "foreground_changed"
                    cooldownReported -> "cooldown"
                    else -> "no_eligible_push"
                } else null,
            )
            PushDispatchResult(displayedTypes = displayed)
        }

        private fun skipped(reason: String, trigger: PushTrigger): PushDispatchResult {
            logger.d("trigger_skip", "source" to trigger.source, "reason" to reason)
            return PushDispatchResult(skippedReason = reason)
        }

        private fun reportIntercept(
            trigger: PushTrigger,
            reason: String,
            flowId: String? = null,
            pushId: String? = null,
            typeId: String? = null,
            candidate: PushCandidate? = null,
            destination: PushDestination? = null,
        ) {
            report(
                PushReportEvents.INTERCEPT,
                "push_id" to pushId,
                "push_type" to typeId,
                "trigger" to trigger.source,
                "copy_variant" to candidate?.variant,
                "push_language" to candidate?.localeTag,
                "recall_stage" to candidate?.trackingValues?.get(
                    PushNotificationRenderer.TRACKING_RECALL_STAGE
                ),
                "target_page" to destination?.wire,
                "intercept_reason" to reason,
                "flow" to flowId,
            )
        }

        private fun report(eventName: String, vararg values: Pair<String, Any?>) {
            val nonNullValues = linkedMapOf<String, Any>()
            values.forEach { (key, value) ->
                if (value != null) nonNullValues[key] = value
            }
            runCatching { reporter.report(eventName, nonNullValues) }
        }

        private fun appState(): String = resolvePushAppState(
            foreground = foreground,
            hasEnteredForeground = hasEnteredForeground,
        )

        private fun isQuietHour(nowMillis: Long, policy: PushGlobalPolicy): Boolean {
            val time = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalTime()
            val minutes = time.hour * 60 + time.minute
            val start = policy.quietStartMinutes
            val end = policy.quietEndMinutes
            if (start == end) return false
            return if (start < end) minutes in start until end else minutes >= start || minutes < end
        }
    }

    private const val DEFAULT_MIN_INTERVAL_SECONDS = 300L
}

internal fun resolvePushAppState(foreground: Boolean, hasEnteredForeground: Boolean): String = when {
    foreground -> "foreground"
    hasEnteredForeground -> "background"
    else -> "killed"
}
