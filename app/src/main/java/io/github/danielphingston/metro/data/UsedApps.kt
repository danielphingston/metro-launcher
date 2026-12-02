package io.github.danielphingston.metro.data

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.Settings
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/** How a most used apps tile picks its apps. [id] is saved in the layout, so it must never change. */
enum class UsedAppsMode(val id: String, val label: String) {
    /** Last opened first. */
    RECENT("recent", "recent"),

    /** Most time in the app over the last week first. */
    MOST_USED("most", "most used"),
    ;

    companion object {
        /** Null for a mode this version doesn't know (a newer build's, or a damaged backup). */
        fun fromId(id: String?): UsedAppsMode? = entries.firstOrNull { it.id == id }
    }
}

/** One package's use as Android counts it, in the own profile: time in front over the read, and when last used. */
data class UsageEntry(val foregroundMs: Long, val lastUsed: Long)

/**
 * What the usage reads found. Kept on this phone only (see [UsageStore]); [access] false means no
 * usage access, and then nothing else is kept. Names packages, never a profile or an app list of a layout.
 */
data class UsageSnapshot(
    val access: Boolean = false,
    /** By package: the last week's time in front, and the latest use the week or today's read saw. */
    val byPackage: Map<String, UsageEntry> = emptyMap(),
    val weekReadAt: Long = 0,
    val todayReadAt: Long = 0,
)

/**
 * Where one app sits in a most used apps tile: its top-left slot and size, in the tile's own grid
 * (see [UsedAppsRules.grid]); a small icon takes one slot, a medium one 2x2, a wide one 4x2.
 */
data class UsedSlot(val x: Int, val y: Int, val size: TileSize)

/**
 * A most used apps tile laid out: [slots] has one entry per app, in the ranked order, null for an
 * app that didn't fit; those wait behind the plus at [plus] (null when everything fits).
 */
data class UsedAppsLayout(val slots: List<UsedSlot?>, val plus: UsedSlot?) {
    /** The indexes of the apps behind the plus, in the ranked order. */
    val overflow: List<Int> get() = slots.indices.filter { slots[it] == null }
}

/**
 * The rules of the most used apps tile and the app list's used apps group, with no Android so
 * they can be tested: which apps in what order, how big each icon is, and where it goes.
 */
object UsedAppsRules {
    /** How many apps the app list's group shows, as search's most used list. */
    const val GROUP_COUNT = HistoryRules.MOST_USED

    /** How many apps a tile ranks: what its grid doesn't fit waits behind the plus. */
    const val MAX_APPS = 24

    /** The week the most used ranking and the icon sizes cover. */
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

    /** The week is read again at most this often (the most used tile and the app list group). */
    const val WEEK_REFRESH_MS = 30L * 60 * 1000

    /** Today's use (the recent tile) is read again at most this often, when Start comes to the front. */
    const val TODAY_REFRESH_MS = 60L * 1000

    /**
     * Growing by use: the top app takes the largest icon when it has at least [DOMINATES] times the
     * next app's use, and keeps it while it has [STILL_DOMINATES]; any app with [NEAR_TOP] of the
     * top app's use is medium, and stays medium down to [STILL_NEAR_TOP]. The gap between each pair
     * keeps an app on the edge from changing size at every read.
     */
    const val DOMINATES = 2.0
    const val STILL_DOMINATES = 1.7
    const val NEAR_TOP = 0.5
    const val STILL_NEAR_TOP = 0.4


    /**
     * The app to show its notifications on the next flip of the tile: the one after [last] among
     * [withNews] (in rank order), round and round, so each takes its turn; null when none has news.
     */
    fun nextFlip(withNews: List<AppKey>, last: AppKey?): AppKey? {
        if (withNews.isEmpty()) return null
        return withNews[(withNews.indexOf(last) + 1) % withNews.size]
    }

    /** The mode a new tile starts with. */
    val DEFAULT_MODE = UsedAppsMode.RECENT

    /** The icon grid of a tile [width] by [height] cells: 2 to 4 columns and rows, so 16 slots at most. */
    fun grid(width: Int, height: Int): Pair<Int, Int> = width.coerceIn(2, 4) to height.coerceIn(2, 4)

