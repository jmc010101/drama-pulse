package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.analytics.EmailVerificationEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EmailVerificationControllerTest {
    @Test
    fun analyticsTracksSendResendAndVerificationWithoutDuplicateExposureOrCancelAfterSuccess() = runTest {
        val events = mutableListOf<EmailVerificationEvent>()
        val controller = EmailVerificationController(
            { EmailCodeSendResponse(0, null, 200, 0) },
            { email, _ -> EmailCodeVerifyResponse(0, null, email) }, { 100 }, events::add,
        )
        controller.show(); controller.show()
        controller.editEmail("private@example.com")
        controller.send(); controller.send()
        controller.editCode("123456")
        assertNotNull(controller.verify())
        controller.dismiss()
        assertEquals(listOf("show:shown", "send:start", "send:success", "resend:start", "resend:success",
            "verify:start", "verify:success"), events.map { "${it.action}:${it.result}" })
        assertTrue(events.none { it.values().toString().contains("private@example.com") || it.values().toString().contains("123456") })
    }

    @Test
    fun failedVerificationReportsOnlyErrorCodeAndDismissalIsOnce() = runTest {
        val events = mutableListOf<EmailVerificationEvent>()
        val controller = EmailVerificationController(
            { EmailCodeSendResponse(0, null, 200, 0) },
            { _, _ -> throw PayoutServiceException(200, 117, "private@example.com 123456", "private@example.com 123456") },
            { 100 }, events::add,
        )
        controller.show(); controller.editEmail("private@example.com"); controller.send()
        controller.editCode("123456"); assertNull(controller.verify())
        assertEquals(EmailVerificationEvent("verify", "fail", "code", "payout_result_117"), events.last())
        controller.dismiss(); controller.dismiss()
        assertEquals(1, events.count { it.action == "cancel" })
        assertEquals("code", events.last().stage)
        assertTrue(events.none { it.values().toString().contains("private@example.com") || it.values().toString().contains("123456") })
    }

    @Test
    fun blockedRequestsAreNotReportedAndCancellationIsNotFailure() = runTest {
        val events = mutableListOf<EmailVerificationEvent>()
        val pending = CompletableDeferred<EmailCodeSendResponse>()
        val controller = EmailVerificationController({ pending.await() },
            { email, _ -> EmailCodeVerifyResponse(0, null, email) }, { 100 }, events::add)
        controller.send(); controller.verify()
        assertTrue(events.isEmpty())
        controller.editEmail("a@b.com")
        val job = launch { controller.send() }
        testScheduler.runCurrent()
        controller.send()
        job.cancel(); job.join()
        assertEquals(listOf("start", "cancelled"), events.map { it.result })
    }

    @Test
    fun analyticsFailureDoesNotBreakEmailVerification() = runTest {
        val controller = EmailVerificationController(
            { EmailCodeSendResponse(0, null, 200, 0) },
            { email, _ -> EmailCodeVerifyResponse(0, null, email) }, { 100 },
            { throw IllegalStateException("Analytics unavailable") },
        )
        controller.show(); controller.editEmail("a@b.com"); controller.send(); controller.editCode("123")
        assertTrue(controller.verify()!!.emailVerified)
    }

    @Test
    fun verifiedEmailPersistsWithoutReusingLegacyPayPal() = runTest {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("method", "paypal").putString("cpf", "old@example.com")
            .putString("key_value", "old@example.com").apply()
        val store = PaymentAccountStore(prefs)
        assertEquals(WithdrawPaymentMethod.PAYPAL, store.account.value!!.method)
        assertFalse(store.account.value!!.emailVerified)
        val controller = EmailVerificationController(
            { EmailCodeSendResponse(0, null, 200, 120) },
            { email, code -> assertEquals("123456", code); EmailCodeVerifyResponse(0, null, email) },
            { 100 },
        )
        controller.editEmail(" user@example.com ")
        controller.send()
        assertEquals(WithdrawPaymentMethod.PAYPAL, store.account.value!!.method)
        controller.editCode("123456")
        store.bind(requireNotNull(controller.verify()))
        val saved = PaymentAccountStore(prefs).account.value!!
        assertEquals("user@example.com", saved.keyValue)
        assertEquals(WithdrawPaymentMethod.TREMENDOUS, saved.method)
        assertTrue(saved.emailVerified)
    }

    @Test
    fun changingVerifiedEmailKeepsSavedAccountUntilNewEmailPassesVerification() = runTest {
        val prefs = FakeSharedPreferences()
        val store = PaymentAccountStore(prefs)
        val original = PaymentAccount("old@example.com", PixKeyType.EMAIL, "old@example.com", "",
            WithdrawPaymentMethod.TREMENDOUS, emailVerified = true)
        store.bind(original)
        val controller = EmailVerificationController(
            { email ->
                assertEquals("new@example.com", email)
                EmailCodeSendResponse(0, null, 200, 120)
            },
            { email, code ->
                if (code != "123456") throw PayoutServiceException(200, 117, null, "Invalid code")
                EmailCodeVerifyResponse(0, null, email)
            }, { 100 },
        )
        controller.editEmail(store.account.value!!.keyValue)
        controller.show()
        assertFalse(controller.canVerify())
        controller.editEmail(" new@example.com ")
        controller.send()
        assertEquals(original, store.account.value)
        controller.editCode("wrong")
        controller.verify()?.let(store::bind)
        assertEquals(original, PaymentAccountStore(prefs).account.value)
        controller.editCode("123456")
        store.bind(requireNotNull(controller.verify()))
        assertEquals("new@example.com", store.account.value!!.keyValue)
        val saved = PaymentAccountStore(prefs).account.value!!
        assertEquals("new@example.com", saved.keyValue)
        assertEquals("new@example.com", saved.cpf)
        assertTrue(saved.emailVerified)
        assertEquals(WithdrawPaymentMethod.TREMENDOUS, saved.method)
    }

    @Test
    fun cancellingEmailChangeKeepsOriginalVerifiedAccount() = runTest {
        val prefs = FakeSharedPreferences()
        val store = PaymentAccountStore(prefs)
        val original = PaymentAccount("old@example.com", PixKeyType.EMAIL, "old@example.com", "",
            WithdrawPaymentMethod.TREMENDOUS, emailVerified = true)
        store.bind(original)
        val controller = EmailVerificationController(
            { EmailCodeSendResponse(0, null, 200, 120) },
            { _, _ -> error("Cancellation must not verify the new email") }, { 100 },
        )
        controller.editEmail(original.keyValue)
        controller.show()
        controller.editEmail("new@example.com")
        controller.send()
        controller.dismiss()
        assertEquals(original, store.account.value)
        assertEquals(original, PaymentAccountStore(prefs).account.value)
    }

    @Test
    fun cannotPersistUnverifiedAccount() {
        val store = PaymentAccountStore(FakeSharedPreferences())
        assertThrows(IllegalArgumentException::class.java) {
            store.bind(PaymentAccount("a@b.com", PixKeyType.EMAIL, "a@b.com", "", WithdrawPaymentMethod.TREMENDOUS))
        }
        assertNull(store.account.value)
    }

    @Test
    fun cooldownExpiryAndEmailChangesPreventStaleCodeVerification() = runTest {
        var now = 100L
        var sends = 0
        val controller = EmailVerificationController(
            { sends++; EmailCodeSendResponse(0, null, 200, 120) },
            { email, _ -> EmailCodeVerifyResponse(0, null, email) }, { now },
        )
        controller.editEmail("bad")
        controller.send()
        assertEquals(0, sends)
        controller.editEmail("a@b.com")
        controller.send()
        controller.send()
        assertEquals(1, sends)
        controller.editCode("123456")
        assertTrue(controller.canVerify())
        now = 200
        assertFalse(controller.canVerify())
        assertNull(controller.verify())
        assertTrue(controller.canSend())
        controller.editEmail("new@b.com")
        assertNull(controller.sentEmail)
        assertEquals("", controller.code)
        assertFalse(controller.canVerify())
    }

    @Test
    fun failedVerificationDoesNotCreateAnAccountAndAllowsRetry() = runTest {
        var fail = true
        val controller = EmailVerificationController(
            { EmailCodeSendResponse(0, null, 200, 120) },
            { email, _ ->
                if (fail) throw PayoutServiceException(200, 117, null, "Invalid code")
                EmailCodeVerifyResponse(0, null, email)
            }, { 100 },
        )
        controller.editEmail("a@b.com"); controller.send(); controller.editCode("123")
        assertNull(controller.verify())
        assertNotNull(controller.error)
        assertFalse(controller.busy)
        fail = false
        assertTrue(controller.verify()!!.emailVerified)
    }

    @Test
    fun duplicateRequestsAreBlockedAndInputCannotChangeDuringRequest() = runTest {
        val pending = CompletableDeferred<EmailCodeSendResponse>()
        var sends = 0
        val controller = EmailVerificationController(
            { sends++; pending.await() },
            { email, _ -> EmailCodeVerifyResponse(0, null, email) }, { 100 },
        )
        controller.editEmail("a@b.com")
        val job = launch { controller.send() }
        testScheduler.runCurrent()
        controller.editEmail("c@d.com")
        controller.send()
        assertEquals(1, sends)
        assertEquals("a@b.com", controller.email)
        pending.complete(EmailCodeSendResponse(0, null, 200, 120))
        job.join()
        assertEquals("a@b.com", controller.sentEmail)
    }

    @Test
    fun cancellationPropagatesWithoutCreatingAccount() = runTest {
        val controller = EmailVerificationController(
            { EmailCodeSendResponse(0, null, 200, 120) },
            { _, _ -> throw CancellationException() }, { 100 },
        )
        controller.editEmail("a@b.com"); controller.send(); controller.editCode("123")
        try { controller.verify(); fail("Expected cancellation") } catch (_: CancellationException) { }
        assertFalse(controller.busy)
        assertNull(controller.error)
    }
}
