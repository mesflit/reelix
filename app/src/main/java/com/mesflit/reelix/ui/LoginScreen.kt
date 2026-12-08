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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun LoginScreen(vm: LoginViewModel = viewModel()) {
    val s by vm.state.collectAsState()
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    var token by remember { mutableStateOf("") }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1A0B1F), Color(0xFF0B0B0F))))
            .systemBarsPadding()
            .imePadding(),
    ) {
        Column(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Reelix", fontSize = 44.sp, fontWeight = FontWeight.Black, color = Pink)
            Text(
                "GitHub Discussions üzerinde kısa videolar",
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))

            val code = s.userCode
            if (code != null) {
                Text("Bu kodu GitHub'da gir:", color = Color.White)
                Text(
                    code,
                    fontSize = 34.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .clickable { clipboard.setText(AnnotatedString(code)) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                )
                Text("Kopyalamak için dokun", fontSize = 12.sp, color = Color.White.copy(alpha = 0.5f))
                Button(onClick = { s.verificationUri?.let(uri::openUri) }, modifier = Modifier.fillMaxWidth()) {
                    Text("GitHub sayfasını aç")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("  Onay bekleniyor…", color = Color.White.copy(alpha = 0.7f))
                }
                TextButton(onClick = vm::cancel) { Text("İptal") }
            } else {
                Button(
                    onClick = {
                        vm.startDeviceFlow { verification ->
                            runCatching { uri.openUri(verification) }
                        }
                    },
                    enabled = vm.deviceFlowAvailable && !s.busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("GitHub ile giriş yap", fontWeight = FontWeight.SemiBold) }
                if (!vm.deviceFlowAvailable) {
                    Text(
                        "OAuth Client ID tanımlı değil. Aşağıdan token ile giriş yapabilirsin.",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.5f),
                        textAlign = TextAlign.Center,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    HorizontalDivider(Modifier.weight(1f), color = Color.White.copy(alpha = 0.15f))
                    Text("  veya  ", color = Color.White.copy(alpha = 0.5f))
                    HorizontalDivider(Modifier.weight(1f), color = Color.White.copy(alpha = 0.15f))
                }

                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Personal access token") },
                    supportingText = { Text("Classic token, public_repo izniyle") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { vm.loginWithToken(token) },
                    enabled = token.isNotBlank() && !s.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (s.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Token ile giriş")
                }
            }

            s.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
        }
    }
}
