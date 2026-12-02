package io.github.danielphingston.metro.ui.tiles

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import io.github.danielphingston.metro.data.AppInfo
import io.github.danielphingston.metro.data.AppKey
import io.github.danielphingston.metro.data.IconCache
import io.github.danielphingston.metro.data.TileSize
import io.github.danielphingston.metro.data.UsedAppsRules
import io.github.danielphingston.metro.data.UsedSlot
import io.github.danielphingston.metro.live.AppNotifications
import io.github.danielphingston.metro.ui.ResolvedTile
import io.github.danielphingston.metro.ui.components.FlatInMotion
import io.github.danielphingston.metro.ui.components.LocalMotion
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.components.flatWhileMoving
import io.github.danielphingston.metro.ui.components.metroTilt
import io.github.danielphingston.metro.ui.start.AppIcon
import io.github.danielphingston.metro.ui.start.FlipCard
import io.github.danielphingston.metro.ui.start.LocalTurnstile
import io.github.danielphingston.metro.ui.start.TileLabel
import io.github.danielphingston.metro.ui.start.turnstile
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType
import io.github.danielphingston.metro.ui.theme.tileSurface
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A most used apps tile: the ranked apps ([ResolvedTile.children], see [UsedAppsRules.rank]) laid
 * out by [UsedAppsRules.pack], each at its child's size (larger with "grow with use"). Each app is
 * a small tile of its own: it tilts under the finger, swings on its own in a launch, glides to a
 * new place when the order changes, and flips to its notifications when [flipped] turns on (one app
 * at a time, taking turns). A quick tap on an app opens it ([onOpen]); the plus, when not
 * everything fits, shows the rest ([onExpand]) the way a folder opens. A small tile is too small
 * to aim at one app: it looks the same, but a tap anywhere opens it like a folder with all its apps
 * ([opensWhole]; Start's tap on the tile does it, and tilts the tile as one). A hold still picks the tile up for edit mode and a drag still scrolls start. With
 * nothing ranked yet it says how it fills up.
 *
 * The tile's own surface and name swing as one element, so the caller must not swing the whole
 * tile as well, or the apps would turn twice.
 */
@Composable
fun UsedAppsTile(
    tile: ResolvedTile,
    cellSize: Dp,
    icons: IconCache,
    monochrome: Boolean,
    /** Opens an app from its icon; null in edit mode and previews, where a tap belongs to the tile. */
    onOpen: ((AppInfo, Rect?) -> Unit)? = null,
    /** Shows the apps that didn't fit; null where the tile can't open (edit mode, previews). */
    onExpand: (() -> Unit)? = null,
    /** An app's notifications, from the same listener app tiles use; none without notification access. */
    notifications: (AppInfo) -> AppNotifications? = { null },
    /** Whether a back face may show what a notification says, as on app tiles. */
    showContent: Boolean = false,
    /** Start's flip ticker for this tile: each time it turns on, the next app with news shows it. */
    flipped: Boolean = false,
) {
    val m = rememberTileMetrics(cellSize)
    val (columns, rows) = UsedAppsRules.grid(tile.spec.width, tile.spec.height)
    val small = opensWhole(tile)
    val apps = tile.children.mapNotNull { child -> child.app?.let { it to child.spec.size } }
    // A small tile opens as a whole (a tap on the tile itself); its apps and plus take no taps.
    val openApp = onOpen.takeIf { !small }
    val layout = remember(apps.map { it.second }, columns, rows) { UsedAppsRules.pack(columns, rows, apps.map { it.second }) }
    val turnstile = LocalTurnstile.current
    // Which app shows its back: taking turns among the apps with news, one per flip of the tile.
    val withNews = apps.filter { (notifications(it.first)?.count ?: 0) > 0 }.map { it.first.key }
    var showing by remember { mutableStateOf<AppKey?>(null) }
    val currentNews by rememberUpdatedState(withNews)
    LaunchedEffect(flipped) {
        if (flipped) showing = UsedAppsRules.nextFlip(currentNews, showing)
    }
    // Apps that arrive after the tile is first drawn grow in; the first draw shows them at rest.
    var drawn by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { drawn = true }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().turnstile(turnstile, tile.spec.id to "face").tileSurface()) {
            if (!small) TileLabel(tile.label, m, Modifier.align(Alignment.BottomStart))
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(
                start = m.dp(4f), end = m.dp(4f), top = m.dp(4f),
                // Room for the name under the grid; a small tile has none.
                bottom = if (small) m.dp(4f) else m.dp(24f),
            ),
            contentAlignment = Alignment.TopCenter,
        ) {
            val slot = min(maxWidth / columns, maxHeight / rows)
            if (apps.isEmpty()) {
                if (small) {
                    // No room for words: empty slots show what the tile is.
                    Box(Modifier.size(slot * columns, slot * rows)) {
                        for (y in 0 until rows) for (x in 0 until columns) {
                            Box(Modifier.offset(slot * x, slot * y).size(slot).padding(slot * 0.06f).background(SlotColor))
                        }
                    }
                } else {
                    MetroText(
                        "apps you open show here",
                        MetroType.style(m.text(12f)),
                        color = Metro.colors.onAccent.copy(alpha = 0.8f),
                        maxLines = 3,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = m.dp(6f)),
                    )
                }
                return@BoxWithConstraints
            }
            Box(Modifier.size(slot * columns, slot * rows)) {
                layout.slots.forEachIndexed { i, place ->
                    if (place == null) return@forEachIndexed
                    val app = apps[i].first
                    key(app.key) {
                        val news = notifications(app)?.takeIf { it.count > 0 }
                        UsedAppIcon(
                            app, place, slot, icons, monochrome, openApp,
                            news = news,
                            showContent = showContent,
                            showBack = flipped && news != null && showing == app.key,
                            growIn = drawn,
                        )
                    }
                }
                layout.plus?.let { MoreApps(tile.spec.id, it, slot, layout.overflow.size, onExpand.takeIf { !small }) }
            }
        }
    }
}

