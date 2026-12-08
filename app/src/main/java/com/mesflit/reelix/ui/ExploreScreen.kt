package com.mesflit.reelix.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.data.UserHit
import kotlinx.coroutines.CancellationException

/**
 * Keşfet: arama kutusu, popüler etiketler, popüler reeller ızgarası.
 * [initialQuery] verilirse doğrudan arama sonuçlarıyla açılır (#etiket, @kullanıcı).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(initialQuery: String? = null, onBack: (() -> Unit)? = null) {
    val nav = LocalNav.current
    val focus = LocalFocusManager.current
    var input by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") }
            }
            TextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Ara: reel, #etiket, @kullanıcı") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (input.isNotEmpty()) {
                        IconButton(onClick = { input = ""; query = null }) { Icon(Icons.Filled.Close, "Temizle") }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    query = input.trim().ifBlank { null }
                    focus.clearFocus()
                }),
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
        }

        val q = query
        if (q == null) {
            Discover(onTag = { tag -> input = "#$tag"; query = "#$tag" }) { reels, i ->
                nav.viewer("Keşfet", reels, i)
            }
        } else {
            SearchResults(q)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Discover(onTag: (String) -> Unit, onOpen: (List<Reel>, Int) -> Unit) {
    val vm: ExploreViewModel = viewModel()
    val s by vm.state.collectAsState()

    PullToRefreshBox(isRefreshing = s.loading, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (s.tags.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(s.tags) { tag ->
                            AssistChip(onClick = { onTag(tag) }, label = { Text("#$tag") })
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Popüler",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            s.error?.let { err ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                }
            }
            reelTiles(s.trending) { i -> onOpen(s.trending, i) }
        }
    }
}

@Composable
private fun SearchResults(query: String) {
    val nav = LocalNav.current
    val isTag = query.startsWith("#")
    val isUser = query.startsWith("@")
    var tab by remember(query) { mutableIntStateOf(if (isUser) 1 else 0) }
    var reels by remember(query) { mutableStateOf<List<Reel>?>(null) }
    var users by remember(query) { mutableStateOf<List<UserHit>?>(null) }
    var error by remember(query) { mutableStateOf<String?>(null) }
    val following by AppGraph.social.following.collectAsState()

    LaunchedEffect(query) {
        try {
            if (!isUser) reels = AppGraph.repo.searchReels(query) else reels = emptyList()
            users = if (!isTag) AppGraph.repo.searchUsers(query) else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
            reels = reels ?: emptyList()
            users = users ?: emptyList()
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (isTag) {
            Text(
                query,
                fontSize = 26.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            reels?.let { Text("${it.size} reel", color = Color.Gray, modifier = Modifier.padding(horizontal = 16.dp)) }
        } else {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Reeller") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Hesaplar") })
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }

        Box(Modifier.fillMaxSize()) {
            if (tab == 0 || isTag) {
                val list = reels
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isEmpty() -> Text("Sonuç yok", color = Color.Gray, modifier = Modifier.align(Alignment.Center))
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) { reelTiles(list) { i -> nav.viewer(query, list, i) } }
                }
            } else {
                val list = users
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isEmpty() -> Text("Sonuç yok", color = Color.Gray, modifier = Modifier.align(Alignment.Center))
                    else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(list, key = { it.login }) { u ->
                            UserRow(u, following.any { it.equals(u.login, true) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UserRow(u: UserHit, isFollowing: Boolean) {
    val nav = LocalNav.current
    val me by AppGraph.social.me.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { nav.profile(u.login) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(u.avatarUrl, 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(u.login, fontWeight = FontWeight.SemiBold)
            u.name?.let { Text(it, color = Color.Gray, fontSize = 13.sp) }
        }
        if (!u.login.equals(me, true)) {
            if (isFollowing) {
                OutlinedButton(onClick = { AppGraph.social.toggleFollow(u.login) }) { Text("Takiptesin") }
            } else {
                androidx.compose.material3.Button(onClick = { AppGraph.social.toggleFollow(u.login) }) { Text("Takip et") }
            }
        }
    }
}