    /**
     * The largest icon a [columns] by [rows] grid gives one app: a size that takes at most half of
     * it, so the rest still shows other apps. Small for the 2x2 grid of a small or medium tile.
     */
    fun largestIcon(columns: Int, rows: Int): TileSize =
        listOf(TileSize.WIDE, TileSize.MEDIUM).firstOrNull { it.width <= columns && it.height <= rows && area(it) * 2 <= columns * rows }
            ?: TileSize.SMALL

    /** Whether growing by use changes anything on [tile]: only wide and large footprints have room. */
    fun canGrow(tile: TileSpec): Boolean {
        val (columns, rows) = grid(tile.width, tile.height)
        return largestIcon(columns, rows) != TileSize.SMALL
    }

    private fun area(size: TileSize) = size.width * size.height

    /**
     * How much each app was used, for sizing: time in front over the week with usage access (own
     * profile only), else the launches from Metro. Never mixes the two, so one never outweighs the other.
     */
    fun weights(apps: List<AppInfo>, usage: UsageSnapshot, history: HistoryData, ownSerial: Long): List<Long> = apps.map { app ->
        if (usage.access) {
            if (app.key.userSerial == ownSerial) usage.byPackage[app.key.packageName]?.foregroundMs ?: 0L else 0L
        } else {
            (history.launchCounts[app.key.serialize()] ?: 0).toLong()
        }
    }

    /**
     * The icon size each app grows to by its share of use ([weights], any order), up to [largest];
     * [previous] is each app's size at the last read (null: new), which decides which side of the
     * thresholds it must cross. See [DOMINATES] and [NEAR_TOP].
     */
    fun grownSizes(weights: List<Long>, largest: TileSize, previous: List<TileSize?>): List<TileSize> {
        val top = weights.maxOrNull() ?: return emptyList()
        if (top <= 0 || largest == TileSize.SMALL) return weights.map { TileSize.SMALL }
        val topIndex = weights.indexOf(top)
        val second = weights.filterIndexed { i, _ -> i != topIndex }.maxOrNull() ?: 0L
        return weights.mapIndexed { i, w ->
            val was = previous.getOrNull(i)
            val ratio = if (second <= 0) Double.POSITIVE_INFINITY else top.toDouble() / second
            val dominates = i == topIndex && largest != TileSize.MEDIUM &&
                ratio >= (if (was == largest) STILL_DOMINATES else DOMINATES)
            val share = w.toDouble() / top
            val near = w > 0 && share >= (if (was != null && was != TileSize.SMALL) STILL_NEAR_TOP else NEAR_TOP)
            when {
                dominates -> largest
                near -> TileSize.MEDIUM
                else -> TileSize.SMALL
            }
        }
    }

    /**
     * Lays [sizes] (ranked order) into a [columns] by [rows] grid: the biggest first, each at the
     * first free spot reading across, so there are no gaps under them. Larger icons may take half
     * the grid at most, together: past that an app gets the next size down. What doesn't fit, even
     * small, goes behind a plus in the last slot.
     */
    fun pack(columns: Int, rows: Int, sizes: List<TileSize>): UsedAppsLayout {
        val all = place(columns, rows, sizes, reservePlus = false)
        if (all.none { it == null }) return UsedAppsLayout(all, null)
        return UsedAppsLayout(place(columns, rows, sizes, reservePlus = true), UsedSlot(columns - 1, rows - 1, TileSize.SMALL))
    }

    private fun place(columns: Int, rows: Int, sizes: List<TileSize>, reservePlus: Boolean): List<UsedSlot?> {
        val taken = Array(rows) { BooleanArray(columns) }
        if (reservePlus) taken[rows - 1][columns - 1] = true
        var budget = columns * rows / 2
        val slots = arrayOfNulls<UsedSlot>(sizes.size)
        // The biggest first; equal sizes keep the ranked order.
        val order = sizes.indices.sortedByDescending { area(sizes[it]) }
        for (i in order) {
            var size = sizes[i]
            while (size != TileSize.SMALL && area(size) > budget) size = smaller(size)
            while (true) {
                val spot = freeSpot(taken, columns, rows, size)
                if (spot != null) {
                    for (y in spot.second until spot.second + size.height) for (x in spot.first until spot.first + size.width) taken[y][x] = true
                    if (size != TileSize.SMALL) budget -= area(size)
                    slots[i] = UsedSlot(spot.first, spot.second, size)
                    break
                }
                if (size == TileSize.SMALL) break
                size = smaller(size)
            }
        }
        return slots.toList()
    }

