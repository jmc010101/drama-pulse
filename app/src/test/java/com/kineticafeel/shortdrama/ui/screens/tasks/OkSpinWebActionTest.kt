package com.kineticafeel.shortdrama.ui.screens.tasks

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OkSpinWebActionTest {
    private var impressions = 0
    private val load = OkSpinListLoad { impressions++ }
    private val listUrl = "https://example.org/list"

    @Test
    fun visibleListReportsBeforeAnImmediateGameLaunchAndNotAgainOnReturn() {
        load.start()
        load.onListVisible()
        assertEquals(1, impressions)

        load.cancel()
        load.onPageFinished(listUrl, listUrl)
        load.onListVisible()
        assertEquals(1, impressions)
    }

    @Test
    fun repeatedVisibleAndFinishedCallbacksReportOnce() {
        load.start()
        load.onListVisible()
        load.onListVisible()
        load.onPageFinished(listUrl, "$listUrl#/home")
        load.onPageFinished(listUrl, listUrl)
        assertEquals(1, impressions)
    }

    @Test
    fun onlyTheCurrentListDocumentCanFinishTheLoadAfterRedirects() {
        val redirected = "https://cdn.example.org/games"
        load.start()

        load.onPageFinished(listUrl, redirected)
        load.onPageFinished(redirected, null)
        load.onPageFinished("about:blank", "about:blank")
        assertEquals(0, impressions)
        load.onPageFinished(redirected, redirected)
        assertEquals(1, impressions)
        load.onPageFinished(redirected, redirected)
        load.onListVisible()
        assertEquals(1, impressions)
    }

    @Test
    fun failedListDoesNotCountEvenWhenWebViewFinishesButRetryCanSucceed() {
        load.start()
        load.cancel()
        load.onListVisible()
        load.onPageFinished(listUrl, listUrl)
        assertEquals(0, impressions)

        load.start()
        load.onListVisible()
        assertEquals(1, impressions)
        load.onPageFinished(listUrl, listUrl)
        assertEquals(1, impressions)
    }

    @Test
    fun openingALandingPageCancelsTheListLoadAndHistoryDoesNotRestartIt() {
        val landing = "https://example.org/play"
        load.start()
        load.cancel()
        load.onPageFinished(landing, landing)
        load.onListVisible()
        load.onPageFinished(listUrl, listUrl)
        assertEquals(0, impressions)
    }

    @Test
    fun listCanRedirectToAValidHttpsPageOnAnyDomain() {
        assertTrue("https://s.gamifyspace.com/list".toHttpUrl().isOkSpinListUrl())
        assertTrue("https://cdn.gamifyspace.com/list".toHttpUrl().isOkSpinListUrl())
        assertTrue("https://other.example/list".toHttpUrl().isOkSpinListUrl())
        assertTrue("https://other.example:8443/list".toHttpUrl().isOkSpinListUrl())
        assertFalse("http://cdn.gamifyspace.com/list".toHttpUrl().isOkSpinListUrl())
        assertFalse("https://user@cdn.gamifyspace.com/list".toHttpUrl().isOkSpinListUrl())
    }

    @Test
    fun browserDecodesTheLandingUrlOnceAndPreservesItsQuery() {
        val action = parseOkSpinWebAction(
            "native://browser?url=https%3A%2F%2Fgame.example%2Fplay%3Fx%3Da%252Bb%26y%3D2%23level",
        ) as OkSpinWebAction.OpenLanding

        assertEquals("https://game.example/play?x=a%2Bb&y=2#level", action.url.toString())
    }

    @Test
    fun browserAcceptsAnUnescapedHttpLandingAddress() {
        val action = parseOkSpinWebAction("native://browser?url=http://game.example/play?level=2")
            as OkSpinWebAction.OpenLanding

        assertEquals("http://game.example/play?level=2", action.url.toString())
    }

    @Test
    fun browserRejectsMissingOrUnsupportedLandingUrls() {
        for (link in listOf(
            "native://browser",
            "native://browser?url=",
            "native://browser?url=https%3A%2F%2F",
            "native://browser?url=https%3Agame.example",
            "native://browser?url=https%3A%2F%2Fgame.example&url=https%3A%2F%2Fother.example",
            "native://browser?url=https%3A%2F%2Fuser%40game.example",
            "native://browser?url=javascript%3Avoid%280%29",
            "native://browser?url=intent%3A%2F%2Fgame.example",
            "native://browser?url=%ZZ",
        )) {
            assertEquals(link, OkSpinWebAction.InvalidLink, parseOkSpinWebAction(link))
        }
    }

    @Test
    fun onlyTheNativeCloseCommandClosesTheCurrentPage() {
        assertEquals(OkSpinWebAction.Close, parseOkSpinWebAction("native://close"))
        assertNull(parseOkSpinWebAction("native://close.example"))
        assertNull(parseOkSpinWebAction("https://close"))
    }

    @Test
    fun landingHistoryReturnsToThePageOpenWhenTheAdWasSelected() {
        val list = OkSpinListHistoryEntry(index = 1, url = "https://cdn.gamify.example/list")

        assertEquals(-1, list.backOffset(currentIndex = 2, savedIndexUrl = list.url))
        assertEquals(-2, list.backOffset(currentIndex = 3, savedIndexUrl = list.url))
    }

    @Test
    fun returningBeforeTheLandingCommitsOrAfterHistoryChangesRequiresReloadingTheList() {
        val list = OkSpinListHistoryEntry(index = 1, url = "https://cdn.gamify.example/list")

        assertNull(list.backOffset(currentIndex = 1, savedIndexUrl = list.url))
        assertNull(list.backOffset(currentIndex = 3, savedIndexUrl = "https://game.example/play"))
        assertNull(list.backOffset(currentIndex = 0, savedIndexUrl = null))
    }
}
