package app.cleanweb.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.WindowManager
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cleanweb.AppGraph
import app.cleanweb.R
import app.cleanweb.download.DownloadRecord
import app.cleanweb.download.MediaKind
import app.cleanweb.download.Vault
import app.cleanweb.security.LockKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows one file from the private folder: zoomable image or video player, with send / save / delete. */
class ViewerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val g = AppGraph.get(this)
        if (g.pins.isSet(LockKind.VAULT)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val id = intent.getLongExtra(EXTRA_ID, -1)
        setContent {
            val settings by g.settings.state.collectAsStateWithLifecycle()
            CleanWebTheme(settings.theme) {
                LockGate(LockKind.VAULT, onCancel = { finish() }) { Viewer(id, onClose = { finish() }) }
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        fun intent(context: Context, id: Long) = Intent(context, ViewerActivity::class.java).putExtra(EXTRA_ID, id)
    }
}

@Composable
private fun Viewer(id: Long, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = Cw.colors
    val store = remember { AppGraph.get(ctx).downloads }
    val scope = rememberCoroutineScope()
    var record by remember { mutableStateOf<DownloadRecord?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(id) { record = withContext(Dispatchers.IO) { store.get(id) } }
    val r = record

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            r == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accentEnd)
            r.kind == MediaKind.VIDEO -> VideoPane(r)
            else -> ImagePane(r)
        }
        // Top bar
        Row(
            Modifier.fillMaxWidth().background(Color(0x66000000)).statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NeuIconButton(onClose, stringResource(R.string.back), Icons.AutoMirrored.Filled.ArrowBack)
            Spacer(Modifier.width(14.dp))
            Text(r?.name.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Actions
        if (r != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x66000000)).navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NeuButton(stringResource(R.string.dl_share), { share(ctx, r) }, Modifier.weight(1f), icon = Icons.Filled.Share, accentIcon = true)
                NeuButton(
                    stringResource(if (saving) R.string.vault_saving else R.string.vault_to_gallery),
                    {
                        if (!saving) {
                            saving = true
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) { runCatching { Vault.saveToGallery(ctx, r) }.isSuccess }
                                saving = false
                                Toast.makeText(ctx, if (ok) R.string.vault_saved_to_gallery else R.string.vault_save_failed, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    Modifier.weight(1f),
                    painter = painterResource(R.drawable.ic_image),
                )
                NeuIconButton({ confirmDelete = true }, stringResource(R.string.action_delete), Icons.Filled.Delete)
            }
        }
    }

    if (confirmDelete && r != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            shape = RoundedCornerShape(32.dp),
            title = { Text(stringResource(R.string.vault_delete_title)) },
            text = { Text(stringResource(R.string.vault_delete_body, r.name)) },
            confirmButton = {
                TextButton(onClick = {
                    r.mediaUri?.let { uri -> runCatching { ctx.contentResolver.delete(uri, null, null) } }
                    store.delete(r.id)
                    confirmDelete = false
                    onClose()
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ImagePane(r: DownloadRecord) {
    val ctx = LocalContext.current
    var bmp by remember(r.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(r.id) {
        bmp = withContext(Dispatchers.IO) {
            val metrics = ctx.resources.displayMetrics
            val target = maxOf(metrics.widthPixels, metrics.heightPixels)
            r.file?.let { Vault.decodeSampled(it, target) } ?: Vault.thumbnail(ctx, r)
        }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        bmp?.let {
            Image(
                it.asImageBitmap(), r.name,
                Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; offset = Offset.Zero }) }
                    .transformable(transform)
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                contentScale = ContentScale.Fit,
            )
        } ?: CircularProgressIndicator(color = Cw.colors.accentEnd)
    }
}

@Composable
private fun VideoPane(r: DownloadRecord) {
    val ctx = LocalContext.current
    val path = r.file?.absolutePath
    val uri = path?.let { android.net.Uri.fromFile(java.io.File(it)) } ?: r.mediaUri
    if (uri == null) {
        Text(stringResource(R.string.vault_missing), color = Color.White, modifier = Modifier.padding(24.dp))
        return
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
        AndroidView(
            factory = {
                VideoView(it).apply {
                    val controller = MediaController(it)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setVideoURI(uri)
                    setOnPreparedListener { mp -> mp.isLooping = false; start() }
                    setOnErrorListener { _, _, _ ->
                        Toast.makeText(ctx, R.string.vault_cannot_play, Toast.LENGTH_LONG).show()
                        true
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 80.dp),
            onRelease = { it.stopPlayback() },
        )
    }
}

private fun share(ctx: Context, r: DownloadRecord) {
    val uri = r.file?.let { Vault.shareUri(ctx, it) } ?: r.mediaUri ?: return
    val i = Intent(Intent.ACTION_SEND).setType(r.mime ?: if (r.kind == MediaKind.VIDEO) "video/*" else "image/*")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
