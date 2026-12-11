package com.mesflit.reelix.data

import androidx.annotation.StringRes
import com.mesflit.reelix.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Uygulama hatası. [res] çeviri anahtarı (strings.xml), [detail] sunucudan gelen ek bilgi.
 * Ekrana yazdırmak için: [localizedMessage] (bkz. Errors.kt)
 */
/**
 * Önce telefonun DNS'i; adres çözülemezse (operatör/Özel DNS engeli)
 * Cloudflare DNS-over-HTTPS ile dener.
 */
object FallbackDns : Dns {
    private val doh: DnsOverHttps by lazy {
        DnsOverHttps.Builder()
            .client(OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).build())
            .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
            .bootstrapDnsHosts(
                InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)),
                InetAddress.getByAddress(byteArrayOf(1, 0, 0, 1)),
            )
            .build()
    }

    override fun lookup(hostname: String): List<InetAddress> = try {
        Dns.SYSTEM.lookup(hostname)
    } catch (e: UnknownHostException) {
        try {
            doh.lookup(hostname)
        } catch (_: Exception) {
            throw e
        }
    }
}

class ApiException(
    val code: Int,
    @StringRes val res: Int,
    val args: List<Any> = emptyList(),
    val detail: String? = null,
) : Exception("HTTP $code ${detail.orEmpty()}")

fun appError(code: Int, @StringRes res: Int, vararg args: Any) = ApiException(code, res, args.toList())

// Küçük JSON yardımcıları
fun JsonObject.obj(k: String) = this[k] as? JsonObject
fun JsonObject.arr(k: String) = this[k] as? JsonArray
fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
fun JsonArray?.objects(): List<JsonObject> = this.orEmpty().mapNotNull { it as? JsonObject }

