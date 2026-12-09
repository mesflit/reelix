package com.mesflit.reelix.ui

import androidx.compose.material.icons.filled.ContentCut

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AssistChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.data.MediaUploader
import com.mesflit.reelix.R
import com.mesflit.reelix.data.ApiException
import com.mesflit.reelix.data.userMessage
import androidx.compose.ui.res.stringResource

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(onBack: () -> Unit, onDone: () -> Unit, vm: UploadViewModel = viewModel()) {
    val s by vm.state.collectAsState()
    val uploading = s.progress != null && !s.done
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

    LaunchedEffect(s.done) {
        if (s.done) {
            vm.reset()
            onDone()
        }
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
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(s.photos, key = { it.toString() }) { p ->
                            Box {
                                coil.compose.AsyncImage(
                                    model = p,
                                    contentDescription = null,
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxHeight().aspectRatio(3f / 4f).clip(RoundedCornerShape(14.dp)),
                                )
                                if (!uploading) {
                                    androidx.compose.material3.FilledTonalIconButton(
                                        onClick = { vm.removePhoto(p) },
                                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(30.dp),
                                    ) { Icon(Icons.Filled.Close, stringResource(R.string.remove), modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }
                } else if (uri != null) {
                    VideoPreview(uri)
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
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    enabled = !uploading,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.VideoLibrary, null, modifier = Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.upload_video), maxLines = 1)
                }
                OutlinedButton(
                    onClick = pickPhotos,
                    enabled = !uploading,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.upload_photos), maxLines = 1)
                }
                OutlinedButton(
                    onClick = ::openCamera,
                    enabled = !uploading,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.record), maxLines = 1)
                }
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

@OptIn(UnstableApi::class)
@Composable
private fun VideoPreview(uri: Uri) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
            play()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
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
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
            androidx.compose.material3.RangeSlider(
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
            androidx.compose.material3.Switch(checked = s.compress, onCheckedChange = onCompress, enabled = enabled)
        }
    }
}

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(t / 60, t % 60)
}
