package me.aqnya.nekosu.neko

import dev.ioctl.Ioctl

// Linux arm64 (asm-generic) syscall numbers; the app ships arm64-v8a only.
internal object NekoSyscall {
    private const val SYS_SETRESUID = 147L
    private const val SYS_PRCTL = 167L
    private const val SYS_GETUID = 174L

    fun prctl(option: Int): Int = Ioctl.syscall(SYS_PRCTL, option.toLong(), 0L, 0L, 0L, 0L).toInt()

    fun setresuid(
        ruid: Int,
        euid: Int,
        suid: Int,
    ): Int =
        Ioctl
            .syscall(
                SYS_SETRESUID,
                ruid.toLong(),
                euid.toLong(),
                suid.toLong(),
            ).toInt()

    fun getuid(): Int = Ioctl.syscall(SYS_GETUID).toInt()
}
