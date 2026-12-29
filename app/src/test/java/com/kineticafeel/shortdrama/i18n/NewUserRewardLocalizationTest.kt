package com.kineticafeel.shortdrama.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Figma 新人奖励弹窗的所有可见文案与关闭按钮无障碍文案。 */
class NewUserRewardLocalizationTest {
    private val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
        .first { File(it, "app/src/main/res/values").isDirectory }
    private val required = setOf(
        "new_user_reward_title",
        "new_user_reward_cash_out_at",
        "new_user_reward_vip_line",
        "new_user_reward_episode_hint",
        "new_user_reward_claim",
        "cd_close",
    )
    private val placeholders = Regex("%(?:\\d+\\$)?[-+0-9.]*[sdf]")

    private fun qualifier(language: AppLanguage): String = when (language.contentTag) {
        "en" -> "values"
        "id" -> "values-in"
        "he" -> "values-iw"
        else -> "values-${language.contentTag.replace("-", "-r")}"
    }

    private fun strings(folder: File): Map<String, String> = buildMap {
        folder.listFiles { file -> file.extension == "xml" }.orEmpty().forEach { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(file).getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as Element
                put(node.getAttribute("name"), node.textContent)
            }
        }
    }

    @Test fun rewardDialogCopyIsCompleteForEverySelectableLanguage() {
        val base = strings(File(root, "app/src/main/res/values"))
        for (language in AppLanguage.entries) {
            val localized = strings(File(root, "app/src/main/res/${qualifier(language)}"))
            assertTrue(
                "${language.tag} missing ${required - localized.keys}",
                localized.keys.containsAll(required),
            )
            for (name in required) {
                val source = base.getValue(name)
                val target = localized.getValue(name)
                assertFalse("Empty ${language.tag}/$name", target.isBlank())
                assertEquals(
                    "${language.tag}/$name placeholders",
                    placeholders.findAll(source).map { it.value }.sorted().toList(),
                    placeholders.findAll(target).map { it.value }.sorted().toList(),
                )
            }
        }
    }
}
