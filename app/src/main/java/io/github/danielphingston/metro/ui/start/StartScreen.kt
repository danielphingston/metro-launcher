package io.github.danielphingston.metro.ui.start

import android.os.SystemClock
import io.github.danielphingston.metro.data.AppInfo
import io.github.danielphingston.metro.data.LayoutShortcuts
import io.github.danielphingston.metro.data.StartEdit
import io.github.danielphingston.metro.data.TileLooks
import io.github.danielphingston.metro.data.TileOption
import io.github.danielphingston.metro.data.TileOptions
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.ui.LARGE_SCREEN_DP
import androidx.compose.ui.platform.LocalConfiguration
import io.github.danielphingston.metro.data.DefaultApps
import io.github.danielphingston.metro.data.IconCache
import io.github.danielphingston.metro.data.StartBackground
import io.github.danielphingston.metro.data.StartPadding
import io.github.danielphingston.metro.data.NoteStyle
import io.github.danielphingston.metro.data.TileContent
import io.github.danielphingston.metro.data.ToolLimits
import io.github.danielphingston.metro.data.TileFolders
import io.github.danielphingston.metro.data.TileSize
import io.github.danielphingston.metro.data.TileSpan
import io.github.danielphingston.metro.live.MediaSource
import io.github.danielphingston.metro.live.NotificationHub
import io.github.danielphingston.metro.ui.applist.drawMagnifier
import io.github.danielphingston.metro.ui.components.MetroFlyout
import io.github.danielphingston.metro.ui.gestures.DoubleTapRecognizer
import io.github.danielphingston.metro.ui.gestures.GestureDistances
import io.github.danielphingston.metro.ui.components.MetroMenu
import io.github.danielphingston.metro.ui.components.StatusBarScrim
import io.github.danielphingston.metro.ui.tiles.FolderTile
import io.github.danielphingston.metro.ui.tiles.PeopleTile
import io.github.danielphingston.metro.ui.tiles.PeopleTiles
import io.github.danielphingston.metro.ui.tiles.PhotosTile
import io.github.danielphingston.metro.ui.tiles.PhotosTiles
import io.github.danielphingston.metro.ui.tiles.QuickSettingPicker
import io.github.danielphingston.metro.ui.tiles.ActionTile
import io.github.danielphingston.metro.ui.tiles.AssistantTile
import io.github.danielphingston.metro.ui.tiles.MeModel
import io.github.danielphingston.metro.ui.tiles.MeTile
import io.github.danielphingston.metro.ui.tiles.TrackingModel
import io.github.danielphingston.metro.ui.tiles.TrackingReveal
import io.github.danielphingston.metro.ui.tiles.TrackingTile
import io.github.danielphingston.metro.ui.tiles.FeedTile
import io.github.danielphingston.metro.ui.tiles.FeedTiles
import io.github.danielphingston.metro.ui.tiles.FeedEditor
import io.github.danielphingston.metro.MetroApplication
import io.github.danielphingston.metro.ui.tiles.TrackingTiles
import io.github.danielphingston.metro.live.tracking.TrackingClock
import io.github.danielphingston.metro.live.tracking.TrackingFeed
import io.github.danielphingston.metro.ui.tiles.MeTiles
import io.github.danielphingston.metro.data.AssistantModel
import io.github.danielphingston.metro.ui.settings.SettingsActivity
import io.github.danielphingston.metro.ui.settings.SettingsPage
import io.github.danielphingston.metro.ui.tiles.QuickSettingTile
import io.github.danielphingston.metro.ui.tiles.QuickSettingTiles
import io.github.danielphingston.metro.ui.tiles.ShortcutTile
import io.github.danielphingston.metro.ui.tiles.ShortcutTiles
import io.github.danielphingston.metro.ui.tiles.WeatherTile
import io.github.danielphingston.metro.ui.tiles.WeatherTiles
import io.github.danielphingston.metro.ui.tiles.WidgetEditBadges
import io.github.danielphingston.metro.ui.tiles.WidgetPicker
import io.github.danielphingston.metro.ui.tiles.WidgetRestoreFlow
import io.github.danielphingston.metro.ui.tiles.WidgetTile
import io.github.danielphingston.metro.ui.tiles.WidgetTiles
import io.github.danielphingston.metro.ui.tiles.LayoutSwitchTile
import io.github.danielphingston.metro.ui.tiles.LayoutSwitchTiles
import io.github.danielphingston.metro.ui.tiles.widgetCustomActions
import io.github.danielphingston.metro.ui.tiles.ToolFace
import io.github.danielphingston.metro.live.AppNotifications
import io.github.danielphingston.metro.ui.tiles.UsedAppsPanel
import io.github.danielphingston.metro.ui.tiles.UsedAppsTile
import io.github.danielphingston.metro.ui.tiles.opensWhole
import io.github.danielphingston.metro.ui.tiles.usedAppsOverflow
import io.github.danielphingston.metro.ui.tiles.ToolTaps
import io.github.danielphingston.metro.ui.tiles.canWriteOnTile
import androidx.compose.ui.input.pointer.PointerType
import io.github.danielphingston.metro.ui.tiles.rememberTileMetrics
import io.github.danielphingston.metro.live.CalendarSource
import io.github.danielphingston.metro.live.ClockSource
import io.github.danielphingston.metro.live.ClockState
import io.github.danielphingston.metro.ui.AppLauncher
import io.github.danielphingston.metro.ui.LauncherViewModel
import io.github.danielphingston.metro.ui.ResolvedTile
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.components.LocalMotion
import io.github.danielphingston.metro.ui.components.Motion
import io.github.danielphingston.metro.ui.components.metroTilt
import io.github.danielphingston.metro.ui.theme.LocalStartBackdrop
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import kotlin.random.Random

@Stable
class StartState(val scroll: ScrollState) {
    var editing by mutableStateOf(false)
        private set
    var selectedId by mutableStateOf<Long?>(null)
        private set

    /** Tile being dragged and its top-left corner in grid coordinates (px). */
    var dragId by mutableStateOf<Long?>(null)
        internal set
    var dragTopLeft by mutableStateOf(Offset.Zero)
        internal set

    /**
     * The cell the dragged tile would be dropped on right now, and the move the other tiles are
     * previewing. The preview trails [dragCell] by a short hold and outlives the drag until the
     * dropped layout arrives; see [TilePlacement].
     */
    var dragCell by mutableStateOf<GridPos?>(null)
        internal set
    var preview by mutableStateOf<TileMove?>(null)
        internal set

    /**
     * Widget tile being resized with its handle, and the footprint it would take if released now.
     * Only the outline ([ResizeGhost]) follows the finger; the tile itself changes on release.
     */
    var resizeId by mutableStateOf<Long?>(null)
        internal set
    var resizeSpan by mutableStateOf<TileSpan?>(null)
        internal set

    fun select(id: Long) {
        editing = true
        selectedId = id
    }

    /** Enters edit mode with no tile selected, e.g. from a search action. */
    fun startEditing() {
        editing = true
    }

    /** Folder (or notes tile, which opens the same way) currently expanded on the start screen, if any. */
    var openFolderId by mutableStateOf<Long?>(null)

    /** Opens a folder-like tile in place, or closes it when it is the one open. */
    fun toggleFolder(id: Long) {
        openFolderId = if (openFolderId == id) null else id
    }

    /**
     * The open notes tile's changes while it is being edited (see [NotesPanel]), and that tile;
     * null when no note is being edited. [saveNote] writes them; the start screen sets it.
     */
    var noteDraft by mutableStateOf<TileContent.Notes?>(null)
        private set
    private var noteDraftId: Long? = null
    internal var saveNote: (Long, TileContent.Notes) -> Unit = { _, _ -> }

    /** Something in the open band is being typed (an ink tile's name, a new list item): the start screen makes room for the keyboard. */
    var bandTyping by mutableStateOf(false)

    fun startNoteEdit(id: Long, notes: TileContent.Notes) {
        endNoteEdit()
        noteDraftId = id
        noteDraft = notes
    }

    fun updateNoteDraft(notes: TileContent.Notes) {
        if (noteDraft != null) noteDraft = notes
    }

    /** Writes the note being edited and keeps editing, e.g. when the launcher stops. */
    fun saveNoteDraft() {
        val id = noteDraftId ?: return
        val draft = noteDraft ?: return
        saveNote(id, draft)
    }

    /** Stops editing without keeping the changes. */
    fun cancelNoteEdit() {
        noteDraftId = null
        noteDraft = null
    }

    /** Writes the note being edited, if any, and stops editing it. */
    fun endNoteEdit() {
        saveNoteDraft()
        noteDraftId = null
        noteDraft = null
    }

    /** A tool tile just added: once it is on start its settings open (a routine's times), or a note opens to write in. */
    var pendingSetupId by mutableStateOf<Long?>(null)

    /** The "add a tile" menu and the widget and quick-settings pickers it can open. */
    var addMenuOpen by mutableStateOf(false)

    /** The "metro tiles" panel of the add menu: live tiles and tools. */
    var liveTilesOpen by mutableStateOf(false)

    /** The tile whose style menu is open, or null. */
    var stylingId by mutableStateOf<Long?>(null)

    /** The tile whose icon picker is open, or null. */
    var iconPickerId by mutableStateOf<Long?>(null)
    var widgetPickerOpen by mutableStateOf(false)

    /** The widget tile whose gone widget is being set up again or removed; see WidgetRestoreFlow. */
    var restoringWidgetId by mutableStateOf<Long?>(null)
    var quickPickerOpen by mutableStateOf(false)

    /** The "layouts" submenu of the add menu: switch tiles to pin. */
    var layoutsMenuOpen by mutableStateOf(false)

    /** Folder whose name is being edited. */
    var renamingFolderId by mutableStateOf<Long?>(null)

    /** Feed tile whose address is being edited. */
    var feedAddressId by mutableStateOf<Long?>(null)

    /**
     * Grouping mode, which makes or fills a folder: the tile the group is built around (a folder
     * to add to, or an app or shortcut to start a new one) and the tiles picked for it, in the
     * order they were tapped. See [TileFolders.groupIntoFolder].
     */
    var groupingAnchorId by mutableStateOf<Long?>(null)
        private set
    var groupingSelection by mutableStateOf<List<Long>>(emptyList())
        private set

    val grouping: Boolean get() = groupingAnchorId != null

