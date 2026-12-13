package de.bauphoto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.bauphoto.ui.capture.CaptureScreen
import de.bauphoto.ui.queue.QueueScreen
import de.bauphoto.ui.settings.SettingsScreen
import de.bauphoto.ui.sites.SiteDetailScreen
import de.bauphoto.ui.sites.SitesScreen
import de.bauphoto.ui.theme.BauPhotoTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

private data class Tab(val route: String, val label: String, val icon: @Composable () -> Painter)

private val tabs = listOf(
    Tab("capture", "Aufnahme") { rememberVectorPainter(Icons.Filled.CameraAlt) },
    Tab("queue", "Uploads") { rememberVectorPainter(Icons.Filled.CloudUpload) },
    Tab("sites", "Baustellen") { painterResource(R.drawable.ic_tab_roadworks) },
    Tab("settings", "Einstellungen") { rememberVectorPainter(Icons.Filled.Settings) },
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Small local read; decides whether setup is needed before showing the camera.
        val configured = runBlocking { container.settings.rootFolder.first() != null }
        // Dark blueprint UI in any system mode: light status/navigation bar icons.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent { BauPhotoTheme { App(start = if (configured) "capture" else "settings") } }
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
                    // the site detail page belongs to the "Baustellen" tab
                    selected = current?.destination?.route == t.route ||
                        (t.route == "sites" && current?.destination?.route == "site/{id}"),
                    onClick = { go(t.route) },
                    icon = { Icon(t.icon(), contentDescription = t.label) },
                    label = { Text(t.label, maxLines = 1) },
                )
            }
        }
    }) { pad ->
        NavHost(nav, startDestination = start, modifier = Modifier.padding(pad)) {
            composable("capture") { CaptureScreen() }
            composable("queue") { QueueScreen() }
            composable("sites") { SitesScreen(onOpen = { nav.navigate("site/$it") }) }
            composable("site/{id}") { entry ->
                SiteDetailScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
            }
            composable("settings") { SettingsScreen(onRootChosen = { go("capture") }) }
        }
    }
}

