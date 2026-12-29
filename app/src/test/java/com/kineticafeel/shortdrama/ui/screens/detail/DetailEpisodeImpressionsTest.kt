package com.kineticafeel.shortdrama.ui.screens.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class DetailEpisodeImpressionsTest {
    private val seen = mutableSetOf<String>()
    private val positions = mutableListOf<Int>()

    private fun select(index: Int, total: Int) {
        reportDetailEpisodeImpressions(detailEpisodeRange(index, total), seen) { positions.add(it) }
    }

    @Test fun openingInMiddleReportsWholeGroupAndRevisitingDoesNotRepeat() {
        select(1, 65)
        assertEquals((31..60).toList(), positions)
        select(2, 65)
        select(1, 65)
        assertEquals((31..65).toList(), positions)
    }

    @Test fun refreshingShortCachedGroupOnlyReportsNewEpisodes() {
        select(0, 6)
        select(0, 35)
        assertEquals((1..30).toList(), positions)
    }
}
