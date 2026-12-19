package io.github.danielphingston.metro.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import io.github.danielphingston.metro.ui.components.MetroChoice
import io.github.danielphingston.metro.ui.tiles.FeedTiles
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.components.MetroToggle
import io.github.danielphingston.metro.ui.components.findActivity
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType

/** What Metro Plus includes, one short line each, as the Metro Plus page lists it above the purchase. */
internal val MetroPlusContents = listOf(
    "quick settings tiles: flashlight, ringer, do not disturb and more",
    "an assistant tile with its latest reply",
    "a tracking tile for parcels arriving today",
    "smart search: calculator, settings, timers, launcher actions",
    "layouts, each with its own tiles, wallpaper and settings",
    "gestures: double tap, two-finger swipes, sleep",
    "a feed tile for Lemmy communities and RSS feeds",
    "an ink tile to write or draw on, with a pen and in any colour",
)

/**
 * The Metro Plus page: the one-time purchase (unlocked, a buy button with Play's price, or not on
 * sale yet) and shortcuts to its settings pages.
 */
@Composable
fun MetroPlusSettingsSection(
    settings: LauncherSettings,
    repository: SettingsRepository,
    onOpenSearchSettings: () -> Unit = {},
    onOpenGestureSettings: () -> Unit = {},
    onOpenTileSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val purchases = (context.applicationContext as MetroApplication).purchases
    val unlocked by purchases.quickTilesUnlocked.collectAsState()
    val price by purchases.quickTilesPrice.collectAsState()

    Spacer(Modifier.height(12.dp))
    val activity = context.findActivity()
    if (unlocked) {
        MetroText("Unlocked", MetroType.body, color = Metro.colors.accent)
        Spacer(Modifier.height(4.dp))
        MetroText(
            "Thank you for supporting Metro. Quick settings, tracking, assistant, feeds, ink, smart search, layouts and gestures are all unlocked.",
            MetroType.caption,
            color = Metro.colors.subtle,
        )
    } else {
        MetroText("Metro Plus adds", MetroType.body)
        Spacer(Modifier.height(4.dp))
        MetroPlusContents.forEach { line ->
            MetroText("·  $line", MetroType.caption, color = Metro.colors.subtle)
        }
        Spacer(Modifier.height(8.dp))
        MetroText("A one-time purchase, no subscription.", MetroType.caption, color = Metro.colors.subtle)
        Spacer(Modifier.height(12.dp))
        if (price != null && activity != null) {
            MetroButton("buy for $price", onClick = { purchases.buyQuickTiles(activity) })
        } else {
            MetroText("Not available yet", MetroType.body, color = Metro.colors.subtle)
        }
    }

    Section("tiles")
    MetroText(
        "Configure the assistant app, feed tiles (Lemmy app), weather, photos, people and calendar on the tiles page.",
        MetroType.caption,
        color = Metro.colors.subtle,
    )
    Spacer(Modifier.height(10.dp))
    MetroButton("tile settings", onClick = onOpenTileSettings)

    Section("smart search")
    MetroText(
        "Search gets a calculator and unit converter, phone settings shortcuts, quick timers and alarms, " +
            "suggestions before you type, launcher actions and the ask row. Each one has its own switch in " +
            "the search settings; smarter app matching stays free.",
        MetroType.caption,
        color = Metro.colors.subtle,
    )
    Spacer(Modifier.height(10.dp))
    MetroButton("search settings", onClick = onOpenSearchSettings)

    Section("gestures")
    MetroText(
        "Double tap, two-finger swipes and a pinch on the start screen can open search, the app list, an app, " +
            "the notification shade or quick settings, or turn the screen off. Each gesture is off until you " +
            "choose what it does.",
        MetroType.caption,
        color = Metro.colors.subtle,
    )
    Spacer(Modifier.height(10.dp))
    MetroButton("gesture settings", onClick = onOpenGestureSettings)
}

