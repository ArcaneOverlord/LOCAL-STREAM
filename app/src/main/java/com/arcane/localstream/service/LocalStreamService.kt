package com.arcane.localstream.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.arcane.localstream.data.LocalStreamStore
import com.arcane.localstream.server.LocalStreamServer
import com.arcane.localstream.server.NetworkAddressResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ServerStatus {
    data object Stopped : ServerStatus
    data object Starting : ServerStatus
    data class Running(val port: Int, val addresses: List<String>) : ServerStatus
    data class Error(val message: String) : ServerStatus
}

class LocalStreamService : Service() {

    private var server: LocalStreamServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var autoStopJob: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServerAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val port = intent?.getIntExtra(EXTRA_PORT, DEFAULT_PORT) ?: DEFAULT_PORT
                val autoStopMs = intent?.getLongExtra(EXTRA_AUTO_STOP_MS, DEFAULT_AUTO_STOP_MS)
                    ?: DEFAULT_AUTO_STOP_MS
                startServer(port, autoStopMs)
            }
        }
        return START_STICKY
    }

    private fun startServer(port: Int, autoStopMs: Long) {
        if (_status.value is ServerStatus.Running) return

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Starting server on port $port..."))
        _status.value = ServerStatus.Starting

        try {
            acquireLocks()
            val store = LocalStreamStore.getInstance(applicationContext)
            val instance = LocalStreamServer(applicationContext, store)
            instance.start(host = "0.0.0.0", port = port)
            server = instance

            val ips = NetworkAddressResolver.getLocalIpv4Addresses()
            _status.value = ServerStatus.Running(port = port, addresses = ips)

            val label = ips.firstOrNull()?.let { "http://$it:$port" } ?: "Port $port (no LAN IP)"
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification("Running at $label"))

            scheduleAutoStop(autoStopMs)
        } catch (t: Throwable) {
            _status.value = ServerStatus.Error(t.message ?: "Failed to start server")
            autoStopJob?.cancel()
            releaseLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun scheduleAutoStop(autoStopMs: Long) {
        autoStopJob?.cancel()
        if (autoStopMs <= 0L) return
        autoStopJob = serviceScope.launch {
            delay(autoStopMs)
            stopServerAndSelf()
        }
    }

    private fun stopServerAndSelf() {
        autoStopJob?.cancel()
        autoStopJob = null
        try {
            server?.stop()
        } finally {
            server = null
            releaseLocks()
            _status.value = ServerStatus.Stopped
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun acquireLocks() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LocalStream::ServerWakeLock").apply {
            setReferenceCounted(false)
            acquire(4 * 60 * 60 * 1000L)
        }

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        wifiLock = wm.createWifiLock(mode, "LocalStream::ServerWifiLock").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }

        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        } finally {
            wifiLock = null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Local Stream Server",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val stopIntent = Intent(this, LocalStreamService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            100,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("Local Stream")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .build()
    }

    override fun onDestroy() {
        autoStopJob?.cancel()
        serviceScope.cancel()
        try {
            server?.stop()
        } finally {
            server = null
            releaseLocks()
            _status.value = ServerStatus.Stopped
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.arcane.localstream.action.START"
        const val ACTION_STOP = "com.arcane.localstream.action.STOP"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_AUTO_STOP_MS = "extra_auto_stop_ms"
        const val DEFAULT_PORT = 8080
        const val DEFAULT_AUTO_STOP_MS = 3_600_000L

        private const val CHANNEL_ID = "local_stream_server_channel"
        private const val NOTIFICATION_ID = 4201

        private val _status = MutableStateFlow<ServerStatus>(ServerStatus.Stopped)
        val status: StateFlow<ServerStatus> = _status.asStateFlow()

        fun start(context: Context, port: Int = DEFAULT_PORT, autoStopMs: Long = DEFAULT_AUTO_STOP_MS) {
            val intent = Intent(context, LocalStreamService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_AUTO_STOP_MS, autoStopMs)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocalStreamService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
