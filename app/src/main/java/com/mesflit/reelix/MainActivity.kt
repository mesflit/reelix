package com.mesflit.reelix

import android.app.Application
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.ui.ExploreScreen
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

class ReelixApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent { ReelixTheme { Root() } }
    }
}

@Composable
private fun Root() {
    val token by AppGraph.tokens.token.collectAsState()
    val t = token
    if (t == null) {
        LoginScreen()
        return
    }

    val context = LocalContext.current
    LaunchedEffect(t) { AppGraph.social.load() }
    LaunchedEffect(Unit) {
        AppGraph.social.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    val nav = remember(t) { Navigator() }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    // Hesap değişince akış sıfırdan yüklensin
    val feedVm: FeedViewModel = viewModel(key = "feed-${t.hashCode()}")
    val me by AppGraph.social.me.collectAsState()

    BackHandler(enabled = nav.stack.isNotEmpty() || tab != Tab.HOME) {
        if (nav.stack.isNotEmpty()) nav.pop() else tab = Tab.HOME
    }

    CompositionLocalProvider(LocalNav provides nav) {
        when (val route = nav.stack.lastOrNull()) {
            is Route.Upload -> UploadScreen(
                onBack = nav::pop,
                onDone = {
                    nav.pop()
                    tab = Tab.HOME
                    feedVm.setModeLatestAndRefresh()
                },
            )
            is Route.Profile -> ProfileScreen(route.login, onBack = nav::pop)
            is Route.Search -> ExploreScreen(initialQuery = route.query, onBack = nav::pop)
            is Route.Viewer -> ViewerScreen(route, onBack = nav::pop)
            null -> Scaffold(
                containerColor = Color.Black,
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    BottomBar(
                        tab = tab,
                        onTab = { tab = it },
                        onUpload = { nav.push(Route.Upload) },
                    )
                },
            ) { pad ->
                Box(Modifier.padding(pad).fillMaxSize()) {
                    when (tab) {
                        Tab.HOME -> FeedScreen(
                            feedVm,
                            onUpload = { nav.push(Route.Upload) },
                            onExplore = { tab = Tab.EXPLORE },
                        )
                        Tab.EXPLORE -> ExploreScreen()
                        Tab.INBOX -> InboxScreen()
                        Tab.ME -> me?.let { ProfileScreen(it, onBack = null) }
                            ?: Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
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
    NavigationBar(containerColor = Color.Black, tonalElevation = 0.dp) {
        val colors = NavigationBarItemDefaults.colors(
            selectedIconColor = Color.White,
            selectedTextColor = Color.White,
            unselectedIconColor = Color.White.copy(alpha = 0.55f),
            unselectedTextColor = Color.White.copy(alpha = 0.55f),
            indicatorColor = Color.Transparent,
        )
        @Composable
        fun item(t: Tab, label: String, on: ImageVector, off: ImageVector) = NavigationBarItem(
            selected = tab == t,
            onClick = { onTab(t) },
            icon = { Icon(if (tab == t) on else off, label) },
            label = { Text(label) },
            colors = colors,
        )
        item(Tab.HOME, "Ana sayfa", Icons.Filled.Home, Icons.Outlined.Home)
        item(Tab.EXPLORE, "Keşfet", Icons.Filled.Search, Icons.Outlined.Search)
        NavigationBarItem(
            selected = false,
            onClick = onUpload,
            icon = {
                Box(
                    Modifier
                        .size(width = 48.dp, height = 32.dp)
                        .background(Brush.horizontalGradient(listOf(Pink, Violet)), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Add, "Yükle", tint = Color.White) }
            },
            colors = colors,
        )
        item(Tab.INBOX, "Gelen", Icons.Filled.Inbox, Icons.Outlined.Inbox)
        item(Tab.ME, "Profil", Icons.Filled.Person, Icons.Outlined.Person)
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
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", tint = Color.White) }
            },
        )
    }
}
