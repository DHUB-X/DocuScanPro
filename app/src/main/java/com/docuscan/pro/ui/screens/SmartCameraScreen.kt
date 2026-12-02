package com.docuscan.pro.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.PointF
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.docuscan.pro.engine.DocumentDetector
import com.docuscan.pro.engine.QuadCorners
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.hypot

/**
 * Custom CameraX Document Scanner:
 * - MANUAL SHUTTER BY DEFAULT: never captures or processes prematurely before you tap the shutter!
 * - Real-time lightweight (~3.5 FPS) document edge outline overlay.
 * - Optional Auto-Capture toggle (OFF by default, requires 1.2s rock-steady lock when turned ON).
 * - Tap-to-focus, Flash toggle (Off/Auto/On), and Gallery picker.
 */
@Composable
fun SmartCameraScreen(
    modeLabel: String = "Pindai Dokumen",
    onBack: () -> Unit,
    onCapturedFile: (String) -> Unit,
    onPickGallery: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var autoCaptureEnabled by remember { mutableStateOf(false) } // Default: MANUAL!
    var isCapturing by remember { mutableStateOf(false) }
    var liveQuad by remember { mutableStateOf<QuadCorners?>(null) }
    var steadyFrames by remember { mutableIntStateOf(0) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permLauncher.launch(Manifest.permission.CAMERA)
    }

    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val lastAnalyzedTs = remember { AtomicLong(0L) }
    DisposableEffect(Unit) {
        onDispose { analyzerExecutor.shutdown() }
    }

    fun takePhotoNow() {
        val capture = imageCaptureRef ?: return
        if (isCapturing) return
        isCapturing = true
        capture.flashMode = flashMode
        val outFile = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
        capture.takePicture(
            opts,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    isCapturing = false
                    onCapturedFile(outFile.absolutePath)
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing = false
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!hasPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Izin kamera diperlukan untuk memindai dokumen", color = Color.White)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Izinkan Kamera")
                }
            }
        } else {
            // CameraX Preview
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(cameraRef, previewViewRef) {
                        detectTapGestures { offset ->
                            val pv = previewViewRef ?: return@detectTapGestures
                            val cam = cameraRef ?: return@detectTapGestures
                            val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(point).build()
                            cam.cameraControl.startFocusAndMetering(action)
                        }
                    },
                factory = { ctx ->
                    val pv = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    previewViewRef = pv
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                        val provider = future.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = pv.surfaceProvider
                        }
                        val capture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .setFlashMode(flashMode)
                            .build()
                        imageCaptureRef = capture

                        val analysis = ImageAnalysis.Builder()
                            .setTargetResolution(Size(640, 480))
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()

                        analysis.setAnalyzer(analyzerExecutor) { proxy ->
                            val now = System.currentTimeMillis()
                            if (now - lastAnalyzedTs.get() >= 280L && !isCapturing) {
                                lastAnalyzedTs.set(now)
                                runCatching {
                                    val bmp = proxy.toBitmap()
                                    val rawQuad = DocumentDetector.detectDocumentCorners(bmp)
                                    bmp.recycle()
                                    val rotatedQuad = rotateQuadNorm(rawQuad, proxy.imageInfo.rotationDegrees)
                                    ContextCompat.getMainExecutor(ctx).execute {
                                        if (rotatedQuad.confidence >= 0.45f) {
                                            val prev = liveQuad
                                            val smoothed = if (prev != null) {
                                                smoothQuad(prev, rotatedQuad, 0.38f)
                                            } else {
                                                rotatedQuad
                                            }
                                            liveQuad = smoothed

                                            // Only auto-snap if user explicitly enabled Auto mode AND frame is steady
                                            if (autoCaptureEnabled && prev != null && quadDelta(prev, rotatedQuad) < 0.025f) {
                                                steadyFrames++
                                                if (steadyFrames >= 4) {
                                                    steadyFrames = 0
                                                    takePhotoNow()
                                                }
                                            } else {
                                                steadyFrames = 0
                                            }
                                        } else {
                                            liveQuad = null
                                            steadyFrames = 0
                                        }
                                    }
                                }
                            }
                            proxy.close()
                        }

                        runCatching {
                            provider.unbindAll()
                            cameraRef = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                capture,
                                analysis
                            )
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    pv
                }
            )

            // Live Detected Document Quadrilateral Overlay
            liveQuad?.let { q ->
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val p0 = Offset(q.topLeft.x * size.width, q.topLeft.y * size.height)
                    val p1 = Offset(q.topRight.x * size.width, q.topRight.y * size.height)
                    val p2 = Offset(q.bottomRight.x * size.width, q.bottomRight.y * size.height)
                    val p3 = Offset(q.bottomLeft.x * size.width, q.bottomLeft.y * size.height)
                    val path = Path().apply {
                        moveTo(p0.x, p0.y)
                        lineTo(p1.x, p1.y)
                        lineTo(p2.x, p2.y)
                        lineTo(p3.x, p3.y)
                        close()
                    }
                    drawPath(path, Color(0xFF14B8A6).copy(alpha = 0.14f))
                    drawPath(path, Color(0xFF2DD4BF), style = Stroke(width = 5f))
                }
            }

            // Top Controls Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = Color.White)
                }

                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        text = modeLabel,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Auto vs Manual Toggle (Default: Manual!)
                    Surface(
                        color = if (autoCaptureEnabled) Color(0xFF0D9488) else Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                autoCaptureEnabled = !autoCaptureEnabled
                                steadyFrames = 0
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.AutoMode, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (autoCaptureEnabled) "Auto" else "Manual",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    // Flash Toggle
                    IconButton(
                        onClick = {
                            flashMode = when (flashMode) {
                                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                else -> ImageCapture.FLASH_MODE_OFF
                            }
                            imageCaptureRef?.flashMode = flashMode
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                    ) {
                        Icon(
                            imageVector = when (flashMode) {
                                ImageCapture.FLASH_MODE_ON -> Icons.Default.FlashOn
                                ImageCapture.FLASH_MODE_AUTO -> Icons.Default.FlashAuto
                                else -> Icons.Default.FlashOff
                            },
                            contentDescription = "Flash",
                            tint = if (flashMode == ImageCapture.FLASH_MODE_ON) Color(0xFFFACC15) else Color.White
                        )
                    }
                }
            }

            // Bottom Shutter Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (liveQuad != null) {
                        "Dokumen terdeteksi • Tekan tombol untuk memotret"
                    } else {
                        "Arahkan ke dokumen (ketuk layar untuk fokus)"
                    },
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.labelMedium
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    // Gallery Button
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onPickGallery)
                            .padding(8.dp)
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = "Galeri", tint = Color.White, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(4.dp))
                        Text("Galeri", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    }

                    // Big Shutter Button
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .border(4.dp, Color.White, CircleShape)
                            .padding(6.dp)
                            .clip(CircleShape)
                            .background(if (isCapturing) Color.Gray else Color(0xFF14B8A6))
                            .clickable(enabled = !isCapturing) { takePhotoNow() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isCapturing) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        }
                    }

                    // Spacer for symmetric alignment
                    Spacer(Modifier.size(56.dp))
                }
            }
        }
    }
}

