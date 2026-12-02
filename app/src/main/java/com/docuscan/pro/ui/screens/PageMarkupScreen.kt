package com.docuscan.pro.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.RectF as AndroidRectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Approval
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.docuscan.pro.data.db.PageEntity
import com.docuscan.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class MarkupTool(val label: String) {
    ERASER("Hapus Noda"),
    REDACT("Sensor Privasi"),
    HIGHLIGHT("Stabilo"),
    STAMP("Stempel")
}

private data class MarkupStroke(
    val normPoints: List<Offset>, // normalized [0..1]
    val color: Color,
    val widthNorm: Float
)

private data class MarkupStamp(
    val text: String,
    val xNorm: Float,
    val yNorm: Float,
    val color: Color
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageMarkupScreen(
    pageId: Long,
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    var page by remember { mutableStateOf<PageEntity?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var activeTool by remember { mutableStateOf(MarkupTool.ERASER) }
    var brushSizeNorm by remember { mutableFloatStateOf(0.045f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    val todayStamp = remember {
        SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
    }
    val stampPresets = remember(todayStamp) {
        listOf("LUNAS", "ASLI", "COPY", "RAHASIA", "DISETUJUI", todayStamp)
    }
    var selectedStampText by remember { mutableStateOf("LUNAS") }

    val strokes = remember { mutableStateListOf<MarkupStroke>() }
    val stamps = remember { mutableStateListOf<MarkupStamp>() }
    var activeStrokePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }

    LaunchedEffect(pageId) {
        val loaded = viewModel.repo.getPageById(pageId)
        page = loaded
        if (loaded != null) {
            previewBitmap = withContext(Dispatchers.IO) {
                viewModel.storage.decodeBitmapFromFile(loaded.processedImagePath, 900)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { previewBitmap?.recycle() }
    }

    fun currentStrokeColor(): Color = when (activeTool) {
        MarkupTool.ERASER -> Color.White
        MarkupTool.REDACT -> Color(0xFF0F172A)
        MarkupTool.HIGHLIGHT -> Color(0x66FACC15)
        MarkupTool.STAMP -> Color(0xFFDC2626)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Anotasi & Hapus Noda") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    IconButton(
                        enabled = strokes.isNotEmpty() || stamps.isNotEmpty(),
                        onClick = {
                            if (activeTool == MarkupTool.STAMP && stamps.isNotEmpty()) {
                                stamps.removeAt(stamps.lastIndex)
                            } else if (strokes.isNotEmpty()) {
                                strokes.removeAt(strokes.lastIndex)
                            } else if (stamps.isNotEmpty()) {
                                stamps.removeAt(stamps.lastIndex)
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Urungkan")
                    }
                    IconButton(
                        enabled = page != null && (strokes.isNotEmpty() || stamps.isNotEmpty()),
                        onClick = {
                            val target = page ?: return@IconButton
                            val full = viewModel.storage.decodeBitmapFromFile(target.processedImagePath, 1680)
                                ?: return@IconButton
                            val flattened = flattenMarkupOntoBitmap(full, strokes.toList(), stamps.toList())
                            full.recycle()
                            viewModel.applyMarkupToPage(target, flattened, onDone = onBack)
                        }
                    ) {
                        Icon(Icons.Default.Check, contentDescription = "Simpan")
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
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(14.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = previewBitmap
                if (bmp == null) {
                    CircularProgressIndicator(color = Color.White)
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boxSize = it }
                            .pointerInput(activeTool, selectedStampText, boxSize) {
                                if (activeTool == MarkupTool.STAMP) {
                                    detectTapGestures { offset ->
                                        if (boxSize.width > 0 && boxSize.height > 0) {
                                            stamps.add(
                                                MarkupStamp(
                                                    text = selectedStampText,
                                                    xNorm = (offset.x / boxSize.width).coerceIn(0.1f, 0.9f),
                                                    yNorm = (offset.y / boxSize.height).coerceIn(0.08f, 0.92f),
                                                    color = if (selectedStampText == "LUNAS" || selectedStampText == "DISETUJUI") {
                                                        Color(0xFF059669)
                                                    } else {
                                                        Color(0xFFDC2626)
                                                    }
                                                )
                                            )
                                        }
                                    }
                                } else {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            if (boxSize.width > 0 && boxSize.height > 0) {
                                                activeStrokePoints = listOf(
                                                    Offset(start.x / boxSize.width, start.y / boxSize.height)
                                                )
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            if (boxSize.width > 0 && boxSize.height > 0) {
                                                activeStrokePoints = activeStrokePoints + Offset(
                                                    (change.position.x / boxSize.width).coerceIn(0f, 1f),
                                                    (change.position.y / boxSize.height).coerceIn(0f, 1f)
                                                )
                                            }
                                        },
                                        onDragEnd = {
                                            if (activeStrokePoints.size > 1) {
                                                strokes.add(
                                                    MarkupStroke(
                                                        normPoints = activeStrokePoints,
                                                        color = currentStrokeColor(),
                                                        widthNorm = brushSizeNorm
                                                    )
                                                )
                                            }
                                            activeStrokePoints = emptyList()
                                        }
                                    )
                                }
                            }
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Preview Anotasi",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            fun drawNormStroke(pts: List<Offset>, col: Color, wNorm: Float) {
                                if (pts.size < 2) return
                                val path = Path().apply {
                                    moveTo(pts.first().x * size.width, pts.first().y * size.height)
                                    pts.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                                }
                                drawPath(
                                    path = path,
                                    color = col,
                                    style = Stroke(
                                        width = wNorm * size.width,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            }
                            strokes.forEach { drawNormStroke(it.normPoints, it.color, it.widthNorm) }
                            if (activeStrokePoints.size > 1) {
                                drawNormStroke(activeStrokePoints, currentStrokeColor(), brushSizeNorm)
                            }
                            // Visual indicator for placed stamps
                            stamps.forEach { st ->
                                val cx = st.xNorm * size.width
                                val cy = st.yNorm * size.height
                                drawCircle(color = st.color.copy(alpha = 0.25f), radius = 44f, center = Offset(cx, cy))
                                drawCircle(
                                    color = st.color,
                                    radius = 44f,
                                    center = Offset(cx, cy),
                                    style = Stroke(width = 4f)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Toolbar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(MarkupTool.entries) { tool ->
                            FilterChip(
                                selected = activeTool == tool,
                                onClick = { activeTool = tool },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (tool) {
                                            MarkupTool.ERASER -> Icons.Default.AutoFixHigh
                                            MarkupTool.REDACT -> Icons.Default.VisibilityOff
                                            MarkupTool.HIGHLIGHT -> Icons.Default.BorderColor
                                            MarkupTool.STAMP -> Icons.Default.Approval
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = { Text(tool.label) }
                            )
                        }
                    }

                    if (activeTool == MarkupTool.STAMP) {
                        Text(
                            text = "Pilih stempel lalu ketuk posisi di atas dokumen:",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(stampPresets) { preset ->
                                FilterChip(
                                    selected = selectedStampText == preset,
                                    onClick = { selectedStampText = preset },
                                    label = { Text(preset) }
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Ukuran Kuas", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = brushSizeNorm,
                                onValueChange = { brushSizeNorm = it },
                                valueRange = 0.015f..0.11f,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun flattenMarkupOntoBitmap(
    source: Bitmap,
    strokes: List<MarkupStroke>,
    stamps: List<MarkupStamp>
): Bitmap {
    val out = source.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = AndroidCanvas(out)
    val w = out.width.toFloat()
    val h = out.height.toFloat()

    strokes.forEach { s ->
        if (s.normPoints.size < 2) return@forEach
        val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = s.color.toArgb()
            style = AndroidPaint.Style.STROKE
            strokeWidth = s.widthNorm * w
            strokeCap = AndroidPaint.Cap.ROUND
            strokeJoin = AndroidPaint.Join.ROUND
        }
        val path = AndroidPath().apply {
            moveTo(s.normPoints.first().x * w, s.normPoints.first().y * h)
            s.normPoints.drop(1).forEach { lineTo(it.x * w, it.y * h) }
        }
        canvas.drawPath(path, paint)
    }

    stamps.forEach { st ->
        val cx = st.xNorm * w
        val cy = st.yNorm * h
        val textSizePx = (w * 0.055f).coerceIn(28f, 92f)
        val textPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = st.color.toArgb()
            textSize = textSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = AndroidPaint.Align.CENTER
        }
        val textW = textPaint.measureText(st.text)
        val padX = textSizePx * 0.45f
        val padY = textSizePx * 0.35f
        val rect = AndroidRectF(
            cx - textW / 2f - padX,
            cy - textSizePx * 0.65f - padY,
            cx + textW / 2f + padX,
            cy + textSizePx * 0.35f + padY
        )
        val boxPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = st.color.toArgb()
            style = AndroidPaint.Style.STROKE
            strokeWidth = (w * 0.006f).coerceAtLeast(4f)
        }
        canvas.save()
        canvas.rotate(-14f, cx, cy)
        canvas.drawRoundRect(rect, 14f, 14f, boxPaint)
        canvas.drawText(st.text, cx, cy + textSizePx * 0.15f, textPaint)
        canvas.restore()
    }

    return out
}
