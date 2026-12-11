package com.mesflit.reelix.data

import com.mesflit.reelix.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Herkese açık, parçalı akış dizini (GitHub Pages).
 *
 * reelix-feed'deki dizinleyici Action, tüm kullanıcıların depolarındaki gönderileri toplar ve
 * küçük parçalar halinde yayınlar:
 *  - manifest.json   → hangi parçaların güncel olduğu + engellenenler (küçük, her açılışta yenilenir)
 *  - s/<özet>.json   → içerik özetiyle adlandırılan parçalar; değişmez, bir kez indirilip önbellekte kalır
 *
 * Böylece her açılışta sadece birkaç KB'lık manifest indirilir, GitHub Pages trafiği düşük kalır.
 * Dizinleyici henüz yoksa eski tek dosyalı feed.json'a düşer.
 */
class PublicFeed(http: OkHttpClient, private val baseUrl: String, cacheDir: File) {

    data class Manifest(
        val generated: String,
        val recent: String?,
        val langs: Map<String, String>,
        val days: List<String>,
        val users: String?,
        val blockedUsers: Set<String>,
        val blockedPosts: Set<String>,
        /** Paylaşımdan sonra yorum atılan "Reelix ping" tartışması (dizinleyiciyi hemen tetikler) */
        val ping: String? = null,
        /** Eski düzen: sadece feed.json var */
        val legacy: Boolean = false,
    )

    private val http = http.newBuilder()
        .cache(Cache(File(cacheDir, "feed-index"), 30L * 1024 * 1024))
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var manifest: Manifest? = null
    private var manifestAt = 0L

    private val shards = ConcurrentHashMap<String, List<Reel>>()
    private val comments = ConcurrentHashMap<String, List<Comment>>()
    private val views = ConcurrentHashMap<String, Int>()
    private val users = ConcurrentHashMap<String, JsonObject>()
    private var usersLoaded: String? = null

    suspend fun manifest(force: Boolean = false): Manifest = lock.withLock {
        val m = manifest
        if (!force && m != null && System.currentTimeMillis() - manifestAt < 60_000) return m
        val fresh = runCatching { fetchManifest() }.getOrElse { e ->
            // Ağ yoksa eldeki (veya disk önbelleğindeki) manifest ile devam
            m ?: runCatching { fetchManifest(offline = true) }.getOrNull() ?: throw e
        }
        manifest = fresh
        manifestAt = System.currentTimeMillis()
        fresh
    }

    private suspend fun get(path: String, revalidate: Boolean, offline: Boolean = false): Pair<Int, String?> =
        withContext(Dispatchers.IO) {
            val req = Request.Builder()
                .url(baseUrl + path)
                .header("User-Agent", "Reelix-Android")
                .apply {
                    when {
                        offline -> cacheControl(CacheControl.FORCE_CACHE)
                        // ETag ile koşullu istek: değişmediyse 304, gövde indirilmez
                        revalidate -> cacheControl(CacheControl.Builder().noCache().build())
                    }
                }
                .build()
            http.newCall(req).execute().use { r -> r.code to (if (r.isSuccessful) r.body?.string() else null) }
        }

