package com.mesflit.reelix.data

import android.content.Context
import com.mesflit.reelix.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow

class TokenStore(context: Context) {
    private val prefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)

    /** Son giriş yapan hesap: aynı hesapla tekrar girilince telefondaki veriler korunur. */
    var lastLogin: String?
        get() = prefs.getString("last_login", null)
        set(v) { prefs.edit().putString("last_login", v).apply() }

    /** Oturumun en son neden kapandığı (Ayarlar'da gösterilir, hata ayıklama için) */
    var lastSignOut: String?
        get() = prefs.getString("last_signout", null)
        set(v) { prefs.edit().putString("last_signout", v).apply() }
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
    lateinit var reposts: RepostStore
        private set
    lateinit var drafts: DraftStore
        private set

    private lateinit var appContext: Context

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        tokens = TokenStore(app)
        api = GitHubApi(
            token = { tokens.token.value },
            onUnauthorized = { what -> verifySession(what) },
        )
        settings = SettingsStore(app)
        interactions = InteractionStore(app)
        history = HistoryStore(app)
        moderation = Moderation(app, api)
        reposts = RepostStore(app, api)
        drafts = DraftStore(app)
        videoCache = VideoCache(app, api, settings)
        repo = ReelRepository(
            api, BuildConfig.FEED_REPO, BuildConfig.FEED_CATEGORY,
            isHidden = { interactions.isDead(it) },
            publicFeed = PublicFeed(api.http, BuildConfig.WEB_URL, app.cacheDir),
            isGuest = { isGuest() },
            isMuted = { moderation.isMuted(it) },
        )
        social = Social(repo, SavedStore(app, api), reposts)
        NotificationScheduler.sync(app, settings.notifications.value && !isGuest())
    }

    private val sessionScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    @Volatile private var verifying = false

    /**
     * 401 geldi: hemen çıkış yapma. Anahtar /user ile tekrar denenir; sadece GitHub gerçekten
     * reddediyorsa (iptal edilmiş) oturum kapatılır. Telefondaki kayıtlar silinmez; aynı hesapla
     * tekrar girilince her şey yerinde olur.
     */
    private fun verifySession(what: String) {
        if (verifying) return
        verifying = true
        val token = tokens.token.value
        sessionScope.launch {
            try {
                if (token == null || api.tokenRevoked() != true || tokens.token.value != token) return@launch
                tokens.lastSignOut = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
                    .format(java.util.Date()) + " · 401 · " + what
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    if (tokens.token.value == token) {
                        signOut(keepLocal = true)
                        social.message(com.mesflit.reelix.R.string.err_session_revoked)
                        social.requestLogin()
                    }
                }
            } finally {
                verifying = false
            }
        }
    }

    /** Giriş yapılmamış: sadece izleme. */
    fun isGuest() = tokens.token.value == null

    /** Kullanıcının kendi isteğiyle çıkış */
    fun logout() = signOut(keepLocal = false)

    private fun signOut(keepLocal: Boolean) {
        tokens.set(null)
        repo.reset()
        social.reset()
        if (!keepLocal) {
            // Hesaba ait kaydedilenler bulutta duruyor; telefondaki kopya başka hesaba karışmasın
            social.saved.clearLocal()
            reposts.clearLocal()
            history.clear()
            tokens.lastLogin = null
        }
        NotificationScheduler.sync(appContext, false)
    }

    /** Giriş başarılı: farklı bir hesapsa önceki hesabın telefondaki kayıtları temizlenir. */
    fun onSignedIn(login: String) {
        val prev = tokens.lastLogin
        if (prev != null && !prev.equals(login, ignoreCase = true)) {
            social.saved.clearLocal()
            reposts.clearLocal()
            history.clear()
        }
        tokens.lastLogin = login
        NotificationScheduler.sync(appContext, settings.notifications.value)
    }

    fun uploader(context: Context) = MediaUploader(api, context.applicationContext)
}
