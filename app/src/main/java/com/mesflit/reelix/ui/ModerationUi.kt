package com.mesflit.reelix.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.Moderation
import com.mesflit.reelix.data.Reel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Gönderiyi moderatörlere şikâyet etme. */
@Composable
fun ReportDialog(reel: Reel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf<Moderation.Reason?>(null) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text(stringResource(R.string.report)) },
        text = {
            Column {
                Text(stringResource(R.string.report_desc), style = MaterialTheme.typography.bodySmall)
                Moderation.Reason.entries.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().clickable { reason = r },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = reason == r, onClick = { reason = r })
                        Text(stringResource(r.label))
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(500) },
                    placeholder = { Text(stringResource(R.string.report_note)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                Text(stringResource(R.string.report_public), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            TextButton(
                enabled = reason != null && !sending,
                onClick = {
                    val r = reason ?: return@TextButton
                    sending = true
                    scope.launch {
                        try {
                            AppGraph.moderation.report(reel, r, note)
                            AppGraph.social.message(R.string.msg_reported)
                            onDismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            AppGraph.social.error(e)
                            sending = false
                        }
                    }
                },
            ) {
                if (sending) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.send))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !sending) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Ayarlar → Gizlenen hesaplar */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MutedScreen(onBack: () -> Unit) {
    val muted by AppGraph.moderation.muted.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.muted_accounts)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { pad ->
        if (muted.isEmpty()) {
            Text(
                stringResource(R.string.empty_muted),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(pad).padding(24.dp),
            )
        } else {
            LazyColumn(Modifier.padding(pad)) {
                items(muted.sorted()) { login ->
                    ListItem(
                        headlineContent = { Text("@$login") },
                        trailingContent = {
                            TextButton(onClick = { AppGraph.moderation.setMuted(login, false) }) { Text(stringResource(R.string.unmute)) }
                        },
                    )
                }
            }
        }
    }
}