    private fun smaller(size: TileSize): TileSize = when (size) {
        TileSize.LARGE -> TileSize.WIDE
        TileSize.WIDE -> TileSize.MEDIUM
        else -> TileSize.SMALL
    }

    /** The first spot reading across where [size] fits; icons of 2+ slots keep to even columns and rows. */
    private fun freeSpot(taken: Array<BooleanArray>, columns: Int, rows: Int, size: TileSize): Pair<Int, Int>? {
        val step = if (size == TileSize.SMALL) 1 else 2
        for (y in 0..rows - size.height step step) {
            for (x in 0..columns - size.width step step) {
                var free = true
                for (dy in 0 until size.height) for (dx in 0 until size.width) if (taken[y + dy][x + dx]) free = false
                if (free) return x to y
            }
        }
        return null
    }

    /**
     * Up to [limit] of [apps] in [mode]'s order. Usage counts only for the own profile ([ownSerial])
     * and only while [usage] has access; Metro's own launch records ([history]) count for every
     * profile, and are all there is without access. Metro itself ([ownPackage]) is left out, and
     * so is anything not in [apps]: an uninstalled or disabled app, or one of a removed profile, is
     * simply not there to rank, whatever the usage or the launch records still name.
     */
    fun rank(
        mode: UsedAppsMode,
        apps: List<AppInfo>,
        usage: UsageSnapshot,
        history: HistoryData,
        ownSerial: Long,
        ownPackage: String,
        limit: Int,
    ): List<AppInfo> {
        if (limit <= 0) return emptyList()
        // Each app's standing is worked out once, not on every comparison of the sort: this runs on
        // every launch while a tile or the app list group shows used apps.
        val scored = apps.mapNotNull { app ->
            if (app.key.packageName == ownPackage) return@mapNotNull null
            val used = if (usage.access && app.key.userSerial == ownSerial) usage.byPackage[app.key.packageName] else null
            val key = app.key.serialize()
            val launches = history.launchCounts[key] ?: 0
            val last = maxOf(used?.lastUsed ?: 0L, history.lastLaunched[key] ?: 0L)
            Standing(app, used?.foregroundMs ?: 0L, launches, last)
        }
        val ranked = when (mode) {
            UsedAppsMode.MOST_USED -> scored
                .filter { it.foregroundMs > 0 || it.launches > 0 || it.last > 0 }
                .sortedWith(
                    compareByDescending<Standing> { it.foregroundMs }
                        .thenByDescending { it.launches }
                        .thenByDescending { it.last }
                        .thenBy { it.name },
                )
            UsedAppsMode.RECENT -> scored
                .filter { it.last > 0 }
                .sortedWith(compareByDescending<Standing> { it.last }.thenBy { it.name })
        }
        // An app with two launcher entries has one usage: it shows once, as its best-ranked entry.
        return ranked.asSequence().map { it.app }.distinctBy { it.key.packageName to it.key.userSerial }.take(limit).toList()
    }

    /** One app's use, for [rank]: time in front, launches from Metro, last use, and its name for ties. */
    private class Standing(val app: AppInfo, val foregroundMs: Long, val launches: Int, val last: Long) {
        val name: String = app.label.lowercase()
    }

    /** How many apps setup offers to pin across the top of start. */
    const val SETUP_PINS = 6

    /** What the plus says: how many apps it hides ("+5"), or a bare plus when it hides none. */
    fun moreLabel(hidden: Int): String = if (hidden > 0) "+$hidden" else "+"

