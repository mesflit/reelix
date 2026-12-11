package com.mesflit.reelix

import android.app.Application
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.stringResource
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.mesflit.reelix.data.text
import com.mesflit.reelix.ui.SettingsScreen
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.DeepLink
import com.mesflit.reelix.data.DeepLinks
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.ui.AudioScreen
import com.mesflit.reelix.ui.ExploreScreen
import com.mesflit.reelix.ui.GuestPrompt
import com.mesflit.reelix.ui.FeedScreen
import com.mesflit.reelix.ui.FeedViewModel
import com.mesflit.reelix.ui.InboxScreen
import com.mesflit.reelix.ui.LocalNav
import com.mesflit.reelix.ui.LoginScreen
import com.mesflit.reelix.ui.Navigator
import com.mesflit.reelix.ui.Pink
import com.mesflit.reelix.ui.ProfileScreen
import com.mesflit.reelix.ui.ReelPager
import com.mesflit.reelix.ui.ReelixTheme
import com.mesflit.reelix.ui.Route
import com.mesflit.reelix.ui.Tab
import com.mesflit.reelix.ui.UploadScreen
import com.mesflit.reelix.ui.Violet

class ReelixApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        warmUp()
    }

    /**
     * Ana iş parçacığını bekletmeden ilk ekranın ihtiyaçlarını arka planda hazırlar:
     * video önbelleğinin disk dizini, HTTP/TLS, akış manifesti ve resim yükleyici.
     * Böylece ilk video ve ilk kapaklar açılışta takılmadan gelir.
     */
    private fun warmUp() {
        Thread({
            runCatching { AppGraph.videoCache.dataSourceFactory }
            runCatching { coil.Coil.imageLoader(this) }
            runCatching { kotlinx.coroutines.runBlocking { AppGraph.repo.publicFeed?.manifest() } }
        }, "reelix-warmup").apply { priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    // Resimler de aynı HTTP istemcisini (DNS yedeği dahil) kullansın
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient { AppGraph.api.http }
            .components {
                // Yorumlardaki GIF'ler hareketli oynasın
                if (android.os.Build.VERSION.SDK_INT >= 28) add(coil.decode.ImageDecoderDecoder.Factory())
                else add(coil.decode.GifDecoder.Factory())
            }
            .crossfade(true)
            .build()
}

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) DeepLinks.handle(intent)
        setContent { ReelixTheme { Root() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        DeepLinks.handle(intent)
    }
}

@Composable
private fun Root() {
    val token by AppGraph.tokens.token.collectAsState()
    val guest = token == null
    var onboarded by remember { mutableStateOf(AppGraph.settings.onboarded) }

    val link by DeepLinks.pending.collectAsState()
    // Linkle açıldıysa karşılama ekranını atla, içeriği hemen göster
    if (link != null && !onboarded) {
        AppGraph.settings.onboarded = true
        onboarded = true
    }

    // İlk açılış: karşılama ekranı (giriş yap veya giriş yapmadan devam et)
    if (guest && !onboarded) {
        LoginScreen(onSkip = { AppGraph.settings.onboarded = true; onboarded = true })
        return
    }

    val context = LocalContext.current
    val nav = remember { Navigator() }
    LaunchedEffect(token) {
        AppGraph.social.load()
        // Giriş yapılınca giriş ekranını kapat
        if (!guest) {
            AppGraph.settings.onboarded = true
            nav.stack.removeAll { it == Route.Login }
        }
    }
    LaunchedEffect(Unit) {
        AppGraph.social.messages.collect { Toast.makeText(context, it.text(context), Toast.LENGTH_SHORT).show() }
    }
    LaunchedEffect(Unit) {
        AppGraph.social.loginRequests.collect { if (nav.stack.lastOrNull() != Route.Login) nav.push(Route.Login) }
    }

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // Hesap değişince (veya misafirden girişe geçince) akış sıfırdan yüklensin
    val feedVm: FeedViewModel = viewModel(key = "feed-${token?.hashCode() ?: "guest"}")
    val me by AppGraph.social.me.collectAsState()
    val upload = { if (!AppGraph.social.needsLogin()) nav.upload() }

    // Gelen linki aç
    LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        DeepLinks.consume()
        when (l) {
            is DeepLink.User -> nav.profile(l.login)
            is DeepLink.Tag -> nav.tag(l.tag)
            is DeepLink.Search -> nav.push(Route.Search(l.query))
            DeepLink.Home -> { nav.stack.clear(); tab = Tab.HOME }
            is DeepLink.Reel -> {
                val reel = try {
                    AppGraph.repo.reelAt(l.repo, l.number)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppGraph.social.error(e)
                    return@LaunchedEffect
                }
                if (reel == null) {
                    AppGraph.social.message(R.string.err_reel_not_found)
                } else {
                    // Paylaşılan reel önce, ardından akış devam etsin
                    val rest = feedVm.state.value.reels.filterNot { it.id == reel.id }
                    nav.viewer(listOf(reel) + rest, 0)
                }
            }
        }
    }

    BackHandler(enabled = com.mesflit.reelix.ui.PlayerPrefs.cleanMode || nav.stack.isNotEmpty() || tab != Tab.HOME) {
        when {
            com.mesflit.reelix.ui.PlayerPrefs.cleanMode -> com.mesflit.reelix.ui.PlayerPrefs.cleanMode = false
            nav.stack.isNotEmpty() -> nav.pop()
            else -> tab = Tab.HOME
        }
    }

    CompositionLocalProvider(LocalNav provides nav) {
        when (val route = nav.stack.lastOrNull()) {
            is Route.Login -> LoginScreen(onSkip = nav::pop)
            is Route.Upload -> UploadScreen(
                initialAudio = route.initialAudio,
                initialDuet = route.duetSource,
                onBack = nav::pop,
                onDone = {
                    nav.pop()
                    tab = Tab.HOME
                    feedVm.setModeLatestAndRefresh()
                },
            )
            is Route.Audio -> AudioScreen(route.track, onBack = nav::pop)
            is Route.Profile -> ProfileScreen(route.login, onBack = nav::pop)
            is Route.Search -> ExploreScreen(initialQuery = route.query, onBack = nav::pop)
            is Route.Viewer -> ViewerScreen(route, onBack = nav::pop)
            is Route.Settings -> SettingsScreen(onBack = nav::pop)
            is Route.History -> com.mesflit.reelix.ui.HistoryScreen(onBack = nav::pop)
            is Route.Muted -> com.mesflit.reelix.ui.MutedScreen(onBack = nav::pop)
            is Route.Collection -> com.mesflit.reelix.ui.CollectionScreen(route.login, route.collectionId, onBack = nav::pop)
            is Route.Follows -> com.mesflit.reelix.ui.FollowsScreen(route.login, route.followers, onBack = nav::pop)
            null -> Scaffold(
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    if (!(tab == Tab.HOME && com.mesflit.reelix.ui.PlayerPrefs.cleanMode)) {
                        BottomBar(tab = tab, onTab = { tab = it }, onUpload = upload)
                    }
                },
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    when (tab) {
                        Tab.HOME -> FeedScreen(feedVm, onUpload = upload, onExplore = { tab = Tab.EXPLORE })
                        Tab.EXPLORE -> ExploreScreen()
                        Tab.INBOX -> if (guest) GuestPrompt(R.string.inbox_guest) else InboxScreen()
                        Tab.ME -> when {
                            guest -> GuestPrompt(R.string.guest_desc, showSettings = true)
                            me != null -> ProfileScreen(me!!, onBack = null)
                            else -> MeLoading()
                        }
                    }
                }
            }
        }
    }
}

