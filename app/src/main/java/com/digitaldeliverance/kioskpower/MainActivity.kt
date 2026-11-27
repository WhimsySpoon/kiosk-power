package com.digitaldeliverance.kioskpower

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.net.Inet4Address

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var addressView: TextView
    private lateinit var tokenView: TextView
    private lateinit var bootView: TextView

    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { runOnUiThread { refresh() } }
    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PowerService.start(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        val pad = (24 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun tv(size: Float, bold: Boolean = false) = TextView(this).apply {
            textSize = size
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, pad / 3, 0, pad / 3)
            setTextIsSelectable(true)
        }
        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }

        col.addView(tv(28f, true).apply { text = "Kiosk Power" })
        statusView = tv(18f); col.addView(statusView)
        addressView = tv(18f); col.addView(addressView)
        tokenView = tv(16f).apply { typeface = android.graphics.Typeface.MONOSPACE }; col.addView(tokenView)
        bootView = tv(16f); col.addView(bootView)

        col.addView(button("Grant Shizuku permission") {
            try {
                if (!Shizuku.pingBinder()) toast("Shizuku isn't running — start it first")
                else if (Shell.state() == "ready") toast("Already granted")
                else Shizuku.requestPermission(1)
            } catch (e: Throwable) { toast("Shizuku error: ${e.message}") }
        })
        col.addView(button("Let it restart Shizuku after boot") {
            Thread {
                val r = WirelessDebugKeeper.grantViaShizuku(this)
                runOnUiThread { toast(r); refresh() }
            }.start()
        })
        col.addView(button("Copy token") {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("token", Prefs.token(this)))
            toast("Token copied")
        })
        col.addView(button("Make a new token") {
            confirm("Make a new token? Home Assistant will need the new one.") { Prefs.newToken(this); refresh() }
        })
        col.addView(button("Let it run in the background") {
            val pm = getSystemService(PowerManager::class.java)
            if (pm.isIgnoringBatteryOptimizations(packageName)) toast("Already allowed")
            else startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        col.addView(button("Test: shut down now") {
            confirm("Shut the kiosk down now?") {
                if (Shell.state() == "ready") Shell.fire(Shell.SHUTDOWN, 500) else toast("Shizuku isn't ready: ${Shell.state()}")
            }
        })

        setContentView(ScrollView(this).apply { addView(col) })

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permListener)
    }

    override fun onResume() { super.onResume(); refresh() }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permListener)
        super.onDestroy()
    }

    private fun refresh() {
        val s = Shell.state()
        statusView.text = "Shizuku: " + when (s) {
            "ready" -> "ready ✓ (uid ${Shell.uid()})"
            "not_running" -> "not running — start it in the Shizuku app"
            "no_permission" -> "running, but this app needs permission (button below)"
            "unsupported" -> "too old — update Shizuku"
            else -> s
        }
        addressView.text = "Home Assistant URL: http://${ipAddress() ?: "<tablet-ip>"}:${Prefs.port(this)}"
        tokenView.text = "Token: ${Prefs.token(this)}"
        bootView.text = "After boot: " +
            (if (WirelessDebugKeeper.canWriteSecure(this)) "can turn Wireless debugging back on ✓" else "can't turn Wireless debugging back on — tap the button below") +
            "\nWireless debugging: " + (if (WirelessDebugKeeper.wirelessDebugging(this)) "on" else "off") +
            " · USB debugging: " + (if (WirelessDebugKeeper.usbDebugging(this)) "on" else "off") +
            "\nLast boot step: " + WirelessDebugKeeper.lastAction
    }

    private fun ipAddress(): String? {
        val cm = getSystemService(ConnectivityManager::class.java)
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        return lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address }?.hostAddress
    }

    private fun confirm(msg: String, yes: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg)
            .setPositiveButton("Yes") { _, _ -> yes() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
