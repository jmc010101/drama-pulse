package com.kineticafeel.shortdrama.i18n

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** New UI copy must ship in every selectable language, including copy stored outside Android XML. */
class LocalizationCoverageTest {
    private val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
        .first { File(it, "app/src/main/res/values").isDirectory }
    private val placeholders = Regex("%(?:\\d+\\$)?[-+0-9.]*[sdf]|\\{[^{}]+}")
    private fun tokens(value: String) = placeholders.findAll(value).map { it.value }.groupingBy { it }.eachCount()
    private fun qualifier(language: AppLanguage): String = when (language.contentTag) {
        "en" -> "values"
        "id" -> "values-in"
        "he" -> "values-iw"
        else -> "values-${language.contentTag.replace("-", "-r")}"
    }
    private fun strings(folder: File): Map<String, String> = buildMap {
        folder.listFiles { f -> f.extension == "xml" }.orEmpty().forEach { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as Element
                val name = node.getAttribute("name")
                if (node.getAttribute("translatable") == "false" || name == "app_name") continue
                assertFalse("Duplicate $name in $folder", containsKey(name))
                put(name, node.textContent)
            }
        }
    }

    @Test fun everySelectableLanguageHasCompleteUiStringsAndMatchingPlaceholders() {
        for (module in listOf("app", "push")) {
            val base = strings(File(root, "$module/src/main/res/values"))
            for (language in AppLanguage.entries) {
                val localized = strings(File(root, "$module/src/main/res/${qualifier(language)}"))
                assertTrue("$module ${language.tag} missing ${base.keys - localized.keys}", localized.keys.containsAll(base.keys))
                for ((name, source) in base) {
                    val target = localized.getValue(name)
                    assertTrue("Empty ${language.tag}/$name", target.isNotBlank())
                    assertEquals("${language.tag}/$name placeholders", tokens(source), tokens(target))
                }
            }
        }
    }

    @Test fun languageKeyedAssetsCoverEverySelectableLanguage() {
        val paths = listOf(
            "app/src/main/assets/app/splash_taglines_config.json",
            "app/src/main/assets/reward/daily_tasks_config.json",
            "app/src/main/assets/payout/payout_error_messages.json",
            "app/src/main/assets/reward/withdraw_proofs_config.json",
            "push/src/main/assets/push/push_content.json",
        )
        fun compare(source: Any, target: Any, path: String) {
            when (source) {
                is String -> {
                    assertTrue("$path empty", target is String && target.isNotBlank())
                    assertEquals("$path placeholders", tokens(source), tokens(target.toString()))
                }
                is JSONObject -> source.keys().forEach { key -> compare(source.get(key), (target as JSONObject).get(key), "$path/$key") }
                is JSONArray -> for (i in 0 until source.length()) compare(source.get(i), (target as JSONArray).get(i), "$path/$i")
            }
        }
        fun visit(value: Any, path: String) {
            when (value) {
                is JSONObject -> if (value.has("en")) {
                    for (language in AppLanguage.entries) {
                        assertTrue("$path missing ${language.tag}", value.has(language.contentTag))
                        compare(value.get("en"), value.get(language.contentTag), "$path/${language.tag}")
                    }
                } else value.keys().forEach { visit(value.get(it), "$path/$it") }
                is JSONArray -> for (i in 0 until value.length()) visit(value.get(i), "$path/$i")
            }
        }
        paths.forEach { visit(org.json.JSONTokener(File(root, it).readText()).nextValue(), it) }
    }

    @Test fun deviceLanguageAliasesAndPortugueseVariantsResolveCorrectly() {
        mapOf("es-MX" to AppLanguage.SPANISH_MX, "fil-PH" to AppLanguage.FILIPINO,
            "tl-PH" to AppLanguage.FILIPINO, "pt-BR" to AppLanguage.PORTUGUESE_BR,
            "pt-PT" to AppLanguage.PORTUGUESE_PT, "he-IL" to AppLanguage.HEBREW,
            "ar-SA" to AppLanguage.ARABIC_SA, "id-ID" to AppLanguage.INDONESIAN,
            "en-GB" to AppLanguage.ENGLISH_GB, "zh-HK" to AppLanguage.TRADITIONAL_CHINESE_HK,
        ).forEach { (tag, language) -> assertEquals(tag, language, AppLanguage.fromDeviceLocale(Locale.forLanguageTag(tag))) }
    }
}
