package me.aqnya.nekosu.neko

import android.system.Os
import android.util.Log
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import dev.ioctl.Errno
import dev.ioctl.Ioctl
import dev.ioctl.IoctlRequest
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

object NekoIoctl {
    private const val TAG = "NekoSU/Ioctl"

    private const val IOC_MAGIC = 'F'.code
    private const val PRCTL_GET_CTL_FD = 203
    private const val CTL_FD_SUFFIX = "[fmac_ctl]"

    private const val UID_SIZE = 4
    private const val BUF_CMD_SIZE = 16
    private const val UAPI_FEATURE_SIZE = 8
    private const val VERSION_TEXT_MAX = 64
    private const val FEATURE_TEXT_MAX = 1024
    private const val PROFILE_TEXT_MAX = 64 * 1024

    // struct nksu_profile is packed: uid, caps, domain[64], ns, root_uid.
    private const val PROFILE_SIZE = 84
    private const val PROFILE_DOMAIN_OFFSET = 12
    private const val PROFILE_DOMAIN_MAX = 63
    private const val PROFILE_NS_OFFSET = 76
    private const val PROFILE_ROOT_UID_OFFSET = 80

    private val IOC_REMOVE_PROFILE = IoctlRequest.iow(IOC_MAGIC, 25, UID_SIZE)
    private val IOC_SET_PROFILE = IoctlRequest.iow(IOC_MAGIC, 10, PROFILE_SIZE)
    private val IOC_GET_PROFILES = IoctlRequest.iowr(IOC_MAGIC, 13, BUF_CMD_SIZE)
    private val IOC_GET_VERSION = IoctlRequest.ior(IOC_MAGIC, 14, VERSION_TEXT_MAX)
    private val IOC_FEATURE_LIST = IoctlRequest.ior(IOC_MAGIC, 15, FEATURE_TEXT_MAX)
    private val IOC_FEATURE_GET = IoctlRequest.iowr(IOC_MAGIC, 16, UAPI_FEATURE_SIZE)
    private val IOC_FEATURE_SET = IoctlRequest.iow(IOC_MAGIC, 17, UAPI_FEATURE_SIZE)

    private interface LibC : Library {
        fun prctl(
            option: Int,
            arg2: NativeLong,
            arg3: NativeLong,
            arg4: NativeLong,
            arg5: NativeLong,
        ): Int
    }

    private val libc: LibC by lazy { Native.load("c", LibC::class.java) }

    @Volatile
    private var cachedFd = -1

    private val fdLock = Any()

    fun version(): String? =
        call {
            val fd = controlFdOrNull() ?: return@call null
            val buffer = ByteArray(VERSION_TEXT_MAX)
            if (Ioctl.ioctl(fd, IOC_GET_VERSION, buffer) < 0) return@call null
            decodeCString(buffer)
        }

    fun available(): Boolean = version() != null

    fun removeProfile(uid: Int): Boolean {
        if (uid < 0) {
            Log.w(TAG, "remove profile: negative uid $uid")
            return false
        }
        return call {
            val fd = controlFdOrNull() ?: return@call false
            val payload = ByteArray(UID_SIZE)
            littleEndian(payload).putInt(0, uid)
            val rc = Ioctl.ioctl(fd, IOC_REMOVE_PROFILE, payload)
            if (rc < 0) {
                val errno = Ioctl.errno()
                if (errno != Errno.ENOENT) {
                    Log.w(TAG, "remove profile failed uid=$uid errno=$errno")
                    return@call false
                }
            }
            true
        } ?: false
    }

    fun listProfiles(): String? =
        call {
            val fd = controlFdOrNull() ?: return@call null
            val data = Memory(PROFILE_TEXT_MAX.toLong())
            try {
                data.clear()
                val cmd = ByteArray(BUF_CMD_SIZE)
                littleEndian(cmd)
                    .putLong(0, Pointer.nativeValue(data))
                    .putInt(8, PROFILE_TEXT_MAX)
                    .putInt(12, 0)
                val rc = Ioctl.ioctl(fd, IOC_GET_PROFILES, cmd)
                if (rc < 0) {
                    Log.w(TAG, "get profiles failed errno=${Ioctl.errno()}")
                    return@call null
                }
                decodeCString(data.getByteArray(0, minOf(rc, PROFILE_TEXT_MAX)))
            } finally {
                data.close()
            }
        }

