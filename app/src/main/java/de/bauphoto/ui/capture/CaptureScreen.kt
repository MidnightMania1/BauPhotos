package de.bauphoto.ui.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.bauphoto.container
import de.bauphoto.data.MediaType
import de.bauphoto.location.Fix
import de.bauphoto.sync.Work
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

private val PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.RECORD_AUDIO,
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

private fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

/** Shared factory so the queue screen can reuse the same assignment flow. */
@Composable
fun captureViewModel(): CaptureViewModel {
    val app = LocalContext.current.applicationContext
    return viewModel {
        val c = app.container
        CaptureViewModel(
            repo = c.siteRepo,
            media = c.db.mediaDao(),
            address = c.address,
            locate = { c.location.currentFix() },
            userName = { c.settings.userName.first() },
            enqueueUpload = { Work.enqueueUpload(app, c.settings.wifiOnlyVideos.first()) },
            askNote = { c.settings.askFileNote.first() },
        )
    }
}

/** Shows the dialog / banner for the current assignment state. */
@Composable
fun AssignmentUi(vm: CaptureViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    when (val s = ui) {
        is CaptureUi.ChooseSite -> SiteChoiceDialog(
            s, onChoose = { vm.onSiteChosen(s.mediaId, it) }, onNewSite = { vm.onNewSiteRequested(s.mediaId) }, onLater = vm::onDismiss,
        )
        is CaptureUi.AskNote -> NoteDialog(s, onDone = { vm.onNoteEntered(s.mediaId, it) })
        is CaptureUi.NewSite -> NewSiteDialog(s, onConfirm = { n, r -> vm.onNewSiteConfirmed(s.mediaId, n, r) }, onLater = vm::onDismiss)
        else -> Unit
    }
}

@Composable
fun CaptureScreen() {
    val ctx = LocalContext.current
    val c = ctx.container
    val vm = captureViewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var cameraOk by remember { mutableStateOf(ctx.granted(Manifest.permission.CAMERA)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        cameraOk = ctx.granted(Manifest.permission.CAMERA)
    }
    LaunchedEffect(Unit) {
        if (PERMISSIONS.any { !ctx.granted(it) }) launcher.launch(PERMISSIONS)
        Work.enqueueSync(ctx)
    }

    if (!cameraOk) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Die App braucht Zugriff auf Kamera und Standort.")
            Button(onClick = { launcher.launch(PERMISSIONS) }) { Text("Berechtigungen erteilen") }
        }
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(ctx).apply { setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.VIDEO_CAPTURE) }
    }
    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind() }
    }

    var videoMode by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val executor = remember { ContextCompat.getMainExecutor(ctx) }

    fun newFile(ext: String) = File(c.mediaDir, "${System.currentTimeMillis()}.$ext")
    // Locate as soon as the shutter is pressed (fix matches the capture spot). Runs in the ViewModel scope so a
    // tab switch or rotation while CameraX is still writing can't drop the capture.
    fun startFix(): Deferred<Fix?> = vm.startLocating()

    fun takePhoto() {
        val file = newFile("jpg")
        val fix = startFix()
        controller.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(), executor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    vm.onCaptured(file, MediaType.PHOTO, fix)
                }
                override fun onError(e: ImageCaptureException) { message = "Foto fehlgeschlagen: ${e.message}" }
            },
        )
    }

    fun toggleVideo() {
        recording?.let { it.stop(); recording = null; return }
        val file = newFile("mp4")
        val fix = startFix()
        val audio = if (ctx.granted(Manifest.permission.RECORD_AUDIO)) AudioConfig.create(true) else AudioConfig.AUDIO_DISABLED
        @Suppress("MissingPermission")
        recording = controller.startRecording(FileOutputOptions.Builder(file).build(), audio, executor) { event ->
            if (event is VideoRecordEvent.Finalize) {
                if (event.hasError() && !file.exists()) {
                    message = "Video fehlgeschlagen"
                } else {
                    vm.onCaptured(file, MediaType.VIDEO, fix)
                }
            }
        }
    }

    LaunchedEffect(ui) {
        if (ui is CaptureUi.Assigned) { delay(3_000); vm.onDismiss() }
    }
    LaunchedEffect(message) { if (message != null) { delay(4_000); message = null } }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { PreviewView(it).apply { this.controller = controller } }, modifier = Modifier.fillMaxSize())

        IconButton(onClick = { Work.enqueueSync(ctx); message = "Baustellen werden aktualisiert…" }, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            Icon(Icons.Filled.Refresh, contentDescription = "Baustellen aktualisieren", tint = Color.White)
        }

        Column(Modifier.align(Alignment.TopCenter).padding(top = 56.dp, start = 16.dp, end = 16.dp)) {
            (ui as? CaptureUi.Assigned)?.let { a ->
                Banner("Gespeichert in: ${a.siteName}")
                if (a.lowAccuracy) Banner("GPS ungenau (> 50 m) – Zuordnung bitte prüfen")
            }
            message?.let { Banner(it) }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x66000000)).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !videoMode, onClick = { if (recording == null) videoMode = false }, label = { Text("Foto") })
                FilterChip(selected = videoMode, onClick = { if (recording == null) videoMode = true }, label = { Text("Video") })
            }
            FilledIconButton(
                onClick = { if (videoMode) toggleVideo() else takePhoto() },
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = if (recording != null) Color.Red else Color.White),
                modifier = Modifier.padding(top = 12.dp).size(72.dp),
            ) {
                Text(if (recording != null) "Stop" else "", color = Color.White)
            }
        }
    }

    AssignmentUi(vm)
}

@Composable
private fun Banner(text: String) {
    Surface(color = MaterialTheme.colorScheme.inverseSurface, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(bottom = 6.dp)) {
        Text(text, color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}
