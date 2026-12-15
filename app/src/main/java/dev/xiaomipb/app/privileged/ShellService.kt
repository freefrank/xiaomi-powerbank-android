package dev.xiaomipb.app.privileged

import android.content.Context
import androidx.annotation.Keep
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Shizuku UserService：由 Shizuku 在 shell（或 root）身份的独立进程里创建。
 * 只负责执行一条命令并把结果带回来。
 */
@Keep
class ShellService() : IShellService.Stub() {

    @Keep
    constructor(@Suppress("UNUSED_PARAMETER") context: Context) : this()

    override fun exec(command: String): String = runCommand(arrayOf("sh", "-c", command))

    override fun destroy() {
        exitProcess(0)
    }

    companion object {
        /** 执行命令，合并 stdout/stderr，最多等 10 秒。返回 "<退出码>\n<输出>" */
        fun runCommand(argv: Array<String>): String {
            val p = ProcessBuilder(*argv).redirectErrorStream(true).start()
            val out = StringBuilder()
            val reader = Thread {
                runCatching { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } }
            }.apply { start() }
            val done = p.waitFor(10, TimeUnit.SECONDS)
            if (!done) p.destroy()
            reader.join(1000)
            val code = if (done) p.exitValue() else -1
            return "$code\n$out"
        }
    }
}
