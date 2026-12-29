package com.kineticafeel.shortdrama.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.kineticafeel.shortdrama.MainActivity
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.ui.navigation.DramaListKind
import net.corekit.core.controller.ChannelUserController

object LauncherShortcuts {
    private const val ACTION_OPEN_DRAMA_LIST = "com.kineticafeel.shortdrama.action.OPEN_DRAMA_LIST"
    private const val ACTION_OPEN_UNINSTALL = "com.kineticafeel.shortdrama.action.OPEN_UNINSTALL"
    private const val ACTION_PLAY_EPISODE = "com.kineticafeel.shortdrama.action.PLAY_EPISODE"
    private const val EXTRA_DRAMA_LIST_KIND = "com.kineticafeel.shortdrama.extra.DRAMA_LIST_KIND"
    private const val EXTRA_DRAMA_ID = "com.kineticafeel.shortdrama.extra.DRAMA_ID"
    private const val EXTRA_EPISODE = "com.kineticafeel.shortdrama.extra.EPISODE"
    private const val EXTRA_PLAY_SOURCE = "com.kineticafeel.shortdrama.extra.PLAY_SOURCE"

    private const val ID_UNINSTALL = "uninstall_retention"
    private const val ID_HISTORY = "drama_list_history"
    private const val ID_LIKES = "drama_list_likes"
    private const val ID_FAVORITES = "drama_list_favorites"

    private val dramaListSpecs = listOf(
        ShortcutSpec(ID_HISTORY, DramaListKind.History, R.string.shortcut_history, R.drawable.ic_shortcut_history, rank = 1),
        ShortcutSpec(ID_LIKES, DramaListKind.Likes, R.string.shortcut_likes, R.drawable.ic_shortcut_likes, rank = 2),
        ShortcutSpec(ID_FAVORITES, DramaListKind.Favorites, R.string.shortcut_favorites, R.drawable.ic_shortcut_favorites, rank = 3),
    )

    fun publish(context: Context) {
        val shortcutManager = context.getSystemService(ShortcutManager::class.java) ?: return
        val shortcuts = buildList {
            if (DramaContentChannelController.currentChannel() == ChannelUserController.UserChannelType.PAID) {
                add(
                    ShortcutInfo.Builder(context, ID_UNINSTALL)
                        .setShortLabel(context.getString(R.string.shortcut_uninstall))
                        .setLongLabel(context.getString(R.string.shortcut_uninstall))
                        .setIcon(Icon.createWithResource(context, R.drawable.ic_shortcut_uninstall))
                        .setIntent(createUninstallLaunchIntent(context))
                        .setRank(0)
                        .build()
                )
            }
            addAll(
                dramaListSpecs.map { spec ->
                    ShortcutInfo.Builder(context, spec.id)
                        .setShortLabel(context.getString(spec.labelRes))
                        .setLongLabel(context.getString(spec.labelRes))
                        .setIcon(Icon.createWithResource(context, spec.iconRes))
                        .setIntent(createIntent(context, spec.kind))
                        .setRank(spec.rank)
                        .build()
                }
            )
        }
        runCatching {
            shortcutManager.setDynamicShortcuts(shortcuts)
        }
    }

    fun readDramaListKind(intent: Intent?): DramaListKind? {
        if (intent?.action != ACTION_OPEN_DRAMA_LIST) return null
        return intent.getStringExtra(EXTRA_DRAMA_LIST_KIND)
            ?.let { name -> runCatching { DramaListKind.valueOf(name) }.getOrNull() }
    }

    fun launchSource(intent: Intent?): String {
        if (intent?.action == Intent.ACTION_VIEW) return ReelPerksAnalytics.LaunchSource.DEEPLINK
        if (intent?.action == ACTION_OPEN_UNINSTALL) {
            return ReelPerksAnalytics.LaunchSource.UNINSTALL
        }
        return when (readDramaListKind(intent)) {
            DramaListKind.History -> ReelPerksAnalytics.LaunchSource.SHORTCUT_HISTORY
            DramaListKind.Favorites -> ReelPerksAnalytics.LaunchSource.SHORTCUT_FAVORITES
            DramaListKind.Likes -> ReelPerksAnalytics.LaunchSource.SHORTCUT_LIKES
            null -> ReelPerksAnalytics.LaunchSource.ICON
        }
    }

    fun isUninstallLaunch(intent: Intent?): Boolean = intent?.action == ACTION_OPEN_UNINSTALL

    fun clearUninstallLaunch(intent: Intent?) {
        if (isUninstallLaunch(intent)) {
            intent?.action = null
        }
    }

    fun shouldReportAppLaunch(intent: Intent?): Boolean = when (intent?.action) {
        Intent.ACTION_MAIN,
        Intent.ACTION_VIEW,
        ACTION_OPEN_DRAMA_LIST,
        ACTION_OPEN_UNINSTALL -> true

        else -> false
    }

    fun clearDramaListKind(intent: Intent?) {
        intent?.removeExtra(EXTRA_DRAMA_LIST_KIND)
    }

    fun createPlaybackIntent(
        context: Context, dramaId: String, episode: Int,
        source: String = ReelPerksAnalytics.PlaySource.UNINSTALL,
    ): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_PLAY_EPISODE)
            .putExtra(EXTRA_DRAMA_ID, dramaId)
            .putExtra(EXTRA_EPISODE, episode.coerceAtLeast(1))
            .putExtra(EXTRA_PLAY_SOURCE, source)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun readPlaybackLaunchRequest(intent: Intent?): PlaybackLaunchRequest? {
        if (intent?.action != ACTION_PLAY_EPISODE) return null
        return PlaybackLaunchRequest.fromExtras(
            intent.getStringExtra(EXTRA_DRAMA_ID), intent.getIntExtra(EXTRA_EPISODE, 1),
            intent.getStringExtra(EXTRA_PLAY_SOURCE),
        )
    }

    fun clearPlaybackLaunchRequest(intent: Intent?) {
        intent?.removeExtra(EXTRA_DRAMA_ID)
        intent?.removeExtra(EXTRA_EPISODE)
        intent?.removeExtra(EXTRA_PLAY_SOURCE)
    }

    private fun createIntent(context: Context, kind: DramaListKind): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_DRAMA_LIST)
            .putExtra(EXTRA_DRAMA_LIST_KIND, kind.name)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun createUninstallLaunchIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_UNINSTALL)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private data class ShortcutSpec(
        val id: String,
        val kind: DramaListKind,
        @StringRes val labelRes: Int,
        @DrawableRes val iconRes: Int,
        val rank: Int,
    )
}

data class PlaybackLaunchRequest(
    val dramaId: String,
    val episode: Int,
    val source: String = ReelPerksAnalytics.PlaySource.UNINSTALL,
) {
    companion object {
        /** Preserve old uninstall intents while accepting the new reminder entry explicitly. */
        internal fun fromExtras(dramaId: String?, episode: Int, source: String?): PlaybackLaunchRequest? {
            if (dramaId.isNullOrBlank()) return null
            val resolvedSource = when (source) {
                ReelPerksAnalytics.PlaySource.FLOATING_REMINDER -> source
                else -> ReelPerksAnalytics.PlaySource.UNINSTALL
            }
            return PlaybackLaunchRequest(dramaId, episode.coerceAtLeast(1), resolvedSource)
        }
    }
}
