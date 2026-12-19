package io.github.danielphingston.metro.ui.tiles

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.ListFilter
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.live.weather.DeviceLocation
import io.github.danielphingston.metro.live.weather.StoredWeather
import io.github.danielphingston.metro.live.weather.WeatherApi
import io.github.danielphingston.metro.live.weather.WeatherPlace
import io.github.danielphingston.metro.live.weather.WeatherRefresh
import io.github.danielphingston.metro.live.weather.WeatherStore
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroChoice
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.components.SearchField
import io.github.danielphingston.metro.ui.components.SearchFieldStyle
import io.github.danielphingston.metro.ui.settings.FILTER_FROM
import io.github.danielphingston.metro.ui.settings.Section
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

/** Section in Metro settings (location, units, weather app). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeatherSettingsSection(settings: LauncherSettings, repository: SettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = Metro.colors
    val stored by remember { WeatherStore.stored(context) }.collectAsStateWithLifecycle(StoredWeather())
    var query by rememberSaveable { mutableStateOf("") }
    var searchId by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<WeatherPlace>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(searchId) {
        if (searchId == 0) return@LaunchedEffect
        results = emptyList()
        status = "Searching..."
        val found = withContext(Dispatchers.IO) {
            try {
                WeatherApi.search(query.trim())
            } catch (e: IOException) {
                null
            } catch (e: JSONException) {
                null
            }
        }
        results = found.orEmpty()
        status = when {
            found == null -> "Couldn't search. Check your connection."
            found.isEmpty() -> "No places found"
            else -> null
        }
    }

    fun choose(place: WeatherPlace) {
        query = ""
        results = emptyList()
        status = null
        scope.launch {
            WeatherStore.setPlace(context, place)
            WeatherRefresh.onSettingsChanged(context)
        }
    }

    fun locate() {
        status = "Finding your location..."
        scope.launch {
            val fix = DeviceLocation.current(context)
            if (fix == null) {
                status = "Couldn't get your location. Check that location is turned on."
            } else {
                val town = DeviceLocation.placeName(context, fix.latitude, fix.longitude)
                choose(WeatherPlace(WeatherPlace.MY_LOCATION, town, fix.latitude, fix.longitude))
            }
        }
    }

    val locationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) locate() else status = "Location permission was denied."
    }

    Section("weather", anchor = "weather")
    val place = stored.place
    MetroText(place?.name ?: "No location set", MetroType.body)
    if (place != null && place.detail.isNotEmpty()) MetroText(place.detail, MetroType.caption, color = colors.subtle)
    Spacer(Modifier.height(10.dp))

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SearchField(
            query,
            { query = it },
            placeholder = "search for a city",
            style = SearchFieldStyle.OUTLINED,
            onSearch = { if (query.isNotBlank()) searchId++ },
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        MetroButton("search", onClick = { if (query.isNotBlank()) searchId++ })
    }
    results.forEach { result ->
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { choose(result) }
                .padding(vertical = 8.dp),
        ) {
            MetroText(result.name, MetroType.body)
            if (result.detail.isNotEmpty()) MetroText(result.detail, MetroType.caption, color = colors.subtle)
        }
    }
    status?.let { MetroText(it, MetroType.caption, color = colors.subtle, modifier = Modifier.padding(top = 8.dp)) }
    Spacer(Modifier.height(10.dp))

    MetroText(
        "\"Use my location\" sends your approximate location, rounded to about 1 km, to open-meteo.com " +
            "to get the forecast, and again at most once an hour when you open Start. " +
            "Searching for a city sends what you type to open-meteo.com.",
        MetroType.caption,
        color = colors.subtle,
    )
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroButton("use my location", onClick = {
            if (DeviceLocation.hasPermission(context)) locate() else locationRequest.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        })
        if (place != null) {
            MetroButton("clear location", onClick = {
                results = emptyList()
                status = null
                scope.launch { WeatherStore.clearPlace(context) }
            })
        }
    }
    Spacer(Modifier.height(16.dp))

    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("°C" to false, "°F" to true).forEach { (label, fahrenheit) ->
            MetroChoice(label, stored.fahrenheit == fahrenheit, {
                scope.launch {
                    WeatherStore.setFahrenheit(context, fahrenheit)
                    if (stored.place != null) WeatherRefresh.onSettingsChanged(context)
                }
            })
        }
    }

    Spacer(Modifier.height(16.dp))
    WeatherAppChoiceControl(settings, repository)

    Spacer(Modifier.height(10.dp))
    MetroText(
        "Updates when you open Start, at most once an hour.",
        MetroType.caption,
        color = colors.subtle,
    )
    // Open-Meteo's CC BY 4.0 licence requires this attribution.
    MetroText(
        "Weather data by Open-Meteo.com",
        MetroType.caption,
        color = colors.subtle,
        modifier = Modifier
            .clickable(role = Role.Button) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))) }
            }
            .padding(top = 4.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeatherAppChoiceControl(settings: LauncherSettings, repository: SettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = Metro.colors
    val app = context.applicationContext as? MetroApplication
    val apps = app?.apps?.apps?.collectAsState()?.value
    val launchable = apps.orEmpty()
    val installedPkgs = remember(launchable) { launchable.mapTo(HashSet()) { it.key.packageName } }
    val installedKnown = remember(installedPkgs) {
        WeatherTiles.KNOWN_APPS.filter { (pkg, _) -> pkg in installedPkgs }
    }
    val knownSet = remember(installedKnown) { installedKnown.mapTo(HashSet()) { it.first } }
    val current = settings.weatherApp
    val currentIsOther = current != null && current != WeatherTiles.BROWSER && current !in knownSet
    var showOthers by rememberSaveable { mutableStateOf(false) }

    MetroText("Open on tap", MetroType.body)
    MetroText(
        "Automatic opens an installed weather app if found, otherwise searches with your web search engine.",
        MetroType.caption,
        color = colors.subtle,
    )
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroChoice("automatic", current == null, {
            showOthers = false
            scope.launch { repository.setWeatherApp(null) }
        })
        installedKnown.forEach { (pkg, label) ->
            MetroChoice(label, current == pkg, {
                showOthers = false
                scope.launch { repository.setWeatherApp(pkg) }
            })
        }
        MetroChoice("browser", current == WeatherTiles.BROWSER, {
            showOthers = false
            scope.launch { repository.setWeatherApp(WeatherTiles.BROWSER) }
        })
        if (launchable.isNotEmpty()) {
            val otherLabel = if (currentIsOther) {
                "other: ${launchable.firstOrNull { it.key.packageName == current }?.label ?: current}"
            } else {
                "other app"
            }
            MetroChoice(otherLabel, currentIsOther || showOthers, { showOthers = !showOthers })
        }
    }
    if (showOthers && launchable.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        var filter by rememberSaveable { mutableStateOf("") }
        if (launchable.size > FILTER_FROM) {
            SearchField(filter, { filter = it }, placeholder = "filter apps", style = SearchFieldStyle.OUTLINED)
            Spacer(Modifier.height(8.dp))
        }
        val shown = launchable.filter { ListFilter.matches(filter, it.label) }
        if (shown.isEmpty()) MetroText("no app matches “${filter.trim()}”", MetroType.caption, color = colors.subtle)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            shown.forEach { app ->
                MetroChoice(app.label, current == app.key.packageName, {
                    showOthers = false
                    scope.launch { repository.setWeatherApp(app.key.packageName) }
                })
            }
        }
    }
}
