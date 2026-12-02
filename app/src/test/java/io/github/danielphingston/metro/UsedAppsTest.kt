package io.github.danielphingston.metro

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Process
import android.provider.Settings
import io.github.danielphingston.metro.ui.components.Motion
import io.github.danielphingston.metro.data.AppInfo
import io.github.danielphingston.metro.data.AppKey
import io.github.danielphingston.metro.data.AppUsage
import io.github.danielphingston.metro.data.DefaultApps
import io.github.danielphingston.metro.data.HistoryData
import io.github.danielphingston.metro.data.SafeStart
import io.github.danielphingston.metro.data.TileContent
import io.github.danielphingston.metro.data.TileJson
import io.github.danielphingston.metro.data.TileSize
import io.github.danielphingston.metro.data.TileSpan
import io.github.danielphingston.metro.data.TileSpec
import io.github.danielphingston.metro.data.UsageAccess
import io.github.danielphingston.metro.data.UsageEntry
import io.github.danielphingston.metro.data.UsageSnapshot
import io.github.danielphingston.metro.data.UsageSource
import io.github.danielphingston.metro.data.UsageStore
import io.github.danielphingston.metro.data.UsedAppsMode
import io.github.danielphingston.metro.data.UsedAppsLayout
import io.github.danielphingston.metro.data.UsedAppsRules
import io.github.danielphingston.metro.data.UsedSlot
import io.github.danielphingston.metro.ui.UsedAppsGroup
import io.github.danielphingston.metro.ui.onboarding.Onboarding
import io.github.danielphingston.metro.ui.start.TilePlacement
import io.github.danielphingston.metro.ui.applist.AppListRow
import io.github.danielphingston.metro.ui.applist.appListRows
import io.github.danielphingston.metro.ui.settings.DefaultHomeRules
import io.github.danielphingston.metro.ui.settings.HomeStep
import io.github.danielphingston.metro.ui.usedAppChild
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.danielphingston.metro.data.SettingsRepository
import io.github.danielphingston.metro.data.metroDataStore
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.robolectric.RuntimeEnvironment
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * The most used apps tile and the app list's "most used" group: what they rank, what survives a
 * restore and removed apps, when usage is read (and when it is not), and the default home ask.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UsedAppsTest {
    private val own = 0L
    private val work = 10L
    private val me = "io.github.danielphingston.metro"

    private fun app(name: String, serial: Long = own, installTime: Long = 0L) = AppInfo(
        key = AppKey("com.example.$name", "Main", serial),
        installTime = installTime,
        label = name,
        user = Process.myUserHandle(),
        component = ComponentName("com.example.$name", "Main"),
        isUninstallable = true,
        loadIcon = { _, _ -> throw UnsupportedOperationException() },
    )

    private fun key(name: String, serial: Long = own) = AppKey("com.example.$name", "Main", serial).serialize()

    private fun usage(vararg e: Pair<String, UsageEntry>) = UsageSnapshot(true, e.associate { (n, u) -> "com.example.$n" to u })

    private fun rank(mode: UsedAppsMode, apps: List<AppInfo>, usage: UsageSnapshot = UsageSnapshot(), history: HistoryData = HistoryData(), limit: Int = 16) =
        UsedAppsRules.rank(mode, apps, usage, history, own, me, limit).map { it.key.packageName.removePrefix("com.example.") + if (it.key.userSerial == work) "@work" else "" }

    // ---- Ranking ----

    @Test
    fun mostUsedRanksByTimeInTheAppThenLaunches() {
        val apps = listOf(app("mail"), app("maps"), app("chat"), app("notes"))
        val u = usage("mail" to UsageEntry(60_000, 5), "maps" to UsageEntry(600_000, 1), "chat" to UsageEntry(120_000, 9))
        val h = HistoryData(launchCounts = mapOf(key("notes") to 3))
        assertEquals(listOf("maps", "chat", "mail", "notes"), rank(UsedAppsMode.MOST_USED, apps, u, h))
        assertEquals(listOf("maps", "chat"), rank(UsedAppsMode.MOST_USED, apps, u, h, limit = 2))
    }

    @Test
    fun recentRanksByLastUseFromUsageOrMetroLaunches() {
        val apps = listOf(app("mail"), app("maps"), app("chat"))
        val u = usage("mail" to UsageEntry(1, 100), "maps" to UsageEntry(1, 300))
        // Opened from Metro just now: first at once, before the next usage read.
        val h = HistoryData(lastLaunched = mapOf(key("chat") to 500))
        assertEquals(listOf("chat", "maps", "mail"), rank(UsedAppsMode.RECENT, apps, u, h))
    }

    @Test
    fun withoutAccessOnlyMetroLaunchesCount() {
        val apps = listOf(app("mail"), app("maps"))
        val stale = UsageSnapshot(false, mapOf("com.example.maps" to UsageEntry(999_999, 999)))
        val h = HistoryData(launchCounts = mapOf(key("mail") to 2), lastLaunched = mapOf(key("mail") to 50))
        assertEquals(listOf("mail"), rank(UsedAppsMode.MOST_USED, apps, stale, h))
        assertEquals(listOf("mail"), rank(UsedAppsMode.RECENT, apps, stale, h))
        assertEquals(emptyList<String>(), rank(UsedAppsMode.RECENT, apps))
    }

    @Test
    fun usageCountsOnlyForTheOwnProfileAndNeverMetroItself() {
        val apps = listOf(app("mail", work), app("maps"), AppInfo(AppKey(me, "Main", own), "Metro", Process.myUserHandle(), ComponentName(me, "Main"), false, loadIcon = { _, _ -> throw UnsupportedOperationException() }))
        val u = UsageSnapshot(true, mapOf("com.example.mail" to UsageEntry(9_000, 9), "com.example.maps" to UsageEntry(10, 1), me to UsageEntry(99_999, 99)))
        // The work copy of mail has no usage of its own (usage is read for this profile only).
        assertEquals(listOf("maps"), rank(UsedAppsMode.MOST_USED, apps, u))
        val h = HistoryData(launchCounts = mapOf(key("mail", work) to 4))
        assertEquals(listOf("maps", "mail@work"), rank(UsedAppsMode.MOST_USED, apps, u, h))
    }

    @Test
    fun uninstalledDisabledAndRemovedProfileAppsAreNeverDrawn() {
        // Only "maps" is still installed and enabled. Usage, launch records and a cached ranking still
        // name an uninstalled app, a disabled one (not in the launcher's list) and a removed work profile's.
        val installed = listOf(app("maps"))
        val u = usage("gone" to UsageEntry(9_000, 9), "disabled" to UsageEntry(8_000, 8), "maps" to UsageEntry(10, 1))
        val h = HistoryData(
            launchCounts = mapOf(key("gone") to 5, key("chat", work) to 7, key("maps") to 1),
            lastLaunched = mapOf(key("gone") to 900, key("chat", work) to 800, key("disabled") to 700),
        )
        assertEquals(listOf("maps"), rank(UsedAppsMode.MOST_USED, installed, u, h))
        assertEquals(listOf("maps"), rank(UsedAppsMode.RECENT, installed, u, h))
        // Nothing installed at all: an empty tile, no crash.
        assertEquals(emptyList<String>(), rank(UsedAppsMode.MOST_USED, emptyList(), u, h))
    }

    @Test
    fun anAppWithTwoEntriesShowsOnce() {
        val second = AppInfo(AppKey("com.example.mail", "Compose", own), "mail compose", Process.myUserHandle(), ComponentName("com.example.mail", "Compose"), true, loadIcon = { _, _ -> throw UnsupportedOperationException() })
        val ranked = UsedAppsRules.rank(UsedAppsMode.MOST_USED, listOf(app("mail"), second), usage("mail" to UsageEntry(5, 5)), HistoryData(), own, me, 8)
        assertEquals(1, ranked.size)
    }

    @Test
    fun theTileDrawsItsAppsAsChildrenThatNeverMeetASavedTile() {
        val children = listOf(app("mail"), app("maps")).mapIndexed { i, a -> usedAppChild(i, a) }
        assertTrue(children.all { it.spec.id < 0 })
        assertEquals(children.size, children.map { it.spec.id }.toSet().size)
        assertEquals(listOf("mail", "maps"), children.map { it.label })
    }

    // ---- Sizes and packing ----

    @Test
    fun theGridFollowsTheTileAndTheLargestIconTakesHalfOfItAtMost() {
        assertEquals(2 to 2, UsedAppsRules.grid(1, 1))
        assertEquals(2 to 2, UsedAppsRules.grid(2, 2))
        assertEquals(4 to 2, UsedAppsRules.grid(4, 2))
        assertEquals(4 to 4, UsedAppsRules.grid(4, 4))
        assertEquals(4 to 4, UsedAppsRules.grid(6, 9))
        assertEquals(TileSize.SMALL, UsedAppsRules.largestIcon(2, 2))
        assertEquals(TileSize.MEDIUM, UsedAppsRules.largestIcon(4, 2))
        assertEquals(TileSize.WIDE, UsedAppsRules.largestIcon(4, 4))
        fun tile(size: TileSize) = TileSpec(1, size, TileContent.UsedApps())
        assertFalse(UsedAppsRules.canGrow(tile(TileSize.SMALL)))
        assertFalse(UsedAppsRules.canGrow(tile(TileSize.MEDIUM)))
        assertTrue(UsedAppsRules.canGrow(tile(TileSize.WIDE)))
        assertTrue(UsedAppsRules.canGrow(tile(TileSize.LARGE)))
        assertTrue(UsedAppsRules.canGrow(TileSpec(1, TileSize.SMALL, TileContent.UsedApps(), span = TileSpan(4, 3))))
    }

    @Test
    fun aClearlyTopAppGrowsLargestAndAppsNearTheTopGrowMedium() {
        val none = listOf<TileSize?>(null, null, null)
        // Two and a half times the next: the largest size; the rest are far below the top.
        assertEquals(listOf(TileSize.WIDE, TileSize.SMALL, TileSize.SMALL), UsedAppsRules.grownSizes(listOf(100, 40, 30), TileSize.WIDE, none))
        // No clear winner: the top and an app at 60% of it are medium.
        assertEquals(listOf(TileSize.MEDIUM, TileSize.MEDIUM, TileSize.SMALL), UsedAppsRules.grownSizes(listOf(100, 60, 10), TileSize.WIDE, none))
        // Any order: the weights, not the position, decide.
        assertEquals(listOf(TileSize.SMALL, TileSize.WIDE), UsedAppsRules.grownSizes(listOf(10, 100), TileSize.WIDE, listOf(null, null)))
        // A tile with room for medium at most never makes the top app larger.
        assertEquals(listOf(TileSize.MEDIUM, TileSize.SMALL), UsedAppsRules.grownSizes(listOf(100, 10), TileSize.MEDIUM, listOf(null, null)))
        // Nothing used yet, or no room to grow: all small.
        assertEquals(listOf(TileSize.SMALL, TileSize.SMALL), UsedAppsRules.grownSizes(listOf(0, 0), TileSize.WIDE, listOf(null, null)))
        assertEquals(listOf(TileSize.SMALL, TileSize.SMALL), UsedAppsRules.grownSizes(listOf(100, 60), TileSize.SMALL, listOf(null, null)))
        assertEquals(emptyList<TileSize>(), UsedAppsRules.grownSizes(emptyList(), TileSize.WIDE, emptyList()))
    }

    @Test
    fun sizesKeepTheirPlaceNearTheCutoffsSoTheyDontJump() {
        // 1.8 times the next: not enough to become the largest, enough to stay it.
        assertEquals(TileSize.MEDIUM, UsedAppsRules.grownSizes(listOf(100, 55), TileSize.WIDE, listOf(null, null))[0])
        assertEquals(TileSize.WIDE, UsedAppsRules.grownSizes(listOf(100, 55), TileSize.WIDE, listOf(TileSize.WIDE, null))[0])
        assertEquals(TileSize.MEDIUM, UsedAppsRules.grownSizes(listOf(100, 65), TileSize.WIDE, listOf(TileSize.WIDE, null))[0])
        // 45% of the top: not enough to become medium, enough to stay it.
        assertEquals(TileSize.SMALL, UsedAppsRules.grownSizes(listOf(100, 45), TileSize.WIDE, listOf(null, null))[1])
        assertEquals(TileSize.MEDIUM, UsedAppsRules.grownSizes(listOf(100, 45), TileSize.WIDE, listOf(null, TileSize.MEDIUM))[1])
        assertEquals(TileSize.SMALL, UsedAppsRules.grownSizes(listOf(100, 35), TileSize.WIDE, listOf(null, TileSize.MEDIUM))[1])
    }

    @Test
    fun weightsAreTimeInFrontWithAccessAndLaunchesWithout() {
        val apps = listOf(app("mail"), app("maps"), app("chat", work))
        val usage = UsageSnapshot(true, mapOf("com.example.mail" to UsageEntry(500, 1), "com.example.chat" to UsageEntry(900, 1)))
        val history = HistoryData(launchCounts = mapOf(key("maps") to 7, key("chat", work) to 3))
        // With access: time in front, own profile only; launches don't mix in.
        assertEquals(listOf(500L, 0L, 0L), UsedAppsRules.weights(apps, usage, history, own))
        // Without: Metro's own launch counts, every profile.
        assertEquals(listOf(0L, 7L, 3L), UsedAppsRules.weights(apps, UsageSnapshot(), history, own))
    }

    @Test
    fun appsPackBiggestFirstWithNoGapsAndTheRestGoBehindThePlus() {
        val s = TileSize.SMALL
        val m = TileSize.MEDIUM
        // Eight small apps fill a wide tile's 4x2 grid exactly: no plus.
        val eight = UsedAppsRules.pack(4, 2, List(8) { s })
        assertNull(eight.plus)
        assertEquals(listOf(UsedSlot(0, 0, s), UsedSlot(3, 1, s)), listOf(eight.slots.first(), eight.slots.last()))
        // Nine: the last slot turns into the plus, and two apps wait behind it.
        val nine = UsedAppsRules.pack(4, 2, List(9) { s })
        assertEquals(UsedSlot(3, 1, s), nine.plus)
        assertEquals(listOf(7, 8), nine.overflow)
        assertTrue(nine.slots.filterNotNull().none { it.x == 3 && it.y == 1 })
        // A medium app ranked second still goes first, top left; the small ones fill in beside it.
        assertEquals(listOf(UsedSlot(2, 0, s), UsedSlot(0, 0, m), UsedSlot(3, 0, s)), UsedAppsRules.pack(4, 2, listOf(s, m, s)).slots)
        // Larger icons take half the grid at most, together: the second medium shrinks.
        assertEquals(listOf(UsedSlot(0, 0, m), UsedSlot(2, 0, s)), UsedAppsRules.pack(4, 2, listOf(m, m)).slots)
        assertEquals(listOf(UsedSlot(0, 0, TileSize.WIDE), UsedSlot(0, 2, s)), UsedAppsRules.pack(4, 4, listOf(TileSize.WIDE, m)).slots)
        // Nothing to show: nothing placed, no plus.
        assertEquals(UsedAppsLayout(emptyList(), null), UsedAppsRules.pack(2, 2, emptyList()))
    }

    @Test
    fun flipsTakeTurnsAmongTheAppsWithNews() {
        val a = AppKey("a", "A", own)
        val b = AppKey("b", "B", own)
        assertNull(UsedAppsRules.nextFlip(emptyList(), a))
        assertEquals(a, UsedAppsRules.nextFlip(listOf(a, b), null))
        assertEquals(b, UsedAppsRules.nextFlip(listOf(a, b), a))
        assertEquals(a, UsedAppsRules.nextFlip(listOf(a, b), b))
        // The last one shown lost its news: start again from the top.
        assertEquals(b, UsedAppsRules.nextFlip(listOf(b), a))
    }

    @Test
    fun theOverflowBandOpensInAFoldersTimeAtTheAnimationSpeed() {
        // One time for every app in the band, a folder's, with no wait between apps.
        assertEquals(220, Motion().duration(Motion.TILE_MOVE_MS))
        assertEquals(110, Motion(speed = 2f).duration(Motion.TILE_MOVE_MS))
        assertEquals(440, Motion(speed = 0.5f).duration(Motion.TILE_MOVE_MS))
    }

    // ---- Setup's pins ----

    @Test
    fun setupPinsTheWeeksMostUsedAppsSizedByShareOfUse() {
        val apps = listOf("mail", "maps", "chat", "news", "idle").map { app(it) }
        val usage = UsageSnapshot(
            true,
            mapOf(
                "com.example.mail" to UsageEntry(1_000, 1),
                "com.example.maps" to UsageEntry(300, 1),
                "com.example.chat" to UsageEntry(200, 1),
                "com.example.news" to UsageEntry(60, 1),
            ),
        )
        val pins = UsedAppsRules.setupPins(apps, usage, HistoryData(), own, me)
        assertEquals(
            listOf(AppKey("com.example.mail", "Main", own) to TileSize.WIDE) +
                listOf("maps", "chat", "news").map { AppKey("com.example.$it", "Main", own) to TileSize.SMALL },
            pins,
        )
        // Nothing used yet: nothing to pin.
        assertEquals(emptyList<Pair<AppKey, TileSize>>(), UsedAppsRules.setupPins(apps, UsageSnapshot(true), HistoryData(), own, me))
        // Never more than the setup's share of start.
        val many = (1..10).map { app("a$it") }
        val busy = UsageSnapshot(true, many.associate { it.key.packageName to UsageEntry(100, 1) })
        assertEquals(UsedAppsRules.SETUP_PINS, UsedAppsRules.setupPins(many, busy, HistoryData(), own, me).size)
    }

    @Test
    fun pinsGoAcrossTheTopAndEverythingElseMovesDown() {
        val mail = AppKey("com.example.mail", "Main", own)
        val maps = AppKey("com.example.maps", "Main", own)
        val chat = AppKey("com.example.chat", "Main", own)
        val start = listOf(
            TileSpec(1, TileSize.MEDIUM, TileContent.App(maps), x = 0, y = 0),
            TileSpec(2, TileSize.WIDE, TileContent.Weather, x = 0, y = 2),
            TileSpec(3, TileSize.MEDIUM, TileContent.Folder("work", listOf(TileSpec(4, TileSize.SMALL, TileContent.App(chat)))), x = 2, y = 0),
        )
        val pinned = TilePlacement.pinOnTop(start, listOf(maps to TileSize.SMALL, mail to TileSize.WIDE, chat to TileSize.SMALL), 4, 10)
        // Biggest first: mail wide across the top, then the small ones under it, packed.
        val top = pinned.filter { it.id >= 10 }
        assertEquals(listOf(mail, maps, chat), top.map { (it.content as TileContent.App).app })
        assertEquals(listOf(0 to 0, 0 to 2, 1 to 2), top.map { it.x to it.y })
        // Maps was already on start: it moved up, it isn't there twice; chat in its folder stays put.
        assertEquals(1, pinned.count { (it.content as? TileContent.App)?.app == maps })
        assertTrue(pinned.any { it.id == 3L })
        // What was on start moves down past the pins, filling in beside the small ones: no gaps.
        assertEquals(2 to 2, pinned.single { it.id == 3L }.let { it.x to it.y })
        assertEquals(0 to 4, pinned.single { it.id == 2L }.let { it.x to it.y })
        assertEquals(start, TilePlacement.pinOnTop(start, emptyList(), 4, 10))
    }

    // ---- Saved layouts and backups ----

    private fun decode(tile: JSONObject) = TileJson.decode(JSONArray().put(tile)).single().content as TileContent.UsedApps

    @Test
    fun theTileSavesOnlyItsModeAndGrow() {
        val tile = TileSpec(7, TileSize.WIDE, TileContent.UsedApps(UsedAppsMode.MOST_USED, grow = true, created = 3))
        val json = TileJson.encode(listOf(tile))
        val obj = json.getJSONObject(0)
        assertEquals(setOf("id", "size", "type", "mode", "grow", "created"), obj.keys().asSequence().toSet())
        assertEquals(listOf(tile), TileJson.decode(json))
        // Growing off is the default and is not written down.
        val byDefault = TileJson.encode(listOf(tile.copy(content = TileContent.UsedApps()))).getJSONObject(0)
        assertFalse(byDefault.has("grow"))
    }

    @Test
    fun badRestoredValuesComeBackAsDefaults() {
        fun raw(mode: Any?, grow: Any?) = JSONObject().put("id", 1).put("size", "WIDE").put("type", "usedApps")
            .apply { mode?.let { put("mode", it) }; grow?.let { put("grow", it) } }
        assertEquals(UsedAppsRules.DEFAULT_MODE, decode(raw("sometime", true)).mode)
        assertEquals(UsedAppsRules.DEFAULT_MODE, decode(raw(null, true)).mode)
        assertTrue(decode(raw("most", true)).grow)
        for (bad in listOf<Any>(0, 1, 2.5, "yes", JSONObject())) assertFalse("grow $bad", decode(raw("most", bad)).grow)
        assertEquals(UsedAppsMode.MOST_USED, decode(raw("most", false)).mode)
        // A tile saved by an earlier preview, with an icon count: the count is dropped, the tile kept.
        val older = JSONObject().put("id", 1).put("size", "WIDE").put("type", "usedApps").put("mode", "recent").put("count", 8)
        assertEquals(TileContent.UsedApps(UsedAppsMode.RECENT), decode(older))
    }

    // ---- When usage is read ----

    @Test
    fun readsAreWantedOnlyForWhatIsOnScreenAndShowsUsedApps() {
        val both = setOf(UsedAppsMode.MOST_USED, UsedAppsMode.RECENT)
        // Screen off or Metro in the background: nothing is shown, nothing is wanted.
        assertEquals(false to false, UsedAppsRules.readsWanted(false, false, both, UsedAppsMode.MOST_USED))
        // Start with no such tile, the app list with the group off.
        assertEquals(false to false, UsedAppsRules.readsWanted(true, false, emptySet(), UsedAppsMode.MOST_USED))
        assertEquals(false to false, UsedAppsRules.readsWanted(false, true, both, null))
        assertEquals(true to false, UsedAppsRules.readsWanted(true, false, setOf(UsedAppsMode.MOST_USED), null))
        assertEquals(false to true, UsedAppsRules.readsWanted(true, false, setOf(UsedAppsMode.RECENT), null))
        // The app list reads for its own order only.
        assertEquals(true to false, UsedAppsRules.readsWanted(false, true, both, UsedAppsMode.MOST_USED))
        assertEquals(false to true, UsedAppsRules.readsWanted(false, true, both, UsedAppsMode.RECENT))
        assertEquals(true to true, UsedAppsRules.readsWanted(true, true, setOf(UsedAppsMode.MOST_USED), UsedAppsMode.RECENT))
    }

    private class FakeSource(var access: Boolean = true) : UsageSource {
        var calls = 0
        var answer: Map<String, UsageEntry>? = mapOf("com.example.maps" to UsageEntry(1_000, 10))
        override fun hasAccess() = access
        override fun read(start: Long, end: Long): Map<String, UsageEntry>? {
            calls++
            return answer
        }
    }

    private class MemoryStore : UsageStore {
        var saved = UsageSnapshot()
        override fun load() = saved
        override fun save(snapshot: UsageSnapshot) {
            saved = snapshot
        }
    }

    private val minute = 60_000L

    /** Long after the test apps were installed (they say 0, unknown), so none is "recently added". */
    private val later = 100L * 24 * 60 * minute

    @Test
    fun noAccessMeansNoReads() {
        val source = FakeSource(access = false)
        val usage = AppUsage(source, MemoryStore(), { 1_000_000L }, { ZoneId.of("UTC") })
        repeat(5) { usage.refresh(week = true, today = true) }
        assertEquals(0, source.calls)
        assertFalse(usage.snapshot.value.access)
    }

    @Test
    fun nothingWantedMeansNoReads() {
        val source = FakeSource()
        val usage = AppUsage(source, MemoryStore(), { 1_000_000L }, { ZoneId.of("UTC") })
        usage.refresh(week = false, today = false)
        assertEquals(0, source.calls)
    }

    @Test
    fun theWeekIsReadAtMostEveryHalfHour() {
        val source = FakeSource()
        var now = 100 * 24 * 60 * minute
        val usage = AppUsage(source, MemoryStore(), { now }, { ZoneId.of("UTC") })
        usage.refresh(week = true, today = false)
        assertEquals(1, source.calls)
        for (step in 1..29) {
            now += minute
            usage.refresh(week = true, today = false)
        }
        assertEquals("one read in the first half hour", 1, source.calls)
        now += minute
        usage.refresh(week = true, today = false)
        assertEquals(2, source.calls)
        assertEquals(source.calls, usage.reads)
        assertTrue(usage.snapshot.value.access)
        assertEquals(1_000L, usage.snapshot.value.byPackage["com.example.maps"]?.foregroundMs)
    }

    @Test
    fun todayIsReadAtMostOnceAMinute() {
        val source = FakeSource()
        var now = 100 * 24 * 60 * minute + 12 * 60 * minute
        val usage = AppUsage(source, MemoryStore(), { now }, { ZoneId.of("UTC") })
        usage.refresh(week = false, today = true) // The week, once.
        now += 30_000
        usage.refresh(week = false, today = true)
        assertEquals(1, source.calls)
        now += 31_000
        source.answer = mapOf("com.example.chat" to UsageEntry(5, now))
        usage.refresh(week = false, today = true)
        assertEquals(2, source.calls)
        val s = usage.snapshot.value
        assertEquals(now, s.byPackage["com.example.chat"]?.lastUsed)
        // Today's read moves "last used" on, never the week's time in front.
        assertEquals(0L, s.byPackage["com.example.chat"]?.foregroundMs)
        assertEquals(1_000L, s.byPackage["com.example.maps"]?.foregroundMs)
    }

    @Test
    fun accessTakenAwayBetweenReadsCountsAsNoAccess() {
        val source = FakeSource()
        var now = 1_000_000_000L
        val store = MemoryStore()
        val usage = AppUsage(source, store, { now }, { ZoneId.of("UTC") })
        usage.refresh(week = true, today = true)
        assertTrue(usage.snapshot.value.access)
        source.access = false
        now += 31 * minute
        usage.refresh(week = true, today = true)
        assertEquals(UsageSnapshot(), usage.snapshot.value)
        assertEquals(UsageSnapshot(), store.saved)
        val apps = listOf(app("maps"))
        assertEquals(emptyList<String>(), rank(UsedAppsMode.MOST_USED, apps, usage.snapshot.value))
        // Given back: read at once, not half an hour later.
        source.access = true
        now += minute
        usage.refresh(week = true, today = false)
        assertEquals(2, source.calls)
    }

    @Test
    fun aRefusedReadKeepsNothing() {
        val source = FakeSource()
        val usage = AppUsage(source, MemoryStore(), { 5_000_000_000L }, { ZoneId.of("UTC") })
        source.answer = null
        usage.refresh(week = true, today = false)
        assertEquals(UsageSnapshot(), usage.snapshot.value)
    }

    @Test
    fun uninstalledAppsArePrunedFromTheLastRead() {
        val store = MemoryStore().apply { saved = usage("maps" to UsageEntry(1, 1), "gone" to UsageEntry(2, 2)) }
        val usage = AppUsage(FakeSource(), store, { 0L }, { ZoneId.of("UTC") })
        usage.prune(setOf("com.example.maps"))
        assertEquals(setOf("com.example.maps"), store.saved.byPackage.keys)
    }

    @Test
    fun aStoredReadThatCantBeReadIsNothing() {
        val store = object : UsageStore {
            override fun load() = io.github.danielphingston.metro.data.UsageJson.decode("{not json")
            override fun save(snapshot: UsageSnapshot) = Unit
        }
        assertEquals(UsageSnapshot(), AppUsage(FakeSource(), store).snapshot.value)
        val s = UsageSnapshot(true, mapOf("a.b" to UsageEntry(3, 4)), 5, 6)
        assertEquals(s, io.github.danielphingston.metro.data.UsageJson.decode(io.github.danielphingston.metro.data.UsageJson.encode(s)))
    }

    @Test
    fun thePlusSaysHowManyAppsItHides() {
        assertEquals("+5", UsedAppsRules.moreLabel(5))
        assertEquals("+21", UsedAppsRules.moreLabel(UsedAppsRules.MAX_APPS - 3))
        assertEquals("+", UsedAppsRules.moreLabel(0))
    }

    // ---- What an open tile shows ----

    @Test
    fun aSmallTileOpensWithAllItsAppsAndALargerOneWithWhatDidntFit() {
        val apps = (1..7).map { app("a$it") }
        fun tile(size: TileSize) = io.github.danielphingston.metro.ui.ResolvedTile(
            TileSpec(1, size, TileContent.UsedApps()), null, "most used", apps.mapIndexed { i, a -> usedAppChild(i, a) },
        )
        val small = tile(TileSize.SMALL)
        assertTrue(io.github.danielphingston.metro.ui.tiles.opensWhole(small))
        // Its own apps take no taps, so the open tile lists every app, in rank order.
        assertEquals(apps, io.github.danielphingston.metro.ui.tiles.usedAppsOverflow(small))
        val medium = tile(TileSize.MEDIUM)
        assertFalse(io.github.danielphingston.metro.ui.tiles.opensWhole(medium))
        // A medium tile has the same 2x2 grid, but its three apps take their own taps: the plus opens the other four.
        assertEquals(apps.drop(3), io.github.danielphingston.metro.ui.tiles.usedAppsOverflow(medium))
        // An empty small tile opens to nothing (Start then leaves it shut).
        assertEquals(emptyList<AppInfo>(), io.github.danielphingston.metro.ui.tiles.usedAppsOverflow(tile(TileSize.SMALL).copy(children = emptyList())))
    }

    // ---- The app list group ----

    @Test
    fun theGroupSitsBelowRecentlyAddedAndSkipsAppsGoneSinceTheRead() {
        val apps = listOf(app("alpha"), app("beta"))
        fun group(vararg used: AppInfo, mode: UsedAppsMode = UsedAppsMode.MOST_USED) = UsedAppsGroup(mode, used.toList())
        val rows = appListRows(apps, "", later, group(app("beta"), app("gone"), app("alpha")))
        assertEquals(
            listOf(AppListRow.UsedHeader(UsedAppsMode.MOST_USED).key, "m:${key("beta")}", "m:${key("alpha")}", "h:a", "a:${key("alpha")}", "h:b", "a:${key("beta")}"),
            rows.map { it.key },
        )
        // A newly installed app keeps "recently added" at the very top, above the group.
        val fresh = app("beta", installTime = later - minute)
        assertEquals(
            listOf(AppListRow.RecentHeader.key, "r:${key("beta")}", AppListRow.UsedHeader(UsedAppsMode.MOST_USED).key, "m:${key("beta")}"),
            appListRows(listOf(app("alpha"), fresh), "", later, group(fresh)).map { it.key }.take(4),
        )
        // The header says which order the group is in.
        assertEquals(AppListRow.UsedHeader(UsedAppsMode.RECENT), appListRows(apps, "", later, group(app("beta"), mode = UsedAppsMode.RECENT)).first())
        // An app uninstalled while the list is open just leaves the group.
        assertEquals(listOf("h:a", "a:${key("alpha")}"), appListRows(listOf(app("alpha")), "", later, group(app("beta"))).map { it.key }.filterNot { it.startsWith("recent") })
        // Search and the group off show no group.
        assertEquals(listOf("a:${key("beta")}"), appListRows(apps, "bet", later, group(app("beta"))).map { it.key })
        assertTrue(appListRows(apps, "", later).none { it is AppListRow.UsedHeader })
    }

    @Test
    fun usageAccessScreensFallBackWithoutCrashing() {
        val tried = mutableListOf<String?>()
        val started = SafeStart.first(UsageAccess.intents("x.y")) {
            tried += it.action + (it.data?.let { d -> " $d" } ?: "")
            if (it.data != null) throw ActivityNotFoundException()
        }
        assertTrue(started)
        assertEquals(listOf("${Settings.ACTION_USAGE_ACCESS_SETTINGS} package:x.y", Settings.ACTION_USAGE_ACCESS_SETTINGS), tried)
        assertFalse(SafeStart.first(listOf(Intent("a"), Intent("b"))) { throw ActivityNotFoundException() })
        assertFalse(SafeStart.first(listOf(Intent("a"))) { throw SecurityException() })
    }

    // ---- Default home ----

    @Test
    fun defaultHomeAsksThenSendsToTheSetting() {
        assertEquals(HomeStep.DONE, DefaultHomeRules.step(isHome = true, canAsk = true, askedWithoutEffect = true))
        assertEquals(HomeStep.ASK, DefaultHomeRules.step(isHome = false, canAsk = true, askedWithoutEffect = false))
        // The request came back and Metro still isn't home (One UI's default apps page, a "no").
        assertEquals(HomeStep.SETTINGS, DefaultHomeRules.step(isHome = false, canAsk = true, askedWithoutEffect = true))
        // A phone without the request goes straight to the setting.
        assertEquals(HomeStep.SETTINGS, DefaultHomeRules.step(isHome = false, canAsk = false, askedWithoutEffect = false))
    }

    @Test
    fun theAppDrawerHandsOverToSetupUntilItHasRun() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val settings = SettingsRepository(context)
        // The store outlives a test in this process: start from a fresh install's.
        context.metroDataStore.edit { it.clear() }
        // A fresh install: nothing saved yet, so the drawer's entry opens setup.
        assertTrue(Onboarding.pending(context, settings))
        // An existing install (a saved layout, no flag) opens settings.
        context.metroDataStore.edit { it[stringPreferencesKey("tiles")] = "[]" }
        assertFalse(Onboarding.pending(context, settings))
        // "Run setup again", or setup left half way: setup again.
        settings.setOnboardingDone(false)
        assertTrue(Onboarding.pending(context, settings))
        settings.finishOnboarding(0)
        assertFalse(Onboarding.pending(context, settings))
    }

    @Test
    fun theHomeSettingFallsBackToSettings() {
        val actions = DefaultHomeRules.settingsIntents().map { it.action }
        assertEquals(listOf(Settings.ACTION_HOME_SETTINGS, Settings.ACTION_SETTINGS), actions)
        val tried = mutableListOf<String?>()
        assertTrue(SafeStart.first(DefaultHomeRules.settingsIntents()) { tried += it.action; if (it.action == Settings.ACTION_HOME_SETTINGS) throw ActivityNotFoundException() })
        assertEquals(actions, tried)
    }

    @Test
    fun theCurrentHomeAppIsNamedUnlessItIsMetroOrTheChooser() {
        assertEquals("One UI Home", DefaultHomeRules.currentHomeName("com.sec.android.app.launcher", "One UI Home", me))
        assertNull(DefaultHomeRules.currentHomeName("android", "Android System", me))
        assertNull(DefaultHomeRules.currentHomeName(me, "Metro", me))
        assertNull(DefaultHomeRules.currentHomeName(null, null, me))
        assertNull(DefaultHomeRules.currentHomeName("a.b", " ", me))
    }

    // ---- Browser on the first run ----

    @Test
    fun aBrowserIsPinnedEvenWithoutADefault() {
        assertEquals("org.mozilla.firefox", DefaultApps.pickBrowser(listOf("com.example.reader", "org.mozilla.firefox"), me))
        assertEquals("com.example.reader", DefaultApps.pickBrowser(listOf("android", me, "com.example.reader"), me))
        assertNull(DefaultApps.pickBrowser(listOf("android", me), me))
    }
}
