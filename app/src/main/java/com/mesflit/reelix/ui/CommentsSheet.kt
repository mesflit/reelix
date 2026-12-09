package com.mesflit.reelix.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.ui.draw.clip
import com.mesflit.reelix.data.ReelFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.R
import com.mesflit.reelix.data.userMessage
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.mesflit.reelix.data.Comment
import com.mesflit.reelix.data.Reel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    reel: Reel,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
    onProfile: (String) -> Unit,
    onDeleted: () -> Unit = {},
) {
    val me by AppGraph.social.me.collectAsState()
    val scope = rememberCoroutineScope()
    val nav = LocalNav.current
    val listState = rememberLazyListState()
    val focus = remember { FocusRequester() }
    var comments by remember { mutableStateOf<List<Comment>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var text by remember { mutableStateOf(TextFieldValue("")) }
    var image by remember { mutableStateOf<android.net.Uri?>(null) }
    var uploadProgress by remember { mutableStateOf<Float?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    val imagePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) image = uri }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(reel.id) {
        try {
            comments = AppGraph.repo.comments(reel.id)
            if (!comments.isNullOrEmpty()) listState.scrollToItem(comments!!.lastIndex)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
            comments = emptyList()
        }
    }

    fun patch(id: String, f: (Comment) -> Comment) {
        comments = comments?.map { if (it.id == id) f(it) else it }
    }

    fun toggleLike(c: Comment) {
        if (AppGraph.social.needsLogin()) return
        val target = !c.liked
        patch(c.id) { it.copy(liked = target, likes = (it.likes + if (target) 1 else -1).coerceAtLeast(0)) }
        scope.launch {
            try {
                AppGraph.repo.setLiked(c.id, target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                patch(c.id) { it.copy(liked = c.liked, likes = c.likes) }
                error = e
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.75f).imePadding()) {
            Text(
                pluralStringResource(R.plurals.comment_count, maxOf(reel.comments, comments?.size ?: 0), compactCount(maxOf(reel.comments, comments?.size ?: 0))),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val list = comments
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    list.isEmpty() -> Text(
                        error?.userMessage(context) ?: stringResource(R.string.empty_comments),
                        color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    )
                    else -> LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(list, key = { it.id }) { c ->
                            CommentRow(
                                c,
                                onProfile = { onProfile(c.author) },
                                onLike = { toggleLike(c) },
                                onReply = {
                                    val t = "@${c.author} "
                                    text = TextFieldValue(t, TextRange(t.length))
                                    runCatching { focus.requestFocus() }
                                },
                                onTag = { tag -> onDismiss(); nav.tag(tag) },
                                onMention = onProfile,
                                onImage = { viewing = it },
                                canDelete = me != null && c.author.equals(me, ignoreCase = true),
                                onDelete = {
                                    scope.launch {
                                        try {
                                            AppGraph.repo.deleteComment(c.id)
                                            comments = comments?.filterNot { it.id == c.id }
                                            onDeleted()
                                            toast(context, context.getString(R.string.msg_deleted))
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            error = e
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (error != null && !comments.isNullOrEmpty()) {
                Text(error!!.userMessage(context), color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }
            if (AppGraph.isGuest()) {
                androidx.compose.material3.FilledTonalButton(
                    onClick = { AppGraph.social.needsLogin() },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(stringResource(R.string.sign_in_to_comment)) }
            } else Column {
            // Seçilen fotoğraf/GIF önizlemesi
            image?.let { uri ->
                Box(Modifier.padding(start = 16.dp, top = 4.dp)) {
                    coil.compose.AsyncImage(
                        model = uri,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)),
                    )
                    if (uploadProgress == null) {
                        androidx.compose.material3.FilledTonalIconButton(
                            onClick = { image = null },
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp),
                        ) { Icon(Icons.Filled.Close, stringResource(R.string.remove), modifier = Modifier.size(16.dp)) }
                    } else {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { uploadProgress ?: 0f },
                            modifier = Modifier.align(Alignment.BottomCenter).width(88.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    enabled = !sending,
                    onClick = {
                        imagePicker.launch(
                            androidx.activity.result.PickVisualMediaRequest(
                                androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                            ),
                        )
                    },
                ) { Icon(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.attach_image)) }
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.text.length <= 2000) text = it },
                    placeholder = { Text(stringResource(R.string.write_comment)) },
                    maxLines = 4,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                IconButton(
                    enabled = (text.text.isNotBlank() || image != null) && !sending,
                    onClick = {
                        sending = true
                        error = null
                        scope.launch {
                            try {
                                // Önce fotoğraf/GIF yüklenir, linki yoruma eklenir
                                val imageUrl = image?.let { uri ->
                                    uploadProgress = 0f
                                    val up = AppGraph.uploader(context)
                                    up.uploadImage(uri, up.login()) { p -> uploadProgress = p }
                                }
                                val c = AppGraph.repo.addComment(reel.id, ReelFormat.commentBody(text.text, imageUrl))
                                image = null
                                val updated = comments.orEmpty() + c
                                comments = updated
                                text = TextFieldValue("")
                                onAdded()
                                listState.animateScrollToItem(updated.lastIndex)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e
                            } finally {
                                sending = false
                                uploadProgress = null
                            }
                        }
                    },
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send), tint = MaterialTheme.colorScheme.primary)
                }
            }
            }
        }
    }
    viewing?.let { ImageViewer(it) { viewing = null } }
}

@Composable
private fun ImageViewer(url: String, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            coil.compose.AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CommentRow(
    c: Comment,
    onProfile: () -> Unit,
    onLike: () -> Unit,
    onReply: () -> Unit,
    onTag: (String) -> Unit,
    onMention: (String) -> Unit,
    onImage: (String) -> Unit,
    canDelete: Boolean = false,
    onDelete: () -> Unit = {},
) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_comment_q)) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    val text = remember(c.body) { ReelFormat.commentText(c.body) }
    val images = remember(c.body) { ReelFormat.commentImages(c.body) }
    var expanded by remember { mutableStateOf(false) }
    var overflows by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    // Uzun bas: kopyala / yanıtla
    Box {
    androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        if (text.isNotEmpty()) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.copy)) },
                leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                onClick = {
                    menu = false
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(text))
                    toast(context, context.getString(R.string.msg_copied))
                },
            )
        }
        androidx.compose.material3.DropdownMenuItem(
            text = { Text(stringResource(R.string.reply)) },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, null) },
            onClick = { menu = false; onReply() },
        )
        if (canDelete) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; confirmDelete = true },
            )
        }
    }
    Row(
        Modifier.combinedClickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
            onClick = {},
            onLongClick = { menu = true },
        ),
    ) {
        Avatar(c.avatarUrl, 34.dp, Modifier.clickable(onClick = onProfile))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "@${c.author}",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = Color.Gray,
                modifier = Modifier.clickable(onClick = onProfile),
            )
            if (text.isNotEmpty()) {
                RichText(
                    text,
                    onTag = onTag,
                    onMention = onMention,
                    maxLines = if (expanded) Int.MAX_VALUE else 6,
                    style = TextStyle(fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface),
                    linkColor = MaterialTheme.colorScheme.primary,
                    onOverflow = { if (!expanded) overflows = it },
                )
                if (overflows || expanded) {
                    Text(
                        stringResource(if (expanded) R.string.show_less else R.string.read_more),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 2.dp).clickable { expanded = !expanded },
                    )
                }
            }
            images.forEach { url ->
                coil.compose.AsyncImage(
                    model = url,
                    contentDescription = stringResource(R.string.photo),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth(0.75f)
                        .heightIn(max = 260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onImage(url) },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text(relativeTime(c.createdAt), color = Color.Gray, fontSize = 12.sp)
                Text(
                    stringResource(R.string.reply),
                    color = Color.Gray,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onReply),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onLike)) {
            Icon(
                if (c.liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                stringResource(R.string.like),
                tint = if (c.liked) Pink else Color.Gray,
                modifier = Modifier.size(18.dp),
            )
            if (c.likes > 0) Text(compactCount(c.likes), color = Color.Gray, fontSize = 11.sp)
        }
    }
    }
}
