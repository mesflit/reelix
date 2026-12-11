package com.mesflit.reelix.ui

import android.content.Intent
import android.os.SystemClock
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.ViewColumn
import androidx.compose.runtime.mutableIntStateOf
import com.mesflit.reelix.data.AudioTrack
import com.mesflit.reelix.data.ReelFormat
import com.mesflit.reelix.data.ReelPoll
import com.mesflit.reelix.data.RemixRef
import com.mesflit.reelix.data.audio
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Reel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Ses tercihi tüm ekranlarda ortak. */
object PlayerPrefs {
    var muted by mutableStateOf(false)
    /** Seçilen oynatma hızı */
    var speed by mutableFloatStateOf(1f)
    /** Basılı tutarken geçici 2× */
    var boosting by mutableStateOf(false)
    /** Temiz görünüm (yazı ve butonları gizle) */
    var cleanMode by mutableStateOf(false)
    val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
}

/** Reel üzerindeki sunucu işlemleri (iyimser güncelleme + hata olursa geri al). */
object ReelOps {
    private val scope = MainScope()

    fun toggleLike(reel: Reel, patch: (String, (Reel) -> Reel) -> Unit) {
        if (AppGraph.social.needsLogin()) return
        val target = !reel.liked
        patch(reel.id) { it.copy(liked = target, likes = (it.likes + if (target) 1 else -1).coerceAtLeast(0)) }
        AppGraph.interactions.recordLike(reel.id, reel.author, target)
        scope.launch {
            try {
                AppGraph.repo.setLiked(reel.id, target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                patch(reel.id) { it.copy(liked = reel.liked, likes = reel.likes) }
                AppGraph.interactions.recordLike(reel.id, reel.author, reel.liked)
                AppGraph.social.error(e)
            }
        }
    }

    fun commentAdded(reel: Reel, patch: (String, (Reel) -> Reel) -> Unit) {
        patch(reel.id) { it.copy(comments = it.comments + 1) }
        AppGraph.interactions.recordComment(reel.id, reel.author)
    }

    /** Kendi gönderisini sil: önce Discussion, sonra kendi deposundaki dosyalar. */
    fun delete(context: android.content.Context, reel: Reel, remove: (String) -> Unit) {
        scope.launch {
            try {
                AppGraph.repo.deleteReel(reel)
                remove(reel.id)
                AppGraph.social.message(R.string.msg_deleted)
                val up = AppGraph.uploader(context)
                val login = AppGraph.social.me.value ?: up.login()
                val ownAudio = reel.audioUrl.takeIf { it != null && it != ReelFormat.AUDIO_NONE && reel.audio?.isOriginal == true }
                runCatching { up.deleteMedia(login, listOfNotNull(reel.videoUrl, reel.thumbUrl, ownAudio) + reel.photos) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppGraph.social.error(e)
            }
        }
    }

    fun commentDeleted(reel: Reel, patch: (String, (Reel) -> Reel) -> Unit) {
        patch(reel.id) { it.copy(comments = (it.comments - 1).coerceAtLeast(0)) }
    }

    fun notInterested(reel: Reel, remove: (String) -> Unit) {
        AppGraph.interactions.recordNotInterested(reel.id, reel.author)
        remove(reel.id)
        AppGraph.social.message(R.string.msg_not_interested)
    }

    /** Ankette oy verir veya oyunu değiştirir (iyimser güncelleme + hata olursa geri al). */
    fun votePoll(reel: Reel, optionIndex: Int, patch: (String, (Reel) -> Reel) -> Unit) {
        if (AppGraph.social.needsLogin()) return
        val poll = reel.poll ?: return
        if (optionIndex !in poll.options.indices) return
        val oldIdx = poll.votedIndex
        val oldReaction = if (oldIdx >= 0) poll.options[oldIdx].reaction else null
        val togglingOff = oldIdx == optionIndex
        val newReaction = if (togglingOff) null else poll.options[optionIndex].reaction

        val updatedOptions = poll.options.mapIndexed { i, opt ->
            when {
                i == oldIdx && togglingOff -> opt.copy(voted = false, votes = (opt.votes - 1).coerceAtLeast(0))
                i == oldIdx -> opt.copy(voted = false, votes = (opt.votes - 1).coerceAtLeast(0))
                i == optionIndex -> opt.copy(voted = true, votes = opt.votes + 1)
                else -> opt
            }
        }
        patch(reel.id) { it.copy(poll = poll.copy(options = updatedOptions)) }
        scope.launch {
            try {
                AppGraph.repo.votePoll(reel.id, oldReaction, newReaction)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                patch(reel.id) { it.copy(poll = poll) }
                AppGraph.social.error(e)
            }
        }
    }
}

/**
 * Dikey kaydırmalı reel oynatıcı. Akış, profil, keşfet ve kaydedilenler hepsi bunu kullanır.
 */
@Composable
fun ReelPager(
    reels: List<Reel>,
    onPatch: (String, (Reel) -> Reel) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier,
    initialPage: Int = 0,
    resetKey: Any? = null,
    onPageSettled: (Int) -> Unit = {},
    onNearEnd: () -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val nav = LocalNav.current
    val social = AppGraph.social
    val me by social.me.collectAsState()
    val following by social.following.collectAsState()
    val saved by social.saved.items.collectAsState()
    val savedIds = remember(saved) { saved.mapTo(HashSet()) { it.id } }
    val savedData by social.saved.data.collectAsState()
    val pinnedIds = savedData.pinned
    val repostedList by social.reposts.items.collectAsState()
    val repostedIds = remember(repostedList) { repostedList.mapTo(HashSet()) { it.id } }
    val autoScroll by AppGraph.settings.autoScroll.collectAsState()
    val autoScrollNow by rememberUpdatedState(autoScroll)
    val cleanMode = PlayerPrefs.cleanMode
    var autoAdvanceTick by remember { mutableIntStateOf(0) }
    val pagerScope = rememberCoroutineScope()

    val player = remember {
        ExoPlayer.Builder(context)
            // Önce disk önbelleği, yoksa uygulamanın HTTP istemcisi (DNS yedeği dahil)
            .setMediaSourceFactory(DefaultMediaSourceFactory(AppGraph.videoCache.dataSourceFactory))
            .setLoadControl(AppGraph.videoCache.loadControl())
            .build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    }
    var paused by remember { mutableStateOf(false) }
    val pausedNow by rememberUpdatedState(paused)
    val muted = PlayerPrefs.muted
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }

    var videoAspect by remember { mutableStateOf<Float?>(null) }
    // Oynatma hatası: (reel id, video silinmiş mi)
    var failure by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val pagerRef = remember { arrayOfNulls<Reel>(1) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                videoAspect = size.displayAspect()
            }

            override fun onPlayerError(error: PlaybackException) {
                val reel = pagerRef[0] ?: return
                // Fotoğraf gönderisinde arka plan sesi yüklenemezse fotoğrafları gizleme
                if (reel.videoUrl == null) return
                val gone = error.isGone()
                if (gone) AppGraph.interactions.markDead(reel.id)
                failure = reel.id to gone
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && autoScrollNow) {
                    autoAdvanceTick++
                }
            }

