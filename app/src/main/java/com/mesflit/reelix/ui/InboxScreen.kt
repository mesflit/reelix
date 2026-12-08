package com.mesflit.reelix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.mesflit.reelix.data.Activity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen() {
    val vm: InboxViewModel = viewModel()
    val s by vm.state.collectAsState()
    val nav = LocalNav.current

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "Gelen kutusu",
            fontWeight = FontWeight.Black,
            fontSize = 24.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        PullToRefreshBox(isRefreshing = s.loading, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                s.error?.let { err ->
                    item { Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
                }
                if (s.loaded && s.items.isEmpty() && s.error == null) {
                    item {
                        Text(
                            "Henüz bildirim yok.\nReellerine gelen beğeni ve yorumlar burada görünür.",
                            color = Color.Gray,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(40.dp),
                        )
                    }
                }
                items(s.items, key = { it.kind.name + it.actor + it.createdAt + it.reel.id }) { a ->
                    ActivityRow(
                        a,
                        onProfile = { nav.profile(a.actor) },
                        onReel = { nav.viewer("Reelin", listOf(a.reel), 0) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(a: Activity, onProfile: () -> Unit, onReel: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onReel)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.clickable(onClick = onProfile)) {
            Avatar(a.actorAvatar, 46.dp)
            val (icon, tint) = when (a.kind) {
                Activity.Kind.LIKE -> Icons.Filled.Favorite to Pink
                Activity.Kind.COMMENT -> Icons.Filled.ChatBubble to Violet
                Activity.Kind.REACTION -> Icons.Filled.EmojiEmotions to Color(0xFFFFC83D)
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .background(MaterialTheme.colorScheme.background, CircleShape)
                    .padding(2.dp),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = tint, modifier = Modifier.size(13.dp)) }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(a.actor) }
                append(" ")
                append(a.text)
                withStyle(SpanStyle(color = Color.Gray)) { append("  " + relativeTime(a.createdAt)) }
            },
            fontSize = 14.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(width = 40.dp, height = 56.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF2A1430)),
        ) {
            a.reel.thumbUrl?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
