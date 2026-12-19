package io.github.danielphingston.metro.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.danielphingston.metro.BuildConfig
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.ScrubberHighlight
import io.github.danielphingston.metro.data.ScrubberHighlightPosition
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.ThemeMode
import io.github.danielphingston.metro.data.UsageAccess
import io.github.danielphingston.metro.data.UsedAppsMode
import io.github.danielphingston.metro.live.CalendarSource
import io.github.danielphingston.metro.live.NotificationAccess
import io.github.danielphingston.metro.ui.LARGE_SCREEN_DP
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroChoice
import io.github.danielphingston.metro.ui.components.LabeledSlider
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.components.MetroChoiceGroup
import io.github.danielphingston.metro.ui.components.MetroToggle
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroAccents
import io.github.danielphingston.metro.ui.theme.MetroType
import io.github.danielphingston.metro.ui.tiles.PeopleSettingsSection
import io.github.danielphingston.metro.ui.tiles.PhotosSettingsSection
import io.github.danielphingston.metro.ui.tiles.WeatherSettingsSection
import kotlinx.coroutines.launch

/** Shown before sending the user to notification access; the first-run setup says the same. */
internal const val NOTIFICATION_DISCLOSURE = "Live tiles read your notifications on this phone to show counts and the latest " +
    "message on app tiles. Nothing leaves your device."

// The pages of the settings (see SettingsScreen). Each takes the controls that used to share one long page.

/** The start page. [onOpenPage] goes to another settings page: the layouts page, or Metro Plus to unlock them. */
@Composable
internal fun StartPage(settings: LauncherSettings, repository: SettingsRepository, onOpenPage: (SettingsPage) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val colors = Metro.colors
    // Everything below belongs to the layout on screen, so the layouts come first.
    StartLayoutsSection(onOpenPage, settings.sameGridAllLayouts) { scope.launch { repository.setSameGridAllLayouts(it) } }
    Section("start screen")
    if (LocalConfiguration.current.smallestScreenWidthDp >= LARGE_SCREEN_DP) {
        // Tiles keep about a phone's size on a tablet, so more columns fill the wider screen; auto picks the count.
        MetroText("tiles per row", MetroType.caption, color = colors.subtle, modifier = Modifier.settingAnchor("tiles_per_row"))
        Spacer(Modifier.height(10.dp))
        MetroChoiceGroup(
            listOf(LauncherSettings.AUTO_COLUMNS, 4, 6, 8).map { count ->
                count to if (count == LauncherSettings.AUTO_COLUMNS) "auto" else "$count"
            },
            settings.columns,
            { count -> scope.launch { repository.setColumns(count) } },
        )
        Spacer(Modifier.height(10.dp))
    } else {
        MetroToggle(
            "Show more tiles",
            settings.columns > 4,
            { scope.launch { repository.setColumns(if (it) 6 else 4) } },
            description = if (settings.columns > 4) "Three medium tiles per row" else "Two medium tiles per row",
            modifier = Modifier.settingAnchor("tiles_per_row"),
        )
    }
    MetroText("Start screen padding", MetroType.caption, color = colors.subtle, modifier = Modifier.settingAnchor("start_padding"))
    PaddingSlider(
        "Top",
        settings.startTopPadding,
        LauncherSettings.MIN_START_TOP_PADDING..LauncherSettings.MAX_START_TOP_PADDING,
        LauncherSettings.DEFAULT_START_TOP_PADDING,
    ) { repository.setStartTopPadding(it) }
    PaddingSlider(
        "Bottom",
        settings.startBottomPadding,
        LauncherSettings.MIN_START_BOTTOM_PADDING..LauncherSettings.MAX_START_BOTTOM_PADDING,
        LauncherSettings.DEFAULT_START_BOTTOM_PADDING,
    ) { repository.setStartBottomPadding(it) }
    PaddingSlider(
        "Left",
        settings.startLeftPadding,
        LauncherSettings.MIN_START_SIDE_PADDING..LauncherSettings.MAX_START_SIDE_PADDING,
        LauncherSettings.DEFAULT_START_LEFT_PADDING,
    ) { repository.setStartLeftPadding(it) }
    PaddingSlider(
        "Right",
        settings.startRightPadding,
        LauncherSettings.MIN_START_SIDE_PADDING..LauncherSettings.MAX_START_SIDE_PADDING,
        LauncherSettings.DEFAULT_START_RIGHT_PADDING,
    ) { repository.setStartRightPadding(it) }
    Spacer(Modifier.height(10.dp))
    MetroToggle(
        "Accent colour arrows",
        settings.accentArrows,
        { scope.launch { repository.setAccentArrows(it) } },
        description = "Draw the buttons under the tiles in the accent colour",
        modifier = Modifier.settingAnchor("accent_arrows"),
    )

    BackgroundSettingsSection(settings, repository)
    TileColourSettingsSection(settings, repository)
}

