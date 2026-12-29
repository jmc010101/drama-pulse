package com.kineticafeel.push

import org.json.JSONArray
import org.json.JSONObject

internal data class PushConfigBundle(
    val content: PushContentConfig,
    val policy: PushPolicyConfig,
    val global: PushGlobalPolicy,
)

internal data class PushContentConfig(
    val types: Map<String, PushContentType>,
)

/** 旧远端/缓存缺少新语言时使用包内文案；远端已有文案、类型、变体及推送策略保持优先。 */
internal fun PushContentConfig.withFallbackLocales(bundled: PushContentConfig): PushContentConfig = copy(
    types = types.mapValues { (typeId, type) ->
        type.copy(variants = type.variants.mapValues { (variant, locales) ->
            val fallback = bundled.types[typeId]?.variants?.get(variant).orEmpty()
            val configuredTags = locales.keys.map { it.lowercase(java.util.Locale.ROOT) }.toSet()
            fallback.filterKeys { it.lowercase(java.util.Locale.ROOT) !in configuredTags } + locales
        })
    },
)

internal data class PushContentType(
    val template: String,
    val icon: String,
    val variants: Map<String, Map<String, PushCopy>>,
)

internal data class PushCopy(
    val title: String,
    val body: String,
    val compactText: String,
    val cta: String,
    val compactCta: String,
) {
    fun interpolate(arguments: Map<String, String>): PushCopy = copy(
        title = title.interpolate(arguments),
        body = body.interpolate(arguments),
        compactText = compactText.interpolate(arguments),
        cta = cta.interpolate(arguments),
        compactCta = compactCta.interpolate(arguments),
    )
}

internal data class PushPolicyConfig(
    val flows: List<PushFlowPolicy>,
    val types: Map<String, PushTypePolicy>,
)

internal data class PushGlobalPolicy(
    val enabled: Boolean,
    val quietStartMinutes: Int,
    val quietEndMinutes: Int,
    val minPushGapMinutes: Long,
    val timer: PushTimerPolicy,
)

internal data class PushTimerPolicy(
    val enabled: Boolean,
    val serviceTimerIntervalMinutes: Long,
)

internal data class PushFlowPolicy(
    val id: String,
    val triggers: Set<PushTriggerSource>,
    val typeIds: List<String>,
    val maxPerTrigger: Int,
    val onlyIfNoPriorDelivery: Boolean = false,
)

internal data class PushTypePolicy(
    val id: String,
    val enabled: Boolean,
    val triggers: Set<PushTriggerSource>,
    val dailyLimit: Int,
    val slot: String,
    val destination: PushDestination,
    val rules: PushRuleValues,
    val variantIds: List<String>? = null,
)

internal fun PushTypePolicy.dailyQuotaReached(count: Int): Boolean = dailyLimit >= 0 && count >= dailyLimit

internal fun PushFlowPolicy.canRunAfter(displayedByFlow: Map<String, Int>): Boolean =
    !onlyIfNoPriorDelivery || displayedByFlow.values.none { it > 0 }

/** Attach separately managed copy; all delivery settings come from the shared push policy. */
internal fun PushConfigBundle.withMarketingContent(config: CashOutMarketingContent): PushConfigBundle {
    val typeId = PushTypeIds.CASH_OUT_MARKETING
    val typePolicy = policy.types[typeId] ?: return this
    val contentType = PushConfigParser.parseContent(config.contentJson).types.getValue(typeId)
    require(config.variantIds.isNotEmpty() && config.variantIds.distinct() == config.variantIds)
    require(config.variantIds.toSet() == contentType.variants.keys)
    return copy(
        content = content.copy(types = content.types + (typeId to contentType)),
        policy = policy.copy(
            types = policy.types + (typeId to typePolicy.copy(
                variantIds = config.variantIds,
            )),
        ),
    )
}

internal object PushConfigParser {
    private val allowedTemplates = setOf("reward_v1")
    private val allowedSlots = setOf(
        "check_in",
        "withdraw_sprint",
        "treasure_chest",
        "new_episodes",
        "retention",
        "cash_out_marketing",
    )

    fun parseBundle(contentJson: String, policyJson: String, global: PushGlobalPolicy): PushConfigBundle {
        val content = parseContent(contentJson)
        val policy = parsePolicy(policyJson)
        policy.types.keys.forEach { typeId ->
            // Marketing copy is loaded independently and joined before dispatch.
            require(typeId == PushTypeIds.CASH_OUT_MARKETING || content.types.containsKey(typeId)) {
                "Missing push content for enabled policy type '$typeId'"
            }
        }
        return PushConfigBundle(content, policy, global)
    }

