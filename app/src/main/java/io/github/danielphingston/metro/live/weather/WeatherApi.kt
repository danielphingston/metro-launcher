package io.github.danielphingston.metro.live.weather

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class WeatherHttpStatusException(val code: Int) : IOException("HTTP $code")
class WeatherTooLargeException : IOException("response too large")

/** Replaceable HTTP client for tests. */
internal fun interface WeatherHttp {
    fun get(url: String, maxBytes: Int): String
}

/** Open-Meteo requests (free, no key). Blocking: call from a background dispatcher. */
object WeatherApi {
    private const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    private const val GEOCODING = "https://geocoding-api.open-meteo.com/v1/search"
    internal const val MAX_BYTES = 256 * 1024
    internal const val MAX_REDIRECTS = 5
    internal const val CONNECT_TIMEOUT_MS = 10_000
    internal const val READ_TIMEOUT_MS = 15_000
    internal const val DEADLINE_MS = 30_000L

    @Volatile
    internal var http: WeatherHttp = WeatherHttp(::defaultGet)

    /** The raw forecast response for [place], in °F when [fahrenheit]. */
    fun forecast(place: WeatherPlace, fahrenheit: Boolean): String =
        http.get(forecastUrl(place, fahrenheit), MAX_BYTES)

    /** Coordinates are rounded to 2 decimals (about 1 km): enough for a forecast, and less precise than the fix. */
    internal fun forecastUrl(place: WeatherPlace, fahrenheit: Boolean): String {
        val units = if (fahrenheit) "&temperature_unit=fahrenheit" else ""
        return String.format(
            Locale.US,
            "%s?latitude=%.2f&longitude=%.2f&current=temperature_2m,weather_code,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=4%s",
            FORECAST, place.latitude, place.longitude, units,
        )
    }

    fun search(name: String): List<WeatherPlace> =
        WeatherParser.places(http.get("$GEOCODING?name=${URLEncoder.encode(name, "UTF-8")}&count=5", MAX_BYTES))

    internal fun defaultGet(url: String, maxBytes: Int, allowHttp: Boolean = false): String {
        val deadline = System.nanoTime() + DEADLINE_MS * 1_000_000L
        var current = url
        for (hop in 0..MAX_REDIRECTS) {
            val parsed = URL(current)
            if (parsed.protocol != "https" && !(allowHttp && parsed.protocol == "http")) {
                throw IOException("Refusing non-HTTPS weather URL")
            }
            val remainingMs = ((deadline - System.nanoTime()) / 1_000_000L).toInt()
            if (remainingMs <= 0) throw SocketTimeoutException("Weather request timed out")
            val connection = parsed.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = minOf(CONNECT_TIMEOUT_MS, remainingMs)
                connection.readTimeout = minOf(READ_TIMEOUT_MS, remainingMs)
                // No version: a server has no need to know which build is asking.
                connection.setRequestProperty("User-Agent", "MetroLauncher")
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: throw WeatherHttpStatusException(code)
                    if (hop == MAX_REDIRECTS) throw IOException("Too many redirects")
                    current = URL(parsed, location).toString()
                    continue
                }
                if (code !in 200..299) throw WeatherHttpStatusException(code)
                val bytes = connection.inputStream.use { it.readBounded(maxBytes, deadline) }
                return bytes.toString(Charsets.UTF_8)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun InputStream.readBounded(maxBytes: Int, deadlineNanos: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            if (System.nanoTime() > deadlineNanos) throw SocketTimeoutException("Weather request timed out")
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw WeatherTooLargeException()
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
