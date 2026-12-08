package com.mesflit.reelix.ui

import android.content.Intent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.VideoSize
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Reel
import kotlinx.coroutines.delay

@Composable
fun FeedScreen(vm: FeedViewModel, onUpload: () -> Unit) {
    val s by vm.state.collectAsState()
    val context = LocalContext.current

    val player = remember {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    }
    var paused by remember { mutableStateOf(false) }
    val pausedNow by rememberUpdatedState(paused)

    // Videonun en/boy oranı (döndürme ve piksel oranı hesaba katılarak)
    var videoAspect by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                videoAspect = size.displayAspect()
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> if (!pausedNow) player.play()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            player.release()
        }
    }

    val pager = rememberPagerState { s.reels.size }
    val current = s.reels.getOrNull(pager.settledPage)
    var commentsFor by remember { mutableStateOf<Reel?>(null) }

    // Yenilemede başa dön
    LaunchedEffect(s.generation) {
        if (s.reels.isNotEmpty() && pager.currentPage != 0) pager.scrollToPage(0)
    }

    // İzleme süresi takibi (algoritma için)
    val watching = remember { object { var reel: Reel? = null; var since = 0L } }
    fun flushView() {
        val r = watching.reel ?: return
        val elapsed = android.os.SystemClock.elapsedRealtime() - watching.since
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        vm.recordView(r, elapsed, duration)
        watching.reel = null
    }
    DisposableEffect(Unit) { onDispose { flushView() } }

    // Görünen sayfanın videosunu oynat
    LaunchedEffect(current?.id, current?.videoUrl) {
        flushView()
        watching.reel = current
        watching.since = android.os.SystemClock.elapsedRealtime()
        paused = false
        videoAspect = null
        val url = current?.videoUrl
        if (url == null) {
            player.stop()
            player.clearMediaItems()
        } else {
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.play()
        }
    }
    // Sona yaklaşınca devamını yükle
    LaunchedEffect(pager.settledPage, s.reels.size) {
        if (s.reels.isNotEmpty() && pager.settledPage >= s.reels.size - 3) vm.loadMore()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val screenAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 9f / 16f
        // Ekrana yakın oranlı videolar (≤%20 kırpma) tam ekran doldurur, diğerleri sığdırılır
        val fill = videoAspect?.let { va ->
            val crop = 1f - minOf(va, screenAspect) / maxOf(va, screenAspect)
            crop <= 0.20f
        } ?: false
        when {
            s.reels.isEmpty() && s.loading ->
                CircularProgressIndicator(Modifier.align(Alignment.Center))

            s.reels.isEmpty() ->
                EmptyState(s.error, onRetry = vm::refresh, onUpload = onUpload, modifier = Modifier.align(Alignment.Center))

            else -> VerticalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                key = { i -> s.reels.getOrNull(i)?.id ?: i },
            ) { page ->
                val reel = s.reels.getOrNull(page) ?: return@VerticalPager
                ReelPage(
                    reel = reel,
                    active = page == pager.settledPage,
                    player = player,
                    fill = fill,
                    paused = paused && page == pager.settledPage,
                    onTogglePause = {
                        paused = !paused
                        if (paused) player.pause() else player.play()
                    },
                    onLike = { vm.toggleLike(reel) },
                    onDoubleTapLike = { if (!reel.liked) vm.toggleLike(reel) },
                    onComments = { commentsFor = reel },
                    onShare = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, reel.url)
                        }
                        context.startActivity(Intent.createChooser(send, "Paylaş"))
                    },
                )
            }
        }

        TopBar(
            mode = s.mode,
            onMode = vm::setMode,
            loading = s.loading,
            onRefresh = vm::refresh,
            onUpload = onUpload,
            onLogout = { AppGraph.tokens.set(null) },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        val err = s.error
        if (err != null && s.reels.isNotEmpty()) {
            LaunchedEffect(err) {
                delay(4000)
                vm.clearError()
            }
            Snackbar(
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
            ) { Text(err) }
        }
    }

    commentsFor?.let { reel ->
        CommentsSheet(
            reel = reel,
            onDismiss = { commentsFor = null },
            onAdded = { vm.commentAdded(reel) },
        )
    }
}