    fun setProfile(
        uid: Int,
        caps: Long,
        domain: String,
        ns: Int,
        rootUid: Int,
    ): Boolean =
        call {
            val fd = controlFdOrNull() ?: return@call false
            val payload = ByteArray(PROFILE_SIZE)
            val buffer = littleEndian(payload)
            buffer.putInt(0, uid)
            buffer.putLong(4, caps)
            val domainBytes = domain.toByteArray(Charsets.UTF_8)
            val domainLength = minOf(domainBytes.size, PROFILE_DOMAIN_MAX)
            domainBytes.copyInto(payload, PROFILE_DOMAIN_OFFSET, endIndex = domainLength)
            buffer.putInt(PROFILE_NS_OFFSET, ns)
            buffer.putInt(PROFILE_ROOT_UID_OFFSET, rootUid)
            val rc = Ioctl.ioctl(fd, IOC_SET_PROFILE, payload)
            if (rc < 0) {
                Log.w(TAG, "set profile failed uid=$uid errno=${Ioctl.errno()}")
                return@call false
            }
            true
        } ?: false

    fun featureList(): String? =
        call {
            val fd = controlFdOrNull() ?: return@call null
            val buffer = ByteArray(FEATURE_TEXT_MAX)
            if (Ioctl.ioctl(fd, IOC_FEATURE_LIST, buffer) < 0) return@call null
            decodeCString(buffer)
        }

    fun featureGet(id: Int): Long? =
        call {
            val fd = controlFdOrNull() ?: return@call null
            val payload = ByteArray(UAPI_FEATURE_SIZE)
            littleEndian(payload).putInt(0, id)
            if (Ioctl.ioctl(fd, IOC_FEATURE_GET, payload) < 0) return@call null
            littleEndian(payload).getInt(4).toUInt().toLong()
        }

    fun featureSet(
        id: Int,
        value: Long,
    ): Boolean =
        call {
            val fd = controlFdOrNull() ?: return@call false
            val payload = ByteArray(UAPI_FEATURE_SIZE)
            littleEndian(payload)
                .putInt(0, id)
                .putInt(4, value.toInt())
            val rc = Ioctl.ioctl(fd, IOC_FEATURE_SET, payload)
            if (rc < 0) {
                Log.w(TAG, "set feature failed id=$id errno=${Ioctl.errno()}")
                return@call false
            }
            true
        } ?: false

    private fun controlFdOrNull(): Int? {
        if (cachedFd >= 0) return cachedFd
        return runCatching {
            synchronized(fdLock) {
                if (cachedFd >= 0) return@synchronized cachedFd
                val zero = NativeLong(0)
                libc.prctl(PRCTL_GET_CTL_FD, zero, zero, zero, zero)
                val fd = findControlFd()
                if (fd >= 0) cachedFd = fd
                fd
            }
        }.onFailure { Log.w(TAG, "acquire control fd failed", it) }
            .getOrNull()
            ?.takeIf { it >= 0 }
    }

    private fun findControlFd(): Int {
        val names = File("/proc/self/fd").list() ?: return -1
        for (name in names) {
            val fd = name.toIntOrNull() ?: continue
            val target = runCatching { Os.readlink("/proc/self/fd/$name") }.getOrNull() ?: continue
            if (target.endsWith(CTL_FD_SUFFIX)) return fd
        }
        return -1
    }

    private fun decodeCString(bytes: ByteArray): String {
        var end = 0
        while (end < bytes.size && bytes[end] != 0.toByte()) end++
        return bytes.decodeToString(0, end)
    }

    private fun littleEndian(bytes: ByteArray): ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private inline fun <T> call(block: () -> T?): T? =
        runCatching(block)
            .onFailure { Log.w(TAG, "ioctl call failed", it) }
            .getOrNull()
}
