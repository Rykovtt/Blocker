package app.cleanweb.download

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** What the preview row shows for a found file. */
data class Preview(
    val bitmap: Bitmap?,
    /** Size in bytes from Content-Length, or null if the server does not say. */
    val bytes: Long?,
    /** Image smaller than an icon (tracking pixel, button): hidden from the list. */
    val tiny: Boolean,
)

/** Loads small previews for the download list. Images are fetched and scaled down; videos use their poster or a frame. */
object Thumbnails {
    private const val TARGET_PX = 256
    private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
    private val cache = LruCache<String, Preview>(80)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val network = Dispatchers.IO.limitedParallelism(4)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val frames = Dispatchers.IO.limitedParallelism(2) // video frame grabbing is heavy

    suspend fun load(item: MediaItem, referer: String?): Preview {
        cache.get(item.url)?.let { return it }
        val p = when (item.kind) {
            MediaKind.IMAGE -> withContext(network) { imagePreview(item.url, referer) }
            MediaKind.VIDEO -> {
                val size = withContext(network) { runCatching { contentLength(item.url, referer) }.getOrNull() }
                val bmp = item.poster?.let { withContext(network) { imagePreview(it, referer).bitmap } }
                    ?: withTimeoutOrNull(15_000) { withContext(frames) { videoFrame(item.url, referer) } }
                Preview(bmp, size, tiny = false)
            }
            MediaKind.STREAM -> {
                val bmp = item.poster?.let { withContext(network) { imagePreview(it, referer).bitmap } }
                Preview(bmp, null, tiny = false)
            }
        }
        cache.put(item.url, p)
        return p
    }

    private fun open(url: String, referer: String?): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", Downloader.USER_AGENT)
            if (!referer.isNullOrBlank()) setRequestProperty("Referer", referer)
        }

    private fun imagePreview(url: String, referer: String?): Preview {
        val conn = open(url, referer)
        try {
            if (conn.responseCode !in 200..299) return Preview(null, null, tiny = false)
            val length = conn.contentLengthLong.takeIf { it > 0 }
            if (length != null && length > MAX_IMAGE_BYTES) return Preview(null, length, tiny = false)
            val data = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(16_384)
                while (data.size() <= MAX_IMAGE_BYTES) {
                    val n = input.read(buf)
                    if (n < 0) break
                    data.write(buf, 0, n)
                }
            }
            val bytes = data.toByteArray()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0) return Preview(null, length ?: bytes.size.toLong(), tiny = false)
            val tiny = bounds.outWidth < 64 && bounds.outHeight < 64
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= TARGET_PX && bounds.outHeight / (sample * 2) >= TARGET_PX) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            return Preview(bmp, length ?: bytes.size.toLong(), tiny)
        } catch (_: Exception) {
            return Preview(null, null, tiny = false)
        } finally {
            conn.disconnect()
        }
    }

    private fun contentLength(url: String, referer: String?): Long? {
        val conn = open(url, referer).apply { requestMethod = "HEAD" }
        return try {
            if (conn.responseCode in 200..299) conn.contentLengthLong.takeIf { it > 0 } else null
        } finally {
            conn.disconnect()
        }
    }

    /** A frame about a second in. Works for files that keep their index at the start (most mp4/webm). */
    private fun videoFrame(url: String, referer: String?): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            val headers = HashMap<String, String>().apply {
                put("User-Agent", Downloader.USER_AGENT)
                if (!referer.isNullOrBlank()) put("Referer", referer)
            }
            r.setDataSource(url, headers)
            val frame = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            val scale = TARGET_PX.toFloat() / maxOf(frame.width, frame.height)
            if (scale >= 1f) frame else Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }
}
