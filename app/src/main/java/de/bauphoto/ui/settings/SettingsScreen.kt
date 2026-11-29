package de.bauphoto.ui.settings

import android.app.Activity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.bauphoto.AppContainer
import de.bauphoto.container
import de.bauphoto.data.RootFolder
import de.bauphoto.graph.RootFolderOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer, private val onRootChosen: () -> Unit) : ViewModel() {
    val account = c.auth.account
    val authError = c.auth.error
    val root: StateFlow<RootFolder?> = c.settings.rootFolder.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val userName: StateFlow<String> = c.settings.userName.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val wifiOnly: StateFlow<Boolean> = c.settings.wifiOnlyVideos.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val askNote: StateFlow<Boolean> = c.settings.askFileNote.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val candidates = MutableStateFlow<List<RootFolderOption>>(emptyList())
    val loading = MutableStateFlow(false)
    val listError = MutableStateFlow<String?>(null)

    init { viewModelScope.launch { c.auth.refresh(); if (c.auth.account.value != null) loadCandidates() } }

    fun signIn(activity: Activity) = viewModelScope.launch {
        c.auth.signIn(activity)
        val acct = c.auth.account.value ?: return@launch
        if (c.settings.userName.first().isBlank()) c.settings.setUserName(acct.displayName)
        loadCandidates()
    }

    fun signOut() = viewModelScope.launch { c.auth.signOut(); candidates.value = emptyList() }

    fun loadCandidates() = viewModelScope.launch {
        loading.value = true; listError.value = null
        try { candidates.value = c.graph.listRootCandidates() } catch (e: Exception) {
            listError.value = "Ordner konnten nicht geladen werden: ${e.message}"
        } finally { loading.value = false }
    }

    fun choose(o: RootFolderOption) = viewModelScope.launch {
        c.settings.setRootFolder(RootFolder(o.driveId, o.itemId, o.name))
        onRootChosen()
    }

    fun setUserName(n: String) = viewModelScope.launch { c.settings.setUserName(n) }
    fun setWifiOnly(b: Boolean) = viewModelScope.launch { c.settings.setWifiOnlyVideos(b) }
    fun setAskNote(b: Boolean) = viewModelScope.launch { c.settings.setAskFileNote(b) }
}

@Composable
fun SettingsScreen(onRootChosen: () -> Unit = {}) {
    val ctx = LocalContext.current
    val vm: SettingsViewModel = viewModel { SettingsViewModel(ctx.container, onRootChosen) }
    val account by vm.account.collectAsStateWithLifecycle()
    val authError by vm.authError.collectAsStateWithLifecycle()
    val root by vm.root.collectAsStateWithLifecycle()
    val userName by vm.userName.collectAsStateWithLifecycle()
    val wifiOnly by vm.wifiOnly.collectAsStateWithLifecycle()
    val askNote by vm.askNote.collectAsStateWithLifecycle()
    val candidates by vm.candidates.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val listError by vm.listError.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Einstellungen", style = MaterialTheme.typography.headlineSmall)

        val acct = account
        if (acct == null) {
            Button(onClick = { (ctx as? Activity)?.let { vm.signIn(it) } }) { Text("Mit Microsoft anmelden") }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Angemeldet: ${acct.username}", Modifier.weight(1f))
                OutlinedButton(onClick = { vm.signOut() }) { Text("Abmelden") }
            }
        }
        authError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        OutlinedTextField(
            value = userName, onValueChange = vm::setUserName, singleLine = true,
            label = { Text("Dein Name (für Dateinamen)") }, modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Videos nur über WLAN hochladen", Modifier.weight(1f))
            Switch(checked = wifiOnly, onCheckedChange = vm::setWifiOnly)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Nach jeder Aufnahme Text für den Dateinamen abfragen", Modifier.weight(1f))
            Switch(checked = askNote, onCheckedChange = vm::setAskNote)
        }

        HorizontalDivider()
        Text("Baustellen-Hauptordner", style = MaterialTheme.typography.titleMedium)
        Text(root?.let { "Aktuell: ${it.name}" } ?: "Noch kein Ordner gewählt")
        if (acct != null) {
            OutlinedButton(onClick = { vm.loadCandidates() }, enabled = !loading) {
                Text(if (loading) "Lädt…" else "Ordnerliste aktualisieren")
            }
        }
        listError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn(Modifier.weight(1f)) {
            items(candidates, key = { it.driveId + it.itemId }) { o ->
                ListItem(
                    headlineContent = { Text(o.name) },
                    supportingContent = { Text(if (o.shared) "Mit mir geteilt" else "Mein OneDrive") },
                    leadingContent = {
                        RadioButton(selected = root?.itemId == o.itemId && root?.driveId == o.driveId, onClick = { vm.choose(o) })
                    },
                    modifier = Modifier.clickable { vm.choose(o) },
                )
            }
        }
        Spacer(Modifier.padding(4.dp))
    }
}
