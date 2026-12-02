package io.github.danielphingston.metro.ui.onboarding

import android.os.Process
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import io.github.danielphingston.metro.data.UsageAccess
import io.github.danielphingston.metro.data.UsedAppsRules
import io.github.danielphingston.metro.live.UserSerials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.ThemeMode
import io.github.danielphingston.metro.live.NotificationAccess
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.data.StartBackground
import io.github.danielphingston.metro.ui.components.MetroChoiceGroup
import io.github.danielphingston.metro.ui.settings.AccentFromBackgroundToggle
import io.github.danielphingston.metro.ui.settings.BackgroundChoice
import io.github.danielphingston.metro.ui.settings.TileTransparencySlider
import io.github.danielphingston.metro.ui.settings.AccentGrid
import io.github.danielphingston.metro.ui.settings.NOTIFICATION_DISCLOSURE
import io.github.danielphingston.metro.ui.settings.RestoreFromBackupButton
import io.github.danielphingston.metro.ui.settings.DefaultHome
import io.github.danielphingston.metro.ui.settings.DefaultHomeSection
import io.github.danielphingston.metro.ui.settings.rememberOnResume
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The first-run setup: a full-screen overlay above the launcher, one step per page. Back goes to
 * the previous step and never leaves it. Skip jumps to the last step, making Metro the home app,
 * never past it; that step ends the setup through [onFinish] with "done" (or "not now" while Metro
 * isn't home), or once the system's request has made Metro home. Hints show on start after the
 * steps were walked, not after a skip or a restored backup. Before the home request goes up the
 * setup is stored as finished ([onSaveBeforeHomeAsk]), because becoming home can restart the
 * launcher. It is not a separate activity, so Home leaves it where it is.
 */
@Composable
internal fun OnboardingScreen(
    settings: LauncherSettings,
    onFinish: (withHints: Boolean) -> Unit,
    /** Where the setup opens; the first step, except for screenshots of the others. */
    initialStep: OnboardingStep = OnboardingStep.WELCOME,
    /** Stores the setup as finished, keeping it up, just before the home request goes up. */
    onSaveBeforeHomeAsk: suspend (withHints: Boolean) -> Unit = {},
) {
    val colors = Metro.colors
    val context = LocalContext.current
    // Null in a Compose preview (Android Studio, the Android CLI), which runs without the app object:
    // the steps then read the same settings store directly and the grid step shows no tiles of its own.
    val app = context.applicationContext as? MetroApplication
    val repository = app?.settings ?: remember(context) { SettingsRepository(context) }
    // The user's own tiles, for the grid step's preview.
    val tiles by (app?.tiles?.tiles ?: remember { MutableStateFlow(null) }).collectAsState()
    var stepIndex by rememberSaveable { mutableIntStateOf(initialStep.ordinal) }
    // Skipped to the last step: the user knows their way around, so no hints on start after.
    var skipped by rememberSaveable { mutableStateOf(false) }
    val isHome = rememberOnResume { DefaultHome.isHome(context) }
    val step = OnboardingStep.entries[stepIndex.coerceIn(0, OnboardingStep.entries.lastIndex)]
    val scroll = rememberScrollState()

    fun go(target: OnboardingStep?) {
        if (target != null) stepIndex = target.ordinal
    }
    // Back only unwinds the setup; on the first step it is swallowed rather than leaving it by accident.
    BackHandler { go(step.previous) }

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            // Swallow touches so nothing reaches the start screen underneath.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .semantics { paneTitle = "setup" }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            MetroText("METRO LAUNCHER  ${step.ordinal + 1}/${OnboardingStep.entries.size}", MetroType.appName, color = colors.subtle)
            MetroText(
                titleOf(step),
                MetroType.pageTitle,
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(20.dp))
            when (step) {
                OnboardingStep.WELCOME -> WelcomeStep(onRestored = { onFinish(false) })
                OnboardingStep.YOUR_APPS -> YourAppsStep()
                OnboardingStep.LIVE_TILES -> LiveTilesStep()
                OnboardingStep.LOOK -> LookStep(settings, repository)
                OnboardingStep.BACKGROUND -> BackgroundStep(settings, repository)
                OnboardingStep.GRID -> StartGridStep(settings, repository, tiles.orEmpty())
                OnboardingStep.HOME -> HomeStep(
                    beforeAsk = { onSaveBeforeHomeAsk(!skipped) },
                    onHome = { onFinish(!skipped) },
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (step.isLast) {
                MetroButton(if (isHome) "done" else "not now", onClick = { onFinish(!skipped) }, modifier = Modifier.weight(1f))
            } else {
                MetroButton(
                    "skip",
                    onClick = {
                        skipped = true
                        go(OnboardingStep.HOME)
                    },
                    modifier = Modifier.weight(1f),
                )
                MetroButton("next", onClick = { go(step.next) }, modifier = Modifier.weight(1f))
            }
        }
    }
}

private fun titleOf(step: OnboardingStep) = when (step) {
    OnboardingStep.WELCOME -> "welcome"
    OnboardingStep.YOUR_APPS -> "your apps"
    OnboardingStep.LIVE_TILES -> "live tiles"
    OnboardingStep.LOOK -> "your look"
    OnboardingStep.BACKGROUND -> "background"
    OnboardingStep.GRID -> "your start"
    OnboardingStep.HOME -> "make it home"
}

@Composable
private fun WelcomeStep(onRestored: () -> Unit) {
    val colors = Metro.colors

    MetroText(
        "Metro puts your apps on a start screen of tiles that come alive with your notifications, " +
            "in the style of Windows Phone.",
        MetroType.body,
    )
    Spacer(Modifier.height(12.dp))
    MetroText("A few quick choices and you are ready. You can change all of them later in settings.", MetroType.caption, color = colors.subtle)
    Spacer(Modifier.height(24.dp))
    MetroText("Moving from another phone? Bring your tiles and settings back from a backup.", MetroType.caption, color = colors.subtle)
    Spacer(Modifier.height(10.dp))
    // A restored backup is the user's own setup: nothing is left to ask.
    RestoreFromBackupButton(onRestored = onRestored)
}

/**
 * Offers to pin the apps used most this past week across the top of start, bigger the more they
 * are used ([UsedAppsRules.setupPins]). Usage access is asked for only on the tap, and the week is
 * read once, then; skipping leaves start with its default tiles.
 */
@Composable
private fun YourAppsStep() {
    val context = LocalContext.current
    val colors = Metro.colors
    val app = context.applicationContext as? MetroApplication
    val scope = rememberCoroutineScope()
    val access = rememberOnResume { UsageAccess.isGranted(context) }
    // Asked for access on the tap: pin once it is given and the user is back here.
    var waitingForAccess by rememberSaveable { mutableStateOf(false) }
    var pinned by rememberSaveable { mutableStateOf<Int?>(null) }
    var pinning by remember { mutableStateOf(false) }
    fun pin() {
        if (app == null || pinning) return
        pinning = true
        scope.launch {
            // A read the system refuses pins nothing rather than ending setup.
            val pins = try {
                withContext(Dispatchers.IO) {
                    app.appUsage.refresh(week = true, today = false)
                    UsedAppsRules.setupPins(
                        app.apps.apps.value.orEmpty(),
                        app.appUsage.snapshot.value,
                        app.searchHistory.data.value,
                        UserSerials.of(context, Process.myUserHandle()),
                        context.packageName,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            app.tiles.pinOnTop(pins)
            pinned = pins.size
            pinning = false
        }
    }
    LaunchedEffect(access, waitingForAccess) {
        if (access && waitingForAccess) {
            waitingForAccess = false
            pin()
        }
    }

    MetroText(
        "Pin the apps you use most to the top of your start screen, bigger the more you use them.",
        MetroType.body,
    )
    Spacer(Modifier.height(12.dp))
    MetroText(
        "Metro needs usage access to see how long you used each app this past week. It reads that only while Metro is on screen, and keeps it on this phone.",
        MetroType.caption,
        color = colors.subtle,
    )
    Spacer(Modifier.height(16.dp))
    when (val count = pinned) {
        null -> MetroButton(
            "pin my most used apps",
            onClick = { if (access) pin() else waitingForAccess = UsageAccess.open(context) },
        )
        0 -> MetroText("No app use to go by yet, so your start keeps its tiles.", MetroType.body, color = colors.accent)
        else -> MetroText("✓ Pinned $count apps to the top of start", MetroType.body, color = colors.accent)
    }
    Spacer(Modifier.height(10.dp))
    MetroText("Skip this and your start keeps the tiles it came with.", MetroType.caption, color = colors.subtle)
}

@Composable
private fun LiveTilesStep() {
    val context = LocalContext.current
    val colors = Metro.colors
    // Re-read on resume: the permission is given in system settings, and the user comes back here.
    val granted = rememberOnResume { NotificationAccess.isGranted(context) }

    MetroText(NOTIFICATION_DISCLOSURE, MetroType.caption, color = colors.subtle)
    Spacer(Modifier.height(12.dp))
    if (granted) {
        MetroText("✓ Notification access is on", MetroType.body, color = colors.accent)
    } else {
        MetroButton("turn on notification access", onClick = {
            context.startActivity(NotificationAccess.settingsIntent(context))
        })
        Spacer(Modifier.height(10.dp))
        MetroText("You can skip this and turn it on later in settings, tiles.", MetroType.caption, color = colors.subtle)
    }
}

@Composable
private fun LookStep(settings: LauncherSettings, repository: SettingsRepository) {
    val colors = Metro.colors
    val scope = rememberCoroutineScope()

    MetroText("theme", MetroType.sectionTitle, modifier = Modifier.padding(bottom = 8.dp))
    MetroChoiceGroup(ThemeMode.entries.map { it to it.name.lowercase() }, settings.theme, { scope.launch { repository.setTheme(it) } })
    Spacer(Modifier.height(24.dp))
    MetroText("accent colour", MetroType.sectionTitle, modifier = Modifier.padding(bottom = 8.dp))
    AccentGrid(settings.accent) { scope.launch { repository.setAccent(it) } }
    Spacer(Modifier.height(10.dp))
    MetroText("The change shows straight away.", MetroType.caption, color = colors.subtle)
}

@Composable
internal fun BackgroundStep(settings: LauncherSettings, repository: SettingsRepository) {
    MetroText(
        "Plain, one of your photos, or your phone's wallpaper.",
        MetroType.caption,
        color = Metro.colors.subtle,
    )
    Spacer(Modifier.height(16.dp))
    BackgroundChoice(settings, repository)
    AccentFromBackgroundToggle(settings, repository)
    // Only where something shows through the tiles; a solid page has nothing behind them.
    if (settings.background != StartBackground.SOLID) {
        Spacer(Modifier.height(16.dp))
        TileTransparencySlider(settings, repository)
    }
}

/**
 * The last step: make Metro the home app. The system's request goes up only on a tap, after
 * [beforeAsk] has stored the setup as finished; once it makes Metro home, [onHome] ends the setup.
 */
@Composable
private fun HomeStep(beforeAsk: suspend () -> Unit, onHome: () -> Unit) {
    val context = LocalContext.current
    val colors = Metro.colors
    val isHome = rememberOnResume { DefaultHome.isHome(context) }
    MetroText("Your start screen is ready. Short tips will show on it as you go.", MetroType.body, color = colors.foreground)
    Spacer(Modifier.height(12.dp))
    MetroText("You can run this setup again from settings, about.", MetroType.caption, color = colors.subtle)
    if (isHome) {
        Spacer(Modifier.height(24.dp))
        MetroText("✓ Metro is your home app", MetroType.body, color = colors.accent)
    } else {
        DefaultHomeSection(
            "set as default home app",
            header = { Spacer(Modifier.height(24.dp)) },
            footer = {
                Spacer(Modifier.height(10.dp))
                MetroText("Not now keeps your current home app. Settings has this at the top.", MetroType.caption, color = colors.subtle)
            },
            beforeAsk = beforeAsk,
            onResult = { home -> if (home) onHome() },
        )
    }
}
