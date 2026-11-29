package com.example.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class KaziumNodeService : Service() {
    private val channelId = "kazium_local_node"
    private val notificationId = 4182
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusJob: kotlinx.coroutines.Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            KaziumNodeRuntime.manager(applicationContext).stopDaemon()
            statusJob?.cancel()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        // Android requires promotion immediately after startForegroundService().
        promoteToForeground("Starting Kazium local node")
        val manager = KaziumNodeRuntime.manager(applicationContext)
        manager.startDaemon(serviceScope)
        statusJob?.cancel()
        statusJob = serviceScope.launch {
            manager.metrics.collect { metrics ->
                val status = when {
                    !metrics.isDaemonRunning -> "Node not listening"
                    !metrics.isOnline -> "Listening on TCP ${manager.listeningPort} · network unavailable"
                    else -> "Listening on TCP ${manager.listeningPort} · ${metrics.activePeers} reachable peers"
                }
                updateForegroundNotification(status)
            }
        }
        // START_STICKY lets Android recreate a node that the user explicitly started.
        // The explicit Stop action returns START_NOT_STICKY and stops this service.
        return START_STICKY
    }

    private fun promoteToForeground(status: String) {
        val notification = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(notificationId, notification)
        }
    }

    private fun updateForegroundNotification(status: String) {
        getSystemService(NotificationManager::class.java)
            .notify(notificationId, buildNotification(status))
    }

    private fun buildNotification(status: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, KaziumNodeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name) + " · Local Node")
            .setContentText(status)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "Stop node", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channelId, "Kazium Node", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows the live state of the user-started Kazium peer node"
                }
            )
        }
    }

    override fun onDestroy() {
        statusJob?.cancel()
        KaziumNodeRuntime.manager(applicationContext).stopDaemon()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.example.network.KaziumNodeService.START"
        const val ACTION_STOP = "com.example.network.KaziumNodeService.STOP"
    }
}
