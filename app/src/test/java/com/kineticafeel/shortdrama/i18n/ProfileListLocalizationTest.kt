package com.kineticafeel.shortdrama.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

class ProfileListLocalizationTest {
    private val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
        .first { File(it, "app/src/main/res/values").isDirectory }

    private fun strings(qualifier: String): Map<String, String> = buildMap {
        File(root, "app/src/main/res/$qualifier").listFiles { file -> file.extension == "xml" }
            .orEmpty().forEach { file ->
                val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(file).getElementsByTagName("string")
                for (index in 0 until nodes.length) {
                    val node = nodes.item(index) as Element
                    put(node.getAttribute("name"), node.textContent)
                }
            }
    }

    @Test fun emptyListCopyCoversEverySelectableLanguage() {
        val required = setOf("profile_history", "profile_likes", "profile_saved", "search_empty", "cd_back")
        for (language in AppLanguage.entries) {
            val qualifier = when (language.contentTag) {
                "en" -> "values"
                "id" -> "values-in"
                "he" -> "values-iw"
                else -> "values-${language.contentTag.replace("-", "-r")}"
            }
            val localized = strings(qualifier)
            required.forEach { key ->
                assertTrue("${language.tag}/$key missing or blank", !localized[key].isNullOrBlank())
            }
        }
        assertEquals("No videos yet", strings("values")["search_empty"])
        assertEquals("Saved", strings("values")["profile_saved"])
    }
}
