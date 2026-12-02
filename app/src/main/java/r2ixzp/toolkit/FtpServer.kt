package r2ixzp.toolkit

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 电脑互传（FTP）：把手机内部存储以 FTP 方式共享出去。
 * 电脑资源管理器地址栏输入 ftp://手机IP:2121 即可像 U 盘一样浏览、下载、上传。
 * App 本身没有存储权限，所有文件操作都走 root。
 */
object FtpServer {

    const val DEFAULT_PORT = 2121
    private const val ROOT = "/storage/emulated/0"
    private val PUBLIC_CMDS = setOf("USER", "PASS", "QUIT", "FEAT", "SYST", "OPTS", "NOOP")

    private var server: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private val pool = Executors.newCachedThreadPool()

    val isRunning: Boolean get() = running.get()

    /** 本次启动随机生成的登录账号/密码（「电脑互传」页展示给用户） */
    @Volatile
    var loginUser: String = ""
        private set
    @Volatile
    var loginPass: String = ""
        private set

    private fun randomCred(): Pair<String, String> {
        val rnd = java.security.SecureRandom()
        fun pick(chars: String, n: Int) =
            (1..n).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        return "xm" + pick("0123456789", 4) to pick("ABCDEFGHJKLMNPQRSTUVWXYZ23456789", 6)
    }

    fun start(port: Int = DEFAULT_PORT): Int {
        stop()
        randomCred().let {
            loginUser = it.first
            loginPass = it.second
        }
        var p = port
        var ss: ServerSocket? = null
        while (p < port + 20 && ss == null) {
            try {
                ss = ServerSocket(p)
            } catch (_: Throwable) {
                p++
            }
        }
        if (ss == null) throw IllegalStateException("FTP 端口被占用")
        server = ss
        running.set(true)
        Thread {
            while (running.get()) {
                try {
                    val s = ss.accept()
                    pool.execute { session(s) }
                } catch (_: Throwable) {
                    if (!running.get()) break
                }
            }
        }.apply { isDaemon = true; name = "ftp-accept" }.start()
        return p
    }

    fun stop() {
        running.set(false)
        try {
            server?.close()
        } catch (_: Throwable) {
        }
        server = null
    }

    private fun session(sock: Socket) {
        var pasv: ServerSocket? = null
        var cwd = "/"
        var renameFrom: String? = null
        var authed = false
        var user = ""
        try {
            sock.soTimeout = 120000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val writer = PrintWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8), true)
            fun reply(text: String) {
                writer.print(text + "\r\n")
                writer.flush()
            }

            fun openData(): Socket? {
                val ps = pasv ?: return null
                pasv = null
                return try {
                    ps.accept()
                } catch (_: Throwable) {
                    null
                } finally {
                    try {
                        ps.close()
                    } catch (_: Throwable) {
                    }
                }
            }

