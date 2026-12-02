package io.github.danielphingston.metro

import androidx.datastore.preferences.core.edit
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.metroDataStore
import io.github.danielphingston.metro.ui.onboarding.Onboarding
import io.github.danielphingston.metro.ui.onboarding.OnboardingState
import io.github.danielphingston.metro.ui.start.CoachMark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Making Metro the home app can restart the launcher, with a fresh activity that has none of the
 * setup's saved place. Setup must then not open again on its first page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SetupRestartTest {
    private val context = RuntimeEnvironment.getApplication()
    private val settings = SettingsRepository(context)

    /** Whether a launcher started now (a new activity reading the store) shows setup, once it has read it. */
    private suspend fun shownAfterRestart(scope: CoroutineScope): Boolean =
        withTimeoutOrNull(1_000) { OnboardingState(context, settings, scope).visible.first { it } } ?: false

    @Test
    fun aRestartAfterTheHomeRequestLandsOnStartNotBackInSetup() = runBlocking {
        context.metroDataStore.edit { it.clear() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            // A fresh install: setup is up.
            val first = OnboardingState(context, settings, scope)
            assertTrue(withTimeout(1_000) { first.visible.first { it } })
            // A restart half way through setup (granting notification access, say) comes back to it.
            assertTrue(shownAfterRestart(scope))
            assertTrue(Onboarding.pending(context, settings))

            // "set as default home app": stored as finished before the request goes up, and still up here.
            first.saveBeforeHomeAsk(withHints = true)
            assertTrue(first.visible.value)
            assertEquals(CoachMark.ALL, settings.coachMarks.first())

            // Accepting makes Metro home and the system starts the launcher afresh: start, not setup.
            assertFalse(shownAfterRestart(scope))
            // Nor does the app drawer's entry hand over to setup again.
            assertFalse(Onboarding.pending(context, settings))

            // The request came back (made home, or declined then "not now"): the overlay goes.
            first.finish(withHints = true)
            assertFalse(withTimeout(1_000) { first.visible.first { !it } })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun skippingToTheHomeStepThenAskingShowsNoHints() = runBlocking {
        context.metroDataStore.edit { it.clear() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val first = OnboardingState(context, settings, scope)
            withTimeout(1_000) { first.visible.first { it } }
            first.saveBeforeHomeAsk(withHints = false)
            assertEquals(0, settings.coachMarks.first())
            assertFalse(shownAfterRestart(scope))
        } finally {
            scope.cancel()
        }
    }
}
