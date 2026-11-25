package com.digitaldeliverance.kioskpower

import android.content.Context
import java.security.SecureRandom

object Prefs {
    const val DEFAULT_PORT = 2325 // Kiosk Satellite uses 2324

    private fun sp(c: Context) = c.getSharedPreferences("kiosk_power", Context.MODE_PRIVATE)

    fun port(c: Context): Int = sp(c).getInt("port", DEFAULT_PORT)

    fun token(c: Context): String =
        sp(c).getString("token", null) ?: newToken(c)

    fun newToken(c: Context): String {
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val t = bytes.joinToString("") { "%02x".format(it) }
        sp(c).edit().putString("token", t).apply()
        return t
    }
}
