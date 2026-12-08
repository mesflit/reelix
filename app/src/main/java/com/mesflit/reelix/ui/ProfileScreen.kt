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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Profile
import com.mesflit.reelix.data.Reel
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(login: String, onBack: (() -> Unit)?) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val social = AppGraph.social
    val following by social.following.collectAsState()
    val saved by social.saved.items.collectAsState()

    var profile by remember(login) { mutableStateOf<Profile?>(null) }
    var reels by remember(login) { mutableStateOf<List<Reel>?>(null) }
    var error by remember(login) { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var tab by remember(login) { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    LaunchedEffect(login, refreshTick) {
        loading = true
        error = null
        try {
            profile = AppGraph.repo.profile(login)
            reels = AppGraph.repo.userReels(login)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
            reels = reels ?: emptyList()
        } finally {
            loading = false
        }
    }

    val p = profile
    val isMe = p?.isViewer == true
    // Takip durumu: önce yerel liste (anında güncellenir), sonra sunucu yanıtı
    val isFollowing = following.any { it.equals(login, true) } ||
        (p?.viewerIsFollowing == true && !AppGraph.social.followingLoaded.value)
    val followerDelta = if (p != null && isFollowing != p.viewerIsFollowing) (if (isFollowing) 1 else -1) else 0
    val shown: List<Reel> = if (tab == 1 && isMe) saved else reels.orEmpty()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Text(
                "@$login",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                modifier = Modifier.weight(1f),
                textAlign = if (onBack == null) TextAlign.Start else TextAlign.Center,
            )
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menü") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("GitHub'da aç") },
                        leadingIcon = { Icon(Icons.Filled.OpenInBrowser, null) },
                        onClick = { menu = false; uri.openUri("https://github.com/$login") },
                    )
                    if (isMe) {
                        DropdownMenuItem(
                            text = { Text("Önerileri sıfırla") },
                            leadingIcon = { Icon(Icons.Filled.RestartAlt, null) },
                            onClick = { menu = false; confirmReset = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Çıkış yap") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Logout, null) },
                            onClick = { menu = false; AppGraph.logout() },
                        )
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = loading && p != null,
            onRefresh = { refreshTick++ },
            modifier = Modifier.fillMaxSize(),
        ) {
            if (p == null) {
                Box(Modifier.fillMaxSize()) {
                    if (error != null) {
                        Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                    } else {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                }
                return@PullToRefreshBox
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Avatar(p.avatarUrl, 96.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(p.name ?: p.login, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            Stat(reels?.size ?: 0, "Reel")
                            Stat(p.following, "Takip")
                            Stat(p.followers + followerDelta, "Takipçi")
                            Stat(reels.orEmpty().sumOf { it.likes }, "Beğeni")
                        }
                        p.bio?.let {
                            Spacer(Modifier.height(12.dp))
                            RichText(
                                it,
                                onTag = nav::tag,
                                onMention = nav::profile,
                                style = MaterialTheme.typography.bodyMedium.copy(textAlign = TextAlign.Center, color = Color.White),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            when {
                                isMe -> OutlinedButton(onClick = { uri.openUri("https://github.com/settings/profile") }) {
                                    Text("Profili düzenle")
                                }
                                isFollowing -> OutlinedButton(onClick = { social.toggleFollow(login) }) { Text("Takiptesin") }
                                else -> Button(onClick = { social.toggleFollow(login) }) { Text("Takip et") }
                            }
                            OutlinedButton(onClick = { uri.openUri(p.url) }) { Text("GitHub") }
                        }
                    }
                }
                if (isMe) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        TabRow(selectedTabIndex = tab) {
                            Tab(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.GridOn, "Reeller") })
                            Tab(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.Bookmark, "Kaydedilenler") })
                        }
                    }
                }
                if (shown.isEmpty() && reels != null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            when {
                                tab == 1 -> "Kaydettiğin reeller burada görünür (sadece sen görürsün)."
                                isMe -> "Henüz reel paylaşmadın."
                                else -> "Henüz reel yok."
                            },
                            color = Color.Gray,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                        )
                    }
                }
                reelTiles(shown) { i -> nav.viewer(if (tab == 1) "Kaydedilenler" else "@$login", shown, i) }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Önerileri sıfırla?") },
            text = { Text("\"Senin için\" akışının öğrendiği izleme alışkanlıkların bu cihazdan silinir.") },
            confirmButton = {
                TextButton(onClick = {
                    AppGraph.interactions.clear()
                    confirmReset = false
                    toast(context, "Öneriler sıfırlandı")
                }) { Text("Sıfırla") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Vazgeç") } },
        )
    }
}

@Composable
private fun Stat(value: Int, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(compactCount(value), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(label, color = Color.Gray, fontSize = 12.sp)
    }
}
