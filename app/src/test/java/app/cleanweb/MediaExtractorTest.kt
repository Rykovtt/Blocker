package app.cleanweb

import app.cleanweb.download.MediaExtractor
import app.cleanweb.download.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaExtractorTest {
    private val page = """
        <html><head>
        <meta property="og:image" content="https://cdn.example.com/cover.jpg?w=1200">
        <meta property="og:video:secure_url" content="https://cdn.example.com/clip.mp4">
        </head><body>
        <video controls poster="/img/poster.webp"><source src="/media/movie.webm" type="video/webm"></video>
        <img src="photos/cat.png" alt="cat">
        <img srcset="small.jpg 320w, big.jpg 1280w">
        <img src="data:image/gif;base64,AAAA">
        <script>var cfg = {"hls":"https:\/\/stream.example.com\/live\/index.m3u8","file":"https:\/\/cdn.example.com\/v\/720.mp4"};</script>
        </body></html>
    """.trimIndent()

    @Test fun findsVideosImagesAndStreams() {
        val items = MediaExtractor.extract(page, "https://example.com/watch/123")
        val urls = items.map { it.url }
        assertTrue("https://cdn.example.com/clip.mp4" in urls)
        assertTrue("https://example.com/media/movie.webm" in urls)
        assertTrue("https://cdn.example.com/v/720.mp4" in urls)
        assertTrue("https://example.com/watch/photos/cat.png" in urls)
        assertTrue("https://example.com/watch/big.jpg" in urls)
        assertTrue("https://example.com/img/poster.webp" in urls)
        assertTrue("https://cdn.example.com/cover.jpg?w=1200" in urls)
        assertTrue(urls.none { it.startsWith("data:") })
        assertEquals(MediaKind.STREAM, items.first { it.url.endsWith(".m3u8") }.kind)
        assertEquals(MediaKind.VIDEO, items.first().kind) // videos are listed first
    }

    @Test fun kindFromUrlOrContentType() {
        assertEquals(MediaKind.VIDEO, MediaExtractor.kindOf("https://x.com/a.MP4?t=1"))
        assertEquals(MediaKind.IMAGE, MediaExtractor.kindOf("https://x.com/a", "image/jpeg"))
        assertEquals(MediaKind.STREAM, MediaExtractor.kindOf("https://x.com/play", "application/vnd.apple.mpegurl"))
        assertEquals(null, MediaExtractor.kindOf("https://x.com/page.html", "text/html"))
    }

    @Test fun fileName() {
        assertEquals("720.mp4", app.cleanweb.download.MediaItem("https://cdn.example.com/v/720.mp4?sig=1", MediaKind.VIDEO).fileName)
    }
}

class MediaPosterTest {
    @Test fun videoKeepsItsPoster() {
        val html = """<video poster="/p/frame.jpg"><source src="/v/a.mp4" type="video/mp4"></video>
            <meta property="og:image" content="https://x.com/og.png"><meta property="og:video" content="https://x.com/og.mp4">"""
        val items = MediaExtractor.extract(html, "https://x.com/page")
        assertEquals("https://x.com/p/frame.jpg", items.first { it.url == "https://x.com/v/a.mp4" }.poster)
        assertEquals("https://x.com/og.png", items.first { it.url == "https://x.com/og.mp4" }.poster)
    }
}
