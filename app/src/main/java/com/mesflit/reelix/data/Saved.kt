package com.mesflit.reelix.data

import android.content.Context
import android.util.Base64
import com.mesflit.reelix.R
import kotlinx.coroutines.CancellationException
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

/** Bir koleksiyon: adı ve içindeki reellerin kimlikleri (en yeni önce). */
data class SavedCollection(val id: String, val name: String, val reelIds: List<String>)

/** Kaydedilenlerin tamamı: bütün kaydedilen reeller (en yeni önce) + koleksiyonlar. */
data class SavedData(
    val items: List<Reel> = emptyList(),
    val collections: List<SavedCollection> = emptyList(),
    /** Profilde en üstte sabitlenen kendi reelleri (en fazla 3) */
    val pinned: List<String> = emptyList(),
) {
    fun reelsOf(c: SavedCollection): List<Reel> {
        val byId = items.associateBy { it.id }
        return c.reelIds.mapNotNull { byId[it] }
    }

    val isEmpty get() = items.isEmpty()
}

/**
 * Kaydedilenler ve koleksiyonlar.
 *
 * Telefonda önbellek tutulur; giriş yapılmışsa kullanıcının kendi reels-media deposundaki
 * collections.json dosyasına eşitlenir. Bu dosya herkese açıktır: başkaları profilinde
 * kaydedilenlerini ve koleksiyonlarını görebilir (giriş yapmadan da).
 */
class SavedStore(private val context: Context, private val api: GitHubApi) {

    companion object {
        const val FILE = "collections.json"
        private const val MAX_ITEMS = 2000
        const val MAX_PINNED = 3
    }

    private val prefs = context.getSharedPreferences("saved", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val syncLock = Mutex()
    private var syncJob: Job? = null

    private val _data = MutableStateFlow(loadLocal())
    val data: StateFlow<SavedData> = _data

    // Eski arayüz uyumluluğu: bütün kaydedilen reeller
    private val _items = MutableStateFlow(_data.value.items)
    val items: StateFlow<List<Reel>> = _items

    fun isSaved(id: String) = _data.value.items.any { it.id == id }

    // ------------------------------------------------------------ değişiklikler

    private fun change(f: (SavedData) -> SavedData) {
        val next = f(_data.value).let { d -> d.copy(items = d.items.take(MAX_ITEMS)) }
        _data.value = next
        _items.value = next.items
        prefs.edit().putString("data", encode(next).toString()).putBoolean("dirty", true).apply()
        scheduleSync()
    }

    fun save(reel: Reel) = change { d ->
        if (d.items.any { it.id == reel.id }) d else d.copy(items = listOf(reel.copy(liked = false)) + d.items)
    }

    /** Kaydedilenlerden çıkarır (bütün koleksiyonlardan da). */
    fun unsave(id: String) = change { d ->
        d.copy(
            items = d.items.filterNot { it.id == id },
            collections = d.collections.map { c -> c.copy(reelIds = c.reelIds - id) },
        )
    }

    fun toggle(reel: Reel): Boolean {
        val saved = isSaved(reel.id)
        if (saved) unsave(reel.id) else save(reel)
        return !saved
    }

    /** Reeli koleksiyona ekler/çıkarır. Eklerken kaydedilmemişse kaydeder. */
    fun toggleInCollection(reel: Reel, collectionId: String) = change { d ->
        val withItem = if (d.items.any { it.id == reel.id }) d else d.copy(items = listOf(reel.copy(liked = false)) + d.items)
        withItem.copy(collections = withItem.collections.map { c ->
            if (c.id != collectionId) c
            else if (reel.id in c.reelIds) c.copy(reelIds = c.reelIds - reel.id)
            else c.copy(reelIds = listOf(reel.id) + c.reelIds)
        })
    }

    /** Yeni koleksiyon oluşturur, kimliğini döner. [first] verilirse içine eklenir. */
    fun createCollection(name: String, first: Reel? = null): String {
        val id = "c" + System.currentTimeMillis().toString(36)
        change { d ->
            val withItem = if (first == null || d.items.any { it.id == first.id }) d
            else d.copy(items = listOf(first.copy(liked = false)) + d.items)
            withItem.copy(collections = listOf(SavedCollection(id, name.trim().take(60), listOfNotNull(first?.id))) + withItem.collections)
        }
        return id
    }

    fun renameCollection(id: String, name: String) = change { d ->
        d.copy(collections = d.collections.map { if (it.id == id) it.copy(name = name.trim().take(60)) else it })
    }

    /** Kendi reelini profile sabitler/kaldırır. Sabitlendiyse true; sınır doluysa null. */
    fun togglePin(reelId: String): Boolean? {
        val d = _data.value
        if (reelId in d.pinned) {
            change { it.copy(pinned = it.pinned - reelId) }
            return false
        }
        if (d.pinned.size >= MAX_PINNED) return null
        change { it.copy(pinned = listOf(reelId) + it.pinned) }
        return true
    }

    fun deleteCollection(id: String) = change { d -> d.copy(collections = d.collections.filterNot { it.id == id }) }

    fun clearLocal() {
        _data.value = SavedData()
        _items.value = emptyList()
        prefs.edit().clear().apply()
    }

    // ------------------------------------------------------------ bulut

    private fun scheduleSync() {
        if (AppGraph.isGuest()) return
        syncJob?.cancel()
        syncJob = scope.launch {
            delay(1500) // art arda değişiklikleri tek yazımda topla
            runCatching { sync() }
        }
    }

    /**
     * Uzak dosyayla eşitler. İlk eşitlemede (bu cihazda henüz yüklenmemiş kayıtlar varsa)
     * iki taraf birleştirilir; sonrasında telefon kaynak kabul edilip dosya yazılır.
     */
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
        val remoteData = remote.obj?.str("content")?.let { b64 ->
            runCatching { decode(String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)) }.getOrNull()
        }
        val local = _data.value
        val firstSync = prefs.getString("synced_login", null) != login
        val dirty = prefs.getBoolean("dirty", false)

