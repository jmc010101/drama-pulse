package com.kineticafeel.shortdrama.ui.components

import com.remax.ads.AdConfig
import com.remax.ads.AdFormat
import com.remax.ads.AdUnit
import com.remax.ads.BannerCollapsible
import com.remax.ads.BannerSize
import com.remax.ads.Limit
import com.remax.ads.Placement
import com.remax.ads.Platform
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 业务默认位不请求横幅，横幅的尺寸和展开方向必须与容器选择一致。 */
class AdBarFormatTest {
    @Test
    fun `native and standard never request adaptive inventory`() {
        assertNull(AdBarFormat.NATIVE.bannerSize(360))
        assertEquals(BannerSize.Standard, AdBarFormat.STANDARD.bannerSize(360))
    }

    @Test
    fun `adaptive and collapsible sizes use the available width`() {
        assertEquals(BannerSize.Adaptive(336), AdBarFormat.ADAPTIVE.bannerSize(336))
        assertEquals(BannerSize.Adaptive(336, BannerCollapsible.TOP), AdBarFormat.COLLAPSIBLE_TOP.bannerSize(336))
        assertEquals(BannerSize.Adaptive(640, BannerCollapsible.BOTTOM), AdBarFormat.COLLAPSIBLE_BOTTOM.bannerSize(640))
    }

    @Test
    fun `narrow or unmeasured containers cannot request unsupported sizes`() {
        assertFalse(AdBarFormat.STANDARD.fits(319))
        assertTrue(AdBarFormat.STANDARD.fits(320))
        for (format in AdBarFormat.entries) {
            assertFalse(format.fits(0))
            assertFalse(format.fits(-1))
            if (format != AdBarFormat.STANDARD) assertTrue(format.fits(319))
        }
    }

    @Test
    fun `disabled sources are removed but normal frequency changes keep mounted ads`() {
        for (format in listOf(AdFormat.NATIVE, AdFormat.BANNER)) {
            val google = AdUnit(Platform.ADMOB, format, "google")
            val topon = AdUnit(Platform.TOPON, format, "topon")
            val units = listOf(google, topon)
            val active = AdConfig(totals = mapOf(format to Limit(shows = 1, intervalSeconds = 90)))
            val partial = active.copy(limits = mapOf(Placement(Platform.ADMOB, format) to Limit(clicks = 0)))
            val disabled = active.copy(totals = mapOf(format to Limit(shows = 0)))
            assertEquals(units.toSet(), active.adBarUnits(format, units.reversed()))
            assertEquals(setOf(topon), partial.adBarUnits(format, units))
            assertTrue(disabled.adBarUnits(format, units).isEmpty())
            assertTrue(active.adBarUnits(format, emptyList()).isEmpty())
        }
    }

    @Test
    fun `stopped home bid cannot show alongside a new foreground request`() = runTest {
        val refresh = AdBarRefresh(refreshOnForeground = true, intervalMs = 0)
        var submitted = 0
        fun start() = launch {
            refresh.whileStarted(canRefresh = { true }) {
                delay(100)
                submitted++
            }
        }
        val first = start()
        delay(50)
        first.cancelAndJoin()
        start().join()
        assertEquals(1, submitted)
        start().join()
        assertEquals(2, submitted)
    }

    @Test
    fun `player retries interrupted first load then respects caps and skips overlapping refreshes`() = runTest {
        val refresh = AdBarRefresh(refreshOnForeground = false, intervalMs = 30_000)
        var allowed = true
        var attempts = 0
        fun start() = launch {
            refresh.whileStarted(canRefresh = { allowed }) {
                attempts++
                delay(40_000)
            }
        }
        val first = start()
        delay(100)
        first.cancelAndJoin()
        val retry = start()
        delay(40_001)
        assertEquals(2, attempts)
        retry.cancelAndJoin()
        allowed = false
        val resumed = start()
        delay(30_001)
        assertEquals(2, attempts)
        allowed = true
        delay(30_000)
        assertEquals(3, attempts)
        resumed.cancelAndJoin()
    }
}
