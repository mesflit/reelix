package com.mesflit.reelix.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

val Pink = Color(0xFFFF3D7F)
val Violet = Color(0xFF7A3DFF)

private val scheme = darkColorScheme(
    primary = Pink,
    onPrimary = Color.White,
    secondary = Violet,
    background = Color(0xFF0B0B0F),
    surface = Color(0xFF15151C),
    surfaceVariant = Color(0xFF22222C),
    surfaceContainerLow = Color(0xFF15151C),
)

@Composable
fun ReelixTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme) {
        // Siyah zeminli ekranlarda varsayılan yazı rengi de beyaz olsun
        CompositionLocalProvider(LocalContentColor provides Color.White, content = content)
    }
}

fun compactCount(n: Int): String = when {
    n >= 1_000_000 -> String.format(Locale.US, "%.1fM", n / 1_000_000f).replace(".0M", "M")
    n >= 1_000 -> String.format(Locale.US, "%.1fB", n / 1_000f).replace(".0B", "B")
    else -> n.toString()
}

fun relativeTime(iso: String): String {
    val t = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val d = Duration.between(t, Instant.now())
    return when {
        d.toMinutes() < 1 -> "şimdi"
        d.toHours() < 1 -> "${d.toMinutes()} dk"
        d.toDays() < 1 -> "${d.toHours()} sa"
        d.toDays() < 7 -> "${d.toDays()} g"
        else -> DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault()).format(t)
    }
}
