package com.kineticafeel.shortdrama.ui.screens.withdraw

import java.text.Normalizer

private val IndonesiaWalletNumber = Regex("08[0-9]{7,12}")
private val IndonesiaPayeeName = Regex("(?:\\p{L}\\p{M}*|[ .’'\\-])+")
private val NameLetter = Regex("\\p{L}")
private val RepeatedSpaces = Regex(" +")

internal fun normalizeIndonesiaWalletNumber(value: String): String = value.replace(" ", "")

internal fun isValidIndonesiaWalletNumber(value: String): Boolean =
    IndonesiaWalletNumber.matches(normalizeIndonesiaWalletNumber(value))

internal fun isValidIndonesiaPayeeName(value: String): Boolean {
    val name = Normalizer.normalize(value.trim(), Normalizer.Form.NFC)
    return name.codePointCount(0, name.length) in 3..100 &&
        NameLetter.containsMatchIn(name) && IndonesiaPayeeName.matches(name)
}

internal fun matchesIndonesiaWalletDetails(
    number: String,
    fullName: String,
    originalNumber: String,
    originalFullName: String,
): Boolean = normalizeIndonesiaWalletNumber(number) == normalizeIndonesiaWalletNumber(originalNumber) &&
    comparablePayeeName(fullName) == comparablePayeeName(originalFullName)

private fun comparablePayeeName(value: String): String =
    Normalizer.normalize(value.trim(), Normalizer.Form.NFC).replace(RepeatedSpaces, " ").lowercase()
