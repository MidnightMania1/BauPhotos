package de.bauphoto.ui.capture

import kotlin.math.ln
import kotlin.math.abs
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.Icons
import androidx.lifecycle.Observer
import androidx.lifecycle.LiveData
import androidx.camera.core.ZoomState
import androidx.camera.core.CameraState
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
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
    val executor = remember { ContextCompat.getMainExecutor(ctx) }
    // cameraOpen: flash/torch can only be set on an open camera, and the torch is lost whenever the camera reopens.
    var cameraOpen by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf<ZoomState?>(null) }
    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        val zoomObserver = Observer<ZoomState> { zoom = it }
        controller.zoomState.observeForever(zoomObserver)
        val stateObserver = Observer<CameraState> { cameraOpen = it.type == CameraState.Type.OPEN }
        var stateLive: LiveData<CameraState>? = null
        controller.initializationFuture.addListener({
            stateLive = controller.cameraInfo?.cameraState?.also { it.observeForever(stateObserver) }
        }, executor)
        onDispose {
            controller.zoomState.removeObserver(zoomObserver)
            stateLive?.removeObserver(stateObserver)
            controller.unbind()
        }
    }

    var videoMode by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var recordedMs by remember { mutableLongStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }
    val flashName by c.settings.flashMode.collectAsStateWithLifecycle(initialValue = null)
    val flash = FlashSetting.entries.firstOrNull { it.name == flashName } ?: FlashSetting.OFF
    val hasFlash = cameraOpen && controller.cameraInfo?.hasFlashUnit() == true
    LaunchedEffect(flash, videoMode, cameraOpen) {
        if (!cameraOpen) return@LaunchedEffect
        val eff = flash.effective(videoMode)
        controller.imageCaptureFlashMode = when (eff) {
            FlashSetting.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashSetting.ON -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        controller.enableTorch(eff == FlashSetting.TORCH)
    }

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
            if (event is VideoRecordEvent.Status) recordedMs = event.recordingStats.recordedDurationNanos / 1_000_000
            if (event is VideoRecordEvent.Finalize) {
                recordedMs = 0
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

        if (hasFlash) {
            IconButton(
                onClick = {
                    val n = flash.next(videoMode)
                    scope.launch { c.settings.setFlashMode(n.name) }
                    message = n.label
                },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                val icon = when (flash.effective(videoMode)) {
                    FlashSetting.OFF -> Icons.Filled.FlashOff
                    FlashSetting.AUTO -> Icons.Filled.FlashAuto
                    FlashSetting.ON -> Icons.Filled.FlashOn
                    FlashSetting.TORCH -> Icons.Filled.FlashlightOn
                }
                Icon(icon, contentDescription = flash.effective(videoMode).label, tint = Color.White)
            }
        }

        Column(Modifier.align(Alignment.TopCenter).padding(top = 56.dp, start = 16.dp, end = 16.dp)) {
            if (recording != null) Banner("● ${formatDuration(recordedMs)}", container = Color(0xFFC62828), content = Color.White)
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
            zoom?.let { z -> ZoomButtons(z) { controller.setZoomRatio(it) } }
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

/** Zoom stops as round buttons; the one nearest the current zoom is highlighted and shows the exact value. */
@Composable
private fun ZoomButtons(z: ZoomState, onZoom: (Float) -> Unit) {
    val stops = zoomStops(z.minZoomRatio, z.maxZoomRatio)
    if (stops.size < 2) return
    val active = stops.minBy { abs(ln(it / z.zoomRatio)) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
        stops.forEach { stop ->
            val on = stop == active
            Surface(
                onClick = { onZoom(stop) },
                shape = CircleShape,
                color = if (on) Color(0xCC000000) else Color(0x66000000),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        formatZoom(if (on) z.zoomRatio else stop),
                        color = if (on) Color(0xFFFFD54F) else Color.White,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun Banner(
    text: String,
    container: Color = MaterialTheme.colorScheme.inverseSurface,
    content: Color = MaterialTheme.colorScheme.inverseOnSurface,
) {
    Surface(color = container, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(bottom = 6.dp)) {
        Text(text, color = content, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}