    internal fun parseContent(raw: String): PushContentConfig {
        val root = JSONObject(raw)
        val typesJson = root.requireObject("types")
        val types = linkedMapOf<String, PushContentType>()
        for (typeId in typesJson.keys()) {
            require(typeId in PushTypeIds.supported) { "Unsupported push type '$typeId'" }
            val typeJson = typesJson.requireObject(typeId)
            val template = typeJson.optString("template")
            require(template in allowedTemplates) { "Unsupported notification template '$template'" }
            val icon = typeJson.optString("icon").trim().ifEmpty { "reminder" }
            val variantsJson = typeJson.requireObject("variants")
            val variants = linkedMapOf<String, Map<String, PushCopy>>()
            for (variant in variantsJson.keys()) {
                val localesJson = variantsJson.requireObject(variant)
                val locales = linkedMapOf<String, PushCopy>()
                for (locale in localesJson.keys()) {
                    val copyJson = localesJson.requireObject(locale)
                    val title = copyJson.optString("title")
                    val body = copyJson.optString("body")
                    require(title.isNotBlank() || body.isNotBlank()) {
                        "Push copy '$typeId/$variant/$locale' is empty"
                    }
                    val cta = copyJson.optString("cta", "View now")
                    locales[locale] = PushCopy(
                        title = title,
                        body = body,
                        compactText = copyJson.optString("compactText", body.ifBlank { title }),
                        cta = cta,
                        compactCta = copyJson.optString("compactCta", cta),
                    )
                }
                require(locales.isNotEmpty()) { "Push variant '$typeId/$variant' has no locale" }
                variants[variant] = locales
            }
            require(variants.containsKey("default") || variants.isNotEmpty()) {
                "Push type '$typeId' has no variants"
            }
            types[typeId] = PushContentType(template, icon, variants)
        }
        return PushContentConfig(types)
    }

    fun parseGlobal(raw: String): PushGlobalPolicy {
        val root = JSONObject(raw)
        val quiet = root.requireObject("quietHours")
        val timer = root.requireObject("timer")
        val interval = timer.getDouble("serviceTimerIntervalMinutes")
        require(interval.isFinite() && interval >= 15 && interval <= Int.MAX_VALUE && interval % 1.0 == 0.0) {
            "timer.serviceTimerIntervalMinutes must be a whole number of at least 15"
        }
        return PushGlobalPolicy(
            enabled = if (root.has("enabled")) root.getBoolean("enabled") else true,
            quietStartMinutes = parseClockMinutes(quiet.optString("start", "02:00")),
            quietEndMinutes = parseClockMinutes(quiet.optString("end", "08:00")),
            minPushGapMinutes = root.optLong("minPushGapMinutes", 5L).coerceIn(0L, 1_440L),
            timer = PushTimerPolicy(
                enabled = if (timer.has("enabled")) timer.getBoolean("enabled") else true,
                serviceTimerIntervalMinutes = interval.toLong(),
            ),
        )
    }

    private fun parsePolicy(raw: String): PushPolicyConfig {
        val root = JSONObject(raw)
        val typesJson = root.requireObject("types")
        val types = linkedMapOf<String, PushTypePolicy>()
        for (typeId in typesJson.keys()) {
            require(typeId in PushTypeIds.supported) { "Unsupported push policy type '$typeId'" }
            val json = typesJson.requireObject(typeId)
            val slot = json.optString("slot", typeId)
            require(slot in allowedSlots) { "Unsupported notification slot '$slot'" }
            val destination = PushDestination.fromWire(json.optString("destination"))
                ?: error("Unsupported push destination for '$typeId'")
            val marketing = typeId == PushTypeIds.CASH_OUT_MARKETING
            val dailyLimit = if (marketing) {
                val limit = if (json.has("dailyLimit")) json.getDouble("dailyLimit") else -1.0
                require(limit.isFinite() && limit >= -1 && limit <= Int.MAX_VALUE && limit % 1.0 == 0.0) {
                    "Invalid dailyLimit for '$typeId'"
                }
                require(slot == typeId && destination == PushDestination.HOME) {
                    "Marketing uses its own notification slot and opens home"
                }
                json.optJSONObject("rules")?.let { rules ->
                    if (rules.has("paidOnly")) rules.getBoolean("paidOnly")
                }
                limit.toInt()
            } else json.optInt("dailyLimit", 1).coerceIn(0, 10)
            types[typeId] = PushTypePolicy(
                id = typeId,
                enabled = json.optBoolean("enabled", true),
                triggers = parseTriggers(json.requireArray("triggers")),
                dailyLimit = dailyLimit,
                slot = slot,
                destination = destination,
                rules = PushRuleValues(json.optJSONObject("rules")?.toMap().orEmpty()),
            )
        }

        val flowsJson = root.requireObject("flows")
        val flowOrder = root.requireArray("flowOrder").orderedIds("flowOrder")
        require(flowOrder.toSet() == flowsJson.keys().asSequence().toSet()) {
            "flowOrder must list every configured flow exactly once"
        }
        val flows = flowOrder.map { flowId ->
            val json = flowsJson.requireObject(flowId)
            val typeIds = json.requireArray("priority").orderedIds("flows.$flowId.priority")
            require(typeIds.all { it in types }) {
                "Flow '$flowId' references an unknown push type"
            }
            PushFlowPolicy(
                id = flowId,
                triggers = parseTriggers(json.requireArray("triggers")),
                typeIds = typeIds,
                maxPerTrigger = json.optInt("maxPerTrigger", 1).coerceIn(1, 2),
                onlyIfNoPriorDelivery = if (json.has("onlyIfNoPriorDelivery")) {
                    json.getBoolean("onlyIfNoPriorDelivery")
                } else false,
            )
        }
        require(flows.isNotEmpty()) { "Push policy has no flows" }
        return PushPolicyConfig(flows, types)
    }

