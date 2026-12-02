package com.docuscan.pro.ui.screens

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.docuscan.pro.engine.DocumentDetector
import com.docuscan.pro.engine.QuadCorners
import com.docuscan.pro.engine.ScanFilter
import com.docuscan.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Post-Capture Crop & Flatten Review Screen:
 * Shown IMMEDIATELY after taking a photo, BEFORE processing starts!
 * - Auto-detects 4 document corners cleanly.
 * - Shows a 2.2x circular Zoom Magnifier Loupe while dragging any corner handle.
 * - Lets user pick filter + Auto-Deskew (ON by default) before pressing "Proses & Simpan".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropReviewScreen(
    imagePath: String,
    targetDocumentId: Long?,
    bookMode: Boolean,
    viewModel: MainViewModel,
    onRetake: () -> Unit,
    onSavedAndFinish: (Long) -> Unit,
    onSavedAndScanNext: (Long) -> Unit
) {
    val settings by viewModel.settings.collectAsState()
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var displayBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rotationDegrees by remember { mutableIntStateOf(0) }

    var tl by remember { mutableStateOf(Offset(0.06f, 0.06f)) }
    var tr by remember { mutableStateOf(Offset(0.94f, 0.06f)) }
    var br by remember { mutableStateOf(Offset(0.94f, 0.94f)) }
    var bl by remember { mutableStateOf(Offset(0.06f, 0.94f)) }
    var activeCorner by remember { mutableIntStateOf(-1) }
    var imageBoxSize by remember { mutableStateOf(IntSize.Zero) }

    var selectedFilter by remember(settings.defaultScanFilter) {
        mutableStateOf(
            runCatching { ScanFilter.valueOf(settings.defaultScanFilter) }
                .getOrDefault(ScanFilter.ULTRA_CLEAR)
        )
    }
    var autoDeskew by remember { mutableStateOf(true) }

    fun applyQuad(q: QuadCorners) {
        tl = Offset(q.topLeft.x, q.topLeft.y)
        tr = Offset(q.topRight.x, q.topRight.y)
        br = Offset(q.bottomRight.x, q.bottomRight.y)
        bl = Offset(q.bottomLeft.x, q.bottomLeft.y)
    }

    LaunchedEffect(imagePath) {
        val loaded = withContext(Dispatchers.IO) {
            viewModel.storage.decodeBitmapFromFile(imagePath, 1080)
        }
        baseBitmap = loaded
    }

    // Re-rotate display preview & auto-detect corners whenever baseBitmap or rotation changes
    LaunchedEffect(baseBitmap, rotationDegrees) {
        val src = baseBitmap ?: return@LaunchedEffect
        val rotated = withContext(Dispatchers.Default) {
            if (rotationDegrees % 360 == 0) {
                src
            } else {
                val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
            }
        }
        displayBitmap = rotated
        val detected = withContext(Dispatchers.Default) {
            DocumentDetector.detectDocumentCorners(rotated)
        }
        applyQuad(detected)
    }

    DisposableEffect(Unit) {
        onDispose {
            if (displayBitmap != null && displayBitmap !== baseBitmap) {
                displayBitmap?.recycle()
            }
            baseBitmap?.recycle()
        }
    }

    fun currentQuad(): QuadCorners = QuadCorners(
        topLeft = PointF(tl.x, tl.y),
        topRight = PointF(tr.x, tr.y),
        bottomRight = PointF(br.x, br.y),
        bottomLeft = PointF(bl.x, bl.y),
        confidence = 1f
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (bookMode) "Potong Bentangan Buku" else "Atur Sudut Potong") },
                navigationIcon = {
                    IconButton(onClick = onRetake) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Foto Ulang")
                    }
                },
                actions = {
                    IconButton(onClick = { rotationDegrees = (rotationDegrees + 90) % 360 }) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Putar 90°")
                    }
                    IconButton(
                        onClick = {
                            displayBitmap?.let { bmp ->
                                applyQuad(DocumentDetector.detectDocumentCorners(bmp))
                            }
                        }
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = "Deteksi Otomatis")
                    }
                    IconButton(onClick = { applyQuad(QuadCorners.fullFrame()) }) {
                        Icon(Icons.Default.CropFree, contentDescription = "Penuh")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF0F172A))
        ) {
            // Interactive Crop Canvas with True Aspect Ratio + 2.2x Zoom Loupe
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = displayBitmap
                if (bmp == null) {
                    CircularProgressIndicator(color = Color.White)
                } else {
                    val aspect = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1)).coerceIn(0.4f, 2.5f)
                    Box(
                        modifier = Modifier
                            .aspectRatio(aspect)
                            .onSizeChanged { imageBoxSize = it }
                            .pointerInput(imageBoxSize) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        if (imageBoxSize.width == 0 || imageBoxSize.height == 0) return@detectDragGestures
                                        val pts = listOf(tl, tr, br, bl).map {
                                            Offset(it.x * imageBoxSize.width, it.y * imageBoxSize.height)
                                        }
                                        val nearest = pts.indices.minByOrNull {
                                            hypot(pts[it].x - start.x, pts[it].y - start.y)
                                        } ?: -1
                                        activeCorner = if (nearest >= 0 && hypot(
                                                pts[nearest].x - start.x,
                                                pts[nearest].y - start.y
                                            ) < 150f
                                        ) nearest else -1
                                    },
                                    onDragEnd = { activeCorner = -1 },
                                    onDragCancel = { activeCorner = -1 },
                                    onDrag = { change, drag ->
                                        change.consume()
                                        if (activeCorner < 0 || imageBoxSize.width == 0 || imageBoxSize.height == 0) {
                                            return@detectDragGestures
                                        }
                                        val dx = drag.x / imageBoxSize.width
                                        val dy = drag.y / imageBoxSize.height
                                        fun clamp(o: Offset) = Offset(
                                            (o.x + dx).coerceIn(0.01f, 0.99f),
                                            (o.y + dy).coerceIn(0.01f, 0.99f)
                                        )
                                        when (activeCorner) {
                                            0 -> tl = clamp(tl)
                                            1 -> tr = clamp(tr)
                                            2 -> br = clamp(br)
                                            3 -> bl = clamp(bl)
                                        }
                                    }
                                )
                            }
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Hasil Foto",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val p0 = Offset(tl.x * size.width, tl.y * size.height)
                            val p1 = Offset(tr.x * size.width, tr.y * size.height)
                            val p2 = Offset(br.x * size.width, br.y * size.height)
                            val p3 = Offset(bl.x * size.width, bl.y * size.height)

                            val quadPath = Path().apply {
                                moveTo(p0.x, p0.y)
                                lineTo(p1.x, p1.y)
                                lineTo(p2.x, p2.y)
                                lineTo(p3.x, p3.y)
                                close()
                            }

                            drawPath(quadPath, color = Color(0xFF14B8A6).copy(alpha = 0.14f))
                            drawPath(quadPath, color = Color(0xFF2DD4BF), style = Stroke(width = 5f))

                            // Midpoint guide dots
                            val mids = listOf(
                                Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f),
                                Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f),
                                Offset((p2.x + p3.x) / 2f, (p2.y + p3.y) / 2f),
                                Offset((p3.x + p0.x) / 2f, (p3.y + p0.y) / 2f)
                            )
                            mids.forEach { m ->
                                drawCircle(color = Color(0xFF2DD4BF), radius = 8f, center = m)
                            }

                            // 4 Corner Drag Handles
                            listOf(p0, p1, p2, p3).forEachIndexed { idx, pt ->
                                val isActive = activeCorner == idx
                                drawCircle(
                                    color = if (isActive) Color(0xFFF59E0B) else Color(0xFF0D9488),
                                    radius = if (isActive) 28f else 22f,
                                    center = pt
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = if (isActive) 15f else 11f,
                                    center = pt
                                )
                            }
                        }
                    }

                    // 2.2x Zoom Magnifier Loupe when dragging a corner!
                    if (activeCorner in 0..3) {
                        val activeNorm = listOf(tl, tr, br, bl)[activeCorner]
                        val loupeAlign = if (activeNorm.x < 0.5f) Alignment.TopEnd else Alignment.TopStart
                        CornerMagnifierLoupe(
                            bitmap = bmp,
                            normPoint = activeNorm,
                            modifier = Modifier
                                .align(loupeAlign)
                                .padding(8.dp)
                        )
                    }
                }
            }

            // Bottom Processing Controls
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(top = 10.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FilterChip(
                            selected = autoDeskew,
                            onClick = { autoDeskew = !autoDeskew },
                            leadingIcon = { Icon(Icons.Default.Straighten, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Auto-Luruskan Teks") }
                        )
                        TextButton(onClick = onRetake) {
                            Text("Foto Ulang")
                        }
                    }

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val quickFilters = listOf(
                            ScanFilter.ULTRA_CLEAR,
                            ScanFilter.HD_PRINT,
                            ScanFilter.ERASE_HANDWRITING,
                            ScanFilter.SHADOW_REMOVE,
                            ScanFilter.BW_DOCS,
                            ScanFilter.ORIGINAL
                        )
                        items(quickFilters) { f ->
                            FilterChip(
                                selected = selectedFilter == f,
                                onClick = { selectedFilter = f },
                                label = { Text(f.label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.processCapturedPhoto(
                                    imagePath = imagePath,
                                    corners = currentQuad(),
                                    rotationDegrees = rotationDegrees,
                                    filter = selectedFilter,
                                    autoDeskew = autoDeskew,
                                    targetDocumentId = targetDocumentId,
                                    bookMode = bookMode,
                                    onSaved = onSavedAndScanNext
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Simpan & Foto+")
                        }

                        Button(
                            onClick = {
                                viewModel.processCapturedPhoto(
                                    imagePath = imagePath,
                                    corners = currentQuad(),
                                    rotationDegrees = rotationDegrees,
                                    filter = selectedFilter,
                                    autoDeskew = autoDeskew,
                                    targetDocumentId = targetDocumentId,
                                    bookMode = bookMode,
                                    onSaved = onSavedAndFinish
                                )
                            },
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Proses & Selesai")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CornerMagnifierLoupe(
    bitmap: Bitmap,
    normPoint: Offset,
    modifier: Modifier = Modifier
) {
    val imgBmp = remember(bitmap) { bitmap.asImageBitmap() }
    Box(
        modifier = modifier
            .size(112.dp)
            .clip(CircleShape)
            .background(Color.Black)
            .border(3.dp, Color(0xFF2DD4BF), CircleShape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cropSize = (minOf(bitmap.width, bitmap.height) * 0.22f).roundToInt().coerceAtLeast(80)
            val cx = (normPoint.x * bitmap.width).roundToInt()
            val cy = (normPoint.y * bitmap.height).roundToInt()
            val left = (cx - cropSize / 2).coerceIn(0, (bitmap.width - cropSize).coerceAtLeast(0))
            val top = (cy - cropSize / 2).coerceIn(0, (bitmap.height - cropSize).coerceAtLeast(0))
            val srcW = cropSize.coerceAtMost(bitmap.width - left)
            val srcH = cropSize.coerceAtMost(bitmap.height - top)

            drawImage(
                image = imgBmp,
                srcOffset = IntOffset(left, top),
                srcSize = IntSize(srcW, srcH),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
            )

            // Crosshair right on the exact corner point
            val midX = size.width / 2f
            val midY = size.height / 2f
            drawLine(Color(0xFF14B8A6), Offset(midX - 18f, midY), Offset(midX + 18f, midY), strokeWidth = 3f)
            drawLine(Color(0xFF14B8A6), Offset(midX, midY - 18f), Offset(midX, midY + 18f), strokeWidth = 3f)
            drawCircle(Color(0xFFF59E0B), radius = 4f, center = Offset(midX, midY))
        }
    }
}