private fun FeedViewModel.setModeLatestAndRefresh() {
    // Yeni yüklenen reel hemen görünsün
    if (state.value.mode != com.mesflit.reelix.ui.FeedMode.LATEST) setMode(com.mesflit.reelix.ui.FeedMode.LATEST)
    else refresh()
}

@Composable
private fun BottomBar(tab: Tab, onTab: (Tab) -> Unit, onUpload: () -> Unit) {
    NavigationBar {
        @Composable
        fun item(t: Tab, label: String, on: ImageVector, off: ImageVector) = NavigationBarItem(
            selected = tab == t,
            onClick = { onTab(t) },
            icon = { Icon(if (tab == t) on else off, null) },
            label = { Text(label, maxLines = 1) },
        )
        item(Tab.HOME, stringResource(R.string.nav_home), Icons.Filled.Home, Icons.Outlined.Home)
        item(Tab.EXPLORE, stringResource(R.string.nav_explore), Icons.Filled.Explore, Icons.Outlined.Explore)
        NavigationBarItem(
            selected = false,
            onClick = onUpload,
            icon = {
                Box(
                    Modifier
                        .size(width = 52.dp, height = 34.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onPrimary) }
            },
            label = { Text(stringResource(R.string.nav_upload), maxLines = 1) },
        )
        item(Tab.INBOX, stringResource(R.string.nav_inbox), Icons.Filled.Notifications, Icons.Outlined.Notifications)
        item(Tab.ME, stringResource(R.string.nav_profile), Icons.Filled.AccountCircle, Icons.Outlined.AccountCircle)
    }
}

/** Izgaradan açılan tam ekran reel görüntüleyici. */
@Composable
private fun ViewerScreen(route: Route.Viewer, onBack: () -> Unit) {
    var reels by remember(route) { mutableStateOf<List<Reel>>(route.reels) }
    Column(Modifier.fillMaxSize().background(Color.Black).navigationBarsPadding()) {
        if (reels.isEmpty()) {
            LaunchedEffect(Unit) { onBack() }
            return@Column
        }
        ReelPager(
            reels = reels,
            onPatch = { id, f -> reels = reels.map { if (it.id == id) f(it) else it } },
            onRemove = { id -> reels = reels.filterNot { it.id == id } },
            initialPage = route.start,
            overlay = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(4.dp),
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = Color.White) }
            },
        )
    }
}

/** Profil yüklenirken; yüklenemediyse tekrar deneme ve ayarlara erişim. */
@Composable
private fun MeLoading() {
    val nav = com.mesflit.reelix.ui.LocalNav.current
    val loaded by AppGraph.social.followingLoaded.collectAsState()
    Box(Modifier.fillMaxSize()) {
        if (!loaded) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                androidx.compose.material3.Button(onClick = { AppGraph.social.load() }) {
                    Text(stringResource(R.string.retry))
                }
                androidx.compose.material3.TextButton(onClick = { nav.push(Route.Settings) }) {
                    Text(stringResource(R.string.settings))
                }
            }
        }
    }
}
