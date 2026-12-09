package com.mesflit.reelix.data

import android.content.Context
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Moderasyon:
 *  - Şikâyet: reelix-feed'de bir issue açılır. Moderatörler (moderation/moderators.json) issue'ya
 *    `/block` veya `/hide` yazınca reelix-feed'deki Action engelleme listesini günceller; dizin ve
 *    uygulamalar o hesabı/gönderiyi artık göstermez.
 *  - Gizleme: kullanıcının kendi cihazında bir hesabı tamamen gizlemesi.
 */
class Moderation(context: Context, private val api: GitHubApi) {
    enum class Reason(val code: String, val label: Int) {
        SPAM("spam", R.string.report_spam),
        NUDITY("nudity", R.string.report_nudity),
        VIOLENCE("violence", R.string.report_violence),
        HATE("hate", R.string.report_hate),
        COPYRIGHT("copyright", R.string.report_copyright),
        OTHER("other", R.string.report_other),
    }

    private val prefs = context.getSharedPreferences("moderation", Context.MODE_PRIVATE)
    private val _muted = MutableStateFlow(prefs.getStringSet("muted", emptySet()).orEmpty().toSet())
    val muted: StateFlow<Set<String>> = _muted

    fun isMuted(login: String) = login.lowercase() in _muted.value

    fun setMuted(login: String, mute: Boolean) {
        val next = if (mute) _muted.value + login.lowercase() else _muted.value - login.lowercase()
        _muted.value = next
        prefs.edit().putStringSet("muted", next).apply()
    }

    suspend fun report(reel: Reel, reason: Reason, note: String) {
        val body = buildString {
            append("**Post:** ").append(reel.url).append('\n')
            append("**Author:** `").append(reel.author).append("`").append('\n')
            append("**Reason:** ").append(reason.code).append('\n')
            if (note.isNotBlank()) append("\n> ").append(note.trim().replace("\n", "\n> ")).append('\n')
            append("\n<!-- reelix-report post=").append(reel.id).append(" user=").append(reel.author).append(" -->\n")
            append("\n_Moderators: comment `/hide` to remove this post or `/block` to remove all posts by this account._")
        }
        val res = api.rest(
            "POST", "/repos/${BuildConfig.FEED_REPO}/issues",
            buildJsonObject {
                put("title", JsonPrimitive("[report] ${reel.author} – ${reason.code}"))
                put("body", JsonPrimitive(body))
            },
        )
        api.throwIfFailed(res, R.string.err_report_failed)
    }
}
