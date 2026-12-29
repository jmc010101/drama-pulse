package com.kineticafeel.shortdrama.ui.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.data.net.ApiConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

private const val NetworkProbeTimeoutMillis = 3000
private const val TimeProbeTimeoutMillis = 1500
internal const val RemoteTimeMaxSkewMillis = 5 * 60 * 1000L

private data class ProbeTarget(
    val url: String,
    val expectedStatus: Int? = null,
    val expectedBodySnippet: String? = null,
)

private data class RemoteTimeProbeTarget(
    val url: String,
)

private val RemoteProbeTargets = listOf(
    // A verified HTTPS response from our own host also proves connectivity, even
    // when the root requires authentication or redirects to the API directory.
    ProbeTarget(url = ApiConfig.BASE_URL),
    ProbeTarget(
        url = "https://www.msftconnecttest.com/connecttest.txt",
        expectedStatus = HttpURLConnection.HTTP_OK,
        expectedBodySnippet = "Microsoft Connect Test",
    ),
    ProbeTarget(
        url = "https://www.google.com/generate_204",
        expectedStatus = HttpURLConnection.HTTP_NO_CONTENT,
    ),
)

private val RemoteTimeProbeTargets = listOf(
    RemoteTimeProbeTarget(ApiConfig.BASE_URL),
    RemoteTimeProbeTarget("https://time.google.com"),
    RemoteTimeProbeTarget("https://www.google.com/generate_204"),
    RemoteTimeProbeTarget("https://www.msftconnecttest.com/connecttest.txt"),
)

suspend fun Context.hasRemoteInternetConnection(): Boolean =
    withContext(Dispatchers.IO) {
        val manager = getSystemService(ConnectivityManager::class.java)
        val capabilities = manager?.getNetworkCapabilities(manager.activeNetwork ?: return@withContext false)
        when (networkConnectivityDecision(
            hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            captivePortal = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true,
        )) {
            true -> true
            false -> false
            null -> RemoteProbeTargets.any(::probeRemoteTarget)
        }
    }

/** null means Android has not validated the network yet: verify HTTPS reachability. */
internal fun networkConnectivityDecision(
    hasInternet: Boolean,
    validated: Boolean,
    captivePortal: Boolean,
): Boolean? = when {
    !hasInternet || captivePortal -> false
    validated -> true
    else -> null
}

internal fun isReachableProbeResponse(
    responseCode: Int,
    expectedStatus: Int? = null,
): Boolean = if (expectedStatus == null) responseCode in 200..599 else responseCode == expectedStatus

/** Dev 工具里的网络检测开关；prod 包始终启用。 */
object NetworkDebugSwitches {
    private const val PREFS_NAME = "dev_network_switches"
    private const val KEY_REMOTE_NETWORK_CHECK_ENABLED = "remote_network_check_enabled"

    fun isRemoteNetworkCheckEnabled(context: Context): Boolean =
        !BuildConfig.SHOW_LOG || prefs(context).getBoolean(KEY_REMOTE_NETWORK_CHECK_ENABLED, true)

    fun setRemoteNetworkCheckEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REMOTE_NETWORK_CHECK_ENABLED, enabled).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

suspend fun Context.hasAccurateRemoteTime(): Boolean =
    withContext(Dispatchers.IO) {
        RemoteTimeProbeTargets.any { target ->
            val localMillis = System.currentTimeMillis()
            val remoteMillis = probeRemoteTimeMillis(target) ?: return@any false
            isLocalTimeAccurate(remoteMillis = remoteMillis, localMillis = localMillis)
        }
    }

internal fun isLocalTimeAccurate(
    remoteMillis: Long,
    localMillis: Long,
    maxSkewMillis: Long = RemoteTimeMaxSkewMillis,
): Boolean = abs(remoteMillis - localMillis) <= maxSkewMillis

private fun probeRemoteTarget(target: ProbeTarget): Boolean {
    var connection: HttpURLConnection? = null
    return runCatching {
        connection = (URL(target.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = NetworkProbeTimeoutMillis
            readTimeout = NetworkProbeTimeoutMillis
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Cache-Control", "no-cache")
        }

        val responseCode = connection?.responseCode ?: return@runCatching false
        if (!isReachableProbeResponse(responseCode, target.expectedStatus)) return@runCatching false

        val expectedBody = target.expectedBodySnippet ?: return@runCatching true
        val body = connection?.inputStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        body.contains(expectedBody)
    }.getOrDefault(false).also {
        connection?.disconnect()
    }
}

private fun probeRemoteTimeMillis(target: RemoteTimeProbeTarget): Long? {
    var connection: HttpURLConnection? = null
    return runCatching {
        connection = (URL(target.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = TimeProbeTimeoutMillis
            readTimeout = TimeProbeTimeoutMillis
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Cache-Control", "no-cache")
        }

        val responseCode = connection?.responseCode ?: return@runCatching null
        if (!isReachableProbeResponse(responseCode)) return@runCatching null

        connection?.getHeaderFieldDate("Date", -1L)
            ?.takeIf { it > 0L }
    }.getOrNull().also {
        connection?.disconnect()
    }
}
