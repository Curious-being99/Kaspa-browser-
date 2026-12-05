package com.example.network

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Isolated background ForegroundService hosting Kazium's P2P mesh node lifecycle notice.
 *
 * Uses dataSync foregroundServiceType (Android 14+ compliant) and holds a Partial WakeLock
 * and WifiLock so node discovery, peer sockets, and encrypted exit relaying continue
 * reliably without dropping connections when the phone screen is turned off or backgrounded.
 */
class MeshNodeForegroundService : Service() {

    private val TAG = "MeshNodeService"
    private var activePeers: Int = 0
    private var speedKbps: Double = 0.0
    private var listeningPort: Int = 8080
    private var exitRelayEnabled: Boolean = false
    private var browserUsingExit: Boolean = false

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        createChannel()
        acquireLocks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                onStopRequestedCallback?.invoke()
                releaseLocks()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE, null -> {
                val liveMetrics = LocalNodeManager.activeInstance?.metrics?.value
                if (intent == null && liveMetrics != null) {
                    activePeers = liveMetrics.activePeers
                    speedKbps = liveMetrics.currentStreamSpeedKbps
                    listeningPort = LocalNodeManager.activeInstance?.listeningPort ?: listeningPort
                    exitRelayEnabled = liveMetrics.allowExitRelay
                    browserUsingExit = liveMetrics.useExitPeerForBrowser
                } else {
                    activePeers = intent?.getIntExtra(EXTRA_PEERS, activePeers) ?: activePeers
                    speedKbps = intent?.getDoubleExtra(EXTRA_SPEED_KBPS, speedKbps) ?: speedKbps
                    listeningPort = intent?.getIntExtra(EXTRA_PORT, listeningPort) ?: listeningPort
                    exitRelayEnabled = intent?.getBooleanExtra(EXTRA_EXIT_RELAY, exitRelayEnabled) ?: exitRelayEnabled
                    browserUsingExit = intent?.getBooleanExtra(EXTRA_BROWSER_EXIT, browserUsingExit) ?: browserUsingExit
                }
                acquireLocks()
                startForegroundCompat(buildNotification())
            }
        }
        return START_STICKY
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "Kazium:MeshNodeWakeLock"
                )?.apply { setReferenceCounted(false) }
            }
            wakeLock?.let { if (!it.isHeld) it.acquire(24 * 60 * 60 * 1000L) }
        } catch (e: Exception) {
            Log.w(TAG, "WakeLock acquire notice: ${e.message}")
        }

        try {
            if (wifiLock == null) {
                val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wifiManager?.createWifiLock(mode, "Kazium:MeshNodeWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            wifiLock?.let { if (!it.isHeld) it.acquire() }
        } catch (e: Exception) {
            Log.w(TAG, "WifiLock acquire notice: ${e.message}")
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, MeshNodeForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val roleText = when {
            exitRelayEnabled && browserUsingExit -> "Exit Relay + Tunneled Browser"
            exitRelayEnabled -> "Sharing Exit Relay"
            browserUsingExit -> "Browser via Exit Peer"
            else -> "P2P Discovery & Content Node"
        }

        val speedText = if (speedKbps >= 1024.0) {
            String.format("%.1f MB/s", speedKbps / 1024.0)
        } else {
            String.format("%.1f KB/s", speedKbps)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Kazium Mesh Node · Port $listeningPort")
            .setContentText("$activePeers peer(s) · $speedText · $roleText")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Node", stopIntent)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Kazium Decentralized Node",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background P2P mesh discovery and encrypted relay telemetry"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_UPDATE = "com.example.mesh.ACTION_UPDATE"
        const val ACTION_STOP = "com.example.mesh.ACTION_STOP"
        const val EXTRA_PEERS = "extra_peers"
        const val EXTRA_SPEED_KBPS = "extra_speed_kbps"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_EXIT_RELAY = "extra_exit_relay"
        const val EXTRA_BROWSER_EXIT = "extra_browser_exit"
        private const val CHANNEL_ID = "kazium_mesh_node_service"
        private const val NOTIFICATION_ID = 7409

        @Volatile
        var onStopRequestedCallback: (() -> Unit)? = null

        fun startOrUpdate(
            context: Context,
            activePeers: Int,
            speedKbps: Double,
            port: Int,
            exitRelayEnabled: Boolean,
            browserUsingExit: Boolean
        ): Boolean {
            return try {
                val intent = Intent(context, MeshNodeForegroundService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_PEERS, activePeers)
                    putExtra(EXTRA_SPEED_KBPS, speedKbps)
                    putExtra(EXTRA_PORT, port)
                    putExtra(EXTRA_EXIT_RELAY, exitRelayEnabled)
                    putExtra(EXTRA_BROWSER_EXIT, browserUsingExit)
                }
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (_: Throwable) {
                false
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, MeshNodeForegroundService::class.java))
            } catch (_: Throwable) {}
        }
    }
}
