package com.kineticafeel.shortdrama.ui.components

import com.kineticafeel.shortdrama.ui.theme.SunsetAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightedDramaTitleTest {
    @Test fun highlightsEveryMatchWithoutChangingTitleCase() {
        val title = "Fate of the Alfa Family"
        val result = highlightedDramaTitle(title, "Fa")

        assertEquals(title, result.text)
        assertEquals(listOf("Fa", "fa", "Fa"), result.spanStyles.map {
            title.substring(it.start, it.end)
        })
        assertTrue(result.spanStyles.all { it.item.color == SunsetAccent })
    }

    @Test fun treatsSpecialCharactersLiterallyAndPreservesOffsetsAfterEmoji() {
        val result = highlightedDramaTitle("🎬 A+B A+B", "a+b")
        assertEquals(listOf(3, 7), result.spanStyles.map { it.start })
        assertEquals(listOf(6, 10), result.spanStyles.map { it.end })
    }

    @Test fun blankOrMissingQueryLeavesTitleUnstyled() {
        for (query in listOf("", " ", "Moon")) {
            val result = highlightedDramaTitle("The Sun", query)
            assertEquals("The Sun", result.text)
            assertTrue(result.spanStyles.isEmpty())
        }
    }
}
