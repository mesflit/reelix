package com.mesflit.reelix.data

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Uygulamayı açan link: reel, profil, etiket veya arama. */
sealed interface DeepLink {
    /** [repo] yoksa eski ortak depo (reelix-feed) */
    data class Reel(val number: Int, val repo: String? = null) : DeepLink
    data class User(val login: String) : DeepLink
    data class Tag(val tag: String) : DeepLink
    data class Search(val query: String) : DeepLink
    data object Home : DeepLink
}

object DeepLinks {
    private val _pending = MutableStateFlow<DeepLink?>(null)
    val pending: StateFlow<DeepLink?> = _pending

    fun consume() {
        _pending.value = null
    }

    fun handle(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        parse(intent.data ?: return)?.let { _pending.value = it }
    }

    /**
     * https://mesflit.github.io/reelix-feed/#/r/123  → web sürümünün adres yapısı (hash)
     * reelix://r/123                                → web'deki "Uygulamada aç" butonu
     * #/p/kullanici/5, reelix://p/kullanici/5       → kullanıcının kendi deposundaki gönderi
     */
    fun parse(uri: Uri): DeepLink? {
        val parts: List<String> = when (uri.scheme) {
            "reelix" -> listOfNotNull(uri.host) + uri.pathSegments
            "https", "http" -> uri.fragment.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
            else -> return null
        }.map { Uri.decode(it) }
        return when (parts.firstOrNull()) {
            "r" -> parts.getOrNull(1)?.toIntOrNull()?.let { DeepLink.Reel(it) }
            "p" -> {
                val owner = parts.getOrNull(1)
                val n = parts.getOrNull(2)?.toIntOrNull()
                if (owner != null && n != null) DeepLink.Reel(n, "$owner/${MediaUploader.MEDIA_REPO}") else DeepLink.Home
            }
            "u" -> parts.getOrNull(1)?.let { login ->
                // profil ızgarasından açılan reel: #/u/login/123
                parts.getOrNull(2)?.toIntOrNull()?.let { DeepLink.Reel(it) } ?: DeepLink.User(login)
            }
            "t" -> parts.getOrNull(1)?.let { tag ->
                parts.getOrNull(2)?.toIntOrNull()?.let { DeepLink.Reel(it) } ?: DeepLink.Tag(tag)
            }
            "s" -> parts.drop(1).joinToString("/").takeIf { it.isNotBlank() }?.let { DeepLink.Search(it) }
            else -> DeepLink.Home
        }
    }
}
