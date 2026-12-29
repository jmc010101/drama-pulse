package com.kineticafeel.shortdrama.config

import java.io.File
import com.kineticafeel.shortdrama.i18n.AppLanguage
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CashOutMarketingLanguageCoverageTest {
    @Test fun everyAppContentLanguageHasCompleteCopyWithMatchingAmounts() {
        val file = listOf(File("../push/src/main/assets/push/cash_out_marketing_content.json"),
            File("push/src/main/assets/push/cash_out_marketing_content.json")).first { it.isFile }
        val root = JSONObject(file.readText())
        val languages = AppLanguage.entries.map { it.contentTag }.toSet()
        assertEquals(32, languages.size)
        val messages = root.getJSONArray("messages")
        for (index in 0 until messages.length()) {
            val message = messages.getJSONObject(index)
            val locales = message.getJSONObject("locales")
            assertEquals(message.getString("id"), languages, locales.keys().asSequence().toSet())
            val english = locales.getJSONObject("en").getString("body")
            fun amounts(text: String) = Regex("\\{[^}]+}").findAll(text).map { it.value }.sorted().toList()
            for (language in languages) {
                val copy = locales.getJSONObject(language)
                for (field in listOf("title", "body", "cta", "compactCta")) {
                    assertTrue("$index/$language/$field", copy.getString(field).isNotBlank())
                }
                assertEquals("$index/$language", amounts(english), amounts(copy.getString("body")))
                if (language != "en") assertNotEquals(english, copy.getString("body"))
            }
        }
    }

}
