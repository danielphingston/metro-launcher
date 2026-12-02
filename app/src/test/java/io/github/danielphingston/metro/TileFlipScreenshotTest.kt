package io.github.danielphingston.metro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.ui.start.FlipCard
import io.github.danielphingston.metro.ui.theme.MetroTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A live tile caught part way through its flip, while it is drawn flat into a layer and turned
 * as one picture (see FlatInMotion): both faces' text must still look as it does drawn directly.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = MetroApplication::class)
class TileFlipScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private var back by mutableStateOf(false)

    private fun tile() {
        compose.setContent {
            MetroTheme(LauncherSettings()) {
                Box(Modifier.background(Color.Black).padding(24.dp)) {
                    Box(Modifier.size(200.dp, 200.dp)) {
                        FlipCard(
                            showBack = back,
                            background = Color(0xFF1BA1E2),
                            front = { BasicText("7:45\nWednesday", Modifier.padding(12.dp), TextStyle(color = Color.White, fontSize = 28.sp)) },
                            back = { BasicText("Alarm 6:30\nTomorrow", Modifier.padding(12.dp), TextStyle(color = Color.White, fontSize = 22.sp)) },
                        )
                    }
                }
            }
        }
    }

    private fun flipFor(millis: Long, name: String) {
        tile()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            back = true
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        // One frame to start the animation, then into it.
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(millis)
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = ScreenshotOptions)
    }

    /** About a third of the way: the front face, tipped back. */
    @Test
    fun frontTurningAway() = flipFor(200, "tile_flip_front_turning")

    /** Past half way: the back face, coming up. */
    @Test
    fun backComingUp() = flipFor(380, "tile_flip_back_coming")
}
