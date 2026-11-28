package de.bauphoto.ui.queue

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.bauphoto.container
import de.bauphoto.data.MediaItem
import de.bauphoto.data.MediaStatus
import de.bauphoto.data.MediaType
import de.bauphoto.sync.Work
import de.bauphoto.ui.capture.AssignmentUi
import de.bauphoto.ui.capture.captureViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAP_TO_ASSIGN = " – antippen zum Zuordnen"

fun statusText(m: MediaItem, fileSize: Long): String {
    val pct = if (fileSize > 0 && m.uploadedBytes > 0) (m.uploadedBytes * 100 / fileSize).toInt() else null
    return when (m.status) {
        MediaStatus.WAITING_FOR_SITE -> "Wartet auf Baustelle$TAP_TO_ASSIGN"
        MediaStatus.QUEUED -> (if (pct != null) "In Warteschlange ($pct %)" else "In Warteschlange") +
            (m.error?.let { " – letzter Versuch: $it" } ?: "")
        MediaStatus.UPLOADING -> if (pct != null) "Wird hochgeladen $pct %" else "Wird hochgeladen"
        MediaStatus.FAILED -> "Fehler: ${m.error ?: "unbekannt"}$TAP_TO_ASSIGN"
        MediaStatus.DONE -> "Hochgeladen"
    }
}

@Composable
fun QueueScreen() {
    val ctx = LocalContext.current
    val c = ctx.container
    val vm = captureViewModel()
    val scope = rememberCoroutineScope()
    val queue by c.db.mediaDao().observeQueue().collectAsStateWithLifecycle(emptyList())
    val sites by c.db.siteDao().observeAll().collectAsStateWithLifecycle(emptyList())
    val siteNames = sites.associate { it.id to it.name }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Warteschlange (${queue.size})", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Button(onClick = { scope.launch { Work.enqueueUpload(ctx, c.settings.wifiOnlyVideos.first()) } }) {
                Text("Jetzt hochladen")
            }
        }
        if (queue.isEmpty()) Text("Alles hochgeladen.")
        LazyColumn {
            items(queue, key = { it.id }) { m ->
                val file = File(m.localPath)
                val tappable = m.status == MediaStatus.WAITING_FOR_SITE || m.status == MediaStatus.FAILED
                ListItem(
                    leadingContent = { Thumbnail(m) },
                    headlineContent = { Text(m.remoteName) },
                    supportingContent = {
                        Column {
                            Text(m.siteId?.let { siteNames[it] } ?: "Keine Baustelle")
                            Text(
                                statusText(m, file.length()),
                                color = if (m.status == MediaStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    modifier = if (tappable) Modifier.clickable { vm.onReassign(m.id) } else Modifier,
                )
            }
        }
    }
    AssignmentUi(vm)
}

@Composable
private fun Thumbnail(m: MediaItem) {
    if (m.type == MediaType.VIDEO) { Icon(Icons.Filled.Videocam, contentDescription = "Video"); return }
    val bmp by produceState<Bitmap?>(null, m.localPath) {
        value = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(m.localPath, BitmapFactory.Options().apply { inSampleSize = 16 }) }.getOrNull()
        }
    }
    val b = bmp
    if (b != null) {
        Image(b.asImageBitmap(), contentDescription = "Foto", contentScale = ContentScale.Crop, modifier = Modifier.size(56.dp))
    } else {
        Icon(Icons.Filled.Image, contentDescription = "Foto")
    }
}
