package com.mesflit.reelix.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull

/**
 * Kullanıcının izleme davranışını cihazda saklar (sunucuya gitmez).
 * "Senin için" algoritması bu sinyalleri kullanır.
 */
class InteractionStore(context: Context) {

    data class Entry(
        val author: String,
        var views: Int = 0,
        var bestRatio: Float = 0f, // izlenen süre / video süresi (1'den büyükse tekrar izlenmiş)
        var skips: Int = 0,        // 1.5 sn'den kısa izleyip geçme
        var liked: Boolean = false,
        var commented: Boolean = false,
        var lastSeen: Long = 0L,
    )

    private val prefs = context.getSharedPreferences("interactions", Context.MODE_PRIVATE)
    private val entries: LinkedHashMap<String, Entry> = load()
    private val dead: MutableSet<String> = prefs.getStringSet("dead", emptySet())!!.toMutableSet()

    /** Videosu silinmiş reel: bu cihazda bir daha gösterilmez. */
    @Synchronized
    fun markDead(id: String) {
        if (dead.add(id)) {
            // Sınırsız büyümesin
            if (dead.size > 2000) dead.remove(dead.first())
            prefs.edit().putStringSet("dead", HashSet(dead)).apply()
        }
    }

    @Synchronized
    fun isDead(id: String) = id in dead

    @Synchronized
    fun entry(id: String): Entry? = entries[id]?.copy()

    @Synchronized
    fun recordView(id: String, author: String, elapsedMs: Long, durationMs: Long) {
        if (elapsedMs < 300) return
        val e = entries.getOrPut(id) { Entry(author) }
        e.views++
        e.lastSeen = System.currentTimeMillis()
        if (elapsedMs < 1500) {
            e.skips++
        } else {
            val dur = if (durationMs > 0) durationMs else 15_000L
            e.bestRatio = maxOf(e.bestRatio, elapsedMs.toFloat() / dur)
        }
        save()
    }

    @Synchronized
    fun recordLike(id: String, author: String, liked: Boolean) {
        val e = entries.getOrPut(id) { Entry(author) }
        e.liked = liked
        e.lastSeen = System.currentTimeMillis()
        save()
    }

    @Synchronized
    fun recordComment(id: String, author: String) {
        val e = entries.getOrPut(id) { Entry(author) }
        e.commented = true
        e.lastSeen = System.currentTimeMillis()
        save()
    }

    /** "İlgilenmiyorum": bu gönderi ve yazarı belirgin şekilde geriye düşer. */
    @Synchronized
    fun recordNotInterested(id: String, author: String) {
        val e = entries.getOrPut(id) { Entry(author) }
        e.skips += 3
        e.bestRatio = 0f
        e.lastSeen = System.currentTimeMillis()
        save()
    }

    /** Her gönderinin kullanıcı için ne kadar "olumlu" olduğu. */
    private fun signal(e: Entry): Float {
        var s = 0f
        s += when {
            e.bestRatio >= 1.5f -> 2.0f   // tekrar tekrar izlemiş
            e.bestRatio >= 0.9f -> 1.2f   // sonuna kadar izlemiş
            e.bestRatio >= 0.5f -> 0.5f
            else -> 0f
        }
        if (e.skips > 0 && e.bestRatio < 0.3f) s -= 1.0f * minOf(e.skips, 3)
        if (e.liked) s += 3f
        if (e.commented) s += 2f
        return s
    }

    /** Yazar bazında ilgi puanı (zamanla azalır). */
    @Synchronized
    fun authorAffinity(): Map<String, Float> {
        val now = System.currentTimeMillis()
        val out = HashMap<String, Float>()
        for (e in entries.values) {
            val ageDays = (now - e.lastSeen) / 86_400_000f
            val decay = Math.exp(-ageDays / 14.0).toFloat() // ~2 haftada sönümlenir
            out[e.author] = (out[e.author] ?: 0f) + signal(e) * decay
        }
        return out
    }

    // ---------------------------------------------------------- kalıcılık

    private fun load(): LinkedHashMap<String, Entry> {
        val map = LinkedHashMap<String, Entry>()
        val raw = prefs.getString("data", null) ?: return map
        runCatching {
            Json.parseToJsonElement(raw).let { it as JsonObject }.forEach { (id, v) ->
                val o = v as? JsonObject ?: return@forEach
                map[id] = Entry(
                    author = o.str("a") ?: return@forEach,
                    views = o.int("v") ?: 0,
                    bestRatio = (o["r"] as? JsonPrimitive)?.floatOrNull ?: 0f,
                    skips = o.int("s") ?: 0,
                    liked = o.bool("l") == true,
                    commented = o.bool("c") == true,
                    lastSeen = o.long("t") ?: 0L,
                )
            }
        }
        return map
    }

    private fun save() {
        if (entries.size > MAX_ENTRIES) {
            entries.entries.sortedBy { it.value.lastSeen }
                .take(entries.size - MAX_ENTRIES)
                .map { it.key }
                .forEach { entries.remove(it) }
        }
        val obj = JsonObject(entries.mapValues { (_, e) ->
            buildJsonObject {
                put("a", JsonPrimitive(e.author))
                put("v", JsonPrimitive(e.views))
                put("r", JsonPrimitive(e.bestRatio))
                put("s", JsonPrimitive(e.skips))
                put("l", JsonPrimitive(e.liked))
                put("c", JsonPrimitive(e.commented))
                put("t", JsonPrimitive(e.lastSeen))
            }
        })
        prefs.edit().putString("data", obj.toString()).apply()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        // Ölü video listesi öneri verisi değil, korunur
        prefs.edit().remove("data").apply()
    }

    private companion object {
        const val MAX_ENTRIES = 800
    }
}
