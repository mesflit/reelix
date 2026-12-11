package com.mesflit.reelix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PeopleOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.userMessage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun FeedScreen(vm: FeedViewModel, onUpload: () -> Unit, onExplore: () -> Unit) {
    val s by vm.state.collectAsState()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            s.reels.isEmpty() && s.loading ->
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)

            s.reels.isEmpty() -> EmptyState(
                error = s.error,
                mode = s.mode,
                onRetry = vm::refresh,
                onUpload = onUpload,
                onExplore = onExplore,
                modifier = Modifier.align(Alignment.Center),
            )

            else -> ReelPager(
                reels = s.reels,
                onPatch = vm::patch,
                onRemove = vm::remove,
                initialPage = vm.lastPage,
                resetKey = s.generation,
                onPageSettled = { vm.lastPage = it },
                onNearEnd = vm::loadMore,
            )
        }

        if (!PlayerPrefs.cleanMode) TopTabs(
            mode = s.mode,
            loading = s.loading,
            onMode = vm::setMode,
            onRefresh = vm::refresh,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun TopTabs(
    mode: FeedMode,
    loading: Boolean,
    onMode: (FeedMode) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)))
            .statusBarsPadding()
            .padding(top = 6.dp, bottom = 14.dp),
    ) {
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            ModeTab(stringResource(R.string.tab_following), mode == FeedMode.FOLLOWING) { onMode(FeedMode.FOLLOWING) }
            ModeTab(stringResource(R.string.tab_for_you), mode == FeedMode.FOR_YOU) { onMode(FeedMode.FOR_YOU) }
            ModeTab(stringResource(R.string.tab_latest), mode == FeedMode.LATEST) { onMode(FeedMode.LATEST) }
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)) {
            if (loading) {
                CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp, color = Color.White)
            } else {
                IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, stringResource(R.string.refresh), tint = Color.White) }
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
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
        Spacer(Modifier.size(4.dp))
        Box(
            Modifier
                .size(width = 22.dp, height = 3.dp)
                .clip(CircleShape)
                .background(if (selected) Color.White else Color.Transparent),
        )
    }
}

@Composable
private fun EmptyState(
    error: Throwable?,
    mode: FeedMode,
    onRetry: () -> Unit,
    onUpload: () -> Unit,
    onExplore: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            when {
                error?.isOffline() == true -> Icons.Filled.WifiOff
                error != null -> Icons.Filled.ErrorOutline
                mode == FeedMode.FOLLOWING -> Icons.Filled.PeopleOutline
                else -> Icons.Filled.VideoLibrary
            },
            null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(56.dp),
        )
        Text(
            error?.userMessage(context) ?: stringResource(
                when {
                    mode == FeedMode.FOLLOWING && AppGraph.isGuest() -> R.string.empty_following_guest
                    mode == FeedMode.FOLLOWING -> R.string.empty_following
                    else -> R.string.empty_feed
                },
            ),
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.refresh), color = Color.White) }
            if (mode == FeedMode.FOLLOWING && AppGraph.isGuest()) {
                Button(onClick = { AppGraph.social.needsLogin() }) { Text(stringResource(R.string.sign_in)) }
            } else if (mode == FeedMode.FOLLOWING) {
                Button(onClick = onExplore) { Text(stringResource(R.string.nav_explore)) }
            } else {
                Button(onClick = onUpload) { Text(stringResource(R.string.upload_reel)) }
            }
        }
        Spacer(Modifier.width(1.dp))
    }
}
