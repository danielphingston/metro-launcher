package io.github.danielphingston.metro.ui.settings

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.io.File
import java.io.IOException
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.danielphingston.metro.BuildConfig
import io.github.danielphingston.metro.data.SafeStart
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType

/** Where making Metro the default home app stands. */
internal enum class HomeStep {
    /** Metro is the home app: nothing to show. */
    DONE,

    /** Ask with the system's own request. */
    ASK,

    /** The request was refused, didn't take, or this phone has none: send the user to the home app setting. */
    SETTINGS,
}

/** What came of one system request. */
internal enum class RequestOutcome {
    /** Metro holds the home role now. */
    HOME,

    /** The phone showed a page of its own in place of the dialog; the user may still pick Metro there. */
    PAGE,

    /** The phone turned the request down by itself, with nothing shown. */
    SKIPPED,

    /** The dialog was shown and closed without Metro. */
    DECLINED,
}

/** The default home rules, with no Android so they can be tested. */
internal object DefaultHomeRules {
    /**
     * Some phones (One UI among them) send the request to a default apps page and come back without
     * Metro holding the role; after one such try the button opens the home app setting instead.
     */
    fun step(isHome: Boolean, canAsk: Boolean, askedWithoutEffect: Boolean): HomeStep = when {
        isHome -> HomeStep.DONE
        !canAsk || askedWithoutEffect -> HomeStep.SETTINGS
        else -> HomeStep.ASK
    }

    /** The home app setting where the phone has one, else Settings itself. */
    fun settingsIntents(): List<Intent> = listOf(Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_SETTINGS))

    /**
     * Below this, a request that came back without Metro as home was never shown: nobody reads and
     * dismisses a dialog that fast, so the phone turned it down by itself (after "don't ask again",
     * or a phone that skips it).
     */
    const val SKIPPED_UNDER_MILLIS = 700L

    /** How a request came back, from what Metro could see while it was out. */
    fun outcome(isHome: Boolean, stopped: Boolean, elapsedMillis: Long): RequestOutcome = when {
        isHome -> RequestOutcome.HOME
        // Our screen went fully away: the phone opened a page of its own (One UI's default apps page).
        stopped -> RequestOutcome.PAGE
        elapsedMillis < SKIPPED_UNDER_MILLIS -> RequestOutcome.SKIPPED
        else -> RequestOutcome.DECLINED
    }

    /** The line preview builds show under the button, so a phone that won't ask can be told apart. */
    fun describe(outcome: RequestOutcome, resultCode: Int, elapsedMillis: Long): String {
        val what = when (outcome) {
            RequestOutcome.HOME -> "Metro is home now"
            RequestOutcome.PAGE -> "the phone opened a page instead of a dialog"
            RequestOutcome.SKIPPED -> "the phone closed it without showing a dialog"
            RequestOutcome.DECLINED -> "a dialog was shown and closed"
        }
        return "last request: $what (result $resultCode, $elapsedMillis ms)"
    }

    /** Whether a screen with [autoAsk] puts up the system request by itself: once per install, and only while Metro isn't home. */
    fun shouldAutoAsk(autoAsk: Boolean, step: HomeStep, askedBefore: Boolean): Boolean =
        autoAsk && step == HomeStep.ASK && !askedBefore

    /** What the system's home lookup answered, as a name to show; null for none, Metro, or the "pick one" chooser. */
    fun currentHomeName(packageName: String?, label: String?, ownPackage: String): String? = when {
        packageName == null || packageName == ownPackage || packageName == "android" -> null
        else -> label?.takeIf { it.isNotBlank() }
    }
}

/** The phone's side of [DefaultHomeRules]: every call is wrapped, so a phone without a piece never crashes. */
internal object DefaultHome {
    private fun roles(context: Context): RoleManager? = context.getSystemService(RoleManager::class.java)

    fun isHome(context: Context): Boolean = try {
        roles(context)?.isRoleHeld(RoleManager.ROLE_HOME) == true
    } catch (_: RuntimeException) {
        false
    }

    /** Whether the phone has the system's request at all; a request that then can't open falls back to the setting. */
    fun canAsk(context: Context): Boolean = roles(context) != null

    fun requestIntent(context: Context): Intent? = try {
        roles(context)?.createRequestRoleIntent(RoleManager.ROLE_HOME)
    } catch (_: RuntimeException) {
        null
    }

    /** The home app the home button opens now, by name; null when there is none or the phone asks each time. */
    fun currentHomeName(context: Context): String? = try {
        val info = context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo
        DefaultHomeRules.currentHomeName(info?.packageName, info?.loadLabel(context.packageManager)?.toString(), context.packageName)
    } catch (_: RuntimeException) {
        null
    }

