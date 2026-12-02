package io.github.danielphingston.metro

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.danielphingston.metro.data.AppInfo
import io.github.danielphingston.metro.data.AppKey
import io.github.danielphingston.metro.data.IconCache
import io.github.danielphingston.metro.data.LauncherSettings
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.ThemeMode
import io.github.danielphingston.metro.data.TileContent
import io.github.danielphingston.metro.data.TileSize
import io.github.danielphingston.metro.data.TileSpec
import io.github.danielphingston.metro.data.ToolLabels
import io.github.danielphingston.metro.data.UsedAppsMode
import io.github.danielphingston.metro.data.UsedAppsRules
import io.github.danielphingston.metro.live.AppNotifications
import io.github.danielphingston.metro.live.NotificationPreview
import io.github.danielphingston.metro.ui.UsedAppsGroup
import io.github.danielphingston.metro.ui.tiles.UsedAppsPanel
import io.github.danielphingston.metro.ui.tiles.UsedAppsTile
import io.github.danielphingston.metro.ui.ResolvedTile
import io.github.danielphingston.metro.ui.applist.AppListContent
import io.github.danielphingston.metro.ui.applist.appListRows
import io.github.danielphingston.metro.ui.settings.AppListPage
import io.github.danielphingston.metro.ui.settings.DefaultHomeContent
import io.github.danielphingston.metro.ui.settings.HomeStep
import io.github.danielphingston.metro.ui.start.UsedAppsSettings
import io.github.danielphingston.metro.ui.theme.Metro
import io.github.danielphingston.metro.ui.theme.MetroTheme
import io.github.danielphingston.metro.ui.tiles.ToolFace
import io.github.danielphingston.metro.ui.tiles.rememberTileMetrics
import io.github.danielphingston.metro.ui.usedAppChild
import org.junit.Rule
import io.github.danielphingston.metro.ui.start.TileCustomiseSheet
import io.github.danielphingston.metro.data.TileOptions
import io.github.danielphingston.metro.ui.start.ToolSettings
import androidx.compose.ui.test.onNodeWithText
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The most used apps tile at each size and empty, the app list with its "most used" group, the
 * tile's settings with and without usage access, the app list setting, and the default home ask.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1100dp-xxhdpi", application = android.app.Application::class)
class UsedAppsScreenshotTest {
    @get:Rule
    val rule = createComposeRule()

    private val names = listOf(
        "Maps", "WhatsApp", "Gmail", "Spotify", "Camera", "Photos", "Chrome", "Notes",
        "Phone", "Messages", "Calendar", "Clock", "Drive", "Files", "Music", "Weather",
    )

    private fun app(label: String) = AppInfo(
        key = AppKey("com.example.${label.lowercase()}", "Main", 0),
        label = label,
        user = Process.myUserHandle(),
        component = android.content.ComponentName("com.example.${label.lowercase()}", "Main"),
        isUninstallable = true,
        loadIcon = { _, _ -> AdaptiveIconDrawable(ColorDrawable(0xFF444444.toInt()), GlyphDrawable(label), GlyphDrawable(label)) },
    )

    private val apps = names.map(::app)

