package com.mesflit.reelix.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.AudioSummary
import com.mesflit.reelix.data.AudioTrack
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.data.audio
import com.mesflit.reelix.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Ses detay sayfası (Instagram / TikTok tarzı):
 * ses önizlemesi, "Bu sesi kullan" butonu ve bu sesi kullanan tüm video/fotoğraf gönderileri.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioScreen(track: AudioTrack, onBack: () -> Unit) {
    val context = LocalContext.current
    val nav = LocalNav.current
    var reels by remember(track.url) { mutableStateOf<List<Reel>?>(null) }
    var error by remember(track.url) { mutableStateOf<Throwable?>(null) }

    LaunchedEffect(track.url) {
        error = null
        try {
            reels = AppGraph.repo.reelsByAudio(track.url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
            reels = emptyList()
        }
    }

    val original = remember(reels) { reels?.firstOrNull { it.audio?.isOriginal == true } }
    val resolvedTrack = remember(track, original) {
        val origAudio = original?.audio
        track.copy(
            title = track.title ?: origAudio?.title,
            coverUrl = original?.thumbUrl ?: original?.avatarUrl ?: track.coverUrl,
            startMs = 0L,
        )
    }

    // Ses önizleme oynatıcısı
    val player = remember(track.url) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(AppGraph.videoCache.dataSourceFactory))
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(track.url))
                prepare()
            }
    }
    var playing by remember(track.url) { mutableStateOf(false) }
    var positionMs by remember(track.url) { mutableLongStateOf(0L) }
    var durationMs by remember(track.url) { mutableLongStateOf(0L) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_PAUSE) {
                player.pause()
                playing = false
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            player.release()
        }
    }

    LaunchedEffect(player, playing) {
        while (true) {
            val d = player.duration
            if (d != C.TIME_UNSET && d > 0) durationMs = d
            positionMs = player.currentPosition.coerceAtLeast(0L)
            if (!playing) {
                delay(300)
            } else {
                delay(150)
            }
        }
    }

    fun togglePlay() {
        if (playing) {
            player.pause()
            playing = false
        } else {
            player.play()
            playing = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.audio_page_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { pad ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(118.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            Modifier
                                .size(78.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .clickable { togglePlay() },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (resolvedTrack.coverUrl != null) {
                                AsyncImage(
                                    model = resolvedTrack.coverUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.35f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    stringResource(if (playing) R.string.pause else R.string.play),
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }

                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                audioDisplayName(resolvedTrack),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "@${resolvedTrack.author}",
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable {
                                    player.pause()
                                    playing = false
                                    nav.profile(resolvedTrack.author)
                                },
                            )
                            reels?.let { list ->
                                Text(
                                    pluralStringResource(R.plurals.reel_count, list.size, list.size),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }

                    // Etkileşimli ses önizleme çubuğu
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalIconButton(onClick = ::togglePlay, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    stringResource(if (playing) R.string.pause else R.string.play),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Slider(
                                value = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                                onValueChange = { f ->
                                    if (durationMs > 0) {
                                        val target = (f * durationMs).toLong()
                                        positionMs = target
                                        player.seekTo(target)
                                    }
                                },
                                enabled = durationMs > 0,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (durationMs > 0) "${audioClock(positionMs)} / ${audioClock(durationMs)}" else "0:00",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Button(
                        onClick = {
                            player.pause()
                            playing = false
                            if (!AppGraph.social.needsLogin()) {
                                nav.upload(resolvedTrack)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Filled.MusicNote, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.use_audio), fontWeight = FontWeight.SemiBold)
                    }

                    error?.let { ErrorCard(it.userMessage(context), it.isOffline()) }
                }
            }

            val list = reels
            when {
                list == null -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                list.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.empty_reels), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                else -> reelTiles(list, originalId = original?.id) { i ->
                    player.pause()
                    playing = false
                    nav.viewer(list, i)
                }
            }
        }
    }
}

/** Yükleme ekranından açılan ses seçici penceresi. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioPickerSheet(
    onSelect: (AudioTrack) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<AudioSummary>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var playingUrl by remember { mutableStateOf<String?>(null) }

    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(AppGraph.videoCache.dataSourceFactory))
            .build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    LaunchedEffect(query) {
        if (query.isNotEmpty()) delay(200)
        error = null
        try {
            items = AppGraph.repo.availableAudios(query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
            items = emptyList()
        }
    }

    fun togglePreview(url: String) {
        if (playingUrl == url) {
            player.pause()
            playingUrl = null
        } else {
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.play()
            playingUrl = url
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            player.pause()
            onDismiss()
        },
        sheetState = sheetState,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 360.dp, max = 600.dp)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.pick_audio),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_audio_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Close, stringResource(R.string.clear))
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { ErrorCard(it.userMessage(context), it.isOffline()) }

            val list = items
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isEmpty() -> Text(
                        stringResource(R.string.no_results),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    else -> LazyColumn(
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(list, key = { it.track.url }) { summary ->
                            val isPlaying = playingUrl == summary.track.url
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        player.pause()
                                        onSelect(summary.track)
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(50.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .clickable { togglePreview(summary.track.url) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (summary.track.coverUrl != null) {
                                        AsyncImage(
                                            model = summary.track.coverUrl,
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
                                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            null,
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        audioDisplayName(summary.track),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "@${summary.track.author} · " +
                                            pluralStringResource(R.plurals.reel_count, summary.useCount, summary.useCount),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        player.pause()
                                        onSelect(summary.track)
                                    },
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                ) {
                                    Text(stringResource(R.string.use_short))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun audioClock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(t / 60, t % 60)
}
