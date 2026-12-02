package com.docuscan.pro.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.docuscan.pro.data.prefs.ExportQuality
import com.docuscan.pro.ui.viewmodel.MainViewModel

private data class ToolTile(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val color: Color,
    val onClick: () -> Unit
)

@Composable
fun ToolsScreen(
    viewModel: MainViewModel,
    onStartScan: () -> Unit,
    onStartBookScan: () -> Unit,
    onStartInstantOcr: () -> Unit,
    onImportImages: () -> Unit,
    onImportPdf: () -> Unit,
    onOpenIdCard: () -> Unit,
    onOpenSignatures: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenDocument: (Long) -> Unit
) {
    var pendingSplitUri by remember { mutableStateOf<Uri?>(null) }
    var pendingLockUri by remember { mutableStateOf<Uri?>(null) }
    var pendingUnlockUri by remember { mutableStateOf<Uri?>(null) }
    var pendingWatermarkUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCompressUri by remember { mutableStateOf<Uri?>(null) }
    var pendingPassportUri by remember { mutableStateOf<Uri?>(null) }

    val mergePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.size >= 2) {
            viewModel.mergeExternalPdfs(uris)
        } else if (uris.isNotEmpty()) {
            viewModel.emitMessage("Pilih minimal 2 file PDF untuk digabungkan")
        }
    }

    val splitPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingSplitUri = uri
    }

    val lockPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingLockUri = uri
    }

    val watermarkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingWatermarkUri = uri
    }

    val compressPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingCompressUri = uri
    }

    val unlockPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingUnlockUri = uri
    }

    val passportPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) pendingPassportUri = uri
    }

    val pdfToWordPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.convertPdfToWord(uri)
    }

    val scanTools = remember {
        listOf(
            ToolTile("Pindai Pintar", "Auto-crop & Jernih Ultra", Icons.Default.DocumentScanner, Color(0xFF0D9488), onStartScan),
            ToolTile("OCR Cepat", "Foto langsung jadi teks", Icons.Default.TextFields, Color(0xFF0891B2), onStartInstantOcr),
            ToolTile("Mode Buku 2-Hal", "Belah otomatis + Jernih Ultra", Icons.Default.AutoStories, Color(0xFF059669), onStartBookScan),
            ToolTile("Scan KTP / ID", "2 sisi jadi 1 A4", Icons.Default.Badge, Color(0xFF0284C7), onOpenIdCard),
            ToolTile("Pasfoto 3×4 / 4×6", "4 lembar siap cetak", Icons.Default.Person, Color(0xFF4F46E5)) {
                passportPicker.launch("image/*")
            },
            ToolTile("Foto ke PDF", "Pilih dari galeri", Icons.Default.Image, Color(0xFF7C3AED), onImportImages),
            ToolTile("Tanda Tangan", "e-Sign & stempel", Icons.Default.Draw, Color(0xFF10B981), onOpenSignatures),
            ToolTile("Scan QR/Barcode", "Deteksi & riwayat", Icons.Default.QrCodeScanner, Color(0xFFD97706), onOpenQr)
        )
    }

    val pdfTools = remember {
        listOf(
            ToolTile("Import PDF", "Edit halaman PDF", Icons.Default.PictureAsPdf, Color(0xFFDC2626), onImportPdf),
            ToolTile("Gabung PDF", "Merge banyak PDF", Icons.Default.MergeType, Color(0xFF2563EB)) {
                mergePicker.launch(arrayOf("application/pdf"))
            },
            ToolTile("Pisah PDF", "Ekstrak halaman", Icons.Default.CallSplit, Color(0xFF9333EA)) {
                splitPicker.launch(arrayOf("application/pdf"))
            },
            ToolTile("Kompres PDF", "Perkecil ukuran", Icons.Default.Compress, Color(0xFFEA580C)) {
                compressPicker.launch(arrayOf("application/pdf"))
            },
            ToolTile("Kunci PDF", "Password AES-128", Icons.Default.Lock, Color(0xFFBE123C)) {
                lockPicker.launch(arrayOf("application/pdf"))
            },
            ToolTile("Buka Kunci PDF", "Hapus password PDF", Icons.Default.LockOpen, Color(0xFF16A34A)) {
                unlockPicker.launch(arrayOf("application/pdf"))
            },
            ToolTile("Watermark PDF", "Cap teks diagonal", Icons.Default.BrandingWatermark, Color(0xFF0F766E)) {
                watermarkPicker.launch(arrayOf("application/pdf"))
            },
            ToolTile("PDF ke Word", "Ekspor .docx + OCR", Icons.Default.Description, Color(0xFF1D4ED8)) {
                pdfToWordPicker.launch(arrayOf("application/pdf"))
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text("Alat Pemindai & PDF", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Semua fitur aktif 100% offline tanpa batas & tanpa watermark paksa",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(span = { GridItemSpan(2) }) {
                Text(
                    text = "Pemindai & Konversi",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(scanTools) { tile ->
                ToolCard(tile)
            }
            item(span = { GridItemSpan(2) }) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Toolkit PDF Profesional",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(pdfTools) { tile ->
                ToolCard(tile)
            }
        }
    }

    // Split PDF Dialog
    pendingSplitUri?.let { uri ->
        var rangeText by remember { mutableStateOf("1-2") }
        AlertDialog(
            onDismissRequest = { pendingSplitUri = null },
            title = { Text("Pisah Halaman PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Masukkan nomor atau rentang halaman yang ingin diekstrak (contoh: 1-3, 5):")
                    OutlinedTextField(
                        value = rangeText,
                        onValueChange = { rangeText = it },
                        label = { Text("Rentang halaman") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.splitExternalPdf(uri, rangeText)
                        pendingSplitUri = null
                    }
                ) { Text("Pisahkan") }
            },
            dismissButton = {
                TextButton(onClick = { pendingSplitUri = null }) { Text("Batal") }
            }
        )
    }

    // Lock PDF Dialog
    pendingLockUri?.let { uri ->
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingLockUri = null },
            title = { Text("Kunci PDF dengan Password") },
            text = {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password baru") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = password.isNotBlank(),
                    onClick = {
                        viewModel.encryptExternalPdf(uri, password.trim())
                        pendingLockUri = null
                    }
                ) { Text("Enkripsi PDF") }
            },
            dismissButton = {
                TextButton(onClick = { pendingLockUri = null }) { Text("Batal") }
            }
        )
    }

    // Watermark PDF Dialog
    pendingWatermarkUri?.let { uri ->
        var text by remember { mutableStateOf("RAHASIA - DOCUSCAN") }
        AlertDialog(
            onDismissRequest = { pendingWatermarkUri = null },
            title = { Text("Tambah Watermark PDF") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Teks watermark") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank(),
                    onClick = {
                        viewModel.watermarkExternalPdf(uri, text.trim())
                        pendingWatermarkUri = null
                    }
                ) { Text("Terapkan") }
            },
            dismissButton = {
                TextButton(onClick = { pendingWatermarkUri = null }) { Text("Batal") }
            }
        )
    }

    // Unlock PDF Dialog
    pendingUnlockUri?.let { uri ->
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingUnlockUri = null },
            title = { Text("Buka Kunci PDF") },
            text = {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password PDF saat ini") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = password.isNotBlank(),
                    onClick = {
                        viewModel.unlockExternalPdf(uri, password.trim())
                        pendingUnlockUri = null
                    }
                ) { Text("Hapus Password") }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnlockUri = null }) { Text("Batal") }
            }
        )
    }

    // Passport Photo Ratio Dialog
    pendingPassportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingPassportUri = null },
            title = { Text("Pilih Ukuran Pasfoto") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            viewModel.createPassportPhotoSheet(uri, 3f, 4f, onOpenDocument)
                            pendingPassportUri = null
                        },
                        label = { Text("Pasfoto 3 × 4 (4 lembar di A4)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            viewModel.createPassportPhotoSheet(uri, 4f, 6f, onOpenDocument)
                            pendingPassportUri = null
                        },
                        label = { Text("Pasfoto 4 × 6 (4 lembar di A4)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            viewModel.createPassportPhotoSheet(uri, 2f, 3f, onOpenDocument)
                            pendingPassportUri = null
                        },
                        label = { Text("Pasfoto 2 × 3 (4 lembar di A4)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingPassportUri = null }) { Text("Batal") }
            }
        )
    }

    // Compress PDF Dialog
    pendingCompressUri?.let { uri ->
        var selectedQuality by remember { mutableStateOf(ExportQuality.LOW) }
        AlertDialog(
            onDismissRequest = { pendingCompressUri = null },
            title = { Text("Pilih Tingkat Kompresi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExportQuality.entries.forEach { q ->
                        FilterChip(
                            selected = selectedQuality == q,
                            onClick = { selectedQuality = q },
                            label = { Text(q.label) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.compressExternalPdf(uri, selectedQuality)
                        pendingCompressUri = null
                    }
                ) { Text("Kompres Sekarang") }
            },
            dismissButton = {
                TextButton(onClick = { pendingCompressUri = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun ToolCard(tile: ToolTile) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = tile.onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tile.color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(tile.icon, contentDescription = tile.title, tint = tile.color, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(tile.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(
                text = tile.subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start
            )
        }
    }
}
