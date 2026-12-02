package r2ixzp.toolkit

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 局域网互传：一台手机作为服务端提供备份目录，另一台手机通过 HTTP 下载。
 * 备份文件位于共享存储，App 自身无存储权限，读取与写入统一走 root 命令。
 */
object LanTransfer {

    const val DEFAULT_PORT = 8080

    private var server: ServerSocket? = null
    private val running = AtomicBoolean(false)
    private val pool = Executors.newCachedThreadPool()

    val isRunning: Boolean get() = running.get()

    data class RemoteFile(val pkg: String, val cpId: String, val type: String, val size: Long, val name: String)
    data class RemoteBackup(val cpId: String, val time: String, val files: List<RemoteFile>)
    data class RemoteGroup(val pkg: String, val appName: String, val versionName: String, val backups: List<RemoteBackup>)

    // ---------------- 服务端 ----------------

    /** 本机局域网 IPv4 地址，取不到返回 null */
    fun localIp(): String? {
        val candidates = ArrayList<String>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr.isLoopbackAddress || addr !is Inet4Address) continue
                    val ip = addr.hostAddress ?: continue
                    candidates.add(ip)
                }
            }
        } catch (t: Throwable) {
            Logger.log("LanTransfer.localIp", t)
        }
        return candidates.firstOrNull {
            it.startsWith("192.168.") || it.startsWith("10.") || it.startsWith("172.")
        } ?: candidates.firstOrNull()
    }

    /** 启动服务，返回实际监听端口 */
    fun start(port: Int = DEFAULT_PORT): Int {
        stop()
        var p = port
        var ss: ServerSocket? = null
        while (p < port + 20 && ss == null) {
            try {
                ss = ServerSocket(p)
            } catch (t: Throwable) {
                p++
            }
        }
        if (ss == null) throw IllegalStateException("端口被占用，请重试")
        server = ss
        running.set(true)
        Thread {
            while (running.get()) {
                try {
                    val sock = ss.accept()
                    pool.execute { handle(sock) }
                } catch (t: Throwable) {
                    if (!running.get()) break
                }
            }
        }.apply { isDaemon = true; name = "lan-http" }.start()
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

    private fun handle(sock: Socket) {
        try {
            sock.soTimeout = 20000
            val input = BufferedInputStream(sock.getInputStream())
            val head = StringBuilder()
            var tail = 0
            while (head.length < 8192) {
                val b = input.read()
                if (b < 0) return
                head.append(b.toChar())
                tail = (tail shl 8) or b
                if (tail == 0x0D0A0D0A || tail == 0x0A0A) break
            }
            val lines = head.lineSequence().toList()
            val first = lines.firstOrNull().orEmpty()
            val parts = first.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1]
            val headers = HashMap<String, String>()
            for (line in lines.drop(1)) {
                val i = line.indexOf(':')
                if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
            }
            val out = BufferedOutputStream(sock.getOutputStream())
            when {
                method == "GET" && path.startsWith("/list") -> {
                    respond(out, "200 OK", "application/json; charset=utf-8",
                        listJson().toByteArray(Charsets.UTF_8))
                }
                method == "GET" && path.startsWith("/file") -> sendFile(out, path)
                else -> respond(out, "200 OK", "text/plain; charset=utf-8",
                    "小莫备份工具 · 局域网互传\n".toByteArray(Charsets.UTF_8))
            }
        } catch (t: Throwable) {
            Logger.log("LanTransfer.handle", t)
        } finally {
            try {
                sock.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun respond(out: BufferedOutputStream, status: String, contentType: String, body: ByteArray) {
        out.write(
            ("HTTP/1.1 $status\r\nContent-Type: $contentType\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        out.write(body)
        out.flush()
    }

    private fun sendFile(out: BufferedOutputStream, path: String) {
        val query = path.substringAfter('?', "")
        val rel = query.split('&').firstOrNull { it.startsWith("p=") }
            ?.removePrefix("p=")?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty()
        if (rel.isEmpty() || rel.contains("..")) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return
        }
        val target = File(File(BackupManager.backupHome(), "AppBackup"), rel)
        val proc = try {
            ProcessBuilder("su", "-c", "cat ${Root.esc(target.absolutePath)}").start()
        } catch (t: Throwable) {
            Logger.log("LanTransfer.sendFile", t)
            null
        }
        if (proc == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return
        }
        val size = Root.su("stat -c%s ${Root.esc(target.absolutePath)} 2>/dev/null")
            .firstOrNull()?.trim()?.toLongOrNull() ?: -1L
        val fileName = rel.substringAfterLast('/').ifEmpty { "backup${Prefs.backupExt}" }
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n" +
                "Content-Disposition: attachment; filename=\"$fileName\"\r\n" +
                (if (size > 0) "Content-Length: $size\r\n" else "") +
                "Connection: close\r\n\r\n").toByteArray()
        )
        val buf = ByteArray(128 * 1024)
        proc.inputStream.use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                out.flush()
            }
        }
        try {
            proc.waitFor()
        } catch (_: Throwable) {
        }
    }

    private fun listJson(): String {
        val home = BackupManager.backupHome()
        val script = "H=" + Root.esc(home) + "/AppBackup; [ -d \"\$H\" ] || exit 0; cd \"\$H\" || exit 0; " +
            "for d in */; do d=\${d%/}; " +
            "for f in \"\$d\"/*; do [ -f \"\$f\" ] && echo \"\$d|\${f##*/}|\$(stat -c%s \"\$f\" 2>/dev/null)\"; " +
            "done; done"
        val lines = Root.su(script)

        val pkgMap = LinkedHashMap<String, MutableList<Triple<String, String, Long>>>()
        for (line in lines) {
            val cols = line.split('|')
            if (cols.size < 3) continue
            val pkg = cols[0]
            val name = cols[1]
            val size = cols[2].trim().toLongOrNull() ?: 0L
            pkgMap.getOrPut(pkg) { mutableListOf() }.add(Triple(pkg, name, size))
        }

        val sdf = java.text.SimpleDateFormat("yy-MM-dd HH:mm", java.util.Locale.getDefault())
        val items = JSONArray()
        for ((pkg, files) in pkgMap) {
            val infoPath = "$home/AppBackup/$pkg/AppBackup.Info"
            val infoLines = Root.su("cat ${Root.esc(infoPath)} 2>/dev/null")
            var appName = pkg
            var versionName = ""
            try {
                val info = JSONObject(infoLines.joinToString(""))
                appName = info.optString("name", pkg).ifEmpty { pkg }
                versionName = info.optString("versionName", "")
            } catch (_: Throwable) {
            }

            val cpMap = LinkedHashMap<String, MutableList<Triple<String, Long, String>>>()
            for ((_, fname, size) in files) {
                if (fname == "AppBackup.Info") continue
                val dash = fname.indexOf('-')
                val dot = fname.indexOf('.')
                if (dash < 0 || dot < 0 || dot <= dash) continue
                val cpId = fname.substring(0, dash)
                val type = fname.substring(dash + 1, dot)
                cpMap.getOrPut(cpId) { mutableListOf() }.add(Triple(type, size, fname))
            }

            val backups = JSONArray()
            for ((cpId, flist) in cpMap) {
                val time = try { sdf.format(java.util.Date(cpId.toLong())) } catch (_: Throwable) { cpId }
                val fArr = JSONArray()
                for ((type, size, fname) in flist) {
                    fArr.put(JSONObject().put("type", type).put("size", size).put("name", fname))
                }
                backups.put(JSONObject().put("cpId", cpId).put("time", time).put("files", fArr))
            }

            if (backups.length() > 0) {
                items.put(JSONObject()
                    .put("pkg", pkg)
                    .put("appName", appName)
                    .put("versionName", versionName)
                    .put("backups", backups))
            }
        }
        return JSONObject().put("items", items).toString()
    }

    // ---------------- 客户端 ----------------

    fun normalizeBase(input: String): String {
        var s = input.trim()
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
        return s.trimEnd('/')
    }

    fun fetchList(base: String): List<RemoteGroup> {
        val conn = URL("$base/list").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 6000
            conn.readTimeout = 20000
            conn.requestMethod = "GET"
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val items = JSONObject(text).optJSONArray("items") ?: JSONArray()
            val groups = ArrayList<RemoteGroup>()
            for (i in 0 until items.length()) {
                val o = items.getJSONObject(i)
                val pkg = o.optString("pkg")
                val appName = o.optString("appName", pkg)
                val versionName = o.optString("versionName", "")
                val ba = o.optJSONArray("backups") ?: continue
                val backups = ArrayList<RemoteBackup>()
                for (j in 0 until ba.length()) {
                    val b = ba.getJSONObject(j)
                    val cpId = b.optString("cpId")
                    val time = b.optString("time", cpId)
                    val fa = b.optJSONArray("files") ?: continue
                    val files = ArrayList<RemoteFile>()
                    for (k in 0 until fa.length()) {
                        val f = fa.getJSONObject(k)
                        val type = f.optString("type")
                        val size = f.optLong("size")
                        // 文件名以对方实际文件为准；老版本服务端没带 name 时按当前备份格式补全
                        val name = f.optString("name").ifEmpty { "$cpId-$type${Prefs.backupExt}" }
                        files.add(RemoteFile(pkg, cpId, type, size, name))
                    }
                    if (files.isNotEmpty()) backups.add(RemoteBackup(cpId, time, files))
                }
                if (backups.isNotEmpty()) groups.add(RemoteGroup(pkg, appName, versionName, backups))
            }
            groups.sortByDescending { g -> g.backups.maxOfOrNull { it.cpId.toLongOrNull() ?: 0L } ?: 0L }
            return groups
        } finally {
            conn.disconnect()
        }
    }

    /** 下载到本地临时文件，返回实际字节数；shouldCancel 返回 true 时中途停止 */
    fun download(base: String, f: RemoteFile, dest: File, onProgress: (Long) -> Unit,
                 shouldCancel: (() -> Boolean)? = null): Long {
        val rel = URLEncoder.encode("${f.pkg}/${f.name}", "UTF-8")
        val conn = URL("$base/file?p=$rel").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 6000
            conn.readTimeout = 30000
            conn.requestMethod = "GET"
            dest.parentFile?.mkdirs()
            var total = 0L
            conn.inputStream.use { ins ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        if (shouldCancel?.invoke() == true) break
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        onProgress(total)
                    }
                }
            }
            return total
        } finally {
            conn.disconnect()
        }
    }

    /** 把临时文件写入本机备份目录（走 root，失败时退回普通文件复制） */
    fun saveToBackup(tmp: File, pkg: String, name: String): Boolean {
        val dir = "${BackupManager.backupHome()}/AppBackup/$pkg"
        val dst = "$dir/$name"
        val ok = Root.suLines(
            listOf(
                "mkdir -p ${Root.esc(dir)}",
                "cp -f ${Root.esc(tmp.absolutePath)} ${Root.esc(dst)}",
                "chmod 644 ${Root.esc(dst)}"
            )
        ) {}
        if (ok) return true
        return try {
            val d = File(dir)
            d.mkdirs()
            tmp.copyTo(File(d, name), overwrite = true)
            true
        } catch (t: Throwable) {
            Logger.log("LanTransfer.save", t)
            false
        }
    }

    fun humanSize(b: Long): String = when {
        b >= 1024L * 1024 * 1024 -> String.format("%.2f GB", b / 1024.0 / 1024 / 1024)
        b >= 1024L * 1024 -> String.format("%.1f MB", b / 1024.0 / 1024)
        b >= 1024L -> String.format("%.1f KB", b / 1024.0)
        else -> "$b B"
    }
}
