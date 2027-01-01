package com.simple.player

import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** one shared file; [open] gives a fresh stream from the start */
class Shared(val size: Long, val mime: String, val open: () -> InputStream)

/** tiny HTTP server for the share protocol; no Android classes, so it runs in unit tests */
class ShareServer(private val info: String, private val library: String, private val password: String,
    private val extra: (kind: String, id: String) -> Shared? = { _, _ -> null }, private val file: (String) -> Shared?) {
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start(port: Int): Int {
        val s = ServerSocket()
        s.reuseAddress = true
        s.bind(InetSocketAddress("0.0.0.0", port))
        server = s
        thread(isDaemon = true) {
            while (!s.isClosed) runCatching { s.accept() }.onSuccess { c -> pool.execute { runCatching { c.use(::serve) } } }
        }
        return s.localPort
    }

    fun stop() {
        server?.close()
        pool.shutdownNow()
    }

    private fun serve(c: Socket) {
        c.soTimeout = 15000
        val input = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val request = input.readLine()?.split(" ") ?: return
        val headers = HashMap<String, String>()
        while (headers.size < 64) {
            val line = input.readLine()?.takeIf { it.isNotEmpty() } ?: break
            headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':').trim()
        }
        if (request.size < 2) return
        val path = request[1].substringBefore('?')
        val key = request[1].substringAfter('?', "").split('&').firstOrNull { it.startsWith("key=") }
            ?.let { runCatching { URLDecoder.decode(it.drop(4), "UTF-8") }.getOrNull() } ?: ""
        val out = c.getOutputStream()
        // only the desktop app's own pages may read answers from a browser engine
        val origin = headers["origin"]?.takeIf { it in listOf("null", "file://", "tauri://localhost", "http://tauri.localhost", "https://tauri.localhost") }
        fun head(status: String, type: String, length: Long, extra: String = "") {
            val cors = if (origin != null) "Access-Control-Allow-Origin: $origin\r\n" else ""
            out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\nConnection: close\r\n$cors$extra\r\n".toByteArray())
        }
        fun json(status: String, body: String) {
            val bytes = body.toByteArray()
            head(status, "application/json; charset=utf-8", bytes.size.toLong())
            out.write(bytes)
        }
        if (request[0] != "GET") return json("405 Method Not Allowed", "{}")
        if (path == "/api/info") return json("200 OK", info)
        if (password.isNotEmpty() && !MessageDigest.isEqual(key.toByteArray(), password.toByteArray())) {
            Thread.sleep(500)
            return json("401 Unauthorized", "{}")
        }
        if (path == "/api/library") return json("200 OK", library)
        val parts = path.removePrefix("/api/").split('/', limit = 2)
        val shared = (if (parts.size < 2) null else if (parts[0] == "track") file(parts[1]) else extra(parts[0], parts[1])) ?: return json("404 Not Found", "{}")
        val range = Regex("bytes=(\\d*)-(\\d*)").matchEntire(headers["range"] ?: "")?.destructured
        var from = 0L
        var to = shared.size - 1
        if (range != null) {
            val (a, b) = range
            if (a.isNotEmpty()) {
                from = a.toLong()
                if (b.isNotEmpty()) to = minOf(to, b.toLong())
            } else if (b.isNotEmpty()) from = maxOf(0, shared.size - b.toLong())
            if (from > to) return head("416 Range Not Satisfiable", shared.mime, 0, "Content-Range: bytes */${shared.size}\r\n")
        }
        c.soTimeout = 0
        head(if (range == null) "200 OK" else "206 Partial Content", shared.mime, to - from + 1,
            "Accept-Ranges: bytes\r\n" + if (range == null) "" else "Content-Range: bytes $from-$to/${shared.size}\r\n")
        shared.open().use { stream ->
            var skip = from
            while (skip > 0) skip -= stream.skip(skip).also { if (it <= 0) return }
            val buffer = ByteArray(64 * 1024)
            var left = to - from + 1
            while (left > 0) {
                val n = stream.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (n < 0) break
                out.write(buffer, 0, n)
                left -= n
            }
        }
    }
}
