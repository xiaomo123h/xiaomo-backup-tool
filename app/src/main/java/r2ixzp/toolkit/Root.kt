package r2ixzp.toolkit

import com.topjohnwu.superuser.Shell

object Root {
    /** 是否已获取 root shell */
    val isRoot: Boolean get() = Shell.isAppGrantedRoot() == true

    /**
     * 检测 root（带超时）：部分机型/虚拟机里 su 会一直停在授权框或干脆不返回，
     * 不设超时的话首页会永远卡在「正在检查 Root 权限」。
     */
    fun ensure(timeoutMs: Long = 10_000): Boolean {
        val task = java.util.concurrent.FutureTask<Boolean> {
            try {
                Shell.getShell().isRoot
            } catch (e: Throwable) {
                Logger.log("Root.ensure", e)
                false
            }
        }
        Thread(task, "root-ensure").apply { isDaemon = true }.start()
        return try {
            task.get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: Throwable) {
            Logger.log("Root.ensure.timeout", "等待 root 授权超时（${timeoutMs}ms）")
            task.cancel(true)
            false
        }
    }

    /** 同步执行，返回标准输出；shell 死亡(code -1)时重建并重试一次 */
    fun su(vararg cmds: String): List<String> {
        for (attempt in 0..1) {
            try {
                val r = Shell.cmd(*cmds).exec()
                if (r.code != -1) return r.out
            } catch (e: Throwable) {
                Logger.log("Root.su", e)
            }
            recreate()
        }
        return emptyList()
    }

    private fun recreate() {
        try {
            Shell.getShell()
        } catch (e: Throwable) {
            Logger.log("Root.recreate", e)
        }
    }

    fun suString(cmd: String): String = su(cmd).joinToString("\n")

    /** 同步执行并逐行回调（在调用线程），返回是否成功；stderr 以 "ERR: " 前缀一并回调 */
    fun suLines(cmds: List<String>, onLine: (String) -> Unit): Boolean {
        for (attempt in 0..1) {
            try {
                val out = object : com.topjohnwu.superuser.CallbackList<String>() {
                    override fun onAddElement(s: String) { onLine(s) }
                }
                val err = object : com.topjohnwu.superuser.CallbackList<String>() {
                    override fun onAddElement(s: String) { onLine("ERR: $s") }
                }
                val result = Shell.cmd(*cmds.toTypedArray()).to(out, err).exec()
                if (result.code != -1) {
                    if (result.code != 0) onLine("exit code: ${result.code}")
                    return result.isSuccess
                }
            } catch (e: Throwable) {
                Logger.log("Root.suLines", e)
            }
            recreate()
        }
        onLine("!!root shell 不可用")
        return false
    }

    fun esc(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
