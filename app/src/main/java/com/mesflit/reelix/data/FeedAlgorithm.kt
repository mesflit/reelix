package com.mesflit.reelix.data

import java.time.Duration
import java.time.Instant
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * "Senin için" sıralaması. Tamamen cihazda çalışır.
 *
 * puan = (1 + etkileşim + tazelik + yazar ilgisi + keşif) × görülme cezası
 *
 *  - etkileşim: beğeni + 2×yorum (logaritmik, popüler olanlar ezmesin)
 *  - tazelik:   yeni gönderiler öne çıkar (~3 günde sönümlenir)
 *  - yazar ilgisi: sonuna kadar izlediğin/beğendiğin/yorum yaptığın yazarlar yükselir,
 *                  hızlı geçtiklerin düşer
 *  - keşif:     küçük rastgelelik, akış hep aynı olmasın
 *  - görülme cezası: izlediklerin, hızlı geçtiklerin geriye gider
 * Son olarak aynı yazarın gönderileri art arda gelmesin diye karıştırılır.
 */
object FeedAlgorithm {

    private const val W_ENGAGEMENT = 1.0
    private const val W_FRESH = 1.2
    private const val W_AFFINITY = 1.6
    private const val EXPLORE = 0.35

    fun rank(reels: List<Reel>, store: InteractionStore, seed: Long): List<Reel> {
        if (reels.isEmpty()) return reels
        val affinity = store.authorAffinity()
        val maxAff = affinity.values.maxOfOrNull { kotlin.math.abs(it) }?.coerceAtLeast(3f) ?: 3f
        val rnd = Random(seed)
        val now = Instant.now()

        val scored = reels.map { r -> r to score(r, store, affinity, maxAff, now, rnd) }
            .sortedByDescending { it.second }
            .map { it.first }
        return diversify(scored)
    }

    private fun score(
        r: Reel,
        store: InteractionStore,
        affinity: Map<String, Float>,
        maxAff: Float,
        now: Instant,
        rnd: Random,
    ): Double {
        if (r.videoUrl == null) return -100.0

        val ageHours = runCatching { Duration.between(Instant.parse(r.createdAt), now).toMinutes() / 60.0 }
            .getOrDefault(24.0).coerceAtLeast(0.0)
        val fresh = exp(-ageHours / 72.0)
        val engagement = (ln(1.0 + r.likes + 2.0 * r.comments) / ln(51.0)).coerceAtMost(1.5)
        val aff = ((affinity[r.author] ?: 0f) / maxAff).toDouble().coerceIn(-1.0, 1.0)

        val base = 1.0 +
            W_ENGAGEMENT * engagement +
            W_FRESH * fresh +
            W_AFFINITY * aff +
            rnd.nextDouble() * EXPLORE

        val e = store.entry(r.id)
        val seenPenalty = when {
            e == null -> 1.0
            e.skips > 0 && e.bestRatio < 0.3f -> 0.1
            e.bestRatio >= 0.9f || e.liked -> 0.2
            else -> 0.5
        }
        return base.coerceAtLeast(0.05) * seenPenalty
    }

    /** Keşfet için popüler sıralama: etkileşim ağırlıklı, tazelikle dengelenmiş. */
    fun trending(reels: List<Reel>): List<Reel> {
        val now = Instant.now()
        return reels.filter { it.videoUrl != null }.sortedByDescending { r ->
            val ageHours = runCatching { Duration.between(Instant.parse(r.createdAt), now).toMinutes() / 60.0 }
                .getOrDefault(24.0).coerceAtLeast(0.0)
            (r.likes + 2.0 * r.comments + 1.0) / Math.pow(ageHours + 2.0, 1.2)
        }
    }

    /** Gönderilerdeki en çok kullanılan etiketler. */
    fun topHashtags(reels: List<Reel>, limit: Int = 12): List<String> =
        reels.flatMap { ReelFormat.hashtags(it.caption) }
            .groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
            .take(limit).map { it.key }

    /** Aynı yazar en az 2 gönderi arayla gelsin. */
    private fun diversify(sorted: List<Reel>): List<Reel> {
        val remaining = sorted.toMutableList()
        val out = ArrayList<Reel>(sorted.size)
        while (remaining.isNotEmpty()) {
            val recent = out.takeLast(2).map { it.author }.toSet()
            val idx = remaining.indexOfFirst { it.author !in recent }.takeIf { it >= 0 } ?: 0
            out += remaining.removeAt(idx)
        }
        return out
    }
}
