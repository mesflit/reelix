package com.mesflit.reelix.ui

import com.mesflit.reelix.data.isLegacy

import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.stringResource
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AudioTrack
import com.mesflit.reelix.data.Reel

@Composable
fun audioDisplayName(track: AudioTrack): String =
    track.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.original_audio, track.author)

@Composable
fun Avatar(url: String?, size: Dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(CircleShape).background(Color(0xFF33333D)),
    )
}

private val tokenRegex = Regex("""(?<![\p{L}\p{N}_])([#@])([\p{L}\p{N}_-]{1,40})""")

// ---------------------------------------------------------------- Yeni emojiler
// Telefonun yazı tipinde olmayan (ör. Unicode 17) emojiler Noto emoji resmiyle gösterilir.
private val glyphPaint = android.graphics.Paint()

private fun looksLikeEmoji(cluster: String): Boolean =
    cluster.codePoints().anyMatch { cp -> cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF }

private fun missingEmoji(cluster: String): Boolean = looksLikeEmoji(cluster) && !glyphPaint.hasGlyph(cluster)

/** Google Noto emoji resmi (Android'in emoji stili). */
fun emojiImageUrl(cluster: String): String {
    val cps = cluster.codePoints().filter { it != 0xFE0F }.toArray().joinToString("_") { Integer.toHexString(it) }
    return "https://fonts.gstatic.com/s/e/notoemoji/latest/$cps/512.webp"
}

/** Yedek: Twemoji (Noto'da resmi olmayan birleşik emojiler için). */
fun emojiFallbackUrl(cluster: String): String {
    val cps = cluster.codePoints().filter { it != 0xFE0F }.toArray().joinToString("-") { Integer.toHexString(it) }
    return "https://cdn.jsdelivr.net/gh/jdecked/twemoji@latest/assets/72x72/$cps.png"
}

/** Metni ekler; desteklenmeyen emojileri satır içi resim yer tutucusuyla değiştirir. */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendWithEmoji(text: String, missing: MutableSet<String>) {
    if (text.none { Character.isSurrogate(it) || it.code in 0x2600..0x2BFF }) {
        append(text)
        return
    }
    val it = android.icu.text.BreakIterator.getCharacterInstance()
    it.setText(text)
    var start = it.first()
    var end = it.next()
    while (end != android.icu.text.BreakIterator.DONE) {
        val cluster = text.substring(start, end)
        if (missingEmoji(cluster)) {
            missing += cluster
            appendInlineContent("emoji:$cluster", cluster)
        } else {
            append(cluster)
        }
        start = end
        end = it.next()
    }
}

