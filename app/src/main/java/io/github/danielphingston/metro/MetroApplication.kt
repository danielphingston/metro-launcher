package io.github.danielphingston.metro

import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.danielphingston.metro.data.InkStore
import io.github.danielphingston.metro.data.InkStroke
import io.github.danielphingston.metro.data.metroDataStore
import android.app.Application
import androidx.work.Configuration
import io.github.danielphingston.metro.data.AppRepository
import io.github.danielphingston.metro.data.AssistantReplyStore
import io.github.danielphingston.metro.data.LastAskedStore
import io.github.danielphingston.metro.data.CacheTrim
import io.github.danielphingston.metro.data.CrashLog
import io.github.danielphingston.metro.data.IconCache
import io.github.danielphingston.metro.data.Purchases
import io.github.danielphingston.metro.data.SearchHistory
import io.github.danielphingston.metro.data.AndroidUsageSource
import io.github.danielphingston.metro.data.AppUsage
import io.github.danielphingston.metro.data.PrefsUsageStore
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.StartLayoutRepository
import io.github.danielphingston.metro.data.TileRepository
import io.github.danielphingston.metro.data.TileUndo
import io.github.danielphingston.metro.data.WidgetReclaim
import io.github.danielphingston.metro.live.NotificationAccess
import io.github.danielphingston.metro.live.PeopleSource
import io.github.danielphingston.metro.ui.search.ShortcutIndex
import io.github.danielphingston.metro.ui.search.WhatsAppIndex
import io.github.danielphingston.metro.ui.tiles.ShortcutTiles
import io.github.danielphingston.metro.ui.tiles.WidgetTiles
import io.github.danielphingston.metro.ui.tiles.releaseTileResources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Process-wide singletons. The launcher process is long-lived, so these are created once. */
class MetroApplication : Application(), Configuration.Provider {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var apps: AppRepository
        private set
    lateinit var icons: IconCache
        private set
    lateinit var settings: SettingsRepository
        private set

    /** Process-wide shared settings stream so collectors do not re-parse DataStore independently. */
    lateinit var settingsState: kotlinx.coroutines.flow.StateFlow<io.github.danielphingston.metro.data.LauncherSettings>
        private set
    lateinit var tiles: TileRepository
        private set
    lateinit var purchases: Purchases
        private set
    /** Recent searches and launch counts for the empty search; local only, see [SearchHistory]. */
    lateinit var searchHistory: SearchHistory
        private set

    /** Usage reads for the most used apps tile and the app list group; read only while those are on screen. */
    lateinit var appUsage: AppUsage
        private set

    /** The assistant tile's saved last reply; see [AssistantReplyStore]. */
    lateinit var assistantReply: AssistantReplyStore
        private set

    /** The last question asked from search, kept beside the reply; see [LastAskedStore]. */
    lateinit var lastAsked: LastAskedStore

    /** Parcels the tracking tile caught "arriving today", kept until delivered or midnight; not backed up. */
    lateinit var parcels: io.github.danielphingston.metro.live.tracking.ParcelStore
        private set

    /** Undo for start screen edits; widget ids and shortcuts it may bring back stay held. See [TileUndo]. */
    val undo: TileUndo by lazy {
        TileUndo(
            current = { tiles.tiles.value },
            // Not a bound reference: the first load can finish, and ask for this, before `tiles` is assigned.
            restore = { tiles.restore(it) },
            alsoHeld = { if (::layouts.isInitialized) layouts.heldTiles() else emptyList() },
            release = { removed -> appScope.launch { releaseTileResources(this@MetroApplication, removed) } },
        )
    }

    /** Handwriting, one file per drawing; see [InkStore]. */
    val ink: InkStore by lazy {
        InkStore(java.io.File(filesDir, "ink"))
    }

