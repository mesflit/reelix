package com.mesflit.reelix.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Video önbelleği:
 *  - izlenen videolar diskte tutulur (en fazla [MAX_BYTES]), tekrar izlerken inmez
 *  - sıradaki reelin ilk [PRELOAD_BYTES]'ı önden indirilir, geçiş anında başlar
 *  - "Veri tasarrufu" açıkken mobil veride önden yükleme yapılmaz ve tampon küçülür
 */
@OptIn(UnstableApi::class)
class VideoCache(private val context: Context, private val api: GitHubApi, private val settings: SettingsStore) {

    companion object {
        const val MAX_BYTES = 200L * 1024 * 1024
        const val PRELOAD_BYTES = 1L * 1024 * 1024
    }

    private val cache: SimpleCache by lazy {
        SimpleCache(
            File(context.cacheDir, "video"),
            LeastRecentlyUsedCacheEvictor(MAX_BYTES),
            StandaloneDatabaseProvider(context),
        )
    }

    /** Ağdan okuma: uygulamanın HTTP istemcisi (DNS yedeği dahil). */
    private val upstream by lazy { DefaultDataSource.Factory(context, OkHttpDataSource.Factory(api.http)) }

    /** Oynatıcının kullanacağı kaynak: önce önbellek, yoksa ağ. */
    val dataSourceFactory: CacheDataSource.Factory by lazy {
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** Mobil veri (ücretli bağlantı) ve veri tasarrufu açık mı */
    fun saveData(): Boolean {
        if (!settings.dataSaver.value) return false
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        return cm.isActiveNetworkMetered
    }

    /** Veri tasarrufunda daha küçük tampon (izlerken en fazla ~15 sn ileri). */
    fun loadControl(): LoadControl =
        if (saveData()) {
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(5_000, 15_000, 1_000, 2_000)
                .build()
        } else {
            DefaultLoadControl()
        }

    /** Sıradaki reelin başını önden indir. İptal edilebilir. */
    suspend fun preload(url: String) {
        if (saveData()) return
        withContext(Dispatchers.IO) {
            val spec = DataSpec.Builder().setUri(Uri.parse(url)).setPosition(0).setLength(PRELOAD_BYTES).build()
            val writer = CacheWriter(dataSourceFactory.createDataSource(), spec, null) { _, _, _ -> }
            // Kullanıcı başka reele geçerse indirme hemen dursun
            val handle = coroutineContext[Job]?.invokeOnCompletion { writer.cancel() }
            try {
                coroutineContext.ensureActive()
                writer.cache()
            } catch (_: Exception) {
                // önden yükleme başarısız olursa sorun değil, oynatırken yeniden denenir
            } finally {
                handle?.dispose()
            }
        }
    }

    /** Diskte kullanılan alan (bayt) */
    fun usedBytes(): Long = runCatching { cache.cacheSpace }.getOrDefault(0L)

    suspend fun clear() = withContext(Dispatchers.IO) {
        runCatching { cache.keys.toList().forEach { cache.removeResource(it) } }
    }
}
