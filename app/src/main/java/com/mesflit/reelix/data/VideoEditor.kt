package com.mesflit.reelix.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.StaticOverlaySettings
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

/** Videoya uygulanabilecek renk filtreleri. */
enum class VideoFilter {
    NONE, BW, WARM, COOL, CINEMATIC, VIVID, RETRO;

    @kotlin.OptIn(UnstableApi::class)
    fun toEffects(): List<Effect> = when (this) {
        NONE -> emptyList()
        BW -> listOf(RgbFilter.createGrayscaleFilter())
        WARM -> listOf(RgbAdjustment.Builder().setRedScale(1.15f).setBlueScale(0.85f).build())
        COOL -> listOf(RgbAdjustment.Builder().setRedScale(0.88f).setBlueScale(1.16f).build())
        CINEMATIC -> listOf(
            Contrast(0.20f),
            HslAdjustment.Builder().setSaturation(-15f).build(),
            RgbAdjustment.Builder().setRedScale(1.05f).setBlueScale(0.95f).build(),
        )
        VIVID -> listOf(
            HslAdjustment.Builder().setSaturation(35f).build(),
            Contrast(0.12f),
        )
        RETRO -> listOf(
            RgbAdjustment.Builder().setRedScale(1.18f).setGreenScale(1.06f).setBlueScale(0.76f).build(),
            Contrast(-0.08f),
        )
    }
}

/** Düet yerleşimi: yan yana bölünmüş ekran veya köşede (PiP). */
enum class DuetMode { SIDE_BY_SIDE, PIP }

/** Videonun üzerine basılacak yazı katmanı. */
data class TextOverlaySpec(
    val text: String,
    val textColor: Int = android.graphics.Color.WHITE,
    val bgColor: Int = 0xAA000000.toInt(),
    /** Dikey konum: 0.15 (üst) .. 0.85 (alt) */
    val yPos: Float = 0.5f,
)

/** Yüklemeden önce videoyu kırpar, sıkıştırır, filtre/yazı ekler, ses ayırır, miksler ve düet birleştirir. */
object VideoEditor {
    /** Sıkıştırmada kısa kenar hedefi (720p) ve bit hızı */
    private const val SHORT_SIDE = 720
    private const val BITRATE = 1_600_000
    /** 50/60 FPS videolar için */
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

