package io.github.danielphingston.metro.ui.settings

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.widget.Toast
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.danielphingston.metro.ui.components.SearchField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.danielphingston.metro.BuildConfig
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.ScrubberHighlight
import io.github.danielphingston.metro.data.ScrubberHighlightPosition
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.ThemeMode
import io.github.danielphingston.metro.live.CalendarSource
import io.github.danielphingston.metro.live.NotificationAccess
import io.github.danielphingston.metro.ui.LARGE_SCREEN_DP
import io.github.danielphingston.metro.ui.MainActivity
import io.github.danielphingston.metro.ui.components.MetroButton
import io.github.danielphingston.metro.ui.components.MetroChoice
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.components.MetroToggle
import io.github.danielphingston.metro.ui.components.applySystemBars
import io.github.danielphingston.metro.ui.components.metroTilt
import io.github.danielphingston.metro.ui.onboarding.Onboarding
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroAccents
import io.github.danielphingston.metro.ui.theme.MetroTheme
import io.github.danielphingston.metro.ui.theme.MetroType
import io.github.danielphingston.metro.ui.tiles.PeopleSettingsSection
import io.github.danielphingston.metro.ui.tiles.PhotosSettingsSection
import io.github.danielphingston.metro.ui.tiles.WeatherSettingsSection
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = (application as MetroApplication).settings
        val initialPage = SettingsPage.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_PAGE) }
        // Opened from the app drawer before setup has run (the usual first open, before Metro is
        // home): setup opens instead, on the launcher, and this screen never shows.
        val fromDrawer = savedInstanceState == null && initialPage == null &&
            intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        var checked by mutableStateOf(!fromDrawer)
        if (fromDrawer) {
            lifecycleScope.launch {
                // A store that can't be read leaves settings as they open, never a crash.
                val pending = try {
                    Onboarding.pending(this@SettingsActivity, repository)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (pending) {
                    startActivity(Intent(this@SettingsActivity, MainActivity::class.java))
                    finish()
                } else {
                    checked = true
                }
            }
        }
        setContent {
            val settings by repository.settings.collectAsState(initial = null)
            val current = settings?.takeIf { checked } ?: return@setContent
            MetroTheme(current) {
                val colors = Metro.colors
                LaunchedEffect(colors) {
                    applySystemBars(darkIcons = !colors.isDark)
                    window.setBackgroundDrawable(ColorDrawable(colors.background.toArgb()))
                }
                SettingsScreen(current, repository, initialPage)
            }
        }
    }

    internal companion object {
        internal const val EXTRA_PAGE = "page"
        internal const val EXTRA_ANCHOR = "anchor"

        /** Opens settings on [page] (the menu when null), optionally scrolling to [anchor]. */
        fun intent(
            context: android.content.Context,
            page: SettingsPage? = null,
            anchor: String? = null,
        ): android.content.Intent =
            android.content.Intent(context, SettingsActivity::class.java).apply {
                page?.let { putExtra(EXTRA_PAGE, it.name) }
                anchor?.let { putExtra(EXTRA_ANCHOR, it) }
            }
    }
}