            reply("220 小莫备份工具 · 电脑互传已就绪")
            while (true) {
                val raw = reader.readLine() ?: break
                val sp = raw.indexOf(' ')
                val cmd = (if (sp < 0) raw else raw.substring(0, sp)).uppercase(Locale.US)
                val rawArg = if (sp < 0) "" else raw.substring(sp + 1).trimStart(' ')
                // 部分客户端会给路径加引号；不 trimEnd，避免丢名字里的尾随空格
                val arg = if (rawArg.length >= 2 && rawArg.startsWith("\"") && rawArg.endsWith("\"")) {
                    rawArg.substring(1, rawArg.length - 1)
                } else {
                    rawArg
                }
                // 未登录只允许认证类命令，防止绕过账号密码直接读写文件
                if (!authed && cmd !in PUBLIC_CMDS) {
                    reply("530 请先登录")
                    continue
                }
                when (cmd) {
                    "USER" -> {
                        user = arg
                        reply("331 请输入密码")
                    }
                    "PASS" -> {
                        if (user == loginUser && arg == loginPass) {
                            authed = true
                            reply("230 登录成功")
                        } else {
                            reply("530 账号或密码错误")
                        }
                    }
                    "SYST" -> reply("215 UNIX Type: L8")
                    "FEAT" -> {
                        reply("211-Features:")
                        reply(" UTF8")
                        reply(" SIZE")
                        reply(" MDTM")
                        reply("211 End")
                    }
                    "OPTS" -> reply("200 OK")
                    "PWD", "XPWD" -> reply("257 \"$cwd\" is current directory")
                    "CWD", "XCWD" -> {
                        val p = resolve(cwd, arg)
                        if (isDir(p)) {
                            cwd = p
                            reply("250 目录已切换")
                        } else {
                            reply("550 目录不存在")
                        }
                    }
                    "CDUP", "XCUP" -> {
                        cwd = resolve(cwd, "..")
                        reply("250 OK")
                    }
                    "TYPE" -> reply("200 类型已设置")
                    "PASV" -> {
                        try {
                            pasv?.close()
                        } catch (_: Throwable) {
                        }
                        val ps = ServerSocket(0).apply { soTimeout = 8000 }
                        pasv = ps
                        val ip = sock.localAddress?.hostAddress ?: "0.0.0.0"
                        val n = ip.split('.').map { it.toIntOrNull() ?: 0 }
                        val pt = ps.localPort
                        reply("227 Entering Passive Mode (${n.joinToString(",")},${pt / 256},${pt % 256})")
                    }
                    "EPSV" -> {
                        try {
                            pasv?.close()
                        } catch (_: Throwable) {
                        }
                        val ps = ServerSocket(0).apply { soTimeout = 8000 }
                        pasv = ps
                        reply("229 Entering Extended Passive Mode (|||${ps.localPort}|)")
                    }
                    "LIST", "NLST" -> {
                        // Windows 资源管理器在「显示隐藏文件」时会发 LIST -a / LIST -la，需忽略这些参数
                        var listArg = arg
                        while (listArg.startsWith("-")) {
                            val i = listArg.indexOf(' ')
                            listArg = if (i < 0) "" else listArg.substring(i + 1).trimStart()
                        }
                        val target = if (listArg.isEmpty()) cwd else resolve(cwd, listArg)
                        val lines = if (cmd == "NLST") {
                            // NLST 只返回文件名，用 find 避免 argv 限制
                            Root.su("find ${Root.esc(real(target))} -mindepth 1 -maxdepth 1 -printf '%f\\n' 2>/dev/null")
                                .filter { it.isNotBlank() }
                        } else {
                            listLines(target)
                        }
                        reply("150 正在传输目录列表")
                        val data = openData()
                        if (data == null) {
                            reply("425 无法建立数据连接")
                        } else {
                            try {
                                data.getOutputStream().use { os ->
                                    for (l in lines) os.write((l + "\r\n").toByteArray(Charsets.UTF_8))
                                    os.flush()
                                }
                            } catch (t: Throwable) {
                                Logger.log("FtpServer.list", t)
                            }
                            try { data.close() } catch (_: Throwable) {}
                            reply("226 传输完成")
                        }
                    }
                    "RETR" -> {
                        val rp = real(resolve(cwd, arg))
                        if (!isFile(resolve(cwd, arg))) {
                            reply("550 文件不存在")
                        } else {
                            reply("150 正在发送文件")
                            val data = openData()
                            if (data == null) {
                                reply("425 无法建立数据连接")
                            } else {
                                try {
                                    // 流式读取：大文件不能用 Root.su()（一次性读入内存会 OOM）
                                    val proc = ProcessBuilder("su", "-c", "cat ${Root.esc(rp)}").start()
                                    proc.inputStream.use { ins ->
                                        data.getOutputStream().use { os ->
                                            val buf = ByteArray(128 * 1024)
                                            while (true) {
                                                val n = ins.read(buf)
                                                if (n < 0) break
                                                os.write(buf, 0, n)
                                            }
                                            os.flush()
                                        }
                                    }
                                    try { proc.waitFor() } catch (_: Throwable) {}
                                } catch (t: Throwable) {
                                    Logger.log("FtpServer.retr", t)
                                }
                                try { data.close() } catch (_: Throwable) {}
                                reply("226 传输完成")
                            }
                        }
                    }
                    "STOR", "APPE" -> {
                        val vp = resolve(cwd, arg)
                        reply("150 正在接收文件")
                        val data = openData()
                        if (data == null) {
                            reply("425 无法建立数据连接")
                        } else {
                            try {
                                val redir = if (cmd == "APPE") ">>" else ">"
                                val proc = ProcessBuilder(
                                    "su", "-c", "cat $redir ${Root.esc(real(vp))}"
                                ).start()
                                data.getInputStream().use { ins ->
                                    proc.outputStream.use { os ->
                                        val buf = ByteArray(128 * 1024)
                                        while (true) {
                                            val n = ins.read(buf)
                                            if (n < 0) break
                                            os.write(buf, 0, n)
                                        }
                                        os.flush()
                                    }
                                }
                                try {
                                    proc.waitFor()
                                } catch (_: Throwable) {
                                }
                            } catch (t: Throwable) {
                                Logger.log("FtpServer.stor", t)
                            }
                            try {
                                data.close()
                            } catch (_: Throwable) {
                            }
                            reply("226 上传完成")
                        }
                    }
                    "SIZE" -> {
                        val size = Root.su("stat -c%s ${Root.esc(real(resolve(cwd, arg)))} 2>/dev/null")
                            .firstOrNull()?.trim()?.toLongOrNull()
                        if (size == null) reply("550 无法获取大小") else reply("213 $size")
                    }
                    "MDTM" -> {
                        val ts = Root.su("stat -c%Y ${Root.esc(real(resolve(cwd, arg)))} 2>/dev/null")
                            .firstOrNull()?.trim()?.toLongOrNull()
                        if (ts == null) {
                            reply("550 无法获取时间")
                        } else {
                            val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
                            sdf.timeZone = TimeZone.getTimeZone("UTC")
                            reply("213 " + sdf.format(Date(ts * 1000)))
                        }
                    }
                    "MKD", "XMKD" -> {
                        val vp = resolve(cwd, arg)
                        val ok = Root.suLines(listOf("mkdir -p ${Root.esc(real(vp))}")) {}
                        if (ok) reply("257 \"$vp\" 已创建") else reply("550 创建失败")
                    }
                    "RMD", "XRMD" -> {
                        val vp = resolve(cwd, arg)
                        val ok = Root.suLines(listOf("rm -rf ${Root.esc(real(vp))}")) {}
                        if (ok) reply("250 已删除") else reply("550 删除失败")
                    }
                    "DELE" -> {
                        val vp = resolve(cwd, arg)
                        val ok = Root.suLines(listOf("rm -f ${Root.esc(real(vp))}")) {}
                        if (ok) reply("250 已删除") else reply("550 删除失败")
                    }
                    "RNFR" -> {
                        renameFrom = resolve(cwd, arg)
                        reply("350 请提供新名称")
                    }
                    "RNTO" -> {
                        val from = renameFrom
                        if (from == null) {
                            reply("503 缺少 RNFR")
                        } else {
                            val to = resolve(cwd, arg)
                            val ok = Root.suLines(
                                listOf("mv -f ${Root.esc(real(from))} ${Root.esc(real(to))}")
                            ) {}
                            renameFrom = null
                            if (ok) reply("250 重命名成功") else reply("550 重命名失败")
                        }
                    }
                    "STAT" -> reply("211 小莫备份工具 FTP")
                    "NOOP" -> reply("200 OK")
                    "QUIT" -> {
                        reply("221 再见")
                        break
                    }
                    else -> reply("502 不支持该命令")
                }
            }
        } catch (t: Throwable) {
            Logger.log("FtpServer.session", t)
        } finally {
            try {
                pasv?.close()
            } catch (_: Throwable) {
            }
            try {
                sock.close()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * 生成 Windows 资源管理器能稳定解析的 Unix 风格目录列表。
     * 用 find + 逐文件 stat 替代 glob + 一次性 stat，避免大目录撑爆 argv。
     * 分隔符用 SOH（\u0001），不与任何可打印文件名冲突。
     */
    private fun listLines(vpath: String): List<String> {
        val dir = real(vpath)
        val sep = "\u0001" // SOH，不可打印字符，不会出现在文件名里
        // -printf 输出：权限|大小|时间戳|路径，用 SOH 分隔
        val out = Root.su(
            "find ${Root.esc(dir)} -mindepth 1 -maxdepth 1 -exec stat -c '%A${sep}%s${sep}%Y${sep}%n' {} + 2>/dev/null"
        )
        if (out.isEmpty()) return emptyList()
        val sdf = SimpleDateFormat("MMM dd HH:mm", Locale.US)
        sdf.timeZone = TimeZone.getDefault()
        val sdfYear = SimpleDateFormat("MMM dd  yyyy", Locale.US)
        sdfYear.timeZone = TimeZone.getDefault()
        val now = System.currentTimeMillis()
        val halfYear = 180L * 24 * 3600 * 1000
        return out.mapNotNull { line ->
            val parts = line.split(sep, limit = 4)
            if (parts.size < 4 || parts[0].isEmpty()) return@mapNotNull null
            val name = parts[3].substringAfterLast('/')
            if (name.isEmpty() || name == "." || name == "..") return@mapNotNull null
            val size = parts[1].toLongOrNull() ?: 0L
            val ts = parts[2].toLongOrNull() ?: 0L
            val date = if (now - ts * 1000 > halfYear) {
                sdfYear.format(Date(ts * 1000))
            } else {
                sdf.format(Date(ts * 1000))
            }
            String.format(
                Locale.US, "%-10s 1 root root %12d %s %s",
                parts[0], size, date, name
            )
        }
    }

    /**
     * 路径解析：FTP 路径都是相对于 ROOT（/storage/emulated/0）的虚拟路径。
     * 客户端有时会直接传完整物理路径（/storage/emulated/0/xxx），需先剥掉 ROOT 前缀。
     */
    private fun resolve(cwd: String, arg: String): String {
        // 如果客户端传的是完整物理路径，剥掉 ROOT 前缀变成虚拟路径
        val normalizedArg = when {
            arg.startsWith(ROOT) -> arg.substring(ROOT.length).ifEmpty { "/" }
            else -> arg
        }
        val raw = when {
            normalizedArg.isEmpty() -> cwd
            normalizedArg.startsWith("/") -> normalizedArg
            cwd == "/" -> "/$normalizedArg"
            else -> "$cwd/$normalizedArg"
        }
        val parts = ArrayList<String>()
        for (p in raw.split('/')) {
            when {
                p.isEmpty() || p == "." -> {}
                p == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(p)
            }
        }
        return "/" + parts.joinToString("/")
    }

    private fun real(v: String): String = if (v == "/") ROOT else ROOT + v

    private fun isDir(v: String): Boolean =
        Root.su("test -d ${Root.esc(real(v))} && echo 1").any { it.trim() == "1" }

    private fun isFile(v: String): Boolean =
        Root.su("test -f ${Root.esc(real(v))} && echo 1").any { it.trim() == "1" }
}
