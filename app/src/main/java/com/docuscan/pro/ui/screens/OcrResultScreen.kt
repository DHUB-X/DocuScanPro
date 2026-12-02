package com.docuscan.pro.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.docuscan.pro.ui.viewmodel.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrResultScreen(
    documentId: Long,
    pageId: Long?,
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var docTitle by remember { mutableStateOf("Dokumen OCR") }
    var extractedText by remember { mutableStateOf("") }

    fun triggerOcr() {
        viewModel.runOcrForDocument(documentId, pageId) { text ->
            extractedText = text
        }
    }

    LaunchedEffect(documentId, pageId) {
        val doc = viewModel.repo.getDocumentWithPages(documentId)
        if (doc != null) {
            docTitle = doc.document.title
        }
        triggerOcr()
    }

    val wordCount = remember(extractedText) {
        extractedText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.size
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("OCR Ekstrak Teks")
                        Text(
                            text = "$wordCount kata • ${extractedText.length} karakter",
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
                    IconButton(onClick = { triggerOcr() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Scan ulang OCR")
                    }
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(extractedText))
                            viewModel.emitMessage("Teks disalin ke clipboard")
                        }
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Salin teks")
                    }
                    IconButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, docTitle)
                                putExtra(Intent.EXTRA_TEXT, extractedText)
                            }
                            context.startActivity(Intent.createChooser(sendIntent, "Bagikan Teks OCR"))
                        }
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Bagikan teks")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.exportCleanVectorPdf(docTitle, extractedText) },
                        enabled = extractedText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Buat PDF Teks Rapi (Cetak Ulang Vector)")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.exportTextToTxt(docTitle, extractedText) },
                            enabled = extractedText.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.TextSnippet, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(".TXT", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { viewModel.exportTextToXlsx(docTitle, extractedText) },
                            enabled = extractedText.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Excel", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { viewModel.exportTextToDocx(docTitle, extractedText) },
                            enabled = extractedText.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Word", maxLines = 1)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = extractedText,
                onValueChange = { extractedText = it },
                modifier = Modifier.fillMaxSize(),
                label = { Text("Hasil Pengenalan Teks (dapat diedit)") },
                placeholder = { Text("Teks hasil scan OCR akan muncul di sini...") }
            )
        }
    }
}
