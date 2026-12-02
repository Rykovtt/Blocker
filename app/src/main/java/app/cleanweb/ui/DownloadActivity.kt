package app.cleanweb.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import app.cleanweb.download.Preview
import app.cleanweb.download.Thumbnails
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cleanweb.AppGraph
import app.cleanweb.R
import app.cleanweb.download.DownloadService
import app.cleanweb.download.Downloader
import app.cleanweb.download.MediaExtractor
import app.cleanweb.download.MediaItem
import app.cleanweb.download.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Share → Download (CleanWeb)" from the browser:
 *  - a shared image/video file is saved to the gallery right away;
 *  - a shared link to a media file is downloaded;
 *  - a shared page is scanned for videos and images, each with a Download button.
 */
class DownloadActivity : ComponentActivity() {
    private sealed interface Input {
        data class Stream(val uri: Uri, val mime: String?) : Input
        data class Link(val url: String) : Input
        data object Nothing : Input
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val i = intent
        val stream = IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
        val text = listOfNotNull(i.getStringExtra(Intent.EXTRA_TEXT), i.dataString).joinToString(" ")
        val input = when {
            stream != null -> Input.Stream(stream, i.type)
            Downloader.firstUrl(text) != null -> Input.Link(Downloader.firstUrl(text)!!)
            else -> Input.Nothing
        }
        val g = AppGraph.get(this)
        setContent {
            val settings by g.settings.state.collectAsStateWithLifecycle()
            CleanWebTheme(settings.theme) { DownloadScreen(input, onClose = { finish() }) }
        }
    }

    private sealed interface State {
        data object Working : State
        data class Saved(val kind: MediaKind, val uri: Uri, val mime: String?) : State
        data class Started(val item: MediaItem) : State
        data class Found(val page: String, val items: List<MediaItem>) : State
        data class Failed(val message: Int) : State
    }

