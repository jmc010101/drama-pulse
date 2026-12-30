package com.kineticafeel.shortdrama.data.net

import java.security.MessageDigest

/** Drama Chest 接入参数与签名（写死生产配置）。 */
object ApiConfig {

    const val BASE_URL = "https://reel-dev.skylink-gateway.com/api"
    const val APP_ID = "drama-pulse"
    private const val SECRET = "qwejiowqedmgmiohj9tyh8ubxn"

    /** 签名：md5("{appId}--{secret}-{timestamp}")，秒级时间戳（双横线，secret 在前）。 */
    fun sign(timestamp: String): String = md5("$APP_ID--$SECRET-$timestamp")

    private fun md5(input: String): String =
        MessageDigest.getInstance("MD5")
            .digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
