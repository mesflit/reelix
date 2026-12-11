package com.mesflit.reelix.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** İzleme geçmişi: sadece bu telefonda, en yeni önce, en fazla [MAX]. */
class HistoryStore(context: Context) {
    companion object {
        const val MAX = 300
    }

    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Reel>> = _items

    fun add(reel: Reel) {
        val next = (listOf(reel.copy(liked = false)) + _items.value.filterNot { it.id == reel.id }).take(MAX)
        _items.value = next
        persist(next)
    }

    fun remove(id: String) {
        val next = _items.value.filterNot { it.id == id }
        _items.value = next
        persist(next)
    }

    fun clear() {
        _items.value = emptyList()
        prefs.edit().clear().apply()
    }

    private fun persist(list: List<Reel>) {
        prefs.edit().putString("data", JsonArray(list.map { it.toSnapshot() }).toString()).apply()
    }

    private fun load(): List<Reel> = runCatching {
        (Json.parseToJsonElement(prefs.getString("data", null) ?: return emptyList()) as JsonArray)
            .mapNotNull { (it as? JsonObject)?.toReelSnapshot() }
    }.getOrDefault(emptyList())
}

/** Reelin küçük, kalıcı kopyası (geçmiş, kaydedilenler). */
fun Reel.toSnapshot(): JsonObject = buildJsonObject {
    put("id", JsonPrimitive(id))
    put("n", JsonPrimitive(number))
    put("ti", JsonPrimitive(title))
    put("c", JsonPrimitive(caption))
    videoUrl?.let { put("v", JsonPrimitive(it)) }
    thumbUrl?.let { put("th", JsonPrimitive(it)) }
    if (photos.isNotEmpty()) put("p", JsonArray(photos.map { JsonPrimitive(it) }))
    put("u", JsonPrimitive(url))
    put("a", JsonPrimitive(author))
    avatarUrl?.let { put("av", JsonPrimitive(it)) }
    put("t", JsonPrimitive(createdAt))
    put("lk", JsonPrimitive(likes))
    put("cm", JsonPrimitive(comments))
    if (views > 0) put("vw", JsonPrimitive(views))
    audioUrl?.let { put("au", JsonPrimitive(it)) }
    audioAuthor?.let { put("aa", JsonPrimitive(it)) }
    audioTitle?.let { put("at", JsonPrimitive(it)) }
    if (audioStartMs > 0) put("as", JsonPrimitive(audioStartMs))
    remix?.let { r ->
        val target = r.repo?.takeIf { it.isNotBlank() } ?: r.author
        put("rx", JsonPrimitive("$target#${r.number}"))
    }
}

fun JsonObject.toReelSnapshot(): Reel? {
    val id = str("id") ?: return null
    val remix = str("rx")?.let { raw -> ReelFormat.extractRemix("<!-- remix:$raw -->") }
    return Reel(
        id = id,
        number = int("n") ?: 0,
        title = str("ti").orEmpty(),
        caption = str("c").orEmpty(),
        videoUrl = str("v"),
        thumbUrl = str("th"),
        url = str("u").orEmpty(),
        author = str("a").orEmpty(),
        avatarUrl = str("av"),
        createdAt = str("t").orEmpty(),
        likes = int("lk") ?: 0,
        liked = false,
        comments = int("cm") ?: 0,
        photos = arr("p").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
        views = int("vw") ?: 0,
        audioUrl = str("au"),
        audioAuthor = str("aa"),
        audioTitle = str("at"),
        audioStartMs = long("as") ?: 0L,
        remix = remix,
    )
}
