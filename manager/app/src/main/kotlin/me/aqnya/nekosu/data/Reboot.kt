package me.aqnya.nekosu.data

import me.aqnya.nekosu.R

enum class RebootTarget(
    val reason: String,
    val labelRes: Int,
) {
    SYSTEM("", R.string.reboot_system),
    USERSPACE("userspace", R.string.reboot_userspace),
    RECOVERY("recovery", R.string.reboot_recovery),
    BOOTLOADER("bootloader", R.string.reboot_bootloader),
    EDL("edl", R.string.reboot_edl),
}

object Reboot {
    fun targets(userspaceSupported: Boolean): List<RebootTarget> =
        buildList {
            add(RebootTarget.SYSTEM)
            if (userspaceSupported) add(RebootTarget.USERSPACE)
            add(RebootTarget.RECOVERY)
            add(RebootTarget.BOOTLOADER)
            add(RebootTarget.EDL)
        }

    fun shellCommand(target: RebootTarget): String {
        val args = if (target.reason.isEmpty()) "" else " ${target.reason}"
        val reboot = "/system/bin/svc power reboot$args || /system/bin/reboot$args"
        return when (target) {
            RebootTarget.RECOVERY -> "/system/bin/input keyevent 26; $reboot"
            else -> reboot
        }
    }

    suspend fun perform(target: RebootTarget) {
        RootShell.exec(shellCommand(target))
    }
}
