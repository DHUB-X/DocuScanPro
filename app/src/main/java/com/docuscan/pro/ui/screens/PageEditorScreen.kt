package com.docuscan.pro.ui.screens

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Filter
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.docuscan.pro.data.db.PageEntity
import com.docuscan.pro.engine.FilterEngine
import com.docuscan.pro.engine.ScanFilter
import com.docuscan.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageEditorScreen(
    pageId: Long,
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    var page by remember { mutableStateOf<PageEntity?>(null) }
    var basePreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedPreview by remember { mutableStateOf<Bitmap?>(null) }

    var selectedFilter by remember { mutableStateOf(ScanFilter.ORIGINAL) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var rotation by remember { mutableIntStateOf(0) }
    var autoDeskew by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Filter, 1 = Adjust, 2 = Crop

    // Normalized 4 corners for manual perspective crop
    var tl by remember { mutableStateOf(Offset(0.08f, 0.08f)) }
    var tr by remember { mutableStateOf(Offset(0.92f, 0.08f)) }
    var br by remember { mutableStateOf(Offset(0.92f, 0.92f)) }
    var bl by remember { mutableStateOf(Offset(0.08f, 0.92f)) }
    var activeCorner by remember { mutableIntStateOf(-1) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(pageId) {
        val loaded = viewModel.repo.getPageById(pageId)
        page = loaded
        if (loaded != null) {
            selectedFilter = runCatching { ScanFilter.valueOf(loaded.filterType) }.getOrDefault(ScanFilter.ORIGINAL)
            brightness = loaded.brightness
            contrast = loaded.contrast
            saturation = loaded.saturation
            rotation = loaded.rotationDegrees
            basePreviewBitmap = withContext(Dispatchers.IO) {
                // Lightweight 640px preview for silky-smooth real-time editing
                viewModel.storage.decodeBitmapFromFile(loaded.originalImagePath, 640)
            }
        }
    }

    LaunchedEffect(basePreviewBitmap, selectedFilter, brightness, contrast, saturation, rotation, autoDeskew) {
        val src = basePreviewBitmap ?: return@LaunchedEffect
        delay(55) // Debounce rapid slider drags so UI stays 60fps
        val next = withContext(Dispatchers.Default) {
            FilterEngine.applyFilterAndAdjustments(
                source = src,
                filter = selectedFilter,
                brightness = brightness,
                contrast = contrast,
                saturation = saturation,
                rotationDegrees = rotation,
                autoDeskew = autoDeskew
            )
        }
        renderedPreview = next
    }

    DisposableEffect(Unit) {
        onDispose {
            basePreviewBitmap?.recycle()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Editor Halaman") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    if (selectedTab != 2 && page != null) {
                        IconButton(onClick = { rotation = (rotation + 90) % 360 }) {
                            Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Putar 90°")
                        }
                        IconButton(
                            onClick = {
                                page?.let {
                                    viewModel.applyPageEdit(
                                        page = it,
                                        filter = selectedFilter,
                                        brightness = brightness,
                                        contrast = contrast,
                                        saturation = saturation,
                                        rotationDegrees = rotation,
                                        autoDeskew = autoDeskew,
                                        applyToAllPages = true,
                                        onDone = onBack
                                    )
                                }
                            }
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = "Terapkan ke semua halaman")
                        }
                        IconButton(
                            onClick = {
                                page?.let {
                                    viewModel.applyPageEdit(
                                        page = it,
                                        filter = selectedFilter,
                                        brightness = brightness,
                                        contrast = contrast,
                                        saturation = saturation,
                                        rotationDegrees = rotation,
                                        autoDeskew = autoDeskew,
                                        applyToAllPages = false,
                                        onDone = onBack
                                    )
                                }
                            }
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Simpan")
                        }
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
            // Preview Area
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                val displayBmp = if (selectedTab == 2) basePreviewBitmap else renderedPreview
                if (displayBmp == null) {
                    CircularProgressIndicator(color = Color.White)
                } else if (selectedTab == 2) {
                    // Interactive 4-Corner Perspective Crop Canvas
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boxSize = it }
                            .pointerInput(boxSize) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        if (boxSize.width == 0 || boxSize.height == 0) return@detectDragGestures
                                        val corners = listOf(tl, tr, br, bl).map {
                                            Offset(it.x * boxSize.width, it.y * boxSize.height)
                                        }
                                        val nearestIdx = corners.indices.minByOrNull {
                                            hypot(corners[it].x - start.x, corners[it].y - start.y)
                                        } ?: -1
                                        if (nearestIdx >= 0 && hypot(
                                                corners[nearestIdx].x - start.x,
                                                corners[nearestIdx].y - start.y
                                            ) < 130f
                                        ) {
                                            activeCorner = nearestIdx
                                        } else {
                                            activeCorner = -1
                                        }
                                    },
                                    onDragEnd = { activeCorner = -1 },
                                    onDragCancel = { activeCorner = -1 },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        if (activeCorner < 0 || boxSize.width == 0 || boxSize.height == 0) return@detectDragGestures
                                        val dx = dragAmount.x / boxSize.width
                                        val dy = dragAmount.y / boxSize.height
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
                            bitmap = displayBmp.asImageBitmap(),
                            contentDescription = "Crop Preview",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize()
                        )
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val p0 = Offset(tl.x * size.width, tl.y * size.height)
                            val p1 = Offset(tr.x * size.width, tr.y * size.height)
                            val p2 = Offset(br.x * size.width, br.y * size.height)
                            val p3 = Offset(bl.x * size.width, bl.y * size.height)

                            val path = Path().apply {
                                moveTo(p0.x, p0.y)
                                lineTo(p1.x, p1.y)
                                lineTo(p2.x, p2.y)
                                lineTo(p3.x, p3.y)
                                close()
                            }
                            drawPath(path, color = Color(0xFF14B8A6).copy(alpha = 0.16f))
                            drawPath(path, color = Color(0xFF14B8A6), style = Stroke(width = 5f))

                            listOf(p0, p1, p2, p3).forEachIndexed { idx, pt ->
                                drawCircle(
                                    color = if (activeCorner == idx) Color(0xFFF59E0B) else Color(0xFF0D9488),
                                    radius = 22f,
                                    center = pt
                                )
                                drawCircle(
                                    color = Color.White,
                                    radius = 12f,
                                    center = pt
                                )
                            }
                        }
                    }
                } else {
                    Image(
                        bitmap = displayBmp.asImageBitmap(),
                        contentDescription = "Filter Preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Bottom Control Panel
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Filter") },
                            icon = { Icon(Icons.Default.Filter, contentDescription = null) }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Sesuaikan") },
                            icon = { Icon(Icons.Default.Tune, contentDescription = null) }
                        )
                        Tab(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            text = { Text("Crop 4-Sudut") },
                            icon = { Icon(Icons.Default.Crop, contentDescription = null) }
                        )
                    }

                    when (selectedTab) {
                        0 -> {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    FilterChip(
                                        selected = autoDeskew || selectedFilter == ScanFilter.HD_PRINT,
                                        onClick = { autoDeskew = !autoDeskew },
                                        leadingIcon = { Icon(Icons.Default.Straighten, contentDescription = null) },
                                        label = { Text("Auto-Luruskan Teks (Deskew)") }
                                    )
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(ScanFilter.entries) { filter ->
                                        FilterChip(
                                            selected = selectedFilter == filter,
                                            onClick = { selectedFilter = filter },
                                            label = { Text(filter.label) }
                                        )
                                    }
                                }
                            }
                        }
                        1 -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Text("Kecerahan: ${brightness.toInt()}")
                                Slider(value = brightness, onValueChange = { brightness = it }, valueRange = -80f..80f)
                                Text("Kontras: ${"%.2f".format(contrast)}x")
                                Slider(value = contrast, onValueChange = { contrast = it }, valueRange = 0.5f..2.0f)
                                Text("Saturasi: ${"%.2f".format(saturation)}x")
                                Slider(value = saturation, onValueChange = { saturation = it }, valueRange = 0f..2.0f)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = {
                                        brightness = 0f
                                        contrast = 1f
                                        saturation = 1f
                                    }) { Text("Reset") }
                                }
                            }
                        }
                        2 -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = {
                                    tl = Offset(0.05f, 0.05f)
                                    tr = Offset(0.95f, 0.05f)
                                    br = Offset(0.95f, 0.95f)
                                    bl = Offset(0.05f, 0.95f)
                                }) { Text("Reset Sudut") }

                                Spacer(Modifier.width(12.dp))

                                Button(
                                    onClick = {
                                        page?.let {
                                            viewModel.applyPerspectiveCrop(
                                                page = it,
                                                tl = PointF(tl.x, tl.y),
                                                tr = PointF(tr.x, tr.y),
                                                br = PointF(br.x, br.y),
                                                bl = PointF(bl.x, bl.y),
                                                onDone = onBack
                                            )
                                        }
                                    }
                                ) {
                                    Text("Terapkan Crop Perspektif")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
