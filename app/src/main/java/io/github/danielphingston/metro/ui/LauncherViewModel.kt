package io.github.danielphingston.metro.ui

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.data.LayoutShortcuts
import io.github.danielphingston.metro.data.AppInfo
import io.github.danielphingston.metro.data.AssistantChoice
import io.github.danielphingston.metro.data.LastAsked
import io.github.danielphingston.metro.data.SavedReply
import io.github.danielphingston.metro.data.BackgroundPhoto
import io.github.danielphingston.metro.data.DefaultApps
import io.github.danielphingston.metro.data.DefaultLayout
import io.github.danielphingston.metro.data.IconCache
import io.github.danielphingston.metro.data.PhotoAccess
import io.github.danielphingston.metro.data.AppKey
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.HistoryData
import io.github.danielphingston.metro.data.Purchases
import io.github.danielphingston.metro.data.SmartFeature
import io.github.danielphingston.metro.data.StartEdit
import io.github.danielphingston.metro.data.LayoutSet
import io.github.danielphingston.metro.data.StartLayoutRepository
import io.github.danielphingston.metro.ui.tiles.WidgetTiles
import io.github.danielphingston.metro.ui.start.TileKeys
import io.github.danielphingston.metro.ui.tiles.LayoutSwitchTiles
import io.github.danielphingston.metro.data.TileContent
import io.github.danielphingston.metro.data.ToolLabels
import io.github.danielphingston.metro.data.ActionIcon
import io.github.danielphingston.metro.data.TileRepository
import io.github.danielphingston.metro.data.TileSize
import io.github.danielphingston.metro.data.TileSpan
import io.github.danielphingston.metro.data.TileSpec
import io.github.danielphingston.metro.data.UsageSnapshot
import io.github.danielphingston.metro.data.UsedAppsMode
import io.github.danielphingston.metro.data.UsedAppsRules
import io.github.danielphingston.metro.ui.tiles.acquireTileResources
import io.github.danielphingston.metro.live.AppNotifications
import io.github.danielphingston.metro.live.feed.FeedAddress
import io.github.danielphingston.metro.live.MeFeed
import io.github.danielphingston.metro.live.MeSnapshot
import io.github.danielphingston.metro.live.CalendarSource
import io.github.danielphingston.metro.live.NotificationHub
import io.github.danielphingston.metro.live.UserSerials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.danielphingston.metro.ui.onboarding.OnboardingState
import java.io.FileNotFoundException

/**
 * A tile ready to draw. [app] is the app the tile belongs to (for app, shortcut and widget
 * tiles); built-in tiles such as weather have none. [children] is filled for folders.
 */
data class ResolvedTile(
    val spec: TileSpec,
    val app: AppInfo?,
    val label: String,
    val children: List<ResolvedTile> = emptyList(),
)

/**
 * A most used apps tile's [i]th app, drawn as a child at [size] (its icon's size when the tile grows
 * by use); its negative id never meets a saved tile's.
 */
internal fun usedAppChild(i: Int, app: AppInfo, size: TileSize = TileSize.SMALL) =
    ResolvedTile(TileSpec(-(i + 1L), size, TileContent.App(app.key)), app, app.label)

/** What start's most used apps tiles are drawn from: the reads, and the apps ranked for each mode in use. */
private data class UsedAppsRanking(val usage: UsageSnapshot, val history: HistoryData, val byMode: Map<UsedAppsMode, List<AppInfo>>)

