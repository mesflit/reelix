package com.mesflit.reelix.data

/** Bir gönderide kullanılan ses (orijinal video sesi veya başka bir videodan alınan ses). */
data class AudioTrack(
    /** Ses dosyasının URL'si (.m4a veya eski videolarda .mp4). Aynı zamanda sesin benzersiz kimliği. */
    val url: String,
    /** Sesi ilk paylaşan kullanıcı */
    val author: String,
    /** Kullanıcının verdiği özel ses adı (null ise "Orijinal ses · @author" gösterilir) */
    val title: String? = null,
    /** Fotoğraf gönderilerinde sesin başlangıç noktası (ms) */
    val startMs: Long = 0L,
    /** Kapak/avatar resmi (dönen plak ve ses sayfası için) */
    val coverUrl: String? = null,
    /** Bu gönderi sesin orijinal sahibi mi? */
    val isOriginal: Boolean = true,
)

/** Ses seçici listesinde gösterilen ses özeti. */
data class AudioSummary(
    val track: AudioTrack,
    val useCount: Int,
    val sampleReel: Reel,
)

/** Gönderi içi anket seçeneği (GitHub Discussion tepkisiyle oylanır). */
data class PollOption(
    val text: String,
    val reaction: String,
    val votes: Int = 0,
    val voted: Boolean = false,
)

/** Gönderi içi anket (2-4 seçenek). */
data class ReelPoll(
    val question: String,
    val options: List<PollOption>,
) {
    val totalVotes: Int get() = options.sumOf { it.votes }
    val votedIndex: Int get() = options.indexOfFirst { it.voted }
}

/** Düet / Remix kaynak bilgisi. */
data class RemixRef(
    val author: String,
    val repo: String?,
    val number: Int,
)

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
    /** Kullanılan ses URL'si (null = belirtilmemiş/eski video, "none" = sessiz video) */
    val audioUrl: String? = null,
    /** Başka bir gönderinin sesi kullanıldıysa orijinal ses sahibi */
    val audioAuthor: String? = null,
    /** Sese verilen özel ad (isteğe bağlı) */
    val audioTitle: String? = null,
    /** Sesin başlangıç noktası (ms, fotoğraf gönderileri için) */
    val audioStartMs: Long = 0L,
    /** Gönderi içi anket (isteğe bağlı) */
    val poll: ReelPoll? = null,
    /** Düet / Remix yapılan kaynak gönderi */
    val remix: RemixRef? = null,
    /** Takip akışında bir kullanıcı bu reeli yeniden paylaştıysa onun kullanıcı adı */
    val repostedBy: String? = null,
)

/** Gönderinin durduğu depo ("owner/name"), Discussion linkinden çıkarılır. */
val Reel.repo: String get() = url.substringAfter("github.com/", "").split('/').take(2).joinToString("/")

/** Eski düzen: tüm gönderiler tek akış deposundaydı (reelix-feed). */
val Reel.isLegacy: Boolean get() = repo.isEmpty() || repo.equals(com.mesflit.reelix.BuildConfig.FEED_REPO, ignoreCase = true)

/** Gösterilecek medyası var mı (video veya fotoğraf) */
val Reel.hasMedia: Boolean get() = videoUrl != null || photos.isNotEmpty()

