package com.mesflit.reelix.data

import android.content.Context
import com.mesflit.reelix.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class TokenStore(context: Context) {
    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
    private val _token = MutableStateFlow(prefs.getString("token", null))
    val token: StateFlow<String?> = _token

    fun set(value: String?) {
        prefs.edit().apply { if (value == null) remove("token") else putString("token", value) }.apply()
        _token.value = value
    }
}

/** Basit servis bulucu. */
object AppGraph {
    lateinit var tokens: TokenStore
        private set
    lateinit var api: GitHubApi
        private set
    lateinit var repo: ReelRepository
        private set
    lateinit var interactions: InteractionStore
        private set

    fun init(context: Context) {
        tokens = TokenStore(context.applicationContext)
        api = GitHubApi { tokens.token.value }
        repo = ReelRepository(api, BuildConfig.FEED_REPO, BuildConfig.FEED_CATEGORY)
        interactions = InteractionStore(context.applicationContext)
    }

    fun uploader(context: Context) = MediaUploader(api, context.contentResolver)
}