/** Re-evaluates [read] whenever the screen resumes, e.g. after returning from system settings. */
@Composable
internal fun <T> rememberOnResume(read: () -> T): T {
    var value by remember { mutableStateOf(read()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { value = read() }
    }
    return value
}

/**
 * One page of the settings: a menu entry with a one-line summary of what is inside. The order of
 * the entries is the order of the menu; only [name] is ever stored (deep links, the open page).
 * [plus] pages belong to Metro Plus. A page with a [parent] is not in the menu: it is reached from
 * its parent (or a link), and back goes there.
 */
internal enum class SettingsPage(val title: String, val summary: String, val parent: SettingsPage? = null, val plus: Boolean = false) {
    START("start", "layouts, tiles per row, padding, background, tile colour"),
    APP_LIST("app list", "your apps on top, plain icons, scrubber highlight and position"),
    SEARCH("search", "search engine, pull distance, smart search"),
    APPEARANCE("appearance", "theme, accent colour, themed icons, icon pack"),
    ANIMATIONS("animations", "launch animation, speed, tilt, live tile flips"),
    TILES("tiles", "weather, photos, people, calendar, notifications"),
    METRO_PLUS("metro plus", "quick settings tiles, assistant, smart search, layouts, gestures"),
    GESTURES("gestures", "double tap, two-finger swipes, sleep", plus = true),
    BACKUP("backup", "export to a file or Google Drive, restore"),
    ABOUT("about", "default home app, battery, setup, crash log, version"),

    // Long lists of the search settings, each on a page of its own (reached from the search page, not listed in the menu).
    SEARCH_IN_APPS("search in apps", "which apps the results can search, and their order", SEARCH),
    SEARCH_KEYWORDS("search keywords", "short words that search one app or site", SEARCH),
    SEARCH_HELP("what can I type?", "the phrases smart search understands", SEARCH),

    // Managed from the start page's layouts section; also opened by a switch tile or search.
    LAYOUTS("layouts", "save and switch start layouts", START, plus = true),
    ;

    /** The menu's line under the title; a Metro Plus page says so while the pack is locked. */
    fun menuSummary(unlocked: Boolean): String = if (plus && !unlocked) "$summary · metro plus" else summary

    companion object {
        /** The pages the settings menu lists, in order. */
        val menu: List<SettingsPage> get() = entries.filter { it.parent == null }
    }
}

@Composable
internal fun SettingsScreen(
    settings: LauncherSettings,
    repository: SettingsRepository,
    initialPage: SettingsPage? = null,
) {
    val colors = Metro.colors
    var page by rememberSaveable { mutableStateOf(initialPage?.name) }
    // The setting a search result asked for; its page scrolls to it and clears it (see settingAnchor).
    val target = remember { SettingTarget() }
    val menuScroll = rememberScrollState()
    val pageScrolls = SettingsPage.entries.associateWith { rememberScrollState() }
    // A sub page goes back to its parent page, any other page to the menu.
    BackHandler(enabled = page != null) { page = SettingsPage.entries.firstOrNull { it.name == page }?.parent?.name }

    CompositionLocalProvider(LocalSettingTarget provides target) {
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize().background(colors.background),
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) },
            label = "settingsPage",
        ) { name ->
            val current = SettingsPage.entries.firstOrNull { it.name == name }
            if (current == null) {
                SettingsMenu(
                    menuScroll,
                    settings,
                    onOpen = { page = it.name },
                    onFind = { entry ->
                        target.anchor = entry.anchor
                        page = entry.page.name
                    },
                )
            } else {
                SettingsPageFrame(current, pageScrolls.getValue(current)) {
                    when (current) {
                        SettingsPage.START -> StartPage(settings, repository, onOpenPage = { page = it.name })
                        SettingsPage.APP_LIST -> AppListPage(settings, repository)
                        SettingsPage.SEARCH -> SearchSettingsSection(
                            settings, repository,
                            onOpenMetroPlus = { page = SettingsPage.METRO_PLUS.name },
                            onOpenPage = { page = it.name },
                        )
                        SettingsPage.SEARCH_IN_APPS -> SearchInAppsPageHost(settings, repository, onOpenMetroPlus = { page = SettingsPage.METRO_PLUS.name })
                        SettingsPage.SEARCH_KEYWORDS -> SearchKeywordsPageHost(settings, repository, onOpenMetroPlus = { page = SettingsPage.METRO_PLUS.name })
                        SettingsPage.SEARCH_HELP -> SearchHelpPageHost(settings, onOpenMetroPlus = { page = SettingsPage.METRO_PLUS.name })
                        SettingsPage.APPEARANCE -> AppearancePage(settings, repository)
                        SettingsPage.ANIMATIONS -> AnimationsPage(settings, repository)
                        SettingsPage.TILES -> TilesPage(settings, repository)
                        SettingsPage.METRO_PLUS -> MetroPlusSettingsSection(
                            settings, repository,
                            onOpenSearchSettings = { page = SettingsPage.SEARCH.name },
                            onOpenGestureSettings = { page = SettingsPage.GESTURES.name },
                        )
                        SettingsPage.BACKUP -> BackupSettingsSection()
                        SettingsPage.ABOUT -> AboutPage()
                        SettingsPage.GESTURES -> PlusGate(
                            "Double tap, two-finger swipes and a pinch on the start screen can open search, the app list, an app, " +
                                "the notification shade or turn the screen off, once Metro Plus is unlocked, a one-time purchase.",
                            onOpenMetroPlus = { page = SettingsPage.METRO_PLUS.name },
                        ) { GesturesPage(settings, repository) }
                        SettingsPage.LAYOUTS -> PlusGate(
                            "Keep more than one start screen, such as work and weekend, each with its own tiles, wallpaper and " +
                                "settings, and switch between them with a tile, from search or from a routine, once Metro Plus is " +
                                "unlocked, a one-time purchase.",
                            onOpenMetroPlus = { page = SettingsPage.METRO_PLUS.name },
                        ) { LayoutsPage() }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsMenu(
    scroll: ScrollState,
    settings: LauncherSettings,
    onOpen: (SettingsPage) -> Unit,
    onFind: (SettingEntry) -> Unit,
) {
    val colors = Metro.colors
    var query by rememberSaveable { mutableStateOf("") }
    // Back clears a search before it leaves settings.
    BackHandler(enabled = query.isNotEmpty()) { query = "" }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        MetroText("METRO LAUNCHER", MetroType.appName, color = colors.subtle)
        MetroText("settings", MetroType.pageTitle, maxLines = 1)
        Spacer(Modifier.height(12.dp))
        SearchField(query, { query = it }, placeholder = "search settings", modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        if (query.isNotBlank()) {
            SettingsSearchResults(query, settings, onFind)
            Spacer(Modifier.height(24.dp))
            return@Column
        }
        // While Metro isn't the home app the ask comes first; the system request goes up only on a tap.
        DefaultHomeSection(
            "set as default home app",
            header = { MetroText("default home app", MetroType.sectionTitle.copy(fontSize = 30.sp), maxLines = 1) },
            footer = { Spacer(Modifier.height(20.dp)) },
        )
        val app = LocalContext.current.applicationContext as? MetroApplication
        val unlocked = app?.purchases?.quickTilesUnlocked?.collectAsState()?.value ?: true
        SettingsPage.menu.forEach { entry ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .metroTilt()
                    .clickable(role = Role.Button) { onOpen(entry) }
                    .padding(vertical = 10.dp),
            ) {
                MetroText(entry.title, MetroType.sectionTitle.copy(fontSize = 30.sp), maxLines = 1)
                MetroText(entry.menuSummary(unlocked), MetroType.caption, color = colors.subtle, maxLines = 3)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
internal fun SettingsPageFrame(page: SettingsPage, scroll: ScrollState, content: @Composable ColumnScope.() -> Unit) {
    val colors = Metro.colors
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        MetroText("METRO SETTINGS", MetroType.appName, color = colors.subtle)
        MetroText(page.title, MetroType.pageTitle.copy(fontSize = if (page.title.length > 12) 34.sp else 46.sp), maxLines = 1)
        content()
        Spacer(Modifier.height(24.dp))
    }
}

/** A settings section heading; feature sections reuse it. [anchor] marks it for settings search (see [settingAnchor]). */
@Composable
internal fun Section(title: String, anchor: String? = null) {
    Spacer(Modifier.height(36.dp))
    MetroText(
        title,
        MetroType.sectionTitle,
        modifier = Modifier.fillMaxWidth().then(if (anchor != null) Modifier.settingAnchor(anchor) else Modifier).padding(bottom = 8.dp),
    )
}

/** The twenty accent colours, five to a row; the chosen one gets a ring. */
@Composable
internal fun AccentGrid(selectedAccent: Int, onPick: (Int) -> Unit) {
    val colors = Metro.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetroAccents.chunked(5).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { (name, color) ->
                    val selected = color.toArgb() == selectedAccent
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .metroTilt()
                            .then(if (selected) Modifier.border(2.dp, colors.foreground) else Modifier)
                            .padding(if (selected) 4.dp else 0.dp)
                            .background(color)
                            .clickable(role = Role.RadioButton) { onPick(color.toArgb()) }
                            .semantics {
                                contentDescription = name
                                this.selected = selected
                            },
                    )
                }
            }
        }
    }
}
