package dev.xiaomipb.app.privileged

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import dev.xiaomipb.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 能否用 shell / root 身份执行命令 */
sealed class ShellAccess {
    data object ShizukuReady : ShellAccess()
    data object ShizukuNeedsPermission : ShellAccess()
    data object ShizukuNotRunning : ShellAccess()
    data object ShizukuTooOld : ShellAccess()
    data object Root : ShellAccess()
    data object None : ShellAccess()
}

class CommandResult(val exitCode: Int, val output: String) {
    val ok get() = exitCode == 0
}

/**
 * 通过 Shizuku（shell 身份）或 root 执行命令。
 * Shizuku 优先：它不会弹 root 授权，而且无线调试启动后就有 shell 权限。
 */
class PrivilegedShell(private val context: Context) {

    private var service: IShellService? = null

    private val serviceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .tag("xpb-shell")
            .version(BuildConfig.VERSION_CODE)
            .debuggable(BuildConfig.DEBUG)
    }

    fun shizukuInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0); true
    }.getOrDefault(false)

    fun access(): ShellAccess {
        if (shizukuRunning()) {
            return when {
                Shizuku.isPreV11() -> ShellAccess.ShizukuTooOld
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShellAccess.ShizukuReady
                else -> ShellAccess.ShizukuNeedsPermission
            }
        }
        if (hasSu()) return ShellAccess.Root
        return if (shizukuInstalled()) ShellAccess.ShizukuNotRunning else ShellAccess.None
    }

    private fun shizukuRunning() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun hasSu() = SU_PATHS.any { File(it).exists() }

    /** 弹出 Shizuku 授权框，返回是否同意 */
    suspend fun requestShizukuPermission(): Boolean = suspendCancellableCoroutine { cont ->
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode != REQUEST_CODE) return
                Shizuku.removeRequestPermissionResultListener(this)
                if (cont.isActive) cont.resume(grantResult == PackageManager.PERMISSION_GRANTED)
            }
        }
        Shizuku.addRequestPermissionResultListener(listener)
        cont.invokeOnCancellation { Shizuku.removeRequestPermissionResultListener(listener) }
        Shizuku.requestPermission(REQUEST_CODE)
    }

    suspend fun exec(command: String, access: ShellAccess): CommandResult = when (access) {
        ShellAccess.ShizukuReady -> parse(withContext(Dispatchers.IO) { shizukuService().exec(command) })
        ShellAccess.Root -> withContext(Dispatchers.IO) {
            parse(ShellService.runCommand(arrayOf("su", "-c", command)))
        }
        else -> throw IllegalStateException("没有可用的 shell 权限")
    }

    private fun parse(raw: String): CommandResult {
        val nl = raw.indexOf('\n')
        val code = raw.substring(0, if (nl < 0) raw.length else nl).trim().toIntOrNull() ?: -1
        return CommandResult(code, if (nl < 0) "" else raw.substring(nl + 1))
    }

    private suspend fun shizukuService(): IShellService {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        return withTimeout(10_000) {
            suspendCancellableCoroutine { cont ->
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        if (binder == null || !binder.pingBinder()) {
                            if (cont.isActive) cont.resumeWithException(IllegalStateException("Shizuku 服务无效"))
                            return
                        }
                        val s = IShellService.Stub.asInterface(binder)
                        service = s
                        if (cont.isActive) cont.resume(s)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        service = null
                    }
                }
                Shizuku.bindUserService(serviceArgs, conn)
            }
        }
    }

    fun release() {
        if (service != null && shizukuRunning()) {
            runCatching { Shizuku.unbindUserService(serviceArgs, null, true) }
        }
        service = null
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        private const val REQUEST_CODE = 0x5850
        private val SU_PATHS = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
            "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su",
        )
    }
}
