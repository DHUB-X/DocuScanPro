package com.docuscan.pro.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.docuscan.pro.data.db.PageEntity
import com.docuscan.pro.data.prefs.ExportQuality
import com.docuscan.pro.data.prefs.PdfPageSize
import com.docuscan.pro.engine.PdfExportConfig
import com.docuscan.pro.engine.ScanFilter
import com.docuscan.pro.ui.viewmodel.MainViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentDetailScreen(
    documentId: Long,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onAddScanPages: (Long) -> Unit,
    onAddGalleryPages: (Long) -> Unit,
    onEditPage: (Long) -> Unit,
    onMarkupPage: (Long) -> Unit,
    onSignPage: (Long) -> Unit,
    onOpenOcr: (Long, Long?) -> Unit,
    onOpenDocument: (Long) -> Unit
) {
    val docWithPages by viewModel.observeDocumentWithPages(documentId).collectAsState(initial = null)
    val settings by viewModel.settings.collectAsState()

    var showExportDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    val doc = docWithPages?.document
    val pages = docWithPages?.orderedPages.orEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = doc?.title ?: "Dokumen",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${pages.size} halaman",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    if (doc != null) {
                        if (pages.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    viewModel.applyPageEdit(
                                        page = pages.first(),
                                        filter = ScanFilter.HD_PRINT,
                                        brightness = 0f,
                                        contrast = 1f,
                                        saturation = 1f,
                                        rotationDegrees = pages.first().rotationDegrees,
                                        autoDeskew = true,
                                        applyToAllPages = true
                                    )
                                }
                            ) {
                                Icon(
                                    Icons.Default.AutoAwesome,
                                    contentDescription = "Teks HD + Luruskan Semua Halaman",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = { showRenameDialog = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Ubah nama")
                        }
                        IconButton(onClick = { viewModel.toggleFavorite(doc.id) }) {
                            Icon(
                                imageVector = if (doc.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                                contentDescription = "Favorit",
                                tint = if (doc.isFavorite) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = { onOpenOcr(doc.id, null) }) {
                            Icon(Icons.Default.TextFields, contentDescription = "OCR Semua Halaman")
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Opsi lainnya")
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Ubah Judul") },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    onClick = { showMoreMenu = false; showRenameDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Bagikan Gambar Panjang") },
                                    leadingIcon = { Icon(Icons.Default.ViewStream, contentDescription = null) },
                                    enabled = pages.isNotEmpty(),
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.exportLongImage(doc.id, saveToGallery = false)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Simpan Gambar Panjang ke Galeri") },
                                    leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                                    enabled = pages.isNotEmpty(),
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.exportLongImage(doc.id, saveToGallery = true)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Simpan Semua Halaman ke Galeri") },
                                    leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) },
                                    enabled = pages.isNotEmpty(),
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.saveAllPagesToGallery(doc.id)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Buat Kolase A4 (2-in-1 / 4-in-1)") },
                                    leadingIcon = { Icon(Icons.Default.GridView, contentDescription = null) },
                                    enabled = pages.size >= 2,
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.createCollageFromDocument(doc.id, onOpenDocument)
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onAddScanPages(documentId) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan+", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onAddGalleryPages(documentId) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Foto+", maxLines = 1)
                    }
                    Button(
                        onClick = { showExportDialog = true },
                        enabled = pages.isNotEmpty(),
                        modifier = Modifier.weight(1.3f)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Ekspor PDF", maxLines = 1)
                    }
                }
            }
        }
    ) { padding ->
        if (pages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("Belum ada halaman. Tekan Scan+ atau Foto+ di bawah.")
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                itemsIndexed(pages, key = { _, p -> p.id }) { index, page ->
                    PagePreviewCard(
                        page = page,
                        pageNumber = index + 1,
                        totalPages = pages.size,
                        onMoveUp = { viewModel.movePage(documentId, index, index - 1) },
                        onMoveDown = { viewModel.movePage(documentId, index, index + 1) },
                        onRotate = { viewModel.quickRotatePage(page) },
                        onEdit = { onEditPage(page.id) },
                        onMarkup = { onMarkupPage(page.id) },
                        onSign = { onSignPage(page.id) },
                        onOcr = { onOpenOcr(documentId, page.id) },
                        onShareImage = { viewModel.sharePageAsImage(page) },
                        onDelete = { viewModel.deletePage(page) }
                    )
                }
            }
        }
    }

    if (showRenameDialog && doc != null) {
        var newTitle by remember(doc.id) { mutableStateOf(doc.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Ubah Judul Dokumen") },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    singleLine = true,
                    label = { Text("Judul") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newTitle.isNotBlank()) viewModel.renameDocument(doc.id, newTitle)
                        showRenameDialog = false
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showExportDialog) {
        PdfExportOptionsDialog(
            defaultPageSize = settings.defaultPageSize,
            defaultQuality = settings.defaultQuality,
            onDismiss = { showExportDialog = false },
            onSaveToDownloads = { config ->
                showExportDialog = false
                viewModel.saveDocumentPdfToDownloads(documentId, config)
            },
            onExport = { config, shareNow ->
                showExportDialog = false
                viewModel.exportDocumentToPdf(documentId, config, shareNow)
            }
        )
    }
}

@Composable
private fun PagePreviewCard(
    page: PageEntity,
    pageNumber: Int,
    totalPages: Int,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRotate: () -> Unit,
    onEdit: () -> Unit,
    onMarkup: () -> Unit,
    onSign: () -> Unit,
    onOcr: () -> Unit,
    onShareImage: () -> Unit,
    onDelete: () -> Unit
) {
    val file = remember(page.processedImagePath, page.filterType, page.rotationDegrees, page.brightness, page.contrast) {
        File(page.processedImagePath)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Hal $pageNumber / $totalPages",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = page.filterType.replace("_", " "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row {
                    IconButton(onClick = onMoveUp, enabled = pageNumber > 1) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = "Naik", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onMoveDown, enabled = pageNumber < totalPages) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = "Turun", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Hapus halaman",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Image preview (cache-busting via lastModified)
            val context = LocalContext.current
            val cacheKey = "${file.absolutePath}_${file.lastModified()}"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFE2E8F0)),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(file)
                        .size(840, 1120)
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .build(),
                    contentDescription = "Halaman $pageNumber",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Page action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                PageToolButton(Icons.Default.Tune, "Filter", onEdit)
                PageToolButton(Icons.Default.AutoFixHigh, "Hapus/Cap", onMarkup)
                PageToolButton(Icons.AutoMirrored.Filled.RotateRight, "Putar", onRotate)
                PageToolButton(Icons.Default.Draw, "TTD", onSign)
                PageToolButton(Icons.Default.TextFields, "OCR", onOcr)
                PageToolButton(Icons.Default.Image, "JPG", onShareImage)
            }
        }
    }
}

