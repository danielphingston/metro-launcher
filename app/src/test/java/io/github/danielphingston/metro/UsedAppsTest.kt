package io.github.danielphingston.metro

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Process
import android.provider.Settings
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
import io.github.danielphingston.metro.data.UsedAppsRules
import io.github.danielphingston.metro.ui.applist.AppListRow
import io.github.danielphingston.metro.ui.applist.appListRows
import io.github.danielphingston.metro.ui.settings.DefaultHomeRules
import io.github.danielphingston.metro.ui.settings.HomeStep
import io.github.danielphingston.metro.ui.settings.RequestOutcome
import io.github.danielphingston.metro.ui.usedAppChild
import org.json.JSONArray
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

    private fun app(name: String, serial: Long = own) = AppInfo(
        key = AppKey("com.example.$name", "Main", serial),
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

    // ---- Counts and sizes ----

    @Test
    fun countsDefaultBySizeAndAreCutToWhatTheTileFits() {
        fun tile(size: TileSize, count: Int? = null, span: TileSpan? = null) = TileSpec(1, size, TileContent.UsedApps(count = count), span = span)
        assertEquals(4, UsedAppsRules.shown(tile(TileSize.SMALL)))
        assertEquals(4, UsedAppsRules.shown(tile(TileSize.MEDIUM)))
        assertEquals(8, UsedAppsRules.shown(tile(TileSize.WIDE)))
        assertEquals(16, UsedAppsRules.shown(tile(TileSize.LARGE)))
        // 16 asked of a wide tile: the 8 that fit.
        assertEquals(8, UsedAppsRules.shown(tile(TileSize.WIDE, 16)))
        assertEquals(6, UsedAppsRules.shown(tile(TileSize.LARGE, 6)))
        assertEquals(0, UsedAppsRules.shown(TileSpec(1, TileSize.WIDE, TileContent.Coin(0))))
    }

    // ---- Saved layouts and backups ----

    private fun decode(tile: JSONObject) = TileJson.decode(JSONArray().put(tile)).single().content as TileContent.UsedApps

    @Test
    fun theTileSavesOnlyItsModeAndCount() {
        val tile = TileSpec(7, TileSize.WIDE, TileContent.UsedApps(UsedAppsMode.MOST_USED, 12, created = 3))
        val json = TileJson.encode(listOf(tile))
        val obj = json.getJSONObject(0)
        assertEquals(setOf("id", "size", "type", "mode", "count", "created"), obj.keys().asSequence().toSet())
        assertEquals(listOf(tile), TileJson.decode(json))
        // The size's default is not written down, so it follows the tile's size.
        val byDefault = TileJson.encode(listOf(tile.copy(content = TileContent.UsedApps()))).getJSONObject(0)
        assertFalse(byDefault.has("count"))
    }

    @Test
    fun badRestoredValuesComeBackAsDefaults() {
        fun raw(mode: Any?, count: Any?) = JSONObject().put("id", 1).put("size", "WIDE").put("type", "usedApps")
            .apply { mode?.let { put("mode", it) }; count?.let { put("count", it) } }
        assertEquals(UsedAppsRules.DEFAULT_MODE, decode(raw("sometime", 8)).mode)
        assertEquals(UsedAppsRules.DEFAULT_MODE, decode(raw(null, 8)).mode)
        assertEquals(8, decode(raw("most", 8)).count)
        for (bad in listOf<Any>(0, 99, 3, 17, -4, 2.5, "eight", true)) assertNull("count $bad", decode(raw("most", bad)).count)
        assertEquals(UsedAppsMode.MOST_USED, decode(raw("most", 0)).mode)
    }

    // ---- When usage is read ----

    @Test
    fun readsAreWantedOnlyForWhatIsOnScreenAndShowsUsedApps() {
        val both = setOf(UsedAppsMode.MOST_USED, UsedAppsMode.RECENT)
        // Screen off or Metro in the background: nothing is shown, nothing is wanted.
        assertEquals(false to false, UsedAppsRules.readsWanted(false, false, both, true))
        // Start with no such tile, the app list with the group off.
        assertEquals(false to false, UsedAppsRules.readsWanted(true, false, emptySet(), true))
        assertEquals(false to false, UsedAppsRules.readsWanted(false, true, both, false))
        assertEquals(true to false, UsedAppsRules.readsWanted(true, false, setOf(UsedAppsMode.MOST_USED), false))
        assertEquals(false to true, UsedAppsRules.readsWanted(true, false, setOf(UsedAppsMode.RECENT), false))
        assertEquals(true to false, UsedAppsRules.readsWanted(false, true, both, true))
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

    // ---- The app list group ----

    @Test
    fun theGroupSitsAboveRecentlyAddedAndSkipsAppsGoneSinceTheRead() {
        val apps = listOf(app("alpha"), app("beta"))
        val rows = appListRows(apps, "", later, listOf(app("beta"), app("gone"), app("alpha")))
        assertEquals(
            listOf(AppListRow.MostUsedHeader.key, "m:${key("beta")}", "m:${key("alpha")}", "h:a", "a:${key("alpha")}", "h:b", "a:${key("beta")}"),
            rows.map { it.key },
        )
        // An app uninstalled while the list is open just leaves the group.
        assertEquals(listOf("h:a", "a:${key("alpha")}"), appListRows(listOf(app("alpha")), "", later, listOf(app("beta"))).map { it.key }.filterNot { it.startsWith("recent") })
        // Search and the group off show no group.
        assertEquals(listOf("a:${key("beta")}"), appListRows(apps, "bet", later, listOf(app("beta"))).map { it.key })
        assertTrue(appListRows(apps, "", later).none { it == AppListRow.MostUsedHeader })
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
    fun aRequestIsToldApartByHowItCameBack() {
        assertEquals(RequestOutcome.HOME, DefaultHomeRules.outcome(isHome = true, stopped = true, elapsedMillis = 10))
        // Our screen was hidden: the phone opened a page (One UI's default apps) in place of a dialog.
        assertEquals(RequestOutcome.PAGE, DefaultHomeRules.outcome(isHome = false, stopped = true, elapsedMillis = 10))
        // Back too fast for anyone to read a dialog: turned down with nothing shown.
        assertEquals(RequestOutcome.SKIPPED, DefaultHomeRules.outcome(isHome = false, stopped = false, elapsedMillis = 40))
        assertEquals(RequestOutcome.SKIPPED, DefaultHomeRules.outcome(isHome = false, stopped = false, elapsedMillis = DefaultHomeRules.SKIPPED_UNDER_MILLIS - 1))
        assertEquals(RequestOutcome.DECLINED, DefaultHomeRules.outcome(isHome = false, stopped = false, elapsedMillis = DefaultHomeRules.SKIPPED_UNDER_MILLIS))
        assertEquals(
            "last request: the phone closed it without showing a dialog (result 0, 40 ms)",
            DefaultHomeRules.describe(RequestOutcome.SKIPPED, 0, 40),
        )
    }

    @Test
    fun theRequestGoesUpByItselfOncePerInstall() {
        assertTrue(DefaultHomeRules.shouldAutoAsk(autoAsk = true, step = HomeStep.ASK, askedBefore = false))
        assertFalse(DefaultHomeRules.shouldAutoAsk(autoAsk = true, step = HomeStep.ASK, askedBefore = true))
        assertFalse(DefaultHomeRules.shouldAutoAsk(autoAsk = false, step = HomeStep.ASK, askedBefore = false))
        // Already home, or already sent to the setting: no pop-up.
        assertFalse(DefaultHomeRules.shouldAutoAsk(autoAsk = true, step = HomeStep.DONE, askedBefore = false))
        assertFalse(DefaultHomeRules.shouldAutoAsk(autoAsk = true, step = HomeStep.SETTINGS, askedBefore = false))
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
