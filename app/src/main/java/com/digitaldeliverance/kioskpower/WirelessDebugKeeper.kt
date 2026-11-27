package com.digitaldeliverance.kioskpower

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import android.util.Log
import kotlin.concurrent.thread

/**
 * Android turns Wireless debugging off at every boot (and when the network changes), and
 * Shizuku can't start without it. After boot this waits for Wi-Fi and turns Wireless
 * debugging back on, so Shizuku's own start-on-boot retry can connect. If Shizuku still
 * isn't up a while later it toggles Wireless debugging off and on, which Shizuku's own
 * help suggests when it "keeps searching".
 *
 * Needs WRITE_SECURE_SETTINGS, granted once through Shizuku from the app's screen
 * (or `adb shell pm grant com.digitaldeliverance.kioskpower android.permission.WRITE_SECURE_SETTINGS`).
 */
object WirelessDebugKeeper {
    private const val TAG = "KioskPower"
    private const val KEY_ADB_WIFI = "adb_wifi_enabled"
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"

    @Volatile var lastAction: String = "idle"
        private set
    @Volatile private var running = false

    fun canWriteSecure(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun wirelessDebugging(c: Context): Boolean =
        Settings.Global.getInt(c.contentResolver, KEY_ADB_WIFI, 0) == 1

    fun usbDebugging(c: Context): Boolean =
        Settings.Global.getInt(c.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1

    fun onWifi(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun setWirelessDebugging(c: Context, on: Boolean) {
        Settings.Global.putInt(c.contentResolver, KEY_ADB_WIFI, if (on) 1 else 0)
    }

    /** Grants WRITE_SECURE_SETTINGS to this app (and to Shizuku) using Shizuku's shell access. */
    fun grantViaShizuku(c: Context): String {
        if (Shell.state() != "ready") return "Shizuku isn't ready"
        val perm = Manifest.permission.WRITE_SECURE_SETTINGS
        val (code, out) = Shell.runSync("pm grant ${c.packageName} $perm && (pm grant $SHIZUKU_PKG $perm 2>/dev/null; true)")
        return if (code == 0 && canWriteSecure(c)) "Granted" else "Failed ($code): $out"
    }

    /** Started from the service on boot. Runs until Shizuku is ready, or gives up after ~10 min. */
    fun start(c: Context) {
        if (running) return
        running = true
        val ctx = c.applicationContext
        thread(name = "kp-wifi-debug", isDaemon = true) {
            try { loop(ctx) } catch (e: Throwable) { Log.e(TAG, "keeper failed", e); lastAction = "error: ${e.message}" }
            running = false
        }
    }

    private fun loop(c: Context) {
        val start = System.currentTimeMillis()
        var enabledAt = 0L
        var toggles = 0
        while (System.currentTimeMillis() - start < 10 * 60_000) {
            if (Shell.state() == "ready") { lastAction = "Shizuku ready"; Log.i(TAG, lastAction); return }
            when {
                !canWriteSecure(c) -> { lastAction = "no WRITE_SECURE_SETTINGS — grant it in Kiosk Power"; Log.w(TAG, lastAction); return }
                !usbDebugging(c) -> lastAction = "USB debugging is off — Wireless debugging needs it"
                !onWifi(c) -> lastAction = "waiting for Wi-Fi"
                !wirelessDebugging(c) -> {
                    setWirelessDebugging(c, true)
                    enabledAt = System.currentTimeMillis()
                    lastAction = "turned Wireless debugging on"
                    Log.i(TAG, lastAction)
                }
                enabledAt == 0L -> {
                    // Already on when we got here (switched on before Wi-Fi was up): Shizuku often
                    // can't find the service then. Toggle in ~15 s unless Shizuku turns up first.
                    enabledAt = System.currentTimeMillis() - 60_000
                    lastAction = "Wireless debugging was already on, waiting briefly for Shizuku"
                }
                System.currentTimeMillis() - enabledAt > 75_000 && toggles < 4 -> {
                    // Shizuku "keeps searching": off and on again, as its own help suggests.
                    setWirelessDebugging(c, false)
                    Thread.sleep(2_000)
                    setWirelessDebugging(c, true)
                    enabledAt = System.currentTimeMillis()
                    toggles++
                    lastAction = "toggled Wireless debugging (attempt $toggles)"
                    Log.i(TAG, lastAction)
                }
                else -> lastAction = "Wireless debugging on, waiting for Shizuku"
            }
            Thread.sleep(5_000)
        }
        lastAction = "gave up after 10 minutes"
        Log.w(TAG, lastAction)
    }
}