/** Whether a most used apps tile opens as a whole on a tap: a small one, too small to aim at an app. */
fun opensWhole(tile: ResolvedTile): Boolean = tile.spec.size == TileSize.SMALL && tile.spec.span == null

/**
 * What an open most used apps tile shows below itself, in rank order: the apps it had no room
 * for, or every app for a small tile, whose own apps take no taps ([opensWhole]).
 */
fun usedAppsOverflow(tile: ResolvedTile): List<AppInfo> {
    val apps = tile.children.mapNotNull { child -> child.app?.let { it to child.spec.size } }
    if (opensWhole(tile)) return apps.map { it.first }
    val (columns, rows) = UsedAppsRules.grid(tile.spec.width, tile.spec.height)
    return UsedAppsRules.pack(columns, rows, apps.map { it.second }).overflow.map { apps[it].first }
}

/**
 * The band an open most used apps tile shows below itself: the apps that didn't fit, one cell
 * each, in rank order. They drop out of the tile one after another, tilt, swing in a launch and
 * show how many notifications wait. A tap opens the app; the band sits in the tile grid's coordinates.
 */
@Composable
fun UsedAppsPanel(
    apps: List<AppInfo>,
    columns: Int,
    cell: Dp,
    gap: Dp,
    icons: IconCache,
    monochrome: Boolean,
    onOpen: (AppInfo, Rect?) -> Unit,
    modifier: Modifier = Modifier,
    notifications: (AppInfo) -> AppNotifications? = { null },
) {
    val turnstile = LocalTurnstile.current
    val motion = LocalMotion.current
    val m = rememberTileMetrics(cell)
    Box(modifier.size(cell * columns - gap, cell * ((apps.size + columns - 1) / columns) - gap)) {
        apps.forEachIndexed { i, app ->
            key(app.key) {
                val bounds = remember { arrayOfNulls<LayoutCoordinates>(1) }
                val open = { onOpen(app, bounds[0]?.takeIf { it.isAttached }?.boundsInRoot()) }
                val row = i / columns
                val appear = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    delay(UsedAppsRules.appearDelayMs(i).toLong() * motion.duration(100) / 100)
                    appear.animateTo(1f, tween(motion.duration(UsedAppsRules.APPEAR_MS), easing = FastOutSlowInEasing))
                }
                val count = notifications(app)?.count ?: 0
                Box(
                    Modifier
                        .offset(cell * (i % columns), cell * row)
                        .size(cell - gap)
                        // Slides down out of the tile above, the rows further down a little further.
                        .graphicsLayer {
                            val p = appear.value
                            translationY = -(1f - p) * (row + 1) * size.height * 0.5f
                            alpha = p
                            flatWhileMoving(FlatInMotion.between(p))
                        }
                        .turnstile(turnstile, app.key to "more")
                        .metroTilt()
                        .tileSurface()
                        .onGloballyPositioned { bounds[0] = it }
                        .semantics(mergeDescendants = true) {
                            contentDescription = if (count > 0) "${app.label}, $count new" else app.label
                            role = Role.Button
                            onClick(label = "open ${app.label}") { open(); true }
                        }
                        .pointerInput(app.key) { detectQuickTap { open() } },
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(app, icons, cell * 0.5f, monochrome)
                    if (count > 0) {
                        MetroText(
                            count.coerceAtMost(99).toString(),
                            MetroType.style(m.text(14f)),
                            color = Metro.colors.onAccent,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(end = m.dp(6f), bottom = m.dp(4f)),
                        )
                    }
                }
            }
        }
    }
}

private val SlotColor = Color.White.copy(alpha = 0.12f)

/** The plus in the last slot: how many more apps there are, opened like a folder. */
@Composable
private fun MoreApps(tileId: Long, place: UsedSlot, slot: Dp, count: Int, onExpand: (() -> Unit)?) {
    val expand by rememberUpdatedState(onExpand)
    Box(
        Modifier
            .offset(slot * place.x, slot * place.y)
            .size(slot)
            .padding(slot * 0.06f)
            .turnstile(LocalTurnstile.current, tileId to "plus")
            .metroTilt(enabled = onExpand != null)
            .background(SlotColor)
            .semantics(mergeDescendants = true) {
                contentDescription = "$count more apps"
                if (onExpand != null) {
                    role = Role.Button
                    onClick(label = "show $count more apps") { expand?.invoke(); true }
                }
            }
            .then(if (onExpand == null) Modifier else Modifier.pointerInput(Unit) { detectQuickTap { expand?.invoke() } }),
        contentAlignment = Alignment.Center,
    ) {
        MetroText("+", MetroType.style((slot.value * 0.5f).sp), color = Color.White, maxLines = 1)
    }
}

