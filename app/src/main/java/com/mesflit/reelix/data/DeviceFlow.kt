package com.mesflit.reelix.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * GitHub OAuth Device Flow: uygulama bir kod alır, kullanıcı github.com/login/device
 * sayfasında bu kodu girer, uygulama da onaylanana kadar bekler.
 */
object DeviceFlow {
    const val SCOPE = "public_repo read:user user:follow"

    data class Code(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val interval: Int,
        val expiresIn: Int,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun post(http: OkHttpClient, url: String, form: Map<String, String>): JsonObject =
        withContext(Dispatchers.IO) {
            val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
            val req = Request.Builder().url(url).post(body)
                .header("Accept", "application/json")
                .header("User-Agent", "Reelix-Android")
                .build()
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
                    ?: throw ApiException(r.code, "GitHub giriş yanıtı okunamadı (${r.code})")
                obj
            }
        }

    suspend fun start(http: OkHttpClient, clientId: String): Code {
        val o = post(
            http, "https://github.com/login/device/code",
            mapOf("client_id" to clientId, "scope" to SCOPE),
        )
        o.str("error")?.let { throw ApiException(400, o.str("error_description") ?: it) }
        return Code(
            deviceCode = o.str("device_code") ?: throw ApiException(400, "device_code yok"),
            userCode = o.str("user_code") ?: throw ApiException(400, "user_code yok"),
            verificationUri = o.str("verification_uri") ?: "https://github.com/login/device",
            interval = o.int("interval") ?: 5,
            expiresIn = o.int("expires_in") ?: 900,
        )
    }

    /** Kullanıcı onaylayana kadar bekler, access token döner. */
    suspend fun poll(http: OkHttpClient, clientId: String, code: Code): String {
        var interval = code.interval.coerceAtLeast(5)
        val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val o = post(
                http, "https://github.com/login/oauth/access_token",
                mapOf(
                    "client_id" to clientId,
                    "device_code" to code.deviceCode,
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                ),
            )
            o.str("access_token")?.let { return it }
            when (o.str("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval = (o.int("interval") ?: (interval + 5))
                "expired_token" -> throw ApiException(400, "Kodun süresi doldu, tekrar dene.")
                "access_denied" -> throw ApiException(400, "Giriş reddedildi.")
                "device_flow_disabled" -> throw ApiException(400, "OAuth uygulamasında Device Flow kapalı.")
                else -> throw ApiException(400, o.str("error_description") ?: "Giriş başarısız.")
            }
        }
        throw ApiException(400, "Kodun süresi doldu, tekrar dene.")
    }
}
