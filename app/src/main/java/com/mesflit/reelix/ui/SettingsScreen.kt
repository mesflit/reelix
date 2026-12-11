package com.mesflit.reelix.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SwapVert
import com.mesflit.reelix.data.NotificationScheduler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Storage
import android.text.format.Formatter
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.SettingsStore
import com.mesflit.reelix.data.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val settings = AppGraph.settings
    val nav = LocalNav.current
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val theme by settings.theme.collectAsState()
    val dynamic by settings.dynamicColor.collectAsState()
    val dataSaver by settings.dataSaver.collectAsState()
    val fillVideos by settings.fillVideos.collectAsState()
    val autoScroll by settings.autoScroll.collectAsState()
    val notifications by settings.notifications.collectAsState()
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            settings.setNotifications(true)
            NotificationScheduler.sync(context, true)
        }
    }
    fun toggleNotifications(on: Boolean) {
        if (!on) {
            settings.setNotifications(false)
            NotificationScheduler.sync(context, false)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            settings.setNotifications(true)
            NotificationScheduler.sync(context, true)
        }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var cacheBytes by remember { mutableStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        cacheBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AppGraph.videoCache.usedBytes() }
    }
    var languageDialog by remember { mutableStateOf(false) }
    var themeDialog by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            androidx.compose.material3.LargeTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionHeader(stringResource(R.string.settings_appearance))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_language)) },
                supportingContent = { Text(languageName(settings.language())) },
                leadingContent = { Icon(Icons.Filled.Language, null) },
                modifier = Modifier.clickable { languageDialog = true },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_theme)) },
                supportingContent = { Text(themeName(theme)) },
                leadingContent = { Icon(Icons.Filled.DarkMode, null) },
                modifier = Modifier.clickable { themeDialog = true },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_dynamic_color)) },
                    supportingContent = { Text(stringResource(R.string.settings_dynamic_color_desc)) },
                    leadingContent = { Icon(Icons.Filled.Palette, null) },
                    trailingContent = { Switch(checked = dynamic, onCheckedChange = settings::setDynamicColor) },
                    modifier = Modifier.clickable { settings.setDynamicColor(!dynamic) },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.settings_feed))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_fill_video)) },
                supportingContent = { Text(stringResource(R.string.settings_fill_video_desc)) },
                leadingContent = { Icon(Icons.Filled.Fullscreen, null) },
                trailingContent = { Switch(checked = fillVideos, onCheckedChange = settings::setFillVideos) },
                modifier = Modifier.clickable { settings.setFillVideos(!fillVideos) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_scroll)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_scroll_desc)) },
                leadingContent = { Icon(Icons.Filled.SwapVert, null) },
                trailingContent = { Switch(checked = autoScroll, onCheckedChange = settings::setAutoScroll) },
                modifier = Modifier.clickable { settings.setAutoScroll(!autoScroll) },
            )
            if (!AppGraph.isGuest()) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_notifications)) },
                    supportingContent = { Text(stringResource(R.string.settings_notifications_desc)) },
                    leadingContent = { Icon(Icons.Filled.Notifications, null) },
                    trailingContent = { Switch(checked = notifications, onCheckedChange = ::toggleNotifications) },
                    modifier = Modifier.clickable { toggleNotifications(!notifications) },
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_data_saver)) },
                supportingContent = { Text(stringResource(R.string.settings_data_saver_desc)) },
                leadingContent = { Icon(Icons.Filled.DataSaverOn, null) },
                trailingContent = { Switch(checked = dataSaver, onCheckedChange = settings::setDataSaver) },
                modifier = Modifier.clickable { settings.setDataSaver(!dataSaver) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_video_cache)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_video_cache_desc, Formatter.formatShortFileSize(context, cacheBytes)))
                },
                leadingContent = { Icon(Icons.Filled.Storage, null) },
                trailingContent = {
                    TextButton(onClick = {
                        scope.launch {
                            AppGraph.videoCache.clear()
                            cacheBytes = AppGraph.videoCache.usedBytes()
                            toast(context, context.getString(R.string.msg_cache_cleared))
                        }
                    }) { Text(stringResource(R.string.clear)) }
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.watch_history)) },
                supportingContent = { Text(stringResource(R.string.watch_history_desc)) },
                leadingContent = { Icon(Icons.Filled.History, null) },
                modifier = Modifier.clickable { nav.push(Route.History) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.muted_accounts)) },
                leadingContent = { Icon(Icons.Filled.Block, null) },
                modifier = Modifier.clickable { nav.push(Route.Muted) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.reset_recommendations)) },
                supportingContent = { Text(stringResource(R.string.reset_recommendations_desc)) },
                leadingContent = { Icon(Icons.Filled.RestartAlt, null) },
                modifier = Modifier.clickable { confirmReset = true },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader(stringResource(R.string.settings_about))
            ListItem(
                headlineContent = { Text(stringResource(R.string.app_name)) },
                supportingContent = { Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)) },
                leadingContent = { Icon(Icons.Filled.Info, null) },
            )
            // Oturum GitHub tarafından iptal edildiyse ne zaman ve hangi istekte (hata bildirmek için)
            AppGraph.tokens.lastSignOut?.let { reason ->
                ListItem(
                    headlineContent = { Text(stringResource(R.string.last_signout)) },
                    supportingContent = { Text(reason) },
                    leadingContent = { Icon(Icons.Filled.Info, null) },
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_source_code)) },
                supportingContent = { Text("github.com/mesflit/reelix") },
                leadingContent = { Icon(Icons.Filled.Code, null) },
                modifier = Modifier.clickable { uri.openUri("https://github.com/mesflit/reelix") },
            )
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.logout), color = MaterialTheme.colorScheme.error)
                },
                leadingContent = {
                    Icon(Icons.AutoMirrored.Filled.Logout, null, tint = MaterialTheme.colorScheme.error)
                },
                modifier = Modifier.clickable { confirmLogout = true },
            )
        }
    }

    if (languageDialog) LanguageDialog(onDismiss = { languageDialog = false })
    if (themeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries.map { it to themeName(it) },
            selected = theme,
            onSelect = { settings.setTheme(it); themeDialog = false },
            onDismiss = { themeDialog = false },
        )
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            icon = { Icon(Icons.Filled.RestartAlt, null) },
            title = { Text(stringResource(R.string.reset_recommendations_q)) },
            text = { Text(stringResource(R.string.reset_recommendations_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    AppGraph.interactions.clear()
                    confirmReset = false
                    toast(context, context.getString(R.string.msg_recommendations_reset))
                }) { Text(stringResource(R.string.reset)) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(stringResource(R.string.logout_q)) },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; AppGraph.logout() }) { Text(stringResource(R.string.logout)) }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
fun languageName(tag: String): String =
    if (tag.isBlank()) stringResource(R.string.language_system)
    else SettingsStore.LANGUAGES.firstOrNull { it.first.equals(tag, true) || it.first.substringBefore('-').equals(tag.substringBefore('-'), true) }?.second
        ?: tag

@Composable
private fun themeName(mode: ThemeMode) = stringResource(
    when (mode) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    },
)

/** Dil seçimi (giriş ekranından da açılır). */
@Composable
fun LanguageDialog(onDismiss: () -> Unit) {
    val settings = AppGraph.settings
    val current = settings.language()
    val options = listOf("" to stringResource(R.string.language_system)) + SettingsStore.LANGUAGES
    val selected = options.firstOrNull { it.first.equals(current, true) }?.first
        ?: options.firstOrNull { it.first.isNotEmpty() && it.first.substringBefore('-').equals(current.substringBefore('-'), true) }?.first
        ?: ""
    ChoiceDialog(
        title = stringResource(R.string.settings_language),
        options = options,
        selected = selected,
        onSelect = { tag -> onDismiss(); settings.setLanguage(tag) },
        onDismiss = onDismiss,
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = value == selected, role = Role.RadioButton) { onSelect(value) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Text(label, modifier = Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
