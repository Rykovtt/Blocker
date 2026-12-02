package app.cleanweb.download

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Saves shared media to the gallery and downloads media links through Android's DownloadManager. */
object Downloader {
    const val FOLDER = "CleanWeb"
    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"

    /** True on Android 9, where saving to public folders needs the storage permission. */
    val needsStoragePermission: Boolean get() = Build.VERSION.SDK_INT < 29

    /** Copies an image/video shared by the browser (a content:// stream) into Pictures or Movies/CleanWeb. */
    fun saveShared(context: Context, source: Uri, mimeHint: String?): MediaKind {
        val resolver = context.contentResolver
        val mime = mimeHint?.takeIf { it.contains('/') && !it.endsWith("/*") } ?: resolver.getType(source) ?: "image/jpeg"
        val kind = if (mime.startsWith("video/")) MediaKind.VIDEO else MediaKind.IMAGE
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (kind == MediaKind.VIDEO) "mp4" else "jpg"
        val name = "CleanWeb_${System.currentTimeMillis()}.$ext"
        val dir = if (kind == MediaKind.VIDEO) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES

        if (Build.VERSION.SDK_INT >= 29) {
            val collection = if (kind == MediaKind.VIDEO) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/$FOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val target = resolver.insert(collection, values) ?: error("cannot create file")
            try {
                resolver.openInputStream(source)!!.use { input -> resolver.openOutputStream(target)!!.use { input.copyTo(it) } }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(target, values, null, null)
            } catch (e: Exception) {
                resolver.delete(target, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val folder = File(Environment.getExternalStoragePublicDirectory(dir), FOLDER).apply { mkdirs() }
            val file = File(folder, name)
            resolver.openInputStream(source)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime), null)
        }
        return kind
    }

    /** Starts a download with a progress notification. The file lands in Pictures or Movies/CleanWeb. */
    fun enqueue(context: Context, item: MediaItem, referer: String?, contentType: String? = null): Long {
        val mime = contentType?.substringBefore(';')?.trim()
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(item.url))
        val name = URLUtil.guessFileName(item.url, null, mime).ifBlank { item.fileName }
        val dir = if (item.kind == MediaKind.VIDEO) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val request = DownloadManager.Request(Uri.parse(item.url))
            .setTitle(name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(dir, "$FOLDER/$name")
            .addRequestHeader("User-Agent", USER_AGENT)
        if (!referer.isNullOrBlank()) request.addRequestHeader("Referer", referer)
        if (mime != null) request.setMimeType(mime)
        @Suppress("DEPRECATION")
        request.allowScanningByMediaScanner()
        return context.getSystemService(DownloadManager::class.java).enqueue(request)
    }

    /** Content type of a URL (after redirects), without downloading the body. */
    fun probe(url: String): String? {
        for (method in listOf("HEAD", "GET")) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", USER_AGENT)
                if (method == "GET") setRequestProperty("Range", "bytes=0-0")
            }
            try {
                val code = conn.responseCode
                if (code in 200..299 || code == 206) return conn.contentType
            } catch (_: Exception) {
                // try the next method
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    /** Page HTML, at most 4 MB. */
    fun fetchPage(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
        }
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(16_384)
                while (out.size() < 4 * 1024 * 1024) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            val charset = conn.contentType?.substringAfter("charset=", "")?.trim()?.takeIf { it.isNotEmpty() } ?: "UTF-8"
            return runCatching { String(out.toByteArray(), charset(charset)) }.getOrElse { out.toString() }
        } finally {
            conn.disconnect()
        }
    }

    fun firstUrl(text: String): String? = Regex("""https?://[^\s"'<>]+""").find(text)?.value?.trimEnd('.', ',', ')', ']')
}
