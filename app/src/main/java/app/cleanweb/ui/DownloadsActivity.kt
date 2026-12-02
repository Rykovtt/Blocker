package app.cleanweb.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cleanweb.AppGraph
import app.cleanweb.R
import app.cleanweb.download.DownloadRecord
import app.cleanweb.download.DownloadService
import app.cleanweb.download.DownloadStatus
import app.cleanweb.download.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Download history: previews, progress, open / share / retry / cancel / delete. */
class DownloadsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val g = AppGraph.get(this)
        setContent {
            val settings by g.settings.state.collectAsStateWithLifecycle()
            CleanWebTheme(settings.theme) { DownloadsScreen(onClose = { finish() }) }
        }
    }

    companion object {
        fun intent(context: Context) = Intent(context, DownloadsActivity::class.java)
    }
}

private enum class DlFilter(val label: Int, val kind: MediaKind?) {
    ALL(R.string.log_all, null), VIDEO(R.string.dl_video_plural, MediaKind.VIDEO), IMAGE(R.string.dl_image_plural, MediaKind.IMAGE)
}

@Composable
private fun DownloadsScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = Cw.colors
    val store = remember { AppGraph.get(ctx).downloads }
    val changes by store.changes.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf(DlFilter.ALL) }
    var confirmClear by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<DownloadRecord?>(null) }
    var records by remember { mutableStateOf(emptyList<DownloadRecord>()) }
    LaunchedEffect(changes, filter) {
        records = withContext(Dispatchers.IO) { store.all(filter.kind) }
    }

    Scaffold(
        containerColor = c.background,
        topBar = {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NeuIconButton(onClose, stringResource(R.string.back), Icons.AutoMirrored.Filled.ArrowBack)
                Spacer(Modifier.width(16.dp))
                ScreenTitle(stringResource(R.string.dl_history_title), Modifier.weight(1f))
                NeuIconButton({ confirmClear = true }, stringResource(R.string.dl_clear), Icons.Filled.Delete)
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DlFilter.entries.forEach { f -> NeuChip(filter == f, stringResource(f.label)) { filter = f } }
                }
            }
            if (records.isEmpty()) {
                item {
                    NeuCard(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text(stringResource(R.string.dl_history_empty), color = c.textMuted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            items(records, key = { it.id }) { r ->
                DownloadCard(
                    r,
                    onOpen = { open(ctx, r) },
                    onShare = { share(ctx, r) },
                    onRetry = { DownloadService.retry(ctx, r.id) },
                    onCancel = { DownloadService.cancel(ctx, r.id) },
                    onDelete = { deleting = r },
                )
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            shape = RoundedCornerShape(32.dp),
            title = { Text(stringResource(R.string.dl_clear)) },
            text = { Text(stringResource(R.string.dl_clear_confirm)) },
            confirmButton = { TextButton(onClick = { store.clearFinished(); confirmClear = false }) { Text(stringResource(R.string.dl_clear)) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            shape = RoundedCornerShape(32.dp),
            title = { Text(r.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text(stringResource(if (r.mediaUri != null) R.string.dl_delete_body_file else R.string.dl_delete_body)) },
            confirmButton = {
                TextButton(onClick = {
                    if (r.active) DownloadService.cancel(ctx, r.id)
                    r.mediaUri?.let { uri -> runCatching { ctx.contentResolver.delete(uri, null, null) } }
                    store.delete(r.id)
                    deleting = null
                }) { Text(stringResource(if (r.mediaUri != null) R.string.dl_delete_file else R.string.action_delete)) }
            },
            dismissButton = {
                if (r.mediaUri != null) {
                    TextButton(onClick = { store.delete(r.id); deleting = null }) { Text(stringResource(R.string.dl_remove_from_list)) }
                } else {
                    TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}

@Composable
internal fun DownloadCard(
    r: DownloadRecord,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    val c = Cw.colors
    var thumb by remember(r.mediaUri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(r.mediaUri) {
        val uri = r.mediaUri
        if (uri != null && Build.VERSION.SDK_INT >= 29) {
            thumb = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.loadThumbnail(uri, Size(256, 256), null) }.getOrNull() }
        }
    }
    NeuCard(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        radius = 28.dp,
        padding = 12.dp,
        onClick = if (r.status == DownloadStatus.DONE) onOpen else null,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)).background(c.track),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (r.kind == MediaKind.VIDEO) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                } else {
                    Icon(
                        if (r.kind == MediaKind.VIDEO) androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.PlayArrow) else painterResource(R.drawable.ic_image),
                        null, tint = c.textMuted, modifier = Modifier.size(32.dp),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name, color = c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                val size = when {
                    r.status == DownloadStatus.DONE -> Formatter.formatShortFileSize(ctx, r.total.coerceAtLeast(r.bytes))
                    r.total > 0 -> Formatter.formatShortFileSize(ctx, r.bytes) + " / " + Formatter.formatShortFileSize(ctx, r.total)
                    r.bytes > 0 -> Formatter.formatShortFileSize(ctx, r.bytes)
                    else -> null
                }
                val (statusText, statusColor) = when (r.status) {
                    DownloadStatus.QUEUED -> stringResource(R.string.dl_status_queued) to c.textMuted
                    DownloadStatus.RUNNING -> stringResource(R.string.dl_status_running) to c.accentEnd
                    DownloadStatus.DONE -> stringResource(R.string.dl_status_done) to c.allowed
                    DownloadStatus.FAILED -> stringResource(R.string.dl_status_failed) to c.blocked
                    DownloadStatus.CANCELED -> stringResource(R.string.dl_status_canceled) to c.textMuted
                }
                Text(
                    listOfNotNull(statusText, size, DateUtils.getRelativeTimeSpanString(r.createdAt).toString()).joinToString(" · "),
                    color = statusColor,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (r.status == DownloadStatus.FAILED && r.error != null) {
                    Text(r.error, color = c.textMuted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (r.active) {
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).background(c.track, CircleShape)) {
                        Box(Modifier.fillMaxWidth(if (r.total > 0) r.progress else 0.08f).height(6.dp).background(c.accentHorizontal, CircleShape))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            when (r.status) {
                DownloadStatus.DONE -> {
                    IconButton(onClick = onShare) { Icon(Icons.Filled.Share, stringResource(R.string.dl_share), tint = c.textMuted) }
                    Spacer(Modifier.width(4.dp))
                    NeuChip(true, stringResource(R.string.dl_open), onOpen)
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELED -> {
                    IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.action_delete), tint = c.textMuted) }
                    Spacer(Modifier.width(4.dp))
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onRetry).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Refresh, null, tint = c.accentEnd, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.dl_retry), color = c.accentEnd, style = MaterialTheme.typography.labelLarge)
                    }
                }
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> {
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onCancel).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Close, null, tint = c.textMuted, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.dl_cancel), color = c.textMuted, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (r.status == DownloadStatus.DONE) {
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.action_delete), tint = c.textMuted) }
            }
        }
    }
}

private fun open(ctx: Context, r: DownloadRecord) {
    val uri = r.mediaUri ?: return
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, r.mime ?: if (r.kind == MediaKind.VIDEO) "video/*" else "image/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(i) }
}

private fun share(ctx: Context, r: DownloadRecord) {
    val uri = r.mediaUri ?: return
    val i = Intent(Intent.ACTION_SEND).setType(r.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
