package io.github.danielphingston.metro.ui.settings

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.danielphingston.metro.data.SafeStart
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType
import kotlinx.coroutines.flow.first

/** Where making Metro the default home app stands. */
internal enum class HomeStep {
    /** Metro is the home app: nothing to show. */
    DONE,

    /** Ask with the system's own request. */
    ASK,

    /** The request was refused, didn't take, or this phone has none: send the user to the home app setting. */
    SETTINGS,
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
}

/**
 * The "set as default home app" ask, for the settings menu, setup and Settings > About: the
 * system's request first, then the home app setting when that request didn't make Metro the home
 * app. Shows nothing once Metro is home. [askLabel] is the first button's words. With [askNow] the
 * request goes up by itself once this screen is in front (setup's first page); [onAsked] is told
 * when it went up, so the caller can keep it from going up again.
 *
 * The request is started for a result from this screen's activity: the system needs the calling
 * app, which only a for-result start gives it.
 */
@Composable
internal fun DefaultHomeSection(
    askLabel: String,
    header: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
    askNow: Boolean = false,
    onAsked: () -> Unit = {},
) {
    val context = LocalContext.current
    val isHome = rememberOnResume { DefaultHome.isHome(context) }
    val current = rememberOnResume { DefaultHome.currentHomeName(context) }
    var askedWithoutEffect by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        askedWithoutEffect = !DefaultHome.isHome(context)
    }
    val step = DefaultHomeRules.step(isHome, DefaultHome.canAsk(context), askedWithoutEffect)
    val ask = {
        val intent = DefaultHome.requestIntent(context)
        val started = intent != null && try {
            request.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
        // No request on this phone: the setting is the only way, so open it.
        if (!started) {
            askedWithoutEffect = true
            DefaultHome.openSettings(context)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnAsked by rememberUpdatedState(onAsked)
    LaunchedEffect(askNow, step) {
        if (!askNow || step != HomeStep.ASK) return@LaunchedEffect
        // A request started before the screen is in front can be dropped by the system.
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        currentOnAsked()
        ask()
    }
    if (step == HomeStep.DONE) return
    header()
    DefaultHomeContent(
        step = step,
        currentHome = current,
        askLabel = askLabel,
        onAsk = ask,
        onOpenSettings = { DefaultHome.openSettings(context) },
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
    }
}
