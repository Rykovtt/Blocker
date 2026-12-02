package app.cleanweb.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.cleanweb.AppGraph
import app.cleanweb.R
import app.cleanweb.ui.DownloadsActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

/**
 * Runs downloads (two at a time) as a foreground service with a progress notification.
 * Each file is written straight into the gallery; the history lives in [DownloadStore].
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val slots = Semaphore(2)
    private val store by lazy { AppGraph.get(this).downloads }
    private val nm by lazy { getSystemService(NotificationManager::class.java) }
    @Volatile private var lastNotify = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel(this)
        goForeground()
        when (intent?.action) {
            ACTION_CANCEL -> {
                val id = intent.getLongExtra(EXTRA_ID, -1)
                jobs.remove(id)?.cancel()
                store.update(id) { put("status", DownloadStatus.CANCELED.name) }
            }
            else -> store.active().filter { it.id !in jobs.keys }.forEach { start(it) }
        }
        stopIfIdle()
        return START_NOT_STICKY
    }

    private fun start(r: DownloadRecord) {
        val job = scope.launch {
            try {
                slots.withPermit { download(r) }
            } finally {
                jobs.remove(r.id)
                updateProgressNotification()
                stopIfIdle()
            }
        }
        jobs[r.id] = job
    }

    private suspend fun download(r: DownloadRecord) {
        store.update(r.id) { put("status", DownloadStatus.RUNNING.name); putNull("error") }
        updateProgressNotification()
        var target: java.io.File? = null
        try {
            val conn = Downloader.openGet(r.url, r.referer)
            try {
                if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
                val type = conn.contentType?.substringBefore(';')?.trim()
                if (type != null && (type.startsWith("text/") || type.contains("json"))) error(getString(R.string.dl_err_not_media))
                val kind = MediaExtractor.kindOf(r.url, type)?.takeIf { it != MediaKind.STREAM } ?: r.kind
                val mime = type?.takeIf { it.startsWith("image/") || it.startsWith("video/") }
                    ?: r.mime
                    ?: if (kind == MediaKind.VIDEO) "video/mp4" else "image/jpeg"
                val name = Downloader.fileNameFor(r.url, conn.getHeaderField("Content-Disposition"), mime, kind)
                val total = conn.contentLengthLong
                store.update(r.id) { put("name", name); put("mime", mime); put("kind", kind.name); put("total", total) }

                // Into the private folder only: not the Gallery, not visible to other apps.
                val file = Vault.newFile(r.id, name)
                target = file
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastSave = 0L
                conn.inputStream.use { input ->
                    file.outputStream().use { out ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastSave > 400) {
                                lastSave = now
                                store.progress(r.id, done, total, notify = true)
                                updateProgressNotification()
                            }
                        }
                    }
                }
                if (total > 0 && done < total) error(getString(R.string.dl_err_incomplete))
                target = null
                store.update(r.id) {
                    put("status", DownloadStatus.DONE.name); put("bytes", done); put("total", done); put("path", file.absolutePath)
                }
                notifyFinished(r.id, name, ok = true)
            } finally {
                conn.disconnect()
            }
        } catch (e: CancellationException) {
            target?.delete()
            store.update(r.id) { put("status", DownloadStatus.CANCELED.name) }
            throw e
        } catch (e: Exception) {
            target?.delete()
            store.update(r.id) { put("status", DownloadStatus.FAILED.name); put("error", e.message ?: e.javaClass.simpleName) }
            notifyFinished(r.id, store.get(r.id)?.name ?: r.name, ok = false)
        }
    }

    // ---- notifications ----

    private fun goForeground() {
        val n = progressNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(ID_PROGRESS, n)
        }
    }

    private fun progressNotification(): android.app.Notification {
        val running = store.active()
        val bytes = running.sumOf { it.bytes }
        val total = running.sumOf { if (it.total > 0) it.total else 0L }
        val known = running.isNotEmpty() && running.all { it.total > 0 }
        val private = AppGraph.get(this).pins.isSet(app.cleanweb.security.LockKind.VAULT)
        val title = when {
            running.isEmpty() -> getString(R.string.dl_notif_preparing)
            running.size == 1 && !private -> running.first().name
            else -> getString(R.string.dl_notif_many, running.size)
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setColor(0xFF3B2DF2.toInt())
            .setContentIntent(historyIntent(this))
            .setProgress(100, if (known && total > 0) (bytes * 100 / total).toInt() else 0, !known)
        if (known && total > 0) b.setContentText("${(bytes * 100 / total)}%")
        if (running.size == 1) {
            b.addAction(0, getString(R.string.dl_cancel), cancelIntent(this, running.first().id))
        }
        return b.build()
    }

    private fun updateProgressNotification() {
        val now = System.currentTimeMillis()
        if (now - lastNotify < 500 && jobs.isNotEmpty()) return
        lastNotify = now
        runCatching { nm.notify(ID_PROGRESS, progressNotification()) }
    }

    private fun notifyFinished(id: Long, name: String, ok: Boolean) {
        // Opens the (possibly locked) folder; the file name is hidden when the folder has a PIN.
        val open = historyIntent(this)
        val private = AppGraph.get(this).pins.isSet(app.cleanweb.security.LockKind.VAULT)
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle(getString(if (ok) R.string.dl_notif_done else R.string.dl_notif_failed))
            .setContentText(if (private) getString(R.string.dl_notif_private) else name)
            .setColor(0xFF3B2DF2.toInt())
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(ID_FINISHED_BASE + id.toInt(), n) }
    }

    private fun stopIfIdle() {
        if (jobs.isEmpty() && store.active().isEmpty()) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID_PROGRESS = 40
        private const val ID_FINISHED_BASE = 1000
        private const val ACTION_RUN = "app.cleanweb.download.RUN"
        private const val ACTION_CANCEL = "app.cleanweb.download.CANCEL"
        private const val EXTRA_ID = "id"

        private fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.dl_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }

        fun historyIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 7, Intent(context, DownloadsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun cancelIntent(context: Context, id: Long): PendingIntent = PendingIntent.getService(
            context, id.toInt(), Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Adds a download to the history and starts it. */
        fun enqueue(context: Context, item: MediaItem, referer: String?): Long {
            val store = AppGraph.get(context).downloads
            val id = store.add(item.url, referer, item.fileName.ifBlank { item.url }, item.kind, null)
            run(context)
            return id
        }

        fun retry(context: Context, id: Long) {
            AppGraph.get(context).downloads.update(id) {
                put("status", DownloadStatus.QUEUED.name); put("bytes", 0L); put("total", -1L); putNull("error"); putNull("media_uri")
            }
            run(context)
        }

        fun cancel(context: Context, id: Long) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_ID, id))
        }

        private fun run(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java).setAction(ACTION_RUN))
        }
    }
}
