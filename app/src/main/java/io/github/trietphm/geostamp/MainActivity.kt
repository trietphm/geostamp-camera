package io.github.trietphm.geostamp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The UI is always black, so force light status and navigation bar icons even in light mode.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CameraScreen()
            }
        }
    }
}

private val PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun Context.hasLocationPermission() =
    granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

/** Both preview and capture use 4:3 so the preview frame matches the saved photo. */
private val FOUR_BY_THREE = ResolutionSelector.Builder()
    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
    .build()

@Composable
fun CameraScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }

    // Permissions
    var hasCamera by remember { mutableStateOf(context.granted(Manifest.permission.CAMERA)) }
    var hasLocation by remember { mutableStateOf(context.hasLocationPermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasCamera = context.granted(Manifest.permission.CAMERA)
        hasLocation = context.hasLocationPermission()
    }
    LaunchedEffect(Unit) {
        if (!hasCamera || !hasLocation) permissionLauncher.launch(PERMISSIONS)
    }

    // Clock, ticking on the second.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000L - now % 1_000L)
        }
    }

    // Location and address
    val tracker = remember { LocationTracker(context) }
    var location by remember { mutableStateOf<Location?>(null) }
    var address by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hasLocation) {
        if (!hasLocation) return@LaunchedEffect
        var geocodedAt: Location? = null
        tracker.locations().collect { fix ->
            location = fix
            // Only hit the geocoder again after moving a bit.
            if (geocodedAt?.let { fix.distanceTo(it) > 25f } != false) {
                geocodedAt = fix
                tracker.lookupAddress(fix)?.let { address = it }
            }
        }
    }

    // Note printed on every photo, remembered between launches.
    var note by remember { mutableStateOf(prefs.getString("note", "").orEmpty()) }
    var editingNote by remember { mutableStateOf(false) }

    val info = StampInfo(
        time = now,
        location = location,
        address = address,
        note = note,
        status = when {
            !hasLocation -> "Location permission not granted"
            location == null -> "Locating…"
            else -> null
        },
    )

    // Camera
    var lensFacing by rememberSaveable { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var canFlip by remember { mutableStateOf(false) }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(FOUR_BY_THREE)
            .build()
    }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { cameraExecutor.shutdown() } }

    LaunchedEffect(hasCamera, lensFacing) {
        if (!hasCamera) return@LaunchedEffect
        val provider = context.cameraProvider()
        canFlip = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) &&
            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        val preview = Preview.Builder().setResolutionSelector(FOUR_BY_THREE).build()
        preview.setSurfaceProvider(previewView.surfaceProvider)
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        try {
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
        } catch (e: Exception) {
            Toast.makeText(context, "Camera error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // Activity is locked to portrait, so track physical rotation to save landscape shots upright.
    DisposableEffect(Unit) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                imageCapture.targetRotation = when (orientation) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
            }
        }
        listener.enable()
        onDispose { listener.disable() }
    }

    // Capture
    var busy by remember { mutableStateOf(false) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var lastThumb by remember { mutableStateOf<ImageBitmap?>(null) }

    fun takePhoto() {
        if (busy) return
        busy = true
        val snapshot = info.copy(time = System.currentTimeMillis())
        scope.launch {
            try {
                val (frame, rotation) = PhotoSaver.capture(imageCapture, cameraExecutor)
                val (uri, thumb) = withContext(Dispatchers.Default) {
                    val photo = PhotoSaver.stamp(frame, rotation, snapshot)
                    try {
                        val saved = withContext(Dispatchers.IO) { PhotoSaver.save(context, photo, snapshot) }
                        saved to PhotoSaver.thumbnail(photo)
                    } finally {
                        photo.recycle()
                    }
                }
                lastUri = uri
                lastThumb = thumb.asImageBitmap()
                Toast.makeText(context, "Saved to Pictures/GeoStamp", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Could not save photo: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    // UI
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .systemBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("GeoStamp", color = Color.White, fontSize = 18.sp)
            TextButton(onClick = { editingNote = true }) {
                Text(if (note.isBlank()) "Add note" else "Edit note")
            }
        }

        if (!hasCamera) {
            PermissionMessage(
                onRequest = { permissionLauncher.launch(PERMISSIONS) },
                onOpenSettings = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    )
                },
            )
            return@Column
        }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
        ) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

            // Same renderer as the saved photo, scaled to the preview width.
            val widthPx = constraints.maxWidth
            val stamp = remember(info, widthPx) { StampRenderer.render(info, widthPx).asImageBitmap() }
            val margin = StampRenderer.margin(widthPx).toInt()
            Image(
                bitmap = stamp,
                contentDescription = "Photo stamp",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(margin, -margin) }
                    .clickable { editingNote = true },
            )
        }

        Spacer(Modifier.weight(1f))

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Last photo, tap to open it in the gallery.
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.DarkGray)
                    .clickable(enabled = lastUri != null) {
                        lastUri?.let { uri ->
                            val view = Intent(Intent.ACTION_VIEW)
                                .setDataAndType(uri, "image/jpeg")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            try {
                                context.startActivity(view)
                            } catch (e: Exception) {
                                Toast.makeText(context, "No app to open photos", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
            ) {
                lastThumb?.let {
                    Image(it, contentDescription = "Last photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }

            // Shutter
            Box(
                Modifier
                    .size(78.dp)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(if (busy) Color.Gray else Color.White)
                    .clickable(enabled = !busy) { takePhoto() }
                    .semantics { contentDescription = "Take photo" }
            )

            // Flip camera
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.DarkGray)
                    .semantics { contentDescription = "Switch camera" }
                    .clickable(enabled = canFlip && !busy) {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("Flip", color = if (canFlip) Color.White else Color.Gray, fontSize = 13.sp)
            }
        }
    }

    if (editingNote) {
        var draft by remember { mutableStateOf(note) }
        AlertDialog(
            onDismissRequest = { editingNote = false },
            title = { Text("Note on photos") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("e.g. Site A, daily inspection") },
                    maxLines = 3,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    note = draft.trim()
                    prefs.edit { putString("note", note) }
                    editingNote = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingNote = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PermissionMessage(onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Camera access is needed to take photos.", color = Color.White)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRequest) { Text("Grant permission") }
        TextButton(onClick = onOpenSettings) { Text("Open app settings") }
    }
}

private suspend fun Context.cameraProvider(): ProcessCameraProvider = suspendCancellableCoroutine { cont ->
    val future = ProcessCameraProvider.getInstance(this)
    future.addListener({
        try {
            cont.resume(future.get())
        } catch (e: Exception) {
            cont.resumeWithException(e)
        }
    }, ContextCompat.getMainExecutor(this))
}
