package me.aqnya.nekosu.data

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import me.aqnya.nekosu.R
import me.aqnya.nekosu.neko.NekoKernel

private const val TAG = "NekoSU/SuProfile"

private val SELINUX_CONTEXT_REGEX =
    Regex("^[a-z_][a-z0-9_]*:[a-z_][a-z0-9_]*:[a-z_][a-z0-9_]*(:[a-zA-Z0-9_:,.\\-]+)?$")

internal fun isValidSelinuxContext(value: String): Boolean = SELINUX_CONTEXT_REGEX.matches(value)

data class SuProfile(
    val packageName: String,
    val appUid: Int,
    val allowSu: Boolean = false,
    val runAsUid: Int = 0,
    val runAsGid: Int = 0,
    val groups: Set<Int> = setOf(GROUP_ROOT),
    val capabilities: Set<String> = DEFAULT_CAPABILITIES,
    val namespace: Int = NAMESPACE_INHERIT,
    val umountModules: Boolean = false,
    val context: String = DEFAULT_CONTEXT,
) {
    val isCustom: Boolean
        get() =
            runAsUid != 0 || runAsGid != 0 || groups != setOf(GROUP_ROOT) ||
                capabilities != DEFAULT_CAPABILITIES ||
                namespace != NAMESPACE_INHERIT || umountModules || context != DEFAULT_CONTEXT

    fun reset(): SuProfile = SuProfile(packageName, appUid)

    companion object {
        const val GROUP_ROOT = 0
        const val NAMESPACE_INHERIT = 0
        const val NAMESPACE_GLOBAL = 1
        const val NAMESPACE_INDIVIDUAL = 2
        const val DEFAULT_CONTEXT = "u:r:nksu:s0"

        val DEFAULT_CAPABILITIES: Set<String> =
            linkedSetOf(
                "CAP_CHOWN",
                "CAP_DAC_OVERRIDE",
                "CAP_DAC_READ_SEARCH",
                "CAP_FOWNER",
                "CAP_SETUID",
                "CAP_SETGID",
                "CAP_SYS_ADMIN",
                "CAP_SYS_PTRACE",
            )

        fun default(
            packageName: String,
            appUid: Int,
        ) = SuProfile(packageName, appUid)
    }
}

data class SuGroup(
    val gid: Int,
    val name: String,
    val descRes: Int,
)

val SuGroups =
    listOf(
        SuGroup(0, "root", R.string.su_group_root_desc),
        SuGroup(1000, "system", R.string.su_group_system_desc),
        SuGroup(1005, "adb", R.string.su_group_adb_desc),
        SuGroup(1015, "sdcard_rw", R.string.su_group_sdcard_rw_desc),
        SuGroup(1023, "media_rw", R.string.su_group_media_rw_desc),
        SuGroup(2000, "shell", R.string.su_group_shell_desc),
        SuGroup(3003, "inet", R.string.su_group_inet_desc),
        SuGroup(3004, "net_raw", R.string.su_group_net_raw_desc),
    )

data class SuCapability(
    val name: String,
    val descRes: Int,
    val bit: Int,
    val categoryRes: Int,
)

