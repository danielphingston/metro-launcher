package io.github.danielphingston.metro

import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.danielphingston.metro.data.metroDataStore
import io.github.danielphingston.metro.live.weather.WeatherApi
import io.github.danielphingston.metro.live.weather.WeatherHttp
import io.github.danielphingston.metro.live.weather.WeatherHttpStatusException
import io.github.danielphingston.metro.live.weather.WeatherPlace
import io.github.danielphingston.metro.live.weather.WeatherRefresh
import io.github.danielphingston.metro.live.weather.WeatherStore
import io.github.danielphingston.metro.live.weather.WeatherTooLargeException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WeatherRefreshTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val place = WeatherPlace("London", "United Kingdom", 51.51, -0.13)
    private val sampleJson = """
        {
          "current": { "temperature_2m": 18.4, "weather_code": 2, "is_day": 1 },
          "daily": {
            "time": ["2026-04-10", "2026-04-11", "2026-04-12", "2026-04-13"],
            "weather_code": [2, 3, 61, 0],
            "temperature_2m_max": [20.1, 17.5, 14.0, 19.2],
            "temperature_2m_min": [11.2, 9.8, 8.5, 10.1]
          }
        }
    """.trimIndent()

    private lateinit var originalHttp: WeatherHttp

    @Before
    fun setUp() {
        originalHttp = WeatherApi.http
        WeatherStore.resetForTest()
        WeatherRefresh.resetForTest()
    }

    @After
    fun tearDown() {
        WeatherApi.http = originalHttp
        WeatherStore.resetForTest()
        WeatherRefresh.resetForTest()
    }

    @Test
    fun forecastIsCachedInNoBackupFilesDirNotDataStore() = runBlocking {
        var now = 1_000_000L
        val calls = AtomicInteger(0)
        WeatherRefresh.resetForTest(clock = { now })
        WeatherApi.http = WeatherHttp { _, _ ->
            calls.incrementAndGet()
            sampleJson
        }

        WeatherStore.setPlace(context, place)
        WeatherRefresh.refreshIfStale(context)

        assertEquals(1, calls.get())
        val cacheFile = File(context.noBackupFilesDir, "weather_forecast.json")
        assertTrue("Forecast cache should live in noBackupFilesDir", cacheFile.isFile)
        val prefs = context.metroDataStore.data.first()
        assertNull("Forecast JSON must not be written to metroDataStore", prefs[stringPreferencesKey("weather_forecast")])

        // Fresh forecast skips network; stale (> 60 min) refreshes.
        now += 30 * 60_000L
        WeatherRefresh.refreshIfStale(context)
        assertEquals(1, calls.get())

        now += 31 * 60_000L
        WeatherRefresh.refreshIfStale(context)
        assertEquals(2, calls.get())
    }

    @Test
    fun failureBacksOffForFiveMinutesAndSurfacesError() = runBlocking {
        var now = 10_000_000L
        val calls = AtomicInteger(0)
        WeatherRefresh.resetForTest(clock = { now })
        WeatherApi.http = WeatherHttp { _, _ ->
            if (calls.incrementAndGet() == 1) throw IOException("offline")
            sampleJson
        }

        WeatherStore.setPlace(context, place)
        WeatherRefresh.refreshIfStale(context)
        assertEquals(1, calls.get())
        assertEquals("no connection", WeatherRefresh.state.value.error)

        // Within 5-minute backoff: no second network call.
        now += 4 * 60_000L
        WeatherRefresh.refreshIfStale(context)
        assertEquals(1, calls.get())

        // After 5 minutes: retries and succeeds.
        now += 2 * 60_000L
        WeatherRefresh.refreshIfStale(context)
        assertEquals(2, calls.get())
        assertNull(WeatherRefresh.state.value.error)
        assertNotNull(WeatherStore.read(context).forecastJson)
    }

    @Test
    fun concurrentStaleRefreshesCoalesceIntoOneRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)
        WeatherApi.http = WeatherHttp { _, _ ->
            calls.incrementAndGet()
            started.complete(Unit)
            runBlocking { release.await() }
            sampleJson
        }

        WeatherStore.setPlace(context, place)
        val first = async { WeatherRefresh.refreshIfStale(context) }
        started.await()
        val second = async { WeatherRefresh.refreshIfStale(context) }
        second.await()
        release.complete(Unit)
        first.await()

        assertEquals(1, calls.get())
    }

    @Test
    fun apiRejectsNonHttpsAndClassifiesHttpStatusAndOversizedResponses() {
        var rejectedNonHttps = false
        try {
            WeatherApi.defaultGet("http://api.open-meteo.com/v1/forecast", 1024, allowHttp = false)
        } catch (_: IOException) {
            rejectedNonHttps = true
        }
        assertTrue(rejectedNonHttps)

        // Local server returning HTTP 503
        ServerSocket(0).use { server ->
            val thread = Thread {
                server.accept().use { sock ->
                    sock.getInputStream().bufferedReader().readLine()
                    sock.getOutputStream().write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n\r\n".toByteArray())
                }
            }
            thread.start()
            var statusCode: Int? = null
            try {
                WeatherApi.defaultGet("http://127.0.0.1:${server.localPort}/forecast", 1024, allowHttp = true)
            } catch (e: WeatherHttpStatusException) {
                statusCode = e.code
            }
            thread.join(2000)
            assertEquals(503, statusCode)
        }

        // Local server returning oversized body
        ServerSocket(0).use { server ->
            val thread = Thread {
                server.accept().use { sock ->
                    sock.getInputStream().bufferedReader().readLine()
                    val body = ByteArray(2048) { 'a'.code.toByte() }
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
                    sock.getOutputStream().write(body)
                }
            }
            thread.start()
            var tooLarge = false
            try {
                WeatherApi.defaultGet("http://127.0.0.1:${server.localPort}/forecast", 512, allowHttp = true)
            } catch (_: WeatherTooLargeException) {
                tooLarge = true
            }
            thread.join(2000)
            assertTrue(tooLarge)
        }
    }

    @Test
    fun weatherTileIntentDeepLinksWhenUnsetAndUsesSearchEngineFallback() = runBlocking {
        // Unconfigured -> Settings > Tiles#weather
        val unset = io.github.danielphingston.metro.ui.tiles.WeatherTiles.intent(context)
        assertNotNull(unset)
        assertEquals(
            io.github.danielphingston.metro.ui.settings.SettingsPage.TILES.name,
            unset!!.getStringExtra(io.github.danielphingston.metro.ui.settings.SettingsActivity.EXTRA_PAGE),
        )
        assertEquals(
            "weather",
            unset.getStringExtra(io.github.danielphingston.metro.ui.settings.SettingsActivity.EXTRA_ANCHOR),
        )

        // Configured + BROWSER + DuckDuckGo -> DuckDuckGo weather query
        WeatherStore.setPlace(context, place)
        WeatherStore.read(context)
        val ddg = io.github.danielphingston.metro.ui.tiles.WeatherTiles.intent(
            context,
            weatherApp = io.github.danielphingston.metro.ui.tiles.WeatherTiles.BROWSER,
            searchEngine = io.github.danielphingston.metro.data.SearchEngine.DUCKDUCKGO,
        )
        assertNotNull(ddg)
        assertTrue(ddg!!.data.toString().startsWith("https://duckduckgo.com/?q=weather"))
    }
}
