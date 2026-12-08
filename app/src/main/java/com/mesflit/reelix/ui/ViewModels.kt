package com.mesflit.reelix.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.DeviceFlow
import com.mesflit.reelix.data.FeedAlgorithm
import com.mesflit.reelix.data.MediaUploader
import com.mesflit.reelix.data.Reel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private fun Throwable.userMessage() = message ?: "Bilinmeyen hata"

// ---------------------------------------------------------------- Giriş

data class LoginState(
    val userCode: String? = null,
    val verificationUri: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

class LoginViewModel : ViewModel() {
    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state
    private var job: Job? = null

    val deviceFlowAvailable get() = BuildConfig.OAUTH_CLIENT_ID.isNotBlank()

    fun startDeviceFlow(onCode: (String) -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = LoginState(busy = true)
            try {
                val http = AppGraph.api.http
                val code = DeviceFlow.start(http, BuildConfig.OAUTH_CLIENT_ID)
                _state.value = LoginState(code.userCode, code.verificationUri, busy = true)
                onCode(code.verificationUri)
                val token = DeviceFlow.poll(http, BuildConfig.OAUTH_CLIENT_ID, code)
                AppGraph.tokens.set(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = LoginState(error = e.userMessage())
            }
        }
    }

    fun loginWithToken(token: String) {
        val t = token.trim()
        if (t.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = LoginState(busy = true)
            try {
                val res = AppGraph.api.rest("GET", "/user", tokenOverride = t)
                AppGraph.api.throwIfFailed(res, "Token doğrulanamadı")
                AppGraph.tokens.set(t)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = LoginState(error = e.userMessage())
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = LoginState()
    }
}

// ---------------------------------------------------------------- Akış

enum class FeedMode { FOR_YOU, LATEST }

data class FeedState(
    val reels: List<Reel> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val cursor: String? = null,
    val hasNext: Boolean = true,
    val mode: FeedMode = FeedMode.FOR_YOU,
    val generation: Int = 0, // her yenilemede artar, ekran başa sarar
)

class FeedViewModel : ViewModel() {
    private val repo = AppGraph.repo
    private val store = AppGraph.interactions
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state
    private var job: Job? = null

    init {
        refresh()
    }

    // "Senin için" modunda geniş bir havuz çekilip cihazda sıralanır
    private fun pageSize(mode: FeedMode) = if (mode == FeedMode.FOR_YOU) 50 else 10

    private fun arrange(mode: FeedMode, reels: List<Reel>): List<Reel> =
        if (mode == FeedMode.FOR_YOU) FeedAlgorithm.rank(reels, store, System.nanoTime()) else reels

    fun setMode(mode: FeedMode) {
        if (mode == _state.value.mode) return
        _state.update { it.copy(mode = mode) }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        val mode = _state.value.mode
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val page = repo.feed(null, pageSize(mode))
                _state.update {
                    FeedState(
                        reels = arrange(mode, page.reels),
                        cursor = page.cursor,
                        hasNext = page.hasNext,
                        mode = mode,
                        generation = it.generation + 1,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || !s.hasNext || s.cursor == null || job?.isActive == true) return
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val page = repo.feed(s.cursor, pageSize(s.mode))
                _state.update { cur ->
                    val known = cur.reels.mapTo(HashSet()) { it.id }
                    val fresh = arrange(cur.mode, page.reels.filter { it.id !in known })
                    cur.copy(
                        reels = cur.reels + fresh,
                        loading = false,
                        cursor = page.cursor,
                        hasNext = page.hasNext,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.userMessage()) }
            }
        }
    }

    /** Bir reelden ayrılınca ne kadar izlendiğini kaydeder. */
    fun recordView(reel: Reel, elapsedMs: Long, durationMs: Long) =
        store.recordView(reel.id, reel.author, elapsedMs, durationMs)

    private fun patch(id: String, f: (Reel) -> Reel) =
        _state.update { s -> s.copy(reels = s.reels.map { if (it.id == id) f(it) else it }) }

    fun toggleLike(reel: Reel) {
        val target = !reel.liked
        patch(reel.id) { it.copy(liked = target, likes = (it.likes + if (target) 1 else -1).coerceAtLeast(0)) }
        store.recordLike(reel.id, reel.author, target)
        viewModelScope.launch {
            try {
                repo.setLiked(reel.id, target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                patch(reel.id) { it.copy(liked = reel.liked, likes = reel.likes) }
                store.recordLike(reel.id, reel.author, reel.liked)
                _state.update { it.copy(error = e.userMessage()) }
            }
        }
    }

    fun commentAdded(reel: Reel) {
        patch(reel.id) { it.copy(comments = it.comments + 1) }
        store.recordComment(reel.id, reel.author)
    }

    fun clearError() = _state.update { it.copy(error = null) }
}

// ---------------------------------------------------------------- Yükleme

data class UploadState(
    val uri: Uri? = null,
    val info: String? = null,
    val caption: String = "",
    val progress: Float? = null,
    val stage: String? = null,
    val error: String? = null,
    val done: Boolean = false,
)

class UploadViewModel(app: Application) : AndroidViewModel(app) {
    private val uploader = AppGraph.uploader(app)
    private val _state = MutableStateFlow(UploadState())
    val state: StateFlow<UploadState> = _state

    fun pick(uri: Uri) {
        val i = uploader.info(uri)
        val mb = if (i.size > 0) "%.1f MB".format(i.size / 1024f / 1024f) else "boyut bilinmiyor"
        val tooBig = i.size > MediaUploader.MAX_BYTES
        _state.update {
            it.copy(
                uri = uri,
                info = "${i.name} · $mb",
                error = if (tooBig) "Video en fazla ${MediaUploader.MAX_BYTES / 1024 / 1024} MB olabilir." else null,
            )
        }
    }

    fun setCaption(text: String) = _state.update { it.copy(caption = text.take(1000)) }

    fun upload() {
        val s = _state.value
        val uri = s.uri ?: return
        if (s.progress != null) return
        viewModelScope.launch {
            _state.update { it.copy(progress = 0f, stage = "Hazırlanıyor…", error = null) }
            try {
                val login = uploader.login()
                val url = uploader.upload(uri, login) { p ->
                    _state.update { it.copy(progress = p * 0.95f, stage = "Video yükleniyor… %${(p * 100).toInt()}") }
                }
                _state.update { it.copy(progress = 0.97f, stage = "Gönderi oluşturuluyor…") }
                AppGraph.repo.createReel(s.caption, url, login)
                _state.update { it.copy(progress = 1f, stage = "Paylaşıldı!", done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(progress = null, stage = null, error = e.userMessage()) }
            }
        }
    }

    fun reset() {
        _state.value = UploadState()
    }
}
