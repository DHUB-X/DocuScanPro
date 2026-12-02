package com.docuscan.pro.data.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class FileStorageManager(private val context: Context) {

    val documentsDir: File
        get() = File(context.filesDir, "documents").apply { if (!exists()) mkdirs() }

    val exportsDir: File
        get() = File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }

    val signaturesDir: File
        get() = File(context.filesDir, "signatures").apply { if (!exists()) mkdirs() }

    fun getDocumentDir(documentId: Long): File =
        File(documentsDir, "doc_$documentId").apply { if (!exists()) mkdirs() }

    suspend fun saveBitmapToFile(
        bitmap: Bitmap,
        destFile: File,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int = 92
    ): File = withContext(Dispatchers.IO) {
        destFile.parentFile?.mkdirs()
        FileOutputStream(destFile).use { out ->
            bitmap.compress(format, quality, out)
        }
        destFile
    }

    suspend fun copyUriToDocumentPage(uri: Uri, documentId: Long): Pair<File, File> =
        withContext(Dispatchers.IO) {
            val dir = getDocumentDir(documentId)
            val uid = UUID.randomUUID().toString().take(8)
            val originalFile = File(dir, "orig_$uid.jpg")
            val processedFile = File(dir, "proc_$uid.jpg")

            val bitmap = decodeNormalizedBitmapFromUri(uri)
                ?: throw IllegalArgumentException("Gagal membaca gambar dari URI")

            FileOutputStream(originalFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
            }
            originalFile.copyTo(processedFile, overwrite = true)
            bitmap.recycle()
            Pair(originalFile, processedFile)
        }

    suspend fun copyUriToTempFile(uri: Uri, extension: String = "pdf"): File =
        withContext(Dispatchers.IO) {
            val tempFile = File(context.cacheDir, "tmp_${UUID.randomUUID().toString().take(8)}.$extension")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalArgumentException("Tidak dapat membuka file")
            tempFile
        }

    fun decodeNormalizedBitmapFromUri(uri: Uri, maxDim: Int = 1680): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDim)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use {
            runCatching {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL

        return rotateForExif(raw, orientation)
    }

    fun decodeBitmapFromFile(path: String, maxDim: Int = 1680): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, boundsOpts)
        val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDim)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeFile(path, decodeOpts) ?: return null
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return rotateForExif(raw, orientation)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        var w = width
        var h = height
        while (w > maxDim || h > maxDim) {
            w /= 2
            h /= 2
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun rotateForExif(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }

    fun createExportFile(baseName: String, extension: String): File {
        val safeName = baseName.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim().ifBlank { "DocuScan" }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(exportsDir, "${safeName}_$timestamp.$extension")
    }

    fun createSignatureFile(): File {
        val uid = UUID.randomUUID().toString().take(8)
        return File(signaturesDir, "sig_$uid.png")
    }

    fun getShareUri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun shareFile(file: File, mimeType: String, title: String = "Bagikan Dokumen") {
        val uri = getShareUri(file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun openFile(file: File, mimeType: String) {
        val uri = getShareUri(file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { shareFile(file, mimeType, "Buka dengan aplikasi") }
    }

    suspend fun saveImageToPublicGallery(sourceFile: File, displayName: String): Boolean =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "$displayName.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DocuScanPro")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { it.copyTo(out) }
                }
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "DocuScanPro"
                ).apply { mkdirs() }
                sourceFile.copyTo(File(dir, "$displayName.jpg"), overwrite = true)
                true
            }
        }

    suspend fun savePdfToPublicDownloads(sourceFile: File, displayName: String): Boolean =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "$displayName.pdf")
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DocuScanPro")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { it.copyTo(out) }
                }
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "DocuScanPro"
                ).apply { mkdirs() }
                sourceFile.copyTo(File(dir, "$displayName.pdf"), overwrite = true)
                true
            }
        }

    fun deleteDocumentFiles(documentId: Long) {
        File(documentsDir, "doc_$documentId").deleteRecursively()
    }

    fun calculateStorageBytes(): Long {
        fun dirSize(dir: File): Long =
            dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return dirSize(documentsDir) + dirSize(exportsDir) + dirSize(signaturesDir) + dirSize(context.cacheDir)
    }

    fun clearCacheAndExports() {
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        exportsDir.listFiles()?.forEach { it.deleteRecursively() }
    }
}
