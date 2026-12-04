package org.jellyfin.mobile.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jellyfin.mobile.MainActivity
import org.jellyfin.mobile.R
import org.jellyfin.mobile.app.ApiClientController
import org.jellyfin.mobile.tvhome.TvLinks
import org.jellyfin.mobile.utils.AndroidVersion
import org.jellyfin.mobile.utils.isTelevision
import org.jellyfin.sdk.api.client.ApiClient
import org.json.JSONObject
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * The Cosmiral notification center on the phone: every 15 minutes (and soon after signing in) it asks the server
 * for new notifications and shows them as Android notifications, even with the app closed. A TV does not use it:
 * it has the bell of the web.
 */
class NotificationsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    override suspend fun doWork(): Result {
        if (applicationContext.isTelevision()) return Result.success()
        return try {
            get<ApiClientController>().loadSavedServerUser() ?: return Result.success()
            val feed = fetch(get(), get()) ?: return Result.success()
            show(feed)
            Result.success()
        } catch (e: Exception) {
            Timber.w(e, "Notifications: could not check")
            Result.retry()
        }
    }

    /** The feed of the signed-in user, or null when there is none (signed out, or a server without the center). */
    private suspend fun fetch(apiClient: ApiClient, httpClient: OkHttpClient): JSONObject? = withContext(Dispatchers.IO) {
        val baseUrl = apiClient.baseUrl ?: return@withContext null
        val token = apiClient.accessToken ?: return@withContext null
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/Cosmiral/Notifications?limit=30")
            .header("X-Emby-Token", token)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            JSONObject(response.body?.string() ?: return@withContext null)
        }
    }

    private fun show(feed: JSONObject) {
        val items = feed.optJSONArray("Items") ?: return
        val notifications = (0 until items.length()).map { NotificationText.from(items.getJSONObject(it)) }
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val newest = notifications.maxOfOrNull { it.id } ?: 0L
        val last = prefs.getLong(KEY_LAST_SHOWN, -1L)
        prefs.edit { putLong(KEY_LAST_SHOWN, maxOf(last, newest)) }
        // The first check only sets the starting point: no burst of old notifications
        if (last < 0) return

        val manager = NotificationManagerCompat.from(applicationContext)
        if (!manager.areNotificationsEnabled()) return
        createChannel()
        notifications
            .filter { it.unread && it.id > last }
            .sortedBy { it.id }
            .forEach { notification ->
                val title = notification.title(applicationContext)
                val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(notification.detail(applicationContext))
                    .setStyle(NotificationCompat.BigTextStyle().bigText(notification.detail(applicationContext)))
                    .setWhen(System.currentTimeMillis())
                    .setAutoCancel(true)
                    .setContentIntent(openIntent(notification.targetId))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                try {
                    manager.notify(NOTIFICATION_TAG, notification.id.toInt(), builder.build())
                } catch (e: SecurityException) {
                    Timber.w(e, "Notifications: not allowed")
                }
            }
    }

    /** Opens the app, on the new title when there is one. */
    private fun openIntent(targetId: UUID?): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (targetId != null) {
                action = Intent.ACTION_VIEW
                data = TvLinks.details(targetId)
            }
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getActivity(applicationContext, targetId?.hashCode() ?: 0, intent, flags)
    }

    private fun createChannel() {
        if (!AndroidVersion.isAtLeastO) return
        val manager = applicationContext.getSystemService<NotificationManager>() ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.notifications_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = applicationContext.getString(R.string.notifications_channel_description) }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val PERIODIC = "cosmiral-notifications"
        private const val ONCE = "cosmiral-notifications-now"
        private const val CHANNEL_ID = "cosmiral_notifications"
        private const val NOTIFICATION_TAG = "cosmiral"
        private const val PREFS = "cosmiral_notifications"
        private const val KEY_LAST_SHOWN = "last_shown_id"
        private const val PERIOD_MINUTES = 15L
        private const val SOON_SECONDS = 10L

        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Every 15 minutes (the shortest Android allows), kept across restarts, and once soon. */
        fun schedule(context: Context) {
            if (context.isTelevision()) return
            val work = WorkManager.getInstance(context)
            val periodic = PeriodicWorkRequestBuilder<NotificationsWorker>(PERIOD_MINUTES, TimeUnit.MINUTES).setConstraints(network).build()
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodic)
            val soon = OneTimeWorkRequestBuilder<NotificationsWorker>()
                .setConstraints(network)
                .setInitialDelay(SOON_SECONDS, TimeUnit.SECONDS)
                .build()
            work.enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, soon)
        }

        /** Signed out: no more checks, and the starting point is set again on the next sign-in. */
        fun cancel(context: Context) {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(PERIODIC)
            work.cancelUniqueWork(ONCE)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { remove(KEY_LAST_SHOWN) }
        }
    }
}
