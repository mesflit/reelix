package com.mesflit.reelix.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.mesflit.reelix.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Yüklemeden önce videoyu kırpar ve/veya sıkıştırır (cihaz içinde, Media3 Transformer). */
object VideoEditor {
    /** Sıkıştırmada kısa kenar hedefi (720p) ve bit hızı (kısa dikey videolar için yeterli, trafiği düşük tutar) */
    private const val SHORT_SIDE = 720
    private const val BITRATE = 1_600_000
    /** 50/60 FPS videolar için (iki kat kare, akıcılık korunur) */
    private const val BITRATE_HIGH_FPS = 2_400_000
    /** 90/120/240 FPS videolar sıkıştırırken 60'a indirilir */
    private const val MAX_FPS = 60f

    data class Meta(val durationMs: Long, val width: Int, val height: Int, val fps: Float = 0f)

    /** Videonun kare hızı (bilinmiyorsa 0) */
    private fun frameRate(context: Context, uri: Uri): Float = runCatching {
        val ex = android.media.MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }
                .firstOrNull { it.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.let { f ->
                    if (!f.containsKey(android.media.MediaFormat.KEY_FRAME_RATE)) 0f
                    else runCatching { f.getInteger(android.media.MediaFormat.KEY_FRAME_RATE).toFloat() }
                        .getOrElse { f.getFloat(android.media.MediaFormat.KEY_FRAME_RATE) }
                } ?: 0f
        } finally {
            ex.release()
        }
    }.getOrDefault(0f)

    fun meta(context: Context, uri: Uri): Meta? = runCatching {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(context, uri)
            val d = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            Meta(d, w, h, frameRate(context, uri))
        } finally {
            m.release()
        }
    }.getOrNull()

    /**
     * [startMs]..[endMs] aralığını alır; [compress] açıksa 720p/2.5 Mbps H.264'e indirir.
     * Çıktı önbellekteki geçici bir mp4 dosyasıdır.
     */
    @kotlin.OptIn(UnstableApi::class)
    suspend fun export(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        compress: Boolean,
        onProgress: (Float) -> Unit,
    ): Uri = withContext(Dispatchers.Main) {
        val out = File(context.cacheDir, "edit").apply { mkdirs() }.let { dir ->
            dir.listFiles()?.forEach { it.delete() }
            File(dir, "reel-${System.currentTimeMillis()}.mp4")
        }
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .apply { if (endMs > startMs) setEndPositionMs(endMs) }
            .build()
        val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()
        val meta = meta(context, uri)
        val fps = meta?.fps ?: 0f
        val video = ArrayList<androidx.media3.common.Effect>()
        if (compress && meta != null && minOf(meta.width, meta.height) > SHORT_SIDE) {
            val scale = SHORT_SIDE.toFloat() / minOf(meta.width, meta.height)
            // Kodlayıcılar çift boyut ister
            val w = ((meta.width * scale).toInt() / 2) * 2
            val h = ((meta.height * scale).toInt() / 2) * 2
            video += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
        }
        // Yüksek kare hızlı (ağır çekim kaydı vb.) videolar 60 FPS'e indirilir; 24-60 FPS aynen kalır
        if (compress && fps > MAX_FPS + 1) {
            video += androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(MAX_FPS)
        }
        val effects = if (video.isEmpty()) Effects.EMPTY else Effects(emptyList(), video)
        val bitrate = if (fps > 40f) BITRATE_HIGH_FPS else BITRATE
        val edited = EditedMediaItem.Builder(item).setEffects(effects).build()

        val builder = Transformer.Builder(context)
        if (compress) {
            builder.setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(
                    DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                        .setEnableFallback(true)
                        .build(),
                )
        }

        suspendCancellableCoroutine { cont ->
            var poll: kotlinx.coroutines.Job? = null
            val transformer = builder.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    poll?.cancel()
                    onProgress(1f)
                    if (cont.isActive) cont.resume(Uri.fromFile(out))
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    poll?.cancel()
                    out.delete()
                    if (cont.isActive) cont.resumeWithException(
                        ApiException(0, R.string.err_video_process, detail = exportException.message),
                    )
                }
            }).build()
            transformer.start(edited, out.absolutePath)
            val holder = ProgressHolder()
            poll = kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch {
                while (true) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress / 100f)
                    }
                    delay(250)
                }
            }
            cont.invokeOnCancellation {
                poll?.cancel()
                transformer.cancel()
                out.delete()
            }
        }
    }
}
