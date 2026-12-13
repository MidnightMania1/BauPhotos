package de.bauphoto.ui.capture

import de.bauphoto.data.MAX_SITE_RADIUS_M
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
import de.bauphoto.domain.MAX_NOTE_LENGTH
import de.bauphoto.domain.addNote
import de.bauphoto.domain.sanitizeFileNote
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
fun NoteDialog(ui: CaptureUi.AskNote, onDone: (String) -> Unit) {
    var text by remember(ui.mediaId) { mutableStateOf("") }
    val collapsed = text.trim().replace(Regex("""\s+"""), " ")
    val changed = collapsed.isNotEmpty() && sanitizeFileNote(text) != collapsed

    AlertDialog(
        onDismissRequest = { onDone("") },
        title = { Text("Text zum Dateinamen") },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    label = { Text("z. B. Bewehrung Decke OG") },
                )
                Text("Dateiname: ${addNote(ui.baseName, text)}", style = MaterialTheme.typography.bodySmall)
                if (changed) {
                    Text(
                        """Nicht erlaubte Zeichen ( \ / : * ? " < > | ) werden ersetzt; max. $MAX_NOTE_LENGTH Zeichen.""",
                        color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(text) }) { Text("Übernehmen") } },
        dismissButton = { TextButton(onClick = { onDone("") }) { Text("Ohne Text") } },
    )
}

@Composable
fun NewSiteDialog(
    ui: CaptureUi.NewSite,
    onConfirm: (name: String, radiusM: Int) -> Unit,
    onLater: () -> Unit,
    intro: String? = "Hier ist noch keine Baustelle bekannt.",
) {
    var name by remember(ui.mediaId) { mutableStateOf(ui.suggestedName) }
    var radius by remember(ui.mediaId) { mutableFloatStateOf(ui.radiusM.toFloat()) }
    val overlaps = ui.nearby.filter { (s, d) -> d < radius + s.radiusM }.map { it.first.name }

    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Neue Baustelle anlegen") },
        text = {
            Column {
                intro?.let { Text(it) }
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text("Name / Ordner") },
                )
                Text("Radius: ${radius.roundToInt()} m")
                Slider(value = radius, onValueChange = { radius = (it / 10).roundToInt() * 10f }, valueRange = 50f..MAX_SITE_RADIUS_M.toFloat())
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
