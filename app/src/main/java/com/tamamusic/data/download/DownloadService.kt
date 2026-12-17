package com.tamamusic.data.download

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tamamusic.MainActivity
import com.tamamusic.R
import com.tamamusic.TamaMusicApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the serial offline-download queue alive while the app is in the
 * background and mirrors its progress into an ongoing notification.
 *
 * The service owns no queue state: it observes [OfflineStore.queueState] and
 * starts/stops with the queue's active window.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private var foregroundStarted = false
    private var lastNotifyAtMs = 0L
    private lateinit var notificationManager: NotificationManager
    private lateinit var contentIntent: PendingIntent

    private val offlineStore: OfflineStore
        get() = (application as TamaMusicApplication).container.offlineStore

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            val initial = offlineStore.queueState.value
            val notification = buildOngoingNotification(initial)
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID_ONGOING,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
            foregroundStarted = true
            lastNotifyAtMs = SystemClock.elapsedRealtime()
        }
        // Clear a previous run's summary so it cannot sit next to a new run.
        notificationManager.cancel(NOTIFICATION_ID_RESULT)
        observeQueue()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        if (foregroundStarted) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        super.onDestroy()
    }

    private fun observeQueue() {
        if (observeJob?.isActive == true) return
        observeJob = scope.launch {
            var wasActive = false
            offlineStore.queueState.collect { state ->
                if (state.isActive) {
                    wasActive = true
                    updateOngoing(state)
                } else if (wasActive) {
                    wasActive = false
                    finishRun(state)
                } else {
                    // Queue drained before the service had a chance to observe it.
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    foregroundStarted = false
                    stopSelf()
                }
            }
        }
    }

    private fun updateOngoing(state: DownloadQueueState) {
        val now = SystemClock.elapsedRealtime()
        // Progress callbacks arrive per network chunk; rate-limit the
        // notification update so it stays readable and cheap.
        if (now - lastNotifyAtMs < NOTIFY_INTERVAL_MS) return
        lastNotifyAtMs = now
        if (!canPostNotifications()) return
        notificationManager.notify(NOTIFICATION_ID_ONGOING, buildOngoingNotification(state))
    }

    private fun finishRun(state: DownloadQueueState) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        foregroundStarted = false
        if (canPostNotifications() && (state.completedCount > 0 || state.failedCount > 0)) {
            val failedTitle = state.lastFailedTrackTitle
            val title: String
            val text: String
            when {
                state.failedCount == 0 -> {
                    title = getString(R.string.download_notification_completed_title)
                    text = getString(
                        R.string.download_notification_completed_text,
                        state.completedCount,
                    )
                }
                state.completedCount == 0 -> {
                    title = if (failedTitle != null) {
                        getString(R.string.download_notification_failed_title_named, failedTitle)
                    } else {
                        getString(R.string.download_notification_failed_title)
                    }
                    text = getString(R.string.download_notification_failed_text, state.failedCount)
                }
                else -> {
                    title = getString(R.string.download_notification_completed_title)
                    text = if (failedTitle != null) {
                        getString(
                            R.string.download_notification_partial_text_with_title,
                            state.completedCount,
                            state.failedCount,
                            failedTitle,
                        )
                    } else {
                        getString(
                            R.string.download_notification_partial_text,
                            state.completedCount,
                            state.failedCount,
                        )
                    }
                }
            }
            val result = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_music)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(contentIntent)
                .build()
            notificationManager.notify(NOTIFICATION_ID_RESULT, result)
        }
        stopSelf()
    }

    private fun buildOngoingNotification(state: DownloadQueueState): Notification {
        val track = state.activeTrack
        val title: String
        val text: String
        val percent: Int?
        if (track != null) {
            title = getString(R.string.download_notification_title_active, track.title)
            val running = state.activeStatus as? DownloadStatus.Running
            percent = running?.let { downloadPercent(it.bytes, it.totalBytes) }
            val baseText = when {
                running == null -> getString(R.string.download_notification_preparing)
                percent != null && running.totalBytes != null -> getString(
                    R.string.download_notification_progress_known,
                    percent,
                    formatDownloadBytes(running.bytes),
                    formatDownloadBytes(running.totalBytes),
                )
                else -> getString(
                    R.string.download_notification_progress_unknown,
                    formatDownloadBytes(running.bytes),
                )
            }
            text = if (state.pendingCount > 0) {
                getString(R.string.download_notification_queue_suffix, baseText, state.pendingCount)
            } else {
                baseText
            }
        } else {
            title = getString(R.string.download_notification_title_waiting)
            percent = null
            text = if (state.pendingCount > 0) {
                getString(R.string.download_notification_waiting_text, state.pendingCount)
            } else {
                getString(R.string.download_notification_preparing_text)
            }
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_music)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (percent != null) {
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.download_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.download_notification_channel_description)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID_ONGOING = 4100
        private const val NOTIFICATION_ID_RESULT = 4101
        private const val NOTIFY_INTERVAL_MS = 500L

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DownloadService::class.java),
            )
        }
    }
}
