package com.mesflit.reelix.ui

import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.mesflit.reelix.data.DuetMode
import com.mesflit.reelix.data.MediaUploader
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.data.ReelDraft
import com.mesflit.reelix.data.ReelFormat
import com.mesflit.reelix.data.VideoEditor
import com.mesflit.reelix.data.VideoFilter
import com.mesflit.reelix.data.userMessage
import kotlinx.coroutines.delay
import java.io.File

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(
    initialAudio: AudioTrack? = null,
    initialDuet: Reel? = null,
    onBack: () -> Unit,
    onDone: () -> Unit,
    vm: UploadViewModel = viewModel(),
) {
    val s by vm.state.collectAsState()
    val uploading = s.progress != null && !s.done
    val me by AppGraph.social.me.collectAsState()
    val drafts by AppGraph.drafts.items.collectAsState()

    // "Bu sesi kullan" veya "Düet / Remix" ile gelindiyse durumu ayarla
    LaunchedEffect(initialAudio, initialDuet) {
        if (initialDuet != null) {
            if (s.duetSource?.id != initialDuet.id) vm.setDuet(initialDuet)
        } else if (initialAudio != null) {
            if (s.duetSource != null) vm.setDuet(null)
            if (s.selectedAudio?.url != initialAudio.url) vm.selectAudio(initialAudio)
        } else if (s.uri == null && s.photos.isEmpty() && s.caption.isBlank()) {
            if (s.selectedAudio != null) vm.selectAudio(null)
            if (s.duetSource != null) vm.setDuet(null)
        }
    }

    var showAudioPicker by remember { mutableStateOf(false) }
    var showDrafts by remember { mutableStateOf(false) }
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

    // Seçili harici ses için önizleme oynatıcısı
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

    val hasMediaSelected = s.uri != null || s.photos.isNotEmpty()
    LaunchedEffect(audioPlayer, hasMediaSelected, audioPreviewPlaying, uploading, showAudioPicker, showDrafts) {
        val p = audioPlayer ?: return@LaunchedEffect
        val shouldPlay = !uploading && !showAudioPicker && !showDrafts && (hasMediaSelected || audioPreviewPlaying)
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

    if (showDrafts) {
        DraftsSheet(
            drafts = drafts,
            onLoad = { d ->
                vm.loadDraft(d)
                showDrafts = false
            },
            onDelete = { AppGraph.drafts.delete(it.id) },
            onDismiss = { showDrafts = false },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (s.duetSource != null) R.string.duet_remix else R.string.new_reel)) },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !uploading) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                actions = {
                    if (drafts.isNotEmpty()) {
                        TextButton(onClick = { showDrafts = true }, enabled = !uploading) {
                            Icon(Icons.Filled.Drafts, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.drafts_count, drafts.size))
                        }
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
            // Düet başlığı ve yerleşim seçici
            s.duetSource?.let { duet ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.ViewColumn, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.duet_with, duet.author),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { vm.setDuet(null) }, enabled = !uploading, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.Close, stringResource(R.string.remove), modifier = Modifier.size(18.dp))
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = s.duetMode == DuetMode.SIDE_BY_SIDE,
                                onClick = { vm.setDuetMode(DuetMode.SIDE_BY_SIDE) },
                                enabled = !uploading,
                                label = { Text(stringResource(R.string.duet_side_by_side)) },
                            )
                            FilterChip(
                                selected = s.duetMode == DuetMode.PIP,
                                onClick = { vm.setDuetMode(DuetMode.PIP) },
                                enabled = !uploading,
                                label = { Text(stringResource(R.string.duet_pip)) },
                            )
                        }
                    }
                }
            }

            // Medya önizleme kutusu (video + canlı filtre ipucu + canlı yazı katmanı + düet önizlemesi)
            BoxWithConstraints(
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
                val previewHeight = maxHeight
                val uri = s.uri
                if (s.photos.isNotEmpty()) {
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
                        previewMuted || uploading || showAudioPicker || showDrafts -> 0f
                        s.selectedAudio != null -> s.originalVolume
                        else -> 1f
                    }
                    val duet = s.duetSource
                    if (duet != null && s.duetMode == DuetMode.SIDE_BY_SIDE) {
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxHeight().background(Color.Black)) {
                                AsyncImage(
                                    model = duet.thumbUrl ?: duet.avatarUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Text(
                                    "@${duet.author}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                VideoPreview(
                                    uri = uri,
                                    volume = videoVol,
                                    playing = !uploading && !showAudioPicker && !showDrafts,
                                    onLoop = { audioPlayer?.seekTo(s.audioStartMs) },
                                )
                            }
                        }
                    } else {
                        VideoPreview(
                            uri = uri,
                            volume = videoVol,
                            playing = !uploading && !showAudioPicker && !showDrafts,
                            onLoop = { audioPlayer?.seekTo(s.audioStartMs) },
                        )
                        if (duet != null && s.duetMode == DuetMode.PIP) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .width(96.dp)
                                    .aspectRatio(9f / 16f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.5.dp, Color.White, RoundedCornerShape(12.dp))
                                    .background(Color.Black),
                            ) {
                                AsyncImage(
                                    model = duet.thumbUrl ?: duet.avatarUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                    // Seçili renk filtresi önizleme tonu
                    filterPreviewTint(s.filter)?.let { tint ->
                        Box(Modifier.fillMaxSize().background(tint))
                    }
                    if (s.filter != VideoFilter.NONE) {
                        Text(
                            filterLabel(s.filter),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    // Canlı metin katmanı önizlemesi
                    if (s.overlayText.isNotBlank()) {
                        val offsetY = (previewHeight - 48.dp) * s.overlayYPos - (previewHeight / 2 - 24.dp)
                        Text(
                            text = s.overlayText.trim(),
                            color = Color(s.overlayTextColor),
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .offset(y = offsetY)
                                .padding(horizontal = 24.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(s.overlayBgColor))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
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
                if (s.duetSource == null) {
                    OutlinedButton(
                        onClick = pickPhotos,
                        enabled = !uploading,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                        Text(" " + stringResource(R.string.upload_photos), maxLines = 1)
                    }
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

            // Ses bölümü (düet modunda kaynak video sesi korunduğu için gizlenir)
            if (s.duetSource == null) {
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
            }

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

            // Video düzenleme araçları: filtreler, metin bindirme, kapak karesi, kırpma, sıkıştırma
            if (s.uri != null && s.photos.isEmpty()) {
                VideoCreativeTools(
                    s = s,
                    enabled = !uploading,
                    onFilter = vm::setFilter,
                    onOverlayText = vm::setOverlayText,
                    onOverlayStyle = vm::setOverlayStyle,
                    onOverlayYPos = vm::setOverlayYPos,
                    onCoverTime = vm::setCoverTimeMs,
                )
                VideoEditControls(s, enabled = !uploading, onTrim = vm::setTrim, onCompress = vm::setCompress)
            }

            // Gönderi içi anket oluşturucu (hem video hem fotoğraf için)
            PollEditorCard(
                s = s,
                enabled = !uploading,
                onToggle = vm::togglePoll,
                onQuestion = vm::setPollQuestion,
                onOption = vm::setPollOption,
                onAddOption = vm::addPollOption,
                onRemoveOption = vm::removePollOption,
            )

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

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = vm::saveDraft,
                    enabled = (s.uri != null || s.photos.isNotEmpty()) && !uploading && !s.savingDraft && s.duetSource == null,
                    modifier = Modifier.height(52.dp),
                ) {
                    Icon(Icons.Filled.Save, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.save_draft))
                }
                Button(
                    onClick = vm::upload,
                    enabled = (s.uri != null || s.photos.isNotEmpty()) && !uploading &&
                        (s.error as? ApiException)?.res != R.string.err_video_too_big,
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { Text(stringResource(R.string.share_reel), fontWeight = FontWeight.SemiBold) }
            }

            Text(
                stringResource(R.string.upload_notice, MediaUploader.MEDIA_REPO, BuildConfig.FEED_REPO),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
    }
}

/** Renk filtreleri, video üstü metin katmanı ve kapak karesi seçici. */
@Composable
private fun VideoCreativeTools(
    s: UploadState,
    enabled: Boolean,
    onFilter: (VideoFilter) -> Unit,
    onOverlayText: (String) -> Unit,
    onOverlayStyle: (Int, Int) -> Unit,
    onOverlayYPos: (Float) -> Unit,
    onCoverTime: (Long) -> Unit,
) {
    val context = LocalContext.current
    var coverBmp by remember(s.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(s.uri, s.coverTimeMs) {
        val u = s.uri ?: return@LaunchedEffect
        delay(180)
        coverBmp = VideoEditor.extractFrame(context, u, s.coverTimeMs)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 1. Renk filtreleri
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.AutoFixHigh, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.video_filters), style = MaterialTheme.typography.labelLarge)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VideoFilter.entries) { f ->
                        FilterChip(
                            selected = s.filter == f,
                            onClick = { onFilter(f) },
                            enabled = enabled,
                            label = { Text(filterLabel(f)) },
                        )
                    }
                }
            }

            // 2. Video üstü metin katmanı
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Title, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.video_text_overlay), style = MaterialTheme.typography.labelLarge)
                }
                OutlinedTextField(
                    value = s.overlayText,
                    onValueChange = onOverlayText,
                    placeholder = { Text(stringResource(R.string.video_text_hint)) },
                    singleLine = false,
                    maxLines = 3,
                    enabled = enabled,
                    trailingIcon = {
                        if (s.overlayText.isNotEmpty()) {
                            IconButton(onClick = { onOverlayText("") }, enabled = enabled) {
                                Icon(Icons.Filled.Close, stringResource(R.string.clear))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (s.overlayText.isNotBlank()) {
                    val styles = listOf(
                        android.graphics.Color.WHITE to 0xAA000000.toInt(),
                        android.graphics.Color.BLACK to 0xE6FFFFFF.toInt(),
                        android.graphics.Color.WHITE to 0xDDF43F5E.toInt(),
                        android.graphics.Color.WHITE to android.graphics.Color.TRANSPARENT,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        styles.forEach { (tc, bc) ->
                            val selected = s.overlayTextColor == tc && s.overlayBgColor == bc
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(if (bc == android.graphics.Color.TRANSPARENT) Color.DarkGray else Color(bc))
                                    .border(if (selected) 2.5.dp else 1.dp, if (selected) Pink else Color.Gray, CircleShape)
                                    .clickable(enabled = enabled) { onOverlayStyle(tc, bc) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("Aa", color = Color(tc), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.width(4.dp))
                        Slider(
                            value = s.overlayYPos,
                            onValueChange = onOverlayYPos,
                            valueRange = 0.15f..0.85f,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // 3. Kapak karesi seçici
            if (s.durationMs > 1000L) {
                val minMs = if (s.trimmed) s.trimStart else 0L
                val maxMs = (if (s.trimmed) s.trimEnd else s.durationMs).coerceAtLeast(minMs + 500L)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Image, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.cover_frame) + " · " + clock(s.coverTimeMs),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier
                                .size(width = 48.dp, height = 68.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center,
                        ) {
                            coverBmp?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Slider(
                            value = s.coverTimeMs.toFloat().coerceIn(minMs.toFloat(), maxMs.toFloat()),
                            onValueChange = { onCoverTime(it.toLong()) },
                            valueRange = minMs.toFloat()..maxMs.toFloat(),
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** Gönderi içi anket oluşturma kartı. */
@Composable
private fun PollEditorCard(
    s: UploadState,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onQuestion: (String) -> Unit,
    onOption: (Int, String) -> Unit,
    onAddOption: () -> Unit,
    onRemoveOption: (Int) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Poll, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.add_poll), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.add_poll_desc), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
                Switch(checked = s.pollEnabled, onCheckedChange = onToggle, enabled = enabled)
            }
            if (s.pollEnabled) {
                OutlinedTextField(
                    value = s.pollQuestion,
                    onValueChange = onQuestion,
                    label = { Text(stringResource(R.string.poll_question)) },
                    singleLine = true,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                s.pollOptions.forEachIndexed { i, opt ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = opt,
                            onValueChange = { onOption(i, it) },
                            label = { Text(stringResource(R.string.poll_option, i + 1)) },
                            singleLine = true,
                            enabled = enabled,
                            modifier = Modifier.weight(1f),
                        )
                        if (s.pollOptions.size > 2) {
                            IconButton(onClick = { onRemoveOption(i) }, enabled = enabled) {
                                Icon(Icons.Filled.Close, stringResource(R.string.remove))
                            }
                        }
                    }
                }
                if (s.pollOptions.size < ReelFormat.POLL_REACTIONS.size) {
                    TextButton(onClick = onAddOption, enabled = enabled) {
                        Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.poll_add_option))
                    }
                }
            }
        }
    }
}

/** Kaydedilmiş taslakları listeleyen alt pencere. */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftsSheet(
    drafts: List<ReelDraft>,
    onLoad: (ReelDraft) -> Unit,
    onDelete: (ReelDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 520.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.drafts), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (drafts.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.empty_drafts), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(drafts, key = { it.id }) { d ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clickable { onLoad(d) },
                        ) {
                            Row(
                                Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (d.photoPaths.isNotEmpty()) {
                                        AsyncImage(
                                            model = File(d.photoPaths.first()),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Filled.VideoLibrary, null, tint = Pink)
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        d.caption.ifBlank {
                                            if (d.photoPaths.isNotEmpty()) stringResource(R.string.upload_photos)
                                            else stringResource(R.string.upload_video)
                                        },
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val tags = buildList {
                                        if (d.audio != null) add("♪ " + (d.audio.title ?: "@${d.audio.author}"))
                                        if (d.filter != VideoFilter.NONE) add(filterLabel(d.filter))
                                        if (d.pollQuestion.isNotBlank()) add(stringResource(R.string.add_poll))
                                    }
                                    if (tags.isNotEmpty()) {
                                        Text(
                                            tags.joinToString(" · "),
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                IconButton(onClick = { onDelete(d) }) {
                                    Icon(Icons.Filled.Delete, stringResource(R.string.delete))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun filterLabel(filter: VideoFilter): String = stringResource(
    when (filter) {
        VideoFilter.NONE -> R.string.filter_none
        VideoFilter.BW -> R.string.filter_bw
        VideoFilter.WARM -> R.string.filter_warm
        VideoFilter.COOL -> R.string.filter_cool
        VideoFilter.CINEMATIC -> R.string.filter_cinematic
        VideoFilter.VIVID -> R.string.filter_vivid
        VideoFilter.RETRO -> R.string.filter_retro
    },
)

private fun filterPreviewTint(filter: VideoFilter): Color? = when (filter) {
    VideoFilter.NONE -> null
    VideoFilter.BW -> Color(0x55222222)
    VideoFilter.WARM -> Color(0x28FF8A00)
    VideoFilter.COOL -> Color(0x280088FF)
    VideoFilter.CINEMATIC -> Color(0x2A102030)
    VideoFilter.VIVID -> Color(0x18FF2E7A)
    VideoFilter.RETRO -> Color(0x32C8963E)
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