    /** Starts grouping around tile [anchorId]. The open folder closes, as it does for a drag. */
    fun startGrouping(anchorId: Long) {
        select(anchorId)
        openFolderId = null
        groupingSelection = emptyList()
        groupingAnchorId = anchorId
    }

    /** Picks tile [id] for the group, or takes it out again. */
    fun toggleGrouped(id: Long) {
        groupingSelection = if (id in groupingSelection) groupingSelection - id else groupingSelection + id
    }

    /** Keeps only the picked tiles that are among [existing], e.g. after one was unpinned. */
    fun keepGrouped(existing: Set<Long>) {
        if (groupingSelection.any { it !in existing }) groupingSelection = groupingSelection.filter { it in existing }
    }

    fun endGrouping() {
        groupingAnchorId = null
        groupingSelection = emptyList()
    }

    fun exitEdit() {
        editing = false
        selectedId = null
        dragId = null
        dragCell = null
        preview = null
        resizeId = null
        resizeSpan = null
        endGrouping()
    }

    /** Whether a flyout (the grouping bar included) is over the start screen; the pager must not swipe it away. */
    val flyoutOpen: Boolean get() = addMenuOpen || liveTilesOpen || stylingId != null || iconPickerId != null || widgetPickerOpen || restoringWidgetId != null || quickPickerOpen || renamingFolderId != null || feedAddressId != null || grouping || layoutsMenuOpen || noteDraft != null

    /** Closes the flyouts (add-tile menu, widget picker, rename field, grouping); returns true if one was open. */
    fun dismissFlyouts(): Boolean {
        val any = flyoutOpen
        addMenuOpen = false
        liveTilesOpen = false
        stylingId = null
        iconPickerId = null
        widgetPickerOpen = false
        restoringWidgetId = null
        quickPickerOpen = false
        renamingFolderId = null
        feedAddressId = null
        endGrouping()
        layoutsMenuOpen = false
        endNoteEdit()
        return any
    }

    /** Closes all transient UI, the open folder included; returns true if anything was open. */
    fun dismissOverlays(): Boolean {
        val any = flyoutOpen || openFolderId != null
        dismissFlyouts()
        openFolderId = null
        return any
    }
}

@Composable
fun rememberStartState(): StartState {
    val scroll = rememberScrollState()
    return remember(scroll) { StartState(scroll) }
}

/** The gap between tiles on start; also what the setup's grid preview draws. */
internal val TileGap = 4.dp

/** How long a dragged tile must stay over a cell before the other tiles move out of its way, so they don't scatter while it passes over them. */
private const val PREVIEW_HOLD_MILLIS = 120L

/** The bottom strip of a folder tile, as a fraction of a cell, that renames the folder when tapped in edit mode. */
private const val FOLDER_NAME_STRIP = 0.32f

/** The centre of the dragged tile, in grid cells. */
private fun dragCenterCell(state: StartState, placement: Placement, cellPx: Float): Offset =
    (state.dragTopLeft + Offset(placement.width * cellPx / 2, placement.height * cellPx / 2)) / cellPx

