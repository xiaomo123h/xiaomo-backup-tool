package r2ixzp.toolkit

import java.util.concurrent.TimeUnit

object Root {
    /** su 的调用方式：优先 su -c，失败则退回“启动 su 后把脚本写进标准输入”（libsu 的做法） */
    private enum class Mode { CMD, STDIN }

    /** 已确认拿到 root 权限（授权成功后缓存，避免每次进页面都重新探测） */
    @Volatile
    private var granted = false

    @Volatile
    private var mode: Mode = Mode.CMD

    /**
     * 命令是否切到 init 的挂载命名空间执行。
     * 安卓 11 起普通 root shell 继承应用自己的挂载命名空间，里面看不到别的应用的
     * /data 目录（ls /data/user/0 只剩几个包），必须进全局命名空间才能读写应用数据。
     * 老系统/虚拟机上 nsenter 不可用时退回普通 su -c。
     */
    @Volatile
    private var globalNs: Boolean? = null

    val isRoot: Boolean get() = granted

    /** 复位所有缓存（点「刷新」或授权变化后重新探测用） */
    fun reset() {
        granted = false
        mode = Mode.CMD
        globalNs = null
    }

    /**
     * 确保能拿到 root。
     * 先试 su -c id；有些定制 su（云手机自带权限工具等）不认 -c，
     * 就退回把命令写进 su 标准输入的方式，两种都失败才算没有 root。
     */
    fun ensure(timeoutSec: Long = 30): Boolean {
        if (granted) return true
        if (probe(Mode.CMD, timeoutSec)) {
            mode = Mode.CMD
            granted = true
            Logger.log("Root.ensure", "su -c 可用")
            return true
        }
        if (probe(Mode.STDIN, timeoutSec)) {
            mode = Mode.STDIN
            globalNs = false
            granted = true
            Logger.log("Root.ensure", "su -c 不可用，改用标准输入方式")
            return true
        }
        Logger.log("Root.ensure", "未获取 root")
        return false
    }

    /** 同步执行，返回标准输出（stderr 合并进输出） */
    fun su(vararg cmds: String): List<String> = exec(cmds.joinToString("\n"), 120)

    fun suString(cmd: String): String = su(cmd).joinToString("\n")

    /** 同步执行并逐行回调（在调用线程），返回是否成功 */
    fun suLines(cmds: List<String>, onLine: (String) -> Unit): Boolean {
        var p: Process? = null
        return try {
            val proc = spawn(mode, cmds.joinToString("\n"), mode == Mode.CMD && useGlobalNs())
            p = proc
            proc.inputStream.bufferedReader().useLines { lines -> lines.forEach(onLine) }
            val code = proc.waitFor()
            if (code != 0) onLine("exit code: $code")
            code == 0
        } catch (t: Throwable) {
            Logger.log("Root.suLines", t)
            onLine("!!root shell 不可用")
            false
        } finally {
            p?.let { if (it.isAlive) it.destroy() }
        }
    }

    fun esc(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun probe(m: Mode, timeoutSec: Long): Boolean {
        // 只验证能不能拿到 uid=0，命名空间的事等真正执行命令时再探测，避免启动时多等一轮
        return runScript(m, "id", timeoutSec, false).any { it.contains("uid=0") }
    }

    /** 探测能否进 init 挂载命名空间（相当于 libsu 的 --mount-master） */
    private fun useGlobalNs(): Boolean {
        globalNs?.let { return it }
        val ok = runScript(Mode.CMD, "nsenter -t 1 -m -- /system/bin/sh -c id", 8, false)
            .any { it.contains("uid=0") }
        globalNs = ok
        Logger.log("Root", if (ok) "root 命令走 init 挂载命名空间" else "root 命令走应用挂载命名空间")
        return ok
    }

    private fun spawn(m: Mode, script: String, ns: Boolean): Process {
        val p: Process
        if (m == Mode.CMD) {
            // 进命名空间时脚本从 stdin 喂给命名空间里的 sh，避免多层引号转义；
            // 程序前面必须有 --，否则 nsenter 会把 sh 的 -s 当成自己的选项
            val cmd = if (ns) "nsenter -t 1 -m -- /system/bin/sh -s" else script
            p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        } else {
            p = ProcessBuilder("su").redirectErrorStream(true).start()
        }
        if (m == Mode.STDIN) {
            p.outputStream.write((script + "\nexit\n").toByteArray())
            p.outputStream.flush()
        } else if (ns) {
            p.outputStream.write(script.toByteArray())
            p.outputStream.flush()
        }
        p.outputStream.close()
        return p
    }

    /** 一次性执行脚本并收集输出；超时则杀掉进程，避免 su 卡死时界面一直转圈 */
    private fun exec(script: String, timeoutSec: Long): List<String> {
        val ns = mode == Mode.CMD && useGlobalNs()
        return runScript(mode, script, timeoutSec, ns)
    }

    private fun runScript(m: Mode, script: String, timeoutSec: Long, ns: Boolean): List<String> {
        var p: Process? = null
        return try {
            val proc = spawn(m, script, ns)
            p = proc
            Thread {
                try {
                    if (!proc.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                        Logger.log("Root.exec", "命令超时：${script.take(120)}")
                        proc.destroy()
                    }
                } catch (_: Throwable) {
                }
            }.apply { isDaemon = true }.start()
            proc.inputStream.bufferedReader().readLines()
        } catch (t: Throwable) {
            Logger.log("Root.exec", t)
            emptyList()
        } finally {
            p?.let { if (it.isAlive) it.destroy() }
        }
    }
}