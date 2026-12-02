package com.docuscan.pro.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object OcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun recognizeBitmap(bitmap: Bitmap): String = withContext(Dispatchers.Default) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val result = recognizer.process(image).await()
        result.text.trim()
    }

    suspend fun recognizeFile(imagePath: String): String = withContext(Dispatchers.IO) {
        val bmp = BitmapFactory.decodeFile(imagePath)
            ?: throw IllegalArgumentException("Gagal membuka gambar untuk OCR")
        try {
            recognizeBitmap(bmp)
        } finally {
            bmp.recycle()
        }
    }
}
