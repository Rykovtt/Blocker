package app.cleanweb.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/**
 * Network and gallery helpers for downloading. Files go to Pictures/CleanWeb or Movies/CleanWeb
 * through MediaStore, so they show up in the Gallery right away.
 *
 * CleanWeb itself is outside its own VPN, so downloads are not affected by the ad filter.
 */
object Downloader {
    const val FOLDER = "CleanWeb"
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"

    /** True on Android 9, where saving to public folders needs the storage permission. */
    val needsStoragePermission: Boolean get() = Build.VERSION.SDK_INT < 29

    // ---- gallery ----

    /** A file being written into the gallery. Call [finish] when complete or [abort] on failure. */
    class GalleryFile(val output: OutputStream, private val onFinish: suspend () -> Uri, private val onAbort: () -> Unit) {
        suspend fun finish(): Uri {
            runCatching { output.close() }
            return onFinish()
        }

        fun abort() {
            runCatching { output.close() }
            onAbort()
        }
    }

    fun extensionFor(mime: String?, kind: MediaKind): String =
        mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: if (kind == MediaKind.VIDEO) "mp4" else "jpg"

    fun createGalleryFile(context: Context, name: String, mime: String, kind: MediaKind): GalleryFile {
        val resolver = context.contentResolver
        val dir = if (kind == MediaKind.VIDEO) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = if (kind == MediaKind.VIDEO) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/$FOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: error("cannot create file in gallery")
            val out = resolver.openOutputStream(uri) ?: run { resolver.delete(uri, null, null); error("cannot write file") }
            return GalleryFile(
                out,
                onFinish = {
                    resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                    uri
                },
                onAbort = { runCatching { resolver.delete(uri, null, null) } },
            )
        }
        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(dir), FOLDER).apply { mkdirs() }
        var file = File(folder, name)
        var n = 1
        while (file.exists()) file = File(folder, name.substringBeforeLast('.') + " (${n++})." + name.substringAfterLast('.', "bin"))
        val target = file
        return GalleryFile(
            target.outputStream(),
            onFinish = {
                suspendCancellableCoroutine { cont ->
                    MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime)) { _, uri ->
                        cont.resume(uri ?: Uri.fromFile(target))
                    }
                }
            },
            onAbort = { target.delete() },
        )
    }

    /** Copies an image/video shared by the browser (a content:// stream) into the private folder. */
    fun saveShared(context: Context, store: DownloadStore, source: Uri, mimeHint: String?): DownloadRecord {
        val resolver = context.contentResolver
        val mime = mimeHint?.takeIf { it.contains('/') && !it.endsWith("/*") } ?: resolver.getType(source) ?: "image/jpeg"
        val kind = if (mime.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE
        val name = "CleanWeb_${System.currentTimeMillis()}.${extensionFor(mime, kind)}"
        val id = store.add(source.toString(), null, name, kind, mime, DownloadStatus.RUNNING)
        val file = Vault.newFile(id, name)
        try {
            resolver.openInputStream(source)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            store.update(id) {
                put("status", DownloadStatus.DONE.name); put("path", file.absolutePath); put("bytes", file.length()); put("total", file.length())
            }
            return store.get(id)!!
        } catch (e: Exception) {
            file.delete()
            store.delete(id)
            throw e
        }
    }

    // ---- network ----

    /** Opens a GET, following redirects (also http → https, which HttpURLConnection does not do itself). */
    fun openGet(url: String, referer: String?, extra: Map<String, String> = emptyMap()): HttpURLConnection {
        var current = URL(url)
        repeat(6) {
            val conn = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
                if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
                extra.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location") ?: return conn
                conn.disconnect()
                current = URL(current, location)
            } else {
                return conn
            }
        }
        error("too many redirects")
    }

    fun fileNameFor(url: String, contentDisposition: String?, mime: String?, kind: MediaKind): String {
        val guessed = URLUtil.guessFileName(url, contentDisposition, mime).replace(Regex("""[\\/:*?"<>|]"""), "_")
        val base = guessed.ifBlank { "CleanWeb_${System.currentTimeMillis()}" }
        // guessFileName falls back to ".bin" when it cannot tell; give media a proper extension.
        return if (base.endsWith(".bin")) base.removeSuffix(".bin") + "." + extensionFor(mime, kind) else base
    }

    /** Content type of a URL (after redirects), without downloading the body. */
    fun probe(url: String): String? = runCatching {
        val conn = openGet(url, null, mapOf("Range" to "bytes=0-0"))
        try {
            if (conn.responseCode in 200..299) conn.contentType else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    /** Page HTML, at most 4 MB. */
    fun fetchPage(url: String): String {
        val conn = openGet(url, null, mapOf("Accept" to "text/html,application/xhtml+xml,*/*;q=0.8"))
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input -> copyLimited(input, out, 4L * 1024 * 1024) }
            val charset = conn.contentType?.substringAfter("charset=", "")?.trim()?.takeIf { it.isNotEmpty() } ?: "UTF-8"
            return runCatching { String(out.toByteArray(), charset(charset)) }.getOrElse { out.toString() }
        } finally {
            conn.disconnect()
        }
    }

    private fun copyLimited(input: InputStream, out: OutputStream, limit: Long) {
        val buf = ByteArray(16_384)
        var total = 0L
        while (total < limit) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
    }

    fun firstUrl(text: String): String? = Regex("""https?://[^\s"'<>]+""").find(text)?.value?.trimEnd('.', ',', ')', ']')
}
