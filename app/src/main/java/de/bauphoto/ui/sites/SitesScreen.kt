package de.bauphoto.ui.sites

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.bauphoto.container
import de.bauphoto.data.Site
import de.bauphoto.graph.RemoteFile
import de.bauphoto.sync.Work
import de.bauphoto.ui.capture.MAX_RADIUS_M
import de.bauphoto.ui.capture.NewSiteDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.systemDefault())
private fun date(millis: Long) = DATE.format(Instant.ofEpochMilli(millis))

@Composable
fun sitesViewModel(): SitesViewModel {
    val app = LocalContext.current.applicationContext
    return viewModel {
        val c = app.container
        SitesViewModel(
            repo = c.siteRepo, siteDao = c.db.siteDao(), media = c.db.mediaDao(), mediaDir = c.mediaDir,
            viewDir = File(app.cacheDir, "view"),
            locate = { c.location.currentFix(timeoutMs = 30_000) }, address = c.address, // user waits actively here
            userName = { c.settings.userName.first() },
            enqueueUpload = { Work.enqueueUpload(app, c.settings.wifiOnlyVideos.first()) },
            enqueueSync = { Work.enqueueSync(app) },
            sortFlow = c.settings.siteSort.map { name -> SiteSort.entries.firstOrNull { it.name == name } ?: SiteSort.NAME_ASC },
            saveSort = { c.settings.setSiteSort(it.name) },
            locationEnabled = { c.location.isEnabled() },
        )
    }
}

/** Shows [SitesViewModel.message] once as a snackbar. */
@Composable
private fun MessageSnackbar(vm: SitesViewModel, host: SnackbarHostState) {
    // Collect instead of keying on the value: clearing the message must not cancel the snackbar that shows it.
    LaunchedEffect(vm) {
        vm.message.filterNotNull().collect { m ->
            vm.message.value = null
            host.showSnackbar(m)
        }
    }
}

@Composable
fun SitesScreen(onOpen: (String) -> Unit) {
    val vm = sitesViewModel()
    val sites by vm.sites.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val newSite by vm.newSite.collectAsStateWithLifecycle()
    val locating by vm.locating.collectAsStateWithLifecycle()
    val host = remember { SnackbarHostState() }
    MessageSnackbar(vm, host)
    var sortOpen by remember { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(host) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { vm.newSiteHere() },
                icon = {
                    if (locating) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.AddLocationAlt, contentDescription = null)
                },
                text = { Text(if (locating) "Standort wird ermittelt …" else "Neue Baustelle hier") },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Baustellen (${sites.size})", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Aktualisieren") }
            }
            OutlinedTextField(
                value = query, onValueChange = { vm.query.value = it }, singleLine = true,
                placeholder = { Text("Baustelle suchen") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Clear, contentDescription = "Suche leeren") }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Box {
                TextButton(onClick = { sortOpen = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null)
                    Text("  ${sort.label}")
                }
                DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                    SiteSort.entries.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s.label) },
                            leadingIcon = { if (s == sort) Icon(Icons.Filled.Check, contentDescription = "ausgewählt") },
                            onClick = { vm.setSort(s); sortOpen = false },
                        )
                    }
                }
            }
            if (sites.isEmpty()) {
                Text(if (query.isBlank()) "Noch keine Baustellen." else "Keine Baustelle gefunden.", modifier = Modifier.padding(top = 16.dp))
            }
            LazyColumn(Modifier.weight(1f)) {
                items(sites, key = { it.id }) { s ->
                    SiteRow(s, onClick = { onOpen(s.id) })
                    HorizontalDivider()
                }
            }
        }
    }

    newSite?.let { ns ->
        NewSiteDialog(ns, onConfirm = { n, r -> vm.confirmNewSite(n, r) }, onLater = vm::cancelNewSite)
    }
}

