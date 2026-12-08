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

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadScreen(onBack: () -> Unit, onDone: () -> Unit, vm: UploadViewModel = viewModel()) {
    val s by vm.state.collectAsState()
    val uploading = s.progress != null && !s.done
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(vm::pick)
    }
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
        runCatching { camera.launch(uri) }.onFailure { toast(context, "Kamera açılamadı") }
    }
    val tags by viewModel<ExploreViewModel>().state.collectAsState()
    val suggestions = remember(tags.tags) { (tags.tags + listOf("reelix", "keşfet", "komik", "bilim", "oyun", "müzik")).distinct().take(10) }

    LaunchedEffect(s.done) {
        if (s.done) {
            vm.reset()
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Yeni reel") },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !uploading) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri")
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
                if (uri != null) {
                    VideoPreview(uri)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.VideoLibrary, null, modifier = Modifier.size(56.dp), tint = Pink)
                        Text("Video seç", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                        Text(
                            "En fazla ${MediaUploader.MAX_BYTES / 1024 / 1024} MB",
                            color = Color.Gray,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    enabled = !uploading,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.VideoLibrary, null, modifier = Modifier.size(18.dp))
                    Text("  Galeri")
                }
                OutlinedButton(onClick = ::openCamera, enabled = !uploading, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Videocam, null, modifier = Modifier.size(18.dp))
                    Text("  Kaydet")
                }
            }
            s.info?.let {
                Text(it, color = Color.Gray, fontSize = 12.sp)
            }

            OutlinedTextField(
                value = s.caption,
                onValueChange = vm::setCaption,
                label = { Text("Açıklama") },
                minLines = 3,
                enabled = !uploading,
                supportingText = { Text("#etiket ve @kullanıcı kullanabilirsin · ${s.caption.length}/1000") },
                modifier = Modifier.fillMaxWidth(),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(suggestions) { tag ->
                    AssistChip(onClick = { vm.addTag(tag) }, label = { Text("#$tag") }, enabled = !uploading)
                }
            }

            s.progress?.let { p ->
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                Text(s.stage.orEmpty(), fontSize = 13.sp)
            }
            s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Button(
                onClick = vm::upload,
                enabled = s.uri != null && !uploading && s.error?.contains("MB") != true,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Paylaş", fontWeight = FontWeight.SemiBold) }

            Text(
                "Video, GitHub hesabında otomatik açılan herkese açık “${MediaUploader.MEDIA_REPO}” reposuna " +
                    "Release dosyası olarak yüklenir; ${BuildConfig.FEED_REPO} reposunda da bir Discussion açılır. " +
                    "Paylaşılan her şey herkese açıktır.",
                color = Color.Gray,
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
