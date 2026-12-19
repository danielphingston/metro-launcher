package io.github.danielphingston.metro.ui.tiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.danielphingston.metro.data.SearchEngine
import io.github.danielphingston.metro.data.TileSize
import io.github.danielphingston.metro.live.weather.DayForecast
import io.github.danielphingston.metro.live.weather.Forecast
import io.github.danielphingston.metro.live.weather.StoredWeather
import io.github.danielphingston.metro.live.weather.WeatherLocation
import io.github.danielphingston.metro.live.weather.WeatherParser
import io.github.danielphingston.metro.live.weather.WeatherPlace
import io.github.danielphingston.metro.live.weather.WeatherRefresh
import io.github.danielphingston.metro.live.weather.WeatherRefreshState
import io.github.danielphingston.metro.live.weather.WeatherStore
import io.github.danielphingston.metro.ui.ResolvedTile
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.settings.SettingsActivity
import io.github.danielphingston.metro.ui.settings.SettingsPage
import io.github.danielphingston.metro.ui.start.FlipCard
import io.github.danielphingston.metro.ui.start.TileLabel
import io.github.danielphingston.metro.ui.start.TileMetrics
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType
import java.time.format.TextStyle
import java.util.Locale

object WeatherTiles {
    /** Stored value for [LauncherSettings.weatherApp] meaning always open web search in the browser. */
    const val BROWSER = "browser"

    /** Common Android weather apps auto-detected when the user leaves the choice on "automatic". */
    val KNOWN_APPS: List<Pair<String, String>> = listOf(
        "com.sec.android.daemonapp" to "Samsung Weather",
        "com.google.android.apps.weather" to "Pixel Weather",
        "org.breezyweather" to "Breezy Weather",
        "wangdaye.com.geometricweather" to "Geometric Weather",
        "com.weawow" to "Weawow",
        "widget.dd.com.overdrop.free" to "Overdrop",
        "com.accuweather.android" to "AccuWeather",
        "com.weather.Weather" to "The Weather Channel",
        "com.yahoo.mobile.client.android.weather" to "Yahoo Weather",
        "com.miui.weather2" to "Xiaomi Weather",
        "com.oneplus.weather" to "OnePlus Weather",
        "com.coloros.weather2" to "ColorOS Weather",
        "com.sonyericsson.android.weather" to "Sony Weather",
    )

    /**
     * What tapping the weather tile opens: Settings > Tiles > Weather to pick a location when none
     * is set; otherwise the chosen [weatherApp], or the first installed known weather app when
     * [weatherApp] is null, falling back to the user's [searchEngine] in the browser.
     */
    fun intent(
        context: Context,
        weatherApp: String? = null,
        searchEngine: SearchEngine = SearchEngine.GOOGLE,
    ): Intent? {
        // The tile keeps this up to date while it is shown, so a tap never waits for DataStore.
        val place = WeatherStore.latest?.place
            ?: return SettingsActivity.intent(context, SettingsPage.TILES, anchor = "weather")
        if (weatherApp != null && weatherApp != BROWSER) {
            context.packageManager.getLaunchIntentForPackage(weatherApp)?.let { return it }
        } else if (weatherApp == null) {
            for ((pkg, _) in KNOWN_APPS) {
                context.packageManager.getLaunchIntentForPackage(pkg)?.let { return it }
            }
        }
        // A plain "weather" search uses the searcher's own location.
        val query = if (place.isDeviceLocation) "weather" else "weather ${place.name}"
        return Intent(Intent.ACTION_VIEW, Uri.parse(searchEngine.searchUrl(query)))
    }
}

/**
 * Current conditions, flipping to the high/low or the next days. [flipped] toggles every few
 * seconds while the tile is on screen. Refreshes a forecast older than an hour when shown.
 */
@Composable
fun WeatherTile(tile: ResolvedTile, cellSize: Dp, flipped: Boolean) {
    val context = LocalContext.current
    val m = rememberTileMetrics(cellSize)
    val stored by remember { WeatherStore.stored(context) }.collectAsStateWithLifecycle<StoredWeather?>(null)
    val refresh by WeatherRefresh.state.collectAsStateWithLifecycle()
    val forecast = remember(stored?.forecastJson) {
        stored?.forecastJson?.let { runCatching { WeatherParser.forecast(it) }.getOrNull() }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stored?.place) {
        if (stored?.place == null) return@LaunchedEffect
        // Each time the launcher comes back to the front, top up an old forecast in the foreground.
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            WeatherRefresh.refreshIfStale(context)
            // The device location moves. This stops with the screen; the refresh is retried next time.
            WeatherLocation.refreshIfDue(context)
        }
    }

    val size = tile.spec.size
    val place = stored?.place
    FlipCard(
        showBack = flipped && size != TileSize.SMALL && forecast != null,
        front = {
            if (place == null) NotSetFace(size, tile.label, m) else WeatherFront(size, place, forecast, tile.label, m, refresh)
        },
        back = { if (forecast != null) WeatherBack(size, forecast, tile.label, m) },
    )
}

private fun degrees(value: Int?) = if (value == null) "--" else "$value°"

