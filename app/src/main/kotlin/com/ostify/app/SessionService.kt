package com.ostify.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Watches for profile apps coming to the front. It deliberately never requests audio focus:
 * OSTify plays no audio, and taking focus would only pause Spotify or the game.
 */
class SessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID, notification("Waiting for a game"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, notification("Waiting for a game"))
        }
        if (!started) {
            started = true
            running.value = true
            watch()
        }
        return START_STICKY
    }

    private fun watch() {
        val app = application as OstifyApp
        val source = ForegroundAppSource(this)
        val power = getSystemService(PowerManager::class.java)
        scope.launch {
            app.sessionStatus.collect { status ->
                getSystemService(NotificationManager::class.java).notify(ID, notification(status ?: "Waiting for a game"))
            }
        }
        scope.launch {
            while (true) {
                if (power.isInteractive && app.auth.isConnected) app.coordinator.tick(source.current())
                delay(2000)
            }
        }
    }

    override fun onDestroy() {
        running.value = false
        scope.cancel()
        (application as OstifyApp).coordinator.reset()
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Game detection", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, SessionService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_ostify)
            .setContentTitle("OSTify")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val ID = 1
        private const val CHANNEL = "session"
        private const val ACTION_STOP = "com.ostify.app.STOP"
        val running = MutableStateFlow(false)

        fun start(context: Context) {
            context.startForegroundService(Intent(context, SessionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SessionService::class.java))
        }
    }
}
