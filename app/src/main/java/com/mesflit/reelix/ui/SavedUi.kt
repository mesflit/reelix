package com.mesflit.reelix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.data.SavedCollection
import com.mesflit.reelix.data.SavedData
import com.mesflit.reelix.data.userMessage
import kotlinx.coroutines.CancellationException

/** "Kaydet" penceresi: tüm kaydedilenler + koleksiyonlar (Instagram gibi). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSheet(reel: Reel, onDismiss: () -> Unit) {
    val store = AppGraph.social.saved
    val data by store.data.collectAsState()
    val saved = data.items.any { it.id == reel.id }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(
                stringResource(R.string.save_to),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.all_saved)) },
                leadingContent = { Cover(listOfNotNull(reel.thumbUrl)) },
                trailingContent = {
                    Icon(
                        if (saved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, null,
                        tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                modifier = Modifier.clickable { if (saved) store.unsave(reel.id) else store.save(reel) },
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                items(data.collections, key = { it.id }) { c ->
                    val inIt = reel.id in c.reelIds
                    ListItem(
                        headlineContent = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(pluralStringResource(R.plurals.reel_count, c.reelIds.size, c.reelIds.size)) },
                        leadingContent = { Cover(data.reelsOf(c).mapNotNull { it.thumbUrl }) },
                        trailingContent = { Checkbox(checked = inIt, onCheckedChange = { store.toggleInCollection(reel, c.id) }) },
                        modifier = Modifier.clickable { store.toggleInCollection(reel, c.id) },
                    )
                }
            }
            if (creating) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(60) },
                        label = { Text(stringResource(R.string.collection_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = name.isNotBlank(),
                        onClick = {
                            store.createCollection(name, first = reel)
                            name = ""
                            creating = false
                        },
                    ) { Text(stringResource(R.string.create)) }
                }
            } else {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.new_collection), color = MaterialTheme.colorScheme.primary) },
                    leadingContent = {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                    },
                    modifier = Modifier.clickable { creating = true },
                )
            }
            PublicNote(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}

@Composable
fun PublicNote(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Public, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Text(
            "  " + stringResource(R.string.saved_public_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Küçük kare kapak: ilk 4 kapak resminden mozaik. */
@Composable
private fun Cover(thumbs: List<String>, size: androidx.compose.ui.unit.Dp = 48.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        Mosaic(thumbs)
    }
}

@Composable
private fun Mosaic(thumbs: List<String>) {
    when {
        thumbs.isEmpty() -> Icon(
            Icons.Filled.BookmarkBorder, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize().padding(14.dp),
        )
        thumbs.size < 4 -> AsyncImage(thumbs.first(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else -> Column(Modifier.fillMaxSize()) {
            for (row in 0..1) Row(Modifier.weight(1f)) {
                for (col in 0..1) AsyncImage(
                    thumbs[row * 2 + col], null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.weight(1f).fillMaxSize().padding(0.5.dp),
                )
            }
        }
    }
}

/** Profil "Kaydedilenler" sekmesi: Tümü + koleksiyon kartları. */
fun LazyGridScope.collectionCards(
    data: SavedData,
    isMe: Boolean,
    onOpen: (collectionId: String?) -> Unit,
    onNew: () -> Unit,
) {
    item(key = "all") {
        CollectionCard(stringResource(R.string.all_saved), data.items.size, data.items.mapNotNull { it.thumbUrl }.take(4)) { onOpen(null) }
    }
    items(data.collections, key = { it.id }) { c ->
        CollectionCard(c.name, c.reelIds.size, data.reelsOf(c).mapNotNull { it.thumbUrl }.take(4)) { onOpen(c.id) }
    }
    if (isMe) item(key = "new") {
        Column(
            Modifier.padding(6.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onNew),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(36.dp)) }
            Text(stringResource(R.string.new_collection), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun CollectionCard(name: String, count: Int, thumbs: List<String>, onClick: () -> Unit) {
    Column(Modifier.padding(6.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) { Mosaic(thumbs) }
        Text(
            name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, start = 2.dp),
        )
        Text(
            pluralStringResource(R.plurals.reel_count, count, count),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp),
        )
    }
}

/** Ad sorma penceresi (yeni koleksiyon / yeniden adlandırma). */
@Composable
fun NameDialog(title: String, initial: String = "", onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                label = { Text(stringResource(R.string.collection_name)) },
                singleLine = true,
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Bir koleksiyonun (veya tüm kaydedilenlerin) reel ızgarası. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(login: String, collectionId: String?, onBack: () -> Unit) {
    val nav = LocalNav.current
    val context = LocalContext.current
    val me by AppGraph.social.me.collectAsState()
    val isMe = me != null && login.equals(me, ignoreCase = true)
    val mine by AppGraph.social.saved.data.collectAsState()
    var other by remember(login) { mutableStateOf<SavedData?>(null) }
    var error by remember(login) { mutableStateOf<Throwable?>(null) }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    if (!isMe) LaunchedEffect(login) {
        try {
            other = AppGraph.social.saved.loadPublic(login) ?: SavedData()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
    }
    val data = if (isMe) mine else other
    val collection: SavedCollection? = collectionId?.let { id -> data?.collections?.firstOrNull { it.id == id } }
    val reels = when {
        data == null -> null
        collectionId == null -> data.items
        else -> collection?.let(data::reelsOf).orEmpty()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(collection?.name ?: stringResource(R.string.all_saved), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    if (isMe && collection != null) Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.rename)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = { menu = false; renaming = true },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; confirmDelete = true },
                            )
                        }
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                error != null -> ErrorCard(error!!.userMessage(context), error!!.isOffline(), Modifier.align(Alignment.Center).padding(24.dp))
                reels == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                reels.isEmpty() -> Text(
                    stringResource(R.string.empty_collection),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(118.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) { reelTiles(reels) { i -> nav.viewer(reels, i) } }
            }
        }
    }

    if (renaming && collection != null) {
        NameDialog(stringResource(R.string.rename), collection.name, onDismiss = { renaming = false }) {
            AppGraph.social.saved.renameCollection(collection.id, it)
            renaming = false
        }
    }
    if (confirmDelete && collection != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_collection_q)) },
            text = { Text(stringResource(R.string.delete_collection_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    AppGraph.social.saved.deleteCollection(collection.id)
                    confirmDelete = false
                    onBack()
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