@Composable
private fun NotSetFace(size: TileSize, label: String, m: TileMetrics) {
    val white = Metro.colors.onAccent
    Box(Modifier.fillMaxSize()) {
        if (size == TileSize.SMALL) {
            MetroText(
                "set\nlocation",
                MetroType.style(m.text(12f)).copy(textAlign = TextAlign.Center),
                color = white,
                modifier = Modifier.align(Alignment.Center),
            )
            return@Box
        }
        MetroText(
            "set location",
            MetroType.style(m.text(24f), FontWeight.Light),
            color = white,
            maxLines = 1,
            modifier = Modifier.padding(start = m.dp(8f), top = m.dp(6f)),
        )
        TileLabel(label, m, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
internal fun WeatherFront(
    size: TileSize,
    place: WeatherPlace,
    forecast: Forecast?,
    label: String,
    m: TileMetrics,
    refresh: WeatherRefreshState = WeatherRefreshState(),
) {
    val white = Metro.colors.onAccent
    Box(Modifier.fillMaxSize()) {
        if (size == TileSize.SMALL) {
            if (forecast != null) {
                Column(
                    Modifier.align(Alignment.Center).padding(horizontal = m.dp(4f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(m.dp(2f)),
                ) {
                    WeatherGlyph(forecast.condition, forecast.isDay, m.dp(34f))
                    MetroText(
                        degrees(forecast.temperature),
                        MetroType.style(m.text(22f), FontWeight.Light),
                        color = white,
                        maxLines = 1,
                    )
                }
            } else {
                val status = when {
                    refresh.refreshing -> "loading…"
                    refresh.error != null -> refresh.error
                    else -> "--"
                }
                MetroText(
                    status,
                    MetroType.style(m.text(if (status == "--") 26f else 12f), FontWeight.Light).copy(textAlign = TextAlign.Center),
                    color = white,
                    maxLines = 2,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = m.dp(4f)),
                )
            }
            return@Box
        }

        val scale = when (size) {
            TileSize.LARGE -> 1.35f
            TileSize.MEDIUM -> 0.72f
            else -> 0.92f
        }
        val today = forecast?.today
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = m.dp(8f), top = m.dp(6f), end = m.dp(10f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (forecast != null) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    WeatherGlyph(forecast.condition, forecast.isDay, m.dp(64f * scale))
                    Spacer(Modifier.width(m.dp(6f * scale)))
                    MetroText(
                        degrees(forecast.temperature),
                        MetroType.style(m.text(58f * scale), FontWeight.Light),
                        color = white,
                        maxLines = 1,
                    )
                }
                if (size != TileSize.MEDIUM && today != null) {
                    val detail = scale.coerceAtMost(1.15f)
                    Spacer(Modifier.width(m.dp(6f)))
                    Column(horizontalAlignment = Alignment.End) {
                        MetroText(forecast.condition.label, MetroType.style(m.text(16f * detail)), color = white, maxLines = 1)
                        MetroText("high ${degrees(today.high)}", MetroType.style(m.text(14f * detail)), color = white, maxLines = 1)
                        MetroText("low ${degrees(today.low)}", MetroType.style(m.text(14f * detail)), color = white, maxLines = 1)
                    }
                }
            } else {
                val status = when {
                    refresh.refreshing -> "loading…"
                    refresh.error != null -> refresh.error
                    else -> "--"
                }
                MetroText(
                    status,
                    MetroType.style(m.text(if (status == "--") 58f * scale else 22f * scale), FontWeight.Light),
                    color = white,
                    maxLines = 2,
                )
            }
        }

        // On LARGE (4x4), use the middle band for a 3-day outlook so the face feels balanced.
        if (size == TileSize.LARGE && forecast != null && forecast.days.size > 1) {
            Row(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(top = m.dp(36f), start = m.dp(8f), end = m.dp(8f)),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                forecast.days.drop(1).take(3).forEach { day ->
                    DayColumn(day, scale = 1.05f, Modifier.weight(1f), m)
                }
            }
        }

        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            MetroText(
                place.shownName,
                MetroType.style(m.text(17f)),
                color = white,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = m.dp(7f)),
            )
            TileLabel(label, m)
        }
    }
}

@Composable
internal fun WeatherBack(size: TileSize, forecast: Forecast, label: String, m: TileMetrics) {
    val white = Metro.colors.onAccent
    Box(Modifier.fillMaxSize()) {
        val today = forecast.today
        if (size == TileSize.MEDIUM) {
            Column(Modifier.padding(start = m.dp(8f), top = m.dp(8f), end = m.dp(8f))) {
                MetroText(forecast.condition.label, MetroType.style(m.text(24f), FontWeight.Light), color = white, maxLines = 2)
                if (today != null) {
                    Spacer(Modifier.height(m.dp(2f)))
                    MetroText("high ${degrees(today.high)}", MetroType.style(m.text(17f)), color = white)
                    MetroText("low ${degrees(today.low)}", MetroType.style(m.text(17f)), color = white)
                }
            }
        } else {
            val scale = if (size == TileSize.LARGE) 1.4f else 1f
            Row(
                Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = m.dp(8f)),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                forecast.days.drop(1).take(3).forEach { day ->
                    DayColumn(day, scale, Modifier.weight(1f), m)
                }
            }
        }
        TileLabel(label, m, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun DayColumn(day: DayForecast, scale: Float, modifier: Modifier, m: TileMetrics) {
    val white = Metro.colors.onAccent
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(m.dp(4f))) {
        MetroText(
            day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).lowercase(Locale.getDefault()),
            MetroType.style(m.text(15f * scale)),
            color = white,
            maxLines = 1,
        )
        WeatherGlyph(day.condition, isDay = true, size = m.dp(44f * scale))
        Row {
            MetroText(degrees(day.high), MetroType.style(m.text(15f * scale)), color = white, maxLines = 1)
            Spacer(Modifier.width(m.dp(6f)))
            MetroText(degrees(day.low), MetroType.style(m.text(15f * scale)), color = white.copy(alpha = 0.7f), maxLines = 1)
        }
    }
}
