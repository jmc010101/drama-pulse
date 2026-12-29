package com.kineticafeel.shortdrama.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.kineticafeel.shortdrama.data.CaptionTrack
import com.kineticafeel.shortdrama.data.Episode
import java.util.Locale

internal fun Episode.toMediaItem(
    dramaId: String,
    appLanguageTag: String,
    loadSubtitle: Boolean,
): MediaItem {
    val subtitleConfiguration = if (loadSubtitle) {
        captions
            .selectCaption(appLanguageTag)
            ?.toSubtitleConfiguration()
    } else {
        null
    }

    return MediaItem.Builder()
        .setMediaId(playbackMediaId(dramaId))
        .setUri(videoUrl)
        .setSubtitleConfigurations(
            if (subtitleConfiguration == null) emptyList() else listOf(subtitleConfiguration)
        )
        .build()
}

/** 在复用同一资源地址的剧集之间也能区分播放和片尾回调。 */
internal fun Episode.playbackMediaId(dramaId: String): String = "$dramaId:$index"

private fun Map<String, CaptionTrack>.selectCaption(appLanguageTag: String): SelectedCaption? {
    if (isEmpty()) return null
    val requested = appLanguageTag.normalizedLanguageTag()
    return findCaptionByTag(requested)
        ?: findCaptionByPrimaryLanguage(requested)
        ?: findCaptionByTag(EnglishLanguageTag)
        ?: findCaptionByPrimaryLanguage(EnglishLanguageTag)
}

private fun Map<String, CaptionTrack>.findCaptionByTag(languageTag: String): SelectedCaption? =
    entries.firstNotNullOfOrNull { (tag, caption) ->
        if (caption.url.isBlank() || tag.normalizedLanguageTag() != languageTag) {
            null
        } else {
            SelectedCaption(languageTag = tag, caption = caption)
        }
    }

private fun Map<String, CaptionTrack>.findCaptionByPrimaryLanguage(languageTag: String): SelectedCaption? {
    val primaryLanguage = languageTag.primaryLanguage()
    if (primaryLanguage.isBlank()) return null
    return entries.firstNotNullOfOrNull { (tag, caption) ->
        if (caption.url.isBlank() || tag.normalizedLanguageTag().primaryLanguage() != primaryLanguage) {
            null
        } else {
            SelectedCaption(languageTag = tag, caption = caption)
        }
    }
}

private fun SelectedCaption.toSubtitleConfiguration(): MediaItem.SubtitleConfiguration? {
    val mimeType = caption.subtitleMimeType() ?: return null
    return MediaItem.SubtitleConfiguration.Builder(Uri.parse(caption.url))
        .setMimeType(mimeType)
        .setLanguage(languageTag.trim())
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
}

private fun CaptionTrack.subtitleMimeType(): String? {
    val normalizedFormat = format.trim().lowercase(Locale.US)
    return when (normalizedFormat) {
        "vtt", "webvtt", MimeTypes.TEXT_VTT -> MimeTypes.TEXT_VTT
        "srt", "subrip", MimeTypes.APPLICATION_SUBRIP -> MimeTypes.APPLICATION_SUBRIP
        "ttml", "dfxp", MimeTypes.APPLICATION_TTML -> MimeTypes.APPLICATION_TTML
        else -> when (url.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.US)) {
            "vtt" -> MimeTypes.TEXT_VTT
            "srt" -> MimeTypes.APPLICATION_SUBRIP
            "ttml", "dfxp", "xml" -> MimeTypes.APPLICATION_TTML
            else -> null
        }
    }
}

private fun String.normalizedLanguageTag(): String =
    trim().replace('_', '-').lowercase(Locale.US)

private fun String.primaryLanguage(): String =
    substringBefore('-')

private data class SelectedCaption(
    val languageTag: String,
    val caption: CaptionTrack,
)

private const val EnglishLanguageTag = "en"
