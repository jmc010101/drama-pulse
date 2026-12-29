package com.kineticafeel.shortdrama.ui.components

fun formatEpisodeNumber(number: Int): String = number.toString().padStart(2, '0')

fun formatEpisodeRange(start: Int, end: Int): String =
    "${formatEpisodeNumber(start)}-${formatEpisodeNumber(end)}"
