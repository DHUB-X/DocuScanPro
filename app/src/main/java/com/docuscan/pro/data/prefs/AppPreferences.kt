package com.docuscan.pro.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "docuscan_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class PdfPageSize(val label: String) {
    AUTO("Otomatis (Sesuai Scan)"),
    A4("A4 (210 × 297 mm)"),
    LETTER("Letter (8.5 × 11 in)"),
    LEGAL("Legal (8.5 × 14 in)")
}
enum class ExportQuality(val label: String, val jpegQuality: Int, val maxDimension: Int) {
    HIGH("Tinggi (HD)", 92, 2480),
    MEDIUM("Sedang (Seimbang)", 78, 1754),
    LOW("Rendah (Kecil)", 60, 1240),
    ULTRA_COMPACT("Super Kompres", 42, 960)
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appLockEnabled: Boolean = false,
    val pinCode: String = "",
    val defaultPageSize: PdfPageSize = PdfPageSize.A4,
    val defaultQuality: ExportQuality = ExportQuality.HIGH,
    val defaultScanFilter: String = "ULTRA_CLEAR",
    val gridViewEnabled: Boolean = false
)

class AppPreferences(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val PIN_CODE = stringPreferencesKey("pin_code")
        val DEFAULT_PAGE_SIZE = stringPreferencesKey("default_page_size")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val DEFAULT_SCAN_FILTER = stringPreferencesKey("default_scan_filter")
        val GRID_VIEW_ENABLED = booleanPreferencesKey("grid_view_enabled")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            themeMode = runCatching { ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: "SYSTEM") }
                .getOrDefault(ThemeMode.SYSTEM),
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            pinCode = prefs[Keys.PIN_CODE] ?: "",
            defaultPageSize = runCatching { PdfPageSize.valueOf(prefs[Keys.DEFAULT_PAGE_SIZE] ?: "A4") }
                .getOrDefault(PdfPageSize.A4),
            defaultQuality = runCatching { ExportQuality.valueOf(prefs[Keys.DEFAULT_QUALITY] ?: "HIGH") }
                .getOrDefault(ExportQuality.HIGH),
            defaultScanFilter = prefs[Keys.DEFAULT_SCAN_FILTER] ?: "ULTRA_CLEAR",
            gridViewEnabled = prefs[Keys.GRID_VIEW_ENABLED] ?: false
        )
    }

    suspend fun setDefaultScanFilter(filterName: String) {
        context.dataStore.edit { it[Keys.DEFAULT_SCAN_FILTER] = filterName }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAppLock(enabled: Boolean, pinCode: String? = null) {
        context.dataStore.edit {
            it[Keys.APP_LOCK_ENABLED] = enabled
            if (pinCode != null) it[Keys.PIN_CODE] = pinCode
        }
    }

    suspend fun setDefaultPageSize(size: PdfPageSize) {
        context.dataStore.edit { it[Keys.DEFAULT_PAGE_SIZE] = size.name }
    }

    suspend fun setDefaultQuality(quality: ExportQuality) {
        context.dataStore.edit { it[Keys.DEFAULT_QUALITY] = quality.name }
    }

    suspend fun setGridViewEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GRID_VIEW_ENABLED] = enabled }
    }
}
