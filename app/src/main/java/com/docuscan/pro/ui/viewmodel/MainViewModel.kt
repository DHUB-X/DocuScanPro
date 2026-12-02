package com.docuscan.pro.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.docuscan.pro.DocuScanApp
import com.docuscan.pro.data.db.DocumentEntity
import com.docuscan.pro.data.db.DocumentWithPages
import com.docuscan.pro.data.db.FolderEntity
import com.docuscan.pro.data.db.PageEntity
import com.docuscan.pro.data.db.QrHistoryEntity
import com.docuscan.pro.data.db.SignatureEntity
import com.docuscan.pro.data.prefs.ExportQuality
import com.docuscan.pro.data.prefs.PdfPageSize
import com.docuscan.pro.data.prefs.ThemeMode
import com.docuscan.pro.data.prefs.UserSettings
import com.docuscan.pro.engine.DocxEngine
import com.docuscan.pro.engine.FilterEngine
import com.docuscan.pro.engine.OcrEngine
import com.docuscan.pro.engine.PdfEngine
import com.docuscan.pro.engine.PdfExportConfig
import com.docuscan.pro.engine.QuadCorners
import com.docuscan.pro.engine.ScanFilter
import com.docuscan.pro.engine.SmartDeskewEngine
import com.docuscan.pro.engine.XlsxEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SortOption(val label: String) {
    DATE_DESC("Terbaru"),
    NAME_ASC("Nama (A-Z)"),
    PAGES_DESC("Halaman Terbanyak")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as DocuScanApp
    val repo = app.repository
    val prefs = app.preferences
    val storage = app.storage

    val activeDocuments: StateFlow<List<DocumentEntity>> = repo.observeActiveDocuments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteDocuments: StateFlow<List<DocumentEntity>> = repo.observeFavoriteDocuments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trashedDocuments: StateFlow<List<DocumentEntity>> = repo.observeTrashedDocuments()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = repo.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val signatures: StateFlow<List<SignatureEntity>> = repo.observeSignatures()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val qrHistory: StateFlow<List<QrHistoryEntity>> = repo.observeQrHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<UserSettings> = prefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _busyMessage = MutableStateFlow("")
    val busyMessage: StateFlow<String> = _busyMessage.asStateFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages = _messages.asSharedFlow()

    fun observeDocumentWithPages(documentId: Long): Flow<DocumentWithPages?> =
        repo.observeDocumentWithPages(documentId)

    private fun runBusy(message: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _busyMessage.value = message
            _isBusy.value = true
            try {
                block()
            } catch (e: Exception) {
                _messages.emit("Terjadi kesalahan: ${e.localizedMessage ?: "Gagal memproses"}")
            } finally {
                _isBusy.value = false
                _busyMessage.value = ""
            }
        }
    }

    fun emitMessage(msg: String) {
        viewModelScope.launch { _messages.emit(msg) }
    }

    /**
     * Full post-capture processing pipeline invoked ONLY after the user confirms crop corners:
     * 1. EXIF-normalized decode + user rotation
     * 2. Exact 4-corner perspective warp (removes trapezoid/angle distortion)
     * 3. High-precision ML Kit text-line Auto-Deskew (eliminates remaining text tilt < 0.2°)
     * 4. Selected filter (Jernih Ultra / Teks HD / Hapus Coretan / Asli)
     * 5. Optional Book Mode 2-page split
     */
    fun processCapturedPhoto(
        imagePath: String,
        corners: QuadCorners,
        rotationDegrees: Int,
        filter: ScanFilter,
        autoDeskew: Boolean,
        targetDocumentId: Long?,
        bookMode: Boolean,
        onSaved: (Long) -> Unit
    ) {
        runBusy("Meluruskan & menjernihkan dokumen...") {
            val resultBitmaps = mutableListOf<Pair<Bitmap, Bitmap>>() // (rectifiedOrig, enhanced)
            withContext(Dispatchers.Default) {
                var raw = storage.decodeBitmapFromFile(imagePath, 1800)
                    ?: throw IllegalArgumentException("Gagal membuka hasil foto")
                if (rotationDegrees % 360 != 0) {
                    val m = android.graphics.Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                    val rot = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                    raw.recycle()
                    raw = rot
                }

                // 1. Perspective rectification using user-confirmed 4 corners
                var rectified = FilterEngine.warpPerspective(
                    source = raw,
                    topLeft = corners.topLeft,
                    topRight = corners.topRight,
                    bottomRight = corners.bottomRight,
                    bottomLeft = corners.bottomLeft
                )
                raw.recycle()

                // 2. High-precision ML Kit Text-Line Auto-Deskew
                if (autoDeskew || filter == ScanFilter.ULTRA_CLEAR || filter == ScanFilter.HD_PRINT) {
                    val deskewed = SmartDeskewEngine.deskewBitmapIfNeeded(rectified)
                    if (deskewed !== rectified) {
                        rectified.recycle()
                        rectified = deskewed
                    }
                }

                val pagesToEnhance = if (bookMode) {
                    val halves = FilterEngine.splitBookSpread(rectified, verticalSplit = rectified.height > rectified.width)
                    rectified.recycle()
                    halves
                } else {
                    listOf(rectified)
                }

                pagesToEnhance.forEach { origPage ->
                    val enhanced = FilterEngine.applyFilterAndAdjustments(
                        source = origPage,
                        filter = filter,
                        autoDeskew = false // already precisely deskewed above!
                    )
                    resultBitmaps.add(Pair(origPage, enhanced))
                }
            }

            // Persist pages into existing or new document
            val docId = targetDocumentId ?: run {
                val prefix = if (bookMode) "Buku" else "DocuScan"
                val title = "$prefix ${SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())}"
                repo.createDocumentFromBitmaps(emptyList(), title)
            }

            val dir = storage.getDocumentDir(docId)
            val existingPages = repo.getDocumentWithPages(docId)?.orderedPages.orEmpty()
            var nextIdx = existingPages.size

            resultBitmaps.forEach { (origBmp, procBmp) ->
                val uid = java.util.UUID.randomUUID().toString().take(8)
                val origFile = storage.saveBitmapToFile(origBmp, File(dir, "orig_$uid.jpg"), Bitmap.CompressFormat.JPEG, 92)
                val procFile = storage.saveBitmapToFile(procBmp, File(dir, "proc_$uid.jpg"), Bitmap.CompressFormat.JPEG, 90)
                origBmp.recycle()
                procBmp.recycle()

                val page = PageEntity(
                    documentId = docId,
                    pageIndex = nextIdx++,
                    originalImagePath = origFile.absolutePath,
                    processedImagePath = procFile.absolutePath,
                    filterType = filter.name
                )
                // Insert via DAO helper on repository
                repo.insertDirectPage(page)
            }
            repo.syncDocumentMetadata(docId)

            // Clean temporary camera capture file
            runCatching { File(imagePath).delete() }

            _messages.emit("Halaman diluruskan & disimpan (${filter.label})")
            onSaved(docId)
        }
    }

    fun createDocumentFromUris(
        uris: List<Uri>,
        title: String? = null,
        folderId: Long? = null,
        autoEnhance: Boolean = true,
        onCreated: (Long) -> Unit = {}
    ) {
        if (uris.isEmpty()) return
        runBusy("Menyimpan & menjernihkan ${uris.size} halaman...") {
            val id = repo.createDocumentFromUris(uris, title, folderId)
            val defaultFilter = runCatching { ScanFilter.valueOf(settings.value.defaultScanFilter) }
                .getOrDefault(ScanFilter.ULTRA_CLEAR)
            if (autoEnhance && defaultFilter != ScanFilter.ORIGINAL) {
                val pages = repo.getDocumentWithPages(id)?.orderedPages.orEmpty()
                withContext(Dispatchers.Default) {
                    pages.forEach { p ->
                        var src = storage.decodeBitmapFromFile(p.originalImagePath, 1680) ?: return@forEach
                        if (defaultFilter == ScanFilter.ULTRA_CLEAR || defaultFilter == ScanFilter.HD_PRINT) {
                            val deskewed = SmartDeskewEngine.deskewBitmapIfNeeded(src)
                            if (deskewed !== src) {
                                src.recycle()
                                src = deskewed
                            }
                        }
                        val processed = FilterEngine.applyFilterAndAdjustments(src, defaultFilter, autoDeskew = false)
                        src.recycle()
                        storage.saveBitmapToFile(processed, File(p.processedImagePath), Bitmap.CompressFormat.JPEG, 90)
                        processed.recycle()
                        repo.updatePage(p.copy(filterType = defaultFilter.name))
                    }
                }
            }
            _messages.emit("Dokumen tersimpan (${uris.size} halaman)")
            onCreated(id)
        }
    }

    fun addPagesToDocument(documentId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        runBusy("Menambahkan ${uris.size} halaman...") {
            repo.addPagesFromUris(documentId, uris)
            _messages.emit("${uris.size} halaman ditambahkan")
        }
    }

    fun importPdfAsDocument(uri: Uri, onCreated: (Long) -> Unit = {}) {
        runBusy("Mengimpor halaman PDF...") {
            val tmp = storage.copyUriToTempFile(uri, "pdf")
            try {
                val bitmaps = PdfEngine.renderPdfToBitmaps(tmp, 1800)
                if (bitmaps.isEmpty()) {
                    _messages.emit("PDF kosong atau tidak didukung")
                    return@runBusy
                }
                val title = "Import PDF ${SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())}"
                val docId = repo.createDocumentFromBitmaps(bitmaps, title)
                bitmaps.forEach { it.recycle() }
                _messages.emit("PDF diimpor (${bitmaps.size} halaman)")
                onCreated(docId)
            } finally {
                tmp.delete()
            }
        }
    }

    fun saveIdCardDocument(
        frontUri: Uri,
        backUri: Uri?,
        watermarkText: String,
        onCreated: (Long) -> Unit
    ) {
        runBusy("Menyusun lembar ID Card A4...") {
            val frontBmp = withContext(Dispatchers.IO) { storage.decodeNormalizedBitmapFromUri(frontUri, 1800) }
                ?: throw IllegalArgumentException("Gagal membaca foto sisi depan")
            val backBmp = backUri?.let {
                withContext(Dispatchers.IO) { storage.decodeNormalizedBitmapFromUri(it, 1800) }
            }
            val composed = withContext(Dispatchers.Default) {
                FilterEngine.composeIdCardSheet(frontBmp, backBmp, watermarkText)
            }
            frontBmp.recycle()
            backBmp?.recycle()

            val title = "ID Card ${SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())}"
            val docId = repo.createDocumentFromBitmaps(listOf(composed), title)
            composed.recycle()
            _messages.emit("Dokumen ID Card berhasil dibuat")
            onCreated(docId)
        }
    }

    fun applyPageEdit(
        page: PageEntity,
        filter: ScanFilter,
        brightness: Float,
        contrast: Float,
        saturation: Float,
        rotationDegrees: Int,
        autoDeskew: Boolean = false,
        applyToAllPages: Boolean = false,
        onDone: () -> Unit = {}
    ) {
        runBusy(if (applyToAllPages) "Menerapkan filter ke semua halaman..." else "Menyimpan perubahan halaman...") {
            val targets = if (applyToAllPages) {
                repo.getDocumentWithPages(page.documentId)?.orderedPages ?: listOf(page)
            } else {
                listOf(page)
            }

            withContext(Dispatchers.Default) {
                targets.forEach { target ->
                    var src = storage.decodeBitmapFromFile(target.originalImagePath, 1680) ?: return@forEach
                    val rot = if (target.id == page.id) rotationDegrees else target.rotationDegrees
                    if (rot % 360 != 0) {
                        val m = android.graphics.Matrix().apply { postRotate(rot.toFloat()) }
                        val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
                        src.recycle()
                        src = rotated
                    }
                    if (autoDeskew || filter == ScanFilter.ULTRA_CLEAR || filter == ScanFilter.HD_PRINT) {
                        val deskewed = SmartDeskewEngine.deskewBitmapIfNeeded(src)
                        if (deskewed !== src) {
                            src.recycle()
                            src = deskewed
                        }
                    }
                    val processed = FilterEngine.applyFilterAndAdjustments(
                        source = src,
                        filter = filter,
                        brightness = brightness,
                        contrast = contrast,
                        saturation = saturation,
                        rotationDegrees = 0,
                        autoDeskew = false
                    )
                    src.recycle()
                    storage.saveBitmapToFile(processed, File(target.processedImagePath), Bitmap.CompressFormat.JPEG, 90)
                    processed.recycle()

                    repo.updatePage(
                        target.copy(
                            filterType = filter.name,
                            brightness = brightness,
                            contrast = contrast,
                            saturation = saturation,
                            rotationDegrees = rot
                        )
                    )
                }
            }
            _messages.emit(if (applyToAllPages) "Filter diterapkan ke semua halaman" else "Halaman diperbarui")
            onDone()
        }
    }

    fun quickRotatePage(page: PageEntity) {
        val nextRot = (page.rotationDegrees + 90) % 360
        val filter = runCatching { ScanFilter.valueOf(page.filterType) }.getOrDefault(ScanFilter.ORIGINAL)
        applyPageEdit(
            page = page,
            filter = filter,
            brightness = page.brightness,
            contrast = page.contrast,
            saturation = page.saturation,
            rotationDegrees = nextRot
        )
    }

    fun applyPerspectiveCrop(
        page: PageEntity,
        tl: PointF,
        tr: PointF,
        br: PointF,
        bl: PointF,
        onDone: () -> Unit = {}
    ) {
        runBusy("Menerapkan koreksi perspektif...") {
            withContext(Dispatchers.Default) {
                val src = storage.decodeBitmapFromFile(page.originalImagePath, 2400)
                    ?: throw IllegalArgumentException("Gagal membuka gambar")
                val warped = FilterEngine.warpPerspective(src, tl, tr, br, bl)
                src.recycle()
                // Replace original with perspective-corrected scan, then re-apply active filter
                storage.saveBitmapToFile(warped, File(page.originalImagePath), Bitmap.CompressFormat.JPEG, 94)
                val filter = runCatching { ScanFilter.valueOf(page.filterType) }.getOrDefault(ScanFilter.ORIGINAL)
                val processed = FilterEngine.applyFilterAndAdjustments(
                    source = warped,
                    filter = filter,
                    brightness = page.brightness,
                    contrast = page.contrast,
                    saturation = page.saturation,
                    rotationDegrees = page.rotationDegrees
                )
                warped.recycle()
                storage.saveBitmapToFile(processed, File(page.processedImagePath), Bitmap.CompressFormat.JPEG, 92)
                processed.recycle()
                repo.updatePage(page)
            }
            _messages.emit("Koreksi perspektif berhasil diterapkan")
            onDone()
        }
    }

    fun applySignatureToPage(
        page: PageEntity,
        signaturePath: String,
        centerXNorm: Float,
        centerYNorm: Float,
        widthNorm: Float,
        onDone: () -> Unit = {}
    ) {
        runBusy("Menempelkan tanda tangan...") {
            withContext(Dispatchers.Default) {
                val pageBmp = storage.decodeBitmapFromFile(page.processedImagePath, 2400)
                    ?: throw IllegalArgumentException("Gagal membaca halaman")
                val sigBmp = storage.decodeBitmapFromFile(signaturePath, 1000)
                    ?: throw IllegalArgumentException("Gagal membaca tanda tangan")
                val merged = FilterEngine.overlaySignature(pageBmp, sigBmp, centerXNorm, centerYNorm, widthNorm)
                pageBmp.recycle()
                sigBmp.recycle()
                storage.saveBitmapToFile(merged, File(page.processedImagePath), Bitmap.CompressFormat.JPEG, 94)
                storage.saveBitmapToFile(merged, File(page.originalImagePath), Bitmap.CompressFormat.JPEG, 94)
                merged.recycle()
                repo.updatePage(page)
            }
            _messages.emit("Tanda tangan berhasil ditempelkan")
            onDone()
        }
    }

    fun runOcrForDocument(documentId: Long, singlePageId: Long? = null, onResult: (String) -> Unit) {
        runBusy("Mengenali teks (OCR Offline)...") {
            val docWithPages = repo.getDocumentWithPages(documentId)
                ?: throw IllegalArgumentException("Dokumen tidak ditemukan")
            val targets = if (singlePageId != null) {
                docWithPages.orderedPages.filter { it.id == singlePageId }
            } else {
                docWithPages.orderedPages
            }
            val results = mutableListOf<String>()
            targets.forEach { page ->
                val text = OcrEngine.recognizeFile(page.processedImagePath)
                repo.updatePage(page.copy(ocrText = text))
                results.add(text)
            }
            val combined = results.joinToString("\n\n--- Halaman Berikutnya ---\n\n")
            onResult(combined)
        }
    }

    fun exportDocumentToPdf(
        documentId: Long,
        config: PdfExportConfig,
        shareImmediately: Boolean = true
    ) {
        runBusy("Membuat PDF...") {
            val docWithPages = repo.getDocumentWithPages(documentId)
                ?: throw IllegalArgumentException("Dokumen tidak ditemukan")
            val paths = docWithPages.orderedPages.map { it.processedImagePath }
            val outFile = storage.createExportFile(docWithPages.document.title, "pdf")
            PdfEngine.createPdfFromImages(paths, outFile, config)
            val sizeKb = outFile.length() / 1024
            _messages.emit("PDF berhasil dibuat (${sizeKb} KB)")
            if (shareImmediately) {
                storage.shareFile(outFile, "application/pdf", "Bagikan PDF")
            } else {
                storage.openFile(outFile, "application/pdf")
            }
        }
    }

    fun createBookSpreadDocument(uris: List<Uri>, onCreated: (Long) -> Unit) {
        if (uris.isEmpty()) return
        runBusy("Memisahkan halaman buku (Mode Buku 2-Halaman)...") {
            val splitBitmaps = mutableListOf<Bitmap>()
            withContext(Dispatchers.Default) {
                uris.forEach { uri ->
                    val bmp = storage.decodeNormalizedBitmapFromUri(uri, 2400) ?: return@forEach
                    val halves = FilterEngine.splitBookSpread(bmp, verticalSplit = bmp.height > bmp.width)
                    bmp.recycle()
                    halves.forEach { half ->
                        val enhanced = FilterEngine.applyFilterAndAdjustments(half, ScanFilter.ULTRA_CLEAR)
                        half.recycle()
                        splitBitmaps.add(enhanced)
                    }
                }
            }
            require(splitBitmaps.isNotEmpty()) { "Gagal memproses foto buku" }
            val title = "Buku ${SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())}"
            val docId = repo.createDocumentFromBitmaps(splitBitmaps, title)
            splitBitmaps.forEach { it.recycle() }
            _messages.emit("Mode Buku selesai (${splitBitmaps.size} halaman dengan Jernih Ultra)")
            onCreated(docId)
        }
    }

    fun applyMarkupToPage(page: PageEntity, markedBitmap: Bitmap, onDone: () -> Unit = {}) {
        runBusy("Menyimpan anotasi halaman...") {
            withContext(Dispatchers.IO) {
                storage.saveBitmapToFile(markedBitmap, File(page.processedImagePath), Bitmap.CompressFormat.JPEG, 92)
                storage.saveBitmapToFile(markedBitmap, File(page.originalImagePath), Bitmap.CompressFormat.JPEG, 92)
                markedBitmap.recycle()
                repo.updatePage(page)
            }
            _messages.emit("Anotasi halaman tersimpan")
            onDone()
        }
    }

    fun exportLongImage(documentId: Long, saveToGallery: Boolean = false) {
        runBusy("Menggabungkan menjadi Gambar Panjang...") {
            val docWithPages = repo.getDocumentWithPages(documentId)
                ?: throw IllegalArgumentException("Dokumen tidak ditemukan")
            val bitmaps = withContext(Dispatchers.IO) {
                docWithPages.orderedPages.mapNotNull { storage.decodeBitmapFromFile(it.processedImagePath, 1200) }
            }
            val stitched = withContext(Dispatchers.Default) {
                FilterEngine.stitchLongImage(bitmaps, 1080)
            }
            bitmaps.forEach { it.recycle() }
            val outFile = storage.createExportFile("${docWithPages.document.title}_Long", "jpg")
            storage.saveBitmapToFile(stitched, outFile, Bitmap.CompressFormat.JPEG, 90)
            stitched.recycle()
            if (saveToGallery) {
                storage.saveImageToPublicGallery(outFile, outFile.nameWithoutExtension)
                _messages.emit("Gambar Panjang disimpan ke Galeri (Pictures/DocuScanPro)")
            } else {
                _messages.emit("Gambar Panjang siap dibagikan")
                storage.shareFile(outFile, "image/jpeg", "Bagikan Gambar Panjang")
            }
        }
    }

    fun createCollageFromDocument(documentId: Long, onCreated: (Long) -> Unit) {
        runBusy("Menyusun Kolase Halaman A4...") {
            val docWithPages = repo.getDocumentWithPages(documentId)
                ?: throw IllegalArgumentException("Dokumen tidak ditemukan")
            val bitmaps = withContext(Dispatchers.IO) {
                docWithPages.orderedPages.take(4)
                    .mapNotNull { storage.decodeBitmapFromFile(it.processedImagePath, 1200) }
            }
            val collage = withContext(Dispatchers.Default) {
                FilterEngine.composeCollageSheet(bitmaps)
            }
            bitmaps.forEach { it.recycle() }
            val title = "Kolase ${docWithPages.document.title}"
            val newId = repo.createDocumentFromBitmaps(listOf(collage), title)
            collage.recycle()
            _messages.emit("Kolase A4 berhasil dibuat")
            onCreated(newId)
        }
    }

    fun saveAllPagesToGallery(documentId: Long) {
        runBusy("Menyimpan halaman ke Galeri...") {
            val docWithPages = repo.getDocumentWithPages(documentId)
                ?: throw IllegalArgumentException("Dokumen tidak ditemukan")
            docWithPages.orderedPages.forEachIndexed { idx, page ->
                val name = "${docWithPages.document.title.replace(Regex("[^a-zA-Z0-9_-]"), "_")}_hal_${idx + 1}"
                storage.saveImageToPublicGallery(File(page.processedImagePath), name)
            }
            _messages.emit("${docWithPages.orderedPages.size} halaman disimpan ke Galeri (Pictures/DocuScanPro)")
        }
    }

    fun saveDocumentPdfToDownloads(documentId: Long, config: PdfExportConfig) {
        runBusy("Menyimpan PDF ke folder Downloads...") {
            val docWithPages = repo.getDocumentWithPages(documentId)
                ?: throw IllegalArgumentException("Dokumen tidak ditemukan")
            val paths = docWithPages.orderedPages.map { it.processedImagePath }
            val outFile = storage.createExportFile(docWithPages.document.title, "pdf")
            PdfEngine.createPdfFromImages(paths, outFile, config)
            storage.savePdfToPublicDownloads(outFile, outFile.nameWithoutExtension)
            val sizeKb = (outFile.length() / 1024).coerceAtLeast(1)
            _messages.emit("PDF tersimpan di Downloads/DocuScanPro (${sizeKb} KB)")
        }
    }

    fun unlockExternalPdf(uri: Uri, password: String) {
        runBusy("Membuka kunci PDF...") {
            val tmp = storage.copyUriToTempFile(uri, "pdf")
            try {
                val outFile = storage.createExportFile("Unlocked_PDF", "pdf")
                PdfEngine.unlockPdf(tmp, password, outFile)
                _messages.emit("Password PDF berhasil dihapus")
                storage.shareFile(outFile, "application/pdf", "Bagikan PDF Tanpa Password")
            } finally {
                tmp.delete()
            }
        }
    }

    fun createPassportPhotoSheet(uri: Uri, ratioW: Float, ratioH: Float, onCreated: (Long) -> Unit) {
        runBusy("Menyusun Lembar Pasfoto ${ratioW.toInt()}×${ratioH.toInt()}...") {
            val src = withContext(Dispatchers.IO) { storage.decodeNormalizedBitmapFromUri(uri, 1680) }
                ?: throw IllegalArgumentException("Gagal membuka foto")
            val sheet = withContext(Dispatchers.Default) {
                FilterEngine.createPassportPhoto(src, ratioW, ratioH)
            }
            src.recycle()
            val title = "Pasfoto ${ratioW.toInt()}x${ratioH.toInt()} ${SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())}"
            val docId = repo.createDocumentFromBitmaps(listOf(sheet), title)
            sheet.recycle()
            _messages.emit("Lembar Pasfoto siap cetak dibuat")
            onCreated(docId)
        }
    }

    fun setDefaultScanFilter(filterName: String) {
        viewModelScope.launch { prefs.setDefaultScanFilter(filterName) }
    }

    fun exportCleanVectorPdf(title: String, text: String) {
        runBusy("Membuat PDF Teks Rapi (Vector)...") {
            val outFile = storage.createExportFile("${title}_Rapi", "pdf")
            PdfEngine.createCleanVectorTextPdf(title, text, outFile)
            val kb = (outFile.length() / 1024).coerceAtLeast(1)
            _messages.emit("PDF Teks Rapi berhasil dibuat (${kb} KB)")
            storage.shareFile(outFile, "application/pdf", "Bagikan PDF Teks Rapi")
        }
    }

    fun exportTextToXlsx(title: String, text: String) {
        runBusy("Membuat file Excel (.xlsx)...") {
            val outFile = storage.createExportFile(title, "xlsx")
            XlsxEngine.exportTextToXlsx(title, text, outFile)
            _messages.emit("File Excel (.xlsx) berhasil dibuat")
            storage.shareFile(
                outFile,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "Bagikan File Excel"
            )
        }
    }

    fun exportTextToDocx(title: String, text: String) {
        runBusy("Membuat file Word (.docx)...") {
            val pages = text.split("\n\n--- Halaman Berikutnya ---\n\n")
            val outFile = storage.createExportFile(title, "docx")
            DocxEngine.exportToDocx(title, pages, outFile)
            _messages.emit("File Word (.docx) berhasil dibuat")
            storage.shareFile(
                outFile,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "Bagikan File Word"
            )
        }
    }

    fun exportTextToTxt(title: String, text: String) {
        runBusy("Membuat file teks (.txt)...") {
            val pages = text.split("\n\n--- Halaman Berikutnya ---\n\n")
            val outFile = storage.createExportFile(title, "txt")
            DocxEngine.exportToTxt(title, pages, outFile)
            _messages.emit("File teks (.txt) berhasil dibuat")
            storage.shareFile(outFile, "text/plain", "Bagikan File Teks")
        }
    }

    fun sharePageAsImage(page: PageEntity) {
        storage.shareFile(File(page.processedImagePath), "image/jpeg", "Bagikan Gambar")
    }

    // --- PDF Toolkit Operations ---

    fun mergeExternalPdfs(uris: List<Uri>) {
        runBusy("Menggabungkan ${uris.size} file PDF...") {
            val temps = uris.map { storage.copyUriToTempFile(it, "pdf") }
            try {
                val outFile = storage.createExportFile("Merged_PDF", "pdf")
                PdfEngine.mergePdfs(temps, outFile)
                _messages.emit("Berhasil menggabungkan ${uris.size} PDF")
                storage.shareFile(outFile, "application/pdf", "Bagikan PDF Gabungan")
            } finally {
                temps.forEach { it.delete() }
            }
        }
    }

    fun splitExternalPdf(uri: Uri, pageRangeSpec: String) {
        runBusy("Memisahkan halaman PDF...") {
            val tmp = storage.copyUriToTempFile(uri, "pdf")
            try {
                val total = PdfEngine.getPdfPageCount(tmp)
                val pages = PdfEngine.parsePageRangeSpec(pageRangeSpec, total)
                require(pages.isNotEmpty()) { "Rentang tidak valid. PDF memiliki $total halaman." }
                val outFile = storage.createExportFile("Split_PDF", "pdf")
                PdfEngine.splitPdf(tmp, pages, outFile)
                _messages.emit("Berhasil memisahkan ${pages.size} halaman")
                storage.shareFile(outFile, "application/pdf", "Bagikan PDF Hasil Pisah")
            } finally {
                tmp.delete()
            }
        }
    }

    fun encryptExternalPdf(uri: Uri, password: String) {
        runBusy("Mengenkripsi PDF (AES-128)...") {
            val tmp = storage.copyUriToTempFile(uri, "pdf")
            try {
                val outFile = storage.createExportFile("Locked_PDF", "pdf")
                PdfEngine.encryptPdf(tmp, password, outFile)
                _messages.emit("PDF berhasil dikunci dengan password")
                storage.shareFile(outFile, "application/pdf", "Bagikan PDF Terkunci")
            } finally {
                tmp.delete()
            }
        }
    }

    fun watermarkExternalPdf(uri: Uri, watermarkText: String) {
        runBusy("Menambahkan watermark ke PDF...") {
            val tmp = storage.copyUriToTempFile(uri, "pdf")
            try {
                val outFile = storage.createExportFile("Watermarked_PDF", "pdf")
                PdfEngine.addWatermarkToPdf(tmp, watermarkText, 0.25f, outFile)
                _messages.emit("Watermark berhasil ditambahkan")
                storage.shareFile(outFile, "application/pdf", "Bagikan PDF Watermark")
            } finally {
                tmp.delete()
            }
        }
    }

    fun compressExternalPdf(uri: Uri, quality: ExportQuality) {
        runBusy("Mengompresi PDF...") {
            val tmp = storage.copyUriToTempFile(uri, "pdf")
            try {
                val origKb = tmp.length() / 1024
                val outFile = storage.createExportFile("Compressed_PDF", "pdf")
                PdfEngine.compressPdf(tmp, quality, outFile)
                val newKb = outFile.length() / 1024
                _messages.emit("PDF dikompres: ${origKb} KB → ${newKb} KB")
                storage.shareFile(outFile, "application/pdf", "Bagikan PDF Kompres")
            } finally {
                tmp.delete()
            }
        }
    }

    fun convertPdfToWord(uri: Uri) {
        runBusy("Mengekstrak teks PDF ke Word (.docx)...") {
            val tmp = storage.copyUriToTempFile(uri, "pdf")
            try {
                var extracted = runCatching { PdfEngine.extractTextFromPdf(tmp) }.getOrDefault("")
                if (extracted.isBlank()) {
                    // Fallback to offline OCR if PDF is scanned images!
                    val bitmaps = PdfEngine.renderPdfToBitmaps(tmp, 1600)
                    val ocrList = bitmaps.map { bmp ->
                        val t = OcrEngine.recognizeBitmap(bmp)
                        bmp.recycle()
                        t
                    }
                    val outFile = storage.createExportFile("PDF_to_Word", "docx")
                    DocxEngine.exportToDocx("Dokumen Konversi", ocrList, outFile)
                    _messages.emit("PDF hasil scan berhasil dikonversi ke Word via OCR")
                    storage.shareFile(
                        outFile,
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "Bagikan File Word"
                    )
                } else {
                    val outFile = storage.createExportFile("PDF_to_Word", "docx")
                    DocxEngine.exportToDocx("Dokumen Konversi", listOf(extracted), outFile)
                    _messages.emit("PDF berhasil dikonversi ke Word (.docx)")
                    storage.shareFile(
                        outFile,
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "Bagikan File Word"
                    )
                }
            } finally {
                tmp.delete()
            }
        }
    }

    // --- Document & Folder Management ---

    fun renameDocument(documentId: Long, newTitle: String) {
        viewModelScope.launch {
            repo.renameDocument(documentId, newTitle)
            _messages.emit("Nama dokumen diubah")
        }
    }

    fun toggleFavorite(documentId: Long) {
        viewModelScope.launch { repo.toggleFavorite(documentId) }
    }

    fun moveDocumentToFolder(documentId: Long, folderId: Long?) {
        viewModelScope.launch {
            repo.moveDocumentToFolder(documentId, folderId)
            _messages.emit("Dokumen dipindahkan")
        }
    }

    fun moveToTrash(documentId: Long) {
        viewModelScope.launch {
            repo.moveToTrash(documentId)
            _messages.emit("Dokumen dipindahkan ke Sampah")
        }
    }

    fun restoreFromTrash(documentId: Long) {
        viewModelScope.launch {
            repo.restoreFromTrash(documentId)
            _messages.emit("Dokumen dipulihkan")
        }
    }

    fun permanentlyDeleteDocument(documentId: Long) {
        viewModelScope.launch {
            repo.permanentlyDeleteDocument(documentId)
            _messages.emit("Dokumen dihapus permanen")
        }
    }

    fun deletePage(page: PageEntity) {
        viewModelScope.launch {
            repo.deletePage(page)
            _messages.emit("Halaman dihapus")
        }
    }

    fun movePage(documentId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch { repo.movePage(documentId, fromIndex, toIndex) }
    }

    fun createFolder(name: String, colorHex: Long) {
        viewModelScope.launch {
            if (name.isNotBlank()) {
                repo.createFolder(name, colorHex)
                _messages.emit("Folder \"$name\" dibuat")
            }
        }
    }

    fun deleteFolder(folder: FolderEntity) {
        viewModelScope.launch {
            repo.deleteFolder(folder)
            _messages.emit("Folder dihapus")
        }
    }

    fun saveSignature(name: String, bitmap: Bitmap) {
        viewModelScope.launch {
            repo.saveSignature(name.ifBlank { "Tanda Tangan" }, bitmap)
            _messages.emit("Tanda tangan disimpan")
        }
    }

    fun deleteSignature(signature: SignatureEntity) {
        viewModelScope.launch {
            repo.deleteSignature(signature)
            _messages.emit("Tanda tangan dihapus")
        }
    }

    fun saveQrScan(rawValue: String, formatName: String) {
        viewModelScope.launch { repo.addQrHistory(rawValue, formatName) }
    }

    fun clearQrHistory() {
        viewModelScope.launch {
            repo.clearQrHistory()
            _messages.emit("Riwayat QR dibersihkan")
        }
    }

    // --- Settings ---

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun setAppLock(enabled: Boolean, pin: String? = null) {
        viewModelScope.launch { prefs.setAppLock(enabled, pin) }
    }

    fun setDefaultPageSize(size: PdfPageSize) {
        viewModelScope.launch { prefs.setDefaultPageSize(size) }
    }

    fun setDefaultQuality(quality: ExportQuality) {
        viewModelScope.launch { prefs.setDefaultQuality(quality) }
    }

    fun toggleGridView() {
        viewModelScope.launch { prefs.setGridViewEnabled(!settings.value.gridViewEnabled) }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { storage.clearCacheAndExports() }
            _messages.emit("Cache & file ekspor sementara dibersihkan")
        }
    }
}
