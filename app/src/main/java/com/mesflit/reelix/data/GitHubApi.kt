package com.mesflit.reelix.data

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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : Exception(message)

// Küçük JSON yardımcıları
fun JsonObject.obj(k: String) = this[k] as? JsonObject
fun JsonObject.arr(k: String) = this[k] as? JsonArray
fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
fun JsonArray?.objects(): List<JsonObject> = this.orEmpty().mapNotNull { it as? JsonObject }

/** GitHub REST + GraphQL istemcisi. */
class GitHubApi(private val token: () -> String?) {

    val http: OkHttpClient = OkHttpClient.Builder()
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

    private fun errorMessage(code: Int, el: JsonElement?): String {
        val msg = (el as? JsonObject)?.str("message")
        return when (code) {
            401 -> "Oturum geçersiz (401). Tekrar giriş yap."
            403 -> "Erişim reddedildi veya istek sınırı aşıldı (403). ${msg.orEmpty()}"
            else -> "GitHub hatası $code: ${msg ?: "bilinmeyen hata"}"
        }
    }

    suspend fun graphql(query: String, vars: Map<String, Any?> = emptyMap()): JsonObject =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("query", JsonPrimitive(query))
                put("variables", JsonObject(vars.mapValues { (_, v) -> v.toJson() }))
            }.toString()
            val req = Request.Builder()
                .url("https://api.github.com/graphql")
                .post(payload.toRequestBody(jsonType))
                .common()
                .build()
            http.newCall(req).execute().use { r ->
                val el = parse(r.body?.string().orEmpty())
                if (!r.isSuccessful) throw ApiException(r.code, errorMessage(r.code, el))
                val obj = el as? JsonObject ?: throw ApiException(r.code, "Boş GraphQL yanıtı")
                val errors = obj.arr("errors").objects()
                if (errors.isNotEmpty()) {
                    throw ApiException(200, errors.first().str("message") ?: "GraphQL hatası")
                }
                obj.obj("data") ?: throw ApiException(200, "GraphQL yanıtında veri yok")
            }
        }

    suspend fun rest(
        method: String,
        path: String,
        body: JsonObject? = null,
        tokenOverride: String? = null,
    ): RestResult = withContext(Dispatchers.IO) {
        val url = if (path.startsWith("http")) path else "https://api.github.com$path"
        val reqBody = body?.toString()?.toRequestBody(jsonType)
            ?: if (method == "GET" || method == "DELETE") null else "".toRequestBody(jsonType)
        val req = Request.Builder().url(url).method(method, reqBody).common(tokenOverride).build()
        http.newCall(req).execute().use { r ->
            RestResult(r.code, parse(r.body?.string().orEmpty()))
        }
    }

    /** uploads.github.com'a dosya yükler. */
    suspend fun upload(url: String, body: RequestBody): JsonObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).post(body).common().build()
        http.newCall(req).execute().use { r ->
            val el = parse(r.body?.string().orEmpty())
            if (!r.isSuccessful) throw ApiException(r.code, errorMessage(r.code, el))
            el?.jsonObject ?: throw ApiException(r.code, "Boş yükleme yanıtı")
        }
    }

    fun throwIfFailed(res: RestResult, what: String) {
        if (!res.ok) throw ApiException(res.code, "$what: ${errorMessage(res.code, res.body)}")
    }
}

private fun Any?.toJson(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    else -> JsonPrimitive(toString())
}