/** The "assistant" section on Settings > Tiles: shared assistant app and saved reply reset. */
@Composable
internal fun AssistantSettingsSection(settings: LauncherSettings, repository: SettingsRepository) {
    val context = LocalContext.current
    Section("assistant", anchor = "assistant")
    MetroText(
        "The assistant tile shows the latest reply of the app you pick (read from its notifications, " +
            "on this phone only) and flips to the last question you asked from search. It follows the " +
            "same choice as search's \"ask\" row.",
        MetroType.caption,
        color = Metro.colors.subtle,
    )
    Spacer(Modifier.height(10.dp))
    AssistantChoiceControl(settings, repository)
    Spacer(Modifier.height(10.dp))
    // Once its notification is gone the tile keeps the last reply, on this phone only; this wipes it.
    val lastReply by (context.applicationContext as MetroApplication).assistantReply.reply.collectAsState()
    MetroText(
        "The tile keeps the last reply after its notification is gone. It is stored on this phone only " +
            "and left out of backups.",
        MetroType.caption,
        color = Metro.colors.subtle,
    )
    Spacer(Modifier.height(8.dp))
    if (lastReply != null) {
        MetroButton("clear last reply", onClick = { (context.applicationContext as MetroApplication).assistantReply.clear() })
    } else {
        MetroText("No saved reply", MetroType.caption, color = Metro.colors.subtle)
    }
}

/** The "feed tiles" section: which app Lemmy tiles open their posts in. */
@Composable
internal fun FeedTileSettings(settings: LauncherSettings, repository: SettingsRepository) {
    Section("feed tiles", anchor = "feed_tiles")
    MetroText(
        "Lemmy feed tiles open their posts in this app. Lemmy apps only open the instances they list; " +
            "posts on other instances, and RSS feeds, open in your browser.",
        MetroType.caption,
        color = Metro.colors.subtle,
    )
    Spacer(Modifier.height(10.dp))
    LemmyAppControl(settings, repository)
}

/** The app Lemmy feed tiles open posts in: the browser (the system's choice) or an installed Lemmy app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LemmyAppControl(settings: LauncherSettings, repository: SettingsRepository) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Installed and removed apps show up when the page comes back.
    val apps = rememberOnResume { FeedTiles.lemmyApps(context) }
    val current = settings.lemmyApp
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroChoice("browser", current == null || apps.none { it.packageName == current }, { scope.launch { repository.setLemmyApp(null) } })
        apps.forEach { app -> MetroChoice(app.label, current == app.packageName, { scope.launch { repository.setLemmyApp(app.packageName) } }) }
    }
    if (apps.isEmpty()) {
        Spacer(Modifier.height(8.dp))
        MetroText("No Lemmy app found. Jerboa, Voyager and Thunder are some.", MetroType.caption, color = Metro.colors.subtle)
    } else if (current != null && apps.none { it.packageName == current }) {
        Spacer(Modifier.height(8.dp))
        MetroText("The app chosen before is no longer installed: posts open in your browser.", MetroType.caption, color = Metro.colors.subtle)
    }
}

/**
 * A toggle that needs runtime permissions to work. Turning it on asks for [request] here, the only
 * place it is asked for, and counts as granted only when [required] is among them; if refused it
 * stays off and [why] says what the permission is for. After a refusal the system stops showing
 * its dialog, so the toggle then offers the app info page, where the user can allow it.
 */
@Composable
internal fun PermissionToggle(
    label: String,
    request: Array<String>,
    required: String,
    enabled: Boolean,
    save: suspend (Boolean) -> Unit,
    why: String,
    description: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Granted in system settings too, so look again whenever the screen resumes.
    val granted = rememberOnResume { context.checkSelfPermission(required) == PackageManager.PERMISSION_GRANTED }
    var denied by remember { mutableStateOf(false) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val ok = PermissionLogic.satisfied(results, required)
        denied = !ok
        permanentlyDenied = PermissionLogic.permanentlyDenied(
            denied = !ok,
            shouldShowRationale = context.findActivity()?.shouldShowRequestPermissionRationale(required) ?: true,
        )
        if (ok) scope.launch { save(true) }
    }
    val openAppInfo = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
    MetroToggle(
        label,
        enabled && granted,
        { on ->
            if (!on) {
                denied = false
                permanentlyDenied = false
                scope.launch { save(false) }
            } else {
                when (PermissionLogic.step(granted, permanentlyDenied)) {
                    PermissionStep.SAVE -> scope.launch { save(true) }
                    PermissionStep.REQUEST -> launcher.launch(request)
                    PermissionStep.OPEN_APP_INFO -> openAppInfo()
                }
            }
        },
        description,
    )
    if (denied && !granted) MetroText(why, MetroType.caption, color = Metro.colors.subtle)
    if (permanentlyDenied && !granted) MetroButton("open app info", onClick = openAppInfo)
}
