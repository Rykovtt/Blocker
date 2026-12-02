package app.cleanweb.ui

import android.Manifest
import android.app.DownloadManager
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
import androidx.compose.foundation.lazy.itemsIndexed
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
        data class Saved(val kind: MediaKind) : State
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

        LaunchedEffect(permissionOk) {
            if (!permissionOk) {
                askPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return@LaunchedEffect
            }
            state = withContext(Dispatchers.IO) {
                try {
                    when (input) {
                        is Input.Stream -> State.Saved(Downloader.saveShared(ctx, input.uri, input.mime))
                        is Input.Link -> {
                            val type = Downloader.probe(input.url)
                            when (MediaExtractor.kindOf(input.url, type)) {
                                MediaKind.IMAGE, MediaKind.VIDEO -> {
                                    val item = MediaItem(input.url, MediaExtractor.kindOf(input.url, type)!!)
                                    Downloader.enqueue(ctx, item, null, type)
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
                            stringResource(R.string.dl_open_gallery),
                        ) { openGallery() }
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
                        item {
                            Text(
                                stringResource(R.string.dl_found, s.items.count { it.kind != MediaKind.STREAM }),
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textMuted,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                            )
                        }
                        itemsIndexed(s.items, key = { _, it -> it.url }) { i, media ->
                            val first = i == 0
                            val last = i == s.items.lastIndex
                            val shape = RoundedCornerShape(
                                topStart = if (first) 28.dp else 0.dp, topEnd = if (first) 28.dp else 0.dp,
                                bottomStart = if (last) 28.dp else 0.dp, bottomEnd = if (last) 28.dp else 0.dp,
                            )
                            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(shape).background(c.surface)) {
                                if (!first) RowDivider()
                                MediaRow(media, done = media.url in started) {
                                    runCatching { Downloader.enqueue(ctx, media, s.page) }
                                        .onSuccess { started.add(media.url) }
                                }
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
    private fun MediaRow(media: MediaItem, done: Boolean, onDownload: () -> Unit) {
        val c = Cw.colors
        val host = runCatching { Uri.parse(media.url).host }.getOrNull().orEmpty()
        NeuRow(
            media.fileName,
            when (media.kind) {
                MediaKind.VIDEO -> stringResource(R.string.dl_kind_video, host)
                MediaKind.IMAGE -> stringResource(R.string.dl_kind_image, host)
                MediaKind.STREAM -> stringResource(R.string.dl_kind_stream)
            },
            leading = {
                if (media.kind == MediaKind.IMAGE) IconTile(painter = painterResource(R.drawable.ic_image), size = 40.dp, accent = false)
                else IconTile(icon = Icons.Filled.PlayArrow, size = 40.dp, accent = media.kind == MediaKind.VIDEO)
            },
        ) {
            when {
                media.kind == MediaKind.STREAM -> Unit
                done -> Icon(Icons.Filled.Check, null, tint = c.allowed)
                else -> NeuChip(true, stringResource(R.string.dl_download), onDownload)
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
        runCatching { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun openGallery() {
        val gallery = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(gallery) }.onFailure { openDownloads() }
    }
}
