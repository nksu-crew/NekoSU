package me.aqnya.nekosu.data

import java.text.Collator
import java.util.Locale

data class AppGroup(
    val uid: Int,
    val apps: List<InstalledApp>,
    val primary: InstalledApp,
    val ownerName: String? = null,
    val matchedPackages: Set<String> = emptySet(),
) {
    val userId: Int get() = uid / PER_USER_RANGE
    val shared: Boolean get() = apps.size > 1

    val title: String get() = ownerName ?: primary.label
}

private const val PER_USER_RANGE = 100_000

private val PREFERRED_PKG_BY_SUID =
    mapOf(
        "android.uid.system" to "android",
        "android.uid.phone" to "com.android.phone",
        "android.uid.bluetooth" to "com.android.bluetooth",
        "android.uid.nfc" to "com.android.nfc",
    )

fun pickPrimary(apps: List<InstalledApp>): InstalledApp {
    require(apps.isNotEmpty()) { "apps must not be empty" }
    val labeled = apps.filter { it.sharedLabel != null }
    if (labeled.isNotEmpty()) {
        return labeled.minWith(compareBy({ it.packageName.length }, { it.packageName }))
    }
    val bySuid =
        apps
            .filter { it.sharedUserId?.startsWith("android.uid.") == true }
            .groupBy { it.sharedUserId.orEmpty() }
    if (bySuid.isEmpty()) return apps.first()
    val suid = bySuid.keys.min()
    val group = bySuid[suid].orEmpty().ifEmpty { apps }
    PREFERRED_PKG_BY_SUID[suid]?.let { preferred ->
        group.firstOrNull { it.packageName == preferred }?.let { return it }
    }
    return group.minWith(compareBy({ it.packageName.length }, { it.packageName }))
}

fun ownerNameFor(apps: List<InstalledApp>): String? {
    if (apps.size < 2) return null
    apps.firstNotNullOfOrNull { it.sharedLabel }?.let { return it }
    return apps
        .mapNotNull { it.sharedUserId }
        .firstOrNull { it.startsWith("android.uid.") || it.contains(".uid.") }
}

fun groupApps(
    apps: List<InstalledApp>,
    rank: (InstalledApp) -> Int = { 0 },
): List<AppGroup> {
    val collator = Collator.getInstance(Locale.CHINA)
    return apps
        .groupBy { it.uid }
        .map { (uid, list) ->
            val sorted = list.sortedWith(compareBy<InstalledApp>(rank).thenBy(collator) { it.label })
            AppGroup(
                uid = uid,
                apps = sorted,
                primary = pickPrimary(sorted),
                ownerName = ownerNameFor(sorted),
            )
        }
}

enum class AppSort {
    Name,
    PackageName,
    InstallTime,
}

/** Builds the visible SuperUser app list from raw app/profile data. */
fun buildSuperUserApps(
    apps: List<InstalledApp>?,
    profiles: Map<Int, SuProfile>,
    query: String,
    sort: AppSort,
    reversed: Boolean,
    showSystem: Boolean,
): List<AppGroup> {
    val searching = query.isNotBlank()
    val collator = Collator.getInstance(Locale.CHINA)
    val matched: (InstalledApp) -> Boolean = {
        it.label.contains(query, ignoreCase = true) ||
            it.packageName.contains(query, ignoreCase = true)
    }
    val base =
        apps
            .orEmpty()
            .filter { showSystem || !it.isSystem }
            .filter { !searching || matched(it) }
    val rank: (InstalledApp) -> Int = { app ->
        val p = profiles[app.uid]
        when {
            p?.allowSu == true -> 0
            p?.isCustom == true -> 1
            else -> 2
        }
    }
    val grouped = groupApps(base, rank)

    fun order(groups: List<AppGroup>): List<AppGroup> {
        val sorted =
            when (sort) {
                AppSort.Name -> groups.sortedWith { a, b -> collator.compare(a.title, b.title) }
                AppSort.PackageName -> groups.sortedBy { it.primary.packageName }
                AppSort.InstallTime -> groups.sortedByDescending { it.primary.installTime }
            }
        return if (reversed) sorted.reversed() else sorted
    }
    val authorized = grouped.filter { profiles[it.uid]?.allowSu == true }
    val rest = grouped.filter { profiles[it.uid]?.allowSu != true }
    val oriented = order(authorized) + order(rest)
    return if (searching) {
        oriented.map { group ->
            group.copy(
                matchedPackages =
                    group.apps
                        .filter(matched)
                        .map { it.packageName }
                        .toSet(),
            )
        }
    } else {
        oriented
    }
}

/** Most recently installed app groups, used as search suggestions. */
fun recentAppGroups(
    apps: List<InstalledApp>?,
    showSystem: Boolean,
): List<AppGroup> =
    groupApps(apps.orEmpty().filter { showSystem || !it.isSystem })
        .sortedByDescending { group -> group.apps.maxOfOrNull { it.installTime } ?: 0L }
        .take(3)

/** A SuperUser screen split into the three sections rendered when no search is active. */
data class SuperUserSections(
    val rooted: List<AppGroup>,
    val custom: List<AppGroup>,
    val others: List<AppGroup>,
)

fun splitSuperUserSections(
    groups: List<AppGroup>,
    profiles: Map<Int, SuProfile>,
): SuperUserSections {
    val rooted = groups.filter { profiles[it.uid]?.allowSu == true }
    val custom =
        groups.filter { group ->
            profiles[group.uid]?.let { !it.allowSu && it.isCustom } == true
        }
    val rootedUids = rooted.mapTo(HashSet()) { it.uid }
    val customUids = custom.mapTo(HashSet()) { it.uid }
    val others = groups.filter { it.uid !in rootedUids && it.uid !in customUids }
    return SuperUserSections(rooted, custom, others)
}