val SuCapabilities =
    listOf(
        SuCapability("CAP_CHOWN", R.string.cap_desc_chown, 0, R.string.cap_category_fs),
        SuCapability("CAP_DAC_OVERRIDE", R.string.cap_desc_dac_override, 1, R.string.cap_category_fs),
        SuCapability("CAP_DAC_READ_SEARCH", R.string.cap_desc_dac_read_search, 2, R.string.cap_category_fs),
        SuCapability("CAP_FOWNER", R.string.cap_desc_fowner, 3, R.string.cap_category_fs),
        SuCapability("CAP_FSETID", R.string.cap_desc_fsetid, 4, R.string.cap_category_fs),
        SuCapability("CAP_LINUX_IMMUTABLE", R.string.cap_desc_linux_immutable, 9, R.string.cap_category_fs),
        SuCapability("CAP_MKNOD", R.string.cap_desc_mknod, 27, R.string.cap_category_fs),
        SuCapability("CAP_LEASE", R.string.cap_desc_lease, 28, R.string.cap_category_fs),
        SuCapability("CAP_SETFCAP", R.string.cap_desc_setfcap, 31, R.string.cap_category_fs),
        SuCapability("CAP_KILL", R.string.cap_desc_kill, 5, R.string.cap_category_process),
        SuCapability("CAP_SETGID", R.string.cap_desc_setgid, 6, R.string.cap_category_process),
        SuCapability("CAP_SETUID", R.string.cap_desc_setuid, 7, R.string.cap_category_process),
        SuCapability("CAP_SETPCAP", R.string.cap_desc_setpcap, 8, R.string.cap_category_process),
        SuCapability("CAP_SYS_PTRACE", R.string.cap_desc_sys_ptrace, 19, R.string.cap_category_process),
        SuCapability("CAP_SYS_PACCT", R.string.cap_desc_sys_pacct, 20, R.string.cap_category_process),
        SuCapability("CAP_SYS_NICE", R.string.cap_desc_sys_nice, 23, R.string.cap_category_process),
        SuCapability("CAP_WAKE_ALARM", R.string.cap_desc_wake_alarm, 35, R.string.cap_category_process),
        SuCapability("CAP_CHECKPOINT_RESTORE", R.string.cap_desc_checkpoint_restore, 40, R.string.cap_category_process),
        SuCapability("CAP_NET_BIND_SERVICE", R.string.cap_desc_net_bind_service, 10, R.string.cap_category_network),
        SuCapability("CAP_NET_BROADCAST", R.string.cap_desc_net_broadcast, 11, R.string.cap_category_network),
        SuCapability("CAP_NET_ADMIN", R.string.cap_desc_net_admin, 12, R.string.cap_category_network),
        SuCapability("CAP_NET_RAW", R.string.cap_desc_net_raw, 13, R.string.cap_category_network),
        SuCapability("CAP_IPC_LOCK", R.string.cap_desc_ipc_lock, 14, R.string.cap_category_ipc),
        SuCapability("CAP_IPC_OWNER", R.string.cap_desc_ipc_owner, 15, R.string.cap_category_ipc),
        SuCapability("CAP_SYS_RESOURCE", R.string.cap_desc_sys_resource, 24, R.string.cap_category_ipc),
        SuCapability("CAP_BLOCK_SUSPEND", R.string.cap_desc_block_suspend, 36, R.string.cap_category_ipc),
        SuCapability("CAP_SYS_MODULE", R.string.cap_desc_sys_module, 16, R.string.cap_category_kernel),
        SuCapability("CAP_SYS_RAWIO", R.string.cap_desc_sys_rawio, 17, R.string.cap_category_kernel),
        SuCapability("CAP_SYS_CHROOT", R.string.cap_desc_sys_chroot, 18, R.string.cap_category_kernel),
        SuCapability("CAP_SYS_ADMIN", R.string.cap_desc_sys_admin, 21, R.string.cap_category_kernel),
        SuCapability("CAP_SYS_BOOT", R.string.cap_desc_sys_boot, 22, R.string.cap_category_kernel),
        SuCapability("CAP_SYS_TIME", R.string.cap_desc_sys_time, 25, R.string.cap_category_kernel),
        SuCapability("CAP_SYS_TTY_CONFIG", R.string.cap_desc_sys_tty_config, 26, R.string.cap_category_kernel),
        SuCapability("CAP_SYSLOG", R.string.cap_desc_syslog, 34, R.string.cap_category_kernel),
        SuCapability("CAP_PERFMON", R.string.cap_desc_perfmon, 38, R.string.cap_category_kernel),
        SuCapability("CAP_BPF", R.string.cap_desc_bpf, 39, R.string.cap_category_kernel),
        SuCapability("CAP_AUDIT_WRITE", R.string.cap_desc_audit_write, 29, R.string.cap_category_audit),
        SuCapability("CAP_AUDIT_CONTROL", R.string.cap_desc_audit_control, 30, R.string.cap_category_audit),
        SuCapability("CAP_MAC_OVERRIDE", R.string.cap_desc_mac_override, 32, R.string.cap_category_audit),
        SuCapability("CAP_MAC_ADMIN", R.string.cap_desc_mac_admin, 33, R.string.cap_category_audit),
        SuCapability("CAP_AUDIT_READ", R.string.cap_desc_audit_read, 37, R.string.cap_category_audit),
    )

