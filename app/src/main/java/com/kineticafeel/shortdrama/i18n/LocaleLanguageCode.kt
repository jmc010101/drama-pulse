package com.kineticafeel.shortdrama.i18n

import java.util.Locale

/** Normalize both sides of language comparisons: older Android returns in/iw for id/he. */
internal val Locale.appLanguageCode: String
    get() = when (language) {
        "in" -> "id"
        "iw" -> "he"
        "tl" -> "fil"
        else -> language
    }
