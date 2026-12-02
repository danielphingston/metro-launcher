package io.github.danielphingston.metro

import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import io.github.danielphingston.metro.data.LaunchStyle
import io.github.danielphingston.metro.ui.components.FlatInMotion
import io.github.danielphingston.metro.ui.components.flatWhileMoving
import io.github.danielphingston.metro.ui.start.Turnstile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Text that turns or scales is drawn flat into a layer only while it moves (so Skia keeps its
 * cached glyphs instead of rasterising every line again each frame), and the layer is gone at rest
 * (so a still screen draws exactly as before and holds no extra GPU memory).
 */
class FlatInMotionTest {
    @Test
    fun aMovingLayerIsOffscreenAndAStillOneIsNot() {
        val scope = GraphicsLayerScope()
        scope.flatWhileMoving(true)
        assertEquals(CompositingStrategy.Offscreen, scope.compositingStrategy)
        scope.flatWhileMoving(false)
        assertEquals(CompositingStrategy.Auto, scope.compositingStrategy)
    }

    @Test
    fun aFlipIsMovingOnlyBetweenItsFaces() {
        for (still in listOf(0f, 180f, -180f, 360f)) assertFalse("$still degrees is a face", FlatInMotion.flipping(still))
        for (moving in listOf(0.1f, 45f, 90f, 135f, 179.9f, -30f)) assertTrue("$moving degrees is mid flip", FlatInMotion.flipping(moving))
    }

    @Test
    fun aRunIsMovingOnlyBetweenItsEnds() {
        assertFalse(FlatInMotion.between(0f))
        assertFalse(FlatInMotion.between(1f))
        assertTrue(FlatInMotion.between(0.001f))
        assertTrue(FlatInMotion.between(0.5f))
        assertTrue(FlatInMotion.between(0.999f))
    }

    /**
     * Every launch style, in both directions: an element is flat before its swing starts and once it
     * has ended (an app opened over a launcher keeps no layers), and layered while it swings.
     */
    @Test
    fun turnstileElementsAreLayeredOnlyWhileTheySwing() {
        for (style in LaunchStyle.entries) {
            val spec = Turnstile.spec(style)
            for (startMs in listOf(0, Turnstile.STEP_MS * 3)) {
                assertFalse("$style before its start", FlatInMotion.between(spec.progress(startMs - 1f, startMs)))
                assertFalse("$style at its start", FlatInMotion.between(spec.progress(startMs.toFloat(), startMs)))
                assertFalse("$style at its end", FlatInMotion.between(spec.progress(startMs + spec.swingMs.toFloat(), startMs)))
                assertFalse("$style after its end", FlatInMotion.between(spec.progress(startMs + spec.swingMs + 1f, startMs)))
                assertTrue("$style mid swing", FlatInMotion.between(spec.progress(startMs + spec.swingMs / 2f, startMs)))
            }
        }
    }
}
