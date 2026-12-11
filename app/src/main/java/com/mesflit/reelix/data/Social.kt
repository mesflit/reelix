package com.mesflit.reelix.data

import android.content.Context
import androidx.annotation.StringRes
import com.mesflit.reelix.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Oturum genelinde paylaşılan sosyal durum: ben, takip ettiklerim, kaydedilenler. */
class Social(
    private val repo: ReelRepository,
    val saved: SavedStore,
    val reposts: RepostStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _me = MutableStateFlow<String?>(null)
    val me: StateFlow<String?> = _me

    private val _following = MutableStateFlow<Set<String>>(emptySet())
    val following: StateFlow<Set<String>> = _following

    private val _followingLoaded = MutableStateFlow(false)
    val followingLoaded: StateFlow<Boolean> = _followingLoaded

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages

    fun message(@StringRes id: Int, vararg args: Any) {
        _messages.tryEmit(UiMessage.Res(id, args.toList()))
    }

    fun error(e: Throwable) {
        _messages.tryEmit(UiMessage.Error(e))
    }

    // Giriş gerektiren bir işlem denendi: arayüz giriş ekranını açar
    private val _loginRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val loginRequests: SharedFlow<Unit> = _loginRequests

    /** Giriş ekranını açar (oturum iptal edildiğinde). */
    fun requestLogin() {
        _loginRequests.tryEmit(Unit)
    }

    /** Misafirse giriş ekranını ister ve true döner. */
    fun needsLogin(): Boolean {
        if (!AppGraph.isGuest()) return false
        _loginRequests.tryEmit(Unit)
        return true
    }

    fun load() {
        // Giriş yapılmışsa kaydedilenleri ve yeniden paylaşılanları bulutla eşitle
        if (!AppGraph.isGuest()) {
            scope.launch { runCatching { saved.sync() } }
            scope.launch { runCatching { reposts.sync() } }
        }
        if (AppGraph.isGuest()) {
            _followingLoaded.value = true
            return
        }
        _followingLoaded.value = false
        scope.launch {
            try {
                _me.value = repo.viewerLogin()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            try {
                _following.value = repo.followingLogins()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                _followingLoaded.value = true
            }
        }
    }

    fun reset() {
        repo.reset()
        _me.value = null
        _following.value = emptySet()
        _followingLoaded.value = false
    }

    fun isFollowing(login: String) = _following.value.any { it.equals(login, ignoreCase = true) }

    fun toggleFollow(login: String, onResult: (Boolean) -> Unit = {}) {
        if (needsLogin()) return
        val target = !isFollowing(login)
        _following.update { if (target) it + login else it.filterNot { l -> l.equals(login, true) }.toSet() }
        onResult(target)
        scope.launch {
            try {
                repo.setFollowing(login, target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _following.update { if (target) it.filterNot { l -> l.equals(login, true) }.toSet() else it + login }
                onResult(!target)
                error(e)
            }
        }
    }

    fun toggleSave(reel: Reel) {
        val now = saved.toggle(reel)
        message(if (now) R.string.msg_saved else R.string.msg_unsaved)
    }

    fun toggleRepost(reel: Reel) {
        if (needsLogin()) return
        val now = reposts.toggle(reel)
        message(if (now) R.string.msg_reposted else R.string.msg_unreposted)
    }
}
