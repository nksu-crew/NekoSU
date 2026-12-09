package me.aqnya.nekosu.data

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
    val collator = java.text.Collator.getInstance(java.util.Locale.CHINA)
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
