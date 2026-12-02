package io.github.danielphingston.metro.ui.tiles

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.min
import io.github.danielphingston.metro.data.AppInfo
import io.github.danielphingston.metro.data.IconCache
import io.github.danielphingston.metro.data.TileSize
import io.github.danielphingston.metro.data.UsedAppsRules
import io.github.danielphingston.metro.ui.ResolvedTile
import io.github.danielphingston.metro.ui.components.MetroText
import io.github.danielphingston.metro.ui.start.AppIcon
import io.github.danielphingston.metro.ui.start.TileLabel
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroType
import io.github.danielphingston.metro.ui.theme.tileSurface
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A most used apps tile: a grid of app icons, picked when it is drawn ([ResolvedTile.children],
 * see [UsedAppsRules.rank]). A quick tap on an icon opens that app ([onOpen]); a hold still picks
 * the tile up for edit mode and a drag still scrolls start. It never flips, so it costs nothing
 * between redraws. With nothing ranked yet it says how it fills up.
 */
@Composable
fun UsedAppsTile(
    tile: ResolvedTile,
    cellSize: Dp,
    icons: IconCache,
    monochrome: Boolean,
    /** Opens an app from its icon; null in edit mode and previews, where a tap belongs to the tile. */
    onOpen: ((AppInfo, Rect?) -> Unit)? = null,
) {
    val m = rememberTileMetrics(cellSize)
    val (columns, rows) = UsedAppsRules.grid(tile.spec.width, tile.spec.height)
    val small = tile.spec.size == TileSize.SMALL && tile.spec.span == null
    val apps = tile.children.mapNotNull { it.app }.take(UsedAppsRules.shown(tile.spec))
    Box(Modifier.fillMaxSize().tileSurface()) {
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
                    Column {
                        repeat(rows) {
                            Row {
                                repeat(columns) {
                                    Box(Modifier.size(slot).padding(slot * 0.06f).background(Color.White.copy(alpha = 0.12f)))
                                }
                            }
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
            Column {
                apps.chunked(columns).forEach { row ->
                    Row {
                        row.forEach { app -> UsedAppIcon(app, slot, icons, monochrome, onOpen) }
                    }
                }
            }
        }
        if (!small) TileLabel(tile.label, m, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun UsedAppIcon(app: AppInfo, slot: Dp, icons: IconCache, monochrome: Boolean, onOpen: ((AppInfo, Rect?) -> Unit)?) {
    val open by rememberUpdatedState(onOpen)
    val bounds = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        Modifier
            .size(slot)
            .padding(slot * 0.06f)
            .background(Color.White.copy(alpha = 0.12f))
            .onGloballyPositioned { bounds[0] = it }
            .semantics(mergeDescendants = true) {
                contentDescription = app.label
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
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            // Up within the long-press time and without moving: a tap on this app.
                            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation() }
                                ?: return@awaitEachGesture
                            val action = open ?: return@awaitEachGesture
                            up.consume()
                            action(app, bounds[0]?.takeIf { it.isAttached }?.boundsInRoot())
                        }
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(app, icons, slot * 0.6f, monochrome)
    }
}
