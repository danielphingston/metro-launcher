package io.github.danielphingston.metro.live.weather

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.danielphingston.metro.data.metroDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** The user's weather settings and the last downloaded forecast ([forecastJson] is the raw response). */
data class StoredWeather(
    val place: WeatherPlace? = null,
    val fahrenheit: Boolean = false,
    val forecastJson: String? = null,
    /** When [forecastJson] was downloaded, epoch millis. */
    val fetchedAt: Long = 0,
)

private data class WeatherConfig(
    val place: WeatherPlace? = null,
    val fahrenheit: Boolean = false,
    val legacyForecast: String? = null,
    val legacyFetchedAt: Long = 0,
)

private data class CachedForecast(
    val latitude: Double,
    val longitude: Double,
    val fahrenheit: Boolean,
    val json: String,
    val fetchedAt: Long,
)

/**
 * Weather settings live in the shared DataStore (backed up and exported). The downloaded forecast
 * lives in [Context.getNoBackupFilesDir] so refreshes never rewrite the settings protobuf or leak
 * into Android Auto Backup.
 */
object WeatherStore {
    private val name = stringPreferencesKey("weather_name")
    private val detail = stringPreferencesKey("weather_detail")
    private val latitude = doublePreferencesKey("weather_latitude")
    private val longitude = doublePreferencesKey("weather_longitude")
    private val fahrenheit = booleanPreferencesKey("weather_fahrenheit")
    // Legacy keys from before the forecast moved to noBackupFilesDir; migrated on read if present.
    private val legacyForecast = stringPreferencesKey("weather_forecast")
    private val legacyFetchedAt = longPreferencesKey("weather_fetched_at")

    private const val CACHE_FILE = "weather_forecast.json"

    private val cacheLock = Any()
    @Volatile
    private var cacheLoadedFor: File? = null
    private val cached = MutableStateFlow<CachedForecast?>(null)

    /**
     * The last value read or written, for callers that can't wait for DataStore (e.g. choosing
     * what a tap opens on the main thread). Null until the first read.
     */
    @Volatile
    var latest: StoredWeather? = null
        private set

    private fun cacheFile(context: Context): File? {
        val dir = context.applicationContext?.noBackupFilesDir ?: context.noBackupFilesDir ?: return null
        return File(dir, CACHE_FILE)
    }

    private suspend fun ensureCacheLoaded(context: Context) {
        val file = cacheFile(context) ?: return
        if (cacheLoadedFor == file) return
        val loaded = withContext(Dispatchers.IO) { readCacheFile(file) }
        synchronized(cacheLock) {
            if (cacheLoadedFor != file) {
                cached.value = loaded
                cacheLoadedFor = file
            }
        }
    }

    /** Emits only when a weather value changes, not for unrelated settings in the same file. */
    fun stored(context: Context): Flow<StoredWeather> {
        val configFlow = context.metroDataStore.data
            .map { it.toConfig() }
            .distinctUntilChanged()
        return combine(configFlow, cached) { config, fileCache ->
            val matchingCache = fileCache?.takeIf { c ->
                val p = config.place
                p != null && c.latitude == p.latitude && c.longitude == p.longitude && c.fahrenheit == config.fahrenheit
            }
            val forecastJson = matchingCache?.json ?: config.legacyForecast
            val fetchedAt = matchingCache?.fetchedAt ?: if (config.legacyForecast != null) config.legacyFetchedAt else 0L
            StoredWeather(config.place, config.fahrenheit, forecastJson, fetchedAt)
        }.onStart {
            ensureCacheLoaded(context)
        }.onEach {
            latest = it
        }.distinctUntilChanged()
    }

    suspend fun read(context: Context): StoredWeather {
        ensureCacheLoaded(context)
        return stored(context).first()
    }

    private fun Preferences.toConfig(): WeatherConfig {
        val lat = this[latitude]
        val lon = this[longitude]
        val place = if (lat != null && lon != null) {
            WeatherPlace(this[name].orEmpty(), this[detail].orEmpty(), lat, lon)
        } else {
            null
        }
        return WeatherConfig(place, this[fahrenheit] == true, this[legacyForecast], this[legacyFetchedAt] ?: 0)
    }

