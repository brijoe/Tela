package app.tela.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.tela.core.model.AppSettings
import app.tela.core.model.CastQuality
import app.tela.core.model.TvDevice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "tela")

class SettingsStore(context: Context) {

    private val store = context.applicationContext.dataStore

    private object Keys {
        val language = stringPreferencesKey("language")
        val quality = stringPreferencesKey("quality")
        val frameRate = stringPreferencesKey("frame_rate")
        val keepAwake = stringPreferencesKey("keep_awake")
        val haptics = stringPreferencesKey("haptics")
        val volumeKeys = stringPreferencesKey("volume_keys")
        val autoUpdateCheck = stringPreferencesKey("auto_update_check")
        val lastAutoCheckDate = stringPreferencesKey("last_auto_check_date")
    }

    val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                languageTag = p[Keys.language].orEmpty(),
                quality = CastQuality.entries.firstOrNull { it.name == p[Keys.quality] } ?: CastQuality.P720,
                frameRate = p[Keys.frameRate]?.toIntOrNull() ?: 30,
                keepAwake = p[Keys.keepAwake]?.toBooleanStrictOrNull() ?: true,
                haptics = p[Keys.haptics]?.toBooleanStrictOrNull() ?: true,
                volumeKeys = p[Keys.volumeKeys]?.toBooleanStrictOrNull() ?: true,
                autoUpdateCheck = p[Keys.autoUpdateCheck]?.toBooleanStrictOrNull() ?: true,
                lastAutoCheckDate = p[Keys.lastAutoCheckDate].orEmpty(),
            )
        }

    suspend fun setLanguage(tag: String) = store.edit { it[Keys.language] = tag }
    suspend fun setQuality(q: CastQuality) = store.edit { it[Keys.quality] = q.name }
    suspend fun setFrameRate(fps: Int) = store.edit { it[Keys.frameRate] = fps.toString() }
    suspend fun setKeepAwake(on: Boolean) = store.edit { it[Keys.keepAwake] = on.toString() }
    suspend fun setHaptics(on: Boolean) = store.edit { it[Keys.haptics] = on.toString() }
    suspend fun setVolumeKeys(on: Boolean) = store.edit { it[Keys.volumeKeys] = on.toString() }
    suspend fun setAutoUpdateCheck(on: Boolean) = store.edit { it[Keys.autoUpdateCheck] = on.toString() }
    suspend fun markAutoCheckedToday(date: String) = store.edit { it[Keys.lastAutoCheckDate] = date }
}

class DeviceStore(context: Context) {

    private val store = context.applicationContext.dataStore

    private val key = stringPreferencesKey("devices")

    val devices: Flow<List<TvDevice>> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { parse(it[key]) }

    suspend fun upsert(device: TvDevice) {
        store.edit { prefs ->
            val existing = parse(prefs[key])
            val previous = existing.firstOrNull { it.id == device.id } ?: existing.firstOrNull {
                !it.id.startsWith("tv-") && it.host == device.host && it.port == device.port
            }
            val saved = device.copy(alias = device.alias ?: previous?.alias)
            val current = existing.filterNot {
                it.id == device.id || (!it.id.startsWith("tv-") && it.host == device.host && it.port == device.port)
            } + saved
            prefs[key] = encode(current.sortedByDescending { it.lastSeen })
        }
    }

    suspend fun rename(id: String, alias: String) {
        val value = alias.trim()
        require(value.length in 1..40 && value.none { it.isISOControl() })
        store.edit { prefs ->
            prefs[key] = encode(parse(prefs[key]).map { if (it.id == id) it.copy(alias = value) else it })
        }
    }

    suspend fun remove(id: String) {
        store.edit { prefs -> prefs[key] = encode(parse(prefs[key]).filterNot { it.id == id }) }
    }

    private fun parse(raw: String?): List<TvDevice> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                TvDevice(
                    id = o.getString("id"),
                    name = o.optString("name", o.getString("host")),
                    host = o.getString("host"),
                    port = o.optInt("port", 5555),
                    lastSeen = o.optLong("lastSeen", 0L),
                    alias = o.optString("alias").takeUnless { it.isBlank() || it == "null" },
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encode(list: List<TvDevice>): String {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("name", d.name)
                    .put("host", d.host)
                    .put("port", d.port)
                    .put("lastSeen", d.lastSeen)
                    .put("alias", d.alias ?: JSONObject.NULL),
            )
        }
        return arr.toString()
    }
}