@Composable
private fun SiteRow(s: Site, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(s.name) },
        supportingContent = {
            Column {
                s.address?.takeIf { it != s.name }?.let { Text(it) }
                Text("Radius ${s.radiusM} m · angelegt von ${s.createdBy} am ${date(s.createdAt)}")
                Text("Zuletzt benutzt: ${date(s.lastUsed)}")
            }
        },
        trailingContent = { if (s.pendingCreate) AssistChip(onClick = onClick, label = { Text("noch nicht hochgeladen") }) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
fun SiteDetailScreen(siteId: String, onBack: () -> Unit) {
    val vm = sitesViewModel()
    val ctx = LocalContext.current
    val site by remember(siteId) { ctx.container.db.siteDao().observeAll().map { all -> all.firstOrNull { it.id == siteId } } }
        .collectAsState(initial = null)
    val files by vm.files.collectAsStateWithLifecycle()
    val locating by vm.locating.collectAsStateWithLifecycle()
    val host = remember { SnackbarHostState() }
    MessageSnackbar(vm, host)
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(siteId, site?.folderItemId) { vm.loadFiles(siteId) }
    val opening by vm.opening.collectAsStateWithLifecycle()
    LaunchedEffect(vm) {
        vm.toOpen.filterNotNull().collect { o ->
            vm.toOpen.value = null
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", o.file)
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, o.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try { ctx.startActivity(view) } catch (_: ActivityNotFoundException) { vm.message.value = "Keine App zum Anzeigen gefunden" }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) {
            val resolver = ctx.contentResolver
            vm.importMedia(siteId, uris.map { uri -> (resolver.getType(uri) ?: "image/jpeg") to { resolver.openInputStream(uri)!! } })
        }
    }

    val s = site ?: run { Text("Baustelle nicht gefunden.", Modifier.padding(16.dp)); return }
    Scaffold(contentWindowInsets = WindowInsets(0), snackbarHost = { SnackbarHost(host) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück") }
                Text(s.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            s.address?.let { Text(it) }
            Text("Radius ${s.radiusM} m · angelegt von ${s.createdBy} am ${date(s.createdAt)} · zuletzt benutzt ${date(s.lastUsed)}")
            if (s.pendingCreate) Text("Noch nicht in OneDrive – wird beim nächsten Upload angelegt.", color = MaterialTheme.colorScheme.tertiary)
            if (locating) Text("Standort wird ermittelt …", color = MaterialTheme.colorScheme.tertiary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { editing = true }) {
                    Icon(Icons.Filled.Edit, contentDescription = null); Text("  Bearbeiten")
                }
                OutlinedButton(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null); Text("  Bilder hochladen")
                }
            }
            HorizontalDivider()
            when (val f = files) {
                FilesState.Loading -> Text("Lade Fotos …")
                is FilesState.Error -> Text(f.message, color = MaterialTheme.colorScheme.error)
                is FilesState.Loaded -> if (f.files.isEmpty()) {
                    Text("Noch keine Fotos in OneDrive.")
                } else {
                    Text("${f.files.size} Dateien in OneDrive")
                    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(f.files, key = { it.id }) { file ->
                            Thumb(vm, s, file, loading = opening == file.id) { vm.openFile(s, file) }
                        }
                    }
                }
            }
        }
    }

    if (editing) {
        EditSiteDialog(s, onDismiss = { editing = false }) { name, radius, here ->
            editing = false
            vm.editSite(s.id, name, radius, here)
        }
    }
}

@Composable
private fun Thumb(vm: SitesViewModel, site: Site, file: RemoteFile, loading: Boolean, onClick: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, file.id) {
        value = vm.thumbnail(site, file)?.let { bytes -> withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) } }
    }
    Box(
        Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let { Image(it.asImageBitmap(), contentDescription = file.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            ?: Icon(if (file.isVideo) Icons.Filled.Videocam else Icons.Filled.Image, contentDescription = file.name)
        if (file.isVideo && bmp != null) Icon(Icons.Filled.Videocam, contentDescription = "Video", modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp))
        if (loading) CircularProgressIndicator()
    }
}

@Composable
private fun EditSiteDialog(site: Site, onDismiss: () -> Unit, onSave: (String, Int, Boolean) -> Unit) {
    var name by remember { mutableStateOf(site.name) }
    var radius by remember { mutableFloatStateOf(site.radiusM.toFloat()) }
    var here by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Baustelle bearbeiten") },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Name / Ordner") })
                Text("Radius: ${radius.roundToInt()} m")
                Slider(value = radius, onValueChange = { radius = (it / 10).roundToInt() * 10f }, valueRange = 50f..MAX_RADIUS_M.toFloat())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Standort auf aktuelle Position setzen", Modifier.weight(1f))
                    Switch(checked = here, onCheckedChange = { here = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, radius.roundToInt(), here) }, enabled = name.isNotBlank()) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