/** GitHub REST + GraphQL istemcisi. */
class GitHubApi(
    private val token: () -> String?,
    /** Kayıtlı anahtar GitHub tarafından reddedildi (401). Parametre: reddedilen istek. */
    private val onUnauthorized: (String) -> Unit = {},
    /** Süresi yaklaşan token'ı istek öncesi sessizce yeniler. */
    private val onEnsureFreshToken: suspend () -> Unit = {},
    /** 401 geldiğinde refresh_token ile yenilemeyi dener; yenilendiyse true döner. */
    private val onRefreshToken: suspend (failedToken: String?) -> Boolean = { false },
) {
    private fun check401(code: Int, tokenOverride: String? = null, what: String = "") {
        if (code == 401 && tokenOverride == null && token() != null) onUnauthorized(what)
    }


    val http: OkHttpClient = OkHttpClient.Builder()
        .dns(FallbackDns)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.MINUTES)
        .build()

    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class RestResult(val code: Int, val body: JsonElement?) {
        val obj: JsonObject? get() = body as? JsonObject
        val ok: Boolean get() = code in 200..299
    }

    private fun Request.Builder.common(tokenOverride: String? = null): Request.Builder {
        header("Accept", "application/vnd.github+json")
        header("X-GitHub-Api-Version", "2022-11-28")
        header("User-Agent", "Reelix-Android")
        (tokenOverride ?: token())?.let { header("Authorization", "Bearer $it") }
        return this
    }

    private fun parse(text: String): JsonElement? =
        if (text.isBlank()) null else runCatching { json.parseToJsonElement(text) }.getOrNull()

    private fun httpError(code: Int, el: JsonElement?, @StringRes what: Int = 0): ApiException {
        val msg = (el as? JsonObject)?.str("message")
        return when {
            code == 401 -> ApiException(code, R.string.err_session)
            code == 403 -> ApiException(code, R.string.err_forbidden, detail = msg)
            what != 0 -> ApiException(code, what, detail = "HTTP $code${msg?.let { ": $it" }.orEmpty()}")
            else -> ApiException(code, R.string.err_github, listOf(code), detail = msg)
        }
    }

    /** [partial]: bazı alanlar hata verse de (ör. olmayan depo) gelen veriyi döndür. */
    suspend fun graphql(query: String, vars: Map<String, Any?> = emptyMap(), partial: Boolean = false): JsonObject =
        withContext(Dispatchers.IO) {
            if (token() != null) onEnsureFreshToken()
            val payload = buildJsonObject {
                put("query", JsonPrimitive(query))
                put("variables", JsonObject(vars.mapValues { (_, v) -> v.toJson() }))
            }.toString()
            var retried = false
            while (true) {
                val usedToken = token()
                val req = Request.Builder()
                    .url("https://api.github.com/graphql")
                    .post(payload.toRequestBody(jsonType))
                    .common()
                    .build()
                val result = http.newCall(req).execute().use { r ->
                    val el = parse(r.body?.string().orEmpty())
                    Triple(r.code, r.isSuccessful, el)
                }
                val (code, ok, el) = result
                if (code == 401 && !retried && usedToken != null && onRefreshToken(usedToken)) {
                    retried = true
                    continue
                }
                check401(code, what = "graphql")
                if (!ok) throw httpError(code, el)
                val obj = el as? JsonObject ?: throw appError(code, R.string.err_empty_response)
                val errors = obj.arr("errors").objects()
                if (errors.isNotEmpty() && !(partial && obj["data"] is JsonObject)) {
                    throw ApiException(200, R.string.err_github, listOf(200), detail = errors.first().str("message"))
                }
                return@withContext obj.obj("data") ?: throw appError(200, R.string.err_empty_response)
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }

    /**
     * Anahtar gerçekten GitHub tarafından iptal edilmiş mi?
     * Yalnızca gerçek GitHub yanıtı (`X-GitHub-Request-Id` başlığı + "Bad credentials") 3 sn arayla
     * iki kez 401 döndürürse iptal nedeni döner; proxy/Wi-Fi/VPN kaynaklı sahte 401'lerde null döner.
     */
    suspend fun tokenRevokedReason(): String? = withContext(Dispatchers.IO) {
        var lastMsg: String? = null
        repeat(2) { attempt ->
            val check = runCatching {
                http.newCall(Request.Builder().url("https://api.github.com/user").get().common().build())
                    .execute().use { r ->
                        val text = r.body?.string().orEmpty()
                        val msg = (parse(text) as? JsonObject)?.str("message")
                        val isGitHub = r.header("X-GitHub-Request-Id") != null
                        Triple(r.code, isGitHub, msg)
                    }
            }.getOrNull() ?: return@withContext null
            val (code, isGitHub, msg) = check
            if (code in 200..299) return@withContext null
            if (code != 401 || !isGitHub) return@withContext null
            if (msg != null && !msg.contains("Bad credentials", ignoreCase = true) && !msg.contains("token", ignoreCase = true)) {
                return@withContext null
            }
            lastMsg = msg ?: "Bad credentials"
            if (attempt == 0) kotlinx.coroutines.delay(3_000)
        }
        lastMsg ?: "Bad credentials"
    }

    suspend fun rest(
        method: String,
        path: String,
        body: JsonObject? = null,
        tokenOverride: String? = null,
    ): RestResult = withContext(Dispatchers.IO) {
        if (tokenOverride == null && token() != null) onEnsureFreshToken()
        val url = if (path.startsWith("http")) path else "https://api.github.com$path"
        val reqBody = body?.toString()?.toRequestBody(jsonType)
            ?: if (method == "GET" || method == "DELETE") null else "".toRequestBody(jsonType)
        var retried = false
        while (true) {
            val usedToken = tokenOverride ?: token()
            val req = Request.Builder().url(url).method(method, reqBody).common(tokenOverride).build()
            val res = http.newCall(req).execute().use { r ->
                RestResult(r.code, parse(r.body?.string().orEmpty()))
            }
            if (res.code == 401 && tokenOverride == null && !retried && usedToken != null && onRefreshToken(usedToken)) {
                retried = true
                continue
            }
            check401(res.code, tokenOverride, "$method ${path.substringBefore('?')}")
            return@withContext res
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    /** uploads.github.com'a dosya yükler. */
    suspend fun upload(url: String, body: RequestBody): JsonObject = withContext(Dispatchers.IO) {
        if (token() != null) onEnsureFreshToken()
        val req = Request.Builder().url(url).post(body).common().build()
        http.newCall(req).execute().use { r ->
            val el = parse(r.body?.string().orEmpty())
            check401(r.code, what = "upload")
            if (!r.isSuccessful) throw httpError(r.code, el)
            el?.jsonObject ?: throw appError(r.code, R.string.err_empty_response)
        }
    }

    fun throwIfFailed(res: RestResult, @StringRes what: Int) {
        if (!res.ok) throw httpError(res.code, res.body, what)
    }
}

private fun Any?.toJson(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Collection<*> -> kotlinx.serialization.json.JsonArray(map { it.toJson() })
    else -> JsonPrimitive(toString())
}
