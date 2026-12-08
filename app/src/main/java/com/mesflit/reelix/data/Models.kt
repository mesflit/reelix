package com.mesflit.reelix.data

data class Reel(
    val id: String,
    val number: Int,
    val title: String,
    val caption: String,
    val videoUrl: String?,
    val url: String,
    val author: String,
    val avatarUrl: String?,
    val createdAt: String,
    val likes: Int,
    val liked: Boolean,
    val comments: Int,
)

data class Comment(
    val id: String,
    val author: String,
    val avatarUrl: String?,
    val body: String,
    val createdAt: String,
)

data class FeedPage(val reels: List<Reel>, val cursor: String?, val hasNext: Boolean)

/** Discussion gövdesindeki video linkini bulma / gövde oluşturma kuralları. */
object ReelFormat {
    private val marker = Regex("""<!--\s*reel:(\S+?)\s*-->""")
    private val attachment = Regex("""https://github\.com/user-attachments/assets/[0-9a-fA-F-]+""")
    private val direct = Regex("""https?://[^\s)"'<>]+?\.(mp4|webm|mov|m4v)(\?[^\s)"'<>]*)?""", RegexOption.IGNORE_CASE)
    private val html = Regex("""<video[^>]*>.*?</video>|<[^>]+>""", RegexOption.DOT_MATCHES_ALL)
    private val emptyLink = Regex("""!?\[[^\]]*]\(\s*\)""")

    fun extractVideo(body: String): String? =
        marker.find(body)?.groupValues?.get(1)
            ?: attachment.find(body)?.value
            ?: direct.find(body)?.value

    fun caption(body: String): String = body
        .replace(marker, "")
        .replace(attachment, "")
        .replace(direct, "")
        .replace(html, "")
        .replace(emptyLink, "")
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
        .trim()

    fun body(caption: String, videoUrl: String): String = buildString {
        if (caption.isNotBlank()) {
            append(caption.trim())
            append("\n\n")
        }
        append("🎬 ").append(videoUrl).append("\n\n")
        append("<!-- reel:").append(videoUrl).append(" -->")
    }

    fun title(caption: String, login: String): String {
        val first = caption.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return when {
            first.isEmpty() -> "Reel by @$login"
            first.length > 80 -> first.take(77) + "…"
            else -> first
        }
    }
}
