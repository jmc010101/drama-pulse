package com.kineticafeel.shortdrama.data.net

import okhttp3.Interceptor
import okhttp3.Response

/** 给每个请求注入 ApplicationId / Timestamp / Sign 三个签名头。 */
class SignInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val ts = (System.currentTimeMillis() / 1000).toString()
        val signed = chain.request().newBuilder()
            .header("ApplicationId", ApiConfig.APP_ID)
            .header("Timestamp", ts)
            .header("Sign", ApiConfig.sign(ts))
            .header("Accept", "application/json")
            .build()
        return chain.proceed(signed)
    }
}