            // Ekran sadece video oynarken (veya oynamak üzere yüklenirken) açık kalır;
            // duraklatınca, bitince, hata olunca normal kapanma süresine döner.
            override fun onEvents(p: Player, events: Player.Events) {
                val awake = p.playWhenReady &&
                    (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING)
                ScreenAwake.set(context, player, awake)
            }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            ScreenAwake.set(context, player, false)
        }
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

    val pager = rememberPagerState(initialPage = initialPage.coerceIn(0, (reels.size - 1).coerceAtLeast(0))) { reels.size }
    val current = reels.getOrNull(pager.settledPage)
    pagerRef[0] = current
    LaunchedEffect(PlayerPrefs.speed, PlayerPrefs.boosting, current?.videoUrl) {
        // Fotoğraf gönderilerindeki arka plan sesi her zaman normal hızda (1×) çalsın
        player.setPlaybackSpeed(if (current?.videoUrl == null) 1f else if (PlayerPrefs.boosting) 2f else PlayerPrefs.speed)
    }
    LaunchedEffect(autoScroll, current?.videoUrl) {
        // Otomatik kaydırma yalnızca videolarda sona gelince sonraki reele geçer
        player.repeatMode = if (autoScroll && current?.videoUrl != null) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
    }
    LaunchedEffect(autoAdvanceTick) {
        if (autoAdvanceTick == 0) return@LaunchedEffect
        if (pager.settledPage < reels.lastIndex) {
            pager.animateScrollToPage(pager.settledPage + 1)
        } else {
            player.seekTo(0)
            player.play()
        }
    }
    var commentsFor by remember { mutableStateOf<Reel?>(null) }
    var savingFor by remember { mutableStateOf<Reel?>(null) }
    var retryTick by remember { mutableStateOf(0) }

    // Silinmiş videoda kısa bir uyarıdan sonra sonrakine geç
    LaunchedEffect(failure) {
        val f = failure ?: return@LaunchedEffect
        if (f.second && f.first == current?.id && pager.settledPage < reels.lastIndex) {
            delay(1500)
            pager.animateScrollToPage(pager.settledPage + 1)
        }
    }

    LaunchedEffect(resetKey) {
        if (resetKey != null && reels.isNotEmpty() && pager.currentPage != 0) pager.scrollToPage(0)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { onPageSettled(it) }
    }
    LaunchedEffect(pager.settledPage, reels.size) {
        if (reels.isNotEmpty() && pager.settledPage >= reels.size - 3) onNearEnd()
    }

    // İzleme süresi takibi (algoritma için)
    val watching = remember { object { var reel: Reel? = null; var since = 0L } }
    fun flushView() {
        val r = watching.reel ?: return
        val elapsed = SystemClock.elapsedRealtime() - watching.since
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        AppGraph.interactions.recordView(r.id, r.author, elapsed, duration)
        if (elapsed >= 1500) AppGraph.history.add(r)
        watching.reel = null
    }
    DisposableEffect(Unit) { onDispose { flushView() } }

    LaunchedEffect(current?.id, current?.videoUrl, current?.audio?.url, retryTick) {
        failure = null
        flushView()
        watching.reel = current
        watching.since = SystemClock.elapsedRealtime()
        paused = false
        videoAspect = null
        val url = current?.videoUrl
        val photoAudio = if (url == null && current?.photos?.isNotEmpty() == true) current.audio else null
        if (url != null) {
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.play()
        } else if (photoAudio != null) {
            val item = MediaItem.Builder()
                .setUri(photoAudio.url)
                .apply {
                    if (photoAudio.startMs > 0L) {
                        setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(photoAudio.startMs)
                                .build(),
                        )
                    }
                }
                .build()
            player.setMediaItem(item)
            player.prepare()
            player.play()
        } else {
            player.stop()
            player.clearMediaItems()
        }
    }

    // Sıradaki reelin (veya fotoğraf sesinin) başını önden indir (geçiş anında başlasın)
    val nextUrl = reels.getOrNull(pager.settledPage + 1)?.let { it.videoUrl ?: it.audio?.url }
    LaunchedEffect(nextUrl) {
        nextUrl?.let { AppGraph.videoCache.preload(it) }
    }

    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(current?.id) {
        progress = 0f
        while (true) {
            val d = player.duration
            if (d != C.TIME_UNSET && d > 0) progress = player.currentPosition.toFloat() / d
            delay(100)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val screenAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 9f / 16f
        // Varsayılan: video kırpılmadan sığar. "Ekranı doldur" açıksa, ekrana yakın
        // oranlı videolar (≤%20 kırpma) kenarlardan kırpılarak ekranı doldurur.
        val fillSetting by AppGraph.settings.fillVideos.collectAsState()
        val fill = fillSetting && videoAspect?.let { va ->
            1f - minOf(va, screenAspect) / maxOf(va, screenAspect) <= 0.20f
        } == true

        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            key = { i -> reels.getOrNull(i)?.id ?: i },
        ) { page ->
            val reel = reels.getOrNull(page) ?: return@VerticalPager
            val active = page == pager.settledPage
            val share = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_text, reel.author, webLink(reel)))
                }
                context.startActivity(Intent.createChooser(send, context.getString(R.string.share)))
            }
            ReelPage(
                reel = reel,
                active = active,
                failure = failure?.takeIf { it.first == reel.id }?.let { if (it.second) Failure.GONE else Failure.ERROR },
                onRetry = { retryTick++ },
                player = player,
                fill = fill,
                paused = paused && active,
                progress = if (active) progress else 0f,
                isMe = me != null && reel.author.equals(me, ignoreCase = true),
                following = following.any { it.equals(reel.author, ignoreCase = true) },
                saved = reel.id in savedIds,
                reposted = reel.id in repostedIds,
                pinned = reel.id in pinnedIds,
                cleanMode = cleanMode,
                autoScroll = autoScroll,
                actions = ReelPageActions(
                    togglePause = {
                        paused = !paused
                        if (paused) player.pause() else player.play()
                    },
                    seek = { f ->
                        val d = player.duration
                        if (d != C.TIME_UNSET && d > 0) player.seekTo((f * d).toLong())
                    },
                    like = { ReelOps.toggleLike(reel, onPatch) },
                    doubleTapLike = { if (!reel.liked) ReelOps.toggleLike(reel, onPatch) },
                    comments = { commentsFor = reel },
                    share = share,
                    save = {
                        // Kaydedilmemişse hemen kaydet, sonra koleksiyon seçimi için pencereyi aç
                        if (!social.saved.isSaved(reel.id)) social.saved.save(reel)
                        savingFor = reel
                    },
                    follow = { social.toggleFollow(reel.author) },
                    profile = { nav.profile(it) },
                    tag = { nav.tag(it) },
                    mute = { PlayerPrefs.muted = !PlayerPrefs.muted },
                    notInterested = { ReelOps.notInterested(reel, onRemove) },
                    download = { downloadReel(context, reel) },
                    copyLink = { copyLink(context, reel) },
                    delete = { ReelOps.delete(context, reel, onRemove) },
                    togglePin = {
                        when (social.saved.togglePin(reel.id)) {
                            true -> social.message(R.string.msg_pinned)
                            false -> social.message(R.string.msg_unpinned)
                            null -> social.message(R.string.err_pin_limit, com.mesflit.reelix.data.SavedStore.MAX_PINNED)
                        }
                    },
                    audio = { nav.audio(it) },
                    useAudio = { if (!social.needsLogin()) nav.upload(audio = it) },
                    repost = { social.toggleRepost(reel) },
                    duet = { if (!social.needsLogin()) nav.upload(duet = reel) },
                    openRemix = { ref ->
                        pagerScope.launch {
                            val orig = runCatching { AppGraph.repo.reelAt(ref.repo, ref.number) }.getOrNull()
                            if (orig != null) nav.viewer(listOf(orig), 0)
                            else social.message(R.string.err_reel_not_found)
                        }
                    },
                    votePoll = { idx -> ReelOps.votePoll(reel, idx, onPatch) },
                    toggleCleanMode = { PlayerPrefs.cleanMode = !PlayerPrefs.cleanMode },
                    toggleAutoScroll = {
                        val next = !autoScroll
                        AppGraph.settings.setAutoScroll(next)
                        social.message(if (next) R.string.msg_auto_scroll_on else R.string.msg_auto_scroll_off)
                    },
                ),
            )
        }
        if (!cleanMode) overlay()
    }

    savingFor?.let { reel -> SaveSheet(reel, onDismiss = { savingFor = null }) }

    commentsFor?.let { reel ->
        CommentsSheet(
            reel = reel,
            onDismiss = { commentsFor = null },
            onAdded = { ReelOps.commentAdded(reel, onPatch) },
            onDeleted = { ReelOps.commentDeleted(reel, onPatch) },
            onProfile = { login ->
                commentsFor = null
                nav.profile(login)
            },
        )
    }
}

