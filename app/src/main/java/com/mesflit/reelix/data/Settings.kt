package com.mesflit.reelix.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Görünüm ve dil ayarları. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString("theme", null)!!) }.getOrDefault(ThemeMode.SYSTEM),
    )
    val theme: StateFlow<ThemeMode> = _theme

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean("dynamic", true))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor

    /** İlk açılışta karşılama (giriş) ekranı gösterildi mi */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    /** Mobil veride önden yüklemeyi kapat, tamponu küçült */
    private val _dataSaver = MutableStateFlow(prefs.getBoolean("data_saver", false))
    val dataSaver: StateFlow<Boolean> = _dataSaver

    /** Videoyu ekranı dolduracak şekilde büyüt (kenarları kırpabilir). Varsayılan: kırpmadan sığdır. */
    private val _fillVideos = MutableStateFlow(prefs.getBoolean("fill_videos", false))
    val fillVideos: StateFlow<Boolean> = _fillVideos

    /** Video bitince bir sonraki reele kendiliğinden geç */
    private val _autoScroll = MutableStateFlow(prefs.getBoolean("auto_scroll", false))
    val autoScroll: StateFlow<Boolean> = _autoScroll

    /** Arka planda beğeni ve yorum bildirimleri */
    private val _notifications = MutableStateFlow(prefs.getBoolean("notifications", false))
    val notifications: StateFlow<Boolean> = _notifications

    fun setFillVideos(on: Boolean) {
        prefs.edit().putBoolean("fill_videos", on).apply()
        _fillVideos.value = on
    }

    fun setAutoScroll(on: Boolean) {
        prefs.edit().putBoolean("auto_scroll", on).apply()
        _autoScroll.value = on
    }

    fun setNotifications(on: Boolean) {
        prefs.edit().putBoolean("notifications", on).apply()
        _notifications.value = on
    }

    fun setDataSaver(on: Boolean) {
        prefs.edit().putBoolean("data_saver", on).apply()
        _dataSaver.value = on
    }

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString("theme", mode.name).apply()
        _theme.value = mode
    }

    fun setDynamicColor(on: Boolean) {
        prefs.edit().putBoolean("dynamic", on).apply()
        _dynamicColor.value = on
    }

    /** Seçili dil etiketi ("" = sistem dili). */
    fun language(): String = AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore(',')

    fun setLanguage(tag: String) {
        AppCompatDelegate.setApplicationLocales(
            if (tag.isBlank()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag),
        )
    }

    companion object {
        /** Desteklenen diller: etiket → kendi dilindeki adı. */
        val LANGUAGES = listOf(
            "en" to "English",
            "tr" to "Türkçe",
            "es" to "Español",
            "pt-BR" to "Português (Brasil)",
            "fr" to "Français",
            "de" to "Deutsch",
            "it" to "Italiano",
            "ru" to "Русский",
            "id" to "Bahasa Indonesia",
        )
    }
}
