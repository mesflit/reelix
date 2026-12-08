package com.mesflit.reelix.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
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
    }

    data class VideoInfo(val name: String, val size: Long, val mime: String)

    fun info(uri: Uri): VideoInfo {
        var name = "video"
        var size = -1L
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
        api.throwIfFailed(res, "Kullanıcı bilgisi alınamadı")
        return res.obj?.str("login") ?: throw ApiException(500, "Kullanıcı adı alınamadı")
    }

    data class Uploaded(val videoUrl: String, val thumbUrl: String?)

    /** Videoyu ve kapak resmini yükler. */
    suspend fun upload(uri: Uri, login: String, onProgress: (Float) -> Unit): Uploaded {
        val info = info(uri)
        if (info.size <= 0) throw ApiException(400, "Video boyutu okunamadı.")
        if (info.size > MAX_BYTES) throw ApiException(400, "Video en fazla ${MAX_BYTES / 1024 / 1024} MB olabilir.")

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
            val jpeg = thumbnail(uri) ?: return@runCatching null
            api.upload(base + "reel-$stamp.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
                .str("browser_download_url")
        }.getOrNull()

        val body = UriRequestBody(resolver, uri, info.size, info.mime.toMediaType(), onProgress)
        val asset = api.upload(base + "reel-$stamp.$ext", body)
        val videoUrl = asset.str("browser_download_url")
            ?: throw ApiException(500, "Yüklenen dosyanın linki alınamadı.")
        return Uploaded(videoUrl, thumbUrl)
    }

    private suspend fun thumbnail(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val frame = mmr.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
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

    private suspend fun ensureRepo(login: String) {
        val res = api.rest("GET", "/repos/$login/$MEDIA_REPO")
        if (res.ok) return
        if (res.code != 404) api.throwIfFailed(res, "Medya reposu kontrol edilemedi")
        val created = api.rest(
            "POST", "/user/repos",
            buildJsonObject {
                put("name", JsonPrimitive(MEDIA_REPO))
                put("description", JsonPrimitive("Reelix videoları (otomatik oluşturuldu)"))
                put("private", JsonPrimitive(false))
                put("auto_init", JsonPrimitive(true))
                put("has_issues", JsonPrimitive(false))
                put("has_wiki", JsonPrimitive(false))
                put("has_projects", JsonPrimitive(false))
            },
        )
        api.throwIfFailed(created, "Medya reposu oluşturulamadı")
        delay(2000) // ilk commit'in hazır olması için
    }

    private suspend fun ensureRelease(login: String): Long {
        var last: GitHubApi.RestResult? = null
        repeat(5) {
            val got = api.rest("GET", "/repos/$login/$MEDIA_REPO/releases/tags/$RELEASE_TAG")
            got.obj?.long("id")?.takeIf { got.ok }?.let { return it }
            val made = api.rest(
                "POST", "/repos/$login/$MEDIA_REPO/releases",
                buildJsonObject {
                    put("tag_name", JsonPrimitive(RELEASE_TAG))
                    put("name", JsonPrimitive("Reelix media"))
                    put("body", JsonPrimitive("Reelix uygulamasından yüklenen videolar."))
                },
            )
            made.obj?.long("id")?.takeIf { made.ok }?.let { return it }
            last = made
            delay(2000)
        }
        api.throwIfFailed(last!!, "Release oluşturulamadı")
        throw ApiException(500, "Release oluşturulamadı")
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
        val input = resolver.openInputStream(uri) ?: throw ApiException(400, "Video açılamadı.")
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
