package app.tela.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.tela.core.model.CastQuality
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal data class DevicePreferences(val favorites: Set<String> = emptySet(), val quality: CastQuality? = null)

internal class DevicePreferencesStore(context: Context) {
    private val store = context.applicationContext.dataStore
    private val key = stringPreferencesKey("device_preferences_v1")
    val preferences = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { parse(it[key]) }

    suspend fun toggleFavorite(deviceId: String, packageName: String) {
        require(packageName.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*")))
        update(deviceId) { current ->
            val next = if (packageName in current.favorites) current.favorites - packageName else current.favorites + packageName
            current.copy(favorites = next)
        }
    }

    suspend fun setQuality(deviceId: String, quality: CastQuality) = update(deviceId) { it.copy(quality = quality) }

    suspend fun remove(deviceId: String) { store.edit { prefs -> prefs[key] = encode(parse(prefs[key]) - deviceId) } }

    private suspend fun update(deviceId: String, change: (DevicePreferences) -> DevicePreferences) {
        store.edit { prefs ->
            val values = parse(prefs[key]).toMutableMap()
            values[deviceId] = change(values[deviceId] ?: DevicePreferences())
            prefs[key] = encode(values)
        }
    }

    private fun parse(raw: String?): Map<String, DevicePreferences> = runCatching {
        val json = JSONObject(raw ?: "{}")
        json.keys().asSequence().associateWith { id ->
            val entry = json.getJSONObject(id)
            val favorites = entry.optJSONArray("favorites") ?: JSONArray()
            DevicePreferences(
                (0 until favorites.length()).map { favorites.getString(it) }.toSet(),
                CastQuality.entries.firstOrNull { it.name == entry.optString("quality") },
            )
        }
    }.getOrDefault(emptyMap())

    private fun encode(values: Map<String, DevicePreferences>): String = JSONObject().apply {
        values.forEach { (id, value) ->
            put(id, JSONObject().put("favorites", JSONArray(value.favorites.toList())).put("quality", value.quality?.name ?: JSONObject.NULL))
        }
    }.toString()
}