/** A tap that ends within the long-press time; a hold or a drag is left to the tile and start. */
private suspend fun PointerInputScope.detectQuickTap(onTap: () -> Unit) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() } ?: return@awaitEachGesture
    up.consume()
    onTap()
}

/**
 * One app in the tile, a small tile of its own: it glides when its place changes, grows in when it
 * is new ([growIn]), tilts when pressed, swings on its own in a launch and flips to [news].
 * Every motion draws its text flat into a layer while it moves, as Start's tiles do.
 */
@Composable
private fun UsedAppIcon(
    app: AppInfo,
    place: UsedSlot,
    slot: Dp,
    icons: IconCache,
    monochrome: Boolean,
    onOpen: ((AppInfo, Rect?) -> Unit)?,
    news: AppNotifications?,
    showContent: Boolean,
    showBack: Boolean,
    growIn: Boolean,
) {
    val open by rememberUpdatedState(onOpen)
    val motion = LocalMotion.current
    val density = LocalDensity.current
    val bounds = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val width = slot * place.size.width
    val height = slot * place.size.height
    // The place is read in the layout phase only: a glide moves the app without recomposing it.
    val target = with(density) { IntOffset((slot * place.x).roundToPx(), (slot * place.y).roundToPx()) }
    val position = remember { Animatable(target, IntOffset.VectorConverter) }
    LaunchedEffect(target) {
        if (position.value != target) position.animateTo(target, tween(motion.duration(UsedAppsRules.APPEAR_MS), easing = FastOutSlowInEasing))
    }
    val grow = remember { Animatable(if (growIn) 0f else 1f) }
    LaunchedEffect(Unit) { if (grow.value < 1f) grow.animateTo(1f, tween(motion.duration(UsedAppsRules.APPEAR_MS), easing = FastOutSlowInEasing)) }
    Box(
        Modifier
            .offset { position.value }
            .size(width, height)
            .padding(slot * 0.06f)
            .graphicsLayer {
                val g = grow.value
                scaleX = 0.6f + 0.4f * g
                scaleY = 0.6f + 0.4f * g
                alpha = g
                flatWhileMoving(FlatInMotion.between(g))
            }
            .turnstile(LocalTurnstile.current, app.key)
            .metroTilt(enabled = onOpen != null)
            .onGloballyPositioned { bounds[0] = it }
            .semantics(mergeDescendants = true) {
                contentDescription = if (news != null) "${app.label}, ${news.count} new" else app.label
                if (onOpen != null) {
                    role = Role.Button
                    onClick(label = "open ${app.label}") { open?.invoke(app, bounds[0]?.takeIf { it.isAttached }?.boundsInRoot()); true }
                }
            }
            .then(
                if (onOpen == null) {
                    Modifier
                } else {
                    Modifier.pointerInput(app.key) {
                        detectQuickTap { open?.invoke(app, bounds[0]?.takeIf { it.isAttached }?.boundsInRoot()) }
                    }
                },
            ),
    ) {
        val face = min(width, height)
        FlipCard(
            showBack = showBack,
            background = SlotColor,
            // A larger icon grows with the shorter side of its slot, as on an app tile of that size.
            front = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { AppIcon(app, icons, face * 0.6f, monochrome) } },
            back = { news?.let { NewsBack(app, place.size, it, showContent, face, icons, monochrome) } },
        )
    }
}

/**
 * The back of an app in the tile: how many notifications wait, and on a larger app with content
 * allowed, who the latest is from. Sized to the slot, not the font scale, like a tile's text.
 */
@Composable
private fun NewsBack(app: AppInfo, size: TileSize, news: AppNotifications, showContent: Boolean, face: Dp, icons: IconCache, monochrome: Boolean) {
    val density = LocalDensity.current
    val white = Metro.colors.onAccent
    val count = news.count.coerceAtMost(99).toString()
    val preview = news.previews.firstOrNull()?.takeIf { showContent && size != TileSize.SMALL }
    Box(Modifier.fillMaxSize().padding(face * 0.08f)) {
        if (preview != null) {
            val line = with(density) { (face * 0.14f).toSp() }
            MetroText(
                preview.title.ifBlank { preview.text },
                MetroType.style(line, FontWeight.SemiBold),
                color = white,
                maxLines = 2,
                modifier = Modifier.align(Alignment.TopStart),
            )
        }
        Row(
            Modifier.align(if (preview != null) Alignment.BottomEnd else Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(app, icons, face * 0.28f, monochrome)
            Spacer(Modifier.width(face * 0.04f))
            MetroText(count, MetroType.style(with(density) { (face * 0.3f).toSp() }), color = white, maxLines = 1)
        }
    }
}
