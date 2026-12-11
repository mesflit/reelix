package com.mesflit.reelix.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Profile
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.data.userMessage
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(login: String, onBack: (() -> Unit)?) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val social = AppGraph.social
    val following by social.following.collectAsState()
    val followingLoaded by social.followingLoaded.collectAsState()
    val mySaved by social.saved.data.collectAsState()
    val myReposts by social.reposts.items.collectAsState()
    var otherSaved by remember(login) { mutableStateOf<com.mesflit.reelix.data.SavedData?>(null) }
    var otherReposts by remember(login) { mutableStateOf<List<Reel>?>(null) }
    var newCollection by remember { mutableStateOf(false) }

    var profile by remember(login) { mutableStateOf<Profile?>(null) }
    var reels by remember(login) { mutableStateOf<List<Reel>?>(null) }
    var error by remember(login) { mutableStateOf<Throwable?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var tab by remember(login) { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(login, refreshTick) {
        loading = true
        error = null
        try {
            profile = AppGraph.repo.profile(login)
            reels = AppGraph.repo.userReels(login)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
            reels = reels ?: emptyList()
        } finally {
            loading = false
        }
    }

    val p = profile
    val isMe = p?.isViewer == true
    // Takip durumu: yerel liste anında güncellenir; yüklenmediyse sunucu yanıtı
    val isFollowing = if (followingLoaded) following.any { it.equals(login, true) } else p?.viewerIsFollowing == true
    val followerDelta = if (p != null && followingLoaded && isFollowing != p.viewerIsFollowing) (if (isFollowing) 1 else -1) else 0
    // Kaydedilenler ve yeniden paylaşılanlar herkese açık
    if (!isMe && p != null) LaunchedEffect(login) {
        otherSaved = runCatching { social.saved.loadPublic(login) }.getOrNull() ?: com.mesflit.reelix.data.SavedData()
        otherReposts = runCatching { social.reposts.loadPublic(login) }.getOrDefault(emptyList())
    }
    val savedData = if (isMe) mySaved else otherSaved
    val repostsList = if (isMe) myReposts else otherReposts
    // Sabitlenen reeller en üstte (sabitleme sırasıyla)
    val pinnedIds = savedData?.pinned.orEmpty()
    val shown: List<Reel> = when (tab) {
        0 -> reels.orEmpty().let { all ->
            val byId = all.associateBy { it.id }
            pinnedIds.mapNotNull { byId[it] } + all.filterNot { it.id in pinnedIds }
        }
        1 -> repostsList.orEmpty()
        else -> emptyList()
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("@$login", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                                android.content.Intent.EXTRA_TEXT,
                                context.getString(R.string.share_text, login, profileLink(login)),
                            )
                        }
                        context.startActivity(android.content.Intent.createChooser(send, context.getString(R.string.share_profile)))
                    }) { Icon(Icons.Filled.Share, stringResource(R.string.share_profile)) }
                    if (isMe) {
                        IconButton(onClick = { nav.push(Route.Settings) }) {
                            Icon(Icons.Filled.Settings, stringResource(R.string.settings))
                        }
                    } else {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.open_on_github)) },
                                    leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null) },
                                    onClick = { menu = false; uri.openUri("https://github.com/$login") },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = loading && p != null,
            onRefresh = { refreshTick++ },
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            if (p == null) {
                Box(Modifier.fillMaxSize()) {
                    val e = error
                    if (e != null) {
                        ErrorCard(e.userMessage(context), e.isOffline(), Modifier.align(Alignment.Center).padding(24.dp))
                    } else {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                }
                return@PullToRefreshBox
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(118.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Avatar(p.avatarUrl, 96.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(p.name ?: p.login, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(16.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            Stat(reels?.size ?: 0, stringResource(R.string.stat_reels))
                            Stat(p.following, stringResource(R.string.stat_following)) {
                                nav.push(Route.Follows(p.login, followers = false))
                            }
                            Stat(p.followers + followerDelta, stringResource(R.string.stat_followers)) {
                                nav.push(Route.Follows(p.login, followers = true))
                            }
                            Stat(reels.orEmpty().sumOf { it.likes }, stringResource(R.string.stat_likes))
                        }
                        p.bio?.let {
                            Spacer(Modifier.height(12.dp))
                            RichText(
                                it,
                                onTag = nav::tag,
                                onMention = nav::profile,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                linkColor = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            val m = Modifier.weight(1f)
                            when {
                                isMe -> FilledTonalButton(onClick = { uri.openUri("https://github.com/settings/profile") }, modifier = m) {
                                    Text(stringResource(R.string.edit_profile))
                                }
                                isFollowing -> FilledTonalButton(onClick = { social.toggleFollow(login) }, modifier = m) {
                                    Text(stringResource(R.string.following_button))
                                }
                                else -> Button(onClick = { social.toggleFollow(login) }, modifier = m) {
                                    Text(stringResource(R.string.follow))
                                }
                            }
                            OutlinedButton(onClick = { uri.openUri(p.url) }, modifier = m) { Text("GitHub") }
                        }
                    }
                }
                run {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PrimaryTabRow(selectedTabIndex = tab) {
                            Tab(
                                selected = tab == 0, onClick = { tab = 0 },
                                icon = { Icon(Icons.Filled.GridOn, null) },
                                text = { Text(stringResource(R.string.reels)) },
                            )
                            Tab(
                                selected = tab == 1, onClick = { tab = 1 },
                                icon = { Icon(Icons.Filled.Repeat, null) },
                                text = { Text(stringResource(R.string.reposts_tab)) },
                            )
                            Tab(
                                selected = tab == 2, onClick = { tab = 2 },
                                icon = { Icon(Icons.Filled.BookmarkBorder, null) },
                                text = { Text(stringResource(R.string.saved_tab)) },
                            )
                        }
                    }
                }
                if (tab == 2) {
                    val d = savedData
                    when {
                        d == null -> item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(40.dp)) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                        }
                        d.isEmpty && d.collections.isEmpty() && !isMe -> item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                stringResource(R.string.empty_saved_other, login),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(40.dp),
                            )
                        }
                        else -> {
                            if (isMe) item(span = { GridItemSpan(maxLineSpan) }) {
                                PublicNote(Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                            }
                            collectionCards(
                                d, isMe,
                                onOpen = { id -> nav.push(Route.Collection(login, id)) },
                                onNew = { newCollection = true },
                            )
                        }
                    }
                }
                if (tab == 1 && repostsList == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(40.dp)) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
                    }
                }
                if (tab == 1 && repostsList != null && repostsList.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            Modifier.fillMaxWidth().padding(40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Filled.Repeat, null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.empty_reposts),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                if (tab == 0 && shown.isEmpty() && reels != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            Modifier.fillMaxWidth().padding(40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Filled.VideoLibrary, null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(
                                    when {
                                        isMe -> R.string.empty_my_reels
                                        else -> R.string.empty_reels
                                    },
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                reelTiles(shown, pinned = if (tab == 0) pinnedIds.toSet() else emptySet()) { i -> nav.viewer(shown, i) }
            }
        }
    }
    if (newCollection) {
        NameDialog(stringResource(R.string.new_collection), onDismiss = { newCollection = false }) {
            social.saved.createCollection(it)
            newCollection = false
        }
    }
}

@Composable
private fun Stat(value: Int, label: String, onClick: (() -> Unit)? = null) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(compactCount(value), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
