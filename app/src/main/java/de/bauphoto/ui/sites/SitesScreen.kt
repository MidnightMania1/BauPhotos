package de.bauphoto.ui.sites

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.Sort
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.bauphoto.container
import de.bauphoto.data.Site
import de.bauphoto.sync.Work
import de.bauphoto.ui.capture.NewSiteDialog
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneId.systemDefault())
internal fun date(millis: Long) = DATE.format(Instant.ofEpochMilli(millis))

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
internal fun MessageSnackbar(vm: SitesViewModel, host: SnackbarHostState) {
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
