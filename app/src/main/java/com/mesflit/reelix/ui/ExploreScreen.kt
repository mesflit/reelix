package com.mesflit.reelix.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.data.UserHit
import com.mesflit.reelix.data.userMessage
import kotlinx.coroutines.CancellationException

/**
 * Keşfet: arama, gündem etiketleri, popüler reeller.
 * [initialQuery] verilirse doğrudan arama sonuçlarıyla açılır (#etiket, @kullanıcı).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(initialQuery: String? = null, onBack: (() -> Unit)? = null) {
    val nav = LocalNav.current
    val focus = LocalFocusManager.current
    var input by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                }
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (input.isNotEmpty()) {
                            IconButton(onClick = { input = ""; query = null }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.clear))
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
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
                    nav.viewer(reels, i)
                }
            } else {
                SearchResults(q)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Discover(onTag: (String) -> Unit, onOpen: (List<Reel>, Int) -> Unit) {
    val vm: ExploreViewModel = viewModel()
    val s by vm.state.collectAsState()
    val context = LocalContext.current

    PullToRefreshBox(isRefreshing = s.loading, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(118.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (s.tags.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        SectionTitle(stringResource(R.string.trending_tags))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(s.tags) { tag ->
                                SuggestionChip(
                                    onClick = { onTag(tag) },
                                    label = { Text("#$tag") },
                                    icon = { Icon(Icons.Filled.Tag, null, Modifier.padding(0.dp)) },
                                )
                            }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(stringResource(R.string.popular)) }
            s.error?.let { err ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    ErrorCard(err.userMessage(context), err.isOffline(), Modifier.padding(16.dp))
                }
            }
            reelTiles(s.trending) { i -> onOpen(s.trending, i) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchResults(query: String) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val isTag = query.startsWith("#")
    val isUser = query.startsWith("@")
    var tab by remember(query) { mutableIntStateOf(if (isUser) 1 else 0) }
    var reels by remember(query) { mutableStateOf<List<Reel>?>(null) }
    var users by remember(query) { mutableStateOf<List<UserHit>?>(null) }
    var error by remember(query) { mutableStateOf<Throwable?>(null) }
    val following by AppGraph.social.following.collectAsState()

    LaunchedEffect(query) {
        try {
            reels = if (!isUser) AppGraph.repo.searchReels(query) else emptyList()
            users = if (!isTag) AppGraph.repo.searchUsers(query) else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
            reels = reels ?: emptyList()
            users = users ?: emptyList()
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (isTag) {
            ListItem(
                headlineContent = { Text(query, style = MaterialTheme.typography.headlineSmall) },
                supportingContent = {
                    reels?.let { Text(pluralStringResource(R.plurals.reel_count, it.size, it.size)) }
                },
                leadingContent = {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(Icons.Filled.Tag, null, Modifier.padding(12.dp))
                    }
                },
            )
        } else {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.reels)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.accounts)) })
            }
        }
        error?.let { ErrorCard(it.userMessage(context), it.isOffline(), Modifier.padding(16.dp)) }

        Box(Modifier.fillMaxSize()) {
            if (tab == 0 || isTag) {
                val list = reels
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isEmpty() -> EmptyResults(Modifier.align(Alignment.Center))
                    else -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(118.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) { reelTiles(list) { i -> nav.viewer(list, i) } }
                }
            } else {
                val list = users
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isEmpty() -> EmptyResults(Modifier.align(Alignment.Center))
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
private fun EmptyResults(modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.SearchOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
        Text(stringResource(R.string.no_results), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun UserRow(u: UserHit, isFollowing: Boolean) {
    val nav = LocalNav.current
    val me by AppGraph.social.me.collectAsState()
    ListItem(
        headlineContent = { Text(u.login) },
        supportingContent = u.name?.let { { Text(it) } },
        leadingContent = { Avatar(u.avatarUrl, 44.dp) },
        trailingContent = {
            if (!u.login.equals(me, true)) {
                if (isFollowing) {
                    FilledTonalButton(onClick = { AppGraph.social.toggleFollow(u.login) }) {
                        Text(stringResource(R.string.following_button))
                    }
                } else {
                    Button(onClick = { AppGraph.social.toggleFollow(u.login) }) { Text(stringResource(R.string.follow)) }
                }
            }
        },
        modifier = Modifier.clickable { nav.profile(u.login) },
    )
}
