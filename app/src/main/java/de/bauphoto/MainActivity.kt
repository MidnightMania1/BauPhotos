package de.bauphoto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.bauphoto.ui.capture.CaptureScreen
import de.bauphoto.ui.settings.SettingsScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("capture", "Aufnahme", Icons.Filled.CameraAlt),
    Tab("queue", "Warteschlange", Icons.Filled.CloudUpload),
    Tab("settings", "Einstellungen", Icons.Filled.Settings),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Small local read; decides whether setup is needed before showing the camera.
        val configured = runBlocking { container.settings.rootFolder.first() != null }
        setContent { MaterialTheme { App(start = if (configured) "capture" else "settings") } }
    }
}

@Composable
private fun App(start: String) {
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    fun go(route: String) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    Scaffold(bottomBar = {
        NavigationBar {
            tabs.forEach { t ->
                NavigationBarItem(
                    selected = current?.destination?.route == t.route,
                    onClick = { go(t.route) },
                    icon = { Icon(t.icon, contentDescription = t.label) },
                    label = { Text(t.label) },
                )
            }
        }
    }) { pad ->
        NavHost(nav, startDestination = start, modifier = Modifier.padding(pad)) {
            composable("capture") { CaptureScreen() }
            composable("queue") { Placeholder("Warteschlange folgt") }
            composable("settings") { SettingsScreen(onRootChosen = { go("capture") }) }
        }
    }
}

@Composable
private fun Placeholder(text: String) = Box(Modifier.fillMaxSize()) { Text(text) }