class ReelPageActions(
    val togglePause: () -> Unit,
    val seek: (Float) -> Unit,
    val like: () -> Unit,
    val doubleTapLike: () -> Unit,
    val comments: () -> Unit,
    val share: () -> Unit,
    val save: () -> Unit,
    val follow: () -> Unit,
    val profile: (String) -> Unit,
    val tag: (String) -> Unit,
    val mute: () -> Unit,
    val notInterested: () -> Unit,
    val download: () -> Unit,
    val copyLink: () -> Unit,
    val delete: () -> Unit,
    val togglePin: () -> Unit,
    val audio: (AudioTrack) -> Unit,
    val useAudio: (AudioTrack) -> Unit,
    val repost: () -> Unit,
    val duet: () -> Unit,
    val openRemix: (RemixRef) -> Unit,
    val votePoll: (Int) -> Unit,
    val toggleCleanMode: () -> Unit,
    val toggleAutoScroll: () -> Unit,
)

enum class Failure { GONE, ERROR }

/** 404/410: video (veya deposu) silinmiş. */
private fun PlaybackException.isGone(): Boolean {
    var c: Throwable? = this
    while (c != null) {
        if (c is HttpDataSource.InvalidResponseCodeException) return c.responseCode == 404 || c.responseCode == 410
        c = c.cause
    }
    return false
}