/** A start screen padding slider: the label is "<side> padding", the value in dp. */
@Composable
private fun PaddingSlider(side: String, value: Int, range: IntRange, defaultValue: Int, onSave: suspend (Int) -> Unit) {
    Spacer(Modifier.height(8.dp))
    LabeledSlider("$side padding", value, range, { "$it dp" }, defaultValue = defaultValue, onCommit = onSave)
}

@Composable
internal fun AppListPage(settings: LauncherSettings, repository: SettingsRepository, usageAccess: Boolean? = null) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val usageGranted = usageAccess ?: rememberOnResume { UsageAccess.isGranted(context) }
    Spacer(Modifier.height(36.dp))
    MetroToggle(
        "Your apps on top",
        settings.appListMostUsed,
        { scope.launch { repository.setAppListMostUsed(it) } },
        description = when {
            !usageGranted -> "Five apps above the list. Without usage access only apps opened from Metro count"
            settings.appListUsedMode == UsedAppsMode.RECENT -> "The five apps you opened last, above the list"
            else -> "Your five most used apps of the last week, above the list"
        },
        modifier = Modifier.settingAnchor("app_list_most_used"),
    )
    if (settings.appListMostUsed) {
        Spacer(Modifier.height(8.dp))
        MetroChoiceGroup(
            UsedAppsMode.entries.map { it to it.label },
            settings.appListUsedMode,
            { mode -> scope.launch { repository.setAppListUsedMode(mode) } },
        )
        if (!usageGranted) {
            Spacer(Modifier.height(8.dp))
            MetroButton("turn on usage access", onClick = { UsageAccess.open(context) })
        }
    }
    Spacer(Modifier.height(10.dp))
    MetroToggle(
        "Plain icons in app list",
        settings.appListPlainIcons,
        { scope.launch { repository.setAppListPlainIcons(it) } },
        description = "Show app icons without the coloured square",
        modifier = Modifier.settingAnchor("plain_icons"),
    )
    Spacer(Modifier.height(10.dp))
    MetroText("Scrubber highlight", MetroType.body, modifier = Modifier.settingAnchor("scrubber_highlight"))
    Spacer(Modifier.height(8.dp))
    MetroChoiceGroup(
        ScrubberHighlight.entries.map { it to it.label },
        settings.scrubberHighlight,
        { highlight -> scope.launch { repository.setScrubberHighlight(highlight) } },
    )
    if (settings.scrubberHighlight != ScrubberHighlight.NONE) {
        Spacer(Modifier.height(10.dp))
        MetroText("Highlight position", MetroType.body, modifier = Modifier.settingAnchor("highlight_position"))
        Spacer(Modifier.height(8.dp))
        MetroChoiceGroup(
            ScrubberHighlightPosition.entries.map { it to it.label },
            settings.scrubberHighlightPosition,
            { position -> scope.launch { repository.setScrubberHighlightPosition(position) } },
        )
    }
    Spacer(Modifier.height(16.dp))
    LabeledSlider(
        "Scrubber position",
        settings.scrubberPosition,
        LauncherSettings.MIN_SCRUBBER_POSITION..LauncherSettings.MAX_SCRUBBER_POSITION,
        { "$it%" },
        modifier = Modifier.settingAnchor("scrubber_position"),
        defaultValue = LauncherSettings.DEFAULT_SCRUBBER_POSITION,
    ) { repository.setScrubberPosition(it) }
}