    fun openSettings(context: Context): Boolean =
        SafeStart.first(DefaultHomeRules.settingsIntents()) { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    /** Kept in the no-backup folder: a new phone asks again. */
    private fun askedMarker(context: Context) = File(context.noBackupFilesDir, "default_home_asked")

    fun askedBefore(context: Context): Boolean = askedMarker(context).exists()

    fun markAsked(context: Context) {
        try {
            askedMarker(context).createNewFile()
        } catch (_: IOException) {
            // Worst case it asks once more next time.
        }
    }
}

/**
 * The "set as default home app" ask, for the settings menu, onboarding and Settings > About: the
 * system's request first, then the home app setting when that request didn't make Metro the home
 * app. Shows nothing once Metro is home. [askLabel] is the first button's words. With [autoAsk] the
 * request goes up by itself the first time this shows on this install, as other launchers do on
 * first open.
 *
 * The request is started for a result from this screen's activity (the system needs the calling
 * app, which only a for-result start gives it). How it comes back decides what follows: turned down
 * with nothing shown opens the home app setting straight away, so one tap always leads somewhere.
 */
@Composable
internal fun DefaultHomeSection(
    askLabel: String,
    header: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
    autoAsk: Boolean = false,
) {
    val context = LocalContext.current
    val isHome = rememberOnResume { DefaultHome.isHome(context) }
    val current = rememberOnResume { DefaultHome.currentHomeName(context) }
    var askedWithoutEffect by rememberSaveable { mutableStateOf(false) }
    var launchedAt by rememberSaveable { mutableLongStateOf(0L) }
    var lastRequest by rememberSaveable { mutableStateOf<String?>(null) }
    // Whether this screen was fully hidden while the request was out: a page, not a dialog, came up.
    val stopped = remember { booleanArrayOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP && launchedAt != 0L) stopped[0] = true }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val elapsed = if (launchedAt == 0L) Long.MAX_VALUE else SystemClock.elapsedRealtime() - launchedAt
        val outcome = DefaultHomeRules.outcome(DefaultHome.isHome(context), stopped[0], elapsed)
        launchedAt = 0L
        stopped[0] = false
        askedWithoutEffect = outcome != RequestOutcome.HOME
        if (BuildConfig.PREVIEW) lastRequest = DefaultHomeRules.describe(outcome, result.resultCode, elapsed)
        // Turned down with nothing shown: the setting is the only way left, so open it now.
        if (outcome == RequestOutcome.SKIPPED) DefaultHome.openSettings(context)
    }
    val step = DefaultHomeRules.step(isHome, DefaultHome.canAsk(context), askedWithoutEffect)
    val ask = {
        val intent = DefaultHome.requestIntent(context)
        val started = intent != null && try {
            stopped[0] = false
            launchedAt = SystemClock.elapsedRealtime()
            request.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            launchedAt = 0L
            false
        }
        if (!started) {
            askedWithoutEffect = true
            if (BuildConfig.PREVIEW) lastRequest = "last request: the phone has no home app request (intent ${if (intent == null) "missing" else "not found"})"
            DefaultHome.openSettings(context)
        }
    }
    LaunchedEffect(step) {
        if (DefaultHomeRules.shouldAutoAsk(autoAsk, step, DefaultHome.askedBefore(context))) {
            DefaultHome.markAsked(context)
            ask()
        }
    }
    if (step == HomeStep.DONE) return
    header()
    DefaultHomeContent(
        step = step,
        currentHome = current,
        askLabel = askLabel,
        onAsk = ask,
        onOpenSettings = { DefaultHome.openSettings(context) },
        note = lastRequest,
    )
    footer()
}

/** The ask as drawn, without the phone: for [DefaultHomeSection] and its screenshots. */
@Composable
internal fun DefaultHomeContent(
    step: HomeStep,
    currentHome: String?,
    askLabel: String,
    onAsk: () -> Unit,
    onOpenSettings: () -> Unit,
    /** Preview builds only: how the last request came back. */
    note: String? = null,
) {
    if (step == HomeStep.DONE) return
    val colors = Metro.colors
    Column {
        MetroText("Make Metro your home screen so the home button opens your start screen.", MetroType.caption, color = colors.subtle)
        if (currentHome != null) {
            Spacer(Modifier.height(6.dp))
            MetroText("Home app now: $currentHome", MetroType.caption, color = colors.subtle)
        }
        Spacer(Modifier.height(10.dp))
        if (step == HomeStep.ASK) {
            MetroButton(askLabel, onClick = onAsk)
        } else {
            MetroText("Pick Metro under Home app, then come back.", MetroType.caption, color = colors.subtle)
            Spacer(Modifier.height(10.dp))
            MetroButton("open home app settings", onClick = onOpenSettings)
        }
        if (note != null) {
            Spacer(Modifier.height(6.dp))
            MetroText(note, MetroType.caption, color = colors.subtle)
        }
    }
}
