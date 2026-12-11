package com.mesflit.reelix.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mesflit.reelix.MainActivity
import com.mesflit.reelix.R
import java.util.concurrent.TimeUnit

/** Arka planda yeni beğeni ve yorumları kontrol edip Android bildirimi gösterir (WorkManager). */
class NotificationWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (AppGraph.isGuest() || !AppGraph.settings.notifications.value) return Result.success()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return Result.success()
        }
        return try {
            val prefs = applicationContext.getSharedPreferences("notif_state", Context.MODE_PRIVATE)
            val lastSeen = prefs.getString("last_at", null)
            val items = AppGraph.repo.activity()
            if (items.isEmpty()) return Result.success()
            val newest = items.first().createdAt
            if (lastSeen == null) {
                // İlk çalıştırmada eski bildirimleri yağdırma; referans noktası kaydet
                prefs.edit().putString("last_at", newest).apply()
                return Result.success()
            }
            val fresh = items.filter { it.createdAt > lastSeen }
            if (fresh.isNotEmpty()) {
                prefs.edit().putString("last_at", newest).apply()
                showNotification(applicationContext, fresh)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun showNotification(context: Context, fresh: List<Activity>) {
        NotificationScheduler.ensureChannel(context)
        val first = fresh.first()
        val body = when (first.kind) {
            Activity.Kind.LIKE -> "@${first.actor} " + context.getString(R.string.activity_liked)
            Activity.Kind.COMMENT -> "@${first.actor} " + context.getString(R.string.activity_commented, first.detail)
            Activity.Kind.REACTION -> "@${first.actor} " + context.getString(R.string.activity_reacted, first.detail)
        }
        val title = if (fresh.size == 1) {
            context.getString(R.string.app_name)
        } else {
            context.resources.getQuantityString(R.plurals.notif_count, fresh.size, fresh.size)
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, NotificationScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_mono)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(context).notify(1001, notif)
    }
}

object NotificationScheduler {
    const val CHANNEL_ID = "reelix_activity"
    private const val WORK_NAME = "reelix_activity_poll"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.settings_notifications),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.settings_notifications_desc)
        }
        nm.createNotificationChannel(ch)
    }

    fun sync(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        ensureChannel(context)
        val req = PeriodicWorkRequestBuilder<NotificationWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}