    private fun JSONArray.orderedIds(field: String): List<String> {
        val ids = (0 until length()).map { index ->
            val value = get(index)
            require(value is String && value.isNotBlank() && value == value.trim()) {
                "$field must contain non-empty string IDs"
            }
            value
        }
        require(ids.isNotEmpty() && ids.distinct().size == ids.size) {
            "$field must be non-empty and contain no duplicate IDs"
        }
        return ids
    }

    private fun parseTriggers(array: JSONArray): Set<PushTriggerSource> =
        array.toStringList().mapTo(linkedSetOf()) { PushTriggerSource.valueOf(it) }

    private fun parseClockMinutes(value: String): Int {
        val pieces = value.split(':')
        require(pieces.size == 2) { "Invalid quiet hour '$value'" }
        val hour = pieces[0].toInt()
        val minute = pieces[1].toInt()
        require(hour in 0..23 && minute in 0..59) { "Invalid quiet hour '$value'" }
        return hour * 60 + minute
    }

    private fun JSONObject.requireObject(key: String): JSONObject =
        optJSONObject(key) ?: error("Missing object '$key'")

    private fun JSONObject.requireArray(key: String): JSONArray =
        optJSONArray(key) ?: error("Missing array '$key'")

    private fun JSONArray.toStringList(): List<String> = buildList {
        for (index in 0 until length()) {
            optString(index).trim().takeIf { it.isNotEmpty() }?.let(::add)
        }
    }

    private fun JSONObject.toMap(): Map<String, Any?> = buildMap {
        for (key in keys()) {
            put(
                key,
                when (val value = opt(key)) {
                    is JSONObject -> value.toMap()
                    is JSONArray -> buildList {
                        for (index in 0 until value.length()) add(value.opt(index))
                    }
                    JSONObject.NULL -> null
                    else -> value
                }
            )
        }
    }

}

internal fun PushContentConfig.resolve(
    typeId: String,
    variant: String,
    localeTag: String,
    arguments: Map<String, String>,
): Pair<PushContentType, PushCopy>? {
    val type = types[typeId] ?: return null
    val preferredVariant = type.variants[variant]
    val defaultVariant = type.variants["default"] ?: type.variants.values.firstOrNull() ?: return null
    val copy = preferredVariant?.copyFor(localeTag)
        ?: preferredVariant?.get("en")
        ?: defaultVariant.copyFor(localeTag)
        ?: defaultVariant["en"]
        ?: defaultVariant.values.firstOrNull()
        ?: return null
    return type to copy.interpolate(arguments)
}

private fun Map<String, PushCopy>.copyFor(localeTag: String): PushCopy? {
    val normalizedTag = localeTag.replace('_', '-')
    val exact = entries.firstOrNull { (tag, _) -> tag.equals(normalizedTag, ignoreCase = true) }?.value
    if (exact != null) return exact
    // Hong Kong uses the shared Traditional Chinese copy, retaining its regional tracking tag.
    if (normalizedTag.equals("zh-HK", ignoreCase = true)) {
        entries.firstOrNull { (tag, _) -> tag.equals("zh-TW", ignoreCase = true) }?.value?.let { return it }
    }
    val primaryTag = normalizedTag.substringBefore('-')
    return entries.firstOrNull { (tag, _) -> tag.equals(primaryTag, ignoreCase = true) }?.value
}

private fun String.interpolate(arguments: Map<String, String>): String {
    var result = this
    arguments.forEach { (key, value) -> result = result.replace("{$key}", value) }
    return result
}
