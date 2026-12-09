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
    lateinit var social: Social
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var videoCache: VideoCache
        private set
    lateinit var history: HistoryStore
        private set
    lateinit var moderation: Moderation
        private set

    fun init(context: Context) {
        val app = context.applicationContext
        tokens = TokenStore(app)
        api = GitHubApi(
            token = { tokens.token.value },
            onUnauthorized = {
                // Süresi dolmuş/iptal edilmiş anahtar: çıkış yap, misafir moduna geç
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (tokens.token.value != null) {
                        logout()
                        social.message(com.mesflit.reelix.R.string.err_session)
                    }
                }
            },
        )
        settings = SettingsStore(app)
        interactions = InteractionStore(app)
        history = HistoryStore(app)
        moderation = Moderation(app, api)
        videoCache = VideoCache(app, api, settings)
        repo = ReelRepository(
            api, BuildConfig.FEED_REPO, BuildConfig.FEED_CATEGORY,
            isHidden = { interactions.isDead(it) },
            publicFeed = PublicFeed(api.http, BuildConfig.WEB_URL, app.cacheDir),
            isGuest = { isGuest() },
            isMuted = { moderation.isMuted(it) },
        )
        social = Social(repo, SavedStore(app, api))
    }

    /** Giriş yapılmamış: sadece izleme. */
    fun isGuest() = tokens.token.value == null

    fun logout() {
        tokens.set(null)
        social.reset()
        // Hesaba ait kaydedilenler bulutta duruyor; telefondaki kopya başka hesaba karışmasın
        social.saved.clearLocal()
        history.clear()
    }

    fun uploader(context: Context) = MediaUploader(api, context.applicationContext)
}
