package r2ixzp.toolkit

import com.topjohnwu.superuser.Shell

object Root {
    /** 是否已获取 root shell */
    val isRoot: Boolean get() = Shell.isAppGrantedRoot() == true

    /** 确保拿到 root shell，失败返回 false */
    fun ensure(): Boolean {
        return try {
            Shell.getShell().isRoot
        } catch (e: Throwable) {
            Logger.log("Root.ensure", e)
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