    /**
     * Writes a drawing off the main thread, one write at a time in the order they were asked for:
     * a pen writing on a tile saves after every stroke, and an older save must never finish last.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val inkWrites = Dispatchers.IO.limitedParallelism(1)

    fun saveInk(id: String, strokes: List<InkStroke>, then: () -> Unit = {}) {
        if (id.isEmpty()) return
        appScope.launch {
            withContext(inkWrites) { ink.write(id, strokes) }
            then()
        }
    }

    /** Completed once [tiles] and [layouts] both exist; work started while they are being built waits for it. */
    private val wired = kotlinx.coroutines.CompletableDeferred<Unit>()

    /** The saved start layouts and switching between them; see [StartLayoutRepository]. */
    lateinit var layouts: StartLayoutRepository
        private set

    override fun onCreate() {
        super.onCreate()
        // First, so a crash anywhere below is recorded too.
        CrashLog.install(this)
        settings = SettingsRepository(this)
        settingsState = settings.settings.stateIn(appScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, io.github.danielphingston.metro.data.LauncherSettings())
        searchHistory = SearchHistory(this)
        appUsage = AppUsage(AndroidUsageSource(this), PrefsUsageStore(this))
        purchases = Purchases(this, appScope)
        tiles = TileRepository(
            this, appScope, settingsState.map { it.columns }.distinctUntilChanged(),
            onLoaded = { referenced, undecoded ->
                // A restored backup replaced the layout the undo steps were taken from.
                undo.clear()
                appScope.launch {
                    // The first load can finish inside the constructor above, before the rest is wired up.
                    wired.await()
                    reclaimWidgetIds(referenced, undecoded)
                    deleteUnusedInk()
                }
            },
        )
        layouts = StartLayoutRepository(this, appScope, tiles, undo = { undo }, unlocked = { purchases.quickTilesUnlocked.value })
        wired.complete(Unit)
        // One app shortcut per saved layout, for automation apps; rewritten only when the layouts change.
        appScope.launch {
            // No shortcuts while Metro Plus is locked: they could not switch anything.
            kotlinx.coroutines.flow.combine(layouts.layouts, purchases.quickTilesUnlocked) { set, unlocked ->
                if (unlocked) set else null
            }.map { set -> set?.layouts?.map { it.id to it.name } }.distinctUntilChanged().collect {
                val set = layouts.layouts.value.takeIf { purchases.quickTilesUnlocked.value }
                withContext(Dispatchers.Default) { io.github.danielphingston.metro.data.LayoutShortcuts.sync(this@MetroApplication, set) }
            }
        }
        icons = IconCache(this)
        apps = AppRepository(this, appScope, onPackageRemoved = { pkg, serial ->
            val removed = tiles.removePackage(pkg, serial)
            appScope.launch { releaseTileResources(this@MetroApplication, removed) }
            icons.evict(pkg)
        }, onPackageChanged = { pkg ->
            icons.evict(pkg)
            icons.invalidatePack(pkg)
            ShortcutIndex.shared(this).invalidate()
            WhatsAppIndex.shared(this).invalidate()
            WidgetTiles.providerUpdated(this, pkg)
        })
        assistantReply = AssistantReplyStore(this, appScope)
        lastAsked = LastAskedStore(this, appScope, legacy = settings::takeLegacyLastAsked)
        parcels = io.github.danielphingston.metro.live.tracking.ParcelStore(this, appScope)
        if (!NotificationAccess.isGranted(this)) appScope.launch(Dispatchers.IO) { parcels.clear() }
        NotificationAccess.rebindIfNeeded(this)
        // The saved reply goes when its reasons go: another assistant chosen, previews off, or no notification access.
        if (!NotificationAccess.isGranted(this)) assistantReply.clear()
        appScope.launch {
            // drop(1): the first value is the stored choice, not a change; a reply of another package is ignored anyway.
            settingsState.map { it.assistant }.distinctUntilChanged().drop(1).collect {
                assistantReply.clear()
                lastAsked.clear()
            }
        }
        appScope.launch {
            settingsState.map { it.showNotificationContent }.distinctUntilChanged().collect {
                if (!it) {
                    assistantReply.clear()
                    withContext(Dispatchers.IO) { parcels.forgetText() }
                }
            }
        }
        appScope.launch {
            // The tracking tile is Metro Plus: nothing it caught stays kept while locked (after a refund).
            purchases.quickTilesUnlocked.collect { unlocked ->
                if (!unlocked) withContext(Dispatchers.IO) { parcels.clear() }
            }
        }
        appScope.launch {
            // Lowering the number of remembered searches trims what is stored at once.
            settingsState.map { it.searchHistorySize }.distinctUntilChanged().collect { searchHistory.trimSearches(it) }
        }
        appScope.launch {
            // Once per process, when the app list is first known: launch counts of uninstalled apps are dropped.
            val loaded = apps.apps.filterNotNull().first { it.isNotEmpty() }
            searchHistory.pruneLaunches(loaded.mapTo(HashSet()) { it.key.serialize() })
            withContext(Dispatchers.IO) { appUsage.prune(loaded.mapTo(HashSet()) { it.key.packageName }) }
        }
        appScope.launch {
            settingsState.map { it.iconPack }.distinctUntilChanged().collect { icons.iconPack = it }
        }
    }

