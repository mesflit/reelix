package com.mesflit.reelix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.mesflit.reelix.R
import com.mesflit.reelix.data.Activity
import com.mesflit.reelix.data.userMessage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen() {
    val vm: InboxViewModel = viewModel()
    val s by vm.state.collectAsState()
    val nav = LocalNav.current
    val context = LocalContext.current

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.inbox)) }) },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = s.loading,
            onRefresh = vm::refresh,
            modifier = Modifier.padding(pad).fillMaxSize(),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                s.error?.let { err ->
                    item { ErrorCard(err.userMessage(context), err.isOffline(), Modifier.padding(16.dp)) }
                }
                if (s.loaded && s.items.isEmpty() && s.error == null) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Filled.NotificationsNone, null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(56.dp),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                stringResource(R.string.empty_inbox),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                items(s.items, key = { it.kind.name + it.actor + it.createdAt + it.reel.id }) { a ->
                    ActivityRow(
                        a,
                        onProfile = { nav.profile(a.actor) },
                        onReel = { nav.viewer(listOf(a.reel), 0) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(a: Activity, onProfile: () -> Unit, onReel: () -> Unit) {
    val (icon, tint) = when (a.kind) {
        Activity.Kind.LIKE -> Icons.Filled.Favorite to Pink
        Activity.Kind.COMMENT -> Icons.Filled.ChatBubble to MaterialTheme.colorScheme.primary
        Activity.Kind.REACTION -> Icons.Filled.EmojiEmotions to Color(0xFFF2A900)
    }
    val action = when (a.kind) {
        Activity.Kind.LIKE -> stringResource(R.string.activity_liked)
        Activity.Kind.COMMENT -> stringResource(R.string.activity_commented, a.detail)
        Activity.Kind.REACTION -> stringResource(R.string.activity_reacted, a.detail)
    }
    val time = relativeTime(a.createdAt)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ListItem(
        modifier = Modifier.clickable(onClick = onReel),
        leadingContent = {
            Box(Modifier.clickable(onClick = onProfile)) {
                Avatar(a.actorAvatar, 48.dp)
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(20.dp)
                        .background(MaterialTheme.colorScheme.surface, CircleShape)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp)) }
            }
        },
        headlineContent = {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(a.actor) }
                    append(" ")
                    append(action)
                    withStyle(SpanStyle(color = muted)) { append("  $time") }
                },
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        trailingContent = {
            Box(
                Modifier
                    .size(width = 42.dp, height = 56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                a.reel.thumbUrl?.let {
                    AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
        },
    )
}
