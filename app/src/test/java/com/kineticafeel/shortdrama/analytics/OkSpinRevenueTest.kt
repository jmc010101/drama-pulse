package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.economy.OkSpinSession
import com.kineticafeel.shortdrama.data.economy.OkSpinTimer
import com.kineticafeel.shortdrama.ui.screens.tasks.OkSpinListLoad
import java.math.BigDecimal
import net.corekit.core.ads.RevenueAdData
import net.corekit.core.ads.RevenueAdManager
import net.corekit.core.ads.RevenueAdReporter
import net.corekit.core.report.ReportDataManager
import net.corekit.core.report.ReporterData
import net.corekit.metrics.revenue.attribution
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OkSpinRevenueTest {
    private val thinking = Recorder("ThinkingData")
    private val firebaseEvents = Recorder("Firebase")
    private val adjust = RevenueRecorder()
    private val firebase = RevenueRecorder()
    private val originalUrl = "https://example.org/play?gaid={gaid}&id={custom_user_id}&tag=a%2Bb"

    @Before fun register() {
        ReportDataManager.setReporters(listOf(thinking, firebaseEvents))
        RevenueAdManager.setReporters(listOf(adjust, firebase))
    }

    @After fun reset() {
        ReportDataManager.setReporters(emptyList())
        RevenueAdManager.clearReporters()
    }

    private fun report(usd: Double, url: String = originalUrl) {
        reportOkSpinRevenue("round-1", AppMarket.BRAZIL, "pt-BR", url, usd)
    }

    @Test fun firstVisibleListDispatchesOncePerSessionEvenIfWebViewIsRecreated() {
        val url = "https://example.org/list"
        for (id in listOf("first", "reopened")) {
            val session = OkSpinSession(
                id, url, AppMarket.BRAZIL, 30_000L, 5, 1_000L, BigDecimal("5"), "pt-BR", OkSpinTimer { 0L },
            ) { usd -> reportOkSpinRevenue(id, AppMarket.BRAZIL, "pt-BR", originalUrl, usd) }

            repeat(2) {
                val load = OkSpinListLoad(session::onListLoaded)
                load.start()
                load.onListVisible()
                load.onPageFinished(url, url)
            }
        }

        val sessions = listOf("first", "reopened")
        assertEquals(sessions, thinking.events.map { it.second["ad_session_id"] })
        assertEquals(sessions, adjust.fields.map { it?.get("ad_session_id") })
        assertEquals(sessions, firebase.fields.map { it?.get("ad_session_id") })
        assertTrue(firebaseEvents.events.isEmpty())
    }

    @Test fun bothRegisteredRevenueReportersReceiveOneSharedImpression() {
        report(0.005)
        val data = adjust.impressions.single()
        assertSame(data, firebase.impressions.single())
        assertEquals(0.005, data.revenue.value, 0.0)
        assertEquals("USD", data.revenue.currencyCode)
        assertEquals("H5ad_game", data.platform)
        assertEquals("H5ad_game", data.adRevenueNetwork)
        assertEquals("Fix", data.adFormat)
        assertEquals(originalUrl, data.adRevenueUnit)
        assertEquals(originalUrl, data.adRevenuePlacement)
        assertEquals("estimated", adjust.fields.single()?.get("revenue_type"))
        assertEquals("H5ad_game", firebase.fields.single()?.get("ad_platform"))
        assertEquals("round-1", firebase.fields.single()?.get("ad_session_id"))
        assertEquals("br", firebase.fields.single()?.get("app_market"))
        assertEquals("pt-BR", firebase.fields.single()?.get("app_language"))
        assertNull(data.attribution)
        // Firebase 原值、事件名和折扣全部由收益上报器处理。
        assertTrue(firebaseEvents.events.isEmpty())
    }

    @Test fun followingOrdinaryAdDoesNotInheritInteractiveFields() {
        report(0.005)
        val ordinary = adjust.impressions.single().copy(adRevenueNetwork = "AdMob", platform = "Admob")
        RevenueAdManager.reportAdRevenue(ordinary)

        assertSame(ordinary, firebase.impressions.last())
        assertNull(firebase.fields.last())
        assertNull(adjust.fields.last())
        assertEquals(1, thinking.events.size)
    }

    @Test fun onlyThinkingReceivesTheDirectImpressionWithSessionAttribution() {
        report(0.0072505)
        val (name, values) = thinking.events.single()
        assertEquals("ad_impression", name)
        assertEquals("H5ad_game", values["ad_platform"])
        assertEquals("H5ad_game", values["ad_source"])
        assertEquals("Fix", values["ad_format"])
        assertEquals(originalUrl, values["ad_unit_name"])
        assertEquals("tasks", values["position"])
        assertEquals("estimated", values["revenue_type"])
        assertEquals("round-1", values["ad_session_id"])
        assertEquals("round-1", values["session_id"])
        assertEquals("br", values["app_market"])
        assertEquals("pt-BR", values["app_language"])
        assertEquals("USD", values["currency"])
        assertEquals(0.0072505, values["value"])
        assertTrue(firebaseEvents.events.isEmpty())
    }

    @Test fun invalidRevenueOrMissingTemplateIsNeverDispatched() {
        for (usd in listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, -1.0, 0.0)) report(usd)
        report(0.005, url = "  ")
        assertTrue(thinking.events.isEmpty())
        assertTrue(firebaseEvents.events.isEmpty())
        assertTrue(firebase.impressions.isEmpty())
        assertTrue(adjust.impressions.isEmpty())
    }

    private class RevenueRecorder : RevenueAdReporter {
        val impressions = mutableListOf<RevenueAdData>()
        val fields = mutableListOf<Map<String, Any>?>()
        override fun reportAdRevenue(adRevenueData: RevenueAdData) {
            impressions += adRevenueData
            fields += adRevenueData.attribution
        }
    }

    private class Recorder(private val platform: String) : ReporterData {
        val events = mutableListOf<Pair<String, Map<String, Any>>>()
        override fun getName() = platform
        override fun reportData(eventName: String, data: Map<String, Any>) { events += eventName to data }
        override fun setCommonParams(params: Map<String, Any>) = Unit
        override fun setUserParams(params: Map<String, Any>) = Unit
    }
}