val SuCapabilityCategories = SuCapabilities.map { it.categoryRes }.distinct()

fun capsMask(names: Set<String>): Long =
    names.fold(0L) { mask, name ->
        val bit = SuCapabilities.firstOrNull { it.name == name }?.bit
        if (bit == null) mask else mask or (1L shl bit)
    }

fun capsFromMask(mask: Long): Set<String> =
    SuCapabilities.filterTo(mutableSetOf()) { mask and (1L shl it.bit) != 0L }.map { it.name }.toSet()

object SuProfileStore : PreloadRepository(tag = TAG, timeoutMs = 3_000L) {
    private val _profiles = MutableStateFlow<Map<Int, SuProfile>>(emptyMap())
    val profiles: StateFlow<Map<Int, SuProfile>> = _profiles

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val kernelLock = Mutex()
    
    override suspend fun onPreload(appContext: Context) {
        refreshFromKernel(appContext)
    }

    suspend fun refreshFromKernel(context: Context) {
        val kernel = NekoKernel.profiles() ?: return
        val pm: PackageManager = context.packageManager
        val next = _profiles.value.toMutableMap()
        val allowed = kernel.mapTo(mutableSetOf()) { it.uid }

        next.replaceAll { _, profile ->
            if (profile.appUid in allowed) profile else profile.copy(allowSu = false)
        }
        for (entry in kernel) {
            val existing = next[entry.uid]
            val pkg =
                existing?.packageName?.takeIf { it.isNotBlank() }
                    ?: runCatching { pm.getPackagesForUid(entry.uid)?.firstOrNull() }.getOrNull()
                    ?: "uid ${entry.uid}"
            next[entry.uid] =
                (existing ?: SuProfile(pkg, entry.uid)).copy(
                    packageName = pkg,
                    allowSu = true,
                    capabilities = capsFromMask(entry.caps),
                    namespace = entry.namespace,
                    context = entry.domain,
                )
        }
        _profiles.value = next
    }

    fun get(uid: Int): SuProfile? = _profiles.value[uid]

    fun save(profile: SuProfile) {
        _profiles.value = _profiles.value.toMutableMap().apply { put(profile.appUid, profile) }
        syncKernel(profile)
    }

    fun reset(uid: Int) {
        val previous = _profiles.value[uid]
        _profiles.value = _profiles.value.toMutableMap().apply { remove(uid) }
        syncKernel((previous ?: SuProfile("uid $uid", uid)).copy(allowSu = false))
    }

    fun dropByUid(uids: Set<Int>) {
        if (uids.isEmpty()) return
        _profiles.value = _profiles.value.toMutableMap().apply { uids.forEach { key -> remove(key) } }
        uids.forEach { uid ->
            syncKernel(SuProfile("uid $uid", uid, allowSu = false))
        }
    }

    private fun syncKernel(profile: SuProfile) {
        if (!NekoKernel.available) return
        scope.launch {
            kernelLock.withLock { applyKernel(profile) }
        }
    }
}

internal interface KernelOps {
    fun setProfile(
        uid: Int,
        caps: Long,
        domain: String,
        ns: Int,
        rootUid: Int,
    ): Boolean

    fun removeProfile(uid: Int): Boolean
}

internal object NekoKernelOps : KernelOps {
    override fun setProfile(
        uid: Int,
        caps: Long,
        domain: String,
        ns: Int,
        rootUid: Int,
    ): Boolean = NekoKernel.setProfile(uid, caps, domain, ns, rootUid)

    override fun removeProfile(uid: Int): Boolean = NekoKernel.removeProfile(uid)
}

internal fun applyKernel(
    profile: SuProfile,
    kernel: KernelOps = NekoKernelOps,
) {
    val uid = profile.appUid
    if (profile.allowSu) {
        val caps = capsMask(profile.capabilities)
        val domain = profile.context.takeIf { isValidSelinuxContext(it) } ?: SuProfile.DEFAULT_CONTEXT
        if (!kernel.setProfile(uid, caps, domain, profile.namespace, profile.runAsUid)) {
            Log.w(TAG, "set profile failed uid=$uid")
        }
        return
    }
    if (!kernel.removeProfile(uid)) Log.w(TAG, "remove profile failed uid=$uid")
}