        val result = when {
            remoteData == null -> local
            firstSync -> merge(local, remoteData)   // cihazdaki eski kayıtları da koru
            !dirty -> remoteData                     // başka cihazda değişmiş olabilir
            else -> local
        }
        if (result != local) {
            _data.value = result
            _items.value = result.items
            prefs.edit().putString("data", encode(result).toString()).apply()
        }
        if (remoteData == null || result != remoteData) {
            val body = buildJsonObject {
                put("message", JsonPrimitive("Reelix: update saved reels"))
                put("content", JsonPrimitive(Base64.encodeToString(encode(result).toString().toByteArray(), Base64.NO_WRAP)))
                sha?.let { put("sha", JsonPrimitive(it)) }
            }
            api.throwIfFailed(api.rest("PUT", path, body), R.string.err_saved_sync)
        }
        prefs.edit().putString("synced_login", login).putBoolean("dirty", false).apply()
    }

    private fun merge(a: SavedData, b: SavedData): SavedData {
        val items = (a.items + b.items).distinctBy { it.id }
        val cols = LinkedHashMap<String, SavedCollection>()
        (a.collections + b.collections).forEach { c ->
            val old = cols[c.id]
            cols[c.id] = if (old == null) c else old.copy(reelIds = (old.reelIds + c.reelIds).distinct())
        }
        return SavedData(items, cols.values.toList(), (a.pinned + b.pinned).distinct().take(MAX_PINNED))
    }

    /** Başka bir kullanıcının herkese açık kaydedilenleri (giriş gerekmez, API kotası harcamaz). */
    suspend fun loadPublic(login: String): SavedData? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://raw.githubusercontent.com/$login/${MediaUploader.MEDIA_REPO}/HEAD/$FILE?t=${System.currentTimeMillis() / 60_000}")
            .header("User-Agent", "Reelix-Android")
            .build()
        api.http.newCall(req).execute().use { r ->
            if (r.code == 404) return@withContext null
            if (!r.isSuccessful) throw appError(r.code, R.string.err_saved_sync)
            decode(r.body?.string().orEmpty())
        }
    }

    // ------------------------------------------------------------ JSON

    private fun encode(d: SavedData) = buildJsonObject {
        put("version", JsonPrimitive(1))
        put("app", JsonPrimitive("Reelix"))
        put("items", JsonArray(d.items.map { r ->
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
        put("pinned", JsonArray(d.pinned.map { JsonPrimitive(it) }))
        put("collections", JsonArray(d.collections.map { c ->
            buildJsonObject {
                put("id", JsonPrimitive(c.id))
                put("name", JsonPrimitive(c.name))
                put("items", JsonArray(c.reelIds.map { JsonPrimitive(it) }))
            }
        }))
    }

    private fun decode(text: String): SavedData {
        val root = json.parseToJsonElement(text)
        // Eski sürüm: düz liste
        val itemsArr = (root as? JsonObject)?.arr("items") ?: (root as? JsonArray)
        val items = itemsArr.objects().mapNotNull { o ->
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
        val collections = (root as? JsonObject)?.arr("collections").objects().mapNotNull { c ->
            SavedCollection(
                id = c.str("id") ?: return@mapNotNull null,
                name = c.str("name").orEmpty(),
                reelIds = c.arr("items").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            )
        }
        val pinned = (root as? JsonObject)?.arr("pinned").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        return SavedData(items, collections, pinned)
    }

    private fun loadLocal(): SavedData =
        runCatching { prefs.getString("data", null)?.let(::decode) }.getOrNull() ?: SavedData()
}
