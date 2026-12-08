package com.mesflit.reelix

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.ui.FeedScreen
import com.mesflit.reelix.ui.FeedViewModel
import com.mesflit.reelix.ui.LoginScreen
import com.mesflit.reelix.ui.ReelixTheme
import com.mesflit.reelix.ui.UploadScreen

class ReelixApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent { ReelixTheme { Root() } }
    }
}

@Composable
private fun Root() {
    val token by AppGraph.tokens.token.collectAsState()
    val t = token
    if (t == null) {
        LoginScreen()
        return
    }
    // Hesap değişince akış sıfırdan yüklensin
    val feedVm: FeedViewModel = viewModel(key = "feed-${t.hashCode()}")
    var uploading by rememberSaveable { mutableStateOf(false) }

    if (uploading) {
        BackHandler { uploading = false }
        UploadScreen(
            onBack = { uploading = false },
            onDone = {
                uploading = false
                feedVm.refresh()
            },
        )
    } else {
        FeedScreen(feedVm, onUpload = { uploading = true })
    }
}
