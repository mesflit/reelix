package com.mesflit.reelix.ui

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.mesflit.reelix.data.AudioTrack
import com.mesflit.reelix.data.Reel

enum class Tab { HOME, EXPLORE, INBOX, ME }

sealed interface Route {
    data class Upload(val initialAudio: AudioTrack? = null, val duetSource: Reel? = null) : Route
    data class Audio(val track: AudioTrack) : Route
    data class Profile(val login: String) : Route
    data class Viewer(val reels: List<Reel>, val start: Int) : Route
    data object Settings : Route
    data object Login : Route
    data object History : Route
    data object Muted : Route
    data class Search(val query: String) : Route
    data class Follows(val login: String, val followers: Boolean) : Route
    /** collectionId null: tüm kaydedilenler */
    data class Collection(val login: String, val collectionId: String?) : Route
}

class Navigator {
    val stack = mutableStateListOf<Route>()

    fun push(route: Route) {
        // Aynı profil/arama üst üste açılmasın
        if (stack.lastOrNull() == route) return
        stack.add(route)
    }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    fun profile(login: String) = push(Route.Profile(login))
    fun tag(tag: String) = push(Route.Search("#$tag"))
    fun viewer(reels: List<Reel>, start: Int) = push(Route.Viewer(reels, start))
    fun audio(track: AudioTrack) = push(Route.Audio(track))
    fun upload(audio: AudioTrack? = null, duet: Reel? = null) = push(Route.Upload(audio, duet))
}

val LocalNav = staticCompositionLocalOf<Navigator> { error("Navigator yok") }