@Composable
private fun TopBar(
    mode: FeedMode,
    onMode: (FeedMode) -> Unit,
    loading: Boolean,
    onRefresh: () -> Unit,
    onUpload: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    Row(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)))
            .statusBarsPadding()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeTab("Senin için", mode == FeedMode.FOR_YOU) { onMode(FeedMode.FOR_YOU) }
        Spacer(Modifier.width(18.dp))
        ModeTab("Yeni", mode == FeedMode.LATEST) { onMode(FeedMode.LATEST) }
        Spacer(Modifier.weight(1f))
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp).padding(2.dp), strokeWidth = 2.dp, color = Color.White)
            Spacer(Modifier.width(12.dp))
        } else {
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Yenile", tint = Color.White) }
        }
        IconButton(onClick = onUpload) { Icon(Icons.Filled.Add, "Yükle", tint = Color.White) }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menü", tint = Color.White) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Akışı GitHub'da aç") },
                    leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null) },
                    onClick = {
                        menu = false
                        uri.openUri("https://github.com/${BuildConfig.FEED_REPO}/discussions")
                    },
                )
                DropdownMenuItem(
                    text = { Text("Çıkış yap") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Logout, null) },
                    onClick = {
                        menu = false
                        onLogout()
                    },
                )
            }
        }
    }
}

@Composable
private fun ModeTab(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
    ) {
        Text(
            text,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.55f),
            fontSize = 17.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
        Box(
            Modifier
                .padding(top = 4.dp)
                .size(width = 22.dp, height = 3.dp)
                .clip(CircleShape)
                .background(if (selected) Color.White else Color.Transparent),
        )
    }
}

@Composable
private fun EmptyState(error: String?, onRetry: () -> Unit, onUpload: () -> Unit, modifier: Modifier) {
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            error ?: "Henüz reel yok. İlkini sen paylaş!",
            color = Color.White.copy(alpha = 0.8f),
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onRetry) { Text("Yenile") }
            Button(onClick = onUpload) { Text("Reel yükle") }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ReelPage(
    reel: Reel,
    active: Boolean,
    player: ExoPlayer,
    fill: Boolean,
    paused: Boolean,
    onTogglePause: () -> Unit,
    onLike: () -> Unit,
    onDoubleTapLike: () -> Unit,
    onComments: () -> Unit,
    onShare: () -> Unit,
) {
    var burst by remember { mutableStateOf(false) }
    LaunchedEffect(burst) {
        if (burst) {
            delay(700)
            burst = false
        }
    }
    val uri = LocalUriHandler.current

    Box(Modifier.fillMaxSize()) {
        if (reel.videoUrl != null) {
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
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    }
                },
                update = { view ->
                    view.player = if (active) player else null
                    val mode = if (active && fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    if (view.resizeMode != mode) view.resizeMode = mode
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Bu gönderide video bulunamadı", color = Color.White.copy(alpha = 0.7f))
                TextButton(onClick = { uri.openUri(reel.url) }) { Text("GitHub'da aç") }
            }
        }

        // Dokunma katmanı: tek dokunuş = duraklat, çift dokunuş = beğen
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(reel.id) {
                    detectTapGestures(
                        onTap = { onTogglePause() },
                        onDoubleTap = {
                            burst = true
                            onDoubleTapLike()
                        },
                    )
                },
        )

        if (paused) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.align(Alignment.Center).size(88.dp),
            )
        }
        AnimatedVisibility(
            visible = burst,
            enter = scaleIn() + fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Icon(Icons.Filled.Favorite, null, tint = Pink, modifier = Modifier.size(120.dp))
        }

        // Alt bilgi
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 84.dp, top = 64.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = reel.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.DarkGray),
                )
                Spacer(Modifier.width(10.dp))
                Text("@${reel.author}", color = Color.White, fontWeight = FontWeight.Bold)
                Text("  ·  ${relativeTime(reel.createdAt)}", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
            if (reel.caption.isNotBlank()) {
                Text(
                    reel.caption,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 15.sp,
                )
            }
        }

        // Sağ aksiyonlar
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 8.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ActionButton(
                icon = if (reel.liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                label = compactCount(reel.likes),
                tint = if (reel.liked) Pink else Color.White,
                onClick = onLike,
            )
            ActionButton(Icons.Outlined.ChatBubbleOutline, compactCount(reel.comments), onClick = onComments)
            ActionButton(Icons.Outlined.Share, "Paylaş", onClick = onShare)
        }
    }
}

@Composable
private fun ActionButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, modifier = Modifier.size(52.dp)) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(34.dp))
        }
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Ekranda görünecek en/boy oranı: piksel oranı ve döndürme dahil. */
private fun VideoSize.displayAspect(): Float? {
    if (width <= 0 || height <= 0) return null
    @Suppress("DEPRECATION")
    val rotated = unappliedRotationDegrees == 90 || unappliedRotationDegrees == 270
    val w = width * pixelWidthHeightRatio
    val h = height.toFloat()
    return if (rotated) h / w else w / h
}
