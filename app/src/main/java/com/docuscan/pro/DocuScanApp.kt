package com.docuscan.pro

import android.app.Application
import com.docuscan.pro.data.db.AppDatabase
import com.docuscan.pro.data.prefs.AppPreferences
import com.docuscan.pro.data.repository.DocumentRepository
import com.docuscan.pro.data.storage.FileStorageManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class DocuScanApp : Application() {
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
        PDFBoxResourceLoader.init(applicationContext)
        database = AppDatabase.getInstance(this)
        storage = FileStorageManager(this)
        preferences = AppPreferences(this)
        repository = DocumentRepository(database, storage)
    }
}
