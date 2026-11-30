package io.github.jovalle.watchtower.tv.offline

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.jovalle.watchtower.tv.MainActivity
import io.github.jovalle.watchtower.tv.WatchtowerApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Keeps user-started transfers running when the phone app goes to the background. */
class OfflineDownloadService : Service() {
    private val graph get() = (application as WatchtowerApp).graph
    private var tracking: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val openApp = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading Videos")
            .setContentText("Watchtower is saving videos for offline playback.")
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
        } catch (error: RuntimeException) {
            if (error !is IllegalStateException && error !is SecurityException) throw error
            graph.downloads.interruptTransfers()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        tracking?.cancel()
        tracking = graph.appScope.launch {
            graph.downloads.activeTransfers.first { it == 0 }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun onTimeout(startId: Int, fgsType: Int) {
        graph.downloads.interruptTransfers()
        stopSelf()
    }

    override fun onDestroy() {
        tracking?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 1201

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, OfflineDownloadService::class.java))
        }
    }
}