/** Gönderinin çözümlenmiş ses bilgisi (sessiz video veya sessiz fotoğraf için null). */
val Reel.audio: AudioTrack?
    get() {
        val raw = audioUrl
        if (raw == ReelFormat.AUDIO_NONE) return null
        if (raw != null) {
            val isOrig = audioAuthor == null && videoUrl != null
            val owner = audioAuthor ?: author
            return AudioTrack(
                url = raw,
                author = owner,
                title = audioTitle?.takeIf { it.isNotBlank() },
                startMs = audioStartMs.coerceAtLeast(0L),
                coverUrl = if (isOrig) (avatarUrl ?: thumbUrl) else "https://github.com/$owner.png",
                isOriginal = isOrig,
            )
        }
        // Geriye dönük uyumluluk: eski videolarda ses işareti yok, videonun kendisi ses kaynağıdır
        val vid = videoUrl ?: return null
        return AudioTrack(
            url = vid,
            author = author,
            title = null,
            startMs = 0L,
            coverUrl = avatarUrl ?: thumbUrl,
            isOriginal = true,
        )
    }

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
    private val audioMarker = Regex("""<!--\s*audio:(\S+?)\s*-->""")
    private val audioAuthorMarker = Regex("""<!--\s*audio-author:([^\s>]+?)\s*-->""")
    private val audioTitleMarker = Regex("""<!--\s*audio-title:(.+?)\s*-->""")
    private val audioStartMarker = Regex("""<!--\s*audio-start:(\d+)\s*-->""")
    private val pollMarker = Regex("""<!--\s*poll:(.+?)\s*-->""")
    private val remixMarker = Regex("""<!--\s*remix:([^\s>]+?)\s*-->""")
    const val AUDIO_NONE = "none"
    val POLL_REACTIONS = listOf("THUMBS_UP", "LAUGH", "HOORAY", "ROCKET")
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

    fun extractAudio(body: String): String? = audioMarker.find(body)?.groupValues?.get(1)
    fun extractAudioAuthor(body: String): String? = audioAuthorMarker.find(body)?.groupValues?.get(1)
    fun extractAudioTitle(body: String): String? = audioTitleMarker.find(body)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    fun extractAudioStart(body: String): Long = audioStartMarker.find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    /** Anket tanımını (soru + seçenekler) ayıklar; oy sayıları GraphQL reactionGroups'tan eklenir. */
    fun extractPollSpec(body: String): Pair<String, List<String>>? {
        val raw = pollMarker.find(body)?.groupValues?.get(1)?.trim() ?: return null
        val parts = raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        return parts[0] to parts.drop(1).take(POLL_REACTIONS.size)
    }

    /** Düet / Remix kaynağını ayıklar: `author/repo#number` veya `author#number`. */
    fun extractRemix(body: String): RemixRef? {
        val raw = remixMarker.find(body)?.groupValues?.get(1)?.trim() ?: return null
        val num = raw.substringAfterLast('#', "").toIntOrNull() ?: return null
        val left = raw.substringBeforeLast('#')
        return if ('/' in left) {
            val owner = left.substringBefore('/')
            RemixRef(author = owner, repo = left, number = num)
        } else {
            RemixRef(author = left, repo = null, number = num)
        }
    }

    private fun cleanPollPart(raw: String): String = raw
        .replace(Regex("[\r\n\t]+"), " ")
        .replace("|", "/")
        .replace("-->", "")
        .replace("<!--", "")
        .trim()
        .take(80)

    private fun StringBuilder.appendPollAndRemix(
        pollQuestion: String?,
        pollOptions: List<String>,
        remix: RemixRef?,
    ) {
        val q = pollQuestion?.let(::cleanPollPart).orEmpty()
        val opts = pollOptions.map(::cleanPollPart).filter { it.isNotEmpty() }.take(POLL_REACTIONS.size)
        if (q.isNotEmpty() && opts.size >= 2) {
            append("\n<!-- poll:").append(q).append('|').append(opts.joinToString("|")).append(" -->")
        }
        if (remix != null && remix.number > 0) {
            val target = remix.repo?.takeIf { it.isNotBlank() } ?: remix.author
            append("\n<!-- remix:").append(target).append('#').append(remix.number).append(" -->")
        }
    }

    fun cleanAudioTitle(raw: String?): String? = raw
        ?.replace(Regex("[\r\n\t]+"), " ")
        ?.replace("-->", "")
        ?.replace("<!--", "")
        ?.trim()
        ?.take(60)
        ?.takeIf { it.isNotEmpty() }

    private fun StringBuilder.appendAudioTags(
        audioUrl: String?,
        audioAuthor: String?,
        audioTitle: String?,
        audioStartMs: Long = 0L,
    ) {
        if (audioUrl == null) return
        append("\n<!-- audio:").append(audioUrl).append(" -->")
        if (audioUrl != AUDIO_NONE) {
            if (!audioAuthor.isNullOrBlank()) append("\n<!-- audio-author:").append(audioAuthor.trim()).append(" -->")
            cleanAudioTitle(audioTitle)?.let { append("\n<!-- audio-title:").append(it).append(" -->") }
            if (audioStartMs > 0L) append("\n<!-- audio-start:").append(audioStartMs).append(" -->")
        }
    }

    /** Fotoğraf gönderisi gövdesi: GitHub'da görünen resimler + uygulamanın okuduğu işaretler. */
    fun photoBody(
        caption: String,
        photos: List<String>,
        audioUrl: String? = null,
        audioAuthor: String? = null,
        audioTitle: String? = null,
        audioStartMs: Long = 0L,
        pollQuestion: String? = null,
        pollOptions: List<String> = emptyList(),
    ): String = buildString {
        if (caption.isNotBlank()) append(caption.trim()).append("\n\n")
        photos.forEach { append("![photo](").append(it).append(")\n") }
        append("\n")
        photos.forEach { append("<!-- photo:").append(it).append(" -->\n") }
        append(langTag().trim())
        appendAudioTags(audioUrl, audioAuthor, audioTitle, audioStartMs)
        appendPollAndRemix(pollQuestion, pollOptions, null)
    }.trimEnd()

    fun caption(body: String): String = body
        .replace(marker, "")
        .replace(thumbMarker, "")
        .replace(photoMarker, "")
        .replace(audioMarker, "")
        .replace(audioAuthorMarker, "")
        .replace(audioTitleMarker, "")
        .replace(audioStartMarker, "")
        .replace(pollMarker, "")
        .replace(remixMarker, "")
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

    fun body(
        caption: String,
        videoUrl: String,
        thumbUrl: String?,
        audioUrl: String? = null,
        audioAuthor: String? = null,
        audioTitle: String? = null,
        pollQuestion: String? = null,
        pollOptions: List<String> = emptyList(),
        remix: RemixRef? = null,
    ): String = buildString {
        if (caption.isNotBlank()) {
            append(caption.trim())
            append("\n\n")
        }
        if (thumbUrl != null) append("[![kapak](").append(thumbUrl).append(")](").append(videoUrl).append(")\n\n")
        append("🎬 ").append(videoUrl).append("\n\n")
        append("<!-- reel:").append(videoUrl).append(" -->")
        if (thumbUrl != null) append("\n<!-- thumb:").append(thumbUrl).append(" -->")
        appendAudioTags(audioUrl, audioAuthor, audioTitle)
        appendPollAndRemix(pollQuestion, pollOptions, remix)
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