private fun rotatePointNorm(p: PointF, deg: Int): PointF = when ((deg + 360) % 360) {
    90 -> PointF(1f - p.y, p.x)
    180 -> PointF(1f - p.x, 1f - p.y)
    270 -> PointF(p.y, 1f - p.x)
    else -> PointF(p.x, p.y)
}

private fun rotateQuadNorm(q: QuadCorners, deg: Int): QuadCorners {
    if (deg % 360 == 0) return q
    val pts = q.asList().map { rotatePointNorm(it, deg) }
    // Re-order into canonical TL, TR, BR, BL after rotation
    val tl = pts.minBy { it.x + it.y }
    val br = pts.maxBy { it.x + it.y }
    val tr = pts.maxBy { it.x - it.y }
    val bl = pts.minBy { it.x - it.y }
    return QuadCorners(tl, tr, br, bl, q.confidence)
}

private fun smoothQuad(prev: QuadCorners, next: QuadCorners, alpha: Float): QuadCorners {
    fun lerp(a: PointF, b: PointF) = PointF(
        a.x + (b.x - a.x) * alpha,
        a.y + (b.y - a.y) * alpha
    )
    return QuadCorners(
        topLeft = lerp(prev.topLeft, next.topLeft),
        topRight = lerp(prev.topRight, next.topRight),
        bottomRight = lerp(prev.bottomRight, next.bottomRight),
        bottomLeft = lerp(prev.bottomLeft, next.bottomLeft),
        confidence = next.confidence
    )
}

private fun quadDelta(a: QuadCorners, b: QuadCorners): Float {
    return (hypot(a.topLeft.x - b.topLeft.x, a.topLeft.y - b.topLeft.y) +
        hypot(a.topRight.x - b.topRight.x, a.topRight.y - b.topRight.y) +
        hypot(a.bottomRight.x - b.bottomRight.x, a.bottomRight.y - b.bottomRight.y) +
        hypot(a.bottomLeft.x - b.bottomLeft.x, a.bottomLeft.y - b.bottomLeft.y)) / 4f
}