    private fun capture(name: String, theme: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
        rule.setContent {
            MetroTheme(LauncherSettings(theme = theme)) {
                Box(Modifier.fillMaxSize().background(Metro.colors.background)) { content() }
            }
        }
        // Icons load on a background thread; give them time to arrive before the capture.
        repeat(20) {
            Thread.sleep(50)
            rule.waitForIdle()
        }
        rule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = ScreenshotOptions)
    }

    private class Item(
        val x: Int,
        val y: Int,
        val size: TileSize,
        val content: TileContent.UsedApps,
        val shown: List<AppInfo>,
        /** Each app's icon size, as "grow with use" gives it; small when null. */
        val grown: List<TileSize>? = null,
    )

    private fun tiles(name: String, theme: ThemeMode, items: List<Item>) {
        val icons = IconCache(RuntimeEnvironment.getApplication())
        capture(name, theme) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 40.dp)) {
                val gap = 4.dp
                val c = (maxWidth + gap) / 4
                items.forEachIndexed { i, item ->
                    val spec = TileSpec(i + 1L, item.size, item.content)
                    val children = item.shown.take(UsedAppsRules.MAX_APPS).mapIndexed { n, a -> usedAppChild(n, a, item.grown?.getOrNull(n) ?: TileSize.SMALL) }
                    val tile = ResolvedTile(spec, null, ToolLabels.label(item.content), children)
                    Box(Modifier.offset(c * item.x, c * item.y).size(c * item.size.width - gap, c * item.size.height - gap)) {
                        ToolFace(tile, rememberTileMetrics(c), icons, open = false)
                    }
                }
            }
        }
    }

    private val sizes = listOf(
        Item(0, 0, TileSize.WIDE, TileContent.UsedApps(UsedAppsMode.RECENT), apps),
        Item(0, 2, TileSize.MEDIUM, TileContent.UsedApps(UsedAppsMode.MOST_USED), apps.drop(3)),
        Item(2, 2, TileSize.SMALL, TileContent.UsedApps(UsedAppsMode.RECENT), apps.drop(6)),
        Item(3, 2, TileSize.SMALL, TileContent.UsedApps(UsedAppsMode.RECENT), emptyList()),
        Item(0, 4, TileSize.LARGE, TileContent.UsedApps(UsedAppsMode.MOST_USED), apps),
        // Nothing opened yet (a fresh install without usage access).
        Item(0, 8, TileSize.WIDE, TileContent.UsedApps(UsedAppsMode.RECENT), emptyList()),
    )

    private val S = TileSize.SMALL
    private val M = TileSize.MEDIUM

    // Grown by use: one app clearly on top in the large tile, two near the top in the wide one, and
    // more apps than fit, behind the plus.
    private val grown = listOf(
        Item(0, 0, TileSize.LARGE, TileContent.UsedApps(UsedAppsMode.MOST_USED, grow = true), apps, listOf(TileSize.WIDE, S, S, S, S)),
        Item(0, 4, TileSize.WIDE, TileContent.UsedApps(UsedAppsMode.MOST_USED, grow = true), apps.drop(2), listOf(M, S, M, S)),
        Item(0, 6, TileSize.WIDE, TileContent.UsedApps(UsedAppsMode.RECENT), apps.take(5)),
    )

    @Test
    fun grownTiles() = tiles("used_apps_grown", ThemeMode.DARK, grown)

    @Test
    fun overflowBand() = capture("used_apps_more") {
        val icons = IconCache(RuntimeEnvironment.getApplication())
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 40.dp)) {
            val gap = 4.dp
            val c = (maxWidth + gap) / 4
            UsedAppsPanel(
                apps = apps.drop(7),
                columns = 4,
                cell = c,
                gap = gap,
                icons = icons,
                monochrome = false,
                onOpen = { _, _ -> },
                notifications = { if (it.label == "Messages") AppNotifications(3, emptyList()) else null },
            )
        }
    }

    @Test
    fun anAppInsideFlipsToItsNotifications() = capture("used_apps_news") {
        val icons = IconCache(RuntimeEnvironment.getApplication())
        BoxWithConstraints(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 40.dp)) {
            val gap = 4.dp
            val c = (maxWidth + gap) / 4
            val spec = TileSpec(1, TileSize.WIDE, TileContent.UsedApps(UsedAppsMode.MOST_USED, grow = true))
            val sizes = listOf(M, S, S, S, S)
            val news = mapOf("WhatsApp" to AppNotifications(4, listOf(NotificationPreview("Ana", "on my way", 0))))
            val tile = ResolvedTile(spec, null, ToolLabels.label(spec.content as TileContent.Tool), apps.take(5).mapIndexed { n, a -> usedAppChild(n, a, sizes[n]) })
            Box(Modifier.size(c * 4 - gap, c * 2 - gap)) {
                UsedAppsTile(tile, c, icons, monochrome = false, notifications = { news[it.label] }, flipped = true)
            }
        }
    }

    @Test
    fun tileSizes() = tiles("used_apps_tiles", ThemeMode.DARK, sizes)

    @Test
    fun tileSizesLight() = tiles("used_apps_tiles_light", ThemeMode.LIGHT, sizes)

    @Test
    fun appListWithMostUsed() = capture("app_list_most_used") {
        val icons = IconCache(RuntimeEnvironment.getApplication())
        val sorted = apps.sortedBy { it.label.lowercase() }
        AppListContent(
            rows = appListRows(
                sorted, "", 100L * 24 * 60 * 60 * 1000,
                UsedAppsGroup(UsedAppsMode.MOST_USED, listOf(app("Maps"), app("WhatsApp"), app("Gmail"), app("Spotify"), app("Camera"))),
            ),
            listState = rememberLazyListState(),
            icons = icons,
            monochrome = true,
            query = "",
            onQueryChange = {},
            onSubmit = {},
            onLetterClick = {},
            onClick = { _, _ -> },
            onLongClick = { _, _ -> },
        )
    }

    @Test
    fun tileSettingsWithoutAccess() = capture("used_apps_settings_no_access") {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 40.dp)) {
            val c = TileContent.UsedApps(UsedAppsMode.RECENT)
            UsedAppsSettings(c, TileSpec(1, TileSize.WIDE, c), {}, access = false)
        }
    }

    @Test
    fun tileSettingsWithAccess() = capture("used_apps_settings_access") {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 40.dp)) {
            val c = TileContent.UsedApps(UsedAppsMode.MOST_USED, grow = true)
            UsedAppsSettings(c, TileSpec(1, TileSize.LARGE, c), {}, access = true)
        }
    }

    /** The whole customise sheet: the tile's own section and its surface, with no "show name" (it has no name on it). */
    @Test
    fun customiseSheet() {
        val c = TileContent.UsedApps(UsedAppsMode.MOST_USED)
        val spec = TileSpec(1, TileSize.MEDIUM, c)
        capture("customise_used_apps") {
            TileCustomiseSheet(
                spec = spec, options = TileOptions.available(spec), startTransparency = 0,
                onShowName = {}, onShowIcon = {}, onIconSource = {}, onPhoto = {}, onBackground = {},
                onColour = {}, onTransparency = {}, onWidgetSettings = null, onDismiss = {},
                tool = { ToolSettings(spec, onChange = {}, onData = {}, onChooseIcon = {}, onClearIcon = {}) },
            )
        }
        rule.onNodeWithText("Show name").assertDoesNotExist()
    }

    @Test
    fun appListSettingWithoutAccess() = capture("settings_app_list_most_used_no_access") {
        Column(Modifier.padding(start = 20.dp, end = 20.dp)) {
            AppListPage(LauncherSettings(appListMostUsed = true), SettingsRepository(RuntimeEnvironment.getApplication()), usageAccess = false)
        }
    }

    @Test
    fun defaultHomeAsk() = capture("default_home_ask") {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 40.dp)) {
            DefaultHomeContent(HomeStep.ASK, "One UI Home", "set as default home app", {}, {})
            Spacer(Modifier.height(40.dp))
            // Back from the request without Metro as home: the home app setting instead.
            DefaultHomeContent(HomeStep.SETTINGS, "One UI Home", "set as default home app", {}, {})
            Spacer(Modifier.height(40.dp))
            // Metro is home: nothing at all.
            DefaultHomeContent(HomeStep.DONE, null, "set as default home app", {}, {})
        }
    }

    /** Stand-in for a themed icon: the app's initial in a ring. */
    private class GlyphDrawable(label: String) : Drawable() {
        private val letter = label.take(1)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }

        override fun draw(canvas: Canvas) {
            val b = bounds
            val r = b.width() / 6f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r / 6f
            canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r, paint)
            paint.style = Paint.Style.FILL
            paint.textSize = r
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(letter, b.exactCenterX(), b.exactCenterY() + r / 3f, paint)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
