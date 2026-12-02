package io.github.danielphingston.metro.ui.onboarding

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.metroDataStore
import io.github.danielphingston.metro.ui.start.CoachMark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The steps of the first-run setup, in order. */
internal enum class OnboardingStep {
    WELCOME, YOUR_APPS, LIVE_TILES, LOOK, BACKGROUND, GRID, HOME;

    val next: OnboardingStep? get() = entries.getOrNull(ordinal + 1)
    val previous: OnboardingStep? get() = entries.getOrNull(ordinal - 1)
    val isLast: Boolean get() = next == null
}

object Onboarding {
    /**
     * Whether the first-run setup shows. [layoutSaved] is whether a tile layout had been saved when
     * the launcher started, [done] the stored `onboarding_done` flag. Unset means a genuine first
     * run only (an existing install, or a restored backup, already has a layout); an explicit
     * false is "run setup again" from the about page, which shows it whatever the layout.
     */
    fun shouldShow(layoutSaved: Boolean, done: Boolean?): Boolean = when (done) {
        true -> false
        false -> true
        null -> !layoutSaved
    }

    /** Whether setup is still to run, read from the store; for the app drawer's entry, which hands over to it. */
    suspend fun pending(context: Context, settings: SettingsRepository): Boolean =
        shouldShow(layoutSaved(context), settings.onboardingDone.first())

    internal suspend fun layoutSaved(context: Context): Boolean =
        context.metroDataStore.data.first()[stringPreferencesKey("tiles")] != null
}

/**
 * Whether the setup overlay is up. Whether a layout existed is read once from the store, before
 * the default layout is first saved, so the setup stays up while it runs, until [finish].
 *
 * Making Metro the home app can restart the launcher: the system starts the new home activity
 * afresh, with none of the setup's saved place, and a setup still stored as pending would then
 * open again on its first page. So [saveBeforeHomeAsk] stores the setup as finished before the
 * request goes up, and only holds the overlay up in this launcher until the request comes back.
 */
internal class OnboardingState(
    context: Context,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    /** Held up after [saveBeforeHomeAsk] while the home request is out; never stored. */
    private val holding = MutableStateFlow(false)

    val visible: StateFlow<Boolean> = combine(
        flow {
            val layoutSaved = Onboarding.layoutSaved(context)
            // Remember that the setup is pending: the default layout is saved right after this, and a
            // process killed while the user is away granting notification access would otherwise come
            // back looking like an existing install and never show the rest.
            if (!layoutSaved && settings.onboardingDone.first() == null) settings.setOnboardingDone(false)
            emitAll(settings.onboardingDone.map { Onboarding.shouldShow(layoutSaved, it) })
        },
        holding,
    ) { stored, held -> stored || held }.stateIn(scope, SharingStarted.Eagerly, false)

    /**
     * Stores the setup as finished, as [finish] does, and returns once it is written, but keeps the
     * overlay up here: the home request goes up next, and a restart while it is out lands on start.
     */
    suspend fun saveBeforeHomeAsk(withHints: Boolean) {
        holding.value = true
        settings.finishOnboarding(if (withHints) CoachMark.ALL else 0)
    }

    /**
     * Ends the setup for good. [withHints] (only "done" at the end of the steps) shows the start
     * screen hints next; skipping, or restoring a backup, means the user knows their way around.
     */
    fun finish(withHints: Boolean = false) {
        holding.value = false
        scope.launch { settings.finishOnboarding(if (withHints) CoachMark.ALL else 0) }
    }
}