    /**
     * Frees app widget ids the host holds that no tile uses: left behind by a backup import or by an
     * activity recreated while a widget was being bound. Any failure of the widget service frees nothing.
     */
    private suspend fun reclaimWidgetIds(referenced: Set<Int>, undecoded: Boolean) {
        // Widgets of the saved layouts that are not on screen keep their ids too.
        layouts.awaitLoaded()
        if (undecoded || layouts.hasUndecoded()) return
        val held = withContext(Dispatchers.Default) {
            try {
                WidgetTiles.host(this@MetroApplication).appWidgetIds.toSet()
            } catch (_: RuntimeException) {
                null
            }
        } ?: return
        // Read again now: a tile may have been added while the ids were fetched.
        val used = referenced + WidgetReclaim.referencedIds(tiles.tiles.value.orEmpty()) +
            (undo.snapshots() + layouts.heldTiles()).flatMap(WidgetReclaim::referencedIds)
        val stale = WidgetReclaim.toDelete(held, used, undecoded)
        if (stale.isEmpty()) return
        withContext(Dispatchers.Default) { stale.forEach { WidgetTiles.release(this@MetroApplication, it) } }
    }

    /**
     * Deletes handwriting no tile refers to any more: of a tile unpinned in an earlier session, or
     * left behind when a backup replaced the layouts. Runs once per load (start, restore). Any
     * layout that names a drawing keeps it: the live tiles, their saved copy, the saved layouts
     * (read as stored text, so entries this build can't decode keep theirs too) and the undo steps.
     */
    private suspend fun deleteUnusedInk() {
        layouts.awaitLoaded()
        val prefs = metroDataStore.data.first()
        val stored = listOf("tiles", "tiles_backup", "layouts").mapNotNull { prefs[stringPreferencesKey(it)] }
        val referenced = InkStore.referencedIn(stored) +
            (listOfNotNull(tiles.tiles.value) + undo.snapshots() + layouts.heldTiles())
                .flatMap { InkStore.referencedBy(it) }
        withContext(Dispatchers.IO) { ink.deleteAllBut(referenced, keepSince = System.currentTimeMillis() - 10 * 60_000L) }
    }

    /**
     * WorkManager (only the weather refresh uses it) starts on first use, not at every process
     * start. If its database can't be opened it reports that to the handler below, which would
     * otherwise be an uncaught exception on every start; the weather tile then just stops refreshing.
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setInitializationExceptionHandler { /* Nothing to do: weather refreshes are dropped. */ }
            .build()

    /**
     * The launcher stays in memory while other apps run, so it gives its bitmap caches back as the
     * system asks (see [CacheTrim]). The start background photo is not a cache and stays.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val keep = CacheTrim.keepFraction(level)
        if (keep >= 1f) return
        icons.trimMemory(keep)
        PeopleSource.trimMemory(keep)
        ShortcutTiles.trimMemory(keep)
    }
}
