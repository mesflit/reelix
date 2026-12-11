package com.mesflit.reelix.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.mesflit.reelix.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink

/**
 * Videoyu kullanıcının kendi hesabındaki `reels-media` reposuna
 * Release asset olarak yükler. Repo ve release yoksa oluşturur.
 */
class MediaUploader(private val api: GitHubApi, private val context: Context) {
    private val resolver: ContentResolver = context.contentResolver

    companion object {
        const val MEDIA_REPO = "reels-media"
        const val RELEASE_TAG = "media"
        const val MAX_BYTES = 200L * 1024 * 1024
        const val MAX_ASSETS_PER_RELEASE = 1000
        const val MAX_IMAGE_BYTES = 15L * 1024 * 1024
    }

    data class VideoInfo(val name: String, val size: Long, val mime: String)

    fun info(uri: Uri): VideoInfo {
        var name = "video"
        var size = -1L
        if (uri.scheme == "file") {
            val f = java.io.File(uri.path.orEmpty())
            return VideoInfo(f.name, f.length(), "video/mp4")
        }
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }
                        ?.let { if (!c.isNull(it)) name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }
                        ?.let { if (!c.isNull(it)) size = c.getLong(it) }
                }
            }
        return VideoInfo(name, size, resolver.getType(uri) ?: "video/mp4")
    }

    suspend fun login(): String {
        val res = api.rest("GET", "/user")
        api.throwIfFailed(res, R.string.err_user_info)
        return res.obj?.str("login") ?: throw appError(500, R.string.err_user_info)
    }

    data class Uploaded(val videoUrl: String, val thumbUrl: String?, val audioUrl: String? = null)

    /** Videoyu, kapak resmini (seçilen kareden) ve varsa ayrılmış ses dosyasını (.m4a) yükler. */
    suspend fun upload(
        uri: Uri,
        login: String,
        audioUri: Uri? = null,
        coverTimeMs: Long = 1_000L,
        onProgress: (Float) -> Unit,
    ): Uploaded {
        val info = info(uri)
        if (info.size <= 0) throw appError(400, R.string.err_video_size_unknown)
        if (info.size > MAX_BYTES) throw appError(400, R.string.err_video_too_big, MAX_BYTES / 1024 / 1024)

        ensureRepo(login)
        val releaseId = ensureRelease(login)

        val ext = when {
            info.mime.contains("webm") -> "webm"
            info.mime.contains("quicktime") -> "mov"
            else -> "mp4"
        }
        val stamp = System.currentTimeMillis()
        val base = "https://uploads.github.com/repos/$login/$MEDIA_REPO/releases/$releaseId/assets?name="

        // Kapak resmi (keşfet ızgarası ve profil için)
        val thumbUrl = runCatching {
            val jpeg = thumbnail(uri, coverTimeMs) ?: return@runCatching null
            api.upload(base + "reel-$stamp.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
                .str("browser_download_url")
        }.getOrNull()

        // Ayrılmış ses dosyası (.m4a): başka videolarda ve fotoğraflarda yeniden kullanım için
        val audioUrl = if (audioUri != null) {
            runCatching {
                val aInfo = info(audioUri)
                if (aInfo.size <= 0 || aInfo.size > MAX_BYTES) return@runCatching null
                val aBody = UriRequestBody(resolver, audioUri, aInfo.size, "audio/mp4".toMediaType()) {}
                api.upload(base + "reel-$stamp.m4a", aBody).str("browser_download_url")
            }.getOrNull()
        } else null

        val body = UriRequestBody(resolver, uri, info.size, info.mime.toMediaType(), onProgress)
        val asset = api.upload(base + "reel-$stamp.$ext", body)
        val videoUrl = asset.str("browser_download_url")
            ?: throw appError(500, R.string.err_upload_link)
        return Uploaded(videoUrl, thumbUrl, audioUrl)
    }

    /**
     * Fotoğraf/GIF yükler, linkini döner.
     * [shrink]: büyük fotoğrafları en fazla 2048 px'e küçültüp JPEG yapar (GIF'lere dokunmaz).
     */
    suspend fun uploadImage(uri: Uri, login: String, shrink: Boolean = false, onProgress: (Float) -> Unit): String {
        val info = info(uri)
        if (shrink && !info.mime.contains("gif")) {
            shrunk(uri)?.let { bytes ->
                ensureRepo(login)
                val releaseId = ensureRelease(login)
                val url = "https://uploads.github.com/repos/$login/$MEDIA_REPO/releases/$releaseId/assets?name=photo-${System.currentTimeMillis()}.jpg"
                onProgress(0.5f)
                val asset = api.upload(url, bytes.toRequestBody("image/jpeg".toMediaType()))
                onProgress(1f)
                return asset.str("browser_download_url") ?: throw appError(500, R.string.err_upload_link)
            }
        }
        if (info.size <= 0) throw appError(400, R.string.err_video_open)
        if (info.size > MAX_IMAGE_BYTES) throw appError(400, R.string.err_image_too_big, MAX_IMAGE_BYTES / 1024 / 1024)
        ensureRepo(login)
        val releaseId = ensureRelease(login)
        val ext = when {
            info.mime.contains("gif") -> "gif"
            info.mime.contains("png") -> "png"
            info.mime.contains("webp") -> "webp"
            else -> "jpg"
        }
        val url = "https://uploads.github.com/repos/$login/$MEDIA_REPO/releases/$releaseId/assets?name=img-${System.currentTimeMillis()}.$ext"
        val asset = api.upload(url, UriRequestBody(resolver, uri, info.size, info.mime.toMediaType(), onProgress))
        return asset.str("browser_download_url") ?: throw appError(500, R.string.err_upload_link)
    }

    /** Gönderinin dosyalarını kullanıcının kendi reels-media deposundan siler (en iyi çaba). */
    suspend fun deleteMedia(login: String, urls: List<String>) {
        val mine = urls.filter { it.contains("/$login/$MEDIA_REPO/", ignoreCase = true) }.toSet()
        if (mine.isEmpty()) return
        val list = api.rest("GET", "/repos/$login/$MEDIA_REPO/releases?per_page=100")
        if (!list.ok) return
        (list.body as? kotlinx.serialization.json.JsonArray).objects()
            .flatMap { it.arr("assets").objects() }
            .filter { it.str("browser_download_url") in mine }
            .forEach { asset ->
                asset.long("id")?.let { id -> runCatching { api.rest("DELETE", "/repos/$login/$MEDIA_REPO/releases/assets/$id") } }
            }
    }

    /** Android 9+: ImageDecoder EXIF yönünü uygular; en uzun kenar 2048 px, JPEG %88. */
    private suspend fun shrunk(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        if (android.os.Build.VERSION.SDK_INT < 28) return@withContext null
        try {
            val src = android.graphics.ImageDecoder.createSource(resolver, uri)
            val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { decoder, imgInfo, _ ->
                val w = imgInfo.size.width
                val h = imgInfo.size.height
                val scale = 2048f / maxOf(w, h)
                if (scale < 1f) decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
            ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
                out.toByteArray()
            }
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun thumbnail(uri: Uri, timeMs: Long = 1_000L): ByteArray? = withContext(Dispatchers.IO) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val frame = mmr.getFrameAtTime(timeMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.frameAtTime ?: return@withContext null
            val scale = 540f / maxOf(frame.width, 1)
            val bmp = if (scale < 1f) {
                Bitmap.createScaledBitmap(frame, 540, (frame.height * scale).toInt().coerceAtLeast(1), true)
            } else frame
            ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
                out.toByteArray()
            }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    suspend fun ensureRepo(login: String) {
        val res = api.rest("GET", "/repos/$login/$MEDIA_REPO")
        if (res.ok) return
        if (res.code != 404) api.throwIfFailed(res, R.string.err_media_repo)
        val created = api.rest(
            "POST", "/user/repos",
            buildJsonObject {
                put("name", JsonPrimitive(MEDIA_REPO))
                put("description", JsonPrimitive("Reelix videos (created automatically by the Reelix app)"))
                put("private", JsonPrimitive(false))
                put("auto_init", JsonPrimitive(true))
                put("has_issues", JsonPrimitive(false))
                put("has_wiki", JsonPrimitive(false))
                put("has_projects", JsonPrimitive(false))
            },
        )
        api.throwIfFailed(created, R.string.err_media_repo)
        delay(2000) // ilk commit'in hazır olması için
    }

    /**
     * Videolar "media", "media-2", "media-3" … release'lerine yüklenir.
     * GitHub bir release'e en fazla 1000 dosya izin veriyor; dolunca sıradakine geçilir.
     */
    private suspend fun ensureRelease(login: String): Long {
        val list = api.rest("GET", "/repos/$login/$MEDIA_REPO/releases?per_page=100")
        api.throwIfFailed(list, R.string.err_release)
        val media = (list.body as? kotlinx.serialization.json.JsonArray).objects()
            .mapNotNull { r ->
                val tag = r.str("tag_name") ?: return@mapNotNull null
                val index = when {
                    tag == RELEASE_TAG -> 1
                    tag.startsWith("$RELEASE_TAG-") -> tag.removePrefix("$RELEASE_TAG-").toIntOrNull()
                    else -> null
                } ?: return@mapNotNull null
                Triple(index, r.long("id") ?: return@mapNotNull null, r.arr("assets")?.size ?: 0)
            }
            .sortedBy { it.first }

        val latest = media.lastOrNull()
        // Video + kapak resmi + ses = 3 dosya; sınıra yaklaşınca yeni release
        if (latest != null && latest.third < MAX_ASSETS_PER_RELEASE - 3) return latest.second

        val next = (latest?.first ?: 0) + 1
        val tag = if (next == 1) RELEASE_TAG else "$RELEASE_TAG-$next"
        var last: GitHubApi.RestResult? = null
        repeat(5) {
            val made = api.rest(
                "POST", "/repos/$login/$MEDIA_REPO/releases",
                buildJsonObject {
                    put("tag_name", JsonPrimitive(tag))
                    put("name", JsonPrimitive(if (next == 1) "Reelix media" else "Reelix media $next"))
                    put("body", JsonPrimitive("Videos uploaded from the Reelix app."))
                },
            )
            made.obj?.long("id")?.takeIf { made.ok }?.let { return it }
            // Başka bir yükleme aynı anda oluşturduysa onu kullan
            val got = api.rest("GET", "/repos/$login/$MEDIA_REPO/releases/tags/$tag")
            got.obj?.long("id")?.takeIf { got.ok }?.let { return it }
            last = made
            delay(2000) // yeni açılan reponun ilk commit'i hazır olsun
        }
        api.throwIfFailed(last!!, R.string.err_release)
        throw appError(500, R.string.err_release)
    }
}

private class UriRequestBody(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val size: Long,
    private val type: MediaType,
    private val onProgress: (Float) -> Unit,
) : RequestBody() {
    override fun contentType() = type
    override fun contentLength() = size
    override fun writeTo(sink: BufferedSink) {
        val input = resolver.openInputStream(uri) ?: throw appError(400, R.string.err_video_open)
        input.use { stream ->
            val buf = ByteArray(64 * 1024)
            var sent = 0L
            var lastPct = -1
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                sink.write(buf, 0, n)
                sent += n
                val pct = (sent * 100 / size).toInt()
                if (pct != lastPct) {
                    lastPct = pct
                    onProgress(sent.toFloat() / size)
                }
            }
        }
    }
}