@Composable
fun StartScreen(
    viewModel: LauncherViewModel,
    state: StartState,
    isCurrentPage: Boolean,
    launcher: AppLauncher,
    onShowApps: () -> Unit,
    onSearch: () -> Unit = {},
    /** Runs on a double tap of empty space; null when the gesture is off or must not fire now (search open). */
    onDoubleTap: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val loadedTiles by viewModel.tiles.collectAsStateWithLifecycle()
    val defaults by viewModel.defaults.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val savedReply by viewModel.assistantReply.collectAsStateWithLifecycle()
    val lastAsked by viewModel.lastAsked.collectAsStateWithLifecycle()
    val calendarGranted by viewModel.calendarGranted.collectAsStateWithLifecycle()
    val quickUnlocked by viewModel.quickTilesUnlocked.collectAsStateWithLifecycle()
    val tiles = loadedTiles.orEmpty()
    // Read lazily by the me tile's own composition, so a notification does not recompose the screen.
    val meFeed = viewModel.meFeed.collectAsStateWithLifecycle()
    val meApps = viewModel.apps.collectAsStateWithLifecycle()
    // The tracking tile's sources, read lazily like the me tile's.
    val trackingFeed = TrackingFeed.snapshot.collectAsStateWithLifecycle()
    val parcels = viewModel.parcels.collectAsStateWithLifecycle()
    val notices = rememberStartNotices(viewModel, isCurrentPage, state.editing)
    val undoNext by viewModel.undoNext.collectAsStateWithLifecycle()
    val tileKeys = viewModel.tileKeys

    // Live sources run only when a tile needs them and only while the launcher is visible
    // (collectAsStateWithLifecycle stops collecting below STARTED).
    val openFolder = tiles.firstOrNull { it.spec.id == state.openFolderId && FolderLayout.opens(it.spec.content) }
    val openNotes = openFolder?.spec?.content as? TileContent.Notes
    // An open most used apps tile shows the apps it had no room for; they are icons, not hosted tiles.
    val openUsedApps = openFolder?.takeIf { it.spec.content is TileContent.UsedApps }?.let(::usedAppsOverflow).orEmpty()
    val openChildren = if (openFolder?.spec?.content is TileContent.UsedApps) emptyList() else openFolder?.children.orEmpty()
    // An open folder's children are live tiles like any other; a closed folder shows only icons.
    val appPackages = (tiles + openChildren).mapNotNull { it.spec.appKey?.packageName }
    val needsClock = appPackages.any { it == defaults.clock || it == defaults.calendar }
    val needsCalendar = calendarGranted && defaults.calendar in appPackages
    val clock by remember(needsClock) {
        if (needsClock) ClockSource.minutes(context) else flowOf(null)
    }.collectAsStateWithLifecycle(null as ClockState?)
    val events by remember(needsCalendar) {
        if (needsCalendar) CalendarSource.upcoming(context) else flowOf(emptyList())
    }.collectAsStateWithLifecycle(emptyList())
    // Media sessions need notification access; skip the listener entirely without it or without app tiles.
    val listenerConnected by NotificationHub.connected.collectAsStateWithLifecycle()
    val needsMedia = listenerConnected && appPackages.isNotEmpty()
    val nowPlaying by remember(needsMedia) {
        if (needsMedia) MediaSource.nowPlaying(context) else flowOf(emptyMap())
    }.collectAsStateWithLifecycle(emptyMap())
    // A tracking tile counts its ETAs down once a minute, but only while this page is on screen
    // (collection stops below STARTED) and only while something on it has an ETA.
    val hasTrackingTile = (tiles + openChildren).any { it.spec.content == TileContent.Tracking }
    val trackingTicks by remember(hasTrackingTile) {
        derivedStateOf { hasTrackingTile && quickUnlocked && trackingFeed.value.items.any { it.etaAt != null } }
    }
    val trackingNow by remember(trackingTicks, isCurrentPage) {
        if (trackingTicks && isCurrentPage) TrackingClock.minutes() else flowOf(System.currentTimeMillis())
    }.collectAsStateWithLifecycle(System.currentTimeMillis())
    // A shown OTP hides again once another page is in front.
    LaunchedEffect(isCurrentPage) { if (!isCurrentPage) TrackingReveal.hide() }
    // The live states (clock, events, media, notifications) are only read when this runs, which
    // the tiles do from their own composition: a notification or a clock tick recomposes the
    // tiles it concerns, not the whole screen.
    val appsByNotifKey = remember { derivedStateOf { meApps.value.associateBy { it.key.notificationKey } } }
    val packageLabels = remember { mutableStateMapOf<String, String>() }
    val appNews: (AppInfo) -> AppNotifications? = { app -> notifications[app.key.notificationKey] }
    val liveFor: (ResolvedTile) -> LiveContent? = { tile ->
        val key = tile.spec.appKey
        if (tile.spec.content == TileContent.Assistant && !quickUnlocked) {
            // After a refund the tile shows nothing of the assistant's replies or questions.
            LiveContent.Assistant(AssistantModel(tile.label, 0, null, "", null))
        } else if (tile.spec.content == TileContent.Assistant) {
            LiveContent.Assistant(
                AssistantModel.of(
                    tile.label,
                    tile.app?.let { notifications[it.key.notificationKey] },
                    settings.showNotificationContent,
                    lastAsked,
                    savedReply,
                    tile.app?.key?.packageName,
                ),
            )
        } else if (tile.spec.content == TileContent.Tracking && !quickUnlocked) {
            // After a refund the tile shows nothing it caught.
            LiveContent.Tracking(TrackingModel.LOCKED, emptyMap(), emptyMap())
        } else if (tile.spec.content == TileContent.Tracking) {
            val snapshot = trackingFeed.value
            LiveContent.Tracking(
                TrackingModel.of(snapshot.items, parcels.value, listenerConnected, settings.showNotificationContent, maxOf(trackingNow, System.currentTimeMillis())),
                appsByNotifKey.value,
                snapshot.images,
            )
        } else if (tile.spec.content == TileContent.Me) {
            val byKey = appsByNotifKey.value
            LiveContent.Me(
                MeModel.of(
                    meFeed.value, listenerConnected, settings.showNotificationContent, tile.spec.size,
                ) { app ->
                    val label = byKey[app.appKey]?.label
                        ?: packageLabels[app.packageName]
                        ?: runCatching {
                            context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(app.packageName, 0)).toString()
                        }.getOrNull()?.also { packageLabels[app.packageName] = it }
                    MeModel.humanLabel(label, app.packageName)
                },
                byKey,
            )
        } else if (key == null) {
            null
        } else {
            val pkg = key.packageName
            val playing = nowPlaying[key.notificationKey]
            when {
                playing != null -> LiveContent.NowPlaying(playing)
                pkg == defaults.clock || pkg == defaults.calendar -> {
                    val now = clock
                    val is24Hour = android.text.format.DateFormat.is24HourFormat(context)
                    if (pkg == defaults.clock) {
                        LiveContent.Clock(now ?: ClockState(System.currentTimeMillis(), null), is24Hour)
                    } else {
                        LiveContent.Calendar(now?.now ?: System.currentTimeMillis(), events, is24Hour)
                    }
                }
                else -> notifications[key.notificationKey]?.let {
                    LiveContent.Notifications(it, settings.showNotificationContent)
                }
            }
        }
    }
    // Allocation-free flip eligibility check used while scrolling Start; avoids rebuilding Me/Tracking
    // models or querying DateFormat.is24HourFormat on every scroll step.
    val hasLiveBack: (ResolvedTile) -> Boolean = { tile ->
        val size = tile.spec.size
        if (size == TileSize.SMALL) {
            false
        } else {
            when (tile.spec.content) {
                TileContent.Weather, TileContent.Photos, TileContent.People, is TileContent.Feed -> true
                TileContent.Tracking -> false
                TileContent.Me -> listenerConnected && meFeed.value.total > 0 &&
                    (if (settings.showNotificationContent) meFeed.value.recent.isNotEmpty() else meFeed.value.apps.isNotEmpty())
                TileContent.Assistant -> quickUnlocked && liveFor(tile)?.hasBack(size) == true
                is TileContent.UsedApps -> tile.children.any { child -> (child.app?.let(appNews)?.count ?: 0) > 0 }
                else -> {
                    val key = tile.spec.appKey
                    if (key == null) {
                        false
                    } else if (nowPlaying[key.notificationKey] != null) {
                        true
                    } else if (key.packageName == defaults.clock) {
                        clock?.nextAlarm != null
                    } else if (key.packageName == defaults.calendar) {
                        events.isNotEmpty()
                    } else {
                        settings.showNotificationContent && notifications[key.notificationKey]?.previews?.isNotEmpty() == true
                    }
                }
            }
        }
    }

    val openIndex = tiles.indexOfFirst { it === openFolder }.takeIf { it >= 0 }
    val specs = tiles.map { it.spec }
    val preview = state.preview?.takeIf { move -> specs.any { it.id == move.id } }
    // The dropped layout has arrived (or the drop was a no-op): stop previewing.
    LaunchedEffect(specs) { if (state.dragId == null) state.preview = null }
    val flipped = remember { mutableStateMapOf<Long, Boolean>() }
    val density = LocalDensity.current
    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
    val view = androidx.compose.ui.platform.LocalView.current
    // A note being edited is written when its band closes, on "done" and when the launcher stops.
    state.saveNote = { id, notes -> viewModel.updateTool(id) { it as? TileContent.Notes ?: return@updateTool it; notes } }
    // A checklist item ticked on the tile or in the open band: one change, no undo step, like a routine's tick.
    fun tickNote(id: Long, index: Int) {
        view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        viewModel.updateTool(id) { c ->
            val n = c as? TileContent.Notes ?: return@updateTool c
            n.copy(items = n.items.mapIndexed { j, item -> if (j == index) item.copy(done = !item.done) else item })
        }
    }
    // Adding and removing a list item from the open band, without editing: saved at once, like a tick.
    fun addNoteItem(id: Long, text: String) = viewModel.updateTool(id) { c ->
        val n = c as? TileContent.Notes ?: return@updateTool c
        if (n.items.size >= ToolLimits.ITEMS) n else n.copy(items = n.items + io.github.danielphingston.metro.data.NoteItem(text.take(ToolLimits.ITEM)))
    }
    fun removeNoteItem(id: Long, index: Int) = viewModel.updateTool(id) { c ->
        val n = c as? TileContent.Notes ?: return@updateTool c
        n.copy(items = n.items.filterIndexed { j, _ -> j != index })
    }
    androidx.lifecycle.compose.LifecycleEventEffect(Lifecycle.Event.ON_STOP) { state.saveNoteDraft() }
    val haptics = LocalHapticFeedback.current
    val currentDoubleTap by rememberUpdatedState(onDoubleTap)
    val doubleTaps = remember(density) { DoubleTapRecognizer(with(density) { GestureDistances.DoubleTapSlop.toPx() }) }

    val layoutDirection = LocalLayoutDirection.current
    // In landscape a camera cutout or the navigation bar can sit at the side.
    val sideInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)

    val isLarge = LocalConfiguration.current.smallestScreenWidthDp >= LARGE_SCREEN_DP

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sidesPx = sideInsets.getLeft(density, layoutDirection) + sideInsets.getRight(density, layoutDirection)
        val sides = with(density) { sidesPx.toDp() }
        // Cells grow with the width up to about a phone's. The automatic column count (see
        // StartColumns) makes that fit the width; a fixed count on a tablet leaves the grid in the middle.
        val statusPx = WindowInsets.statusBars.getTop(density)
        val navInsetPx = WindowInsets.navigationBars.getBottom(density)
        // The paddings are shrunk on screens too small to keep the tiles and some room to scroll.
        fun fitPadding(columns: Int) = StartPadding.fit(
            settings,
            availableWidthDp = (maxWidth - sides).value,
            availableHeightDp = maxHeight.value - with(density) { (statusPx + navInsetPx).toDp().value },
            tileGapDp = TileGap.value,
            columns = columns,
        )
        // With the automatic setting the width decides the columns, so measure it with the paddings
        // for the fewest, then fit them again for the count that results.
        val narrowPadding = fitPadding(LauncherSettings.MIN_COLUMNS)
        val gridWidthDp = (maxWidth - sides).value - narrowPadding.left - narrowPadding.right + TileGap.value
        val columns = StartColumns.resolve(settings.columns, large = isLarge, widthDp = gridWidthDp)
        // What "auto" would show here, so a layout switch can tell it from the same count chosen.
        val autoColumns = StartColumns.resolve(LauncherSettings.AUTO_COLUMNS, large = isLarge, widthDp = gridWidthDp)
        val padding = fitPadding(columns)
        // Edits settle the stored layout for the columns being shown.
        LaunchedEffect(columns, autoColumns) { viewModel.setColumns(columns, autoColumns) }
        val leftPadding = padding.left.dp
        val rightPadding = padding.right.dp
        // Stored positions settled for this column count; with a drag in progress, as if it were dropped now.
        val settled = remember(specs, preview, columns) {
            if (preview == null) {
                TilePlacement.layout(specs, columns)
            } else {
                TilePlacement.layout(TilePlacement.placeAt(specs, preview.id, preview.to), columns, first = preview.id)
            }
        }
        // An open notes tile takes as many rows as its content needs (more while it is edited).
        // Until the band has been measured once, an estimate stands in (one frame).
        val noteDraft = state.noteDraft
        val noteHeight = remember(openFolder?.spec?.id) { mutableIntStateOf(0) }
        val noteRows = openNotes?.let { notes ->
            val noteCell = StartColumns.cellDp((maxWidth - sides - leftPadding - rightPadding + TileGap).value, columns, isLarge).dp
            val measured = noteHeight.intValue
            if (measured > 0) {
                val cellPx = with(density) { noteCell.toPx() }
                kotlin.math.ceil((measured + with(density) { TileGap.toPx() }) / cellPx).toInt().coerceAtLeast(2)
            } else {
                NotesPanelSize.rows(noteDraft ?: notes, noteDraft != null, noteCell, noteCell * columns - TileGap, textMeasurer, density)
            }
        }
        val bandRows = noteRows ?: openUsedApps.takeIf { it.isNotEmpty() }?.let { (it.size + columns - 1) / columns }
        val layout = remember(settled, openIndex, openChildren.map { it.spec.size }, columns, bandRows) {
            FolderLayout.compute(settled, openIndex, openChildren.map { it.spec.size }, columns, bandRows)
        }
        val placements = layout.tiles
        // Where the tile being resized would land, snapped to the grid.
        val resizeSpan = state.resizeSpan
        val resizeId = state.resizeId
        val ghost = remember(specs, resizeId, resizeSpan, columns) {
            if (resizeId != null && resizeSpan != null) {
                TilePlacement.spanPlacement(specs, resizeId, resizeSpan.width, resizeSpan.height, columns)
            } else {
                null
            }
        }
        val cell: Dp = StartColumns.cellDp((maxWidth - sides - leftPadding - rightPadding + TileGap).value, columns, isLarge).dp
        val gridWidth = cell * columns - TileGap
        val cellPx = with(density) { cell.toPx() }
        val gapPx = with(density) { TileGap.toPx() }
        val viewportPx = with(density) { maxHeight.toPx() }
        // A negative top padding moves the tiles under the status bar, but never above the screen.
        val topInsetPx = (statusPx + with(density) { padding.top.dp.toPx() }).coerceAtLeast(0f)
        val topInset = with(density) { topInsetPx.toDp() }
        val rows = layout.rows
        // Where the grid is drawn on the scrolling content, so a layout switch can move tiles between two grids.
        val gridFrame = GridFrame.centred(
            contentWidthPx = with(density) { (maxWidth - sides).toPx() },
            leftPaddingPx = with(density) { leftPadding.toPx() },
            gridWidthPx = with(density) { gridWidth.toPx() },
            rightPaddingPx = with(density) { rightPadding.toPx() },
            topPx = topInsetPx,
            cellPx = cellPx,
            gapPx = gapPx,
        )
        // A layout switch: tiles move from the old layout to this one; see rememberLayoutSwitch.
        val switchMotion = rememberLayoutSwitch(tileKeys, tiles, placements, gridFrame, settings, state.scroll) {
            // The new layout starts with nothing of the old one's edit mode or open folder.
            state.exitEdit()
            state.dismissOverlays()
        }

        // Tiles unpinned or uninstalled while grouping can't be grouped any more.
        LaunchedEffect(loadedTiles) {
            val anchor = state.groupingAnchorId
            if (loadedTiles == null || anchor == null) return@LaunchedEffect
            if (tiles.none { it.spec.id == anchor }) state.endGrouping() else state.keepGrouped(tiles.mapTo(HashSet()) { it.spec.id })
        }
        // A tool tile just added: a note opens ready to write in, a routine, countdown or dice show their settings.
        LaunchedEffect(state.pendingSetupId, loadedTiles) {
            val id = state.pendingSetupId ?: return@LaunchedEffect
            val spec = tiles.firstOrNull { it.spec.id == id }?.spec ?: return@LaunchedEffect
            state.pendingSetupId = null
            when (val c = spec.content) {
                is TileContent.Notes -> {
                    state.openFolderId = id
                    // An ink page is ready to write on as soon as it opens.
                    if (c.style == NoteStyle.NOTE) state.startNoteEdit(id, c)
                }
                is TileContent.Routine, is TileContent.Countdown, is TileContent.Dice -> state.stylingId = id
                else -> Unit
            }
        }
        // A folder that was unpinned or dissolved while open no longer has anything to show, nor does
        // a most used apps tile once everything fits on it: closed, so its plus opens it afresh later.
        val usedAppsEmpty = openFolder?.spec?.content is TileContent.UsedApps && openUsedApps.isEmpty()
        LaunchedEffect(openFolder, loadedTiles, usedAppsEmpty) {
            if (loadedTiles != null && (openFolder == null || usedAppsEmpty)) state.openFolderId = null
        }
        // Opening a folder near the bottom scrolls its children into view.
        LaunchedEffect(openFolder?.spec?.id) {
            val region = layout.region ?: return@LaunchedEffect
            val folder = openIndex?.let(placements::getOrNull) ?: return@LaunchedEffect
            val inset = navInsetPx + with(density) { padding.bottom.dp.toPx() }
            val folderTop = topInsetPx + folder.y * cellPx
            val target = (topInsetPx + (region.y + region.height) * cellPx + inset - viewportPx).coerceAtMost(folderTop).toInt()
            if (target <= state.scroll.value) return@LaunchedEffect
            // The grid grows on the next layout pass; wait for room to scroll into.
            withTimeoutOrNull(500) { snapshotFlow { state.scroll.maxValue }.first { it >= target } }
            state.scroll.animateScrollTo(target)
        }
        // Which live tiles are on screen: only those may flip. Computed inside the derived state
        // so the live sources are read there, not by this composition.
        val liveTiles by rememberUpdatedState(tiles.zip(placements) + openChildren.zip(layout.children))
        val currentHasLiveBack by rememberUpdatedState(hasLiveBack)
        val visibleLiveIds by remember {
            derivedStateOf {
                val top = state.scroll.value - topInsetPx
                liveTiles.filter { (tile, p) ->
                    p.y * cellPx < top + viewportPx && (p.y + p.height) * cellPx > top && currentHasLiveBack(tile)
                }.map { it.first.spec.id }
            }
        }
        val canFlip by rememberUpdatedState(isCurrentPage && !state.editing)
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val motion = LocalMotion.current
        LaunchedEffect(lifecycle, motion.flipsEnabled, motion.flipIntervalMs) {
            // Flips off: tiles that are showing their back turn over once, and the ticker stops.
            if (!motion.flipsEnabled) {
                flipped.keys.toList().forEach { flipped[it] = false }
                return@LaunchedEffect
            }
            // One ticker flips a random visible live tile every few seconds, like Windows Phone.
            // It is suspended entirely when the launcher is not in the foreground.
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    snapshotFlow { canFlip && visibleLiveIds.isNotEmpty() }.first { it }
                    delay(Motion.flipDelayMs(motion.flipIntervalMs, Random.nextFloat()))
                    val ids = visibleLiveIds
                    if (!canFlip || ids.isEmpty()) continue
                    val id = ids.random()
                    flipped[id] = flipped[id] != true
                }
            }
        }

        // Auto-scroll while dragging a tile near the top or bottom edge.
        LaunchedEffect(state.dragId) {
            if (state.dragId == null) return@LaunchedEffect
            val edge = with(density) { 72.dp.toPx() }
            val speed = with(density) { 6.dp.toPx() }
            while (state.dragId != null) {
                withFrameNanos { }
                val tileCenterY = state.dragTopLeft.y + topInsetPx - state.scroll.value + cellPx / 2
                val delta = when {
                    tileCenterY < edge -> -speed
                    tileCenterY > viewportPx - edge -> speed
                    else -> 0f
                }
                if (delta != 0f) {
                    val consumed = state.scroll.dispatchRawDelta(delta)
                    state.dragTopLeft += Offset(0f, consumed)
                }
            }
        }

        DragTracking(state, tiles, cellPx, columns)

        // A top-level tile and a folder child differ only in the drag callbacks and where they appear from.
        @Composable
        fun host(
            tile: ResolvedTile,
            placement: Placement,
            appearFrom: IntOffset? = null,
            onRemoveFromFolder: (() -> Unit)? = null,
            onDragMove: () -> Unit = {},
            motionModifier: Modifier = Modifier,
            snapMoves: Boolean = false,
            onDrop: (completed: Boolean) -> Unit,
        ) = TileHost(
            tile = tile,
            // Resolved when the tile or the default apps change, never per frame.
            options = remember(tile.spec, defaults, onRemoveFromFolder != null) {
                TileOptions.available(tile.spec, inFolder = onRemoveFromFolder != null, ownFace = drawsOwnFace(tile.spec, defaults))
            },
            placement = placement,
            cellPx = cellPx,
            gapPx = gapPx,
            cell = cell,
            columns = columns,
            state = state,
            live = null,
            liveOf = { liveFor(tile) },
            flipped = flipped[tile.spec.id] == true && !state.editing,
            monochromeIcons = settings.monochromeIcons,
            icons = viewModel.icons,
            onUnpin = { viewModel.unpin(tile.spec.id) },
            onResize = { viewModel.resize(tile.spec.id) },
            onSetSpan = { w, h -> viewModel.setSpan(tile.spec.id, w, h) },
            onLaunch = { bounds ->
                if (!ToolTaps.activate(view, tile.spec.id, tile.spec.content, viewModel::updateTool)) {
                    activateTile(context, tile, bounds, launcher, defaults, state, quickUnlocked, settings.lemmyApp, settings.weatherApp, settings.searchEngine)
                }
            },
            onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            onDoubleTap = if (ToolTaps.hasDoubleTap(tile.spec.content)) ({ ToolTaps.undo(view, tile.spec.id, viewModel::updateTool) }) else null,
            onNoteTick = if (tile.spec.content is TileContent.Notes) ({ i -> tickNote(tile.spec.id, i) }) else null,
            onOpenApp = if (tile.spec.content is TileContent.UsedApps) ({ app, bounds -> launcher.launch(app, bounds) }) else null,
            onExpand = if (tile.spec.content is TileContent.UsedApps) ({ state.toggleFolder(tile.spec.id) }) else null,
            appNews = appNews,
            showNewsContent = settings.showNotificationContent,
            appearFrom = appearFrom,
            onRemoveFromFolder = onRemoveFromFolder,
            onDragMove = onDragMove,
            onDrop = onDrop,
            modifier = motionModifier,
            snapMoves = snapMoves,
        )

        Column(
            Modifier
                .fillMaxSize()
                // While a note is being written in, the keyboard takes the bottom of the screen: the
                // scrolling area ends above it, so the field being typed in moves up with the keyboard.
                .then(if (state.noteDraft != null || state.bandTyping) Modifier.imePadding() else Modifier)
                .verticalScroll(state.scroll)
                .pointerInput(Unit) {
                    var downAt = 0L
                    // Taps act at once (a double tap is told apart afterwards, never waited for); the
                    // pair only counts when nothing was open or in edit mode at either tap.
                    detectTapGestures(onPress = { downAt = SystemClock.uptimeMillis() }) { position ->
                        val plain = !state.editing && !state.flyoutOpen && state.openFolderId == null
                        when {
                            state.grouping -> state.endGrouping()
                            state.editing -> state.exitEdit()
                            else -> state.openFolderId = null
                        }
                        val action = currentDoubleTap
                        if (doubleTaps.onTap(downAt, SystemClock.uptimeMillis(), position.x, position.y, plain && action != null)) action?.invoke()
                    }
                }
                .windowInsetsPadding(sideInsets),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(topInset))

            // Not while a switch is drawn: it would push the grid down under the tiles fading out where they were.
            if (loadedTiles != null && tiles.isEmpty() && !switchMotion.active) {
                MetroText(
                    "your start screen is empty.\nswipe left and press and hold an app to pin it.",
                    MetroType.body,
                    color = Metro.colors.subtle,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 48.dp),
                )
            }

            Box(
                Modifier
                    .absolutePadding(left = leftPadding, right = rightPadding)
                    .size(width = gridWidth, height = cell * rows),
            ) {
                // With the tiles a layout switch just took away, fading where they were (same call site, so they keep their composition).
                switchMotion.onScreen(tiles, placements, tileKeys::keyOf).forEach { shown ->
                    val tile = shown.tile
                    androidx.compose.runtime.key(shown.key) {
                        val placement = shown.placement
                        host(
                            tile, placement,
                            motionModifier = switchMotion.modifier(shown.key, placement, gridFrame, shown.leaving),
                            // While a switch is drawn its tiles are laid out at their new places at once; the layer moves them.
                            snapMoves = switchMotion.active,
                            onDrop = { completed ->
                                val cell = state.dragCell
                                state.preview = null
                                if (completed && cell != null && !shown.leaving) {
                                    // Keep showing the drop until the stored layout catches up, unless it changes nothing.
                                    if (TilePlacement.moveTo(specs, tile.spec.id, cell, columns) != specs) {
                                        state.preview = TileMove(tile.spec.id, cell)
                                        viewModel.moveTo(tile.spec.id, cell.x, cell.y)
                                    }
                                }
                            },
                        )
                    }
                }
                val folderPlacement = openIndex?.let { placements[it] }
                if (layout.region != null && folderPlacement != null) {
                    FolderRegion(layout.region, folderPlacement, columns, cell, TileGap, leftPadding, rightPadding)
                }
                if (layout.region != null && openUsedApps.isNotEmpty()) {
                    UsedAppsPanel(
                        apps = openUsedApps,
                        columns = columns,
                        cell = cell,
                        gap = TileGap,
                        icons = viewModel.icons,
                        monochrome = settings.monochromeIcons,
                        onOpen = { app, bounds -> launcher.launch(app, bounds) },
                        modifier = Modifier.offset(y = cell * layout.region.y),
                        notifications = appNews,
                    )
                }
                val notesTile = openFolder?.takeIf { openNotes != null }
                if (layout.region != null && notesTile != null && openNotes != null) {
                    val noteId = notesTile.spec.id
                    androidx.compose.runtime.key(noteId) {
                        // Closing the band any way (back, a tap elsewhere, a drag) keeps what was written.
                        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { state.endNoteEdit() } }
                        val bandModifier = Modifier
                            .offset(y = cell * layout.region.y)
                            .width(gridWidth)
                            .wrapContentHeight(Alignment.Top, unbounded = true)
                            .onSizeChanged { noteHeight.intValue = it.height }
                        if (openNotes.style == NoteStyle.INK) {
                            val inkId = openNotes.inkId
                            InkPanel(
                                notes = openNotes,
                                label = notesTile.label,
                                onUpdate = { change -> viewModel.updateTool(noteId) { (it as? TileContent.Notes)?.let(change) ?: it } },
                                onSaveInk = { strokes -> viewModel.saveInk(inkId, strokes) },
                                onNaming = { state.bandTyping = it },
                                modifier = bandModifier,
                            )
                        } else {
                            NotesPanel(
                                notes = openNotes,
                                label = notesTile.label,
                                draft = state.noteDraft,
                                onTick = { i -> tickNote(noteId, i) },
                                onEdit = { state.startNoteEdit(noteId, openNotes) },
                                onDraft = state::updateNoteDraft,
                                onDone = state::endNoteEdit,
                                onCancel = state::cancelNoteEdit,
                                onAdd = { text -> addNoteItem(noteId, text) },
                                onRemove = { i -> removeNoteItem(noteId, i) },
                                onTyping = { state.bandTyping = it },
                                modifier = bandModifier,
                            )
                        }
                    }
                }
                val appearFrom = folderPlacement?.let {
                    IntOffset((it.x * cellPx).roundToInt(), (it.y * cellPx).roundToInt())
                }
                openChildren.forEachIndexed { index, child ->
                    val placement = layout.children[index]
                    androidx.compose.runtime.key(tileKeys.keyOf(child.spec.id)) {
                        host(
                            child, placement,
                            appearFrom = appearFrom,
                            onRemoveFromFolder = { viewModel.removeFromFolder(openFolder!!.spec.id, child.spec.id) },
                            onDragMove = {
                                // Children reorder among themselves; dropping one outside the region takes it out.
                                val (cx, cy) = dragCenterCell(state, placement, cellPx)
                                if (layout.region?.contains(cx, cy) == true) {
                                    val sibling = openChildren.indices.firstOrNull { i ->
                                        openChildren[i].spec.id != child.spec.id && layout.children[i].contains(cx, cy)
                                    }
                                    sibling?.let {
                                        viewModel.moveInFolder(openFolder!!.spec.id, child.spec.id, openChildren[it].spec.id)
                                    }
                                }
                            },
                            onDrop = { completed ->
                                val (cx, cy) = dragCenterCell(state, placement, cellPx)
                                if (completed && layout.region?.contains(cx, cy) != true) {
                                    viewModel.removeFromFolder(openFolder!!.spec.id, child.spec.id)
                                }
                            },
                        )
                    }
                }
                val selectedIndex = tiles.indexOfFirst { it.spec.id == state.selectedId }
                val selectedChild = openChildren.indexOfFirst { it.spec.id == state.selectedId }
                if (ghost != null) ResizeGhost(ghost, cellPx, gapPx)
                if (state.editing && state.dragId == null && !state.grouping && selectedIndex >= 0) {
                    // Widgets resize with their own drag handle instead of stepping through sizes.
                    val selectedTile = tiles[selectedIndex]
                    val isWidget = selectedTile.spec.content is TileContent.Widget
                    EditBadges(
                        placement = placements[selectedIndex],
                        cellPx = cellPx,
                        gapPx = gapPx,
                        onUnpin = {
                            viewModel.unpin(tiles[selectedIndex].spec.id)
                            state.exitEdit()
                        },
                        onResize = if (isWidget) null else ({ viewModel.resize(tiles[selectedIndex].spec.id) }),
                        onGroup = if (TileFolders.canGroup(selectedTile.spec)) ({ state.startGrouping(selectedTile.spec.id) }) else null,
                        groupLabel = if (selectedTile.spec.content is TileContent.Folder) "add to folder" else "group into folder",
                        onCustomise = { state.stylingId = selectedTile.spec.id },
                    )
                    WidgetEditBadges(
                        tile = tiles[selectedIndex],
                        placement = placements[selectedIndex],
                        cellPx = cellPx,
                        gapPx = gapPx,
                        cellDp = cell.value,
                        columns = columns,
                        state = state,
                        onSetSpan = { w, h -> viewModel.setSpan(tiles[selectedIndex].spec.id, w, h) },
                    )
                } else if (state.editing && state.dragId == null && !state.grouping && selectedChild >= 0) {
                    EditBadges(
                        placement = layout.children[selectedChild],
                        cellPx = cellPx,
                        gapPx = gapPx,
                        onUnpin = {
                            viewModel.unpin(openChildren[selectedChild].spec.id)
                            state.exitEdit()
                        },
                        onResize = { viewModel.resize(openChildren[selectedChild].spec.id) },
                        onCustomise = { state.stylingId = openChildren[selectedChild].spec.id },
                    )
                }
            }

            Row(
                Modifier
                    .width(gridWidth + leftPadding + rightPadding)
                    .absolutePadding(leftPadding + 4.dp, 16.dp, rightPadding + 4.dp, padding.bottom.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AddTileButton(settings.accentArrows, onClick = { state.addMenuOpen = true })
                SearchButton(settings.accentArrows, onSearch)
                AllAppsArrow(settings.accentArrows, onShowApps)
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            // Room to scroll the last tiles above the grouping bar.
            if (state.grouping) Spacer(Modifier.height(GroupingBarHeight))
        }

        // Tiles scroll up under the status bar; keep its clock and icons legible.
        StatusBarScrim(overPhoto = LocalStartBackdrop.current.mode.let {
            it == StartBackground.PHOTO_FULL || it == StartBackground.SYSTEM_WALLPAPER
        })

        state.stylingId?.let { id ->
            val spec = (tiles.map { it.spec } + openChildren.map { it.spec }).firstOrNull { it.id == id }
            if (spec == null) {
                state.stylingId = null
            } else {
                val widget = spec.content as? TileContent.Widget
                val widgetInfo = remember(widget?.appWidgetId) { widget?.let { WidgetTiles.providerInfo(context, it.appWidgetId) } }
                val inFolder = openChildren.any { it.spec.id == id }
                val options = remember(spec, defaults, inFolder, widgetInfo) {
                    TileOptions.available(
                        spec, inFolder = inFolder, ownFace = drawsOwnFace(spec, defaults),
                        widgetSettings = widgetInfo != null && WidgetTiles.canReconfigure(widgetInfo),
                    )
                }
                TileCustomise(
                    spec = spec,
                    options = options,
                    startTransparency = (settings.transparencyFraction * 100).roundToInt(),
                    viewModel = viewModel,
                    onChooseIconPack = {
                        state.stylingId = null
                        state.iconPickerId = id
                    },
                    onWidgetSettings = widget?.let { { WidgetTiles.reconfigure(context, it.appWidgetId) } },
                    onFeedAddress = {
                        state.stylingId = null
                        state.feedAddressId = id
                    },
                    onWeatherLocation = {
                        state.stylingId = null
                        launcher.start(SettingsActivity.intent(context, SettingsPage.TILES, anchor = "weather"), null)
                    },
                    onDismiss = { state.stylingId = null },
                )
            }
        }
        state.iconPickerId?.let { id ->
            // The picker is reached from the customise sheet, and goes back to it.
            fun back() {
                state.iconPickerId = null
                state.stylingId = id
            }
            val spec = (tiles.map { it.spec } + openChildren.map { it.spec }).firstOrNull { it.id == id }
            // A picked icon replaces "my photo": its grant goes once nothing else uses the photo.
            fun setIcon(icon: String?) {
                viewModel.updateTile(id, StartEdit.ICON) { TileOptions.withIcon(it, icon) }
                spec?.let { TileOptions.droppedPhoto(it, TileOptions.withIcon(it, icon)) }?.let(viewModel::releasePhotoIfUnused)
            }
            IconPicker(
                icons = viewModel.icons,
                hasIcon = spec?.icon != null,
                onReset = {
                    setIcon(null)
                    back()
                },
                onPick = { icon ->
                    setIcon(icon)
                    back()
                },
                onDismiss = ::back,
            )
        }
        if (state.addMenuOpen) {
            AddTileMenu(
                onLiveTiles = {
                    state.addMenuOpen = false
                    state.liveTilesOpen = true
                },
                onWidgets = {
                    state.addMenuOpen = false
                    state.widgetPickerOpen = true
                },
                onQuickSettings = {
                    state.addMenuOpen = false
                    state.quickPickerOpen = true
                },
                onDismiss = { state.addMenuOpen = false },
                onLayouts = {
                    state.addMenuOpen = false
                    // Layouts are Metro Plus: while it is locked the entry leads to the purchase, like the Metro Plus tiles.
                    // Switch tiles need two layouts to switch between; until then the entry leads to where they are made.
                    if (!quickUnlocked) {
                        context.startActivity(SettingsActivity.intent(context, SettingsPage.METRO_PLUS))
                    } else if ((viewModel.layouts.value?.layouts?.size ?: 0) < 2) {
                        context.startActivity(SettingsActivity.intent(context, SettingsPage.LAYOUTS))
                    } else {
                        state.layoutsMenuOpen = true
                    }
                },
                onSettings = {
                    state.addMenuOpen = false
                    context.startActivity(SettingsActivity.intent(context))
                },
            )
        }
        if (state.layoutsMenuOpen) {
            val layouts by viewModel.layouts.collectAsStateWithLifecycle()
            LayoutSwitchMenu(
                layouts = layouts,
                onAdd = { content ->
                    state.layoutsMenuOpen = false
                    viewModel.addTile(content, TileSize.MEDIUM)
                },
                onDismiss = { state.layoutsMenuOpen = false },
            )
        }
        if (state.liveTilesOpen) {
            // Personal profile first, so a work-profile twin of the clock is only a fallback.
            val me = android.os.Process.myUserHandle()
            val apps by viewModel.apps.collectAsStateWithLifecycle()
            val entries = remember(defaults, apps) {
                liveTileEntries(defaults, apps.sortedBy { it.user != me }.map { it.key })
            }
            MetroTilesPanel(
                live = entries,
                icons = viewModel.icons,
                onAddLive = { entry ->
                    state.liveTilesOpen = false
                    viewModel.addTile(entry.content, entry.size)
                },
                onAddTool = { entry ->
                    state.liveTilesOpen = false
                    state.pendingSetupId = viewModel.addTile(entry.make(System.currentTimeMillis()), entry.size)
                },
                onDismiss = { state.liveTilesOpen = false },
            )
        }
        if (state.widgetPickerOpen) {
            WidgetPicker(viewModel, onDismiss = { state.widgetPickerOpen = false })
        }
        state.restoringWidgetId?.let { id ->
            val widget = tiles.firstOrNull { it.spec.id == id }?.spec?.content as? TileContent.Widget
            // The tile went (unpinned, a layout switch): nothing to set up, and nothing may keep start blocked.
            LaunchedEffect(widget == null) { if (widget == null) state.restoringWidgetId = null }
            if (widget != null) {
                WidgetRestoreFlow(
                    widget,
                    onRecreated = { viewModel.replaceWidget(id, it) },
                    onRemove = { viewModel.unpin(id) },
                    onDismiss = { state.restoringWidgetId = null },
                )
            }
        }
        if (state.quickPickerOpen) {
            QuickSettingPicker(viewModel, onDismiss = { state.quickPickerOpen = false })
        }
        if (state.grouping) {
            GroupingBar(
                anchorIsFolder = tiles.firstOrNull { it.spec.id == state.groupingAnchorId }?.spec?.content is TileContent.Folder,
                count = state.groupingSelection.size,
                onConfirm = {
                    // The new or filled folder is left selected, ready to rename.
                    val folderId = state.groupingAnchorId?.let { viewModel.groupIntoFolder(it, state.groupingSelection) }
                    state.endGrouping()
                    folderId?.let(state::select)
                },
                onCancel = state::endGrouping,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        if (!state.grouping) UndoPill(notices, viewModel, state.editing, Modifier.align(Alignment.TopCenter))
        state.feedAddressId?.let { id ->
            val feed = (tiles.map { it.spec } + openChildren.map { it.spec }).firstOrNull { it.id == id }?.content as? TileContent.Feed
            if (feed == null) {
                state.feedAddressId = null
            } else {
                FeedEditor(
                    initial = feed,
                    lemmyApp = settings.lemmyApp,
                    isTaken = { urls -> viewModel.feedTaken(urls, exceptId = id) },
                    onDone = { changed ->
                        state.feedAddressId = null
                        if (changed != feed) viewModel.updateTile(id, StartEdit.FEED) { it.copy(content = changed) }
                    },
                    onCancel = { state.feedAddressId = null },
                )
            }
        }
        tiles.firstOrNull { it.spec.id == state.renamingFolderId }?.let { folder ->
            FolderRename((folder.spec.content as? TileContent.Folder)?.name.orEmpty()) { name ->
                viewModel.renameFolder(folder.spec.id, name)
                state.renamingFolderId = null
            }
        }
    }
}

/**
 * Follows a dragged top-level tile (also while the screen scrolls under it) and works out what
 * dropping it would do: it always targets the cell its corner snaps to ([StartState.dragCell]),
 * and the other tiles make room for it once it has rested there for a moment. Dragging only ever
 * moves a tile; folders are made in grouping mode.
 */
@Composable
internal fun DragTracking(state: StartState, tiles: List<ResolvedTile>, cellPx: Float, columns: Int) {
    val currentTiles by rememberUpdatedState(tiles)

    LaunchedEffect(state.dragId) {
        val id = state.dragId ?: return@LaunchedEffect
        snapshotFlow { state.dragTopLeft }.collect { topLeft ->
            val spec = currentTiles.firstOrNull { it.spec.id == id }?.spec
                ?: return@collect // A folder child; those are handled by the child's own drag.
            state.dragCell = TilePlacement.dropCell(spec, topLeft.x / cellPx, topLeft.y / cellPx, columns)
        }
    }
    // The other tiles make room once the dragged one has rested on a cell for a moment.
    LaunchedEffect(state.dragCell) {
        val id = state.dragId ?: return@LaunchedEffect
        val cell = state.dragCell ?: return@LaunchedEffect
        delay(PREVIEW_HOLD_MILLIS)
        state.preview = TileMove(id, cell)
    }
}

/** One tile on the start grid: its gestures, accessibility actions, edit mode visuals and body. */
@Composable
internal fun TileHost(
    tile: ResolvedTile,
    placement: Placement,
    cellPx: Float,
    gapPx: Float,
    cell: Dp,
    columns: Int,
    state: StartState,
    live: LiveContent?,
    flipped: Boolean,
    monochromeIcons: Boolean,
    icons: IconCache,
    onUnpin: () -> Unit,
    onResize: () -> Unit,
    onSetSpan: (width: Int, height: Int) -> Unit,
    onLaunch: (Rect?) -> Unit,
    onLongPress: () -> Unit,
    /** A double tap's action (a routine's undo); with it, a single tap waits the double-tap timeout. */
    onDoubleTap: (() -> Unit)? = null,
    /** Ticks a notes item shown on the tile, by its index. */
    onNoteTick: ((Int) -> Unit)? = null,
    /** Opens an app from its icon on a most used apps tile. */
    onOpenApp: ((AppInfo, Rect?) -> Unit)? = null,
    /** Shows the apps a most used apps tile had no room for. */
    onExpand: (() -> Unit)? = null,
    /** An app's notifications, for the apps inside a most used apps tile. */
    appNews: (AppInfo) -> AppNotifications? = { null },
    showNewsContent: Boolean = false,
    onDragMove: () -> Unit = {},
    /** Where a folder's child slides out from when the folder opens. */
    appearFrom: IntOffset? = null,
    /** Set for the children of an open folder. */
    onRemoveFromFolder: (() -> Unit)? = null,
    onDrop: (completed: Boolean) -> Unit = {},
    /**
     * Reads the live content from inside this tile, so changes to it recompose only this tile.
     * When set it replaces [live].
     */
    liveOf: (() -> LiveContent?)? = null,
    /** Draw-only extras applied to the laid-out tile, e.g. a layout switch's size glide or fade; see [SwitchMotion]. */
    modifier: Modifier = Modifier,
    /** Moves jump instead of gliding, e.g. while a layout switch fades in a grid of another size. */
    snapMoves: Boolean = false,
    /** What the tile offers (see [TileOptions.available]): grouping and the customise sheet. */
    options: Set<TileOption> = TileOptions.available(tile.spec, inFolder = onRemoveFromFolder != null),
) {
    val liveContent = liveOf?.invoke() ?: live
    val id = tile.spec.id
    val folder = tile.spec.content as? TileContent.Folder
    // A hosted widget does its own touch handling and accessibility, and is never flipped or tilted.
    val isWidget = tile.spec.content is TileContent.Widget
    // The apps in a most used apps tile tilt and swing on their own; the tile as a whole doesn't.
    val ownMotion = tile.spec.content is TileContent.UsedApps
    // A small one is tapped as a whole, so it tilts as a whole too; a larger one's apps tilt on their own.
    val ownTilt = ownMotion && !opensWhole(tile)
    val widgetActions = widgetCustomActions(tile, placement, columns, cell.value, onSetSpan)
    val target = IntOffset((placement.x * cellPx).roundToInt(), (placement.y * cellPx).roundToInt())
    val position = remember { Animatable(appearFrom ?: target, IntOffset.VectorConverter) }
    val dragging = state.dragId == id
    val snap by rememberUpdatedState(snapMoves)
    LaunchedEffect(target, dragging) {
        if (snap && !dragging) {
            position.snapTo(target)
        } else if (dragging) {
            // Track the finger so the drop animation starts where the tile was released.
            snapshotFlow { state.dragTopLeft }.collect {
                position.snapTo(IntOffset(it.x.roundToInt(), it.y.roundToInt()))
            }
        } else {
            position.animateTo(target, tween(Motion.TILE_MOVE_MS))
        }
    }
    val selected = state.selectedId == id
    // While grouping, the anchor and the tiles that can join it stand out and the rest dim.
    val grouping = state.grouping
    val groupAnchor = grouping && state.groupingAnchorId == id
    val groupTarget = grouping && !groupAnchor && onRemoveFromFolder == null && TileFolders.canHold(tile.spec)
    val picked = groupTarget && id in state.groupingSelection
    val scale by animateFloatAsState(
        when {
            dragging -> 1.04f
            grouping -> if (groupAnchor || picked) 1f else 0.94f
            state.editing && !selected -> 0.94f
            else -> 1f
        },
        label = "tileScale",
    )
    var shown by remember { mutableStateOf(appearFrom == null) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(
        when {
            !shown -> 0f
            grouping -> if (groupAnchor || groupTarget) 1f else 0.3f
            state.editing && !selected -> 0.6f
            else -> 1f
        },
        label = "tileAlpha",
    )
    val tracker = remember { BoundsTracker() }

    val currentPlacement by rememberUpdatedState(placement)
    val currentOnDragMove by rememberUpdatedState(onDragMove)
    val currentOnDrop by rememberUpdatedState(onDrop)
    val currentGroupTarget by rememberUpdatedState(groupTarget)
    // The gestures below outlive a recomposition (re-keying would cancel a gesture in progress),
    // so they read what changes - purchases, default apps, an updated app, the cell size after
    // a rotation or fold - through these.
    val currentOnLaunch by rememberUpdatedState(onLaunch)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val hasDoubleTap = onDoubleTap != null
    // A handwriting tile a pen writes on: the pen draws, so it neither tilts the tile nor picks it up.
    val plus = io.github.danielphingston.metro.ui.tiles.rememberMetroPlus()
    val penWritable = plus && (tile.spec.content as? TileContent.Notes)
        ?.let { it.style == io.github.danielphingston.metro.data.NoteStyle.INK && it.penOnTile && tile.spec.size.canWriteOnTile() } == true
    val currentPenWritable by rememberUpdatedState(penWritable)
    val currentFolder by rememberUpdatedState(folder)
    val currentCellPx by rememberUpdatedState(cellPx)
    val folderOpen = state.openFolderId == id
    val widthDp = cell * placement.width - TileGap
    val heightDp = cell * placement.height - TileGap

    Box(
        Modifier
            .offset {
                when {
                    dragging -> IntOffset(state.dragTopLeft.x.roundToInt(), state.dragTopLeft.y.roundToInt())
                    // A layout switch draws the move itself: the tile must be at its new place from the first frame,
                    // not one frame later when the effect below snaps it there.
                    snap -> target
                    else -> position.value
                }
            }
            .size(widthDp, heightDp)
            .then(modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .trackBounds(tracker)
            // A most used apps tile swings its surface and each app inside on their own.
            .then(if (ownMotion) Modifier else Modifier.turnstile(LocalTurnstile.current, id) { tracker.bounds() })
            .semantics(mergeDescendants = !isWidget) {
                contentDescription = buildString {
                    if (folder != null) append("${tile.label}, folder, ${tile.children.size} items") else append(tile.label)
                    (liveContent as? LiveContent.Notifications)?.let { append(", ${it.data.count} new") }
                    (liveContent as? LiveContent.Assistant)?.let { clear(); append(it.model.description()) }
                    (liveContent as? LiveContent.Me)?.let { clear(); append(it.model.description()) }
                    (liveContent as? LiveContent.Tracking)?.let { live ->
                        clear()
                        append(live.model.description { row -> live.apps[row.appKey]?.label ?: row.packageName })
                    }
                }
                if (grouping) {
                    // Grouping mode: tiles are picked, not opened; only those that can join respond.
                    if (groupTarget) {
                        onClick { state.toggleGrouped(id); true }
                        stateDescription = if (picked) "selected" else "not selected"
                    } else if (!groupAnchor) {
                        disabled()
                    }
                    return@semantics
                }
                if (!isWidget) onClick {
                    // Assistive launches skip the tap handler that normally ends edit mode.
                    state.exitEdit()
                    onLaunch(tracker.bounds())
                    true
                }
                onLongClick("edit") { state.select(id); true }
                customActions = buildList {
                    if (TileOption.GROUP in options) {
                        add(CustomAccessibilityAction("Group into folder…") { state.startGrouping(id); true })
                    }
                    if (folder != null) {
                        add(CustomAccessibilityAction(if (folderOpen) "Close" else "Open") {
                            state.openFolderId = if (folderOpen) null else id
                            true
                        })
                    }
                    onRemoveFromFolder?.let { add(CustomAccessibilityAction("Remove from folder") { it(); true }) }
                    // TalkBack's own double tap activates, so the tile's double tap is offered here.
                    onDoubleTap?.let { add(CustomAccessibilityAction("Take back last tick") { it(); true }) }
                    add(CustomAccessibilityAction("Unpin from start") { onUnpin(); true })
                    if (onRemoveFromFolder == null && !isWidget) add(CustomAccessibilityAction("Resize") { onResize(); true })
                    // Everything the customise sheet offers (name, icon, photo, background, widget settings).
                    if (options.any { it != TileOption.GROUP }) add(CustomAccessibilityAction("Customise…") { state.stylingId = id; true })
                    addAll(widgetActions)
                }
            }
            .pointerInput(id) {
                // Long-press picks a tile up (entering edit mode); in edit mode the selected
                // tile can be dragged straight away.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Tiles are picked, not moved, while grouping.
                    if (state.grouping) return@awaitEachGesture
                    if (currentPenWritable && !state.editing && (down.type == PointerType.Stylus || down.type == PointerType.Eraser)) return@awaitEachGesture
                    val immediate = state.editing && state.selectedId == id
                    val start = if (immediate) {
                        awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    } else {
                        awaitLongPressOrCancellation(down.id)?.also { currentOnLongPress() }
                    } ?: return@awaitEachGesture
                    state.select(id)
                    state.dragTopLeft = Offset(
                        currentPlacement.x * currentCellPx,
                        currentPlacement.y * currentCellPx,
                    )
                    state.dragId = id
                    state.preview = null
                    // Tiles are placed by grid position, which an open folder's region would shift; close it.
                    if (onRemoveFromFolder == null) state.openFolderId = null
                    var dropped = false
                    try {
                        val completed = drag(start.id) { change ->
                            state.dragTopLeft += change.positionChange()
                            change.consume()
                            currentOnDragMove()
                        }
                        currentOnDrop(completed)
                        dropped = true
                    } finally {
                        // Also when the tile leaves the screen mid-drag (e.g. its app is uninstalled):
                        // a stuck dragId would keep the auto-scroll loop running every frame.
                        if (state.dragId == id) {
                            state.dragId = null
                            state.dragCell = null
                            // A finished drop keeps its preview until the stored layout catches up.
                            if (!dropped) state.preview = null
                        }
                    }
                }
            }
            .pointerInput(id, hasDoubleTap) {
                // Only tiles with a double tap (a routine) wait to tell one tap from two; the rest act at once.
                fun tap(offset: Offset) {
                    if (state.grouping) {
                        if (currentGroupTarget) state.toggleGrouped(id)
                    } else if (state.editing) {
                        // The name strip of a folder opens the rename field.
                        if (currentFolder != null && offset.y > size.height - currentCellPx * FOLDER_NAME_STRIP) {
                            state.renamingFolderId = id
                        } else if (state.selectedId != id) {
                            state.select(id)
                        }
                    } else {
                        currentOnLaunch(tracker.bounds())
                    }
                }
                detectTapGestures(
                    onDoubleTap = if (hasDoubleTap) {
                        { offset -> if (state.editing || state.grouping) tap(offset) else currentOnDoubleTap?.invoke() }
                    } else {
                        null
                    },
                    onTap = ::tap,
                )
            }
            // Constant for a tile, so edit mode (which turns the tilt off) never reshapes the modifier chain mid-gesture.
            .then(if (isWidget || ownTilt) Modifier else Modifier.metroTilt(enabled = !state.editing && !penWritable)),
    ) {
        TileColourScope(tile, icons) {
            TileBody(
                tile, liveContent, flipped, monochromeIcons, icons, cell, folderOpen,
                editing = state.editing || state.grouping,
                onWidgetLongPress = { onLongPress(); state.select(id) },
                onNoteTick = onNoteTick,
                onOpenApp = onOpenApp,
                onExpand = onExpand,
                appNews = appNews,
                showNewsContent = showNewsContent,
            )
        }
        if (groupAnchor) Box(Modifier.fillMaxSize().border(2.dp, Metro.colors.foreground))
        if (groupTarget) GroupCheckbox(picked, Modifier.align(Alignment.TopEnd).padding(6.dp))
    }
}

/**
 * The corner badges of the selected tile in edit mode, the same on every tile kind: unpin (top
 * right), resize (bottom right; a widget has its drag handle there instead, see [WidgetEditBadges]),
 * group into a folder (top left, where grouping is possible) and customise (bottom left, widgets
 * included).
 */
@Composable
internal fun EditBadges(
    placement: Placement,
    cellPx: Float,
    gapPx: Float,
    onUnpin: () -> Unit,
    onResize: (() -> Unit)?,
    onGroup: (() -> Unit)? = null,
    groupLabel: String = "group into folder",
    onCustomise: (() -> Unit)? = null,
) {
    val badgePx = with(LocalDensity.current) { EditBadgeSize.toPx() }
    val right = (placement.x + placement.width) * cellPx - gapPx
    val bottom = (placement.y + placement.height) * cellPx - gapPx
    val top = placement.y * cellPx
    val left = placement.x * cellPx
    // Group: top-left corner.
    if (onGroup != null) EditBadge(
        label = groupLabel,
        onClick = onGroup,
        modifier = Modifier.offset { IntOffset((left - badgePx * 0.15f).roundToInt(), (top - badgePx * 0.3f).roundToInt()) },
    ) { color, stroke -> drawFolderGlyph(color, stroke) }
    // Unpin: top-right corner.
    EditBadge(
        label = "unpin",
        onClick = onUnpin,
        modifier = Modifier.offset { IntOffset((right - badgePx * 0.85f).roundToInt(), (top - badgePx * 0.3f).roundToInt()) },
    ) { color, stroke ->
        val inset = size.minDimension * 0.3f
        drawLine(color, Offset(inset, inset), Offset(size.width - inset, size.height - inset), stroke, StrokeCap.Round)
        drawLine(color, Offset(size.width - inset, inset), Offset(inset, size.height - inset), stroke, StrokeCap.Round)
    }
    // Customise: bottom-left corner, a pencil.
    if (onCustomise != null) EditBadge(
        label = "customise",
        onClick = onCustomise,
        modifier = Modifier.offset { IntOffset((left - badgePx * 0.15f).roundToInt(), (bottom - badgePx * 0.7f).roundToInt()) },
    ) { color, stroke -> drawPencil(color, stroke) }
    // Resize: bottom-right corner, arrow pointing to the next size.
    if (onResize != null) EditBadge(
        label = "resize",
        onClick = onResize,
        modifier = Modifier.offset { IntOffset((right - badgePx * 0.85f).roundToInt(), (bottom - badgePx * 0.7f).roundToInt()) },
    ) { color, stroke ->
        val inset = size.minDimension * 0.3f
        val a = Offset(inset, inset)
        val b = Offset(size.width - inset, size.height - inset)
        val head = size.minDimension * 0.2f
        drawLine(color, a, b, stroke, StrokeCap.Round)
        drawLine(color, b, b - Offset(head, 0f), stroke, StrokeCap.Round)
        drawLine(color, b, b - Offset(0f, head), stroke, StrokeCap.Round)
    }
}

/** A pencil drawn diagonally, point at the bottom left: the customise badge. */
internal fun DrawScope.drawPencil(color: Color, stroke: Float) {
    val d = size.minDimension
    // Along the pencil (towards the point) and across it.
    val along = Offset(-0.7071f, 0.7071f)
    val across = Offset(0.7071f, 0.7071f)
    val half = d * 0.07f
    val back = Offset(d * 0.68f, d * 0.32f)
    val shoulder = back + along * (d * 0.36f)
    val tip = back + along * (d * 0.5f)
    val a1 = back + across * half
    val a2 = back - across * half
    val b1 = shoulder + across * half
    val b2 = shoulder - across * half
    drawLine(color, a1, b1, stroke, StrokeCap.Round)
    drawLine(color, a2, b2, stroke, StrokeCap.Round)
    drawLine(color, a1, a2, stroke, StrokeCap.Round)
    drawLine(color, b1, tip, stroke, StrokeCap.Round)
    drawLine(color, b2, tip, stroke, StrokeCap.Round)
}

internal val EditBadgeSize = 30.dp

/** A filled circle with a thin ring in the page colour, so it stands out from any tile; [glyph] draws on it. */
@Composable
internal fun EditBadge(
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    glyph: DrawScope.(color: Color, stroke: Float) -> Unit,
) {
    val colors = Metro.colors
    Box(
        modifier
            .size(EditBadgeSize)
            .background(colors.foreground, CircleShape)
            .border(2.dp, colors.background, CircleShape)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = label, role = Role.Button, onClick = onClick) else Modifier)
            .semantics { contentDescription = label }
            .drawBehind { glyph(colors.background, 1.5.dp.toPx()) },
    )
}

