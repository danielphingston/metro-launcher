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
 * The rules of the most used apps tile and the app list's "most used" group, with no Android so
 * they can be tested: how many apps, in what grid, and in what order.
 */
object UsedAppsRules {
    const val MIN_COUNT = 4
    const val MAX_COUNT = 16

    /** How many apps the app list's "most used" group shows, as search's most used list. */
    const val GROUP_COUNT = HistoryRules.MOST_USED

    /** The week the most used ranking covers. */
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000

    /** The week is read again at most this often (the most used tile and the app list group). */
    const val WEEK_REFRESH_MS = 30L * 60 * 1000

    /** Today's use (the recent tile) is read again at most this often, when Start comes to the front. */
    const val TODAY_REFRESH_MS = 60L * 1000

    /** The mode a new tile starts with. */
    val DEFAULT_MODE = UsedAppsMode.RECENT

    /** How many apps a tile of [size] shows until a count is picked: 4 small and medium, 8 wide, 16 large. */
    fun defaultCount(size: TileSize): Int = when (size) {
        TileSize.SMALL, TileSize.MEDIUM -> 4
        TileSize.WIDE -> 8
        TileSize.LARGE -> MAX_COUNT
    }

    /** A stored count, or null (the size's default) for anything outside [MIN_COUNT]..[MAX_COUNT]. */
    fun cleanCount(count: Int?): Int? = count?.takeIf { it in MIN_COUNT..MAX_COUNT }

    /** The icon grid of a tile [width] by [height] cells: 2 to 4 columns and rows, so 16 icons at most. */
    fun grid(width: Int, height: Int): Pair<Int, Int> = width.coerceIn(2, 4) to height.coerceIn(2, 4)

    /** How many icons [tile] draws: its count, cut to what its footprint fits. */
    fun shown(tile: TileSpec): Int {
        val c = tile.content as? TileContent.UsedApps ?: return 0
        val (columns, rows) = grid(tile.width, tile.height)
        return minOf(c.count ?: defaultCount(tile.size), columns * rows)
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
        fun used(app: AppInfo): UsageEntry? =
            if (usage.access && app.key.userSerial == ownSerial) usage.byPackage[app.key.packageName] else null
        fun launches(app: AppInfo) = history.launchCounts[app.key.serialize()] ?: 0
        fun lastOf(app: AppInfo) = maxOf(used(app)?.lastUsed ?: 0L, history.lastLaunched[app.key.serialize()] ?: 0L)
        val candidates = apps.filter { it.key.packageName != ownPackage }
        val ranked = when (mode) {
            UsedAppsMode.MOST_USED -> candidates
                .filter { (used(it)?.foregroundMs ?: 0L) > 0 || launches(it) > 0 || lastOf(it) > 0 }
                .sortedWith(
                    compareByDescending<AppInfo> { used(it)?.foregroundMs ?: 0L }
                        .thenByDescending { launches(it) }
                        .thenByDescending { lastOf(it) }
                        .thenBy { it.label.lowercase() },
                )
            UsedAppsMode.RECENT -> candidates
                .filter { lastOf(it) > 0 }
                .sortedWith(compareByDescending<AppInfo> { lastOf(it) }.thenBy { it.label.lowercase() })
        }
        // An app with two launcher entries has one usage: it shows once, as its best-ranked entry.
        return ranked.distinctBy { it.key.packageName to it.key.userSerial }.take(limit)
    }

    /**
     * Which reads what is on screen wants, as (week, today): start ([startShown]) wants them for its
     * tiles' [modes], the app list ([listShown]) the week while its group is on ([groupOn]). Nothing
     * on screen, or nothing there that shows used apps, wants none.
     */
    fun readsWanted(startShown: Boolean, listShown: Boolean, modes: Set<UsedAppsMode>, groupOn: Boolean): Pair<Boolean, Boolean> {
        val week = (startShown && UsedAppsMode.MOST_USED in modes) || (listShown && groupOn)
        val today = startShown && UsedAppsMode.RECENT in modes
        return week to today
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
        prefs.edit().putString(KEY, UsageJson.encode(snapshot)).apply()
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
