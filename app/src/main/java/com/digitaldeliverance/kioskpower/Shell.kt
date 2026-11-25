package com.digitaldeliverance.kioskpower

import android.content.pm.PackageManager
import android.util.Log
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

/** Runs commands as the ADB shell user through Shizuku. */
object Shell {
    private const val TAG = "KioskPower"

    const val SHUTDOWN = "svc power shutdown || reboot -p"
    const val REBOOT = "svc power reboot || reboot"

    fun state(): String = try {
        when {
            !Shizuku.pingBinder() -> "not_running"
            Shizuku.isPreV11() -> "unsupported"
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> "no_permission"
            else -> "ready"
        }
    } catch (e: Throwable) {
        "error"
    }

    fun uid(): Int? = try { if (Shizuku.pingBinder()) Shizuku.getUid() else null } catch (e: Throwable) { null }

    fun version(): Int? = try { if (Shizuku.pingBinder()) Shizuku.getVersion() else null } catch (e: Throwable) { null }

    /** Starts the command and doesn't wait for it (the device goes down underneath it). */
    fun fire(cmd: String, delayMs: Long = 1500) {
        thread(name = "kp-exec", isDaemon = true) {
            Thread.sleep(delayMs) // let the HTTP reply reach Home Assistant first
            try {
                Log.i(TAG, "Running: $cmd")
                val p = newProcess(arrayOf("sh", "-c", cmd))
                val out = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
                Log.w(TAG, "Command returned ${p.waitFor()}: $out")
            } catch (e: Throwable) {
                Log.e(TAG, "Command failed", e)
            }
        }
    }

    // Shizuku.newProcess is private in API 13 but still present; reflection on the
    // library's own class isn't a hidden-API call.
    private fun newProcess(cmd: Array<String>): Process {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        return m.invoke(null, cmd, null, null) as Process
    }
}
