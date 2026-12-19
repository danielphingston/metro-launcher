package io.github.danielphingston.metro.live.weather

import android.content.Context
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.TileContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Current foreground refresh status for the weather tile. */
data class WeatherRefreshState(
    val refreshing: Boolean = false,
    val error: String? = null,
)

/**
 * Keeps the forecast fresh with zero background work: refreshes in the foreground when a weather
 * tile is shown on a STARTED start screen (at most once an hour), or immediately when the user
 * changes location or units. Concurrent callers coalesce onto a single in-flight request, and
 * failures back off for [RETRY_MS].
 */
object WeatherRefresh {
    val MAX_AGE_MS = TimeUnit.MINUTES.toMillis(60)
    val RETRY_MS = TimeUnit.MINUTES.toMillis(5)

    private val mutex = Mutex()
    private val _state = MutableStateFlow(WeatherRefreshState())
    val state: StateFlow<WeatherRefreshState> = _state.asStateFlow()

    @Volatile
    private var failedAt: Long = 0L

    @Volatile
    internal var clock: () -> Long = System::currentTimeMillis

    fun isStale(stored: StoredWeather, now: Long = clock()): Boolean =
        stored.forecastJson == null || now - stored.fetchedAt > MAX_AGE_MS

    /**
     * Downloads a fresh forecast when [stored] is stale (or [force] is true).
     * When [force] is false and a refresh is already running, returns immediately without queuing
     * a duplicate request.
     */
    suspend fun refreshIfStale(context: Context, force: Boolean = false) {
        if (!force && !mutex.tryLock()) return
        if (force) mutex.lock()
        try {
            val stored = WeatherStore.read(context)
            val place = stored.place ?: run {
                failedAt = 0L
                _state.value = WeatherRefreshState()
                return
            }
            val now = clock()
            if (!force) {
                if (!isStale(stored, now)) {
                    _state.value = WeatherRefreshState()
                    return
                }
                if (failedAt > 0L && now - failedAt < RETRY_MS) return
            }
            _state.value = WeatherRefreshState(refreshing = true, error = null)
            try {
                val json = withContext(Dispatchers.IO) { WeatherApi.forecast(place, stored.fahrenheit) }
                WeatherParser.forecast(json) // Reject a malformed response instead of caching it.
                WeatherStore.saveForecast(context, place, stored.fahrenheit, json, clock())
                failedAt = 0L
                _state.value = WeatherRefreshState(refreshing = false, error = null)
            } catch (e: CancellationException) {
                _state.value = _state.value.copy(refreshing = false)
                throw e
            } catch (e: WeatherHttpStatusException) {
                failedAt = clock()
                _state.value = WeatherRefreshState(refreshing = false, error = "weather unavailable")
            } catch (e: WeatherTooLargeException) {
                failedAt = clock()
                _state.value = WeatherRefreshState(refreshing = false, error = "weather unavailable")
            } catch (e: IOException) {
                failedAt = clock()
                _state.value = WeatherRefreshState(refreshing = false, error = "no connection")
            } catch (e: JSONException) {
                failedAt = clock()
                _state.value = WeatherRefreshState(refreshing = false, error = "weather unavailable")
            }
        } finally {
            mutex.unlock()
        }
    }

    /** The location or units changed: clear backoff and refresh now if a weather tile is pinned. */
    fun onSettingsChanged(context: Context) {
        failedAt = 0L
        _state.value = WeatherRefreshState(refreshing = false, error = null)
        val app = context.applicationContext as? MetroApplication ?: return
        if (app.tiles.isPinned(TileContent.Weather)) {
            app.appScope.launch { refreshIfStale(app, force = true) }
        }
    }

    internal fun resetForTest(clock: () -> Long = System::currentTimeMillis) {
        failedAt = 0L
        this.clock = clock
        _state.value = WeatherRefreshState()
    }
}
