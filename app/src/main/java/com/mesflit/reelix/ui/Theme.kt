package com.mesflit.reelix.ui

import android.icu.text.CompactDecimalFormat
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.ThemeMode
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Marka renkleri (video üstü vurgular için sabit). */
val Pink = Color(0xFFE8457C)
val Violet = Color(0xFF7A3DFF)

// Pembe tohum renginden türetilmiş Material 3 renk şemaları
private val LightScheme = lightColorScheme(
    primary = Color(0xFFA6305B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E1),
    onPrimaryContainer = Color(0xFF3F001B),
    secondary = Color(0xFF74565E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9E1),
    onSecondaryContainer = Color(0xFF2B151B),
    tertiary = Color(0xFF7C5635),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDCC2),
    onTertiaryContainer = Color(0xFF2E1500),
    background = Color(0xFFFFF8F8),
    onBackground = Color(0xFF22191B),
    surface = Color(0xFFFFF8F8),
    onSurface = Color(0xFF22191B),
    surfaceVariant = Color(0xFFF3DDE1),
    onSurfaceVariant = Color(0xFF524346),
    outline = Color(0xFF847376),
    outlineVariant = Color(0xFFD6C2C5),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFEF0F2),
    surfaceContainer = Color(0xFFF8EAEC),
    surfaceContainerHigh = Color(0xFFF2E4E6),
    surfaceContainerHighest = Color(0xFFECDFE1),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFFB1C5),
    onPrimary = Color(0xFF65002F),
    primaryContainer = Color(0xFF861844),
    onPrimaryContainer = Color(0xFFFFD9E1),
    secondary = Color(0xFFE3BDC5),
    onSecondary = Color(0xFF422930),
    secondaryContainer = Color(0xFF5B3F46),
    onSecondaryContainer = Color(0xFFFFD9E1),
    tertiary = Color(0xFFEFBD94),
    onTertiary = Color(0xFF48290B),
    tertiaryContainer = Color(0xFF623F1F),
    onTertiaryContainer = Color(0xFFFFDCC2),
    background = Color(0xFF191113),
    onBackground = Color(0xFFEFDFE1),
    surface = Color(0xFF191113),
    onSurface = Color(0xFFEFDFE1),
    surfaceVariant = Color(0xFF524346),
    onSurfaceVariant = Color(0xFFD6C2C5),
    outline = Color(0xFF9F8C90),
    outlineVariant = Color(0xFF524346),
    surfaceContainerLowest = Color(0xFF140C0E),
    surfaceContainerLow = Color(0xFF22191B),
    surfaceContainer = Color(0xFF261D1F),
    surfaceContainerHigh = Color(0xFF31282A),
    surfaceContainerHighest = Color(0xFF3C3234),
)

@Composable
fun ReelixTheme(content: @Composable () -> Unit) {
    val mode by AppGraph.settings.theme.collectAsState()
    val dynamic by AppGraph.settings.dynamicColor.collectAsState()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = when {
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkScheme
        else -> LightScheme
    }
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}

/** Dile göre kısaltılmış sayı: 1,2 B / 1.2K / 1,2 тыс. */
@Composable
fun compactCount(n: Int): String {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val fmt = remember(locale) { CompactDecimalFormat.getInstance(locale, CompactDecimalFormat.CompactStyle.SHORT) }
    return if (n < 1000) n.toString() else fmt.format(n)
}

/** "şimdi", "5 dk", "3 sa", "2 g" veya tarih. */
@Composable
fun relativeTime(iso: String): String {
    val t = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val d = Duration.between(t, Instant.now())
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    return when {
        d.toMinutes() < 1 -> stringResource(R.string.time_now)
        d.toHours() < 1 -> stringResource(R.string.time_minutes, d.toMinutes())
        d.toDays() < 1 -> stringResource(R.string.time_hours, d.toHours())
        d.toDays() < 7 -> stringResource(R.string.time_days, d.toDays())
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            .withZone(ZoneId.systemDefault()).format(t)
    }
}