/** The outline of the footprint a tile being resized takes on release, [placement] in grid cells. */
@Composable
internal fun ResizeGhost(placement: Placement, cellPx: Float, gapPx: Float) {
    val colors = Metro.colors
    val density = LocalDensity.current
    Box(
        Modifier
            .offset { IntOffset((placement.x * cellPx).roundToInt(), (placement.y * cellPx).roundToInt()) }
            .size(
                with(density) { (placement.width * cellPx - gapPx).toDp() },
                with(density) { (placement.height * cellPx - gapPx).toDp() },
            )
            .background(colors.foreground.copy(alpha = 0.12f))
            .border(2.dp, colors.foreground),
    )
}

/** Draws a tile according to its kind. */
@Composable
private fun TileBody(
    tile: ResolvedTile,
    live: LiveContent?,
    flipped: Boolean,
    monochromeIcons: Boolean,
    icons: IconCache,
    cell: Dp,
    folderOpen: Boolean,
    editing: Boolean,
    onWidgetLongPress: () -> Unit,
    onNoteTick: ((Int) -> Unit)? = null,
    onOpenApp: ((AppInfo, Rect?) -> Unit)? = null,
    onExpand: (() -> Unit)? = null,
    appNews: (AppInfo) -> AppNotifications? = { null },
    showNewsContent: Boolean = false,
) {
    when (tile.spec.content) {
        is TileContent.App -> tile.app?.let {
            val look = remember(tile.spec) { TileLooks.shown(tile.spec) }
            TileFace(it, tile.spec.size, live, flipped, monochromeIcons, icons, cell, look, tile.spec.image, tile.spec.icon)
        }
        is TileContent.Shortcut -> ShortcutTile(tile, cell, icons, monochromeIcons)
        is TileContent.Widget -> WidgetTile(tile, cell, editing, onWidgetLongPress)
        TileContent.Weather -> WeatherTile(tile, cell, flipped)
        TileContent.Photos -> PhotosTile(tile, cell, flipped)
        TileContent.People -> PeopleTile(tile, cell, flipped)
        is TileContent.QuickSetting -> QuickSettingTile(tile, cell)
        is TileContent.Action -> ActionTile(tile, cell, icons, monochromeIcons)
        TileContent.Assistant -> AssistantTile(tile, live as? LiveContent.Assistant, flipped, monochromeIcons, icons, cell)
        is TileContent.Folder -> FolderTile(tile, cell, icons, monochromeIcons, folderOpen)
        TileContent.Me -> MeTile(tile, live as? LiveContent.Me, flipped, monochromeIcons, icons, cell)
        TileContent.Tracking -> TrackingTile(tile, live as? LiveContent.Tracking, monochromeIcons, icons, cell, editing)
        is TileContent.Feed -> {
            val context = LocalContext.current
            val unlocked by remember { (context.applicationContext as MetroApplication).purchases.quickTilesUnlocked }
                .collectAsStateWithLifecycle()
            FeedTile(tile, tile.spec.content.urls, cell, flipped, unlocked)
        }
        is TileContent.LayoutSwitch -> LayoutSwitchTile(tile, cell)
        is TileContent.UsedApps -> UsedAppsTile(
            tile, cell, icons, monochromeIcons, onOpenApp.takeIf { !editing }, onExpand.takeIf { !editing },
            notifications = appNews,
            showContent = showNewsContent,
            flipped = flipped,
        )
        is TileContent.Tool -> ToolFace(tile, rememberTileMetrics(cell), icons, folderOpen, onNoteTick.takeIf { !editing })
    }
}