@OptIn(UnstableApi::class)
@Composable
private fun ReelPage(
    reel: Reel,
    active: Boolean,
    failure: Failure?,
    onRetry: () -> Unit,
    player: ExoPlayer,
    fill: Boolean,
    paused: Boolean,
    progress: Float,
    isMe: Boolean,
    following: Boolean,
    saved: Boolean,
    reposted: Boolean,
    pinned: Boolean,
    cleanMode: Boolean,
    autoScroll: Boolean,
    actions: ReelPageActions,
) {
    var burst by remember { mutableStateOf(false) }
    LaunchedEffect(burst) {
        if (burst) {
            delay(700)
            burst = false
        }
    }
    var expanded by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var speedDialog by remember { mutableStateOf(false) }
    var reportDialog by remember { mutableStateOf(false) }
    if (reportDialog) ReportDialog(reel) { reportDialog = false }
    val uri = LocalUriHandler.current
    if (speedDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { speedDialog = false },
            title = { Text(stringResource(R.string.playback_speed)) },
            text = {
                Column {
                    PlayerPrefs.SPEEDS.forEach { sp ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { PlayerPrefs.speed = sp; speedDialog = false }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(selected = PlayerPrefs.speed == sp, onClick = null)
                            Text(
                                "  " + speedLabel(sp),
                                style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { speedDialog = false }) { Text(stringResource(R.string.close)) } },
        )
    }
    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Filled.Delete, null) },
            title = { Text(stringResource(R.string.delete_post_q)) },
            text = { Text(stringResource(R.string.delete_post_desc)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; actions.delete() }) {
                    Text(stringResource(R.string.delete), color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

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
        } else if (reel.photos.isNotEmpty()) {
            PhotoCarousel(
                photos = reel.photos,
                hasAudio = reel.audio != null,
                onTap = actions.togglePause,
                onDoubleTap = {
                    burst = true
                    actions.doubleTapLike()
                },
            )
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.no_video), color = Color.White.copy(alpha = 0.7f))
                TextButton(onClick = { uri.openUri(reel.url) }) { Text(stringResource(R.string.open_on_github)) }
            }
        }

        // Dokunma katmanı (video): tek = duraklat, çift = beğen
        val pressScope = rememberCoroutineScope()
        val skipTap = remember { booleanArrayOf(false) }
        if (reel.photos.isEmpty()) Box(
            Modifier
                .fillMaxSize()
                .pointerInput(reel.id) {
                    detectTapGestures(
                        // Basılı tut: parmak kalkana kadar 2× hız
                        onPress = {
                            val hold = pressScope.launch {
                                delay(400)
                                PlayerPrefs.boosting = true
                            }
                            tryAwaitRelease()
                            hold.cancel()
                            if (PlayerPrefs.boosting) {
                                PlayerPrefs.boosting = false
                                skipTap[0] = true
                            }
                        },
                        onTap = { if (skipTap[0]) skipTap[0] = false else actions.togglePause() },
                        onDoubleTap = {
                            burst = true
                            actions.doubleTapLike()
                        },
                    )
                },
        )
        if (active && PlayerPrefs.boosting) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 110.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.FastForward, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Text(" 2×", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }

        if (failure != null) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .padding(32.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    if (failure == Failure.GONE) Icons.Filled.VideocamOff else Icons.Filled.ErrorOutline,
                    null, tint = Color.White, modifier = Modifier.size(42.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(if (failure == Failure.GONE) R.string.video_removed else R.string.video_error),
                    color = Color.White, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(if (failure == Failure.GONE) R.string.video_removed_desc else R.string.video_error_desc),
                    color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp,
                )
                if (failure == Failure.ERROR) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
            }
        }

        if (paused) {
            Icon(
                Icons.Filled.PlayArrow, null,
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

        val track = reel.audio

        // Ses düğmesi (sağ üst, sekmelerin altında) — videolarda ve sesli fotoğraflarda
        if (!cleanMode && (reel.videoUrl != null || track != null)) IconButton(
            onClick = actions.mute,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 96.dp, end = 8.dp)
                .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                .size(38.dp),
        ) {
            Icon(
                if (PlayerPrefs.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                stringResource(R.string.sound), tint = Color.White, modifier = Modifier.size(20.dp),
            )
        }

        // Alt bilgi: yazar + açıklama + anket + ses şeridi (temiz modda gizli)
        if (!cleanMode) Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                .padding(start = 14.dp, end = 80.dp, top = 64.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            reel.repostedBy?.let { by ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { actions.profile(by) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Filled.Repeat, null, tint = Color(0xFFFFC83D), modifier = Modifier.size(13.dp))
                    Text(
                        stringResource(R.string.reposted_by, by),
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            reel.remix?.let { ref ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Pink.copy(alpha = 0.35f))
                        .clickable { actions.openRemix(ref) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Filled.ViewColumn, null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Text(
                        stringResource(R.string.duet_with, ref.author),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            reel.poll?.let { poll ->
                PollOverlayCard(poll = poll, onVote = actions.votePoll)
            }
            // 1. satır: kullanıcı adı + Takip et (buton hiçbir zaman sıkışmaz, uzun ad kısaltılır)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "@${reel.author}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).clickable { actions.profile(reel.author) },
                )
                if (!isMe) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(if (following) R.string.following_button else R.string.follow),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .clickable(onClick = actions.follow)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }
            }
            // 2. satır: zaman · izlenme
            Text(
                relativeTime(reel.createdAt) +
                    if (reel.views > 0 || (reel.videoUrl ?: reel.photos.firstOrNull())?.contains("/releases/download/") == true) {
                        "  ·  " + pluralStringResource(R.plurals.view_count, reel.views, compactCount(reel.views))
                    } else "",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 0.dp),
            )
            if (reel.caption.isNotBlank()) {
                RichText(
                    reel.caption,
                    onTag = actions.tag,
                    onMention = actions.profile,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    style = TextStyle(color = Color.White, fontSize = 15.sp),
                )
                if (reel.caption.length > 90 || reel.caption.count { it == '\n' } >= 2) {
                    Text(
                        stringResource(if (expanded) R.string.less else R.string.more),
                        color = Color.White.copy(alpha = 0.7f),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { expanded = !expanded },
                    )
                }
            }
            if (track != null) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable { actions.audio(track) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(15.dp))
                    Text(
                        audioDisplayName(track),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(),
                    )
                }
            }
        }

        // Sağ aksiyon sütunu (temiz modda gizli)
        if (!cleanMode) Column(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 6.dp, bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Avatar + takip rozeti
            Box(Modifier.padding(bottom = 8.dp)) {
                Avatar(
                    reel.avatarUrl, 46.dp,
                    Modifier
                        .border(2.dp, Color.White, CircleShape)
                        .clickable { actions.profile(reel.author) },
                )
                if (!isMe && !following) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .offset(y = 9.dp)
                            .size(20.dp)
                            .background(Pink, CircleShape)
                            .clickable(onClick = actions.follow),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Add, stringResource(R.string.follow), tint = Color.White, modifier = Modifier.size(14.dp)) }
                }
            }
            ActionButton(
                if (reel.liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                compactCount(reel.likes),
                tint = if (reel.liked) Pink else Color.White,
                onClick = actions.like,
            )
            ActionButton(Icons.Outlined.ChatBubbleOutline, compactCount(reel.comments), onClick = actions.comments)
            ActionButton(
                if (saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                stringResource(if (saved) R.string.saved else R.string.save),
                tint = if (saved) Color(0xFFFFC83D) else Color.White,
                onClick = actions.save,
            )
            ActionButton(
                Icons.Filled.Repeat,
                stringResource(if (reposted) R.string.reposted else R.string.repost),
                tint = if (reposted) Color(0xFFFFC83D) else Color.White,
                onClick = actions.repost,
            )
            ActionButton(Icons.Outlined.Share, stringResource(R.string.share), onClick = actions.share)
            Box {
                ActionButton(Icons.Filled.MoreHoriz, "", onClick = { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    MenuItem(stringResource(if (reel.photos.isNotEmpty()) R.string.download_photos else R.string.download_video), Icons.Filled.Download) { menu = false; actions.download() }
                    MenuItem(stringResource(R.string.copy_link), Icons.Filled.Link) { menu = false; actions.copyLink() }
                    if (track != null) {
                        MenuItem(stringResource(R.string.use_audio), Icons.Filled.MusicNote) { menu = false; actions.useAudio(track) }
                    }
                    if (reel.videoUrl != null) {
                        MenuItem(stringResource(R.string.duet_remix), Icons.Filled.ViewColumn) { menu = false; actions.duet() }
                        MenuItem(
                            stringResource(R.string.playback_speed) + " · " + speedLabel(PlayerPrefs.speed),
                            Icons.Filled.Speed,
                        ) { menu = false; speedDialog = true }
                    }
                    MenuItem(
                        stringResource(if (autoScroll) R.string.auto_scroll_on else R.string.auto_scroll_off),
                        Icons.Filled.SwapVert,
                    ) { menu = false; actions.toggleAutoScroll() }
                    MenuItem(stringResource(R.string.clean_mode), Icons.Filled.Fullscreen) { menu = false; actions.toggleCleanMode() }
                    MenuItem(stringResource(R.string.open_on_github), Icons.Filled.OpenInBrowser) { menu = false; uri.openUri(reel.url) }
                    if (isMe) {
                        MenuItem(
                            stringResource(if (pinned) R.string.unpin else R.string.pin_to_profile),
                            Icons.Filled.PushPin,
                        ) { menu = false; actions.togglePin() }
                        MenuItem(stringResource(R.string.delete), Icons.Filled.Delete) { menu = false; confirmDelete = true }
                    }
                    if (!isMe) {
                        MenuItem(stringResource(R.string.not_interested), Icons.Filled.VisibilityOff) { menu = false; actions.notInterested() }
                        MenuItem(stringResource(R.string.mute_account, reel.author), Icons.Filled.Block) {
                            menu = false
                            AppGraph.moderation.setMuted(reel.author, true)
                            actions.notInterested()
                        }
                        MenuItem(stringResource(R.string.report), Icons.Filled.Flag) {
                            menu = false
                            if (!AppGraph.social.needsLogin()) reportDialog = true
                        }
                    }
                }
            }
            if (track != null) {
                SpinningAudioDisc(
                    coverUrl = track.coverUrl,
                    spinning = active && !paused,
                    onClick = { actions.audio(track) },
                )
            }
        }

        if (cleanMode) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 26.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = actions.toggleCleanMode)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Filled.FullscreenExit, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.exit_clean_mode), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (!cleanMode && active && reel.videoUrl != null) {
            SeekBar(progress, actions.seek, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
private fun ActionButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(32.dp))
        }
        if (label.isNotEmpty()) {
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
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

/** Fotoğraf gönderisi: yana kaydırılan fotoğraflar + sayfa noktaları. Tek dokunuş sesi duraklatır, çift dokunuş beğenir. */
@Composable
private fun PhotoCarousel(
    photos: List<String>,
    hasAudio: Boolean,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    val state = androidx.compose.foundation.pager.rememberPagerState { photos.size }
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = state,
            modifier = Modifier.fillMaxSize(),
            key = { photos[it] },
        ) { i ->
            coil.compose.AsyncImage(
                model = photos[i],
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(hasAudio) {
                        detectTapGestures(
                            onTap = if (hasAudio) ({ onTap() }) else null,
                            onDoubleTap = { onDoubleTap() },
                        )
                    },
            )
        }
        if (photos.size > 1) {
            // Sayfa sayacı (sağ üst) ve noktalar (alt orta)
            Text(
                "${state.currentPage + 1}/${photos.size}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 144.dp, end = 12.dp)
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                repeat(photos.size) { i ->
                    Box(
                        Modifier
                            .size(if (i == state.currentPage) 7.dp else 6.dp)
                            .background(
                                if (i == state.currentPage) Color.White else Color.White.copy(alpha = 0.45f),
                                CircleShape,
                            ),
                    )
                }
            }
        }
    }
}

