package app.grabyt.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** Snapshot of all SPEC §5 settings. Defaults apply when a key is absent. */
data class AppSettings(
    val defaultFormat: String = "video",
    val defaultQuality: String = "720p",
    val autoDownloadOnShare: Boolean = false,
    val wifiOnly: Boolean = false,
    val saveLocation: String = "Movies/GrabYT",
    val safTreeUri: String? = null,
    val engineChannel: String = "stable",
    val engineVersion: String? = null,
)

private val Context.grabytDataStore: DataStore<Preferences> by preferencesDataStore(name = "grabyt_settings")

/** Preferences DataStore wrapper exposing every key from SPEC §5 with exact key names. */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.grabytDataStore

    private object Keys {
        val defaultFormat = stringPreferencesKey("default_format")
        val defaultQuality = stringPreferencesKey("default_quality")
        val autoDownloadOnShare = booleanPreferencesKey("auto_download_on_share")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val saveLocation = stringPreferencesKey("save_location")
        val safTreeUri = stringPreferencesKey("saftree_uri")
        val engineChannel = stringPreferencesKey("engine_channel")
        val engineVersion = stringPreferencesKey("engine_version")
    }

    val settings: Flow<AppSettings> = store.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { prefs ->
            val defaults = AppSettings()
            AppSettings(
                defaultFormat = prefs[Keys.defaultFormat] ?: defaults.defaultFormat,
                defaultQuality = prefs[Keys.defaultQuality] ?: defaults.defaultQuality,
                autoDownloadOnShare = prefs[Keys.autoDownloadOnShare] ?: defaults.autoDownloadOnShare,
                wifiOnly = prefs[Keys.wifiOnly] ?: defaults.wifiOnly,
                saveLocation = prefs[Keys.saveLocation] ?: defaults.saveLocation,
                safTreeUri = prefs[Keys.safTreeUri],
                engineChannel = prefs[Keys.engineChannel] ?: defaults.engineChannel,
                engineVersion = prefs[Keys.engineVersion],
            )
        }

    suspend fun setDefaultFormat(value: String) {
        if (value != "video" && value != "audio") return
        store.edit { it[Keys.defaultFormat] = value }
    }

    suspend fun setDefaultQuality(value: String) {
        if (value !in VALID_QUALITIES) return
        store.edit { it[Keys.defaultQuality] = value }
    }

    suspend fun setAutoDownloadOnShare(value: Boolean) = store.edit { it[Keys.autoDownloadOnShare] = value }

    suspend fun setWifiOnly(value: Boolean) = store.edit { it[Keys.wifiOnly] = value }

    suspend fun setSaveLocation(value: String) {
        if (value != SAVE_VIDEO && value != SAVE_AUDIO) return
        store.edit { it[Keys.saveLocation] = value }
    }

    suspend fun setSafTreeUri(value: String?) = store.edit { prefs ->
        if (value.isNullOrBlank()) prefs.remove(Keys.safTreeUri) else prefs[Keys.safTreeUri] = value
    }

    /** Fixed to "stable"; ignores any other channel (SEC-UPD-1). */
    suspend fun setEngineChannel(value: String) {
        if (value != "stable") return
        store.edit { it[Keys.engineChannel] = value }
    }

    suspend fun setEngineVersion(value: String?) = store.edit { prefs ->
        if (value.isNullOrBlank()) prefs.remove(Keys.engineVersion) else prefs[Keys.engineVersion] = value
    }

    companion object {
        val VALID_QUALITIES = listOf("1080p", "720p", "480p", "360p", "m4a", "mp3")
        const val SAVE_VIDEO = "Movies/GrabYT"
        const val SAVE_AUDIO = "Music/GrabYT"
        const val CHANNEL_STABLE = "stable"
    }
}