/** What tapping a tile does, by kind. */
private fun activateTile(
    context: android.content.Context,
    tile: ResolvedTile,
    bounds: Rect?,
    launcher: AppLauncher,
    defaults: DefaultApps,
    state: StartState,
    quickUnlocked: Boolean,
    lemmyApp: String?,
    weatherApp: String?,
    searchEngine: io.github.danielphingston.metro.data.SearchEngine,
) {
    when (val content = tile.spec.content) {
        is TileContent.App -> tile.app?.let { launcher.launch(it, bounds) }
        is TileContent.Shortcut -> when (val layoutSwitch = LayoutShortcuts.asLayoutSwitch(context, content)) {
            // One of Metro's own layout shortcuts pinned before this was handled: switch in place.
            is TileContent.LayoutSwitch -> LayoutSwitchTiles.activate(context, layoutSwitch)
            else -> launcher.open(bounds) { screenBounds, options ->
                ShortcutTiles.launch(context, content, screenBounds, options)
            }
        }
        // A hosted widget handles its own taps; a tile whose widget is gone offers to set it up again.
        is TileContent.Widget -> if (WidgetTiles.providerInfo(context, content.appWidgetId) == null) state.restoringWidgetId = tile.spec.id
        TileContent.Weather -> WeatherTiles.intent(context, weatherApp, searchEngine)?.let { launcher.start(it, bounds) }
        TileContent.Photos -> PhotosTiles.intent(context, defaults)?.let { launcher.start(it, bounds) }
        TileContent.People -> PeopleTiles.intent(context)?.let { launcher.start(it, bounds) }
        is TileContent.QuickSetting -> QuickSettingTiles.activate(context, content.kind, quickUnlocked)
            .takeIf { it.isNotEmpty() }
            ?.let { intents -> QuickSettingTiles.open(context, content.kind, intents, bounds, launcher) }
        is TileContent.Action -> launcher.open(bounds) { screenBounds, options -> content.target.open(context, screenBounds, options) }
        TileContent.Assistant -> when {
            !quickUnlocked -> android.widget.Toast.makeText(context, "unlock to use", android.widget.Toast.LENGTH_SHORT).show()
            tile.app != null -> launcher.launch(tile.app, bounds)
            else -> launcher.start(SettingsActivity.intent(context, SettingsPage.TILES, anchor = "assistant"), bounds)
        }
        is TileContent.Folder -> state.toggleFolder(tile.spec.id)
        TileContent.Me -> MeTiles.activate(context, bounds, launcher)
        TileContent.Tracking -> if (quickUnlocked) {
            TrackingTiles.activate(context, bounds, launcher)
        } else {
            android.widget.Toast.makeText(context, "unlock to use", android.widget.Toast.LENGTH_SHORT).show()
        }
        is TileContent.LayoutSwitch -> LayoutSwitchTiles.activate(context, content)
        // Opens in place like a folder; other tool tiles are handled by ToolTaps before this. Ink is
        // Metro Plus: while it is locked the tile says so, like the other Metro Plus tiles.
        is TileContent.Notes -> if (content.style == io.github.danielphingston.metro.data.NoteStyle.INK && !quickUnlocked) {
            android.widget.Toast.makeText(context, "unlock to use", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            state.toggleFolder(tile.spec.id)
        }
        // A small most used apps tile opens like a folder with all its apps; a larger one's apps take their own taps.
        is TileContent.UsedApps -> if (opensWhole(tile) && usedAppsOverflow(tile).isNotEmpty()) state.toggleFolder(tile.spec.id)
        is TileContent.Tool -> Unit
        is TileContent.Feed -> if (quickUnlocked) {
            FeedTiles.open(context, tile.spec.id, content, lemmyApp) { intent -> launcher.start(intent, bounds) }
        } else {
            android.widget.Toast.makeText(context, "unlock to use", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

/** Menu for tiles that don't come from the app list. */
@Composable
private fun AddTileMenu(
    onLiveTiles: () -> Unit,
    onWidgets: () -> Unit,
    onQuickSettings: () -> Unit,
    onDismiss: () -> Unit,
    onLayouts: () -> Unit,
    onSettings: () -> Unit,
) {
    MetroFlyout(onDismiss) {
        MetroMenu(
            items = listOf(
                "metro tiles" to onLiveTiles,
                "metro plus" to onQuickSettings,
                "widgets" to onWidgets,
                "layouts" to onLayouts,
                // Metro's own settings, also reachable from here rather than only the app drawer.
                "settings" to onSettings,
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        )
    }
}

/** A thin circle under the tiles holding a hairline glyph; kept quiet so the tiles stay the focus. */
@Composable
private fun RoundGlyphButton(
    label: String,
    accent: Boolean,
    onClick: () -> Unit,
    glyph: DrawScope.(color: Color, stroke: Float) -> Unit,
) {
    val color = if (accent) Metro.colors.accent else Metro.colors.foreground.copy(alpha = 0.6f)
    Box(
        Modifier
            .size(40.dp)
            .metroTilt()
            .border(1.5.dp, color, CircleShape)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .drawBehind { glyph(color, 1.5.dp.toPx()) },
    )
}

/** Circled plus that opens [AddTileMenu]. */
@Composable
private fun AddTileButton(accent: Boolean, onClick: () -> Unit) = RoundGlyphButton("add a tile", accent, onClick) { color, stroke ->
    val c = size.width / 2
    val arm = size.width * 0.18f
    drawLine(color, Offset(c - arm, c), Offset(c + arm, c), stroke, StrokeCap.Round)
    drawLine(color, Offset(c, c - arm), Offset(c, c + arm), stroke, StrokeCap.Round)
}

/** Circled magnifier that opens the search overlay. */
@Composable
private fun SearchButton(accent: Boolean, onClick: () -> Unit) = RoundGlyphButton("search", accent, onClick) { color, _ ->
    inset(size.width * 0.28f) { drawMagnifier(color) }
}

/** The circled arrow under the tiles that opens the app list. */
@Composable
private fun AllAppsArrow(accent: Boolean, onClick: () -> Unit) = RoundGlyphButton("all apps", accent, onClick) { color, stroke ->
    val y = size.height / 2
    val l = size.width * 0.3f
    val r = size.width * 0.7f
    val head = size.width * 0.15f
    drawLine(color, Offset(l, y), Offset(r, y), stroke, StrokeCap.Round)
    drawLine(color, Offset(r, y), Offset(r - head, y - head), stroke, StrokeCap.Round)
    drawLine(color, Offset(r, y), Offset(r - head, y + head), stroke, StrokeCap.Round)
}