    /** Names [place] [detail] without touching its forecast, if it is still the stored place. */
    suspend fun setPlaceName(context: Context, place: WeatherPlace, detail: String) {
        context.metroDataStore.edit {
            if (it[latitude] != place.latitude || it[longitude] != place.longitude || it[name] != place.name) return@edit
            it[this.detail] = detail
        }
    }

    /** Sets the location and drops the forecast, which belongs to the old one. */
    suspend fun setPlace(context: Context, place: WeatherPlace) {
        latest = latest?.copy(place = place, forecastJson = null, fetchedAt = 0)
        clearForecast(context)
        context.metroDataStore.edit {
            it[name] = place.name
            it[detail] = place.detail
            it[latitude] = place.latitude
            it[longitude] = place.longitude
            it.remove(legacyForecast)
            it.remove(legacyFetchedAt)
        }
    }

    /** Clears the saved location and drops the cached forecast. */
    suspend fun clearPlace(context: Context) {
        latest = latest?.copy(place = null, forecastJson = null, fetchedAt = 0)
        clearForecast(context)
        context.metroDataStore.edit {
            it.remove(name)
            it.remove(detail)
            it.remove(latitude)
            it.remove(longitude)
            it.remove(legacyForecast)
            it.remove(legacyFetchedAt)
        }
    }

    /** Switches units and drops the forecast, which was downloaded in the old ones. */
    suspend fun setFahrenheit(context: Context, enabled: Boolean) {
        latest = latest?.copy(fahrenheit = enabled, forecastJson = null, fetchedAt = 0)
        clearForecast(context)
        context.metroDataStore.edit {
            it[fahrenheit] = enabled
            it.remove(legacyForecast)
            it.remove(legacyFetchedAt)
        }
    }

    /**
     * Saves a download made for [place] and [inFahrenheit] to [noBackupFilesDir], unless the user
     * changed either while it was in flight.
     */
    suspend fun saveForecast(context: Context, place: WeatherPlace, inFahrenheit: Boolean, json: String, now: Long) {
        val current = context.metroDataStore.data.first().toConfig()
        val samePlace = current.place?.let { p -> p.latitude == place.latitude && p.longitude == place.longitude }
        if (samePlace != true || current.fahrenheit != inFahrenheit) return
        val entry = CachedForecast(place.latitude, place.longitude, inFahrenheit, json, now)
        val file = cacheFile(context)
        if (file != null) withContext(Dispatchers.IO) { writeCacheFile(file, entry) }
        synchronized(cacheLock) {
            cacheLoadedFor = file
            cached.value = entry
        }
        // Clean up any legacy forecast keys left in DataStore from older versions once.
        if (current.legacyForecast != null || current.legacyFetchedAt != 0L) {
            context.metroDataStore.edit {
                it.remove(legacyForecast)
                it.remove(legacyFetchedAt)
            }
        }
    }

    /** Removes the cached forecast file and resets in-memory cache. */
    suspend fun clearForecast(context: Context) {
        val file = cacheFile(context)
        if (file != null) {
            withContext(Dispatchers.IO) {
                file.delete()
                File(file.parentFile, "$CACHE_FILE.tmp").delete()
            }
        }
        synchronized(cacheLock) {
            cacheLoadedFor = file
            cached.value = null
        }
    }

    internal fun resetForTest() {
        synchronized(cacheLock) {
            cacheLoadedFor = null
            cached.value = null
            latest = null
        }
    }

    private fun readCacheFile(file: File): CachedForecast? {
        if (!file.isFile) return null
        return runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val json = obj.optString("json", "").takeIf { it.isNotEmpty() } ?: return@runCatching null
            CachedForecast(
                latitude = obj.getDouble("lat"),
                longitude = obj.getDouble("lon"),
                fahrenheit = obj.optBoolean("f", false),
                json = json,
                fetchedAt = obj.optLong("fetchedAt", 0L),
            )
        }.getOrNull()
    }

    private fun writeCacheFile(file: File, entry: CachedForecast) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "$CACHE_FILE.tmp")
        val payload = JSONObject()
            .put("lat", entry.latitude)
            .put("lon", entry.longitude)
            .put("f", entry.fahrenheit)
            .put("fetchedAt", entry.fetchedAt)
            .put("json", entry.json)
            .toString()
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
    }
}
