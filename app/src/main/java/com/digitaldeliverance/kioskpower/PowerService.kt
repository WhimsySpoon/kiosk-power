package com.digitaldeliverance.kioskpower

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
import android.os.SystemClock
import java.security.MessageDigest

class PowerService : Service() {
    private var server: HttpServer? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Kiosk Power", NotificationManager.IMPORTANCE_MIN)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_power_off)
            .setContentTitle("Kiosk Power")
            .setContentText("Listening for Home Assistant on port ${Prefs.port(this)}")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        server = HttpServer(Prefs.port(this), ::handle).also { it.start() }
        WirelessDebugKeeper.start(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        server?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun authorised(req: Request): Boolean {
        val given = req.headers["authorization"]?.removePrefix("Bearer ")?.trim()
            ?: req.headers["x-token"] ?: return false
        return MessageDigest.isEqual(given.toByteArray(), Prefs.token(this).toByteArray())
    }

    private fun status(): String {
        val uid = Shell.uid()
        val ver = Shell.version()
        return """{"shizuku":"${Shell.state()}","shizuku_uid":${uid ?: "null"},"shizuku_version":${ver ?: "null"},"uptime_s":${SystemClock.elapsedRealtime() / 1000},"wireless_debugging":${WirelessDebugKeeper.wirelessDebugging(this)},"can_write_secure_settings":${WirelessDebugKeeper.canWriteSecure(this)},"keeper":"${WirelessDebugKeeper.lastAction.replace("\"", "'")}","app_version":"${BuildConfigShim.VERSION}"}"""
    }

    private fun handle(req: Request): Response {
        if (!authorised(req)) return Response(401, """{"error":"unauthorised"}""")
        return when (req.path) {
            "/status" -> Response(200, status())
            "/shutdown", "/reboot" -> {
                if (req.method != "POST") return Response(405, """{"error":"use POST"}""")
                val state = Shell.state()
                if (state != "ready") return Response(503, """{"error":"shizuku_$state"}""")
                val shutdown = req.path == "/shutdown"
                Shell.fire(if (shutdown) Shell.SHUTDOWN else Shell.REBOOT)
                Response(200, """{"result":"${if (shutdown) "shutting_down" else "rebooting"}"}""")
            }
            else -> Response(404, """{"error":"not_found"}""")
        }
    }

    companion object {
        private const val CHANNEL = "kiosk_power"
        fun start(c: Context) {
            c.startForegroundService(Intent(c, PowerService::class.java))
        }
    }
}
