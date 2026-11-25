package com.digitaldeliverance.kioskpower

import android.util.Log
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

data class Request(val method: String, val path: String, val headers: Map<String, String>)
data class Response(val code: Int, val body: String)

/** A deliberately tiny HTTP/1.1 server: one request per connection, JSON replies. */
class HttpServer(private val port: Int, private val handler: (Request) -> Response) {
    @Volatile private var socket: ServerSocket? = null

    fun start() {
        thread(name = "kp-http", isDaemon = true) {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
                socket = ss
                Log.i("KioskPower", "Listening on $port")
                while (!ss.isClosed) {
                    val s = try { ss.accept() } catch (e: IOException) { break }
                    thread(isDaemon = true) { serve(s) }
                }
            } catch (e: IOException) {
                Log.e("KioskPower", "HTTP server stopped", e)
            }
        }
    }

    fun stop() { try { socket?.close() } catch (e: IOException) {} }

    private fun serve(s: Socket) {
      s.use {
        try {
            s.soTimeout = 5000
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
            val parts = (r.readLine() ?: return).split(" ")
            if (parts.size < 2) return
            val headers = HashMap<String, String>()
            while (true) {
                val h = r.readLine() ?: break
                if (h.isEmpty()) break
                val i = h.indexOf(':')
                if (i > 0) headers[h.substring(0, i).trim().lowercase()] = h.substring(i + 1).trim()
            }
            // Drain any body so closing the socket doesn't reset the connection.
            val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 65536) ?: 0
            if (len > 0) { val buf = CharArray(len); var n = 0; while (n < len) { val k = r.read(buf, n, len - n); if (k < 0) break; n += k } }

            val resp = try {
                handler(Request(parts[0].uppercase(), parts[1].substringBefore('?'), headers))
            } catch (e: Throwable) {
                Response(500, """{"error":"internal"}""")
            }
            val body = resp.body.toByteArray(Charsets.UTF_8)
            val reason = when (resp.code) { 200 -> "OK"; 401 -> "Unauthorized"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 503 -> "Service Unavailable"; else -> "Error" }
            val out = s.getOutputStream()
            out.write("HTTP/1.1 ${resp.code} $reason\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.flush()
        } catch (e: IOException) {}
      }
    }
}