@Composable
private fun PageToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .padding(2.dp)
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun PdfExportOptionsDialog(
    defaultPageSize: PdfPageSize,
    defaultQuality: ExportQuality,
    onDismiss: () -> Unit,
    onSaveToDownloads: (PdfExportConfig) -> Unit,
    onExport: (PdfExportConfig, Boolean) -> Unit
) {
    var pageSize by remember { mutableStateOf(defaultPageSize) }
    var quality by remember { mutableStateOf(defaultQuality) }
    var watermark by remember { mutableStateOf("") }
    var watermarkOpacity by remember { mutableFloatStateOf(0.24f) }
    var password by remember { mutableStateOf("") }
    var addPageNumbers by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pengaturan Ekspor PDF") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Ukuran Kertas", fontWeight = FontWeight.SemiBold)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PdfPageSize.entries.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { size ->
                                FilterChip(
                                    selected = pageSize == size,
                                    onClick = { pageSize = size },
                                    label = { Text(size.name) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Text("Kualitas & Kompresi", fontWeight = FontWeight.SemiBold)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ExportQuality.entries.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { q ->
                                FilterChip(
                                    selected = quality == q,
                                    onClick = { quality = q },
                                    label = { Text(q.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = watermark,
                    onValueChange = { watermark = it },
                    label = { Text("Watermark (opsional)") },
                    placeholder = { Text("Contoh: RAHASIA / COPY") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (watermark.isNotBlank()) {
                    Text("Transparansi Watermark: ${(watermarkOpacity * 100).toInt()}%")
                    Slider(
                        value = watermarkOpacity,
                        onValueChange = { watermarkOpacity = it },
                        valueRange = 0.1f..0.6f
                    )
                }

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password PDF AES-128 (opsional)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = addPageNumbers, onCheckedChange = { addPageNumbers = it })
                    Text("Tambahkan nomor halaman")
                }
            }
        },
        confirmButton = {
            val builtConfig = PdfExportConfig(
                pageSize = pageSize,
                quality = quality,
                watermarkText = watermark.trim(),
                watermarkOpacity = watermarkOpacity,
                password = password.trim(),
                addPageNumbers = addPageNumbers
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { onSaveToDownloads(builtConfig) }) {
                    Text("Simpan")
                }
                TextButton(onClick = { onExport(builtConfig, false) }) {
                    Text("Buka")
                }
                Button(onClick = { onExport(builtConfig, true) }) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Bagikan")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}