    private suspend fun fetchManifest(offline: Boolean = false): Manifest {
        val (code, text) = get("manifest.json", revalidate = true, offline = offline)
        if (code == 404 && !offline) return Manifest("", "feed.json", emptyMap(), emptyList(), null, emptySet(), emptySet(), legacy = true)
        if (text == null) throw ApiException(code, R.string.err_public_feed, detail = "HTTP $code")
        val o = json.parseToJsonElement(text) as? JsonObject ?: throw appError(code, R.string.err_public_feed)
        val blocked = o.obj("blocked")
        fun strings(a: kotlinx.serialization.json.JsonArray?) =
            a.orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        return Manifest(
            generated = o.str("generated").orEmpty(),
            recent = o.str("recent"),
            langs = o.obj("langs")?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { k to it } }?.toMap().orEmpty(),
            days = o.arr("days").objects().mapNotNull { it.str("f") },
            users = o.str("users"),
            blockedUsers = strings(blocked?.arr("users")).map { it.lowercase() }.toSet(),
            blockedPosts = strings(blocked?.arr("posts")).toSet(),
            ping = o.str("ping"),
        )
    }

    /** Bir parçayı indirir (içerik özetli dosyalar değişmez; ikinci kez ağa çıkılmaz). */
    private suspend fun shard(path: String): List<Reel> {
        shards[path]?.let { return it }
        val legacy = path == "feed.json"
        val (code, text) = get(if (legacy) "$path?v=${System.currentTimeMillis() / 60_000}" else path, revalidate = false)
        if (code == 404 && !legacy) throw StaleIndex()
        if (text == null) throw ApiException(code, R.string.err_public_feed, detail = "HTTP $code")
        val root = json.parseToJsonElement(text) as? JsonObject ?: throw appError(code, R.string.err_public_feed)
        val list = root.arr("reels").objects().mapNotNull(::parse)
        (root["users"] as? JsonObject)?.forEach { (k, v) -> (v as? JsonObject)?.let { users[k] = it } }
        shards[path] = list
        return list
    }

    private fun parse(n: JsonObject): Reel? {
        val id = n.str("id") ?: return null
        val body = n.str("body").orEmpty()
        if (ReelFormat.isDeleted(body)) return null
        fun comment(c: JsonObject, parent: String?): Comment? {
            val cid = c.str("id") ?: return null
            return Comment(
                id = cid,
                author = c.str("author") ?: "ghost",
                avatarUrl = c.str("avatarUrl"),
                body = c.str("body").orEmpty(),
                createdAt = c.str("createdAt").orEmpty(),
                likes = c.int("likes") ?: 0,
                parentId = parent,
            )
        }
        comments[id] = n.arr("recentComments").objects().mapNotNull { c ->
            val top = comment(c, null) ?: return@mapNotNull null
            val rs = c.arr("replies").objects().mapNotNull { comment(it, top.id) }
            top.copy(replies = rs, replyCount = rs.size)
        }
        val v = n.int("views") ?: 0
        if (v > 0) views[id] = v
        return Reel(
            id = id,
            number = n.int("number") ?: 0,
            title = n.str("title").orEmpty(),
            caption = ReelFormat.caption(body).ifBlank { n.str("title").orEmpty() },
            videoUrl = ReelFormat.extractVideo(body),
            thumbUrl = ReelFormat.extractThumb(body) ?: ReelFormat.extractPhotos(body).firstOrNull(),
            photos = ReelFormat.extractPhotos(body),
            url = n.str("url").orEmpty(),
            author = n.str("author") ?: "ghost",
            avatarUrl = n.str("avatarUrl"),
            createdAt = n.str("createdAt").orEmpty(),
            likes = n.int("likes") ?: 0,
            liked = false,
            comments = n.int("comments") ?: 0,
            views = v,
            audioUrl = ReelFormat.extractAudio(body),
            audioAuthor = ReelFormat.extractAudioAuthor(body),
            audioTitle = ReelFormat.extractAudioTitle(body),
            audioStartMs = ReelFormat.extractAudioStart(body),
            poll = ReelFormat.extractPollSpec(body)?.let { (q, opts) ->
                val pv = n.obj("pollVotes")
                ReelPoll(
                    question = q,
                    options = opts.mapIndexed { i, text ->
                        val code = ReelFormat.POLL_REACTIONS[i]
                        PollOption(text, code, votes = pv?.int(code) ?: 0)
                    },
                )
            },
            remix = ReelFormat.extractRemix(body),
        )
    }

    /** Dizin yeniden yayınlandı, eski parça adları geçersiz */
    private class StaleIndex : Exception()

    /** Parça bulunamazsa manifest tazelenip bir kez daha denenir. */
    private suspend fun <T> fresh(block: suspend () -> T): T = try {
        block()
    } catch (e: StaleIndex) {
        manifest(force = true)
        try {
            block()
        } catch (e2: StaleIndex) {
            throw appError(404, R.string.err_public_feed)
        }
    }

    fun isBlocked(r: Reel): Boolean {
        val m = manifest ?: return false
        return r.author.lowercase() in m.blockedUsers || r.id in m.blockedPosts || r.url in m.blockedPosts
    }

    fun isBlockedUser(login: String) = manifest?.blockedUsers?.contains(login.lowercase()) == true

    /**
     * Tarihe göre sıralı akış: önce "son gönderiler" parçası, gerekirse gün parçaları
     * sırayla eklenir. En az [min] gönderi (veya hepsi) döner.
     */
    suspend fun chrono(min: Int): Pair<List<Reel>, Boolean> = fresh { chronoInner(min) }

    private suspend fun chronoInner(min: Int): Pair<List<Reel>, Boolean> {
        val m = manifest()
        val seen = HashSet<String>()
        val out = ArrayList<Reel>()
        fun add(list: List<Reel>) = list.forEach { if (seen.add(it.id) && !isBlocked(it)) out += it }
        m.recent?.let { add(shard(it)) }
        var i = 0
        while (out.size < min && i < m.days.size) {
            add(shard(m.days[i]))
            i++
        }
        out.sortByDescending { it.createdAt }
        return out to (out.size > min || i < m.days.size)
    }

    /** Dile göre son gönderiler ("Senin İçin" havuzu). */
    suspend fun lang(code: String): List<Reel> {
        return runCatching { fresh { manifest().langs[code]?.let { shard(it) }.orEmpty() } }.getOrDefault(emptyList()).filterNot(::isBlocked)
    }

    /** Şimdiye kadar indirilmiş tüm gönderiler (arama için). */
    suspend fun loaded(minDays: Int = 7): List<Reel> {
        chrono(0)
        val m = manifest()
        m.days.take(minDays).forEach { d -> runCatching { fresh { shard(d) } } }
        return shards.values.flatten().distinctBy { it.id }.filterNot(::isBlocked).sortedByDescending { it.createdAt }
    }

    suspend fun users(): Map<String, JsonObject> {
        val m = manifest()
        val path = m.users
        if (path != null && usersLoaded != path) {
            runCatching { fresh { shard(manifest().users ?: path) } }.onSuccess { usersLoaded = manifest().users }
        }
        if (m.legacy) m.recent?.let { runCatching { shard(it) } }
        return users
    }

    fun comments(id: String): List<Comment>? = comments[id]
    fun views(id: String): Int? = views[id]
}
