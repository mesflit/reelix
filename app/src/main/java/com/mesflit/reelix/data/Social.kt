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

/** Kaydedilen reeller (Instagram "Kaydedilenler" gibi, sadece bu cihazda). */
class SavedStore(context: Context) {
    private val prefs = context.getSharedPreferences("saved", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Reel>> = _items

    fun isSaved(id: String) = _items.value.any { it.id == id }

    fun toggle(reel: Reel): Boolean {
        val saved = isSaved(reel.id)
        _items.update { list -> if (saved) list.filterNot { it.id == reel.id } else listOf(reel) + list }
        persist()
        return !saved
    }

    fun clear() {
        _items.value = emptyList()
        prefs.edit().clear().apply()
    }

    private fun persist() {
        val arr = JsonArray(_items.value.map { r ->
            buildJsonObject {
                put("id", JsonPrimitive(r.id))
                put("n", JsonPrimitive(r.number))
                put("ti", JsonPrimitive(r.title))
                put("c", JsonPrimitive(r.caption))
                r.videoUrl?.let { put("v", JsonPrimitive(it)) }
                r.thumbUrl?.let { put("th", JsonPrimitive(it)) }
                put("u", JsonPrimitive(r.url))
                put("a", JsonPrimitive(r.author))
                r.avatarUrl?.let { put("av", JsonPrimitive(it)) }
                put("t", JsonPrimitive(r.createdAt))
                put("lk", JsonPrimitive(r.likes))
                put("cm", JsonPrimitive(r.comments))
            }
        })
        prefs.edit().putString("data", arr.toString()).apply()
    }

    private fun load(): List<Reel> = runCatching {
        val raw = prefs.getString("data", null) ?: return emptyList()
        (Json.parseToJsonElement(raw) as JsonArray).mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            Reel(
                id = o.str("id") ?: return@mapNotNull null,
                number = o.int("n") ?: 0,
                title = o.str("ti").orEmpty(),
                caption = o.str("c").orEmpty(),
                videoUrl = o.str("v"),
                thumbUrl = o.str("th"),
                url = o.str("u").orEmpty(),
                author = o.str("a").orEmpty(),
                avatarUrl = o.str("av"),
                createdAt = o.str("t").orEmpty(),
                likes = o.int("lk") ?: 0,
                liked = false,
                comments = o.int("cm") ?: 0,
            )
        }
    }.getOrDefault(emptyList())
}

/** Oturum genelinde paylaşılan sosyal durum: ben, takip ettiklerim, kaydedilenler. */
class Social(
    private val repo: ReelRepository,
    val saved: SavedStore,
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

    /** Misafirse giriş ekranını ister ve true döner. */
    fun needsLogin(): Boolean {
        if (!AppGraph.isGuest()) return false
        _loginRequests.tryEmit(Unit)
        return true
    }

    fun load() {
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
}
