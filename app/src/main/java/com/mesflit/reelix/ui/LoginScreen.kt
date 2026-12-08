package com.mesflit.reelix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mesflit.reelix.R
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.userMessage
import java.io.IOException

@Composable
fun LoginScreen(onSkip: (() -> Unit)? = null, vm: LoginViewModel = viewModel()) {
    val s by vm.state.collectAsState()
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var token by remember { mutableStateOf("") }
    var languageDialog by remember { mutableStateOf(false) }

    Scaffold { pad ->
        Box(Modifier.padding(pad).fillMaxSize().imePadding()) {
            TextButton(
                onClick = { languageDialog = true },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                Icon(Icons.Filled.Language, null, modifier = Modifier.size(18.dp))
                Text("  " + languageName(AppGraph.settings.language()))
            }
            Column(
                Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Logo
                Box(
                    Modifier
                        .size(88.dp)
                        .background(Brush.linearGradient(listOf(Pink, Violet)), RoundedCornerShape(26.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(52.dp)) }
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.login_tagline),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))

                val code = s.userCode
                if (code != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(stringResource(R.string.login_enter_code), style = MaterialTheme.typography.titleMedium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp))
                                    .clickable {
                                        clipboard.setText(AnnotatedString(code))
                                        toast(context, context.getString(R.string.msg_copied))
                                    }
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                Text(code, fontSize = 30.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                Icon(Icons.Filled.ContentCopy, stringResource(R.string.copy), modifier = Modifier.padding(start = 12.dp).size(20.dp))
                            }
                            Button(onClick = { s.verificationUri?.let(uri::openUri) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(18.dp))
                                Text("  " + stringResource(R.string.login_open_github))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("  " + stringResource(R.string.login_waiting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = vm::cancel) { Text(stringResource(R.string.cancel)) }
                        }
                    }
                } else {
                    Button(
                        onClick = { vm.startDeviceFlow { v -> runCatching { uri.openUri(v) } } },
                        enabled = vm.deviceFlowAvailable && !s.busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        if (s.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Text(stringResource(R.string.login_github))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        HorizontalDivider(Modifier.weight(1f))
                        Text(
                            "  " + stringResource(R.string.or) + "  ",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        HorizontalDivider(Modifier.weight(1f))
                    }

                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text(stringResource(R.string.login_token)) },
                        supportingText = { Text(stringResource(R.string.login_token_hint)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { vm.loginWithToken(token) },
                        enabled = token.isNotBlank() && !s.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.login_with_token)) }

                    if (onSkip != null) {
                        TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.continue_as_guest))
                        }
                    }
                }

                s.error?.let { err ->
                    ErrorCard(err.userMessage(context), offline = err.isOffline())
                }
            }
        }
    }
    if (languageDialog) LanguageDialog(onDismiss = { languageDialog = false })
}

fun Throwable.isOffline(): Boolean {
    var c: Throwable? = this
    while (c != null) {
        if (c is java.net.UnknownHostException || c is java.net.ConnectException) return true
        c = c.cause
    }
    return this is IOException && this !is com.mesflit.reelix.data.ApiException
}

@Composable
fun ErrorCard(text: String, offline: Boolean = false, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (offline) {
                Icon(Icons.Filled.WifiOff, null, modifier = Modifier.padding(end = 12.dp))
            }
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Misafir kullanıcıya giriş gerektiren sekmelerde gösterilen kart. */
@Composable
fun GuestPrompt(@androidx.annotation.StringRes desc: Int, showSettings: Boolean = false) {
    val nav = LocalNav.current
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            if (showSettings) {
                androidx.compose.material3.IconButton(
                    onClick = { nav.push(Route.Settings) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                ) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
            }
            Column(
                Modifier.align(Alignment.Center).widthIn(max = 420.dp).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    Modifier.size(72.dp).background(Brush.linearGradient(listOf(Pink, Violet)), RoundedCornerShape(22.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Person, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
                Text(stringResource(R.string.guest_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    stringResource(desc),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = { nav.push(Route.Login) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text(stringResource(R.string.sign_in))
                }
            }
        }
    }
}
