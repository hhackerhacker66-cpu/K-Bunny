package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppPreferences
import com.example.data.model.AppThemeMode
import com.example.data.model.ColorMode
import com.example.data.model.PaperSize
import com.example.data.model.PrintQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.gopiSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gopi_print_preferences"
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CUSTOM_ACCENT = longPreferencesKey("custom_accent_argb")
        val LANGUAGE = stringPreferencesKey("language_code")
        val DEFAULT_PAPER = stringPreferencesKey("default_paper_size")
        val DEFAULT_QUALITY = stringPreferencesKey("default_print_quality")
        val DEFAULT_PRINTER = stringPreferencesKey("default_printer_id")
        val LAST_USED_PRINTER = stringPreferencesKey("last_used_printer_id")
        val AUTO_RETRY = booleanPreferencesKey("auto_retry_recoverable")
        val DUPLICATE_DETECT = booleanPreferencesKey("duplicate_print_detection")
        val SOUND_NOTIFS = booleanPreferencesKey("sound_notifications")
        val PRINT_NOTIFS = booleanPreferencesKey("print_notifications")
        val SCANNER_DPI = intPreferencesKey("scanner_default_dpi")
        val SCANNER_COLOR = stringPreferencesKey("scanner_default_color")
        val AUTO_CLEAR_TEMP = booleanPreferencesKey("auto_clear_temp")
        val STRICT_OFFLINE = booleanPreferencesKey("strict_offline")
        val AUTO_PRINT_SHOP_NAME = stringPreferencesKey("auto_print_shop_name")
        val AUTO_PRINT_BW_PRICE = doublePreferencesKey("auto_print_bw_price")
        val AUTO_PRINT_COLOR_PRICE = doublePreferencesKey("auto_print_color_price")
        val AUTO_PRINT_PASSPORT_PRICE = doublePreferencesKey("auto_print_passport_price")
        val AUTO_PRINT_ID_PRICE = doublePreferencesKey("auto_print_id_price")
    }

    private fun readFrom(prefs: Preferences): AppPreferences = AppPreferences(
        themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
            ?: AppThemeMode.CLASSIC,
        customAccentArgb = prefs[Keys.CUSTOM_ACCENT] ?: 0xFF0E7490,
        languageCode = prefs[Keys.LANGUAGE] ?: "en",
        defaultPaperSize = prefs[Keys.DEFAULT_PAPER]?.let { runCatching { PaperSize.valueOf(it) }.getOrNull() }
            ?: PaperSize.A4,
        defaultPrintQuality = prefs[Keys.DEFAULT_QUALITY]?.let { runCatching { PrintQuality.valueOf(it) }.getOrNull() }
            ?: PrintQuality.NORMAL,
        defaultPrinterId = prefs[Keys.DEFAULT_PRINTER] ?: "",
        lastUsedPrinterId = prefs[Keys.LAST_USED_PRINTER] ?: "",
        autoRetryRecoverable = prefs[Keys.AUTO_RETRY] ?: true,
        duplicatePrintDetection = prefs[Keys.DUPLICATE_DETECT] ?: true,
        soundNotifications = prefs[Keys.SOUND_NOTIFS] ?: true,
        printNotifications = prefs[Keys.PRINT_NOTIFS] ?: true,
        scannerDefaultDpi = prefs[Keys.SCANNER_DPI] ?: 300,
        scannerDefaultColorMode = prefs[Keys.SCANNER_COLOR]?.let { runCatching { ColorMode.valueOf(it) }.getOrNull() }
            ?: ColorMode.COLOR,
        autoClearTempFiles = prefs[Keys.AUTO_CLEAR_TEMP] ?: true,
        privacyStrictOffline = prefs[Keys.STRICT_OFFLINE] ?: true,
        autoPrintShopName = prefs[Keys.AUTO_PRINT_SHOP_NAME] ?: "",
        autoPrintBwPagePrice = prefs[Keys.AUTO_PRINT_BW_PRICE] ?: 2.0,
        autoPrintColorPagePrice = prefs[Keys.AUTO_PRINT_COLOR_PRICE] ?: 10.0,
        autoPrintPassportPrice = prefs[Keys.AUTO_PRINT_PASSPORT_PRICE] ?: 50.0,
        autoPrintIdCardPrice = prefs[Keys.AUTO_PRINT_ID_PRICE] ?: 30.0
    )

    val preferencesFlow: Flow<AppPreferences> = context.gopiSettingsDataStore.data.map(::readFrom)

    suspend fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        context.gopiSettingsDataStore.edit { prefs ->
            val updated = transform(readFrom(prefs))
            prefs[Keys.THEME_MODE] = updated.themeMode.name
            prefs[Keys.CUSTOM_ACCENT] = updated.customAccentArgb
            prefs[Keys.LANGUAGE] = updated.languageCode
            prefs[Keys.DEFAULT_PAPER] = updated.defaultPaperSize.name
            prefs[Keys.DEFAULT_QUALITY] = updated.defaultPrintQuality.name
            prefs[Keys.DEFAULT_PRINTER] = updated.defaultPrinterId
            prefs[Keys.LAST_USED_PRINTER] = updated.lastUsedPrinterId
            prefs[Keys.AUTO_RETRY] = updated.autoRetryRecoverable
            prefs[Keys.DUPLICATE_DETECT] = updated.duplicatePrintDetection
            prefs[Keys.SOUND_NOTIFS] = updated.soundNotifications
            prefs[Keys.PRINT_NOTIFS] = updated.printNotifications
            prefs[Keys.SCANNER_DPI] = updated.scannerDefaultDpi
            prefs[Keys.SCANNER_COLOR] = updated.scannerDefaultColorMode.name
            prefs[Keys.AUTO_CLEAR_TEMP] = updated.autoClearTempFiles
            prefs[Keys.STRICT_OFFLINE] = updated.privacyStrictOffline
            prefs[Keys.AUTO_PRINT_SHOP_NAME] = updated.autoPrintShopName.trim()
            prefs[Keys.AUTO_PRINT_BW_PRICE] = updated.autoPrintBwPagePrice
            prefs[Keys.AUTO_PRINT_COLOR_PRICE] = updated.autoPrintColorPagePrice
            prefs[Keys.AUTO_PRINT_PASSPORT_PRICE] = updated.autoPrintPassportPrice
            prefs[Keys.AUTO_PRINT_ID_PRICE] = updated.autoPrintIdCardPrice
        }
    }
}
