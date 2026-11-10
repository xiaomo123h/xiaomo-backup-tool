package r2ixzp.toolkit

import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BackupManager {
    private val ENV = "export PATH=${Env.BIN_DIR}:\$PATH; . ${Env.RC} >/dev/null 2>&1"
    private val cpIdFmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)

    /** 与原版一致：cpId 用毫秒时间戳 */
    fun newCpId(): String = System.currentTimeMillis().toString()

    fun backupHome(): String = Prefs.backupHome.trimEnd('/')

    // ---------------- 应用列表 ----------------

    fun listUsers(): List<Pair<Int, String>> {
        val out = Root.suString("pm list users 2>/dev/null")
        val users = ArrayList<Pair<Int, String>>()
        val re = Regex("UserInfo\\{(\\d+):([^:}]+)")
        for (m in re.findAll(out)) {
            users.add(m.groupValues[1].toInt() to m.groupValues[2])
        }
        if (users.isEmpty()) users.add(0 to "机主")
        return users
    }

    fun listPackages(userId: Int, showSystem: Boolean): Triple<List<String>, Set<String>, Set<String>> {
        val all = Root.su("pm list packages --user $userId 2>/dev/null")
            .map { it.removePrefix("package:").trim() }.filter { it.isNotEmpty() }
        val sys = Root.su("pm list packages -s --user $userId 2>/dev/null")
            .map { it.removePrefix("package:").trim() }.toSet()
        val frozen = Root.su("pm list packages -d --user $userId 2>/dev/null")
            .map { it.removePrefix("package:").trim() }.toSet()
        val filtered = if (showSystem) all else all.filter { it !in sys }
        return Triple(filtered, sys, frozen)
    }

    /** user0 用 PackageManager 补全名称/图标/版本；其他用户仅用包名 */
    fun enrichUser0(ctx: Context, entries: List<AppEntry>) {
        val pm = ctx.packageManager
        val infos = try {
            pm.getInstalledPackages(PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS)
        } catch (e: Throwable) {
            Logger.log("enrich", e); emptyList()
        }
        // 部分 ROM（红魔/中兴等）批量接口会漏包，记录数量便于诊断
        Logger.log("enrichUser0", Throwable("getInstalledPackages=${infos.size}"))
        val map = infos.associateBy { it.packageName }
        for (e in entries) {
            // 批量结果缺包时逐个兜底查询
            val pi = map[e.pkg] ?: try {
                pm.getPackageInfo(e.pkg, 0)
            } catch (t: Throwable) {
                Logger.log("enrichOne:${e.pkg}", t); null
            } ?: continue
            try {
                val ai = pi.applicationInfo
                var label = pm.getApplicationLabel(ai)?.toString().orEmpty()
                if (label.isEmpty()) label = ai.loadLabel(pm)?.toString().orEmpty()
                e.label = label
                e.versionName = pi.versionName ?: ""
                e.versionCode = pi.longVersionCode
                e.firstInstall = pi.firstInstallTime
                e.lastUpdate = pi.lastUpdateTime
            } catch (t: Throwable) {
                Logger.log("enrich:${e.pkg}", t)
            }
        }
    }

    fun icon(ctx: Context, pkg: String): android.graphics.drawable.Drawable? {
        return try {
            ctx.packageManager.getApplicationIcon(pkg)
        } catch (t: Throwable) {
            null
        }
    }

    // ---------------- 图标缓存（已卸载应用的备份仍显示原图标） ----------------

    fun saveIconCache(ctx: Context, pkg: String, icon: android.graphics.drawable.Drawable?) {
        if (icon == null) return
        try {
            val bmp = if (icon is android.graphics.drawable.BitmapDrawable) {
                icon.bitmap
            } else {
                val b = android.graphics.Bitmap.createBitmap(
                    96, 96, android.graphics.Bitmap.Config.ARGB_8888
                )
                val c = android.graphics.Canvas(b)
                icon.setBounds(0, 0, 96, 96)
                icon.draw(c)
                b
            }
            java.io.File(ctx.filesDir, "icons").mkdirs()
            java.io.FileOutputStream(java.io.File(ctx.filesDir, "icons/$pkg.png")).use {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        } catch (t: Throwable) {
            Logger.log("saveIconCache", t)
        }
    }

    fun loadIconCache(ctx: Context, pkg: String): android.graphics.drawable.Drawable? {
        return try {
            val f = java.io.File(ctx.filesDir, "icons/$pkg.png")
            if (f.isFile) android.graphics.drawable.BitmapDrawable(
                ctx.resources, android.graphics.BitmapFactory.decodeFile(f.absolutePath)
            ) else null
        } catch (t: Throwable) {
            null
        }
    }

    /** 缓存没有时，从备份的 apk 压缩包里提取 base.apk 解析图标 */
    fun iconFromBackup(ctx: Context, pkg: String, cpId: String): android.graphics.drawable.Drawable? {
        return try {
            val dir = "${backupHome()}/AppBackup/$pkg"
            val tar = Root.su("ls ${Root.esc(dir)}/$cpId-apk.tar* 2>/dev/null | head -1")
                .firstOrNull()?.trim()
            if (tar.isNullOrEmpty()) return null
            val work = java.io.File(ctx.cacheDir, "apkicon")
            work.mkdirs()
            val tarOut = java.io.File(work, "$pkg.tar")
            val apkOut = java.io.File(work, "$pkg.apk")
            Root.suLines(
                listOf(
                    ENV,
                    "decompress ${Root.esc(tar)} ${Root.esc(tarOut.absolutePath)} >/dev/null 2>&1",
                    "tar -xf ${Root.esc(tarOut.absolutePath)} -C ${Root.esc(work.absolutePath)} base.apk 2>/dev/null",
                    "mv ${Root.esc(work.absolutePath + "/base.apk")} ${Root.esc(apkOut.absolutePath)} 2>/dev/null",
                    "rm -f ${Root.esc(tarOut.absolutePath)}",
                    "chmod 644 ${Root.esc(apkOut.absolutePath)}"
                )
            ) {}
            if (!apkOut.isFile) return null
            val ai = ctx.packageManager
                .getPackageArchiveInfo(apkOut.absolutePath, 0)?.applicationInfo ?: return null
            ai.sourceDir = apkOut.absolutePath
            ai.publicSourceDir = apkOut.absolutePath
            val d = ctx.packageManager.getApplicationIcon(ai)
            apkOut.delete()
            d
        } catch (t: Throwable) {
            Logger.log("iconFromBackup", t)
            null
        }
    }

    // ---------------- 备份信息 AppBackup.Info ----------------

    private fun jsonEscape(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"")

    fun writeBackupInfo(pkg: String, e: AppEntry, cpId: String) {
        val path = "${backupHome()}/AppBackup/$pkg/AppBackup.Info"
        val time = if (cpId.length == 14 && cpId.startsWith("20")) {
            try { cpIdFmt.parse(cpId)?.time ?: System.currentTimeMillis() } catch (t: Throwable) {
                System.currentTimeMillis()
            }
        } else cpId.toLongOrNull() ?: System.currentTimeMillis()
        // 已存在则保留 note 和 cpNotes
        val oldRaw = readBackupInfoRaw(pkg)
        val o = try {
            if (oldRaw != null) JSONObject(oldRaw) else JSONObject()
        } catch (t: Throwable) { JSONObject() }
        o.put("backupTime", time)
        o.put("backupTime2", e.lastUpdate)
        o.put("name", e.displayLabel)
        o.put("versionCode", e.versionCode)
        o.put("versionName", e.versionName)
        if (!o.has("note")) o.put("note", "")
        if (!o.has("cpNotes")) o.put("cpNotes", JSONObject())
        Root.su("printf '%s' ${Root.esc(o.toString())} > ${Root.esc(path)}")
    }

    private fun readBackupInfoRaw(pkg: String): String? {
        val p = "${backupHome()}/AppBackup/$pkg/AppBackup.Info"
        val out = Root.suString("cat ${Root.esc(p)} 2>/dev/null")
        return out.trim().ifEmpty { null }
    }

    // ---------------- 备份 / 恢复 ----------------

    /** mode 形如 "apk; user; data"；cpIdOverride 用于覆盖备份（沿用原 cpId） */
    fun backupApps(
        userId: Int, apps: List<AppEntry>, mode: String,
        cpIdOverride: String? = null,
        onLine: (String) -> Unit
    ): Boolean {
        val cpIds = HashMap<String, String>()
        val cmds = ArrayList<String>()
        cmds.add(ENV)
        cmds.add("app_init $userId ${Root.esc(backupHome())} 1 0")
        cmds.add("compress_init ${Root.esc(Prefs.backupExt)} ${Prefs.compressLevel}")
        for (a in apps) {
            val cpId = cpIdOverride ?: newCpId()
            cpIds[a.pkg] = cpId
            cmds.add("app_backup ${a.pkg} $cpId ${Root.esc(mode)}")
        }
        var failed = false
        val ok = Root.suLines(cmds) { line ->
            if (line.startsWith("!!") || line.contains("错误")) failed = true
            onLine(line)
        }
        if (ok && !failed) {
            for (a in apps) writeBackupInfo(a.pkg, a, cpIds[a.pkg] ?: "")
        }
        return ok && !failed
    }

    fun restoreApps(
        userId: Int, targets: List<Pair<AppEntry, String>>, mode: String,
        onLine: (String) -> Unit
    ): Boolean {
        val compat = if (Prefs.compatibilityMode) 1 else 0
        val cmds = ArrayList<String>()
        cmds.add(ENV)
        cmds.add("app_init $userId ${Root.esc(backupHome())} 0 $compat")
        for ((a, cpId) in targets) {
            if (cpId.isEmpty()) {
                onLine("!!未找到备份:${a.pkg}")
                return false
            }
            cmds.add("app_restore ${a.pkg} $cpId ${Root.esc(mode)}")
        }
        var failed = false
        val ok = Root.suLines(cmds) { line ->
            if (line.startsWith("!!") || line.contains("错误")) failed = true
            onLine(line)
        }
        return ok && !failed
    }

    /** 应用管理操作：freeze=pm disable, thaw=pm enable, uninstall, clear, stop */
    fun appOp(op: String, userId: Int, pkg: String): String {
        val cmd = when (op) {
            "stop" -> "am force-stop --user $userId $pkg"
            "freeze" -> "pm disable --user $userId $pkg"
            "thaw" -> "pm enable --user $userId $pkg"
            "uninstall" -> "pm uninstall --user $userId $pkg"
            "clear" -> "pm clear --user $userId $pkg"
            else -> return "unknown op"
        }
        return Root.suString("$cmd 2>&1; echo exit=\$?")
    }

    fun launch(pkg: String): String {
        return Root.suString("monkey -p $pkg -c android.intent.category.LAUNCHER 1 2>&1 | tail -2")
    }

    // ---------------- 备份列表 / 管理 ----------------

    private val fileRe = Regex("^(.+)-(apk|apk_obb|user|user_de|data)\\.tar(\\.\\w+)?$")

    fun listBackups(): List<BackupEntry> {
        val home = backupHome()
        val script = "$ENV; H=${Root.esc(home)}; " +
            "[ -d \"\$H/AppBackup\" ] || exit 0; cd \"\$H/AppBackup\" || exit 0; " +
            "for d in */; do d=\${d%/}; echo \"===\$d\"; " +
            "[ -f \"\$d/AppBackup.Info\" ] && cat \"\$d/AppBackup.Info\"; echo; echo '---'; " +
            "ls -1 \"\$d\"; done"
        val lines = Root.su(script)
        val out = ArrayList<BackupEntry>()
        var cur: BackupEntry? = null
        var inFiles = false
        val infoBuf = StringBuilder()
        fun flush() {
            val c = cur ?: return
            val raw = infoBuf.toString().trim()
            if (raw.startsWith("{")) {
                try {
                    val o = JSONObject(raw)
                    c.name = o.optString("name")
                    c.note = o.optString("note")
                    c.versionName = o.optString("versionName")
                    c.versionCode = o.optInt("versionCode")
                    c.backupTime = o.optLong("backupTime")
                    // 解析每次备份的独立备注
                    val cn = o.optJSONObject("cpNotes")
                    if (cn != null) {
                        val it = cn.keys()
                        while (it.hasNext()) {
                            val k = it.next()
                            c.cpNotes[k] = cn.optString(k)
                        }
                    }
                } catch (t: Throwable) {
                    Logger.log("parseInfo", t)
                }
            }
            c.cpIds.sortDescending()
            out.add(c)
        }
        for (line in lines) {
            when {
                line.startsWith("===") -> {
                    flush()
                    cur = BackupEntry(line.removePrefix("==="))
                    infoBuf.setLength(0)
                    inFiles = false
                }
                line == "---" -> inFiles = true
                inFiles -> {
                    val m = fileRe.matchEntire(line.trim())
                    if (m != null) {
                        val cp = m.groupValues[1]
                        if (cp !in cur!!.cpIds) cur!!.cpIds.add(cp)
                        val part = when (m.groupValues[2]) {
                            "apk", "apk_obb" -> "apk"
                            "user", "user_de" -> "user"
                            else -> "data"
                        }
                        cur!!.cpParts.getOrPut(cp) { HashSet() }.add(part)
                    }
                }
                else -> infoBuf.append(line)
            }
        }
        flush()
        return out
    }

    fun deleteBackup(pkg: String, cpId: String?) {
        val dir = "${backupHome()}/AppBackup/$pkg"
        if (cpId == null) {
            Root.su("rm -rf ${Root.esc(dir)}")
        } else {
            Root.su("rm -f ${Root.esc(dir)}/$cpId-*.tar*")
        }
    }

    /** 只删除某次备份的指定分区；删完若目录只剩 AppBackup.Info 则整目录删除 */
    fun deleteBackupParts(pkg: String, cpId: String, parts: Set<String>) {
        val dir = "${backupHome()}/AppBackup/$pkg"
        val pats = ArrayList<String>()
        if ("apk" in parts) { pats.add("$cpId-apk.tar*"); pats.add("$cpId-apk_obb.tar*") }
        if ("user" in parts) { pats.add("$cpId-user.tar*"); pats.add("$cpId-user_de.tar*") }
        if ("data" in parts) pats.add("$cpId-data.tar*")
        if (pats.isEmpty()) return
        val script = buildString {
            append("D=${Root.esc(dir)}; rm -f")
            for (p in pats) append(" \"\$D\"/$p")
            append("; left=\$(ls -1A \"\$D\" 2>/dev/null); ")
            append("if [ -z \"\$left\" ] || [ \"\$left\" = \"AppBackup.Info\" ]; then rm -rf \"\$D\"; fi")
        }
        Root.su(script)
    }

    /** 某次备份各部分(apk/user/data)的压缩包总大小（字节） */
    fun backupPartSizes(pkg: String, cpId: String): Map<String, Long> {
        val dir = "${backupHome()}/AppBackup/$pkg"
        val out = Root.su(
            "cd ${Root.esc(dir)} 2>/dev/null && for f in $cpId-*.tar*; do " +
                "[ -f \"\$f\" ] && echo \"\$f \$(stat -c%s \"\$f\")\"; done"
        )
        val map = linkedMapOf("apk" to 0L, "user" to 0L, "data" to 0L)
        for (line in out) {
            val sp = line.lastIndexOf(' ')
            if (sp <= 0) continue
            val name = line.substring(0, sp)
            val size = line.substring(sp + 1).trim().toLongOrNull() ?: continue
            val key = when {
                name.contains("-apk.") || name.contains("-apk_obb.") -> "apk"
                name.contains("-user.") || name.contains("-user_de.") -> "user"
                name.contains("-data.") -> "data"
                else -> continue
            }
            map[key] = (map[key] ?: 0L) + size
        }
        return map
    }

    fun setBackupNote(pkg: String, note: String) {
        val p = "${backupHome()}/AppBackup/$pkg/AppBackup.Info"
        val raw = readBackupInfoRaw(pkg)
        val json = try {
            val o = if (raw != null) JSONObject(raw) else JSONObject()
            o.put("note", note)
            if (!o.has("name")) o.put("name", pkg)
            o.toString()
        } catch (t: Throwable) {
            """{"name":"${jsonEscape(pkg)}","note":"${jsonEscape(note)}"}"""
        }
        Root.su("printf '%s' ${Root.esc(json)} > ${Root.esc(p)}")
    }

    /** 设置某次备份(cpId)的自定义名称；note 为空时清除 */
    fun setBackupCpNote(pkg: String, cpId: String, note: String) {
        val p = "${backupHome()}/AppBackup/$pkg/AppBackup.Info"
        val raw = readBackupInfoRaw(pkg)
        val json = try {
            val o = if (raw != null) JSONObject(raw) else JSONObject()
            if (!o.has("name")) o.put("name", pkg)
            val cn = if (o.has("cpNotes")) o.getJSONObject("cpNotes") else JSONObject()
            if (note.isEmpty()) cn.remove(cpId) else cn.put(cpId, note)
            o.put("cpNotes", cn)
            o.toString()
        } catch (t: Throwable) {
            val cnObj = JSONObject()
            if (note.isNotEmpty()) cnObj.put(cpId, note)
            """{"name":"${jsonEscape(pkg)}","cpNotes":$cnObj}"""
        }
        Root.su("printf '%s' ${Root.esc(json)} > ${Root.esc(p)}")
    }

    // ---------------- 文件备份 ----------------

    data class FsItem(val path: String, val name: String, val isDir: Boolean)

    fun listDir(path: String): List<FsItem> {
        val p = if (path.isEmpty()) "/sdcard" else path
        val out = Root.su("ls -1Ap ${Root.esc(p)} 2>/dev/null")
        val items = ArrayList<FsItem>()
        for (line in out) {
            if (line.isBlank()) continue
            val isDir = line.endsWith("/")
            val name = line.trimEnd('/')
            if (name == "." || name == "..") continue
            items.add(FsItem(p.trimEnd('/') + "/" + name, name, isDir))
        }
        return items.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    fun backupFiles(sources: List<String>, onLine: (String) -> Unit): Boolean {
        val outDir = "${backupHome()}/FileBackup"
        val cmds = ArrayList<String>()
        cmds.add(ENV)
        cmds.add("compress_init ${Root.esc(Prefs.backupExt)} ${Prefs.compressLevel}")
        for (s in sources) {
            cmds.add("file_backup ${Root.esc(s)} ${Root.esc(outDir)}")
        }
        var failed = false
        val ok = Root.suLines(cmds) { line ->
            if (line.startsWith("!!") || line.contains("错误")) failed = true
            onLine(line)
        }
        return ok && !failed
    }

    fun restoreFile(archive: String, targetDir: String, onLine: (String) -> Unit): Boolean {
        val cmds = listOf(ENV, "file_restore ${Root.esc(archive)} ${Root.esc(targetDir)}")
        var failed = false
        val ok = Root.suLines(cmds) { line ->
            if (line.startsWith("!!") || line.contains("错误")) failed = true
            onLine(line)
        }
        return ok && !failed
    }
}
