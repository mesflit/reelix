package com.mesflit.reelix.data

import android.content.Context
import com.mesflit.reelix.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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

    val refreshToken: String?
        get() = prefs.getString("refresh_token", null)

    val expiresAtMs: Long
        get() = prefs.getLong("expires_at", 0L)

    /** Süreli token'ın bitmesine 10 dk'dan az kaldı mı? */
    fun isExpiringSoon(): Boolean {
        val exp = expiresAtMs
        return exp > 0L && System.currentTimeMillis() >= exp - 10 * 60_000L
    }

    private val _token = MutableStateFlow(prefs.getString("token", null))
    val token: StateFlow<String?> = _token

    fun set(value: String?) {
        prefs.edit().apply {
            if (value == null) {
                remove("token")
                remove("refresh_token")
                remove("expires_at")
            } else {
                putString("token", value)
                remove("refresh_token")
                remove("expires_at")
            }
        }.commit()
        _token.value = value
    }

    fun setSession(accessToken: String, refreshToken: String?, expiresInSec: Long?) {
        val exp = expiresInSec?.takeIf { it > 0 }?.let { System.currentTimeMillis() + it * 1000L } ?: 0L
        prefs.edit().apply {
            putString("token", accessToken)
            if (refreshToken != null) putString("refresh_token", refreshToken) else remove("refresh_token")
            if (exp > 0L) putLong("expires_at", exp) else remove("expires_at")
        }.commit()
        _token.value = accessToken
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
            onEnsureFreshToken = { ensureFreshToken() },
            onRefreshToken = { failed -> tryRefreshToken(failed) },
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
    private val refreshLock = Mutex()
    @Volatile private var verifying = false

    /** Süresi yaklaşan token'ı istek gitmeden sessizce yeniler. */
    private suspend fun ensureFreshToken() {
        if (tokens.refreshToken != null && tokens.isExpiringSoon()) {
            tryRefreshToken(tokens.token.value)
        }
    }

    /**
     * Tekil (Mutex korumalı) refresh_token yenilemesi.
     * Aynı anda birden fazla istek 401 alsa bile GitHub'ın tek kullanımlık refresh_token zinciri bozulmaz.
     */
    private suspend fun tryRefreshToken(failedToken: String?): Boolean = refreshLock.withLock {
        val current = tokens.token.value ?: return@withLock false
        // Başka bir istek biz beklerken token'ı çoktan yeniledi
        if (failedToken != null && current != failedToken) return@withLock true
        val rt = tokens.refreshToken ?: return@withLock false
        val refreshed = DeviceFlow.refresh(api.http, BuildConfig.OAUTH_CLIENT_ID, rt) ?: return@withLock false
        tokens.setSession(refreshed.accessToken, refreshed.refreshToken, refreshed.expiresInSec)
        true
    }

    /**
     * 401 geldi: önce refresh_token varsa yenilemeyi dener; yoksa gerçek GitHub yanıtı
     * (`X-GitHub-Request-Id` + "Bad credentials") iki kez doğrulanmadıkça oturumu kapatmaz.
     */
    private fun verifySession(what: String) {
        if (verifying) return
        verifying = true
        val token = tokens.token.value
        sessionScope.launch {
            try {
                if (token == null) return@launch
                if (tryRefreshToken(token)) return@launch
                val reason = api.tokenRevokedReason() ?: return@launch
                if (tokens.token.value != token) return@launch
                val prefix = token.take(4)
                tokens.lastSignOut = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
                    .format(java.util.Date()) + " · 401 · $prefix · $reason · $what"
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
