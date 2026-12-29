package com.kineticafeel.shortdrama.ad

import android.app.Activity
import android.view.View
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdLoadingGuardTest {
    private val host = Activity()
    private val posted = ArrayDeque<Runnable>()
    // 模拟 WindowManager 对已挂载 View 的持有。
    private var attached: View? = null
    private var showing = false
    private var dismissals = 0
    private val guard = AdLoadingGuard(isShowing = { showing }, hide = ::hide)

    private fun hide() {
        dismissals++
        showing = false
        attached?.let(guard::onDestroy)
        attached = null
    }

    private fun attachDialog(activity: Activity = host) = object : View(activity) {
        override fun post(action: Runnable): Boolean = posted.add(action)
    }.also {
        attached = it
        guard.onViewCreated(it, activity)
    }

    private fun drainQueue() {
        while (posted.isNotEmpty()) posted.removeFirst().run()
    }

    @Test
    fun unrelatedPopupAlreadyShowingAtRequestStartIsLeftAlone() = runTest {
        showing = true
        attachDialog()
        guard.show<Unit>(host, "test") { throw CancellationException() }
        drainQueue()
        assertTrue(showing)
    }

    @Test
    fun sdkFollowUpInDifferentActivityIsNotDismissed() = runTest {
        guard.show(host, "test") {
            showing = true
            attachDialog(Activity())
        }
        drainQueue()
        assertTrue(showing)
    }

    @Test
    fun cancellationBeforeAttachmentClosesLatePopupAndStopsOldTransition() = runTest {
        var advanced = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            guard.show<Unit>(host, "test") {
                showing = true // XPopup 已提交 show，但尚未执行 onViewCreated。
                awaitCancellation()
            }
            advanced = true
        }
        job.cancelAndJoin()
        drainQueue()
        assertEquals(0, dismissals)
        attachDialog()
        drainQueue()
        assertEquals(1, dismissals)
        assertFalse(advanced)
    }

    @Test
    fun cancellationDuringBiddingClosesAttachedPopup() = runTest {
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            guard.show<Unit>(host, "test") {
                showing = true
                attachDialog()
                awaitCancellation()
            }
        }
        job.cancelAndJoin()
        drainQueue()
        assertFalse(showing)
    }

    @Test
    fun sdkFailureOrInternalCancellationAllowsPlaybackToContinue() = runTest {
        for (failure in listOf(IllegalStateException(), CancellationException())) {
            assertNull(guard.show<Unit>(host, "test") {
                showing = true
                attachDialog()
                throw failure
            })
            drainQueue()
            assertFalse(showing)
        }
    }

    @Test
    fun overlappingRequestProtectsSharedDialogUntilLastRequestEnds() = runTest {
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            guard.show<Unit>(host, "test") {
                showing = true
                attachDialog()
                awaitCancellation()
            }
        }
        val result = guard.show(host, "test") {
            job.cancelAndJoin()
            drainQueue()
            assertTrue(showing)
            "success"
        }
        drainQueue()
        assertEquals("success", result)
        assertEquals(1, dismissals)
    }

    @Test
    fun staleCleanupCannotDismissReplacementOrAnAlreadyClosedWindow() = runTest {
        lateinit var old: View
        guard.show<Unit>(host, "test") {
            showing = true
            old = attachDialog()
            throw CancellationException()
        }
        guard.show(host, "test") {
            attachDialog()
            guard.onDestroy(old)
            drainQueue()
            assertTrue(showing)
            showing = false // SDK 正常关闭。
        }
        drainQueue()
        assertEquals(0, dismissals)
    }
}