/** The app list's used apps group: which [mode] it shows, and its [apps] (none while it is off). */
data class UsedAppsGroup(val mode: UsedAppsMode, val apps: List<AppInfo>) {
    companion object {
        val NONE = UsedAppsGroup(UsedAppsMode.MOST_USED, emptyList())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LauncherViewModel(application: Application) : AndroidViewModel(application) {
    private val metro = application as MetroApplication
    val icons: IconCache = metro.icons

    /** The first-run setup; created before the default layout is saved, which it tells apart. */
    internal val onboarding = OnboardingState(application, metro.settings, viewModelScope)

    /** The start screen hints still to show after setup, as CoachMark bits; read only while start is visible. */
    val coachMarks: StateFlow<Int> = metro.settings.coachMarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** The hint [mark] has been seen (its gesture done, or tapped away). */
    internal fun coachMarkSeen(mark: io.github.danielphingston.metro.ui.start.CoachMark) {
        viewModelScope.launch { metro.settings.clearCoachMarks(mark.bit) }
    }

    /** The Metro Plus pack: whether it is unlocked, its Play price, and how to buy it. */
    val quickTilesUnlocked: StateFlow<Boolean> = metro.purchases.quickTilesUnlocked
    val quickTilesPrice: StateFlow<String?> = metro.purchases.quickTilesPrice

    fun buyQuickTiles(activity: Activity) = metro.purchases.buyQuickTiles(activity)

    val settings: StateFlow<LauncherSettings> =
        metro.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, LauncherSettings())

    /**
     * The photo behind the start screen: the only bitmap held for it. Null while loading and
     * whenever no photo background is on; a photo that can't be read switches back to SOLID.
     */
    val backdropImage: StateFlow<ImageBitmap?> = settings
        .map { if (it.showsPhoto) it.backgroundPhoto else null }
        .distinctUntilChanged()
        .mapLatest { uri ->
            uri ?: return@mapLatest null
            val metrics = application.resources.displayMetrics
            try {
                withContext(Dispatchers.IO) {
                    BackgroundPhoto.decode(application, Uri.parse(uri), metrics.widthPixels, metrics.heightPixels)
                }.asImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                forgetPhotoIfPermissionGone(application, uri)
                null
            } catch (_: FileNotFoundException) {
                forgetPhotoIfPermissionGone(application, uri)
                null
            } catch (_: Exception) {
                null // Corrupt or transiently unreadable: plain background for now.
            } catch (_: OutOfMemoryError) {
                null // A photo the device can't hold even downsampled: plain background.
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * A failed read is only a reason to drop the user's choice when the app has really lost access to
     * [uri]. A provider or SD card that is briefly unavailable throws the same exceptions but keeps the
     * persisted permission, so the background is retried on the next start instead of erased.
     */
    private suspend fun forgetPhotoIfPermissionGone(application: Application, uri: String) {
        val persisted = application.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
        if (!PhotoAccess.hasPersistedAccess(persisted, uri)) metro.settings.clearUnreadablePhoto()
    }

    val apps: StateFlow<List<AppInfo>> =
        metro.apps.apps.map { it.orEmpty() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val defaults: StateFlow<DefaultApps> = metro.apps.defaults

    val notifications: StateFlow<Map<String, AppNotifications>> = NotificationHub.byApp

    /** What the me tile shows: every counted notification, updated only by listener callbacks. */
    val meFeed: StateFlow<MeSnapshot> = MeFeed.snapshot

    /** The assistant tile's saved last reply, shown when its notification is gone. */
    val assistantReply: StateFlow<SavedReply?> = metro.assistantReply.reply

    /** Parcels the tracking tile caught for today. */
    val parcels: StateFlow<List<io.github.danielphingston.metro.live.tracking.ParcelEntry>> = metro.parcels.entries
    val lastAsked: StateFlow<LastAsked?> = metro.lastAsked.asked

    /** The saved assistant choice (null: never chose); a change re-resolves the assistant tile. */
    private val assistantStored: Flow<String?> = metro.settings.settings.map { it.assistant }.distinctUntilChanged()

    /** This profile's serial; it never changes while the process lives. */
    private val ownSerial: Long by lazy { UserSerials.of(getApplication(), android.os.Process.myUserHandle()) }

    /**
     * Metro's launch records, all the used apps rankings read from the history: a search or a
     * "search in" pick changes nothing here, so it never re-ranks or redraws start.
     */
    private val launchRecords: Flow<HistoryData> = metro.searchHistory.data
        .map { HistoryData(launchCounts = it.launchCounts, lastLaunched = it.lastLaunched) }
        .distinctUntilChanged()

    /**
     * Start's most used apps tiles' apps, ranked once per mode in use and off the main thread (a
     * launch re-ranks them while its animation runs). Null while start has no such tile.
     */
    private val usedAppsRanked: Flow<UsedAppsRanking?> = metro.tiles.tiles
        .map { specs -> specs.orEmpty().mapNotNullTo(HashSet()) { (it.content as? TileContent.UsedApps)?.mode } }
        .distinctUntilChanged()
        .flatMapLatest { modes ->
            if (modes.isEmpty()) {
                flowOf(null)
            } else {
                combine(metro.apps.apps, metro.appUsage.snapshot, launchRecords) { apps, usage, history ->
                    val own = getApplication<Application>().packageName
                    UsedAppsRanking(usage, history, modes.associateWith { UsedAppsRules.rank(it, apps.orEmpty(), usage, history, ownSerial, own, UsedAppsRules.MAX_APPS) })
                }.flowOn(Dispatchers.Default)
            }
        }

    /**
     * Each growing tile's icon sizes at the last ranking, by app, so an app on the edge of a size
     * keeps it (see [UsedAppsRules.grownSizes]). Only touched from the tiles flow, one ranking at a time.
     * Declared before [tiles]: that flow starts eagerly and can run its first ranking inside this
     * constructor when every source already has a value, as on a warm start.
     */
    private val grownBefore = HashMap<Long, Map<AppKey, TileSize>>()

    /** Null while loading, so the start screen can tell "empty" from "not ready yet". */
    val tiles: StateFlow<List<ResolvedTile>?> = combine(metro.tiles.tiles, metro.apps.apps, assistantStored, metro.layouts.layouts, usedAppsRanked) { specs, apps, assistantSetting, layouts, used ->
        if (specs == null || apps == null) return@combine null
        val byKey = apps.associateBy { it.key }
        // An app update can rename its launcher activity; fall back to the package's main entry.
        val byPackage = apps.groupBy { it.key.packageName to it.key.userSerial }
        fun appFor(pkg: String, serial: Long) = byPackage[pkg to serial]?.first()

        fun resolve(spec: TileSpec): ResolvedTile? = when (val c = spec.content) {
            is TileContent.App -> (byKey[c.app] ?: appFor(c.app.packageName, c.app.userSerial))
                ?.let { ResolvedTile(spec, it, it.label) }
            is TileContent.Shortcut -> appFor(c.packageName, c.userSerial)
                ?.let { ResolvedTile(spec, it, c.label.ifBlank { it.label }) }
            is TileContent.Widget -> {
                val app = ComponentName.unflattenFromString(c.provider)?.let { appFor(it.packageName, c.userSerial) }
                ResolvedTile(spec, app, app?.label ?: "widget")
            }
            TileContent.Weather -> ResolvedTile(spec, null, "weather")
            TileContent.Photos -> ResolvedTile(spec, null, "photos")
            TileContent.People -> ResolvedTile(spec, null, "people")
            is TileContent.QuickSetting -> ResolvedTile(spec, null, c.kind.label)
            is TileContent.Action -> {
                val icon = (c.icon as? ActionIcon.App)?.app
                ResolvedTile(spec, icon?.let { byKey[it] ?: appFor(it.packageName, it.userSerial) }, c.label)
            }
            TileContent.Assistant -> {
                val ownSerial = UserSerials.of(application, android.os.Process.myUserHandle())
                val pkg = AssistantChoice.resolve(assistantSetting, byPackage.keys.mapTo(HashSet()) { it.first })
                val app = pkg?.let { appFor(it, ownSerial) ?: byPackage.entries.firstOrNull { e -> e.key.first == it }?.value?.first() }
                ResolvedTile(spec, app, app?.let { AssistantChoice.displayName(it.key.packageName, it.label) } ?: "assistant")
            }
            is TileContent.Folder -> ResolvedTile(
                spec, null, c.name.ifBlank { "folder" }, c.children.mapNotNull(::resolve),
            )
            TileContent.Me -> ResolvedTile(spec, null, "me")
            TileContent.Tracking -> ResolvedTile(spec, null, "tracking")
            is TileContent.Feed -> ResolvedTile(spec, null, FeedAddress.label(c.urls))
            is TileContent.LayoutSwitch -> ResolvedTile(spec, null, LayoutSwitchTiles.label(c, layouts))
            is TileContent.UsedApps -> {
                val usage = used?.usage ?: UsageSnapshot()
                val history = used?.history ?: HistoryData()
                // Ranked from the installed apps only (a removed, disabled or work-profile-gone app is
                // not there to show), as they are now: the ranking may be a moment behind the app list.
                val ranked = used?.byMode?.get(c.mode).orEmpty().mapNotNull { byKey[it.key] }
                val sizes = if (c.grow) grownSizes(spec, ranked, usage, history) else ranked.map { TileSize.SMALL }
                ResolvedTile(spec, null, ToolLabels.label(c), ranked.mapIndexed { i, app -> usedAppChild(i, app, sizes[i]) })
            }
            is TileContent.Tool -> ResolvedTile(spec, null, ToolLabels.label(c))
        }
        // Icon sizes of tiles that are gone are not needed again.
        grownBefore.keys.retainAll(specs.mapTo(HashSet()) { it.id })
        specs.mapNotNull(::resolve)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private fun grownSizes(spec: TileSpec, ranked: List<AppInfo>, usage: UsageSnapshot, history: HistoryData): List<TileSize> {
        val (columns, rows) = UsedAppsRules.grid(spec.width, spec.height)
        val before = grownBefore[spec.id].orEmpty()
        val sizes = UsedAppsRules.grownSizes(
            UsedAppsRules.weights(ranked, usage, history, ownSerial),
            UsedAppsRules.largestIcon(columns, rows),
            ranked.map { before[it.key] },
        )
        grownBefore[spec.id] = ranked.indices.associate { ranked[it].key to sizes[it] }
        return sizes
    }

    private val _calendarGranted = MutableStateFlow(CalendarSource.hasPermission(application))
    val calendarGranted: StateFlow<Boolean> = _calendarGranted.asStateFlow()

    private val _homePresses = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    /** Emits when the home button is pressed; the value tells whether to animate. */
    val homePresses: SharedFlow<Boolean> = _homePresses.asSharedFlow()

    private val _launcherLeft = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Emits when the user left the launcher without a home intent reaching it; see [MainActivity]. */
    val launcherLeft: SharedFlow<Unit> = _launcherLeft.asSharedFlow()

    private val _pinned = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val pinned: SharedFlow<Unit> = _pinned.asSharedFlow()

    init {
        viewModelScope.launch {
            val specs = metro.tiles.tiles.filterNotNull().first()
            // A load that failed gives an empty list; wait for a real one rather than save an empty first layout.
            val apps = metro.apps.apps.filterNotNull().first { it.isNotEmpty() }
            if (metro.tiles.isFirstRun && specs.isEmpty()) {
                // Only a fresh install gets these; existing installs and restored backups keep what they stored.
                val large = application.resources.configuration.smallestScreenWidthDp >= LARGE_SCREEN_DP
                metro.settings.applyFirstRunDefaults(large)?.let(metro.tiles::setColumns)
                val defaults = metro.apps.defaults.value.let { d ->
                    // No default browser (the phone asks each time): still pin one the user has.
                    if (d.browser != null) d else d.copy(browser = withContext(Dispatchers.IO) { DefaultApps.anyBrowser(application) })
                }
                metro.tiles.replaceAll(DefaultLayout.build(apps, defaults, application.packageName))
            }
        }
    }

    fun onHomePressed(animate: Boolean) {
        _homePresses.tryEmit(animate)
    }

    fun onLauncherLeft() {
        _launcherLeft.tryEmit(Unit)
    }

    fun refreshPermissions() {
        _calendarGranted.value = CalendarSource.hasPermission(getApplication())
    }

    /** Remembers [question] as the last one asked, for the assistant tile. */
    fun recordAssistantQuestion(question: String) {
        metro.lastAsked.set(question, System.currentTimeMillis())
    }

    /** Asks Play again whether the quick settings tiles are owned; see [Purchases.recheck]. */
    fun recheckPurchases() = metro.purchases.recheck()

    /** Whether the suggestions feature (Metro Plus) is on, i.e. whether history is kept and shown. */
    private val suggestionsOn: Boolean
        get() = quickTilesUnlocked.value && settings.value.smartOn(SmartFeature.SUGGESTIONS)

    /** Recent searches and launch counts for the empty search. */
    val searchHistory: StateFlow<HistoryData> = metro.searchHistory.data

    /** The app list's used apps group: five apps in the chosen order while the setting is on, else none. */
    val usedAppsGroup: StateFlow<UsedAppsGroup> = settings.map { if (it.appListMostUsed) it.appListUsedMode else null }.distinctUntilChanged()
        .flatMapLatest { mode ->
            if (mode == null) {
                flowOf(UsedAppsGroup.NONE)
            } else {
                // Ranked off the main thread: a launch re-ranks it while its animation runs.
                combine(metro.apps.apps, metro.appUsage.snapshot, launchRecords) { apps, usage, history ->
                    UsedAppsGroup(
                        mode,
                        UsedAppsRules.rank(mode, apps.orEmpty(), usage, history, ownSerial, getApplication<Application>().packageName, UsedAppsRules.GROUP_COUNT),
                    )
                }.flowOn(Dispatchers.Default)
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, UsedAppsGroup.NONE)

    /** The app list group's mode, null while it is off. */
    private val LauncherSettings.listUsedMode: UsedAppsMode? get() = appListUsedMode.takeIf { appListMostUsed }

    /** What the usage reads serve: the modes of start's most used apps tiles, and the app list group's mode. */
    val usageNeeds: Flow<Pair<Set<UsedAppsMode>, UsedAppsMode?>> = combine(
        metro.tiles.tiles.map { specs -> specs.orEmpty().mapNotNullTo(HashSet()) { (it.content as? TileContent.UsedApps)?.mode } },
        settings.map { it.listUsedMode },
        ::Pair,
    ).distinctUntilChanged()

    /** Whether anything shows used apps: a most used apps tile on start, or the app list group. */
    private val usedAppsInUse: Boolean
        get() = settings.value.appListMostUsed || metro.tiles.tiles.value.orEmpty().any { it.content is TileContent.UsedApps }

    /**
     * Reads usage that is due for what is on screen: [startShown] while start is in front, [listShown]
     * while the app list is. Called only from the screen while it is visible; nothing is read otherwise.
     */
    fun refreshUsage(startShown: Boolean, listShown: Boolean) {
        val modes = metro.tiles.tiles.value.orEmpty().mapNotNullTo(HashSet()) { (it.content as? TileContent.UsedApps)?.mode }
        val (week, today) = UsedAppsRules.readsWanted(startShown, listShown, modes, settings.value.listUsedMode)
        if (!week && !today) return
        viewModelScope.launch(Dispatchers.IO) { metro.appUsage.refresh(week, today) }
    }

    /** Counts one use of the "search in" target [id] (see SearchInOrdering) to order the results strip. */
    fun recordSearchInUse(id: String) = metro.searchHistory.recordSearchInUse(id)

    fun recordSearch(query: String) {
        if (suggestionsOn) metro.searchHistory.recordSearch(query, settings.value.searchHistorySize)
    }

    fun clearSearchHistory() = metro.searchHistory.clear()

    fun launch(app: AppInfo, bounds: Rect?, options: Bundle?): Boolean {
        val started = metro.apps.launch(app, bounds, options)
        // Kept for search's suggestions, and for the most used apps without usage access.
        if (started && (suggestionsOn || usedAppsInUse)) metro.searchHistory.recordLaunch(app)
        return started
    }
    fun openAppInfo(app: AppInfo) = metro.apps.openAppInfo(app)
    fun uninstall(app: AppInfo) = metro.apps.uninstall(app)

    val tileRepository: TileRepository get() = metro.tiles

    fun isPinned(app: AppInfo): Boolean = metro.tiles.isPinned(TileContent.App(app.key))

    fun pin(app: AppInfo) = pin(TileContent.App(app.key))

    fun isPinned(content: TileContent): Boolean = metro.tiles.isPinned(LayoutShortcuts.asLayoutSwitch(getApplication(), content))

    /** Pins [content] at medium size once the system holds what it needs (a shortcut must be pinned with it first). */
    fun pin(content: TileContent) {
        // Metro's own layout shortcuts become real switch tiles (no shortcut to pin with the system).
        val content = LayoutShortcuts.asLayoutSwitch(getApplication(), content)
        viewModelScope.launch {
            acquireTileResources(getApplication(), content)
            addTile(content, TileSize.MEDIUM)
        }
    }

    /** Pins any kind of tile and scrolls the start screen to it. */
    /**
     * Whether a feed tile other than [exceptId] already shows the feeds [urls] (see
     * [FeedAddress.sameFeeds]), anywhere in the layout, folders included.
     */
    fun feedTaken(urls: List<String>, exceptId: Long? = null): Boolean =
        metro.tiles.tiles.value.orEmpty()
            .flatMap { listOf(it) + ((it.content as? TileContent.Folder)?.children.orEmpty()) }
            .any { it.id != exceptId && (it.content as? TileContent.Feed)?.urls?.let { u -> FeedAddress.sameFeeds(u, urls) } == true }

    /** Pins [content]; returns the new tile's id, or null when it was already pinned or the layout is still loading. */
    fun addTile(content: TileContent, size: TileSize, span: TileSpan? = null): Long? {
        val id = metro.tiles.add(content, size, span)
        _pinned.tryEmit(Unit)
        return id
    }

    /** Writes drawing [inkId] (off the main thread); see [io.github.danielphingston.metro.data.InkStore]. */
    fun saveInk(inkId: String, strokes: List<io.github.danielphingston.metro.data.InkStroke>) = metro.saveInk(inkId, strokes)

    /**
     * Changes what tool tile [id] holds (a tick, a list item, a note) with no undo step: using a
     * tile is not an edit of the start screen. Saved like any change to the tiles.
     */
    fun updateTool(id: Long, change: (TileContent.Tool) -> TileContent.Tool) = metro.tiles.update(id) { spec ->
        val tool = spec.content as? TileContent.Tool ?: return@update spec
        spec.copy(content = io.github.danielphingston.metro.data.ToolLimits.clean(change(tool)))
    }

    /** The widget tile [id] shows the new widget [appWidgetId] in place of its gone one; the old id is freed. */
    fun replaceWidget(id: Long, appWidgetId: Int) {
        metro.tiles.replaceWidget(id, appWidgetId)?.takeIf { it != appWidgetId }?.let { WidgetTiles.release(getApplication(), it) }
    }

    fun unpin(id: Long) {
        var removed: TileSpec? = null
        metro.undo.record(StartEdit.UNPIN.label(labelOf(id)), destructive = true) { removed = metro.tiles.unpin(id) }
        // Also frees the children of a removed folder, unless an undo step can still bring them back.
        removed?.let { metro.undo.releaseUnreferenced(listOf(it)) }
    }

    fun resize(id: Long) = undoable(StartEdit.RESIZE) {
        val spec = metro.tiles.tiles.value.orEmpty().firstOrNull { it.id == id }
        // A layout switch tile has no large size: wide goes back to small.
        if (spec?.content is TileContent.LayoutSwitch && spec.size == TileSize.WIDE) {
            metro.tiles.edit { list -> list.map { if (it.id == id) it.copy(size = TileSize.SMALL, span = null) else it } }
        } else {
            metro.tiles.resize(id)
        }
    }
    fun setSpan(id: Long, width: Int, height: Int) = undoable(StartEdit.RESIZE) { metro.tiles.setSpan(id, width, height) }

    /** Sets the picked icon of tile [id]; null restores its own. */
    fun setIcon(id: Long, icon: String?) = undoable(StartEdit.ICON) { metro.tiles.setIcon(id, icon) }

    /** Sets how tile [id] draws itself; see [io.github.danielphingston.metro.data.TileRepository.setStyle]. */
    fun setStyle(id: Long, style: io.github.danielphingston.metro.data.TileStyle, image: String?) =
        undoable(StartEdit.STYLE) { metro.tiles.setStyle(id, style, image) }

    /** Changes tile [id] through [change] as one undoable [edit]; see [io.github.danielphingston.metro.data.TileOptions]. */
    fun updateTile(id: Long, edit: StartEdit, change: (io.github.danielphingston.metro.data.TileSpec) -> io.github.danielphingston.metro.data.TileSpec) =
        undoable(edit) { metro.tiles.update(id, change) }

    /** Lets go of the read grant on the tile photo [uri] once nothing (tile, layout, background) uses it. */
    fun releasePhotoIfUnused(uri: String?) {
        uri ?: return
        metro.appScope.launch { metro.layouts.releasePhotosIfUnused(listOf(uri)) }
    }

    /** Sets the colour of tile [id]; see [io.github.danielphingston.metro.data.TileColors]. */
    fun setColor(id: Long, color: String?) = undoable(StartEdit.COLOUR) { metro.tiles.setColor(id, color) }

    /** Drops tile [id] with its top-left corner on the grid cell [x], [y]. */
    fun moveTo(id: Long, x: Int, y: Int) = undoable(StartEdit.MOVE) { metro.tiles.moveTo(id, x, y) }

    /**
     * The start screen now shows [count] columns, and would show [autoCount] with the automatic
     * setting; see [io.github.danielphingston.metro.data.TileRepository.setColumns] and
     * [io.github.danielphingston.metro.data.StartLayoutRepository.autoColumns].
     */
    fun setColumns(count: Int, autoCount: Int) {
        metro.tiles.setColumns(count)
        metro.layouts.autoColumns = autoCount
    }

    /** Groups tiles [ids] with [anchorId] into a new folder or the anchor folder; returns the folder's id, or null if nothing was grouped. */
    fun groupIntoFolder(anchorId: Long, ids: List<Long>): Long? {
        val intoFolder = metro.tiles.tiles.value.orEmpty().any { it.id == anchorId && it.content is TileContent.Folder }
        var folderId: Long? = null
        undoable(if (intoFolder) StartEdit.FOLDER_ADDED else StartEdit.FOLDER_CREATED) { folderId = metro.tiles.groupIntoFolder(anchorId, ids) }
        return folderId
    }
    fun removeFromFolder(folderId: Long, childId: Long) {
        val folder = metro.tiles.tiles.value.orEmpty().firstOrNull { it.id == folderId }?.content as? TileContent.Folder
        val dissolves = folder != null && folder.children.size <= 2
        undoable(StartEdit.FOLDER_REMOVED_FROM, dissolves) { metro.tiles.removeFromFolder(folderId, childId) }
    }
    fun renameFolder(id: Long, name: String) = undoable(StartEdit.FOLDER_RENAMED) { metro.tiles.renameFolder(id, name) }
    fun moveInFolder(folderId: Long, id: Long, targetId: Long) = metro.tiles.moveInFolder(folderId, id, targetId)

    /** What the next undo takes back (the bar's text), or null when there is nothing to undo. */
    val undoNext: StateFlow<String?> = metro.undo.next

    /** Each undoable edit as it happens, for the brief bar along the bottom of start. */
    val undoRecorded: SharedFlow<io.github.danielphingston.metro.data.UndoRecord> = metro.undo.recorded

    /** Takes back the latest start screen edit; see [io.github.danielphingston.metro.data.TileUndo]. */
    fun undo() {
        metro.undo.undo()
    }

    /** Drops every undo step (and frees what only they still held); the pill's time is up outside edit mode. */
    fun clearUndo() {
        metro.undo.clear()
    }

    /** The saved start layouts, null while there are none; see [StartLayoutRepository]. */
    val layouts: StateFlow<LayoutSet?> = metro.layouts.layouts

    /** Each layout switch, wherever it came from (a tile, search, settings), for the bar that offers to go back. */
    val layoutSwitches: SharedFlow<StartLayoutRepository.Switched> = metro.layouts.switches

    /** Composition keys of the start tiles, kept across a layout switch so shared tiles glide; see [TileKeys]. */
    val tileKeys: TileKeys get() = metro.layouts.keys

    fun switchLayout(id: Long) {
        metro.appScope.launch { metro.layouts.switchTo(id) }
    }

    private fun undoable(edit: StartEdit, dissolvedFolder: Boolean = false, apply: () -> Unit) {
        metro.undo.record(edit.label(), edit.offersUndoBar(dissolvedFolder), apply)
    }

    /** The shown name of tile [id], also inside a folder. */
    private fun labelOf(id: Long): String? = tiles.value.orEmpty()
        .flatMap { listOf(it) + it.children }
        .firstOrNull { it.spec.id == id }?.label
}
