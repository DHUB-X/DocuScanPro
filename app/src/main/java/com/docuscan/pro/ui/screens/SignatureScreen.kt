package com.docuscan.pro.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import coil.compose.AsyncImage
import com.docuscan.pro.data.db.PageEntity
import com.docuscan.pro.data.db.SignatureEntity
import com.docuscan.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private data class InkStroke(
    val points: List<Offset>,
    val color: Color,
    val width: Float
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignatureScreen(
    pageId: Long?, // null = manage saved signatures; non-null = place signature onto scanned page
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val signatures by viewModel.signatures.collectAsState()
    var showPad by remember { mutableStateOf(false) }

    var targetPage by remember { mutableStateOf<PageEntity?>(null) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedSignature by remember { mutableStateOf<SignatureEntity?>(null) }
    var sigXNorm by remember { mutableFloatStateOf(0.5f) }
    var sigYNorm by remember { mutableFloatStateOf(0.75f) }
    var sigWidthNorm by remember { mutableFloatStateOf(0.38f) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(pageId) {
        if (pageId != null) {
            val p = viewModel.repo.getPageById(pageId)
            targetPage = p
            if (p != null) {
                pageBitmap = withContext(Dispatchers.IO) {
                    viewModel.storage.decodeBitmapFromFile(p.processedImagePath, 1200)
                }
            }
        }
    }

    LaunchedEffect(signatures) {
        if (selectedSignature == null && signatures.isNotEmpty()) {
            selectedSignature = signatures.first()
        }
    }

    if (showPad) {
        SignaturePadContent(
            onCancel = { showPad = false },
            onSave = { name, bmp ->
                viewModel.saveSignature(name, bmp)
                showPad = false
            }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (pageId != null) "Tempel Tanda Tangan" else "Tanda Tangan Digital") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    if (pageId != null && targetPage != null && selectedSignature != null) {
                        IconButton(
                            onClick = {
                                viewModel.applySignatureToPage(
                                    page = targetPage!!,
                                    signaturePath = selectedSignature!!.imagePath,
                                    centerXNorm = sigXNorm,
                                    centerYNorm = sigYNorm,
                                    widthNorm = sigWidthNorm,
                                    onDone = onBack
                                )
                            }
                        ) {
                            Icon(Icons.Default.Check, contentDescription = "Tempel")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showPad = true }) {
                Icon(Icons.Default.Add, contentDescription = "Buat tanda tangan")
            }
        }
    ) { padding ->
        if (pageId != null) {
            // Interactive Placement Mode
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF0F172A))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    pageBitmap?.let { bmp ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .onSizeChanged { previewSize = it }
                                .pointerInput(previewSize) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        if (previewSize.width > 0 && previewSize.height > 0) {
                                            sigXNorm = (sigXNorm + drag.x / previewSize.width).coerceIn(0.1f, 0.9f)
                                            sigYNorm = (sigYNorm + drag.y / previewSize.height).coerceIn(0.1f, 0.9f)
                                        }
                                    }
                                }
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Halaman",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                            selectedSignature?.let { sig ->
                                val sigFile = File(sig.imagePath)
                                if (sigFile.exists() && previewSize.width > 0) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        val sigPxW = previewSize.width * sigWidthNorm
                                        val offsetXPx = ((previewSize.width * sigXNorm) - sigPxW / 2f)
                                            .coerceIn(0f, (previewSize.width - sigPxW).coerceAtLeast(0f))
                                        val offsetYPx = ((previewSize.height * sigYNorm) - sigPxW * 0.25f)
                                            .coerceIn(0f, (previewSize.height - sigPxW * 0.4f).coerceAtLeast(0f))
                                        AsyncImage(
                                            model = sigFile,
                                            contentDescription = "Tanda tangan",
                                            modifier = Modifier
                                                .offset { IntOffset(offsetXPx.roundToInt(), offsetYPx.roundToInt()) }
                                                .fillMaxWidth(sigWidthNorm)
                                                .border(1.5.dp, Color(0xFF14B8A6), RoundedCornerShape(6.dp))
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Surface(tonalElevation = 4.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Geser di atas dokumen untuk memindahkan posisi. Ukuran: ${(sigWidthNorm * 100).toInt()}%")
                        Slider(
                            value = sigWidthNorm,
                            onValueChange = { sigWidthNorm = it },
                            valueRange = 0.15f..0.75f
                        )
                        if (signatures.isEmpty()) {
                            Button(onClick = { showPad = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Buat Tanda Tangan Baru")
                            }
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(signatures) { sig ->
                                    val selected = selectedSignature?.id == sig.id
                                    Card(
                                        modifier = Modifier
                                            .size(width = 110.dp, height = 64.dp)
                                            .border(
                                                width = if (selected) 2.dp else 1.dp,
                                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            .clickable { selectedSignature = sig },
                                        colors = CardDefaults.cardColors(containerColor = Color.White)
                                    ) {
                                        AsyncImage(
                                            model = File(sig.imagePath),
                                            contentDescription = sig.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Library Mode
            if (signatures.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Belum ada tanda tangan tersimpan", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { showPad = true }) { Text("Buat Tanda Tangan Pertama") }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(signatures, key = { it.id }) { sig ->
                        Card(shape = RoundedCornerShape(14.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 130.dp, height = 66.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.White)
                                        .padding(6.dp)
                                ) {
                                    AsyncImage(
                                        model = File(sig.imagePath),
                                        contentDescription = sig.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Text(sig.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                IconButton(onClick = { viewModel.deleteSignature(sig) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SignaturePadContent(
    onCancel: () -> Unit,
    onSave: (String, Bitmap) -> Unit
) {
    val strokes = remember { mutableStateListOf<InkStroke>() }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var inkColor by remember { mutableStateOf(Color(0xFF0F172A)) }
    var strokeWidth by remember { mutableFloatStateOf(9f) }
    var name by remember { mutableStateOf("Tanda Tangan Saya") }
    var canvasSize by remember { mutableStateOf(IntSize(900, 450)) }

    val colorChoices = listOf(Color(0xFF0F172A), Color(0xFF1D4ED8), Color(0xFFB91C1C))

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Gambar Tanda Tangan") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Batal")
                    }
                },
                actions = {
                    IconButton(onClick = { strokes.clear() }) {
                        Icon(Icons.Default.Clear, contentDescription = "Bersihkan")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama tanda tangan") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                    .onSizeChanged { if (it.width > 0 && it.height > 0) canvasSize = it }
                    .pointerInput(inkColor, strokeWidth) {
                        detectDragGestures(
                            onDragStart = { offset -> activePoints = listOf(offset) },
                            onDrag = { change, _ ->
                                change.consume()
                                activePoints = activePoints + change.position
                            },
                            onDragEnd = {
                                if (activePoints.size > 1) {
                                    strokes.add(InkStroke(activePoints, inkColor, strokeWidth))
                                }
                                activePoints = emptyList()
                            }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    fun drawStrokeList(pts: List<Offset>, col: Color, w: Float) {
                        if (pts.size < 2) return
                        val p = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            pts.drop(1).forEach { lineTo(it.x, it.y) }
                        }
                        drawPath(
                            path = p,
                            color = col,
                            style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    strokes.forEach { drawStrokeList(it.points, it.color, it.width) }
                    drawStrokeList(activePoints, inkColor, strokeWidth)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    colorChoices.forEach { c ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (inkColor == c) 3.dp else 1.dp,
                                    color = if (inkColor == c) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable { inkColor = c }
                        )
                    }
                }
                Text("Tebal: ${strokeWidth.toInt()}px")
            }

            Slider(value = strokeWidth, onValueChange = { strokeWidth = it }, valueRange = 4f..22f)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { strokes.clear() }, modifier = Modifier.weight(1f)) {
                    Text("Ulangi")
                }
                Button(
                    enabled = strokes.isNotEmpty(),
                    onClick = {
                        val bmp = renderTransparentSignature(strokes, canvasSize.width, canvasSize.height)
                        onSave(name.trim(), bmp)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Simpan Tanda Tangan")
                }
            }
        }
    }
}

private fun renderTransparentSignature(strokes: List<InkStroke>, width: Int, height: Int): Bitmap {
    val w = width.coerceAtLeast(400)
    val h = height.coerceAtLeast(200)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    strokes.forEach { s ->
        if (s.points.size < 2) return@forEach
        val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
            color = s.color.toArgb()
            style = AndroidPaint.Style.STROKE
            strokeWidth = s.width * 1.4f
            strokeCap = AndroidPaint.Cap.ROUND
            strokeJoin = AndroidPaint.Join.ROUND
        }
        val path = AndroidPath().apply {
            moveTo(s.points.first().x, s.points.first().y)
            s.points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        canvas.drawPath(path, paint)
    }
    return bmp
}