    /**
     * The apps setup pins, with their sizes: the [SETUP_PINS] most used apps that have any use,
     * sized by share of use as a growing tile sizes them ([grownSizes]), up to wide. Empty when
     * there is nothing to go by yet.
     */
    fun setupPins(apps: List<AppInfo>, usage: UsageSnapshot, history: HistoryData, ownSerial: Long, ownPackage: String): List<Pair<AppKey, TileSize>> {
        val ranked = rank(UsedAppsMode.MOST_USED, apps, usage, history, ownSerial, ownPackage, SETUP_PINS)
        val weights = weights(ranked, usage, history, ownSerial)
        val used = ranked.indices.filter { weights[it] > 0 }
        val sizes = grownSizes(used.map { weights[it] }, TileSize.WIDE, used.map { null })
        return used.mapIndexed { j, i -> ranked[i].key to sizes[j] }
    }

    /**
     * Which reads what is on screen wants, as (week, today): start ([startShown]) for its tiles'
     * [modes], the app list ([listShown]) for its group's [listMode] (null while the group is off).
     * Nothing on screen, or nothing there that shows used apps, wants none.
     */
    fun readsWanted(startShown: Boolean, listShown: Boolean, modes: Set<UsedAppsMode>, listMode: UsedAppsMode?): Pair<Boolean, Boolean> {
        val wanted = HashSet<UsedAppsMode>()
        if (startShown) wanted += modes
        if (listShown && listMode != null) wanted += listMode
        return (UsedAppsMode.MOST_USED in wanted) to (UsedAppsMode.RECENT in wanted)
    }

    /** Whether a usage read is due: the week every [WEEK_REFRESH_MS], today every [TODAY_REFRESH_MS]. */
    internal fun weekDue(s: UsageSnapshot, now: Long): Boolean =
        !s.access || now - s.weekReadAt >= WEEK_REFRESH_MS || now < s.weekReadAt

    internal fun todayDue(s: UsageSnapshot, now: Long): Boolean =
        now - s.todayReadAt >= TODAY_REFRESH_MS || now < s.todayReadAt

    /** Today's latest uses folded into [s]: time in front stays the week's, only "last used" moves on. */
    internal fun withToday(s: UsageSnapshot, today: Map<String, UsageEntry>): Map<String, UsageEntry> {
        val merged = HashMap(s.byPackage)
        today.forEach { (pkg, e) ->
            val old = merged[pkg]
            merged[pkg] = if (old == null) e.copy(foregroundMs = 0L) else old.copy(lastUsed = maxOf(old.lastUsed, e.lastUsed))
        }
        return merged
    }
}

/** Android's usage stats for the own profile, behind an interface so the rules can be tested without it. */
interface UsageSource {
    /** Whether usage access is on for Metro. */
    fun hasAccess(): Boolean

    /** Use by package from [start] to [end]; null when it couldn't be read (access gone, the system refused). */
    fun read(start: Long, end: Long): Map<String, UsageEntry>?
}

class AndroidUsageSource(context: Context) : UsageSource {
    private val app = context.applicationContext

    override fun hasAccess(): Boolean = UsageAccess.isGranted(app)

    override fun read(start: Long, end: Long): Map<String, UsageEntry>? = try {
        val manager = app.getSystemService(UsageStatsManager::class.java)
        manager?.queryAndAggregateUsageStats(start, end)?.mapValues { (_, s) -> UsageEntry(s.totalTimeInForeground, s.lastTimeUsed) }
    } catch (_: RuntimeException) {
        null // A locked profile, a system that refused: no read rather than a crash.
    }
}

