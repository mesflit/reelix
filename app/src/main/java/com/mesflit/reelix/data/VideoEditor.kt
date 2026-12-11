package com.mesflit.reelix.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Yüklemeden önce videoyu kırpar, sıkıştırır, sesini ayırır ve/veya harici sesle miksler (Media3 Transformer). */
object VideoEditor {
    /** Sıkıştırmada kısa kenar hedefi (720p) ve bit hızı (kısa dikey videolar için yeterli, trafiği düşük tutar) */
    private const val SHORT_SIDE = 720
    private const val BITRATE = 1_600_000
    /** 50/60 FPS videolar için (iki kat kare, akıcılık korunur) */
    private const val BITRATE_HIGH_FPS = 2_400_000
    /** 90/120/240 FPS videolar sıkıştırırken 60'a indirilir */
    private const val MAX_FPS = 60f

    data class Meta(val durationMs: Long, val width: Int, val height: Int, val fps: Float = 0f, val hasAudio: Boolean = true)

    /** Videoya eklenecek harici ses ve mikser ayarları. */
    data class OverlayAudio(
        val localUri: Uri,
        val startMs: Long = 0L,
        val originalVolume: Float = 0f,
        val overlayVolume: Float = 1f,
    )

    /** Videonun kare hızı (bilinmiyorsa 0) */
    private fun frameRate(context: Context, uri: Uri): Float = runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.let { f ->
                    if (!f.containsKey(MediaFormat.KEY_FRAME_RATE)) 0f
                    else runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                        .getOrElse { f.getFloat(MediaFormat.KEY_FRAME_RATE) }
                } ?: 0f
        } finally {
            ex.release()
        }
    }.getOrDefault(0f)

    /** Medya dosyasında ses kanalı var mı? */
    fun hasAudioTrack(context: Context, uri: Uri): Boolean = runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            (0 until ex.trackCount).any {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } finally {
            ex.release()
        }
    }.getOrDefault(false)

    /** Ses veya video dosyasının süresi (ms). */
    fun audioDurationMs(context: Context, uri: Uri): Long = runCatching {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(context, uri)
            m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            m.release()
        }
    }.getOrDefault(0L)

    fun meta(context: Context, uri: Uri): Meta? = runCatching {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(context, uri)
            val d = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            Meta(d, w, h, frameRate(context, uri), hasAudioTrack(context, uri))
        } finally {
            m.release()
        }
    }.getOrNull()

    /**
     * Uzak bir ses (veya eski video) URL'sini cihaz önbelleğine indirir.
     * Aynı URL daha önce indirilmişse tekrar ağa çıkmaz.
     */
    suspend fun downloadAudio(context: Context, url: String, http: OkHttpClient): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "audio_dl").apply { mkdirs() }
        // Eski dosyaları temizle (en fazla 15 ses dosyası tut)
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(15)?.forEach { it.delete() }
        val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        val ext = url.substringAfterLast('.', "m4a").substringBefore('?').lowercase()
            .takeIf { it in setOf("m4a", "mp4", "mp3", "aac", "webm", "mov", "ogg", "opus") } ?: "m4a"
        val target = File(dir, "$key.$ext")
        if (target.exists() && target.length() > 0) return@withContext Uri.fromFile(target)

        val tmp = File(dir, "$key.$ext.part")
        val req = Request.Builder().url(url).header("User-Agent", "Reelix-Android").build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw ApiException(res.code, R.string.err_audio_download, detail = "HTTP ${res.code}")
            val body = res.body ?: throw appError(res.code, R.string.err_audio_download)
            body.byteStream().use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
        }
        if (tmp.length() <= 0) {
            tmp.delete()
            throw appError(0, R.string.err_audio_download)
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        Uri.fromFile(target)
    }

    /**
     * Videodan yalnızca ses kanalını `.m4a` olarak ayırır.
     * AAC ses kanalı varsa yeniden kodlamadan milisaniyeler içinde kopyalar;
     * farklı bir kodek (Opus, MP3 vb.) varsa Media3 Transformer ile AAC'ye dönüştürür.
     * Videoda ses yoksa `null` döner.
     */
    @kotlin.OptIn(UnstableApi::class)
    suspend fun extractAudio(context: Context, uri: Uri): Uri? {
        val trackInfo = withContext(Dispatchers.IO) { findAudioTrack(context, uri) } ?: return null
        val dir = File(context.cacheDir, "audio_extract").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "audio-${System.currentTimeMillis()}.m4a")

        // Hızlı yol: AAC ise yeniden kodlamadan doğrudan muxer ile ayır
        if (trackInfo.second == MediaFormat.MIMETYPE_AUDIO_AAC) {
            val fast = withContext(Dispatchers.IO) {
                runCatching { remuxAudioTrack(context, uri, trackInfo.first, out) }.isSuccess &&
                    out.exists() && out.length() > 0
            }
            if (fast) return Uri.fromFile(out)
            out.delete()
        }

        // Yedek yol: Media3 Transformer ile video kaldırılıp AAC olarak dışa aktarılır
        return runCatching { exportAudioOnly(context, uri, out) }.getOrNull()
    }

    private fun findAudioTrack(context: Context, uri: Uri): Pair<Int, String>? = runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) return@runCatching i to mime
            }
            null
        } finally {
            ex.release()
        }
    }.getOrNull()

    private fun remuxAudioTrack(context: Context, uri: Uri, trackIndex: Int, out: File) {
        val ex = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            ex.setDataSource(context, uri, null)
            val format = ex.getTrackFormat(trackIndex)
            ex.selectTrack(trackIndex)
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrack = muxer.addTrack(format)
            muxer.start()

            val maxSize = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(64 * 1024, 1024 * 1024)
            } else {
                256 * 1024
            }
            val buf = ByteBuffer.allocate(maxSize)
            val info = MediaCodec.BufferInfo()
            var lastPts = -1L
            while (true) {
                val size = ex.readSampleData(buf, 0)
                if (size < 0) break
                val pts = ex.sampleTime
                if (pts >= 0 && pts >= lastPts) {
                    info.offset = 0
                    info.size = size
                    info.presentationTimeUs = pts
                    val sampleFlags = ex.sampleFlags
                    info.flags = if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                    muxer.writeSampleData(muxTrack, buf, info)
                    lastPts = pts
                }
                ex.advance()
            }
            muxer.stop()
        } finally {
            runCatching { muxer?.release() }
            runCatching { ex.release() }
        }
    }

    @kotlin.OptIn(UnstableApi::class)
    private suspend fun exportAudioOnly(context: Context, uri: Uri, out: File): Uri = withContext(Dispatchers.Main) {
        val edited = EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setRemoveVideo(true)
            .build()
        suspendCancellableCoroutine { cont ->
            val transformer = Transformer.Builder(context)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Uri.fromFile(out))
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        out.delete()
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()
            transformer.start(edited, out.absolutePath)
            cont.invokeOnCancellation {
                transformer.cancel()
                out.delete()
            }
        }
    }

    /**
     * [startMs]..[endMs] aralığını alır; [compress] açıksa 720p H.264'e indirir.
     * [overlayAudio] verilirse harici sesi (mikser seviyeleri ve başlangıç noktasıyla) videoya gömer.
     * Çıktı önbellekteki geçici bir mp4 dosyasıdır.
     */
    @kotlin.OptIn(UnstableApi::class)
    suspend fun export(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        compress: Boolean,
        overlayAudio: OverlayAudio? = null,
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
        val video = ArrayList<Effect>()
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
        val bitrate = if (fps > 40f) BITRATE_HIGH_FPS else BITRATE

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
        } else if (overlayAudio != null) {
            builder.setAudioMimeType(MimeTypes.AUDIO_AAC)
        }

        val composition: Composition?
        val singleItem: EditedMediaItem?

        if (overlayAudio != null) {
            val keepOriginal = overlayAudio.originalVolume > 0.01f && (meta?.hasAudio != false)
            val origProcessors = if (keepOriginal && overlayAudio.originalVolume < 0.99f) {
                listOf<AudioProcessor>(VolumeAudioProcessor(overlayAudio.originalVolume))
            } else emptyList()
            val videoEffects = if (origProcessors.isEmpty() && video.isEmpty()) Effects.EMPTY else Effects(origProcessors, video)
            val editedVideo = EditedMediaItem.Builder(item)
                .setRemoveAudio(!keepOriginal)
                .setEffects(videoEffects)
                .build()

            val audioDur = audioDurationMs(context, overlayAudio.localUri)
            val safeStart = if (audioDur > 1000L) overlayAudio.startMs.coerceIn(0L, audioDur - 500L) else 0L
            val audioMediaItem = MediaItem.Builder()
                .setUri(overlayAudio.localUri)
                .apply {
                    if (safeStart > 0L) {
                        setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(safeStart)
                                .build(),
                        )
                    }
                }
                .build()
            val overlayProcessors = if (overlayAudio.overlayVolume < 0.99f) {
                listOf<AudioProcessor>(VolumeAudioProcessor(overlayAudio.overlayVolume.coerceIn(0f, 1f)))
            } else emptyList()
            val editedAudio = EditedMediaItem.Builder(audioMediaItem)
                .setRemoveVideo(true)
                .setEffects(if (overlayProcessors.isEmpty()) Effects.EMPTY else Effects(overlayProcessors, emptyList()))
                .build()

            val videoSeq = EditedMediaItemSequence.Builder(editedVideo).build()
            val audioSeq = EditedMediaItemSequence.Builder(editedAudio)
                .setIsLooping(true)
                .build()
            composition = Composition.Builder(listOf(videoSeq, audioSeq)).build()
            singleItem = null
        } else {
            val effects = if (video.isEmpty()) Effects.EMPTY else Effects(emptyList(), video)
            singleItem = EditedMediaItem.Builder(item).setEffects(effects).build()
            composition = null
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
            if (composition != null) transformer.start(composition, out.absolutePath)
            else transformer.start(singleItem!!, out.absolutePath)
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

/** Ses mikseri için PCM ses seviyesini [gain] (0..1) oranında ölçekleyen Media3 AudioProcessor. */
@kotlin.OptIn(UnstableApi::class)
private class VolumeAudioProcessor(gain: Float) : BaseAudioProcessor() {
    private val factor = gain.coerceIn(0f, 1f)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val out = replaceOutputBuffer(remaining)
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                while (inputBuffer.remaining() >= 2) {
                    val scaled = (inputBuffer.short * factor).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    out.putShort(scaled.toShort())
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                while (inputBuffer.remaining() >= 4) {
                    val scaled = (inputBuffer.float * factor).coerceIn(-1f, 1f)
                    out.putFloat(scaled)
                }
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}
