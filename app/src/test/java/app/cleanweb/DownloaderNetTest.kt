package app.cleanweb

import app.cleanweb.download.Downloader
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class DownloaderNetTest {
    private lateinit var server: ServerSocket
    private val body = ByteArray(200_000) { (it % 251).toByte() }
    @Volatile private var seenReferer: String? = null
    @Volatile private var seenAgent: String? = null

    /** Tiny HTTP/1.0 server: /go → 302 /hop → 301 media/clip.mp4 (relative) → 200 video. */
    @Before fun start() {
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                s.use { sock ->
                    val reader = sock.getInputStream().bufferedReader()
                    val path = reader.readLine()?.split(' ')?.getOrNull(1) ?: return@use
                    val headers = generateSequence { reader.readLine()?.takeIf { it.isNotEmpty() } }.toList()
                    fun header(name: String) = headers.firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substringAfter(':')?.trim()
                    val out = sock.getOutputStream()
                    when (path) {
                        "/go" -> out.write("HTTP/1.0 302 Found\r\nLocation: /hop\r\nContent-Length: 0\r\n\r\n".toByteArray())
                        "/hop" -> out.write("HTTP/1.0 301 Moved\r\nLocation: media/clip.mp4\r\nContent-Length: 0\r\n\r\n".toByteArray())
                        "/media/clip.mp4" -> {
                            seenReferer = header("Referer"); seenAgent = header("User-Agent")
                            out.write("HTTP/1.0 200 OK\r\nContent-Type: video/mp4\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                            out.write(body)
                        }
                        else -> out.write("HTTP/1.0 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    }
                    out.flush()
                }
            }
        }
    }

    @After fun stop() = server.close()

    @Test fun followsRedirectsAndSendsBrowserHeaders() {
        val conn = Downloader.openGet("http://127.0.0.1:${server.localPort}/go", "https://example.com/page")
        assertEquals(200, conn.responseCode)
        assertEquals("video/mp4", conn.contentType)
        assertEquals(body.size.toLong(), conn.contentLengthLong)
        assertArrayEquals(body, conn.inputStream.readBytes())
        assertEquals("https://example.com/page", seenReferer)
        assertEquals(Downloader.USER_AGENT, seenAgent)
    }
}