@Composable
internal fun AppearancePage(settings: LauncherSettings, repository: SettingsRepository) {
    val scope = rememberCoroutineScope()
    val colors = Metro.colors
    Section("theme", anchor = "theme")
    MetroChoiceGroup(ThemeMode.entries.map { it to it.name.lowercase() }, settings.theme, { scope.launch { repository.setTheme(it) } })

    Section("accent colour", anchor = "accent_colour")
    val accentName = MetroAccents.firstOrNull { it.second.toArgb() == settings.accent }?.first ?: "custom"
    MetroText(accentName, MetroType.caption, color = colors.accent)
    Spacer(Modifier.height(10.dp))
    AccentGrid(settings.accent) { scope.launch { repository.setAccent(it) } }
    AccentFromBackgroundToggle(settings, repository)

    Section("app icons")
    MetroToggle(
        "Use themed app icons",
        settings.monochromeIcons,
        { scope.launch { repository.setMonochromeIcons(it) } },
        description = "White icons on tiles for apps that provide them",
        modifier = Modifier.settingAnchor("themed_icons"),
    )
    IconPackSettingsSection(settings, repository)
}

@Composable
internal fun TilesPage(settings: LauncherSettings, repository: SettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = Metro.colors
    val notificationAccess = rememberOnResume { NotificationAccess.isGranted(context) }
    // Re-read on resume: the permission can be given or revoked in system settings meanwhile.
    val calendarGranted = rememberOnResume { CalendarSource.hasPermission(context) }
    var calendarJustGranted by remember { mutableStateOf(false) }
    var calendarDeclined by remember { mutableStateOf(false) }
    val calendarAccess = calendarGranted || calendarJustGranted
    val calendarRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        calendarJustGranted = it
        calendarDeclined = !it
    }

    Section("live tiles", anchor = "live_tiles")
    MetroText(
        NOTIFICATION_DISCLOSURE,
        MetroType.caption,
        color = colors.subtle,
    )
    Spacer(Modifier.height(12.dp))
    if (notificationAccess) {
        MetroText("Notification access is on", MetroType.body)
    } else {
        MetroButton("turn on notification access", onClick = {
            context.startActivity(NotificationAccess.settingsIntent(context))
        })
    }
    MetroToggle(
        "Show message text on tiles",
        settings.showNotificationContent,
        { scope.launch { repository.setShowNotificationContent(it) } },
        description = if (settings.showNotificationContent) "Tiles flip to show the latest message" else "Counts only",
        modifier = Modifier.settingAnchor("message_text"),
    )

    Section("calendar", anchor = "calendar")
    if (calendarAccess) {
        MetroText("Calendar tile shows your next appointment", MetroType.body)
    } else {
        MetroButton("show appointments on calendar tile", onClick = {
            calendarRequest.launch(Manifest.permission.READ_CALENDAR)
        })
        if (calendarDeclined) {
            Spacer(Modifier.height(8.dp))
            MetroText(
                "Calendar access was declined. You can allow it in the app's permissions.",
                MetroType.caption,
                color = colors.subtle,
            )
            Spacer(Modifier.height(8.dp))
            MetroButton("open app info", onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            })
        }
    }

    WeatherSettingsSection(settings, repository)
    PhotosSettingsSection()
    PeopleSettingsSection()
    AssistantSettingsSection(settings, repository)
    FeedTileSettings(settings, repository)
}

@Composable
internal fun AboutPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = Metro.colors
    DefaultHomeSection("set as default", header = { Section("default home app", anchor = "default_home") })

    Section("battery", anchor = "battery")
    MetroText(
        "Metro does no background work: live tiles update from notifications as they arrive " +
            "and animate only while you look at them. If tiles stop updating, some phones have " +
            "put the app to sleep: set battery usage to \"Unrestricted\" in app info.",
        MetroType.caption,
        color = colors.subtle,
    )
    Spacer(Modifier.height(10.dp))
    MetroButton("open app info", onClick = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
        )
    })

    Section("setup", anchor = "run_setup")
    MetroText(
        "Go through the first-run setup again: default home app, live tiles and the look.",
        MetroType.caption,
        color = colors.subtle,
    )
    Spacer(Modifier.height(10.dp))
    MetroButton("run setup again", onClick = {
        scope.launch {
            (context.applicationContext as MetroApplication).settings.setOnboardingDone(false)
            Toast.makeText(context, "Setup will show when you go back to the start screen", Toast.LENGTH_LONG).show()
        }
    })

    CrashLogSettingsSection()

    Section("about", anchor = "about")
    MetroText(
        "Metro Launcher ${BuildConfig.VERSION_NAME}",
        MetroType.caption,
        color = colors.subtle,
    )
}
