package de.bauphoto.ui.capture

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

fun formatDistance(m: Double?): String = when {
    m == null -> ""
    m < 1000 -> "${m.roundToInt()} m"
    else -> String.format(Locale.GERMANY, "%.1f km", m / 1000)
}

@Composable
fun SiteChoiceDialog(
    ui: CaptureUi.ChooseSite,
    onChoose: (String) -> Unit,
    onNewSite: () -> Unit,
    onLater: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text(if (ui.noGps) "Kein GPS – Baustelle wählen" else "Welche Baustelle?") },
        text = {
            Column {
                if (!ui.noGps) Text("Mehrere Baustellen sind in der Nähe.")
                ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (ui.options.isEmpty()) Text("Noch keine Baustellen vorhanden.")
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(ui.options, key = { it.first.siteId }) { (site, d) ->
                        ListItem(
                            headlineContent = { Text(site.name) },
                            supportingContent = { if (d != null) Text(formatDistance(d)) },
                            modifier = Modifier.clickable { onChoose(site.siteId) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onNewSite) { Text("Neue Baustelle") } },
        dismissButton = { TextButton(onClick = onLater) { Text("Später") } },
    )
}

@Composable
fun NewSiteDialog(
    ui: CaptureUi.NewSite,
    onConfirm: (name: String, radiusM: Int) -> Unit,
    onLater: () -> Unit,
) {
    var name by remember(ui.mediaId) { mutableStateOf(ui.suggestedName) }
    var radius by remember(ui.mediaId) { mutableFloatStateOf(ui.radiusM.toFloat()) }
    val overlaps = ui.nearby.filter { (s, d) -> d < radius + s.radiusM }.map { it.first.name }

    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Neue Baustelle anlegen") },
        text = {
            Column {
                Text("Hier ist noch keine Baustelle bekannt.")
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("Name / Ordner") },
                )
                Text("Radius: ${radius.roundToInt()} m")
                Slider(value = radius, onValueChange = { radius = (it / 10).roundToInt() * 10f }, valueRange = 50f..MAX_RADIUS_M.toFloat())
                if (overlaps.isNotEmpty()) {
                    Text("Überschneidet sich mit: ${overlaps.joinToString()}", color = MaterialTheme.colorScheme.tertiary)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name, radius.roundToInt()) }, enabled = name.isNotBlank()) { Text("Anlegen") }
        },
        dismissButton = { TextButton(onClick = onLater) { Text("Später") } },
    )
}