    @Composable
    private fun DownloadScreen(input: Input, onClose: () -> Unit) {
        val ctx = LocalContext.current
        val c = Cw.colors
        var state by remember { mutableStateOf<State>(State.Working) }
        var permissionOk by remember {
            mutableStateOf(
                !Downloader.needsStoragePermission ||
                    ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED,
            )
        }
        val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) permissionOk = true else state = State.Failed(R.string.dl_need_permission)
        }
        val started = remember { mutableStateListOf<String>() }
        val previews = remember { mutableStateMapOf<String, Preview>() }

        LaunchedEffect(permissionOk) {
            if (!permissionOk) {
                askPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return@LaunchedEffect
            }
            state = withContext(Dispatchers.IO) {
                try {
                    when (input) {
                        is Input.Stream -> {
                            val (uri, name) = Downloader.saveShared(ctx, input.uri, input.mime)
                            val mime = ctx.contentResolver.getType(uri) ?: input.mime
                            val kind = if (mime?.startsWith("video/") == true) MediaKind.VIDEO else MediaKind.IMAGE
                            // Shared files go into the history too.
                            val store = AppGraph.get(ctx).downloads
                            val id = store.add(input.uri.toString(), null, name, kind, mime, app.cleanweb.download.DownloadStatus.DONE)
                            store.update(id) { put("media_uri", uri.toString()) }
                            State.Saved(kind, uri, mime)
                        }
                        is Input.Link -> {
                            val type = Downloader.probe(input.url)
                            when (MediaExtractor.kindOf(input.url, type)) {
                                MediaKind.IMAGE, MediaKind.VIDEO -> {
                                    val item = MediaItem(input.url, MediaExtractor.kindOf(input.url, type)!!)
                                    DownloadService.enqueue(ctx, item, null)
                                    State.Started(item)
                                }
                                MediaKind.STREAM -> State.Failed(R.string.dl_stream)
                                null -> {
                                    val items = MediaExtractor.extract(Downloader.fetchPage(input.url), input.url)
                                    if (items.isEmpty()) State.Failed(R.string.dl_nothing) else State.Found(input.url, items)
                                }
                            }
                        }
                        Input.Nothing -> State.Failed(R.string.dl_no_link)
                    }
                } catch (_: Exception) {
                    State.Failed(R.string.dl_error)
                }
            }
        }

        Scaffold(
            containerColor = c.background,
            topBar = {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NeuIconButton(onClose, stringResource(R.string.back), Icons.Filled.Close)
                    Spacer(Modifier.width(16.dp))
                    ScreenTitle(stringResource(R.string.dl_title), Modifier.weight(1f))
                }
            },
        ) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                when (val s = state) {
                    State.Working -> item {
                        NeuCard(Modifier.fillMaxWidth().padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(28.dp), color = c.accentEnd, strokeWidth = 3.dp)
                                Spacer(Modifier.width(16.dp))
                                Text(stringResource(R.string.dl_working), color = c.text)
                            }
                        }
                    }
                    is State.Saved -> item {
                        ResultCard(
                            stringResource(if (s.kind == MediaKind.VIDEO) R.string.dl_saved_video else R.string.dl_saved_image),
                            stringResource(R.string.dl_where),
                            stringResource(R.string.dl_open),
                        ) { openFile(s.uri, s.mime) }
                    }
                    is State.Started -> item {
                        ResultCard(
                            stringResource(R.string.dl_started, s.item.fileName),
                            stringResource(R.string.dl_started_hint),
                            stringResource(R.string.dl_open_downloads),
                        ) { openDownloads() }
                    }
                    is State.Failed -> item {
                        AlertCard(stringResource(R.string.dl_failed_title), stringResource(s.message), null, {}, error = true)
                    }
                    is State.Found -> {
                        val videos = s.items.filter { it.kind != MediaKind.IMAGE }
                        val images = s.items.filter { it.kind == MediaKind.IMAGE && previews[it.url]?.tiny != true }
                        item {
                            Text(
                                stringResource(R.string.dl_found, videos.count { it.kind == MediaKind.VIDEO } + images.size),
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textMuted,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                            )
                        }
                        // Videos: one wide card each.
                        items(videos, key = { it.url }) { media ->
                            MediaCard(media, s.page, wide = true, done = media.url in started, previews = previews, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                                runCatching { DownloadService.enqueue(ctx, media, s.page) }.onSuccess { started.add(media.url) }
                            }
                        }
                        // Images: two per row.
                        items(images.chunked(2), key = { row -> row.first().url }) { row ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                row.forEach { media ->
                                    MediaCard(media, s.page, wide = false, done = media.url in started, previews = previews, modifier = Modifier.weight(1f)) {
                                        runCatching { DownloadService.enqueue(ctx, media, s.page) }.onSuccess { started.add(media.url) }
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                        item {
                            NeuButton(
                                stringResource(R.string.dl_open_downloads), { openDownloads() },
                                Modifier.fillMaxWidth().padding(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ResultCard(title: String, body: String, action: String, onAction: () -> Unit) {
        val c = Cw.colors
        NeuCard(Modifier.fillMaxWidth().padding(20.dp), radius = 32.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(icon = Icons.Filled.Check, size = 44.dp)
                Spacer(Modifier.width(14.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
            GradientButton(action, onAction, Modifier.fillMaxWidth().padding(top = 18.dp))
        }
    }

    private fun openDownloads() {
        startActivity(DownloadsActivity.intent(this))
    }

    private fun openFile(uri: Uri, mime: String?) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { startActivity(i) }.onFailure { openGallery() }
    }

    private fun openGallery() {
        val gallery = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(gallery) }.onFailure { openDownloads() }
    }
}

/** A found file: big preview on top, name, type and size below, Download button. */
@Composable
internal fun MediaCard(
    media: MediaItem,
    page: String,
    wide: Boolean,
    done: Boolean,
    previews: MutableMap<String, Preview>,
    modifier: Modifier,
    onDownload: () -> Unit,
) {
    val c = Cw.colors
    val preview = previews[media.url]
    LaunchedEffect(media.url) {
        if (previews[media.url] == null) previews[media.url] = Thumbnails.load(media, page)
    }
    val host = runCatching { Uri.parse(media.url).host }.getOrNull().orEmpty()
    val size = preview?.bytes?.let { Formatter.formatShortFileSize(LocalContext.current, it) }
    NeuCard(modifier, radius = 28.dp, padding = 10.dp) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else 1f).clip(RoundedCornerShape(20.dp)).background(c.track),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = preview?.bitmap
            when {
                bmp != null -> Image(bmp.asImageBitmap(), media.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                preview == null -> CircularProgressIndicator(Modifier.size(28.dp), color = c.accentEnd, strokeWidth = 3.dp)
                else -> Icon(
                    if (media.kind == MediaKind.IMAGE) painterResource(R.drawable.ic_image) else rememberVectorPainter(Icons.Filled.PlayArrow),
                    null, tint = c.textMuted, modifier = Modifier.size(40.dp),
                )
            }
            if (media.kind != MediaKind.IMAGE && bmp != null) {
                // Play badge so videos are recognisable at a glance.
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text(media.fileName, color = c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when (media.kind) {
                    MediaKind.VIDEO -> listOfNotNull(stringResource(R.string.dl_video), size, if (wide) host else null).joinToString(" · ")
                    MediaKind.IMAGE -> listOfNotNull(stringResource(R.string.dl_image), size).joinToString(" · ")
                    MediaKind.STREAM -> stringResource(R.string.dl_kind_stream)
                },
                color = c.textMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            media.kind == MediaKind.STREAM -> Unit
            done -> Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Check, null, tint = c.allowed)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.dl_downloading), color = c.allowed, style = MaterialTheme.typography.labelLarge)
            }
            else -> GradientButton(stringResource(R.string.dl_download), onDownload, Modifier.fillMaxWidth().padding(4.dp))
        }
    }
}
