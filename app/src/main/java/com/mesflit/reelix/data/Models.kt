package com.mesflit.reelix.data

data class Reel(
    val id: String,
    val number: Int,
    val title: String,
    val caption: String,
    val videoUrl: String?,
    val thumbUrl: String?,
    val url: String,
    val author: String,
    val avatarUrl: String?,
    val createdAt: String,
    val likes: Int,
    val liked: Boolean,
    val comments: Int,
    val closed: Boolean = false,
    /** Fotoğraf gönderisi: resim linkleri (video yerine) */
    val photos: List<String> = emptyList(),
    /** Yaklaşık izlenme: video dosyasının indirilme sayısı (feed.json'dan, ~20 dk gecikmeli) */
    val views: Int = 0,
)

/** Gönderinin durduğu depo ("owner/name"), Discussion linkinden çıkarılır. */
val Reel.repo: String get() = url.substringAfter("github.com/", "").split('/').take(2).joinToString("/")

/** Eski düzen: tüm gönderiler tek akış deposundaydı (reelix-feed). */
val Reel.isLegacy: Boolean get() = repo.isEmpty() || repo.equals(com.mesflit.reelix.BuildConfig.FEED_REPO, ignoreCase = true)

/** Gösterilecek medyası var mı (video veya fotoğraf) */
val Reel.hasMedia: Boolean get() = videoUrl != null || photos.isNotEmpty()

data class Comment(
    val id: String,
    val author: String,
    val avatarUrl: String?,
    val body: String,
    val createdAt: String,
    val likes: Int = 0,
    val liked: Boolean = false,
    /** Yanıtlar (yalnızca üst düzey yorumlarda) */
    val replies: List<Comment> = emptyList(),
    val replyCount: Int = 0,
    /** Bu bir yanıtsa, ait olduğu üst yorumun id'si */
    val parentId: String? = null,
)

data class FeedPage(val reels: List<Reel>, val cursor: String?, val hasNext: Boolean)

data class Profile(
    val login: String,
    val name: String?,
    val avatarUrl: String?,
    val bio: String?,
    val url: String,
    val followers: Int,
    val following: Int,
    val viewerIsFollowing: Boolean,
    val isViewer: Boolean,
)

data class UserHit(val login: String, val name: String?, val avatarUrl: String?)

data class Activity(
    val kind: Kind,
    val actor: String,
    val actorAvatar: String?,
    /** Yorum metni veya tepki emojisi */
    val detail: String,
    val createdAt: String,
    val reel: Reel,
) {
    enum class Kind { LIKE, COMMENT, REACTION }
}

/** Discussion gövdesindeki video linkini bulma / gövde oluşturma kuralları. */
object ReelFormat {
    private val marker = Regex("""<!--\s*reel:(\S+?)\s*-->""")
    private val thumbMarker = Regex("""<!--\s*thumb:(\S+?)\s*-->""")
    private val photoMarker = Regex("""<!--\s*photo:(\S+?)\s*-->""")
    private val attachment = Regex("""https://github\.com/user-attachments/assets/[0-9a-fA-F-]+""")
    private val direct = Regex("""https?://[^\s)"'<>]+?\.(mp4|webm|mov|m4v)(\?[^\s)"'<>]*)?""", RegexOption.IGNORE_CASE)
    private val html = Regex("""<video[^>]*>.*?</video>|<[^>]+>""", RegexOption.DOT_MATCHES_ALL)
    private val mdImage = Regex("""!\[[^\]]*]\([^)]*\)""")
    private val emptyLink = Regex("""\[[^\]]*]\(\s*\)""")
    private val hashtag = Regex("""(?<![\p{L}\p{N}_])#([\p{L}\p{N}_]{2,40})""")

    fun extractVideo(body: String): String? =
        marker.find(body)?.groupValues?.get(1)
            ?: attachment.find(body)?.value
            ?: direct.find(body)?.value

    fun extractThumb(body: String): String? = thumbMarker.find(body)?.groupValues?.get(1)

    /** Sahibi tarafından silinen gönderi işareti; reelix-feed botu bu gönderileri GitHub'dan siler. */
    const val DELETED_MARKER = "<!-- reelix:deleted -->"
    const val DELETED_BODY = "🗑️ This post was deleted by its author.\n\n$DELETED_MARKER"

    fun isDeleted(body: String) = body.contains(DELETED_MARKER)

    /** Gönderi dili (dizinleyici akışı dile göre parçalar) */
    private val langMarker = Regex("""<!--\s*lang:([a-z]{2,3})\s*-->""")
    fun lang(body: String): String? = langMarker.find(body)?.groupValues?.get(1)
    private fun langTag() = "\n<!-- lang:" + (androidx.appcompat.app.AppCompatDelegate.getApplicationLocales()[0] ?: java.util.Locale.getDefault()).language.ifBlank { "en" }.let { if (it == "in") "id" else it } + " -->"

    fun extractPhotos(body: String): List<String> = photoMarker.findAll(body).map { it.groupValues[1] }.toList()

    /** Fotoğraf gönderisi gövdesi: GitHub'da görünen resimler + uygulamanın okuduğu işaretler. */
    fun photoBody(caption: String, photos: List<String>): String = buildString {
        if (caption.isNotBlank()) append(caption.trim()).append("\n\n")
        photos.forEach { append("![photo](").append(it).append(")\n") }
        append("\n")
        photos.forEach { append("<!-- photo:").append(it).append(" -->\n") }
        append(langTag().trim())
    }.trimEnd()

    fun caption(body: String): String = body
        .replace(marker, "")
        .replace(thumbMarker, "")
        .replace(photoMarker, "")
        .replace(langMarker, "")
        .replace(mdImage, "")
        .replace(attachment, "")
        .replace(direct, "")
        .replace(html, "")
        .replace(emptyLink, "")
        .replace("🎬", "")
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
        .trim()

    // Yorumlardaki resimler: ![...](url) veya <img src="url">
    private val commentImage = Regex("""!\[[^\]]*]\((https?://[^)\s]+)\)|<img[^>]*\ssrc="(https?://[^"]+)"[^>]*>""", RegexOption.IGNORE_CASE)

    fun commentImages(body: String): List<String> =
        commentImage.findAll(body).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.distinct().toList()

    fun commentText(body: String): String = body.replace(commentImage, "").trim()

    fun commentBody(text: String, imageUrl: String?): String = buildString {
        append(text.trim())
        if (imageUrl != null) {
            if (isNotEmpty()) append("\n\n")
            append("![image](").append(imageUrl).append(")")
        }
    }

    fun hashtags(text: String): List<String> =
        hashtag.findAll(text).map { it.groupValues[1].lowercase() }.distinct().toList()

    fun body(caption: String, videoUrl: String, thumbUrl: String?): String = buildString {
        if (caption.isNotBlank()) {
            append(caption.trim())
            append("\n\n")
        }
        if (thumbUrl != null) append("[![kapak](").append(thumbUrl).append(")](").append(videoUrl).append(")\n\n")
        append("🎬 ").append(videoUrl).append("\n\n")
        append("<!-- reel:").append(videoUrl).append(" -->")
        if (thumbUrl != null) append("\n<!-- thumb:").append(thumbUrl).append(" -->")
        append(langTag())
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