/** Gönderi içi etkileşimli anket kartı. */
@Composable
private fun PollOverlayCard(poll: ReelPoll, onVote: (Int) -> Unit) {
    val total = poll.totalVotes
    val hasVoted = poll.votedIndex >= 0
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Poll, null, tint = Pink, modifier = Modifier.size(16.dp))
            Text(
                poll.question,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        poll.options.forEachIndexed { i, opt ->
            val pct = if (total > 0) (opt.votes * 100 / total) else 0
            val fillFrac = if (total > 0) (opt.votes.toFloat() / total).coerceIn(0f, 1f) else 0f
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(
                        width = if (opt.voted) 1.5.dp else 0.5.dp,
                        color = if (opt.voted) Pink else Color.White.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(9.dp),
                    )
                    .clickable { onVote(i) },
            ) {
                if (hasVoted && fillFrac > 0f) {
                    Box(Modifier.matchParentSize()) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fillFrac)
                                .background((if (opt.voted) Pink else Color.White).copy(alpha = 0.3f)),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        opt.text,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = if (opt.voted) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasVoted) {
                        Text(
                            "$pct%",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        if (hasVoted) {
            Text(
                pluralStringResource(R.plurals.vote_count, total, compactCount(total)),
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp,
            )
        }
    }
}

/** Sağ alttaki dönen plak/ses kapağı simgesi (TikTok/Instagram tarzı). */
@Composable
private fun SpinningAudioDisc(coverUrl: String?, spinning: Boolean, onClick: () -> Unit) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(spinning) {
        while (spinning) {
            angle.animateTo(
                targetValue = angle.value + 360f,
                animationSpec = tween(durationMillis = 6000, easing = LinearEasing),
            )
        }
    }
    Box(
        Modifier
            .size(44.dp)
            .graphicsLayer { rotationZ = angle.value }
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1A1A22), Color(0xFF2E2E3A), Color(0xFF14141A)),
                ),
            )
            .border(1.5.dp, Color.White.copy(alpha = 0.75f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (coverUrl != null) {
            Avatar(coverUrl, 26.dp, Modifier.border(1.dp, Color.Black.copy(alpha = 0.6f), CircleShape))
        } else {
            Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

private fun speedLabel(sp: Float): String =
    (if (sp % 1f == 0f) sp.toInt().toString() else sp.toString().trimEnd('0')) + "×"

/**
 * Oynayan oynatıcılar varken ekranın kapanmasını engeller. Birden fazla akış ekranı (ör. ana akış
 * ve açılan izleyici) aynı anda var olabildiği için oynatıcı başına sayılır.
 */
private object ScreenAwake {
    private val holders = HashSet<Any>()

    fun set(context: android.content.Context, key: Any, on: Boolean) {
        val changed = if (on) holders.add(key) else holders.remove(key)
        if (!changed) return
        val window = context.findActivity()?.window ?: return
        if (holders.isEmpty()) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
        is android.app.Activity -> this
        is android.content.ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
