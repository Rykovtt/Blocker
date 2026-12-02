package app.cleanweb.download

import java.net.URI

enum class MediaKind { IMAGE, VIDEO, STREAM }

/** [poster] is a preview image for a video, when the page names one. */
data class MediaItem(val url: String, val kind: MediaKind, val poster: String? = null) {
    val fileName: String
        get() = runCatching { URI(url).path.substringAfterLast('/') }.getOrNull()?.takeIf { it.isNotBlank() } ?: url.substringAfterLast('/').substringBefore('?')
}

/**
 * Finds downloadable images and videos in a page's HTML: Open Graph / Twitter meta tags,
 * <video>/<source>/<img> tags and direct media links inside scripts and JSON.
 * Streaming playlists (HLS .m3u8, DASH .mpd) are reported as [MediaKind.STREAM]: they come in
 * pieces and cannot be saved as one file.
 */
object MediaExtractor {
    private val VIDEO_EXT = setOf("mp4", "webm", "m4v", "mov", "mkv", "3gp", "ogv")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif", "heic")
    private val STREAM_EXT = setOf("m3u8", "mpd")

    fun kindOf(url: String, contentType: String? = null): MediaKind? {
        val ct = contentType?.lowercase()?.substringBefore(';')?.trim()
        when {
            ct == null -> Unit
            ct.startsWith("video/") -> return MediaKind.VIDEO
            ct.startsWith("image/") -> return if (ct == "image/svg+xml") null else MediaKind.IMAGE
            ct.contains("mpegurl") || ct.contains("dash+xml") -> return MediaKind.STREAM
        }
        val ext = runCatching { URI(url).path }.getOrNull().orEmpty().substringAfterLast('.', "").lowercase()
        return when (ext) {
            in VIDEO_EXT -> MediaKind.VIDEO
            in IMAGE_EXT -> MediaKind.IMAGE
            in STREAM_EXT -> MediaKind.STREAM
            else -> null
        }
    }

    private val META = Regex(
        """<meta\s[^>]*(?:property|name)\s*=\s*["'](og:video(?::secure_url|:url)?|og:image(?::secure_url|:url)?|twitter:image(?::src)?|twitter:player:stream)["'][^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val CONTENT = Regex("""content\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val TAG_SRC = Regex("""<(video|source|img)\b[^>]*?\s(?:src|data-src|poster)\s*=\s*["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val VIDEO_BLOCK = Regex("""<video\b([^>]*)>(.*?)</video>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ATTR_SRC = Regex("""\ssrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ATTR_POSTER = Regex("""\sposter\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val SRCSET = Regex("""<(?:img|source)\b[^>]*?\ssrcset\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val DIRECT = Regex(
        """https?:(?://|\\/\\/)[^"'\s<>()]+?\.(?:mp4|webm|m4v|mov|m3u8|mpd|jpe?g|png|webp|gif)(?:\?[^"'\s<>()]*)?(?=["'\s<>()]|$)""",
        RegexOption.IGNORE_CASE,
    )

    fun extract(html: String, pageUrl: String): List<MediaItem> {
        val base = runCatching { URI(pageUrl) }.getOrNull()
        val found = LinkedHashMap<String, MediaItem>()
        fun absolute(raw: String): String? {
            val cleaned = raw.trim().replace("\\/", "/").replace("&amp;", "&")
            if (cleaned.isEmpty() || cleaned.startsWith("data:") || cleaned.startsWith("blob:") || cleaned.startsWith("javascript:")) return null
            val abs = runCatching { base?.resolve(cleaned)?.toString() ?: cleaned }.getOrNull() ?: return null
            return abs.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        }
        fun add(raw: String, hint: MediaKind? = null, poster: String? = null) {
            val abs = absolute(raw) ?: return
            val kind = kindOf(abs) ?: hint ?: return
            found.putIfAbsent(abs, MediaItem(abs, kind, poster))
        }

        // <video poster=…> with its src or <source> children: keep the poster as the preview.
        for (m in VIDEO_BLOCK.findAll(html)) {
            val attrs = m.groupValues[1]
            val poster = ATTR_POSTER.find(attrs)?.groupValues?.get(1)?.let { absolute(it) }
            ATTR_SRC.find(attrs)?.let { add(it.groupValues[1], MediaKind.VIDEO, poster) }
            for (src in ATTR_SRC.findAll(m.groupValues[2])) add(src.groupValues[1], MediaKind.VIDEO, poster)
        }

        for (m in META.findAll(html)) {
            val prop = m.groupValues[1].lowercase()
            val content = CONTENT.find(m.value)?.groupValues?.get(1) ?: continue
            add(content, if (prop.contains("video") || prop.contains("stream")) MediaKind.VIDEO else MediaKind.IMAGE)
        }
        for (m in TAG_SRC.findAll(html)) {
            val tag = m.groupValues[1].lowercase()
            val isPoster = Regex("""\sposter\s*=""", RegexOption.IGNORE_CASE).containsMatchIn(m.value) &&
                !Regex("""\ssrc\s*=""", RegexOption.IGNORE_CASE).containsMatchIn(m.value)
            add(m.groupValues[2], if (tag == "img" || isPoster) MediaKind.IMAGE else MediaKind.VIDEO)
        }
        for (m in SRCSET.findAll(html)) {
            // Take the largest candidate: the last entry of a srcset is usually the biggest.
            m.groupValues[1].split(',').map { it.trim().substringBefore(' ') }.lastOrNull()?.let { add(it, MediaKind.IMAGE) }
        }
        for (m in DIRECT.findAll(html)) add(m.value)

        // A page with one og:video usually has its og:image as the preview.
        val ogImage = META.findAll(html).firstOrNull { it.groupValues[1].lowercase().startsWith("og:image") }
            ?.let { CONTENT.find(it.value)?.groupValues?.get(1) }?.let { absolute(it) }
        if (ogImage != null) {
            for ((k, v) in found) if (v.kind != MediaKind.IMAGE && v.poster == null) found[k] = v.copy(poster = ogImage)
        }

        // Videos first, then streams (shown as not downloadable), then images.
        return found.values.sortedBy { when (it.kind) { MediaKind.VIDEO -> 0; MediaKind.STREAM -> 1; MediaKind.IMAGE -> 2 } }
    }
}
