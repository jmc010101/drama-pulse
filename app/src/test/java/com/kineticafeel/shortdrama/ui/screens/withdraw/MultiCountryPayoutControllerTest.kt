package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RealPayoutRoute
import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MultiCountryPayoutControllerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun defaultMarketNeverCallsPayoutService() = runTest {
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.PROD),
            { com.kineticafeel.shortdrama.config.AppMarket.DEFAULT })
        gateway.ensureLoggedIn()
        assertTrue(gateway.records().isEmpty())
        assertNull(gateway.check("123"))
        for (method in listOf(WithdrawPaymentMethod.PAYPAL, WithdrawPaymentMethod.TREMENDOUS)) {
            try {
                gateway.submit(0, PaymentAccount("a@b.com", PixKeyType.EMAIL, "a@b.com", "", method, emailVerified = true))
                org.junit.Assert.fail("Default market must not submit a payout")
            } catch (_: IllegalArgumentException) { }
        }
        try {
            gateway.sendEmailCode("a@b.com")
            org.junit.Assert.fail("Default market must not send email codes")
        } catch (_: IllegalArgumentException) { }
        try {
            gateway.verifyEmailCode("a@b.com", "123456")
            org.junit.Assert.fail("Default market must not verify email codes")
        } catch (_: IllegalArgumentException) { }
        controller(PayoutEnvironment.PROD).reportEvent(PayoutEventType.AD_COMPLETE, 0.1, languageTag = "zh-CN")
        assertEquals(0, server.requestCount)
    }

    @Test
    fun chineseDefaultMarketSkipsLoginAndReportsEvenWithBrazilianDeviceCountry() = runTest {
        val service = controller(PayoutEnvironment.PROD, languageProvider = { AppLanguage.SIMPLIFIED_CHINESE })
        val gateway = WithdrawPayoutController(service, { AppMarket.DEFAULT })

        assertEquals("BRA", testDeviceContext().country)
        gateway.ensureLoggedIn()
        gateway.ensureLoggedIn()
        assertTrue(gateway.records().isEmpty())
        assertNull(gateway.check("123"))
        service.reportEvent(PayoutEventType.AD_COMPLETE, 0.1)
        service.reportEvent(PayoutEventType.CONTENT_COMPLETE)

        assertEquals(0, server.requestCount)
    }

    @Test
    fun localMarketSkipsAllPayoutServiceEndpoints() = runTest {
        val service = controller(PayoutEnvironment.PROD, languageProvider = { AppLanguage.JAPANESE })
        val market = AppMarket("jp", "JPY", "ja-JP", 153.41, null)
        val gateway = WithdrawPayoutController(service, { market })

        gateway.ensureLoggedIn()
        gateway.ensureLoggedIn()
        assertTrue(gateway.records().isEmpty())
        assertNull(gateway.check("123"))
        gateway.reportEvent(PayoutEventType.AD_COMPLETE, 0.1, "native")
        gateway.reportEvent(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        try {
            gateway.submit(0, PaymentAccount("a@b.com", PixKeyType.EMAIL, "a@b.com", "", WithdrawPaymentMethod.PAYPAL))
            org.junit.Assert.fail("Local market must not submit a payout")
        } catch (_: IllegalArgumentException) { }
        try {
            gateway.sendEmailCode("a@b.com")
            org.junit.Assert.fail("Local market must not send email codes")
        } catch (_: IllegalArgumentException) { }
        try {
            gateway.verifyEmailCode("a@b.com", "123456")
            org.junit.Assert.fail("Local market must not verify email codes")
        } catch (_: IllegalArgumentException) { }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun homeLoginUsesMarketAndSharesSessionWithLaterRequests() = runTest {
        for (market in listOf(AppMarket.BRAZIL, AppMarket.INDONESIA, AppMarket.UNITED_STATES)) {
            enqueueLogin()
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"Result":0,"Records":[]}"""))
            val gateway = WithdrawPayoutController(controller(PayoutEnvironment.PROD), { market })

            gateway.ensureLoggedIn()
            gateway.ensureLoggedIn()
            gateway.records()

            val login = server.takeRequest()
            assertEquals("/user/login", login.path)
            assertEquals(market.payoutRoute!!.countryIso3, JSONObject(login.body.readUtf8()).getString("Country"))
            val records = server.takeRequest()
            assertEquals("/payoutv2/records", records.path)
            assertSessionSignature(records, records.body.readUtf8(), SESSION_TOKEN)
        }
        assertEquals(6, server.requestCount)
    }

    @Test
    fun unitedStatesRejectsLegacyPayPalWithoutNetwork() = runTest {
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.PROD),
            { com.kineticafeel.shortdrama.config.AppMarket.UNITED_STATES })
        try {
            gateway.submit(0, PaymentAccount("a@b.com", PixKeyType.EMAIL, "a@b.com", "", WithdrawPaymentMethod.PAYPAL))
            org.junit.Assert.fail("PayPal must never be used for US payouts")
        } catch (_: IllegalArgumentException) { }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun createBrazilPayout_runsLoginPrepayoutAndPayoutWithV2Signatures() = runTest {
        enqueueLogin()
        enqueuePrepayout()
        server.enqueue(successPayoutResponse(id = 101L, status = 1))
        val controller = controller(PayoutEnvironment.PROD)

        val response = controller.createBrazilPayout(
            account = brazilAccount(),
            tierIndex = BrazilPayoutTierIndex.BRL_0_50,
        )

        assertEquals(101L, response.id)
        assertEquals(1, response.status)

        val login = server.takeRequest()
        assertEquals("/user/login", login.path)
        assertEquals(null, login.headers["UserId"])
        assertEquals(null, login.headers["Nonce"])
        val loginBodyText = login.body.readUtf8()
        val loginBody = JSONObject(loginBodyText)
        assertRequestDeviceId(loginBody.getString("DeviceId"))
        assertEquals("BRA", loginBody.getString("Country"))
        assertEquals("samsung SM-A045F", loginBody.getString("DeviceType"))
        assertEquals("Android OS 15 / API-35", loginBody.getString("DeviceVersion"))
        assertEquals("vivo", loginBody.getString("Isp"))
        assertEquals("gaid-test", loginBody.getString("Gaid"))
        assertEquals("adjust-test", loginBody.getString("Adid"))
        assertEquals("Organic", loginBody.getString("Network"))
        assertRequestUserAgent(loginBody.getString("UserAgent"))
        assertEquals("1.2.3", loginBody.getString("Version"))
        assertLoginSignature(login, loginBodyText)

        val prepayout = server.takeRequest()
        assertEquals("/payoutv2/prepayout", prepayout.path)
        val prepayoutBodyText = prepayout.body.readUtf8()
        assertEquals(1, JSONObject(prepayoutBodyText).getInt("Tier"))
        assertSessionSignature(prepayout, prepayoutBodyText, SESSION_TOKEN)

        val payout = server.takeRequest()
        assertEquals("/payoutv2/payout", payout.path)
        val payoutBodyText = payout.body.readUtf8()
        val payoutBody = JSONObject(payoutBodyText)
        assertFalse(payoutBody.has("Tier"))
        assertFalse(payoutBody.has("DeviceId"))
        val brasil = payoutBody.getJSONObject("Account").getJSONObject("Brasil")
        assertEquals("Maria", brasil.getString("Name"))
        assertEquals("CPF", brasil.getString("AccountType"))
        assertEquals("11032341882", brasil.getString("Account"))
        assertEquals("CPF", brasil.getString("DocumentType"))
        assertEquals("11032341882", brasil.getString("DocumentNumber"))
        assertEquals(
            DEVICE_ID,
            payoutBody.getJSONObject("DeviceParams").getString("AndroidId"),
        )
        assertRequestUserAgent(payoutBody.getJSONObject("DeviceParams").getString("UserAgent"))
        assertEquals(loginBody.getString("UserAgent"), payoutBody.getJSONObject("DeviceParams").getString("UserAgent"))
        assertEquals("1.2.3", payoutBody.getJSONObject("DeviceParams").getString("Version"))
        assertSessionSignature(payout, payoutBodyText, PAYOUT_TOKEN)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun createPayout_loginAndRepeatedPayoutsUseIdenticalUserAgent() = runTest {
        enqueueLogin()
        enqueuePrepayout(PAYOUT_TOKEN)
        server.enqueue(successPayoutResponse(id = 101L, status = 1))
        enqueuePrepayout("second-payout-token")
        server.enqueue(successPayoutResponse(id = 102L, status = 1))
        val controller = controller(
            environment = PayoutEnvironment.PROD,
        )

        controller.createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)
        controller.createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_1_50)

        val login = JSONObject(server.takeRequest().body.readUtf8())
        server.takeRequest() // first prepayout
        val firstPayout = JSONObject(server.takeRequest().body.readUtf8())
        server.takeRequest() // second prepayout
        val secondPayout = JSONObject(server.takeRequest().body.readUtf8())
        val firstUserAgent = firstPayout.getJSONObject("DeviceParams").getString("UserAgent")
        val secondUserAgent = secondPayout.getJSONObject("DeviceParams").getString("UserAgent")
        val loginUserAgent = login.getString("UserAgent")
        listOf(loginUserAgent, firstUserAgent, secondUserAgent).forEach(::assertRequestUserAgent)
        assertEquals(loginUserAgent, firstUserAgent)
        assertEquals(loginUserAgent, secondUserAgent)
    }

    @Test
    fun concurrentFirstReports_collectDeviceContextOnceAndReuseUserAgentForPayout() = runTest {
        enqueueLogin()
        repeat(2) { server.enqueue(successMessageResponse()) }
        enqueuePrepayout()
        server.enqueue(successPayoutResponse(id = 101L, status = 1))
        val releaseCollection = CompletableDeferred<Unit>()
        var collectionCount = 0
        val controller = controller(
            environment = PayoutEnvironment.PROD,
            languageProvider = { AppLanguage.PORTUGUESE_BR },
            deviceContextProvider = {
                collectionCount++
                val collected = testDeviceContext().copy(
                    params = testDeviceContext().params.copy(userAgent = "CollectedUA-$collectionCount"),
                )
                releaseCollection.await()
                collected
            },
        )

        val reports = List(2) {
            async(start = CoroutineStart.UNDISPATCHED) {
                controller.reportEvent(PayoutEventType.NOTHING)
            }
        }
        try {
            assertEquals(1, collectionCount)
        } finally {
            releaseCollection.complete(Unit)
        }
        reports.awaitAll()
        controller.createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)

        val login = JSONObject(server.takeRequest().body.readUtf8())
        repeat(3) { server.takeRequest() } // two reports and prepayout
        val payout = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(1, collectionCount)
        assertEquals(payoutRequestUserAgentForBuild("CollectedUA-1"), login.getString("UserAgent"))
        assertEquals(login.getString("UserAgent"), payout.getJSONObject("DeviceParams").getString("UserAgent"))
    }

    @Test
    fun brazilSessionDoesNotChangeWhenUiLanguageChanges() = runTest {
        enqueueLogin()
        server.enqueue(successMessageResponse())
        server.enqueue(successMessageResponse())
        var language = AppLanguage.PORTUGUESE_BR
        val controller = controller(PayoutEnvironment.PROD, languageProvider = { language })
        controller.fetchBrazilPayoutRecords()
        language = AppLanguage.ENGLISH
        controller.fetchBrazilPayoutRecords()
        val login = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("BRA", login.getString("Country"))
        assertEquals(DEVICE_ID, login.getString("DeviceId"))
        assertEquals(server.takeRequest().getHeader("UserId"), server.takeRequest().getHeader("UserId"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun languageSwitch_usesSeparateLoginAndReusesOriginalSessionOnReturn() = runTest {
        enqueueLogin(userId = 101L, token = SESSION_TOKEN)
        server.enqueue(successMessageResponse())
        enqueueLogin(userId = 202L, token = SECOND_SESSION_TOKEN)
        server.enqueue(successMessageResponse())
        server.enqueue(successMessageResponse())
        var language = AppLanguage.ENGLISH
        val controller = controller(PayoutEnvironment.PROD, languageProvider = { language })

        controller.reportEvent(PayoutEventType.CONTENT_COMPLETE)
        language = AppLanguage.PORTUGUESE_BR
        controller.reportEvent(PayoutEventType.CONTENT_COMPLETE)
        language = AppLanguage.ENGLISH
        controller.reportEvent(PayoutEventType.CONTENT_COMPLETE)

        val englishLogin = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(DEVICE_ID, englishLogin.getString("DeviceId"))
        assertEquals("USA", englishLogin.getString("Country"))
        val englishReport = server.takeRequest()
        assertEquals("101", englishReport.getHeader("UserId"))
        assertSessionSignature(englishReport, englishReport.body.readUtf8(), SESSION_TOKEN, userId = 101L)
        val portugueseLogin = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(DEVICE_ID, portugueseLogin.getString("DeviceId"))
        assertEquals("BRA", portugueseLogin.getString("Country"))
        val portugueseReport = server.takeRequest()
        assertEquals("202", portugueseReport.getHeader("UserId"))
        assertSessionSignature(portugueseReport, portugueseReport.body.readUtf8(), SECOND_SESSION_TOKEN, userId = 202L)
        assertEquals("101", server.takeRequest().getHeader("UserId"))
        assertEquals(5, server.requestCount)
    }

    @Test
    fun regionalIdentities_followBuildVariantAcrossExpiredSessionRelogin() = runTest {
        var language = AppLanguage.PORTUGUESE_BR
        val controller = controller(PayoutEnvironment.DEV, languageProvider = { language })
        for ((regionLanguage, devId) in listOf(
            AppLanguage.ENGLISH to "4bcc8dea1d9b291f_en",
            AppLanguage.PORTUGUESE_BR to "4bcc8dea1d9b291f_768634",
            AppLanguage.INDONESIAN to "4bcc8dea1d9b291f_202195",
        )) {
            val expectedId = if (BuildConfig.FLAVOR == "dev") devId else "${DEVICE_ID}_${regionLanguage.tag}"
            language = regionLanguage
            enqueueLogin()
            server.enqueue(MockResponse().setResponseCode(401))
            enqueueLogin(token = SECOND_SESSION_TOKEN)
            server.enqueue(successMessageResponse())

            controller.reportEvent(PayoutEventType.CONTENT_COMPLETE)

            assertEquals(expectedId, JSONObject(server.takeRequest().body.readUtf8()).getString("DeviceId"))
            server.takeRequest()
            assertEquals(expectedId, JSONObject(server.takeRequest().body.readUtf8()).getString("DeviceId"))
            val retried = server.takeRequest()
            assertSessionSignature(retried, retried.body.readUtf8(), SECOND_SESSION_TOKEN)
        }
    }

    @Test
    fun prodAllRegions_useLegacyAndroidIdAcrossRestartAndExpiredSession() = runTest {
        var language = AppLanguage.PORTUGUESE_BR
        repeat(2) {
            val controller = controller(PayoutEnvironment.PROD, languageProvider = { language })
            for ((regionLanguage, country) in listOf(
                AppLanguage.PORTUGUESE_BR to "BRA",
                AppLanguage.INDONESIAN to "IDN",
                AppLanguage.ENGLISH to "USA",
            )) {
                language = regionLanguage
                enqueueLogin()
                server.enqueue(MockResponse().setResponseCode(401))
                enqueueLogin(token = SECOND_SESSION_TOKEN)
                server.enqueue(successMessageResponse())

                controller.reportEvent(PayoutEventType.CONTENT_COMPLETE)

                val login = server.takeRequest()
                val loginBody = login.body.readUtf8()
                assertEquals(DEVICE_ID, JSONObject(loginBody).getString("DeviceId"))
                assertEquals(country, JSONObject(loginBody).getString("Country"))
                assertLoginSignature(login, loginBody)
                server.takeRequest()
                val relogin = JSONObject(server.takeRequest().body.readUtf8())
                assertEquals(DEVICE_ID, relogin.getString("DeviceId"))
                assertEquals(country, relogin.getString("Country"))
                val retried = server.takeRequest()
                assertSessionSignature(retried, retried.body.readUtf8(), SECOND_SESSION_TOKEN)
            }
        }
    }

    @Test
    fun reportPinsLanguageAcrossDeviceCollectionAndExpiredSessionRetry() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(401))
        enqueueLogin(token = SECOND_SESSION_TOKEN)
        server.enqueue(successMessageResponse())
        var language = AppLanguage.ENGLISH
        val controller = controller(
            PayoutEnvironment.PROD,
            languageProvider = { language },
            deviceContextProvider = {
                language = AppLanguage.PORTUGUESE_BR
                testDeviceContext()
            },
        )
        controller.reportEvent(PayoutEventType.CONTENT_COMPLETE)

        val login = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(DEVICE_ID, login.getString("DeviceId"))
        assertEquals("USA", login.getString("Country"))
        server.takeRequest()
        val relogin = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(DEVICE_ID, relogin.getString("DeviceId"))
        assertEquals("USA", relogin.getString("Country"))
        val retried = server.takeRequest()
        assertSessionSignature(retried, retried.body.readUtf8(), SECOND_SESSION_TOKEN)
        assertEquals(AppLanguage.PORTUGUESE_BR, language)
    }

    @Test
    fun delayedReportUsesOriginalLanguageEvenAfterUserSwitches() = runTest {
        enqueueLogin()
        server.enqueue(successMessageResponse())
        val controller = controller(PayoutEnvironment.PROD, languageProvider = { AppLanguage.PORTUGUESE_BR })
        controller.reportEvent(PayoutEventType.AD_COMPLETE, 0.1, languageTag = "en")
        val login = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(DEVICE_ID, login.getString("DeviceId"))
        assertEquals("USA", login.getString("Country"))
        assertEquals("/user/report", server.takeRequest().path)
    }

    @Test
    fun delayedInteractiveAdReportUsesOriginalBusinessMarket() = runTest {
        enqueueLogin()
        server.enqueue(successMessageResponse())
        val controller = controller(PayoutEnvironment.DEV, languageProvider = { AppLanguage.PORTUGUESE_BR })
        controller.reportEvent(PayoutEventType.AD_COMPLETE, 0.005, adType = "interactive_ad", languageTag = "pt-BR", marketKey = "id")

        val login = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("IDN", login.getString("Country"))
        val report = server.takeRequest()
        assertEquals("/user/report", report.path)
        assertEquals(0.005, JSONObject(report.body.readUtf8()).getDouble("Value"), 0.000001)
    }

    @Test
    fun unitedStatesDevUsesCallerEmailInsteadOfIndonesiaAccount() = runTest {
        enqueueLogin()
        enqueuePrepayout()
        server.enqueue(successPayoutResponse(id = 101L, status = 1))
        val controller = controller(PayoutEnvironment.DEV)
        controller.createUnitedStatesPayout(UnitedStatesPayoutAccount("test@example.com"), 0)
        server.takeRequest()
        server.takeRequest()
        val account = JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("Account")
        assertEquals("test@example.com", account.getJSONObject("Tremendous").getString("Email"))
        assertFalse(account.has("Indonesia"))
    }

    @Test
    fun unitedStatesGatewayVerifiesThenSubmitsSavedEmailWithoutRepeatingVerification() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setBody("""{"Result":0,"ExpireAt":2000000000,"ResendCooldownEndsAt":0}"""))
        server.enqueue(MockResponse().setBody("""{"Result":0,"Email":"user@example.com"}"""))
        repeat(2) { enqueuePrepayout(); server.enqueue(successPayoutResponse(id = 201L + it, status = 1)) }
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.DEV), { com.kineticafeel.shortdrama.config.AppMarket.UNITED_STATES })
        gateway.sendEmailCode("user@example.com")
        val verified = gateway.verifyEmailCode("user@example.com", "123456")
        val account = PaymentAccount(verified.email, PixKeyType.EMAIL, verified.email, "",
            method = WithdrawPaymentMethod.TREMENDOUS, emailVerified = true)
        gateway.submit(0, account)
        gateway.submit(1, account)
        assertEquals("USA", JSONObject(server.takeRequest().body.readUtf8()).getString("Country"))
        assertEquals("/emailv2/send", server.takeRequest().path)
        val verify = server.takeRequest()
        assertEquals("/emailv2/verify", verify.path)
        assertEquals("123456", JSONObject(verify.body.readUtf8()).getString("Code"))
        repeat(2) {
            assertEquals("/payoutv2/prepayout", server.takeRequest().path)
            val payout = server.takeRequest()
            assertEquals("/payoutv2/payout", payout.path)
            assertEquals("user@example.com", JSONObject(payout.body.readUtf8()).getJSONObject("Account")
                .getJSONObject("Tremendous").getString("Email"))
        }
        assertEquals(7, server.requestCount)
    }

    @Test
    fun unitedStatesGatewayRejectsUnverifiedEmailBeforeNetworkRequest() = runTest {
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.DEV), { com.kineticafeel.shortdrama.config.AppMarket.UNITED_STATES })
        try {
            gateway.submit(0, PaymentAccount("a@b.com", PixKeyType.EMAIL, "a@b.com", "", WithdrawPaymentMethod.TREMENDOUS))
            org.junit.Assert.fail("Unverified email should be rejected")
        } catch (_: IllegalArgumentException) { }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun indonesiaGatewaySendsSelectedWalletNumberAndPayeeName() = runTest {
        enqueueLogin()
        repeat(3) {
            enqueuePrepayout()
            server.enqueue(successPayoutResponse(id = 101L + it, status = 1))
        }
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.PROD), { com.kineticafeel.shortdrama.config.AppMarket.INDONESIA })
        IndonesiaTargetOrg.entries.forEach { wallet ->
            gateway.submit(0, PaymentAccount(
                cpf = "081313131313", keyType = PixKeyType.PHONE, keyValue = "08 1313 131313",
                fullName = "  Siti Nurhaliza  ",
                method = WithdrawPaymentMethod.INDONESIA_WALLET, targetOrg = wallet,
            ))
        }
        assertEquals("IDN", JSONObject(server.takeRequest().body.readUtf8()).getString("Country"))
        listOf(IndonesiaTargetOrg.DANA to 1, IndonesiaTargetOrg.OVO to 2, IndonesiaTargetOrg.SHOPEEPAY to 3).forEach { (wallet, documentedCode) ->
            assertEquals(11, JSONObject(server.takeRequest().body.readUtf8()).getInt("Tier"))
            val account = JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("Account")
            assertFalse(account.has("Brasil"))
            val indonesia = account.getJSONObject("Indonesia")
            assertEquals(documentedCode, wallet.wire)
            assertEquals(documentedCode, indonesia.getInt("TargetORG"))
            assertEquals("081313131313", indonesia.getString("Account"))
            assertEquals("Siti Nurhaliza", indonesia.getString("FullName"))
        }
    }

    @Test
    fun indonesiaDevOverridesWalletAndNumberButKeepsPayeeName() = runTest {
        enqueueLogin()
        enqueuePrepayout()
        server.enqueue(successPayoutResponse(id = 102L, status = 1))
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.DEV), { com.kineticafeel.shortdrama.config.AppMarket.INDONESIA })
        gateway.submit(0, PaymentAccount(
            cpf = "080000000000", keyType = PixKeyType.PHONE, keyValue = "080000000000",
            fullName = "  Budi Santoso  ", method = WithdrawPaymentMethod.INDONESIA_WALLET, targetOrg = IndonesiaTargetOrg.OVO,
        ))
        server.takeRequest()
        server.takeRequest()
        val indonesia = JSONObject(server.takeRequest().body.readUtf8()).getJSONObject("Account").getJSONObject("Indonesia")
        assertEquals(1, indonesia.getInt("TargetORG"))
        assertEquals("081313131313", indonesia.getString("Account"))
        assertEquals("Budi Santoso", indonesia.getString("FullName"))
    }

    @Test
    fun indonesiaGatewayRejectsMissingOrInvalidDetailsBeforeAnyNetworkRequest() = runTest {
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.PROD), { AppMarket.INDONESIA })
        val valid = PaymentAccount(
            cpf = "081313131313", keyType = PixKeyType.PHONE, keyValue = "081313131313",
            fullName = "Siti Nurhaliza", method = WithdrawPaymentMethod.INDONESIA_WALLET,
        )
        val invalid = listOf("", " ", "123", "Siti123", "Ab", "A".repeat(101)).map { valid.copy(fullName = it) } +
            listOf(" ", "+6281313131313", "08131313", "08131313131313X").map { valid.copy(keyValue = it) }
        for (account in invalid) {
            try {
                gateway.submit(0, account)
                org.junit.Assert.fail("Incomplete account must not be submitted")
            } catch (_: IllegalArgumentException) { }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun deviceParams_versionDefaultsToCurrentAppVersion() {
        assertEquals(BuildConfig.VERSION_NAME, PayoutDeviceParams().version)
        assertTrue(PayoutDeviceParams().version.isNotBlank())
    }

    @Test
    fun createBrazilPayout_reusesLoginSessionForNextWithdrawal() = runTest {
        enqueueLogin()
        enqueuePrepayout(PAYOUT_TOKEN)
        server.enqueue(successPayoutResponse(id = 101L, status = 1))
        enqueuePrepayout("second-payout-token")
        server.enqueue(successPayoutResponse(id = 102L, status = 1))
        val controller = controller(PayoutEnvironment.PROD)

        controller.createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)
        controller.createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_1_50)

        assertEquals("/user/login", server.takeRequest().path)
        assertEquals("/payoutv2/prepayout", server.takeRequest().path)
        assertEquals("/payoutv2/payout", server.takeRequest().path)
        assertEquals("/payoutv2/prepayout", server.takeRequest().path)
        assertEquals("/payoutv2/payout", server.takeRequest().path)
        assertEquals(5, server.requestCount)
    }

    @Test
    fun withdrawGateway_usesEnteredBrazilNameServiceTierIndexAndStringOrderId() = runTest {
        enqueueLogin()
        enqueuePrepayout()
        server.enqueue(successPayoutResponse(id = 987654321L, status = 1))
        val gateway = WithdrawPayoutController(
            payoutService = controller(PayoutEnvironment.PROD),
            marketProvider = { com.kineticafeel.shortdrama.config.AppMarket.BRAZIL },
        )

        val record = gateway.submit(
            tierIndex = BrazilPayoutTierIndex.BRL_1_50,
            account = PaymentAccount(
                cpf = "110.323.418-82",
                keyType = PixKeyType.CPF,
                keyValue = "110.323.418-82",
                fullName = "  João D’Ávila  ",
                method = WithdrawPaymentMethod.PIX,
            ),
        )

        assertEquals("987654321", record.recordNo)
        server.takeRequest() // login
        val prepayout = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(2, prepayout.getInt("Tier"))
        val payout = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals(
            "João D’Ávila",
            payout.getJSONObject("Account").getJSONObject("Brasil").getString("Name"),
        )
    }

    @Test
    fun brazilGatewayRejectsInvalidNameBeforeAnyNetworkRequest() = runTest {
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.PROD), { AppMarket.BRAZIL })
        for (name in listOf("", " ", "123", "Maria123")) {
            try {
                gateway.submit(0, PaymentAccount("11032341882", PixKeyType.CPF, "11032341882", name))
                org.junit.Assert.fail("Invalid name must not be submitted")
            } catch (_: IllegalArgumentException) { }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun gatewayPreservesNameMismatchReasonFromCheckAndRecords() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setBody(
            """{"Message":"success","Id":123,"Status":3,"Reason":"provider: PAYEE_NAME_DOES_NOT_MATCH"}"""
        ))
        val gateway = WithdrawPayoutController(controller(PayoutEnvironment.PROD), { AppMarket.BRAZIL })
        val result = gateway.check("123")!!
        assertEquals(3, result.status)
        assertEquals("provider: PAYEE_NAME_DOES_NOT_MATCH", result.reason)
        server.takeRequest()
        assertEquals("/payoutv2/check", server.takeRequest().path)
        server.enqueue(MockResponse().setBody(
            """{"Message":"success","Records":[{"Id":123,"Status":3,"Reason":"PAYEE_NAME_DOES_NOT_MATCH"}]}"""
        ))
        assertEquals("PAYEE_NAME_DOES_NOT_MATCH", gateway.records().single().reason)
    }

    @Test
    fun checkPayout_logsInAndUsesV2SessionHeaders() = runTest {
        enqueueLogin()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"Message":"success","Id":6307202608,"Status":2,"Reason":"SUCCESS"}"""
            )
        )
        val controller = controller(PayoutEnvironment.DEV)

        val response = controller.checkPayout(6_307_202_608L, RealPayoutRoute.BRAZIL)

        assertEquals(6_307_202_608L, response.id)
        assertEquals(2, response.status)
        assertEquals("SUCCESS", response.reason)
        server.takeRequest() // login
        val check = server.takeRequest()
        assertEquals("/payoutv2/check", check.path)
        val bodyText = check.body.readUtf8()
        assertEquals(6_307_202_608L, JSONObject(bodyText).getLong("Id"))
        assertSessionSignature(check, bodyText, SESSION_TOKEN)
    }

    @Test
    fun checkGateway_followsSelectedMarketAndReusesItsSessionOnChineseDevice() = runTest {
        var language = AppLanguage.PORTUGUESE_BR
        val service = controller(
            PayoutEnvironment.current(),
            languageProvider = { language },
            deviceContextProvider = { testDeviceContext().copy(country = "CHN") },
        )
        val gateway = WithdrawPayoutController(service, { AppMarket.fromLanguage(language) })
        val regions = listOf(
            AppLanguage.PORTUGUESE_BR to "BRA",
            AppLanguage.ENGLISH to "USA",
            AppLanguage.INDONESIAN to "IDN",
        )
        for ((index, region) in regions.withIndex()) {
            language = region.first
            val userId = 101L + index
            val token = "region-token-$index"
            enqueueLogin(userId, token)
            server.enqueue(successMessageResponse())
            server.enqueue(MockResponse().setBody("""{"Id":123,"Status":2}"""))

            gateway.records()
            assertEquals(2, gateway.check("123")?.status)

            val login = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals(region.second, login.getString("Country"))
            val records = server.takeRequest()
            assertEquals("/payoutv2/records", records.path)
            assertSessionSignature(records, records.body.readUtf8(), token, userId)
            val check = server.takeRequest()
            assertEquals("/payoutv2/check", check.path)
            val body = check.body.readUtf8()
            assertEquals(123L, JSONObject(body).getLong("Id"))
            assertSessionSignature(check, body, token, userId)
        }

        language = AppLanguage.PORTUGUESE_BR
        server.enqueue(MockResponse().setBody("""{"Id":123,"Status":2}"""))
        assertEquals(2, gateway.check("123")?.status)
        val returnedCheck = server.takeRequest()
        assertEquals("/payoutv2/check", returnedCheck.path)
        assertSessionSignature(returnedCheck, returnedCheck.body.readUtf8(), "region-token-0", 101L)
        assertEquals(10, server.requestCount)
    }

    @Test
    fun checkGateway_keepsStartingMarketWhenLanguageChangesDuringLoginAndRetry() = runTest {
        var language = AppLanguage.PORTUGUESE_BR
        val service = controller(
            PayoutEnvironment.current(),
            languageProvider = { language },
            deviceContextProvider = {
                language = AppLanguage.ENGLISH
                testDeviceContext().copy(country = "CHN")
            },
        )
        val gateway = WithdrawPayoutController(service, { AppMarket.fromLanguage(language) })
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(401))
        enqueueLogin(token = SECOND_SESSION_TOKEN)
        server.enqueue(MockResponse().setBody("""{"Id":123,"Status":2}"""))

        assertEquals(2, gateway.check("123")?.status)

        assertEquals("BRA", JSONObject(server.takeRequest().body.readUtf8()).getString("Country"))
        val firstCheck = server.takeRequest()
        assertEquals("/payoutv2/check", firstCheck.path)
        assertSessionSignature(firstCheck, firstCheck.body.readUtf8(), SESSION_TOKEN)
        assertEquals("BRA", JSONObject(server.takeRequest().body.readUtf8()).getString("Country"))
        val retried = server.takeRequest()
        assertEquals("/payoutv2/check", retried.path)
        assertSessionSignature(retried, retried.body.readUtf8(), SECOND_SESSION_TOKEN)
        assertEquals(AppLanguage.ENGLISH, language)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun recordsV2_sendsOnlyOffsetAndParsesFixedPage() = runTest {
        enqueueLogin()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"Message":"success","Records":[
                  {"Id":7086202608,"Tier":1,"Denomination":"R$0.5","Platform":1,
                   "Status":2,"Reason":"success","CreatedAt":1787122027,"ConfirmAt":1787122027}
                ]}
                """.trimIndent()
            )
        )
        val controller = controller(PayoutEnvironment.PROD)

        val response = controller.fetchBrazilPayoutRecords(offset = 5)

        assertEquals(1, response.records.size)
        assertEquals(7_086_202_608L, response.records.single().id)
        server.takeRequest() // login
        val request = server.takeRequest()
        assertEquals("/payoutv2/records", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals(5, body.getInt("Offset"))
        assertFalse(body.has("Limit"))
        assertFalse(body.has("Account"))
    }

    @Test
    fun reportEvent_usesSessionTokenAndExpectedPayload() = runTest {
        enqueueLogin()
        server.enqueue(successMessageResponse())
        val controller = controller(PayoutEnvironment.PROD)

        controller.reportEvent(
            eventType = PayoutEventType.AD_COMPLETE,
            value = 0.012,
            adType = "rewarded",
        )

        server.takeRequest() // login
        val report = server.takeRequest()
        assertEquals("/user/report", report.path)
        val bodyText = report.body.readUtf8()
        val body = JSONObject(bodyText)
        assertEquals(2, body.getInt("EventType"))
        assertEquals(0.012, body.getDouble("Value"), 0.0)
        assertFalse(body.has("AdType"))
        assertSessionSignature(report, bodyText, SESSION_TOKEN)
    }

    @Test
    fun reportHttp429_exposesRetryAfterToReporterWithoutRetryingInHttpLayer() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "75"))
        val controller = controller(PayoutEnvironment.PROD)
        val exception = expectPayoutServiceException {
            controller.reportEvent(PayoutEventType.CONTENT_COMPLETE)
        }
        assertEquals(429, exception.httpCode)
        assertEquals(75_000L, exception.retryAfterMillis)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun reportBackoff_doesNotBlockPayoutUsingSameSession() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "3600"))
        enqueuePrepayout()
        server.enqueue(successPayoutResponse(id = 1001L, status = 1))
        val controller = controller(PayoutEnvironment.PROD, languageProvider = { AppLanguage.PORTUGUESE_BR })
        val reportRejected = CompletableDeferred<Unit>()
        val reportScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val delivery = PayoutReportDelivery(
                scope = reportScope,
                sendEvent = { type, value, adType, _, _ ->
                    try {
                        controller.reportEvent(type, value, adType)
                    } catch (error: PayoutServiceException) {
                        assertEquals(429, error.httpCode)
                        reportRejected.complete(Unit)
                        throw error
                    }
                },
            )
            delivery.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
            reportRejected.await()

            val response = controller.createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)
            assertEquals(1001L, response.id)
            assertEquals(4, server.requestCount)
            assertEquals("/user/login", server.takeRequest().path)
            assertEquals("/user/report", server.takeRequest().path)
            assertEquals("/payoutv2/prepayout", server.takeRequest().path)
            assertEquals("/payoutv2/payout", server.takeRequest().path)
        } finally {
            reportScope.cancel()
        }
    }

    @Test
    fun retryAfter_parsesHttpDateAndRejectsInvalidValues() {
        val now = java.time.Instant.parse("2026-09-10T12:00:00Z").toEpochMilli()
        assertEquals(120_000L, payoutRetryAfterMillis("Thu, 10 Sep 2026 12:02:00 GMT", now))
        assertEquals(0L, payoutRetryAfterMillis("Thu, 10 Sep 2026 11:59:00 GMT", now))
        assertEquals(0L, payoutRetryAfterMillis("0", now))
        assertNull(payoutRetryAfterMillis(null, now))
        assertNull(payoutRetryAfterMillis("invalid", now))
        assertNull(payoutRetryAfterMillis("-1", now))
        assertNull(payoutRetryAfterMillis(Long.MAX_VALUE.toString(), now))
    }

    @Test
    fun emailV2_omitsDeviceIdAndUsesSession() = runTest {
        enqueueLogin()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"Message":"success","ExpireAt":2000,"ResendCooldownEndsAt":1500}"""
            )
        )
        val controller = controller(PayoutEnvironment.PROD)

        val response = controller.sendUnitedStatesEmailCode(" user@example.com ")

        assertEquals(2_000L, response.expireAt)
        server.takeRequest() // login
        val request = server.takeRequest()
        assertEquals("/emailv2/send", request.path)
        val body = JSONObject(request.body.readUtf8())
        assertEquals("user@example.com", body.getString("Email"))
        assertFalse(body.has("DeviceId"))
    }

    @Test
    fun emailSendResult406_relogsInAndRetriesWithNewSession() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"Result":406}"""))
        enqueueLogin(token = SECOND_SESSION_TOKEN)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"ExpireAt":2000,"ResendCooldownEndsAt":1500}"""
            )
        )

        val response = controller(PayoutEnvironment.PROD).sendUnitedStatesEmailCode(" user@example.com ")

        assertEquals(2_000L, response.expireAt)
        assertEquals(1_500L, response.resendCooldownEndsAt)
        assertEquals(4, server.requestCount)
        assertEquals("/user/login", server.takeRequest().path)
        val firstSend = server.takeRequest()
        assertEquals("/emailv2/send", firstSend.path)
        val originalBody = firstSend.body.readUtf8()
        assertSessionSignature(firstSend, originalBody, SESSION_TOKEN)
        assertEquals("/user/login", server.takeRequest().path)
        val retriedSend = server.takeRequest()
        assertEquals("/emailv2/send", retriedSend.path)
        val retriedBody = retriedSend.body.readUtf8()
        assertEquals(originalBody, retriedBody)
        assertSessionSignature(retriedSend, retriedBody, SECOND_SESSION_TOKEN)
    }

    @Test
    fun emailSendResult406AfterRelogin_stopsAfterOneRetry() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"Result":406}"""))
        enqueueLogin(token = SECOND_SESSION_TOKEN)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"Result":406}"""))

        val exception = expectPayoutServiceException {
            controller(PayoutEnvironment.PROD).sendUnitedStatesEmailCode("user@example.com")
        }

        assertEquals(406, exception.result)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun expiredSession_relogsInAndRetriesSafeSessionRequestOnce() = runTest {
        enqueueLogin(userId = USER_ID, token = SESSION_TOKEN)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"Result":201,"Message":"token expired"}"""
            )
        )
        enqueueLogin(userId = USER_ID, token = SECOND_SESSION_TOKEN)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"Message":"success","Id":123,"Status":2}"""
            )
        )
        val controller = controller(PayoutEnvironment.PROD)

        val response = controller.checkPayout(123L, RealPayoutRoute.BRAZIL)

        assertEquals(2, response.status)
        val firstLogin = server.takeRequest()
        assertEquals("/user/login", firstLogin.path)
        val firstLoginBody = firstLogin.body.readUtf8()
        val firstDeviceId = JSONObject(firstLoginBody).getString("DeviceId")
        assertRequestDeviceId(firstDeviceId)
        assertLoginSignature(firstLogin, firstLoginBody)
        assertEquals("/payoutv2/check", server.takeRequest().path)
        val secondLogin = server.takeRequest()
        assertEquals("/user/login", secondLogin.path)
        val secondLoginBody = secondLogin.body.readUtf8()
        assertEquals(firstDeviceId, JSONObject(secondLoginBody).getString("DeviceId"))
        assertEquals(JSONObject(firstLoginBody).getString("UserAgent"), JSONObject(secondLoginBody).getString("UserAgent"))
        assertLoginSignature(secondLogin, secondLoginBody)
        val retriedCheck = server.takeRequest()
        assertEquals("/payoutv2/check", retriedCheck.path)
        assertSessionSignature(retriedCheck, retriedCheck.body.readUtf8(), SECOND_SESSION_TOKEN)
    }

    @Test
    fun loginHttp406_isNotRetried() = runTest {
        server.enqueue(MockResponse().setResponseCode(406))
        val error = expectPayoutServiceException {
            controller(PayoutEnvironment.DEV).ensureLoggedIn(AppMarket.BRAZIL)
        }
        assertEquals(406, error.httpCode)
        assertEquals(1, server.requestCount)
        assertEquals("/user/login", server.takeRequest().path)
    }

    @Test
    fun sessionHttp406_relogsInAndResendsSameBodyWithNewSignature() = runTest {
        suspend fun verify(path: String, call: suspend MultiCountryPayoutController.() -> Unit) {
            val before = server.requestCount
            enqueueLogin()
            server.enqueue(MockResponse().setResponseCode(406).setBody("Signature verification failed"))
            enqueueLogin(token = SECOND_SESSION_TOKEN)
            server.enqueue(
                if (path == "/emailv2/verify") MockResponse().setBody("""{"Email":"user@example.com"}""")
                else successMessageResponse()
            )
            var nonce = 0
            controller(PayoutEnvironment.DEV, nonceSource = { "nonce-${++nonce}" }).call()

            assertEquals(before + 4, server.requestCount)
            assertEquals("/user/login", server.takeRequest().path)
            val first = server.takeRequest()
            assertEquals(path, first.path)
            val body = first.body.readUtf8()
            assertSessionSignature(first, body, SESSION_TOKEN, nonce = "nonce-1")
            assertEquals("/user/login", server.takeRequest().path)
            val retry = server.takeRequest()
            assertEquals(path, retry.path)
            assertEquals(body, retry.body.readUtf8())
            assertSessionSignature(retry, body, SECOND_SESSION_TOKEN, nonce = "nonce-2")
        }

        verify("/user/report") { reportEvent(PayoutEventType.AD_COMPLETE, 0.012, "Splash") }
        verify("/emailv2/send") { sendUnitedStatesEmailCode("user@example.com") }
        verify("/emailv2/verify") { verifyUnitedStatesEmailCode("user@example.com", "123456") }
        verify("/payoutv2/check") { checkPayout(123L, RealPayoutRoute.BRAZIL) }
        verify("/payoutv2/records") { fetchBrazilPayoutRecords() }
    }

    @Test
    fun reportHttp406Twice_stopsAfterOneRetry() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(406))
        enqueueLogin(token = SECOND_SESSION_TOKEN)
        server.enqueue(MockResponse().setResponseCode(406).setBody("retry rejected"))
        val controller = controller(PayoutEnvironment.DEV)

        val error = expectPayoutServiceException { controller.reportEvent(PayoutEventType.AD_COMPLETE) }
        assertEquals(406, error.httpCode)
        assertEquals("retry rejected", error.serverMessage)
        assertEquals(4, server.requestCount)
        assertEquals(
            listOf("/user/login", "/user/report", "/user/login", "/user/report"),
            List(4) { server.takeRequest().path },
        )
    }

    @Test
    fun prepayoutHttp406_relogsInBeforeSubmittingPayoutOnce() = runTest {
        enqueueLogin()
        server.enqueue(MockResponse().setResponseCode(406).setBody("""{"Message":"invalid signature"}"""))
        enqueueLogin(userId = 43L, token = SECOND_SESSION_TOKEN)
        enqueuePrepayout()
        server.enqueue(successPayoutResponse(id = 101L, status = 1))

        controller(PayoutEnvironment.DEV).createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)

        assertEquals(5, server.requestCount)
        assertEquals("/user/login", server.takeRequest().path)
        val first = server.takeRequest()
        assertEquals("/payoutv2/prepayout", first.path)
        assertEquals("/user/login", server.takeRequest().path)
        val retry = server.takeRequest()
        assertEquals(first.path, retry.path)
        val tier = retry.body.readUtf8()
        assertEquals(first.body.readUtf8(), tier)
        assertSessionSignature(retry, tier, SECOND_SESSION_TOKEN, userId = 43L)
        val payout = server.takeRequest()
        assertEquals("/payoutv2/payout", payout.path)
        assertSessionSignature(payout, payout.body.readUtf8(), PAYOUT_TOKEN, userId = 43L)
    }

    @Test
    fun payoutHttp406_doesNotRepeatPrepayoutOrPayout() = runTest {
        enqueueLogin()
        enqueuePrepayout()
        server.enqueue(MockResponse().setResponseCode(406).setBody("invalid signature"))
        server.enqueue(MockResponse().setResponseCode(500)) // 意外重试时立即失败，避免等待超时。

        val error = expectPayoutServiceException {
            controller(PayoutEnvironment.DEV).createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)
        }

        assertEquals(406, error.httpCode)
        assertEquals("invalid signature", error.serverMessage)
        assertEquals(3, server.requestCount)
        assertEquals("/user/login", server.takeRequest().path)
        assertEquals("/payoutv2/prepayout", server.takeRequest().path)
        assertEquals("/payoutv2/payout", server.takeRequest().path)
    }

    @Test
    fun payoutBusiness406AndHttp500_doNotResubmitPayment() = runTest {
        for (code in listOf(200, 500)) {
            val before = server.requestCount
            enqueueLogin()
            enqueuePrepayout()
            server.enqueue(MockResponse().setResponseCode(code).setBody("""{"Result":406}"""))
            val error = expectPayoutServiceException {
                controller(PayoutEnvironment.DEV).createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)
            }
            assertEquals(code, error.httpCode)
            assertEquals(before + 3, server.requestCount)
        }
    }

    @Test
    fun payoutHttp429_isNotRetriedAndKeepsPlainTextMessage() = runTest {
        enqueueLogin()
        enqueuePrepayout()
        server.enqueue(MockResponse().setResponseCode(429).setBody("Too many requests."))
        var publicIpLookupCount = 0
        val controller = controller(
            environment = PayoutEnvironment.PROD,
            publicIpResolver = {
                publicIpLookupCount += 1
                "203.0.113.7"
            },
        )

        val exception = expectPayoutServiceException {
            controller.createBrazilPayout(brazilAccount(), BrazilPayoutTierIndex.BRL_0_50)
        }

        assertEquals(429, exception.httpCode)
        assertEquals("Too many requests.", exception.serverMessage)
        assertEquals(1, publicIpLookupCount)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun serviceResultError_throwsTypedException() = runTest {
        enqueueLogin()
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"Result":130,"Message":"daily limit"}"""
            )
        )
        val controller = controller(PayoutEnvironment.DEV)

        val exception = expectPayoutServiceException { controller.checkPayout(123L, RealPayoutRoute.BRAZIL) }

        assertEquals(200, exception.httpCode)
        assertEquals(130, exception.result)
        assertEquals("daily limit", exception.serverMessage)
    }

    private fun controller(
        environment: PayoutEnvironment,
        nonceSource: () -> String = { NONCE },
        publicIpResolver: suspend () -> String? = { null },
        deviceContextProvider: (suspend () -> PayoutDeviceContext)? = null,
        languageProvider: () -> AppLanguage = { AppLanguage.ENGLISH },
    ): MultiCountryPayoutController =
        MultiCountryPayoutController(
            context = null,
            hmacSecret = SECRET,
            environment = environment,
            serviceConfigOverride = serviceConfig(),
            client = OkHttpClient(),
            nowEpochSeconds = { TIMESTAMP },
            nonceSource = nonceSource,
            publicIpResolver = publicIpResolver,
            deviceContextProvider = deviceContextProvider,
            languageProvider = languageProvider,
            deviceContextOverride = if (deviceContextProvider == null) testDeviceContext() else null,
        )

    private fun testDeviceContext(): PayoutDeviceContext = PayoutDeviceContext(
        deviceId = DEVICE_ID,
        params = PayoutDeviceParams(
            gpsAdid = "gaid-test",
            adid = "adjust-test",
            androidId = DEVICE_ID,
            userAgent = "PayoutControllerTest",
            ssAccountId = "ss-account",
            ssDistinctId = "ss-distinct",
            version = "1.2.3",
        ),
        country = "BRA",
        deviceType = "samsung SM-A045F",
        deviceVersion = "Android OS 15 / API-35",
        isp = "vivo",
        network = "Organic",
    )

    private fun serviceConfig(): PayoutServiceConfig {
        val indonesiaOverride = PayoutDevAccount.Indonesia(
            IndonesiaPayoutAccount(
                targetOrg = IndonesiaTargetOrg.DANA,
                fullName = "Antonio Maldonado Evangelista",
                account = "081313131313",
            )
        )
        fun region(prodTierId: Int): PayoutRegionConfig = PayoutRegionConfig(
            dev = PayoutEnvironmentConfig(
                tiers = listOf(
                    PayoutTierDefinition(tierId = 0, price = null),
                    PayoutTierDefinition(tierId = 0, price = null),
                ),
                accountOverride = indonesiaOverride,
            ),
            prod = PayoutEnvironmentConfig(
                tiers = listOf(PayoutTierDefinition(tierId = prodTierId, price = null)),
                accountOverride = null,
            ),
        )
        return PayoutServiceConfig(
            baseUrl = server.url("/").toString().trimEnd('/'),
            bundleId = BUNDLE_ID,
            brazil = PayoutRegionConfig(
                dev = PayoutEnvironmentConfig(
                    tiers = listOf(
                        PayoutTierDefinition(tierId = 1, price = 0.5),
                        PayoutTierDefinition(tierId = 2, price = 1.5),
                    ),
                    accountOverride = null,
                ),
                prod = PayoutEnvironmentConfig(
                    tiers = listOf(
                        PayoutTierDefinition(tierId = 1, price = 0.5),
                        PayoutTierDefinition(tierId = 2, price = 1.5),
                    ),
                    accountOverride = null,
                ),
            ),
            indonesia = region(prodTierId = 11),
            unitedStates = region(prodTierId = 21),
            unitedStatesEmailVerificationEnabled = true,
        )
    }

    private fun brazilAccount(): BrazilPayoutAccount = BrazilPayoutAccount(
        name = "Maria",
        accountType = BrazilPixAccountType.CPF,
        account = "110.323.418-82",
        documentNumber = "11032341882",
    )

    private fun enqueueLogin(
        userId: Long = USER_ID,
        token: String = SESSION_TOKEN,
    ) {
        // Result=0 is intentionally omitted to match the live service serializer.
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"Message":"success","UserId":$userId,"Token":"$token"}"""
            )
        )
    }

    private fun enqueuePrepayout(token: String = PAYOUT_TOKEN) {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"Message":"success","PayoutToken":"$token"}"""
            )
        )
    }

    private fun successPayoutResponse(id: Long, status: Int): MockResponse =
        MockResponse().setResponseCode(200).setBody(
            """{"Message":"success","Id":$id,"Status":$status}"""
        )

    private fun successMessageResponse(): MockResponse =
        MockResponse().setResponseCode(200).setBody("""{"Message":"success"}""")

    private fun assertRequestDeviceId(deviceId: String) {
        assertEquals(DEVICE_ID, deviceId)
    }

    private fun assertRequestUserAgent(userAgent: String) {
        if (BuildConfig.FLAVOR == "dev" && BuildConfig.SHOW_LOG) {
            assertTrue(userAgent.matches(Regex("PayoutControllerTest [a-z]")))
        } else {
            assertEquals("PayoutControllerTest", userAgent)
        }
    }

    private fun assertLoginSignature(request: RecordedRequest, body: String) {
        assertEquals(BUNDLE_ID, request.headers["BundleId"])
        assertEquals(TIMESTAMP.toString(), request.headers["Timestamp"])
        val sign = request.headers["Sign"]
        assertNotNull(sign)
        assertEquals(hmac("$BUNDLE_ID-$TIMESTAMP-$body", SECRET), sign)
    }

    private fun assertSessionSignature(
        request: RecordedRequest,
        body: String,
        key: String,
        userId: Long = USER_ID,
        nonce: String = NONCE,
    ) {
        assertEquals(BUNDLE_ID, request.headers["BundleId"])
        assertEquals(TIMESTAMP.toString(), request.headers["Timestamp"])
        assertEquals(userId.toString(), request.headers["UserId"])
        assertEquals(nonce, request.headers["Nonce"])
        val sign = request.headers["Sign"]
        assertNotNull(sign)
        assertEquals(hmac("$BUNDLE_ID-$TIMESTAMP-$nonce-$body", key), sign)
        assertTrue(sign.orEmpty().matches(Regex("[0-9a-f]{64}")))
    }

    private fun hmac(source: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(source.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xff) }
    }

    private suspend fun expectPayoutServiceException(
        block: suspend () -> Unit,
    ): PayoutServiceException = try {
        block()
        throw AssertionError("Expected PayoutServiceException")
    } catch (exception: PayoutServiceException) {
        exception
    }

    private companion object {
        private const val SECRET = "test-secret"
        private const val SESSION_TOKEN = "session1"
        private const val SECOND_SESSION_TOKEN = "session2"
        private const val PAYOUT_TOKEN = "payout-token"
        private const val USER_ID = 42L
        private const val BUNDLE_ID = "com.dramapulse.app.miniseries"
        private const val DEVICE_ID = "android-test-id"
        private const val TIMESTAMP = 1_786_080_000L
        private const val NONCE = "nonce-test"
    }
}
