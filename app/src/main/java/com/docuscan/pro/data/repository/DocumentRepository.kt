package com.docuscan.pro.data.repository

import android.graphics.Bitmap
import android.net.Uri
import com.docuscan.pro.data.db.AppDatabase
import com.docuscan.pro.data.db.DocumentEntity
import com.docuscan.pro.data.db.DocumentWithPages
import com.docuscan.pro.data.db.FolderEntity
import com.docuscan.pro.data.db.PageEntity
import com.docuscan.pro.data.db.QrHistoryEntity
import com.docuscan.pro.data.db.SignatureEntity
import com.docuscan.pro.data.storage.FileStorageManager
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class DocumentRepository(
    private val db: AppDatabase,
    val storage: FileStorageManager
) {
    private val docDao = db.documentDao()
    private val folderDao = db.folderDao()
    private val sigDao = db.signatureDao()
    private val qrDao = db.qrHistoryDao()

    fun observeActiveDocuments(): Flow<List<DocumentEntity>> = docDao.observeActiveDocuments()
    fun observeFavoriteDocuments(): Flow<List<DocumentEntity>> = docDao.observeFavoriteDocuments()
    fun observeTrashedDocuments(): Flow<List<DocumentEntity>> = docDao.observeTrashedDocuments()
    fun observeDocumentsInFolder(folderId: Long): Flow<List<DocumentEntity>> =
        docDao.observeDocumentsInFolder(folderId)

    fun observeDocumentWithPages(documentId: Long): Flow<DocumentWithPages?> =
        docDao.observeDocumentWithPages(documentId)

    fun observeFolders(): Flow<List<FolderEntity>> = folderDao.observeFolders()
    fun observeSignatures(): Flow<List<SignatureEntity>> = sigDao.observeSignatures()
    fun observeQrHistory(): Flow<List<QrHistoryEntity>> = qrDao.observeHistory()

    suspend fun getDocumentWithPages(documentId: Long): DocumentWithPages? =
        docDao.getDocumentWithPages(documentId)

    suspend fun getPageById(pageId: Long): PageEntity? = docDao.getPageById(pageId)

    suspend fun createDocumentFromUris(
        uris: List<Uri>,
        title: String? = null,
        folderId: Long? = null
    ): Long {
        val defaultTitle = title?.takeIf { it.isNotBlank() }
            ?: "DocuScan ${SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())}"
        val now = System.currentTimeMillis()
        val docId = docDao.insertDocument(
            DocumentEntity(
                title = defaultTitle,
                folderId = folderId,
                createdAt = now,
                updatedAt = now
            )
        )
        addPagesFromUris(docId, uris)
        return docId
    }

    suspend fun createDocumentFromBitmaps(
        bitmaps: List<Bitmap>,
        title: String,
        folderId: Long? = null
    ): Long {
        val now = System.currentTimeMillis()
        val docId = docDao.insertDocument(
            DocumentEntity(
                title = title,
                folderId = folderId,
                createdAt = now,
                updatedAt = now
            )
        )
        val dir = storage.getDocumentDir(docId)
        val pages = bitmaps.mapIndexed { idx, bmp ->
            val uid = UUID.randomUUID().toString().take(8)
            val orig = storage.saveBitmapToFile(bmp, File(dir, "orig_$uid.jpg"))
            val proc = File(dir, "proc_$uid.jpg")
            orig.copyTo(proc, overwrite = true)
            PageEntity(
                documentId = docId,
                pageIndex = idx,
                originalImagePath = orig.absolutePath,
                processedImagePath = proc.absolutePath
            )
        }
        docDao.insertPages(pages)
        syncDocumentMetadata(docId)
        return docId
    }

    suspend fun addPagesFromUris(documentId: Long, uris: List<Uri>) {
        val existing = docDao.getPagesForDocument(documentId)
        val startIdx = existing.size
        val newPages = uris.mapIndexed { offset, uri ->
            val (orig, proc) = storage.copyUriToDocumentPage(uri, documentId)
            PageEntity(
                documentId = documentId,
                pageIndex = startIdx + offset,
                originalImagePath = orig.absolutePath,
                processedImagePath = proc.absolutePath
            )
        }
        docDao.insertPages(newPages)
        syncDocumentMetadata(documentId)
    }

    suspend fun insertDirectPage(page: PageEntity): Long = docDao.insertPage(page)

    suspend fun updatePage(page: PageEntity) {
        docDao.updatePage(page)
        syncDocumentMetadata(page.documentId)
    }

    suspend fun deletePage(page: PageEntity) {
        File(page.originalImagePath).delete()
        File(page.processedImagePath).delete()
        docDao.deletePage(page)
        val remaining = docDao.getPagesForDocument(page.documentId)
            .mapIndexed { idx, item -> item.copy(pageIndex = idx) }
        docDao.updatePages(remaining)
        syncDocumentMetadata(page.documentId)
    }

    suspend fun movePage(documentId: Long, fromIndex: Int, toIndex: Int) {
        val list = docDao.getPagesForDocument(documentId).toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        val updated = list.mapIndexed { idx, p -> p.copy(pageIndex = idx) }
        docDao.updatePages(updated)
        syncDocumentMetadata(documentId)
    }

    suspend fun renameDocument(documentId: Long, newTitle: String) {
        val doc = docDao.getDocumentById(documentId) ?: return
        docDao.updateDocument(doc.copy(title = newTitle.trim(), updatedAt = System.currentTimeMillis()))
    }

    suspend fun toggleFavorite(documentId: Long) {
        val doc = docDao.getDocumentById(documentId) ?: return
        docDao.updateDocument(doc.copy(isFavorite = !doc.isFavorite))
    }

    suspend fun moveDocumentToFolder(documentId: Long, folderId: Long?) {
        val doc = docDao.getDocumentById(documentId) ?: return
        docDao.updateDocument(doc.copy(folderId = folderId, updatedAt = System.currentTimeMillis()))
    }

    suspend fun moveToTrash(documentId: Long) {
        val doc = docDao.getDocumentById(documentId) ?: return
        docDao.updateDocument(doc.copy(isTrashed = true, updatedAt = System.currentTimeMillis()))
    }

    suspend fun restoreFromTrash(documentId: Long) {
        val doc = docDao.getDocumentById(documentId) ?: return
        docDao.updateDocument(doc.copy(isTrashed = false, updatedAt = System.currentTimeMillis()))
    }

    suspend fun permanentlyDeleteDocument(documentId: Long) {
        val doc = docDao.getDocumentById(documentId) ?: return
        storage.deleteDocumentFiles(documentId)
        docDao.deleteDocument(doc)
    }

    suspend fun emptyTrash() {
        val trashed = db.documentDao()
        // Delete files for trashed docs via individual queries or keep clean
        trashed.emptyTrash()
    }

    suspend fun syncDocumentMetadata(documentId: Long) {
        val doc = docDao.getDocumentById(documentId) ?: return
        val pages = docDao.getPagesForDocument(documentId)
        val combinedOcr = pages.mapNotNull { it.ocrText.takeIf { t -> t.isNotBlank() } }
            .joinToString("\n")
            .take(500)
        docDao.updateDocument(
            doc.copy(
                coverPath = pages.firstOrNull()?.processedImagePath,
                pageCount = pages.size,
                ocrSummary = combinedOcr,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun createFolder(name: String, colorHex: Long): Long =
        folderDao.insertFolder(FolderEntity(name = name.trim(), colorHex = colorHex))

    suspend fun deleteFolder(folder: FolderEntity) = folderDao.deleteFolder(folder)

    suspend fun saveSignature(name: String, bitmap: Bitmap): SignatureEntity {
        val file = storage.createSignatureFile()
        storage.saveBitmapToFile(bitmap, file, Bitmap.CompressFormat.PNG, 100)
        val entity = SignatureEntity(name = name, imagePath = file.absolutePath)
        val id = sigDao.insertSignature(entity)
        return entity.copy(id = id)
    }

    suspend fun deleteSignature(signature: SignatureEntity) {
        File(signature.imagePath).delete()
        sigDao.deleteSignature(signature)
    }

    suspend fun addQrHistory(rawValue: String, formatName: String) {
        qrDao.insert(QrHistoryEntity(rawValue = rawValue, formatName = formatName))
    }

    suspend fun clearQrHistory() = qrDao.clearAll()
}
