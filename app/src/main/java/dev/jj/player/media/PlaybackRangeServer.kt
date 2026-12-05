package dev.jj.player.media

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** VLC reads from a private loopback socket. The preview decoder reads the same pages directly. */
internal class PlaybackRangeServer private constructor(val cache: HttpPageCache, extension: String) : Closeable {
    private val listener = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val path = "/${UUID.randomUUID()}.$extension"
    val playbackUrl = "http://127.0.0.1:${listener.localPort}$path"
    private val clients = mutableSetOf<Socket>()
    private val workers = Executors.newFixedThreadPool(4)

    init {
        thread(name = "VLC range listener", isDaemon = true) {
            try {
                while (!listener.isClosed) {
                    val socket = listener.accept()
                    synchronized(clients) {
                        if (listener.isClosed || clients.size >= 4) {
                            socket.close()
                        } else {
                            clients.add(socket)
                            workers.execute {
                                try {
                                    socket.use(::serve)
                                } catch (_: IOException) {
                                    // A seek closes the previous response while it is being written.
                                } finally {
                                    synchronized(clients) { clients.remove(socket) }
                                }
                            }
                        }
                    }
                }
            } catch (_: IOException) {
                // Closing the listening socket wakes accept().
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 3000
        socket.sendBufferSize = 64 * 1024
        val input = BufferedInputStream(socket.getInputStream())
        val headers = StringBuilder()
        while (!headers.endsWith("\r\n\r\n")) {
            val ch = input.read()
            if (ch < 0 || headers.length >= 8192) return
            headers.append(ch.toChar())
        }
        val lines = headers.lines()
        val request = lines.first().split(' ')
        val output = socket.getOutputStream()
        fun respond(status: String, headers: String) {
            output.write("HTTP/1.1 $status\r\nConnection: close\r\n${headers}\r\n".toByteArray(Charsets.US_ASCII))
        }
        if (request.size != 3 || request[1] != path || request[0] !in listOf("GET", "HEAD")) {
            respond("404 Not Found", "Content-Length: 0\r\n")
            return
        }
        val total = cache.length
        val range = lines.firstOrNull { it.startsWith("Range:", true) }?.substringAfter(':')?.trim()
        var start = 0L
        var end = total - 1
        if (range != null) {
            val match = RANGE.matchEntire(range)
            val first = match?.groupValues?.get(1)
            val last = match?.groupValues?.get(2)
            start = if (first == "") {
                last?.toLongOrNull()?.let { (total - it).coerceAtLeast(0) } ?: total
            } else first?.toLongOrNull() ?: total
            if (!first.isNullOrEmpty() && !last.isNullOrEmpty()) end = minOf(end, last.toLongOrNull() ?: -1)
            if (start > end) {
                respond("416 Range Not Satisfiable", "Content-Range: bytes */$total\r\nContent-Length: 0\r\n")
                return
            }
        }
        val contentRange = if (range == null) "" else "Content-Range: bytes $start-$end/$total\r\n"
        respond(if (range == null) "200 OK" else "206 Partial Content",
            "Accept-Ranges: bytes\r\n${contentRange}Content-Length: ${end - start + 1}\r\n")
        if (request[0] == "HEAD") return
        var position = start
        while (position <= end) {
            val index = position / HttpPageCache.PAGE_SIZE
            val bytes = cache.page(index)
            val offset = (position % HttpPageCache.PAGE_SIZE).toInt()
            val count = minOf((bytes.size - offset).toLong(), end - position + 1).toInt()
            output.write(bytes, offset, count)
            position += count
        }
    }

    override fun close() {
        synchronized(clients) {
            listener.close()
            clients.forEach { it.close() }
            workers.shutdownNow()
        }
        cache.close()
    }

    companion object {
        private val RANGE = Regex("""bytes=(\d*)-(\d*)""", RegexOption.IGNORE_CASE)

        /** Probe once on IO. Non-range servers, redirects and authentication stay on VLC's native path. */
        fun open(url: URL, userAgent: String?, extension: String): PlaybackRangeServer? {
            if (userAgent?.any { it == '\r' || it == '\n' } == true) return null
            val cache = HttpPageCache(url, userAgent)
            return try {
                cache.page(0)
                PlaybackRangeServer(cache, extension)
            } catch (_: IOException) {
                cache.close()
                null
            }
        }
    }
}