/** #etiket ve @kullanıcı tıklanabilir metin (yeni emojiler resim olarak). */
@Composable
fun RichText(
    text: String,
    onTag: (String) -> Unit,
    onMention: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    style: TextStyle = TextStyle(color = Color.White, fontSize = 15.sp),
    linkColor: Color = Color.White,
    /** Metin [maxLines]'a sığmadıysa true */
    onOverflow: (Boolean) -> Unit = {},
) {
    val (annotated, emojis) = remember(text) {
        val missing = LinkedHashSet<String>()
        val a = buildAnnotatedString {
            var last = 0
            for (m in tokenRegex.findAll(text)) {
                appendWithEmoji(text.substring(last, m.range.first), missing)
                val isTag = m.groupValues[1] == "#"
                val value = m.groupValues[2]
                withLink(
                    LinkAnnotation.Clickable(
                        tag = m.value,
                        styles = TextLinkStyles(SpanStyle(fontWeight = FontWeight.Bold, color = linkColor)),
                    ) { if (isTag) onTag(value.lowercase()) else onMention(value) },
                ) { append(m.value) }
                last = m.range.last + 1
            }
            appendWithEmoji(text.substring(last), missing)
        }
        a to missing.toList()
    }
    val inline = remember(emojis) {
        emojis.associate { cluster ->
            "emoji:$cluster" to androidx.compose.foundation.text.InlineTextContent(
                androidx.compose.ui.text.Placeholder(
                    width = 1.2.em,
                    height = 1.2.em,
                    placeholderVerticalAlign = androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter,
                ),
            ) {
                AsyncImage(
                    model = emojiImageUrl(cluster),
                    contentDescription = cluster,
                    error = coil.compose.rememberAsyncImagePainter(emojiFallbackUrl(cluster)),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
    Text(
        annotated,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = style,
        inlineContent = inline,
        onTextLayout = { onOverflow(it.hasVisualOverflow) },
    )
}

/** İnce, sürüklenebilir video ilerleme çubuğu. */
@Composable
fun SeekBar(progress: Float, onSeek: (Float) -> Unit, modifier: Modifier = Modifier) {
    var width by remember { mutableFloatStateOf(1f) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = (dragging ?: progress).coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(22.dp)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) { detectTapGestures { onSeek(it.x / width) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = it.x / width },
                    onDragEnd = { dragging?.let(onSeek); dragging = null },
                    onDragCancel = { dragging = null },
                ) { change, _ -> dragging = (change.position.x / width).coerceIn(0f, 1f) }
            },
        contentAlignment = Alignment.BottomStart,
    ) {
        val h = if (dragging != null) 5.dp else 2.dp
        Box(Modifier.fillMaxWidth().height(h).background(Color.White.copy(alpha = 0.25f)))
        Box(Modifier.fillMaxWidth(shown).height(h).background(Color.White.copy(alpha = 0.9f)))
    }
}

/** 3 sütunlu reel ızgarası (keşfet, profil, kaydedilenler, ses sayfası). */
fun LazyGridScope.reelTiles(
    reels: List<Reel>,
    pinned: Set<String> = emptySet(),
    originalId: String? = null,
    onClick: (Int) -> Unit,
) {
    items(reels.size, key = { reels[it].id }) { i ->
        val r = reels[i]
        ReelTile(r, pinned = r.id in pinned, original = originalId != null && r.id == originalId) { onClick(i) }
    }
}

@Composable
fun ReelTile(reel: Reel, pinned: Boolean = false, original: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .aspectRatio(9f / 16f)
            .background(Brush.linearGradient(listOf(Color(0xFF2A1430), Color(0xFF141428))))
            .clickable(onClick = onClick),
    ) {
        if (reel.thumbUrl != null) {
            AsyncImage(
                model = reel.thumbUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.align(Alignment.Center).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(28.dp))
                Text(
                    reel.caption,
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (original) {
            Text(
                stringResource(R.string.original_badge),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .background(Pink.copy(alpha = 0.9f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        } else if (pinned) {
            Icon(
                Icons.Filled.PushPin, null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp).size(18.dp),
            )
        }
        if (reel.photos.size > 1) {
            Icon(
                Icons.Filled.Collections, null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp),
            )
        } else if (reel.photos.isEmpty() && reel.thumbUrl != null) {
            Icon(
                Icons.Filled.PlayArrow, null, tint = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp),
            )
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            // İzlenme varsa onu (TikTok gibi), yoksa beğeniyi göster
            if (reel.views > 0) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(15.dp))
                Text(compactCount(reel.views), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            } else {
                Icon(Icons.Filled.Favorite, null, tint = Color.White, modifier = Modifier.size(13.dp))
                Text(compactCount(reel.likes), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** Herkesin (giriş yapmadan) açabileceği web linki. */
fun webLink(reel: Reel) =
    if (reel.isLegacy) BuildConfig.WEB_URL + "#/r/" + reel.number
    else BuildConfig.WEB_URL + "#/p/" + android.net.Uri.encode(reel.author) + "/" + reel.number

fun profileLink(login: String) = BuildConfig.WEB_URL + "#/u/" + android.net.Uri.encode(login)

fun copyLink(context: Context, reel: Reel) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText("Reelix", webLink(reel)))
    toast(context, context.getString(R.string.msg_link_copied))
}

fun downloadReel(context: Context, reel: Reel) {
    val urls = reel.videoUrl?.let { listOf(it) } ?: reel.photos
    if (urls.isEmpty()) return toast(context, context.getString(R.string.no_video))
    try {
        val dm = context.getSystemService(DownloadManager::class.java)
        urls.forEachIndexed { i, url ->
            val ext = url.substringAfterLast('.', "mp4").substringBefore('?').take(4).ifBlank { "mp4" }
            val dir = if (reel.videoUrl != null) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle("Reelix · @${reel.author}")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(
                    dir,
                    "Reelix/${reel.author}-${reel.number}-${i + 1}-${System.currentTimeMillis() / 1000}.$ext",
                )
            dm.enqueue(req)
        }
        toast(context, context.getString(R.string.msg_downloading))
    } catch (e: Exception) {
        toast(context, context.getString(R.string.msg_download_failed))
    }
}
