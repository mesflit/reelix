package com.mesflit.reelix.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.UserHit
import com.mesflit.reelix.data.userMessage
import kotlinx.coroutines.CancellationException

/** Bir profilin takipçileri / takip ettikleri (sekmeli, kaydırdıkça yüklenir). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowsScreen(login: String, startWithFollowers: Boolean, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(if (startWithFollowers) 0 else 1) }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("@$login") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    },
                )
                PrimaryTabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.stat_followers)) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.stat_following)) })
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            // Her sekme kendi listesini tutar; sekme değişince baştan yüklenmez
            if (tab == 0) FollowList(login, followers = true) else FollowList(login, followers = false)
        }
    }
}

@Composable
private fun FollowList(login: String, followers: Boolean) {
    val context = LocalContext.current
    val following by AppGraph.social.following.collectAsState()
    var users by remember(login, followers) { mutableStateOf<List<UserHit>>(emptyList()) }
    var page by remember(login, followers) { mutableIntStateOf(1) }
    var done by remember(login, followers) { mutableStateOf(false) }
    var loading by remember(login, followers) { mutableStateOf(false) }
    var error by remember(login, followers) { mutableStateOf<Throwable?>(null) }
    val listState = rememberLazyListState()

    // Sona yaklaşınca sonraki sayfa
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 5
        }
    }
    LaunchedEffect(login, followers, page, nearEnd) {
        if (done || loading || error != null || (page > 1 && !nearEnd)) return@LaunchedEffect
        loading = true
        try {
            val next = AppGraph.repo.follows(login, followers, page)
            users = (users + next).distinctBy { it.login }
            if (next.size < 50) done = true else page++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        } finally {
            loading = false
        }
    }

    when {
        users.isEmpty() && loading -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
        users.isEmpty() && error != null -> Box(Modifier.fillMaxSize()) {
            ErrorCard(error!!.userMessage(context), error!!.isOffline(), Modifier.align(Alignment.Center).padding(24.dp))
        }
        users.isEmpty() && done -> Box(Modifier.fillMaxSize()) {
            Text(
                stringResource(R.string.no_results),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        else -> LazyColumn(state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
            items(users, key = { it.login }) { u -> UserRow(u, following.any { it.equals(u.login, true) }) }
            if (loading) item {
                Box(Modifier.fillMaxWidth().padding(16.dp)) { CircularProgressIndicator(Modifier.align(Alignment.Center)) }
            }
            error?.let { e -> item { ErrorCard(e.userMessage(context), e.isOffline(), Modifier.padding(16.dp)) } }
        }
    }
}
