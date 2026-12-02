package com.docuscan.pro

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.docuscan.pro.data.db.AppDatabase
import com.docuscan.pro.data.prefs.AppPreferences
import com.docuscan.pro.data.repository.DocumentRepository
import com.docuscan.pro.data.storage.FileStorageManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DocuScanApp : Application(), ImageLoaderFactory {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set
    lateinit var storage: FileStorageManager
        private set
    lateinit var preferences: AppPreferences
        private set
    lateinit var repository: DocumentRepository
        private set

    override fun onCreate() {
        super.onCreate()
        // Init PDFBox off the main thread so cold app launch is instant
        appScope.launch {
            PDFBoxResourceLoader.init(applicationContext)
        }
        database = AppDatabase.getInstance(this)
        storage = FileStorageManager(this)
        preferences = AppPreferences(this)
        repository = DocumentRepository(database, storage)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .allowRgb565(true)
            .crossfade(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(32L * 1024 * 1024)
                    .build()
            }
            .build()
    }
}
