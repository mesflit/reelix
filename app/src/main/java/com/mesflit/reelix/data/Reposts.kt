package com.mesflit.reelix.data

import android.content.Context
import android.util.Base64
import com.mesflit.reelix.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.Request

/**
 * Yeniden paylaşılanlar (Reposts).
 *
 * Telefonda önbellek tutulur; giriş yapılmışsa kullanıcının kendi reels-media deposundaki
 * `reposts.json` dosyasına eşitlenir. Herkese açıktır: profildeki Repost sekmesinde ve
 * takipçilerin "Takip" akışında görünür.
 */
class RepostStore(private val context: Context, private val api: GitHubApi) {

    companion object {
        const val FILE = "reposts.json"
        private const val MAX_ITEMS = 500
    }

    private val prefs = context.getSharedPreferences("reposts", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val syncLock = Mutex()
    private var syncJob: Job? = null

    private val _items = MutableStateFlow(loadLocal())
    val items: StateFlow<List<Reel>> = _items

    fun isReposted(id: String): Boolean = _items.value.any { it.id == id }

    fun toggle(reel: Reel): Boolean {
        val had = isReposted(reel.id)
        val next = if (had) {
            _items.value.filterNot { it.id == reel.id }
        } else {
            (listOf(reel.copy(liked = false, repostedBy = null)) + _items.value).take(MAX_ITEMS)
        }
        _items.value = next
        prefs.edit().putString("data", encode(next).toString()).putBoolean("dirty", true).apply()
        scheduleSync()
        return !had
    }

    fun clearLocal() {
        _items.value = emptyList()
        prefs.edit().clear().apply()
    }

    private fun scheduleSync() {
        if (AppGraph.isGuest()) return
        syncJob?.cancel()
        syncJob = scope.launch {
            delay(1500)
            runCatching { sync() }
        }
    }

    suspend fun sync() = syncLock.withLock {
        if (AppGraph.isGuest()) return@withLock
        val login = AppGraph.social.me.value ?: AppGraph.repo.viewerLogin()
        val path = "/repos/$login/${MediaUploader.MEDIA_REPO}/contents/$FILE"
        var remote = api.rest("GET", path)
        if (remote.code == 404) {
            AppGraph.uploader(context).ensureRepo(login)
            remote = api.rest("GET", path)
        }
        val sha = remote.obj?.str("sha")
        val remoteList = remote.obj?.str("content")?.let { b64 ->
            runCatching { decode(String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)) }.getOrNull()
        }
        val local = _items.value
        val firstSync = prefs.getString("synced_login", null) != login
        val dirty = prefs.getBoolean("dirty", false)

        val result = when {
            remoteList == null -> local
            firstSync -> (local + remoteList).distinctBy { it.id }.take(MAX_ITEMS)
            !dirty -> remoteList
            else -> local
        }
        if (result != local) {
            _items.value = result
            prefs.edit().putString("data", encode(result).toString()).apply()
        }
        if (remoteList == null || result != remoteList) {
            val body = buildJsonObject {
                put("message", JsonPrimitive("Reelix: update reposts"))
                put("content", JsonPrimitive(Base64.encodeToString(encode(result).toString().toByteArray(), Base64.NO_WRAP)))
                sha?.let { put("sha", JsonPrimitive(it)) }
            }
            api.throwIfFailed(api.rest("PUT", path, body), R.string.err_saved_sync)
        }
        prefs.edit().putString("synced_login", login).putBoolean("dirty", false).apply()
    }

    /** Başka bir kullanıcının herkese açık yeniden paylaşımları (API kotası harcamaz). */
    suspend fun loadPublic(login: String): List<Reel> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://raw.githubusercontent.com/$login/${MediaUploader.MEDIA_REPO}/HEAD/$FILE?t=${System.currentTimeMillis() / 60_000}")
            .header("User-Agent", "Reelix-Android")
            .build()
        api.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@withContext emptyList()
            runCatching { decode(r.body?.string().orEmpty()) }.getOrDefault(emptyList())
        }
    }

    private fun encode(list: List<Reel>) = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("app", JsonPrimitive("Reelix"))
        put("items", JsonArray(list.map { r ->
            buildJsonObject {
                put("id", JsonPrimitive(r.id))
                put("n", JsonPrimitive(r.number))
                put("ti", JsonPrimitive(r.title))
                put("c", JsonPrimitive(r.caption))
                r.videoUrl?.let { put("v", JsonPrimitive(it)) }
                r.thumbUrl?.let { put("th", JsonPrimitive(it)) }
                if (r.photos.isNotEmpty()) put("p", JsonArray(r.photos.map { JsonPrimitive(it) }))
                put("u", JsonPrimitive(r.url))
                put("a", JsonPrimitive(r.author))
                r.avatarUrl?.let { put("av", JsonPrimitive(it)) }
                put("t", JsonPrimitive(r.createdAt))
                put("lk", JsonPrimitive(r.likes))
                put("cm", JsonPrimitive(r.comments))
                r.audioUrl?.let { put("au", JsonPrimitive(it)) }
                r.audioAuthor?.let { put("aa", JsonPrimitive(it)) }
                r.audioTitle?.let { put("at", JsonPrimitive(it)) }
                if (r.audioStartMs > 0) put("as", JsonPrimitive(r.audioStartMs))
                r.remix?.let { rx ->
                    val target = rx.repo?.takeIf { it.isNotBlank() } ?: rx.author
                    put("rx", JsonPrimitive("$target#${rx.number}"))
                }
            }
        }))
    }

    private fun decode(text: String): List<Reel> {
        val root = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        return root.arr("items").objects().mapNotNull { o ->
            Reel(
                id = o.str("id") ?: return@mapNotNull null,
                number = o.int("n") ?: 0,
                title = o.str("ti").orEmpty(),
                caption = o.str("c").orEmpty(),
                videoUrl = o.str("v"),
                thumbUrl = o.str("th"),
                url = o.str("u").orEmpty(),
                author = o.str("a").orEmpty(),
                avatarUrl = o.str("av"),
                createdAt = o.str("t").orEmpty(),
                likes = o.int("lk") ?: 0,
                liked = false,
                comments = o.int("cm") ?: 0,
                photos = o.arr("p").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
                audioUrl = o.str("au"),
                audioAuthor = o.str("aa"),
                audioTitle = o.str("at"),
                audioStartMs = o.long("as") ?: 0L,
                remix = o.str("rx")?.let { raw -> ReelFormat.extractRemix("<!-- remix:$raw -->") },
            )
        }
    }

    private fun loadLocal(): List<Reel> =
        runCatching { prefs.getString("data", null)?.let(::decode) }.getOrNull() ?: emptyList()
}
