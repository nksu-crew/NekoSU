package me.aqnya.nekosu.neko

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong

internal interface NekoLibC : Library {
    fun prctl(
        option: Int,
        arg2: NativeLong,
        arg3: NativeLong,
        arg4: NativeLong,
        arg5: NativeLong,
    ): Int

    fun setresuid(
        ruid: Int,
        euid: Int,
        suid: Int,
    ): Int

    fun getuid(): Int
}

internal val nekoLibC: NekoLibC by lazy { Native.load("c", NekoLibC::class.java) }