    /** Kapak seçici için videonun [timeMs] anındaki karesini küçük Bitmap olarak döner. */
    suspend fun extractFrame(context: Context, uri: Uri, timeMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(context, uri)
            val raw = m.getFrameAtTime(timeMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: m.frameAtTime ?: return@withContext null
            val scale = 360f / maxOf(raw.width, raw.height, 1)
            if (scale < 1f) {
                Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
            } else raw
        } catch (_: Exception) {
            null
        } finally {
            runCatching { m.release() }
        }
    }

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
     * Uzak bir ses veya video URL'sini cihaz önbelleğine indirir (ses miksleme ve düet için).
     */
    suspend fun downloadAudio(context: Context, url: String, http: OkHttpClient): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "audio_dl").apply { mkdirs() }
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

    /** Metin bindirme katmanını yüksek çözünürlüklü şeffaf Bitmap olarak çizer ve OverlayEffect döner. */
    @kotlin.OptIn(UnstableApi::class)
    private fun textOverlayEffect(spec: TextOverlaySpec): Effect? {
        val text = spec.text.trim()
        if (text.isEmpty()) return null
        val maxTextWidth = 600
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.textColor
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            if (spec.bgColor == android.graphics.Color.TRANSPARENT) {
                setShadowLayer(8f, 0f, 3f, android.graphics.Color.BLACK)
            }
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(6f, 1f)
            .build()
        var actualWidth = 0f
        for (i in 0 until layout.lineCount) {
            actualWidth = maxOf(actualWidth, layout.getLineWidth(i))
        }
        val padH = 28f
        val padV = 18f
        val bmpW = (actualWidth + padH * 2).toInt().coerceIn(80, maxTextWidth + 64)
        val bmpH = (layout.height + padV * 2).toInt().coerceIn(60, 540)
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (spec.bgColor != android.graphics.Color.TRANSPARENT) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.bgColor }
            canvas.drawRoundRect(RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat()), 22f, 22f, bgPaint)
        }
        canvas.save()
        canvas.translate((bmpW - layout.width) / 2f, padV)
        layout.draw(canvas)
        canvas.restore()

        val ndcY = (1f - 2f * spec.yPos.coerceIn(0.15f, 0.85f))
        val settings = StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(0f, ndcY)
            .setOverlayFrameAnchor(0f, 0f)
            .build()
        return OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(bmp, settings)))
    }

    /**
     * Videodan yalnızca ses kanalını `.m4a` olarak ayırır.
     * AAC ise yeniden kodlamadan milisaniyeler içinde kopyalar; farklı kodeklerde Transformer ile AAC'ye dönüştürür.
     */
    @kotlin.OptIn(UnstableApi::class)
    suspend fun extractAudio(context: Context, uri: Uri): Uri? {
        val trackInfo = withContext(Dispatchers.IO) { findAudioTrack(context, uri) } ?: return null
        val dir = File(context.cacheDir, "audio_extract").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "audio-${System.currentTimeMillis()}.m4a")

        if (trackInfo.second == MediaFormat.MIMETYPE_AUDIO_AAC) {
            val fast = withContext(Dispatchers.IO) {
                runCatching { remuxAudioTrack(context, uri, trackInfo.first, out) }.isSuccess &&
                    out.exists() && out.length() > 0
            }
            if (fast) return Uri.fromFile(out)
            out.delete()
        }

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
     * [filter], [textOverlay] ve [overlayAudio] destekler.
     */
    @kotlin.OptIn(UnstableApi::class)
    suspend fun export(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        compress: Boolean,
        overlayAudio: OverlayAudio? = null,
        filter: VideoFilter = VideoFilter.NONE,
        textOverlay: TextOverlaySpec? = null,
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
            val w = ((meta.width * scale).toInt() / 2) * 2
            val h = ((meta.height * scale).toInt() / 2) * 2
            video += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
        }
        if (compress && fps > MAX_FPS + 1) {
            video += androidx.media3.effect.FrameDropEffect.createDefaultFrameDropEffect(MAX_FPS)
        }
        video += filter.toEffects()
        textOverlay?.let(::textOverlayEffect)?.let { video += it }

        val bitrate = if (fps > 40f) BITRATE_HIGH_FPS else BITRATE
        val needEncodeVideo = compress || video.isNotEmpty()
        val builder = Transformer.Builder(context)
        if (needEncodeVideo) {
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

        runTransformer(builder, out, composition, singleItem, onProgress)
    }

    /**
     * İki videoyu yan yana ([DuetMode.SIDE_BY_SIDE]) veya köşede ([DuetMode.PIP]) tek bir 720×1280 MP4'te birleştirir.
     */
    @kotlin.OptIn(UnstableApi::class)
    suspend fun exportDuet(
        context: Context,
        userVideoUri: Uri,
        sourceVideoUri: Uri,
        mode: DuetMode,
        startMs: Long,
        endMs: Long,
        filter: VideoFilter = VideoFilter.NONE,
        textOverlay: TextOverlaySpec? = null,
        onProgress: (Float) -> Unit,
    ): Uri = withContext(Dispatchers.Main) {
        val out = File(context.cacheDir, "edit").apply { mkdirs() }.let { dir ->
            dir.listFiles()?.forEach { it.delete() }
            File(dir, "duet-${System.currentTimeMillis()}.mp4")
        }
        val userClip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .apply { if (endMs > startMs) setEndPositionMs(endMs) }
            .build()
        val userItem = MediaItem.Builder().setUri(userVideoUri).setClippingConfiguration(userClip).build()
        val sourceItem = MediaItem.fromUri(sourceVideoUri)

        val userVideoEffects = ArrayList<Effect>()
        val sourceVideoEffects = ArrayList<Effect>()
        if (mode == DuetMode.SIDE_BY_SIDE) {
            userVideoEffects += Presentation.createForWidthAndHeight(360, 1280, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            sourceVideoEffects += Presentation.createForWidthAndHeight(360, 1280, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        } else {
            userVideoEffects += Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            sourceVideoEffects += Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        }
        userVideoEffects += filter.toEffects()

        val editedUser = EditedMediaItem.Builder(userItem)
            .setEffects(Effects(emptyList(), userVideoEffects))
            .build()
        val editedSource = EditedMediaItem.Builder(sourceItem)
            .setEffects(Effects(emptyList(), sourceVideoEffects))
            .build()

        // Kullanıcının videosu ana süreyi belirler; kaynak video gerekirse döngüye girer
        val userSeq = EditedMediaItemSequence.Builder(editedUser).build()
        val sourceSeq = EditedMediaItemSequence.Builder(editedSource)
            .setIsLooping(true)
            .build()

        val compositor = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>): Size = Size(720, 1280)

            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings =
                when (mode) {
                    DuetMode.SIDE_BY_SIDE -> when (inputId) {
                        // Sol: kaynak video (input 1), Sağ: kullanıcının videosu (input 0)
                        0 -> StaticOverlaySettings.Builder()
                            .setScale(0.5f, 1f)
                            .setBackgroundFrameAnchor(0.5f, 0f)
                            .build()
                        1 -> StaticOverlaySettings.Builder()
                            .setScale(0.5f, 1f)
                            .setBackgroundFrameAnchor(-0.5f, 0f)
                            .build()
                        else -> StaticOverlaySettings.Builder().build()
                    }
                    DuetMode.PIP -> when (inputId) {
                        // Tam ekran: kullanıcının videosu (input 0), Sağ üst köşe: kaynak video (input 1)
                        0 -> StaticOverlaySettings.Builder().build()
                        1 -> StaticOverlaySettings.Builder()
                            .setScale(0.34f, 0.34f)
                            .setBackgroundFrameAnchor(0.58f, 0.56f)
                            .build()
                        else -> StaticOverlaySettings.Builder().build()
                    }
                }
        }

        val compEffects = textOverlay?.let(::textOverlayEffect)?.let { Effects(emptyList(), listOf(it)) } ?: Effects.EMPTY
        val composition = Composition.Builder(listOf(userSeq, sourceSeq))
            .setVideoCompositorSettings(compositor)
            .setEffects(compEffects)
            .build()

        val builder = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(
                DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(BITRATE_HIGH_FPS).build())
                    .setEnableFallback(true)
                    .build(),
            )

        runTransformer(builder, out, composition, null, onProgress)
    }

    @kotlin.OptIn(UnstableApi::class)
    private suspend fun runTransformer(
        builder: Transformer.Builder,
        out: File,
        composition: Composition?,
        singleItem: EditedMediaItem?,
        onProgress: (Float) -> Unit,
    ): Uri = suspendCancellableCoroutine { cont ->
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
