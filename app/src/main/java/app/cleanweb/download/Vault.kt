package app.cleanweb.download

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

/**
 * The private downloads folder: files/vault inside CleanWeb's own storage.
 * Other apps, the Gallery and file managers cannot see it. Files leave only when the
 * user sends them or saves them to the Gallery from the folder.
 */
object Vault {
    private lateinit var root: File
    private lateinit var thumbs: File

    fun init(context: Context) {
        root = File(context.filesDir, "vault").apply { mkdirs() }
        thumbs = File(context.cacheDir, "vault_thumbs").apply { mkdirs() }
    }

    fun newFile(id: Long, name: String): File {
        val safe = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").take(120).ifBlank { "file" }
        return File(root, "${id}_$safe")
    }

    /** A content:// address other apps can read once we grant it (for sending). */
    fun shareUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    /** Copies a file from the folder into the Gallery (album CleanWeb). */
    suspend fun saveToGallery(context: Context, r: DownloadRecord): Uri {
        val src = r.file ?: error("file missing")
        val mime = r.mime ?: if (r.kind == MediaKind.VIDEO) "video/mp4" else "image/jpeg"
        val g = Downloader.createGalleryFile(context, r.name, mime, r.kind)
        try {
            src.inputStream().use { it.copyTo(g.output) }
            return g.finish()
        } catch (e: Exception) {
            g.abort()
            throw e
        }
    }

    /** Moves a file that an older version put in the Gallery into the folder. */
    fun moveFromGallery(context: Context, store: DownloadStore, r: DownloadRecord): Boolean {
        val uri = r.mediaUri ?: return false
        val target = newFile(r.id, r.name)
        return try {
            context.contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
            store.update(r.id) { put("path", target.absolutePath); putNull("media_uri"); put("bytes", target.length()); put("total", target.length()) }
            // We created these entries ourselves, so deleting them needs no extra permission (Android 10+).
            runCatching { context.contentResolver.delete(uri, null, null) }
            true
        } catch (_: Exception) {
            target.delete()
            false
        }
    }

    // ---- previews ----

    fun dropThumbnail(id: Long) {
        if (::thumbs.isInitialized) File(thumbs, "$id.jpg").delete()
    }

    /** Small preview, cached on disk. Call off the main thread. */
    fun thumbnail(context: Context, r: DownloadRecord): Bitmap? {
        val cached = File(thumbs, "${r.id}.jpg")
        if (cached.exists()) BitmapFactory.decodeFile(cached.absolutePath)?.let { return it }
        val bmp = when {
            r.file != null && r.kind == MediaKind.VIDEO -> videoFrame(r.file!!.absolutePath)
            r.file != null -> decodeSampled(r.file!!, 320)
            r.mediaUri != null && Build.VERSION.SDK_INT >= 29 ->
                runCatching { context.contentResolver.loadThumbnail(r.mediaUri, android.util.Size(320, 320), null) }.getOrNull()
            else -> null
        } ?: return null
        runCatching { cached.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
        return bmp
    }

    fun decodeSampled(file: File, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun videoFrame(path: String): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(path)
            val f = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.frameAtTime ?: return null
            val scale = 320f / maxOf(f.width, f.height)
            if (scale >= 1f) f else Bitmap.createScaledBitmap(f, (f.width * scale).toInt(), (f.height * scale).toInt(), true)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }
}
