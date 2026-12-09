package me.aqnya.nekosu.data

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.aqnya.nekosu.neko.NekoKernel

private const val TAG = "NekoSU/ProfileTrim"

object ProfileTrimmer {
    private const val FIRST_APPLICATION_UID = 10_000

    private const val PER_USER_RANGE = 100_000

    data class Result(
        val removed: List<Int> = emptyList(),
        val kept: Int = 0,
        val skipped: Int = 0,
    )

    suspend fun trim(context: Context): Result =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext

            val kernel = NekoKernel.profiles() ?: return@withContext Result()
            if (kernel.isEmpty()) return@withContext Result()

            val pm = app.packageManager
            val removed = mutableListOf<Int>()
            var kept = 0
            var skipped = 0

            for (profile in kernel) {
                val uid = profile.uid
                when (decide(uid, pm)) {
                    Decision.KEEP -> {
                        kept++
                    }

                    Decision.SKIP -> {
                        skipped++
                    }

                    Decision.REMOVE -> {
                        if (NekoKernel.removeProfile(uid)) {
                            removed += uid
                            Log.i(TAG, "trim: removed stale uid=$uid")
                        } else {
                            Log.w(TAG, "trim: remove failed uid=$uid (kernel entry likely gone)")
                            removed += uid
                        }
                    }
                }
            }

            if (removed.isNotEmpty()) {
                SuProfileStore.dropByUid(removed.toSet())
            }
            val result = Result(removed, kept, skipped)
            Log.i(TAG, "trim done total=${kernel.size} removed=${removed.size} kept=$kept skipped=$skipped")
            result
        }

    internal enum class Decision { REMOVE, KEEP, SKIP }

    internal fun decide(
        uid: Int,
        packagesForUid: (Int) -> Array<String>?,
    ): Decision {
        if (uid < FIRST_APPLICATION_UID || uid >= PER_USER_RANGE) return Decision.SKIP
        val packages =
            runCatching { packagesForUid(uid) }.getOrNull()
        return if (packages.isNullOrEmpty()) Decision.REMOVE else Decision.KEEP
    }

    private fun decide(
        uid: Int,
        pm: PackageManager,
    ): Decision = decide(uid) { pm.getPackagesForUid(it) }
}
