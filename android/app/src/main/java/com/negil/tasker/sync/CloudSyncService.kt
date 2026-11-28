package com.negil.tasker.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.negil.tasker.MainActivity
import com.negil.tasker.R
import com.negil.tasker.data.CloudSyncAction
import com.negil.tasker.data.CloudSyncController
import com.negil.tasker.data.CloudSyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Держит процесс живым во время обмена с Диском и показывает прогресс
 * в шторке. Сама операция остаётся в CloudSyncController.
 */
class CloudSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collector: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        acquireLocks()
        createChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification(CloudSyncController.state.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        collector = scope.launch {
            CloudSyncController.state.collect { state ->
                if (state.running) {
                    notificationManager().notify(
                        NOTIFICATION_ID,
                        buildNotification(state),
                    )
                } else {
                    if (state.completedAt > 0L) {
                        notificationManager().notify(
                            NOTIFICATION_ID,
                            buildNotification(state),
                        )
                    }
                    stopForeground(
                        if (state.completedAt > 0L) {
                            STOP_FOREGROUND_DETACH
                        } else {
                            STOP_FOREGROUND_REMOVE
                        },
                    )
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (collector == null) {
            startForeground(
            NOTIFICATION_ID,
            buildNotification(CloudSyncController.state.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        collector?.cancel()
        scope.cancel()
        releaseLocks()
        super.onDestroy()
    }

    private fun acquireLocks() {
        runCatching {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Tasker:Sync",
            ).apply {
                setReferenceCounted(false)
                acquire(6L * 60L * 60L * 1000L)
            }
        }
        // На некоторых устройствах Wi-Fi засыпает вместе с экраном даже при
        // foreground service. Высокопроизводительный lock удерживает радио.
        runCatching {
            val wifi = applicationContext.getSystemService(WifiManager::class.java)
            wifiLock = wifi?.createWifiLock(
                WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                "Tasker:Sync",
            )?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(state: CloudSyncState): Notification {
        val title = when (state.action) {
            CloudSyncAction.SEND -> "Tasker — отправка на Диск"
            CloudSyncAction.RECEIVE -> "Tasker — скачивание с Диска"
            null -> "Tasker — синхронизация"
        }
        val text = if (state.running) {
            buildString {
                append(state.stage.ifBlank { "Подготовка" })
                if (state.total > 0) append(" · ${state.done}/${state.total}")
                if (state.bytesTotal > 0L) {
                    append(" · ${state.bytesDone / 1024 / 1024} / ")
                    append("${state.bytesTotal / 1024 / 1024} МБ")
                }
            }
        } else {
            state.message ?: "Синхронизация завершена"
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(state.running)
            .setAutoCancel(!state.running)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
        if (state.running) {
            when {
                state.bytesTotal > 0L -> builder.setProgress(
                    100,
                    ((state.bytesDone * 100) / state.bytesTotal).toInt().coerceIn(0, 100),
                    false,
                )
                state.total > 0 -> builder.setProgress(state.total, state.done, false)
                else -> builder.setProgress(0, 0, true)
            }
        }
        return builder.build()
    }

    private fun createChannel() {
        val manager = notificationManager()
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Синхронизация Tasker",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Прогресс отправки и скачивания с Диска"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun notificationManager(): NotificationManager =
        ContextCompat.getSystemService(this, NotificationManager::class.java)
            ?: getSystemService(NotificationManager::class.java)

    companion object {
        private const val CHANNEL_ID = "tasker_sync"
        private const val NOTIFICATION_ID = 4101

        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, CloudSyncService::class.java),
            )
        }
    }
}
