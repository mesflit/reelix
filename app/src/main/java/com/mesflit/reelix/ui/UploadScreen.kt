package com.mesflit.reelix.ui

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.R
import com.mesflit.reelix.data.ApiException
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.AudioTrack
import com.mesflit.reelix.data.MediaUploader
import com.mesflit.reelix.data.userMessage
import kotlinx.coroutines.delay
import java.io.File

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(
    initialAudio: AudioTrack? = null,
    onBack: () -> Unit,
    onDone: () -> Unit,
    vm: UploadViewModel = viewModel(),
) {
    val s by vm.state.collectAsState()
    val uploading = s.progress != null && !s.done
    val me by AppGraph.social.me.collectAsState()

    // "Bu sesi kullan" ile gelindiyse sesi otomatik seç; boş taslakta "+" ile gelindiyse temizle
    LaunchedEffect(initialAudio) {
        if (initialAudio != null) {
            if (s.selectedAudio?.url != initialAudio.url) vm.selectAudio(initialAudio)
        } else if (s.uri == null && s.photos.isEmpty() && s.caption.isBlank() && s.selectedAudio != null) {
            vm.selectAudio(null)
        }
    }

    var showAudioPicker by remember { mutableStateOf(false) }
    var previewMuted by remember { mutableStateOf(false) }
    var audioPreviewPlaying by remember(s.selectedAudio?.url) { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(vm::pick)
    }
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(UploadViewModel.MAX_PHOTOS),
    ) { uris -> vm.pickPhotos(uris) }
    val pickPhotos = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val context = LocalContext.current
    var captureUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        if (ok) captureUri?.let(vm::pick)
    }
    fun openCamera() {
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
        val file = File(dir, "reel-${System.currentTimeMillis()}.mp4")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        captureUri = uri
        runCatching { camera.launch(uri) }.onFailure { toast(context, context.getString(R.string.err_camera)) }
    }
    val tags by viewModel<ExploreViewModel>().state.collectAsState()
    val suggestions = remember(tags.tags) { (tags.tags + context.resources.getStringArray(R.array.default_tags).toList()).distinct().take(10) }

    // Seçili harici ses için önizleme oynatıcısı (video, fotoğraf veya medya seçilmeden önce)
    val audioPlayer = remember(s.selectedAudio?.url) {
        s.selectedAudio?.let { track ->
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(AppGraph.videoCache.dataSourceFactory))
                .build().apply {
                    repeatMode = Player.REPEAT_MODE_ONE
                    setMediaItem(MediaItem.fromUri(track.url))
                    prepare()
                }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, audioPlayer) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) {
                audioPlayer?.pause()
                audioPreviewPlaying = false
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            audioPlayer?.release()
        }
    }

    // Seçili sesin süresini okuyup başlangıç noktası kaydırıcısını hazırla
    LaunchedEffect(audioPlayer) {
        val p = audioPlayer ?: return@LaunchedEffect
        while (true) {
            val d = p.duration
            if (d != C.TIME_UNSET && d > 0) {
                vm.setAudioDuration(d)
                break
            }
            delay(150)
        }
    }

    // Medya seçiliyse (video veya fotoğraf) harici sesi otomatik çal; değilse oynat düğmesine göre çal
    val hasMediaSelected = s.uri != null || s.photos.isNotEmpty()
    LaunchedEffect(audioPlayer, hasMediaSelected, audioPreviewPlaying, uploading, showAudioPicker) {
        val p = audioPlayer ?: return@LaunchedEffect
        val shouldPlay = !uploading && !showAudioPicker && (hasMediaSelected || audioPreviewPlaying)
        if (shouldPlay) p.play() else p.pause()
    }
    LaunchedEffect(audioPlayer, previewMuted, s.addedVolume, s.uri) {
        val p = audioPlayer ?: return@LaunchedEffect
        val vol = if (previewMuted) 0f else if (s.uri != null) s.addedVolume else 1f
        p.volume = vol
    }
    LaunchedEffect(audioPlayer, s.audioStartMs) {
        audioPlayer?.seekTo(s.audioStartMs)
    }

    LaunchedEffect(s.done) {
        if (s.done) {
            vm.reset()
            onDone()
        }
    }

    if (showAudioPicker) {
        AudioPickerSheet(
            onSelect = { track ->
                vm.selectAudio(track)
                showAudioPicker = false
            },
            onDismiss = { showAudioPicker = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.new_reel)) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !uploading) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = !uploading) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                contentAlignment = Alignment.Center,
            ) {
                val uri = s.uri
                if (s.photos.isNotEmpty()) {
                    // Fotoğraf gönderisi önizlemesi: yana kaydırılabilir, her biri kaldırılabilir
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(s.photos, key = { it.toString() }) { p ->
                            Box {
                                AsyncImage(
                                    model = p,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxHeight().aspectRatio(3f / 4f).clip(RoundedCornerShape(14.dp)),
                                )
                                if (!uploading) {
                                    FilledTonalIconButton(
                                        onClick = { vm.removePhoto(p) },
                                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(30.dp),
                                    ) { Icon(Icons.Filled.Close, stringResource(R.string.remove), modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }
                } else if (uri != null) {
                    val videoVol = when {
                        previewMuted || uploading || showAudioPicker -> 0f
                        s.selectedAudio != null -> s.originalVolume
                        else -> 1f
                    }
                    VideoPreview(
                        uri = uri,
                        volume = videoVol,
                        playing = !uploading && !showAudioPicker,
                        onLoop = { audioPlayer?.seekTo(s.audioStartMs) },
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.VideoLibrary, null, modifier = Modifier.size(56.dp), tint = Pink)
                        Text(stringResource(R.string.pick_video), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                        Text(
                            stringResource(R.string.max_size, MediaUploader.MAX_BYTES / 1024 / 1024),
                            color = Color.Gray,
                            fontSize = 12.sp,
                        )
                    }
                }
                // Önizleme ses aç/kapat düğmesi (video veya sesli fotoğraf seçiliyken)
                if (uri != null || (s.photos.isNotEmpty() && s.selectedAudio != null)) {
                    IconButton(
                        onClick = { previewMuted = !previewMuted },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                            .size(36.dp),
                    ) {
                        Icon(
                            if (previewMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            stringResource(R.string.sound),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    enabled = !uploading,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.VideoLibrary, null, modifier = Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.upload_video), maxLines = 1)
                }
                OutlinedButton(
                    onClick = pickPhotos,
                    enabled = !uploading,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.upload_photos), maxLines = 1)
                }
                OutlinedButton(
                    onClick = ::openCamera,
                    enabled = !uploading,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.record), maxLines = 1)
                }
            }

            // Ses bölümü: harici ses seçme, kırpma (başlangıç noktası), mikser veya orijinal sese ad verme
            AudioSection(
                s = s,
                me = me,
                enabled = !uploading,
                hasMediaSelected = hasMediaSelected,
                audioPreviewPlaying = audioPreviewPlaying,
                onTogglePreview = { audioPreviewPlaying = !audioPreviewPlaying },
                onOpenPicker = { showAudioPicker = true },
                onClearAudio = { vm.selectAudio(null) },
                onAudioStart = vm::setAudioStart,
                onOriginalVolume = vm::setOriginalVolume,
                onAddedVolume = vm::setAddedVolume,
                onCustomTitle = vm::setCustomAudioTitle,
            )

            if (s.photos.isNotEmpty()) {
                Text(
                    stringResource(R.string.photos_selected, s.photos.size, UploadViewModel.MAX_PHOTOS),
                    color = Color.Gray,
                    fontSize = 12.sp,
                )
            }
            s.info?.let {
                Text(it, color = Color.Gray, fontSize = 12.sp)
            }
            if (s.uri != null && s.photos.isEmpty()) {
                VideoEditControls(s, enabled = !uploading, onTrim = vm::setTrim, onCompress = vm::setCompress)
            }

            OutlinedTextField(
                value = s.caption,
                onValueChange = vm::setCaption,
                label = { Text(stringResource(R.string.caption)) },
                minLines = 3,
                enabled = !uploading,
                supportingText = { Text(stringResource(R.string.caption_hint, s.caption.length)) },
                modifier = Modifier.fillMaxWidth(),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(suggestions) { tag ->
                    AssistChip(onClick = { vm.addTag(tag) }, label = { Text("#$tag") }, enabled = !uploading)
                }
            }

            s.progress?.let { p ->
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                Text(
                    when (s.stage) {
                        Stage.PREPARING -> stringResource(R.string.stage_preparing)
                        Stage.PROCESSING -> stringResource(R.string.stage_processing, (p / 0.4f * 100).toInt().coerceAtMost(100))
                        Stage.UPLOADING -> if (s.photos.isNotEmpty()) {
                            stringResource(R.string.stage_uploading_photos, s.photoIndex, s.photos.size)
                        } else {
                            stringResource(R.string.stage_uploading, (p / 0.95f * 100).toInt().coerceAtMost(100))
                        }
                        Stage.POSTING -> stringResource(R.string.stage_posting)
                        Stage.DONE -> stringResource(R.string.stage_done)
                        null -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            s.error?.let { ErrorCard(it.userMessage(context), it.isOffline()) }

            Button(
                onClick = vm::upload,
                enabled = (s.uri != null || s.photos.isNotEmpty()) && !uploading &&
                    (s.error as? ApiException)?.res != R.string.err_video_too_big,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(R.string.share_reel), fontWeight = FontWeight.SemiBold) }

            Text(
                stringResource(R.string.upload_notice, MediaUploader.MEDIA_REPO, BuildConfig.FEED_REPO),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun AudioSection(
    s: UploadState,
    me: String?,
    enabled: Boolean,
    hasMediaSelected: Boolean,
    audioPreviewPlaying: Boolean,
    onTogglePreview: () -> Unit,
    onOpenPicker: () -> Unit,
    onClearAudio: () -> Unit,
    onAudioStart: (Long) -> Unit,
    onOriginalVolume: (Float) -> Unit,
    onAddedVolume: (Float) -> Unit,
    onCustomTitle: (String) -> Unit,
) {
    val audio = s.selectedAudio
    if (audio != null) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable(enabled = enabled && !hasMediaSelected) { onTogglePreview() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (audio.coverUrl != null) {
                            AsyncImage(
                                model = audio.coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Box(
                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                when {
                                    hasMediaSelected -> Icons.Filled.MusicNote
                                    audioPreviewPlaying -> Icons.Filled.Pause
                                    else -> Icons.Filled.PlayArrow
                                },
                                null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            audioDisplayName(audio),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "@${audio.author}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                    TextButton(onClick = onOpenPicker, enabled = enabled) {
                        Text(stringResource(R.string.change_audio))
                    }
                    IconButton(onClick = onClearAudio, enabled = enabled, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, stringResource(R.string.remove), modifier = Modifier.size(18.dp))
                    }
                }

                // Sesin başlangıç noktasını seçme (kırpma)
                if (s.audioDurationMs > 2000L) {
                    val maxStart = (s.audioDurationMs - 1000L).coerceAtLeast(1000L)
                    Column {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.audio_start_point, clock(s.audioStartMs)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                clock(s.audioDurationMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Slider(
                            value = s.audioStartMs.toFloat().coerceIn(0f, maxStart.toFloat()),
                            onValueChange = { onAudioStart(it.toLong()) },
                            valueRange = 0f..maxStart.toFloat(),
                            enabled = enabled,
                        )
                    }
                }

                // Ses mikseri (yalnızca video seçiliyken)
                if (s.uri != null && s.photos.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.audio_mixer), style = MaterialTheme.typography.labelLarge)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.original_video_volume), style = MaterialTheme.typography.bodySmall)
                            Text("${(s.originalVolume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        }
                        Slider(
                            value = s.originalVolume,
                            onValueChange = onOriginalVolume,
                            valueRange = 0f..1f,
                            enabled = enabled,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.added_audio_volume), style = MaterialTheme.typography.bodySmall)
                            Text("${(s.addedVolume * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        }
                        Slider(
                            value = s.addedVolume,
                            onValueChange = onAddedVolume,
                            valueRange = 0f..1f,
                            enabled = enabled,
                        )
                    }
                }
            }
        }
    } else {
        OutlinedButton(
            onClick = onOpenPicker,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.MusicNote, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_audio))
        }
        // Orijinal video paylaşılırken isteğe bağlı özel ses adı
        if (s.uri != null && s.photos.isEmpty()) {
            OutlinedTextField(
                value = s.customAudioTitle,
                onValueChange = onCustomTitle,
                label = { Text(stringResource(R.string.custom_audio_name)) },
                placeholder = {
                    Text(stringResource(R.string.original_audio, me ?: "user"))
                },
                leadingIcon = { Icon(Icons.Filled.MusicNote, null) },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPreview(
    uri: Uri,
    volume: Float,
    playing: Boolean,
    onLoop: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }
    LaunchedEffect(player, volume) { player.volume = volume }
    LaunchedEffect(player, playing) { if (playing) player.play() else player.pause() }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) onLoop()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    AndroidView(
        factory = { c ->
            PlayerView(c).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
            }
        },
        update = { it.player = player },
        modifier = Modifier.fillMaxSize(),
    )
}

/** Kırpma aralığı ve sıkıştırma anahtarı */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoEditControls(
    s: UploadState,
    enabled: Boolean,
    onTrim: (Long, Long) -> Unit,
    onCompress: (Boolean) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (s.durationMs > 1000) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.ContentCut, null, modifier = Modifier.size(18.dp))
                Text(
                    " " + stringResource(R.string.trim) + ": " + clock(s.trimStart) + " – " + clock(s.trimEnd) +
                        "  (" + clock(s.trimEnd - s.trimStart) + ")",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            RangeSlider(
                value = s.trimStart.toFloat()..s.trimEnd.toFloat(),
                onValueChange = { r -> onTrim(r.start.toLong(), r.endInclusive.toLong()) },
                valueRange = 0f..s.durationMs.toFloat(),
                enabled = enabled,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.compress_video), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.compress_video_desc), color = Color.Gray, fontSize = 12.sp)
            }
            Switch(checked = s.compress, onCheckedChange = onCompress, enabled = enabled)
        }
    }
}

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(t / 60, t % 60)
}
