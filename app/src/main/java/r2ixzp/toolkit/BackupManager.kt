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
            val id = m.groupValues[1].toInt()
            var name = m.groupValues[2]
            // 厂商双开用户内部名不统一（double_lay_zte_clone / XSpace 等），统一显示为「应用双开」
            if (id == 999 || name.contains("clone", true) || name.contains("double_lay", true) ||
                name.contains("xspace", true)) name = "应用双开"
            users.add(id to name)
        }
        if (users.isEmpty()) users.add(0 to "机主")
        return users
    }

    fun listPackages(userId: Int, showSystem: Boolean): Triple<List<String>, Set<String>, Set<String>> {
        // 三条 pm 命令放在同一个 root shell 里执行，用标记行分段：
        // 原来要开 3 次 shell，改成 1 次，列表加载少等两个来回
        val out = Root.su(
            "echo '##ALL'",
            "pm list packages --user $userId 2>/dev/null",
            "echo '##SYS'",
            "pm list packages -s --user $userId 2>/dev/null",
            "echo '##FROZEN'",
            "pm list packages -d --user $userId 2>/dev/null"
        )
        val all = ArrayList<String>()
        val sys = HashSet<String>()
        val frozen = HashSet<String>()
        var section = 0
        for (raw in out) {
            when (raw.trim()) {
                "##ALL" -> { section = 0; continue }
                "##SYS" -> { section = 1; continue }
                "##FROZEN" -> { section = 2; continue }
            }
            val p = raw.removePrefix("package:").trim()
            // 包名不含空白，过滤掉 pm 的提示/警告行
            if (p.isEmpty() || p.any { it.isWhitespace() }) continue
            when (section) {
                0 -> all.add(p)
                1 -> sys.add(p)
                2 -> frozen.add(p)
            }
        }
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
        val map = infos.associateBy { it.packageName }
        val fill: (AppEntry, android.content.pm.PackageInfo) -> Unit = { e, pi ->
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
        // 部分 ROM（Android 17 / 定制隐私保护）批量接口只返回极少数包（如 1 个），
        // 这里对缺包的应用逐个兜底查询，保证名称/版本/图标都能取到；
        // 不再把「批量数量偏少」当成异常写入错误日志
        val missed = java.util.concurrent.atomic.AtomicInteger(0)
        val need = entries.filter { it.pkg !in map }
        val quick = entries.filter { it.pkg in map }
        for (e in quick) fill(e, map.getValue(e.pkg))
        if (need.isNotEmpty()) {
            // 逐个查询是几百次跨进程调用，串行很慢；分 4 个线程并行，首屏加载明显更快
            val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
            try {
                val tasks = need.map { e ->
                    pool.submit {
                        val pi = try {
                            pm.getPackageInfo(e.pkg, 0)
                        } catch (t: Throwable) {
                            missed.incrementAndGet(); null
                        }
                        if (pi != null) fill(e, pi)
                    }
                }
                for (t in tasks) t.get()
            } catch (t: Throwable) {
                Logger.log("enrichParallel", t)
            } finally {
                pool.shutdown()
            }
        }
        // 只有当确有应用连逐个查询都取不到信息时才记录一次，便于定位（正常设备为 0，不写日志）
        if (missed.get() > 0) Logger.log("enrichUser0", "有 ${missed.get()} 个应用无法读取包信息（批量接口返回 ${infos.size} 个）")
    }

    /** 非机主用户兜底：备份里没有元数据时用当前用户包信息补名称/版本，至少不显示包名 */
    fun enrichFallback(ctx: Context, entries: List<AppEntry>) {
        val pm = ctx.packageManager
        for (e in entries) {
            if (e.label.isNotEmpty() && e.versionName.isNotEmpty()) continue
            val pi = try { pm.getPackageInfo(e.pkg, 0) } catch (t: Throwable) { continue }
            try {
                if (e.label.isEmpty()) e.label = pm.getApplicationLabel(pi.applicationInfo)?.toString().orEmpty()
                if (e.versionName.isEmpty()) {
                    e.versionName = pi.versionName ?: ""
                    e.versionCode = pi.longVersionCode
                }
            } catch (t: Throwable) {
                Logger.log("enrichFallback:${e.pkg}", t)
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

    fun saveIconCache(
        ctx: Context,
        pkg: String,
        icon: android.graphics.drawable.Drawable?,
        updatedAt: Long = 0L
    ) {
        if (icon == null) return
        try {
            val f = java.io.File(ctx.filesDir, "icons/$pkg.png")
            // 缓存依然新鲜（应用没更新过）就不重复编码写盘：
            // 原来每次刷新列表都会给几百个应用重写 PNG，白白拖慢加载并产生大量 IO
            if (f.isFile && f.lastModified() >= updatedAt) return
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

    fun writeBackupInfo(pkg: String, e: AppEntry, cpId: String, ssaid: String? = null) {
        val path = "${backupHome()}/AppBackup/$pkg/AppBackup.Info"
        val time = if (cpId.length == 14 && cpId.startsWith("20")) {
            try { cpIdFmt.parse(cpId)?.time ?: System.currentTimeMillis() } catch (t: Throwable) {
                System.currentTimeMillis()
            }
        } else cpId.toLongOrNull() ?: System.currentTimeMillis()
        // 已存在则保留 note、cpNotes、ssaid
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
        // 每次备份单独记录 SSAID（cpId -> 值），覆盖备份时更新同一条
        val ss = o.optJSONObject("ssaid") ?: JSONObject()
        if (ssaid.isNullOrEmpty()) ss.remove(cpId) else ss.put(cpId, ssaid)
        o.put("ssaid", ss)
        Root.su("printf '%s' ${Root.esc(o.toString())} > ${Root.esc(path)}")
    }

    private fun readBackupInfoRaw(pkg: String): String? {
        val p = "${backupHome()}/AppBackup/$pkg/AppBackup.Info"
        val out = Root.suString("cat ${Root.esc(p)} 2>/dev/null")
        return out.trim().ifEmpty { null }
    }

    // ---------------- 备份 / 恢复 ----------------

    /** 备份 / 恢复 / 删除发生后置为 true，首页 onResume 才需要全量重扫 */
    @Volatile
    var dataDirty = false

    /** mode 形如 "apk; user; data" */
    fun backupApps(
        userId: Int, apps: List<AppEntry>, mode: String,
        onLine: (String) -> Unit
    ): Boolean {
        dataDirty = true
        val cpIds = HashMap<String, String>()
        val cmds = ArrayList<String>()
        cmds.add(ENV)
        cmds.add("app_init $userId ${Root.esc(backupHome())} 1 0")
        cmds.add("compress_init ${Prefs.backupExt} ${Prefs.compressLevel}")
        for (a in apps) {
            val cpId = newCpId()
            cpIds[a.pkg] = cpId
            cmds.add("app_backup ${a.pkg} $cpId ${Root.esc(mode)}")
        }
        var failed = false
        val ssaid = HashMap<String, String>()
        val ok = Root.suLines(cmds) { line ->
            // ssaid 读取失败只影响该应用的身份还原，不算备份失败
            if (line.startsWith("ssaid:")) {
                val rest = line.removePrefix("ssaid:")
                val i = rest.indexOf(':')
                if (i > 0) ssaid[rest.substring(0, i)] = rest.substring(i + 1)
            } else if (!line.startsWith("!!ssaid:") &&
                (line.startsWith("!!") || line.contains("错误"))
            ) failed = true
            onLine(line)
        }
        if (ok && !failed) {
            for (a in apps) writeBackupInfo(a.pkg, a, cpIds[a.pkg] ?: "", ssaid[a.pkg])
        }
        return ok && !failed
    }

    /** 恢复所需空间估算：优先用压缩包内记录的解压后大小，取不到按压缩包 ×3 估算 */
    private fun estimateRestoreBytes(targets: List<Pair<AppEntry, String>>, mode: String): Long {
        val parts = mode.split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (parts.isEmpty() || targets.isEmpty()) return 0L
        val pairs = targets.filter { it.second.isNotEmpty() }
            .joinToString(" ") { "${it.first.pkg}:${it.second}" }
        if (pairs.isEmpty()) return 0L
        val home = backupHome()
        val script = "$ENV; H=${Root.esc(home)}/AppBackup; " +
            "for pair in $pairs; do p=\${pair%:*}; c=\${pair#*:}; d=\"\$H/\$p\"; " +
            "[ -d \"\$d\" ] || continue; for f in \"\$d/\$c\"-*.tar*; do [ -f \"\$f\" ] || continue; " +
            "s=\$(stat -c%s \"\$f\" 2>/dev/null); u=\$(zstd -l \"\$f\" 2>/dev/null | tail -1 | awk '{print \$4}'); " +
            "echo \"\${f##*/}|\$s|\$u\"; done; done"
        var total = 0L
        for (line in Root.su(script)) {
            val cols = line.split('|')
            if (cols.size < 2) continue
            val name = cols[0]
            val type = name.substringAfter('-', "").substringBefore('.')
            val want = when (type) {
                "apk", "apk_obb" -> "apk" in parts
                "user", "user_de" -> "user" in parts
                "data" -> "data" in parts
                "media" -> "media" in parts
                else -> false
            }
            if (!want) continue
            val packed = cols[1].trim().toLongOrNull() ?: continue
            val unpacked = cols.getOrNull(2)?.trim()?.toLongOrNull() ?: 0L
            total += when {
                unpacked > 0L -> unpacked
                Prefs.backupExt == ".tar" -> packed
                else -> packed * 3
            }
        }
        return total
    }

    /** /data 分区可用字节数，取不到返回 0（视为未知，不拦截） */
    private fun availableBytes(): Long {
        val line = Root.su("df -k /data 2>/dev/null").lastOrNull { it.contains("/") && !it.startsWith("Filesystem") }
            ?: return 0L
        val cols = line.trim().split(Regex("\\s+"))
        val kb = cols.getOrNull(3)?.toLongOrNull() ?: return 0L
        return kb * 1024
    }

    fun restoreApps(
        userId: Int, targets: List<Pair<AppEntry, String>>, mode: String,
        force: Boolean = false,
        onLine: (String) -> Unit
    ): Boolean {
        dataDirty = true
        // 空间预检：空间不够时直接拦下，避免恢复到一半失败还破坏了原数据
        if (!force) {
            val need = estimateRestoreBytes(targets, mode)
            val avail = availableBytes()
            if (need > 0 && avail > 0 && need > avail) {
                onLine("!!存储空间不足：恢复约需 ${LanTransfer.humanSize(need)}，当前可用 ${LanTransfer.humanSize(avail)}")
                onLine("提示：先清理空间再试，或勾选「强制恢复」跳过检查")
                return false
            }
        }
        val compat = if (Prefs.compatibilityMode) 1 else 0
        // 取出每次备份记录的 SSAID，恢复应用数据后一并还原
        val backups = try { listBackups().associateBy { it.pkg } } catch (t: Throwable) {
            Logger.log("restore:listBackups", t); emptyMap()
        }
        val cmds = ArrayList<String>()
        cmds.add(ENV)
        // 强制恢复：脚本里解析/解压失败也不回滚，继续尽力恢复
        if (force) cmds.add("FORCE_RESTORE=1")
        cmds.add("app_init $userId ${Root.esc(backupHome())} 0 $compat")
        for ((a, cpId) in targets) {
            if (cpId.isEmpty()) {
                onLine("!!未找到备份:${a.pkg}")
                return false
            }
            cmds.add("app_restore ${a.pkg} $cpId ${Root.esc(mode)}")
            // SSAID 属于应用身份，只有勾选 user 分区时才还原；失败不影响数据恢复
            val sv = backups[a.pkg]?.cpSsaid?.get(cpId)
            if (mode.contains("user") && !sv.isNullOrEmpty()) {
                cmds.add("ssaid_restore_value ${Root.esc(a.pkg)} ${Root.esc(sv)} || echo '!!ssaid:还原失败'")
            }
        }
        var failed = false
        val ok = Root.suLines(cmds) { line ->
            if (!line.startsWith("!!ssaid:") &&
                (line.startsWith("!!") || line.contains("错误")) && !force
            ) failed = true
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

    private val fileRe = Regex("^(.+)-(apk|apk_obb|user|user_de|data|media)\\.tar(\\.\\w+)?$")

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
                    // 解析每次备份记录的 SSAID
                    val ss = o.optJSONObject("ssaid")
                    if (ss != null) {
                        val it = ss.keys()
                        while (it.hasNext()) {
                            val k = it.next()
                            c.cpSsaid[k] = ss.optString(k)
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
                            "media" -> "media"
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
        dataDirty = true
        val dir = "${backupHome()}/AppBackup/$pkg"
        if (cpId == null) {
            Root.su("rm -rf ${Root.esc(dir)}")
        } else {
            // 删完这次备份后若目录空了（或只剩 AppBackup.Info），把空文件夹也一并删掉
            val script = buildString {
                append("D=${Root.esc(dir)}; rm -f \"\$D\"/$cpId-*.tar*; ")
                append("left=\$(ls -1A \"\$D\" 2>/dev/null); ")
                append("if [ -z \"\$left\" ] || [ \"\$left\" = \"AppBackup.Info\" ]; then rm -rf \"\$D\"; fi")
            }
            Root.su(script)
            removeBackupSsaid(pkg, cpId)
        }
    }

    /** 删除某次备份时一并清掉它的 SSAID 记录 */
    private fun removeBackupSsaid(pkg: String, cpId: String) {
        val p = "${backupHome()}/AppBackup/$pkg/AppBackup.Info"
        val raw = readBackupInfoRaw(pkg) ?: return
        val o = try { JSONObject(raw) } catch (t: Throwable) { return }
        val ss = o.optJSONObject("ssaid") ?: return
        if (!ss.has(cpId)) return
        ss.remove(cpId)
        o.put("ssaid", ss)
        Root.su("printf '%s' ${Root.esc(o.toString())} > ${Root.esc(p)}")
    }

    /** 只删除某次备份的指定分区；删完若目录只剩 AppBackup.Info 则整目录删除 */
    fun deleteBackupParts(pkg: String, cpId: String, parts: Set<String>) {
        dataDirty = true
        val dir = "${backupHome()}/AppBackup/$pkg"
        val pats = ArrayList<String>()
        if ("apk" in parts) { pats.add("$cpId-apk.tar*"); pats.add("$cpId-apk_obb.tar*") }
        if ("user" in parts) { pats.add("$cpId-user.tar*"); pats.add("$cpId-user_de.tar*") }
        if ("data" in parts) pats.add("$cpId-data.tar*")
        // media 分区以前漏了匹配，只勾 media 时会一个文件都不删
        if ("media" in parts) pats.add("$cpId-media.tar*")
        if (pats.isEmpty()) return
        val script = buildString {
            append("D=${Root.esc(dir)}; rm -f")
            for (p in pats) append(" \"\$D\"/$p")
            append("; left=\$(ls -1A \"\$D\" 2>/dev/null); ")
            append("if [ -z \"\$left\" ] || [ \"\$left\" = \"AppBackup.Info\" ]; then rm -rf \"\$D\"; fi")
        }
        Root.su(script)
        // SSAID 属于应用身份，删掉 user 分区时一并清除记录
        if ("user" in parts) removeBackupSsaid(pkg, cpId)
    }

    /** 当前用户下所有存在 SSAID 记录的应用包名（读 settings_ssaid.xml） */
    fun ssaidPackages(userId: Int): Set<String> {
        val out = Root.su("$ENV; ssaid_list_user $userId")
        return out.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    /** 应用当前在磁盘上的各分区大小（字节），key: apk/user/data/media */
    fun appPartSizes(userId: Int, pkg: String): Map<String, Long> {
        val map = linkedMapOf("apk" to 0L, "user" to 0L, "data" to 0L, "media" to 0L)
        val q = Root.esc(pkg)
        // 安装包：pm path 列出的 base/split 文件 + obb
        val apkOut = Root.su(
            "pm path --user $userId $q 2>/dev/null | sed 's/^package://'" +
                " | xargs -r stat -c%s 2>/dev/null"
        )
        for (l in apkOut) map["apk"] = (map["apk"] ?: 0L) + (l.trim().toLongOrNull() ?: 0L)
        val du = Root.su(
            // 大目录（微信等）du 可能跑很久，兜底限时 60 秒，避免 root 调用挂死；
            // 正常情况下几秒内返回，界面侧另有 10 秒降级显示
            "timeout 60 du -sk /data/user/$userId/$q /data/user_de/$userId/$q" +
                " /sdcard/Android/data/$q /sdcard/Android/media/$q /sdcard/Android/obb/$q 2>/dev/null"
        )
        for (line in du) {
            val parts = line.trim().split(Regex("\\s+"), 2)
            val kb = parts.getOrNull(0)?.toLongOrNull() ?: continue
            val path = parts.getOrNull(1) ?: continue
            val key = when {
                path.contains("/obb/") -> "apk"
                path.contains("/Android/data/") -> "data"
                path.contains("/Android/media/") -> "media"
                else -> "user"
            }
            map[key] = (map[key] ?: 0L) + kb * 1024
        }
        return map
    }

    /** 某次备份各部分(apk/user/data/media)的压缩包总大小（字节） */
    fun backupPartSizes(pkg: String, cpId: String): Map<String, Long> {
        val dir = "${backupHome()}/AppBackup/$pkg"
        val out = Root.su(
            "cd ${Root.esc(dir)} 2>/dev/null && for f in $cpId-*.tar*; do " +
                "[ -f \"\$f\" ] && echo \"\$f \$(stat -c%s \"\$f\")\"; done"
        )
        val map = linkedMapOf("apk" to 0L, "user" to 0L, "data" to 0L, "media" to 0L)
        for (line in out) {
            val sp = line.lastIndexOf(' ')
            if (sp <= 0) continue
            val name = line.substring(0, sp)
            val size = line.substring(sp + 1).trim().toLongOrNull() ?: continue
            val key = when {
                name.contains("-apk.") || name.contains("-apk_obb.") -> "apk"
                name.contains("-user.") || name.contains("-user_de.") -> "user"
                name.contains("-data.") -> "data"
                name.contains("-media.") -> "media"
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
