package com.mesflit.reelix.data

import com.mesflit.reelix.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Giriş yapmadan izleme için herkese açık akış.
 * reelix-feed reposundaki Action, reelleri GitHub Pages'e feed.json olarak yazar.
 */
class PublicFeed(private val http: OkHttpClient, private val url: String) {

    data class Snapshot(
        val reels: List<Reel>,
        val comments: Map<String, List<Comment>>,
        val users: Map<String, JsonObject>,
        val views: Map<String, Int> = emptyMap(),
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var cache: Snapshot? = null
    private var loadedAt = 0L

    suspend fun get(force: Boolean = false): Snapshot = lock.withLock {
        val c = cache
        if (!force && c != null && System.currentTimeMillis() - loadedAt < 60_000) return c
        val fresh = fetch()
        cache = fresh
        loadedAt = System.currentTimeMillis()
        fresh
    }

    private suspend fun fetch(): Snapshot = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$url?v=${System.currentTimeMillis() / 60_000}")
            .header("User-Agent", "Reelix-Android")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw ApiException(r.code, R.string.err_public_feed, detail = "HTTP ${r.code}")
            val root = json.parseToJsonElement(r.body?.string().orEmpty()) as? JsonObject
                ?: throw appError(r.code, R.string.err_public_feed)
            val comments = HashMap<String, List<Comment>>()
            val reels = root.arr("reels").objects().mapNotNull { n ->
                val id = n.str("id") ?: return@mapNotNull null
                val body = n.str("body").orEmpty()
                if (ReelFormat.isDeleted(body)) return@mapNotNull null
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
                Reel(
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
                    views = n.int("views") ?: 0,
                )
            }
            val users = (root["users"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }?.toMap()
                ?: emptyMap()
            Snapshot(reels, comments, users, reels.associate { it.id to it.views })
        }
    }
}
