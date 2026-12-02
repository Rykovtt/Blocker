package app.cleanweb.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.WindowManager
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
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
import app.cleanweb.download.Vault
import app.cleanweb.security.AppLock
import app.cleanweb.security.LockKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The private downloads folder. Files live only inside CleanWeb; from here they can be viewed,
 * sent, or saved to the Gallery. Locked with its own PIN when one is set.
 */
class DownloadsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val g = AppGraph.get(this)
        // No screenshots and a blank preview in Recents while a folder PIN is set.
        if (g.pins.isSet(LockKind.VAULT)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val settings by g.settings.state.collectAsStateWithLifecycle()
            CleanWebTheme(settings.theme) {
                LockGate(LockKind.VAULT, onCancel = { finish() }) { FolderScreen(onClose = { finish() }) }
            }
        }
    }

    override fun onDestroy() {
        // Leaving the folder closes it.
        if (isFinishing) AppLock.lockVault()
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context) = Intent(context, DownloadsActivity::class.java)
    }
}

private enum class DlFilter(val label: Int, val kind: MediaKind?) {
    ALL(R.string.log_all, null), VIDEO(R.string.dl_video_plural, MediaKind.VIDEO), IMAGE(R.string.dl_image_plural, MediaKind.IMAGE)
}

@Composable
private fun FolderScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = Cw.colors
    val g = remember { AppGraph.get(ctx) }
    val store = g.downloads
    val locks by g.pins.state.collectAsStateWithLifecycle()
    val changes by store.changes.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(DlFilter.ALL) }
    var records by remember { mutableStateOf(emptyList<DownloadRecord>()) }
    var totalBytes by remember { mutableStateOf(0L) }
    var moving by remember { mutableStateOf(false) }
    LaunchedEffect(changes, filter) {
        records = withContext(Dispatchers.IO) { store.all(filter.kind) }
        totalBytes = withContext(Dispatchers.IO) { store.totalBytes() }
    }
    val saved = records.filter { it.status == DownloadStatus.DONE && (it.file != null || it.inGallery) }
    val pending = records.filter { it.status != DownloadStatus.DONE }
    val inGallery = saved.filter { it.inGallery }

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
                if (locks.vaultLock) {
                    NeuIconButton({ AppLock.lockVault(); onClose() }, stringResource(R.string.vault_lock_now), Icons.Filled.Lock)
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Text(
                    stringResource(R.string.vault_summary, saved.size, Formatter.formatShortFileSize(ctx, totalBytes)) +
                        if (locks.vaultLock) " · " + stringResource(R.string.vault_protected) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DlFilter.entries.forEach { f -> NeuChip(filter == f, stringResource(f.label)) { filter = f } }
                }
            }
            if (inGallery.isNotEmpty()) {
                item {
                    AlertCard(
                        stringResource(R.string.vault_move_title, inGallery.size),
                        stringResource(R.string.vault_move_body),
                        stringResource(if (moving) R.string.vault_moving else R.string.vault_move_action),
                        {
                            if (!moving) {
                                moving = true
                                scope.launch {
                                    withContext(Dispatchers.IO) { inGallery.forEach { Vault.moveFromGallery(ctx, store, it) } }
                                    moving = false
                                }
                            }
                        },
                    )
                }
            }
            // Downloads in progress and failed ones.
            items(pending, key = { "p${it.id}" }) { r ->
                PendingCard(
                    r,
                    onRetry = { DownloadService.retry(ctx, r.id) },
                    onCancel = { DownloadService.cancel(ctx, r.id) },
                    onRemove = { store.delete(r.id) },
                )
            }
            if (saved.isEmpty() && pending.isEmpty()) {
                item {
                    NeuCard(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text(stringResource(R.string.dl_history_empty), color = c.textMuted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            // Saved files: a gallery-like grid, three per row.
            items(saved.chunked(3), key = { row -> "g${row.first().id}" }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { r -> Tile(r, Modifier.weight(1f)) { ctx.startActivity(ViewerActivity.intent(ctx, r.id)) } }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            item { Spacer(Modifier.height(28.dp)) }
        }
    }
}

@Composable
private fun Tile(r: DownloadRecord, modifier: Modifier, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val c = Cw.colors
    var thumb by remember(r.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(r.id, r.path) { thumb = withContext(Dispatchers.IO) { Vault.thumbnail(ctx, r) } }
    Box(
        modifier.aspectRatio(1f).neu(c, 20.dp, elevation = 5.dp).clip(RoundedCornerShape(20.dp)).clickable(onClick = onOpen),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = thumb
        if (bmp != null) {
            Image(bmp.asImageBitmap(), r.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(
                if (r.kind == MediaKind.VIDEO) rememberVectorPainter(Icons.Filled.PlayArrow) else painterResource(R.drawable.ic_image),
                null, tint = c.textMuted, modifier = Modifier.size(30.dp),
            )
        }
        if (r.kind == MediaKind.VIDEO && bmp != null) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** A download that is still running, waiting, failed or canceled. */
@Composable
internal fun PendingCard(r: DownloadRecord, onRetry: () -> Unit, onCancel: () -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    val c = Cw.colors
    NeuCard(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), radius = 24.dp, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                icon = if (r.kind == MediaKind.VIDEO) Icons.Filled.PlayArrow else null,
                painter = if (r.kind == MediaKind.IMAGE) painterResource(R.drawable.ic_image) else null,
                size = 44.dp,
                accent = r.active,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name, color = c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val size = when {
                    r.total > 0 -> Formatter.formatShortFileSize(ctx, r.bytes) + " / " + Formatter.formatShortFileSize(ctx, r.total)
                    r.bytes > 0 -> Formatter.formatShortFileSize(ctx, r.bytes)
                    else -> null
                }
                val (text, color) = when (r.status) {
                    DownloadStatus.QUEUED -> stringResource(R.string.dl_status_queued) to c.textMuted
                    DownloadStatus.RUNNING -> stringResource(R.string.dl_status_running) to c.accentEnd
                    DownloadStatus.FAILED -> stringResource(R.string.dl_status_failed) to c.blocked
                    DownloadStatus.CANCELED -> stringResource(R.string.dl_status_canceled) to c.textMuted
                    DownloadStatus.DONE -> stringResource(R.string.dl_status_done) to c.allowed
                }
                Text(
                    listOfNotNull(text, size, DateUtils.getRelativeTimeSpanString(r.createdAt).toString()).joinToString(" · "),
                    color = color, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (r.active) {
                SmallAction(Icons.Filled.Close, stringResource(R.string.dl_cancel), c.textMuted, onCancel)
            } else {
                IconButton(onClick = onRemove) { Icon(Icons.Filled.Delete, stringResource(R.string.action_delete), tint = c.textMuted) }
                SmallAction(Icons.Filled.Refresh, stringResource(R.string.dl_retry), c.accentEnd, onRetry)
            }
        }
    }
}

@Composable
private fun SmallAction(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, style = MaterialTheme.typography.labelLarge)
    }
}
