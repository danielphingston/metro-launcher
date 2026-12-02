package io.github.danielphingston.metro.ui.components

import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope

/**
 * Text that turns, tilts or scales frame by frame is drawn once into a flat offscreen texture,
 * and only that texture moves.
 *
 * Drawn straight to the screen, every frame of such a motion gives each line of text a new
 * transform. Skia caches the glyphs of a text blob for one scale, rotation and whole-pixel position
 * only, so every frame it throws each cached blob away and rasterises it again for the new transform
 * (GrTextBlobRedrawCoordinator::drawGlyphRunList, then internalRemove, on the RenderThread). A
 * launcher has a lot of text in motion at once: a page of tiles in the launch turnstile, the app
 * list while the pages swing, live tiles flipping all day. Metro 0.9.3 had an ANR with the
 * RenderThread in exactly that path on a device whose GPU Play reported as unresponsive.
 *
 * In an offscreen layer the text is drawn once, flat, and Skia's cache is reused; each frame then
 * only draws one textured quad with the new transform. At rest the layer is dropped again
 * ([CompositingStrategy.Auto]), so nothing stays in GPU memory between motions and nothing changes
 * in how a still screen is drawn.
 */
internal fun GraphicsLayerScope.flatWhileMoving(moving: Boolean) {
    compositingStrategy = FlatInMotion.strategy(moving)
}

internal object FlatInMotion {
    fun strategy(moving: Boolean): CompositingStrategy =
        if (moving) CompositingStrategy.Offscreen else CompositingStrategy.Auto

    /** A card flipping between faces at 0 and 180 degrees: moving anywhere in between. */
    fun flipping(degrees: Float): Boolean = degrees % 180f != 0f

    /** A layer between [from] and [to] of a run, exclusive: at either end it is still. */
    fun between(progress: Float, from: Float = 0f, to: Float = 1f): Boolean = progress > from && progress < to
}