/** Usage access: whether it is on, and the system screen that turns it on. */
object UsageAccess {
    fun isGranted(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = try {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } catch (_: RuntimeException) {
            return false
        }
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    /** Metro's own switch on the Usage access screen where the phone has one, else the list, else Settings. */
    fun intents(packageName: String): List<Intent> = listOf(
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", packageName, null)),
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )

    fun open(context: Context): Boolean = SafeStart.first(intents(context.packageName)) { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Starts the first of several screens that the phone has, so a missing settings page never crashes. */
object SafeStart {
    /** Tries [intents] in turn with [start]; true once one started, false when none could. */
    fun first(intents: List<Intent>, start: (Intent) -> Unit): Boolean {
        for (intent in intents) {
            try {
                start(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                // Not on this phone: the next one.
            } catch (_: SecurityException) {
                // A settings page this app may not open on this phone: the next one.
            }
        }
        return false
    }
}

/** Where the last usage read is kept between launches: its own preferences file, never backed up. */
interface UsageStore {
    fun load(): UsageSnapshot
    fun save(snapshot: UsageSnapshot)
}

class PrefsUsageStore(context: Context) : UsageStore {
    private val prefs = context.applicationContext.getSharedPreferences("app_usage", Context.MODE_PRIVATE)

    override fun load(): UsageSnapshot = UsageJson.decode(prefs.getString(KEY, null))

    override fun save(snapshot: UsageSnapshot) {
        prefs.edit { putString(KEY, UsageJson.encode(snapshot)) }
    }

    private companion object {
        const val KEY = "snapshot"
    }
}

internal object UsageJson {
    fun encode(s: UsageSnapshot): String = JSONObject()
        .put("access", s.access)
        .put("week", s.weekReadAt)
        .put("today", s.todayReadAt)
        .put("apps", JSONObject().apply { s.byPackage.forEach { (pkg, e) -> put(pkg, JSONObject().put("fg", e.foregroundMs).put("last", e.lastUsed)) } })
        .toString()

    /** Anything unreadable reads as nothing known yet: the next read fills it in. */
    fun decode(raw: String?): UsageSnapshot {
        val obj = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return UsageSnapshot()
        val apps = obj.optJSONObject("apps")
        val byPackage = HashMap<String, UsageEntry>()
        apps?.keys()?.forEach { pkg ->
            val e = apps.optJSONObject(pkg) ?: return@forEach
            byPackage[pkg] = UsageEntry(e.optLong("fg").coerceAtLeast(0), e.optLong("last").coerceAtLeast(0))
        }
        return UsageSnapshot(obj.optBoolean("access"), byPackage, obj.optLong("week"), obj.optLong("today"))
    }
}

/**
 * The usage reads behind the most used apps tile and the app list group. Nothing here runs by
 * itself: [refresh] is called while Start or the app list is on screen, and reads only what is due
 * ([UsedAppsRules.weekDue], [UsedAppsRules.todayDue]). Call it off the main thread; a read is a binder call.
 */
class AppUsage(
    private val source: UsageSource,
    private val store: UsageStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val _snapshot = MutableStateFlow(store.load())
    val snapshot: StateFlow<UsageSnapshot> = _snapshot.asStateFlow()

    /** Reads made since this was created; for tests and the battery report. */
    @Volatile
    var reads = 0
        private set

    /**
     * Reads what is due for what is on screen: [week] (a most used tile, the app list group) and
     * [today] (a recent tile). Without access, or once a read is refused, nothing is kept.
     */
    @Synchronized
    fun refresh(week: Boolean, today: Boolean) {
        if (!week && !today) return
        val now = clock()
        val current = _snapshot.value
        if (!source.hasAccess()) {
            if (current != UsageSnapshot()) publish(UsageSnapshot())
            return
        }
        // A recent tile still needs the week once: apps not opened today rank after today's.
        val next = if (UsedAppsRules.weekDue(current, now)) {
            reads++
            val read = source.read(now - UsedAppsRules.WEEK_MS, now) ?: return publish(UsageSnapshot())
            UsageSnapshot(true, read, now, now)
        } else if (today && UsedAppsRules.todayDue(current, now)) {
            reads++
            val midnight = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate().atStartOfDay(zone()).toInstant().toEpochMilli()
            val read = source.read(midnight, now) ?: return publish(UsageSnapshot())
            current.copy(byPackage = UsedAppsRules.withToday(current, read), todayReadAt = now)
        } else {
            return
        }
        publish(next)
    }

    /** Drops what is known of packages that are no longer installed, so nothing names an app that's gone. */
    @Synchronized
    fun prune(installed: Set<String>) {
        val current = _snapshot.value
        if (current.byPackage.keys.all { it in installed }) return
        publish(current.copy(byPackage = current.byPackage.filterKeys { it in installed }))
    }

    private fun publish(s: UsageSnapshot) {
        _snapshot.value = s
        store.save(s)
    }
}
