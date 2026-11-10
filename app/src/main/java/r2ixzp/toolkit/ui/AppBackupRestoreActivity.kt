package r2ixzp.toolkit.ui

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import r2ixzp.toolkit.*

class AppBackupRestoreActivity : AppCompatActivity() {

    private lateinit var output: TextView
    private lateinit var progress: ProgressBar
    private lateinit var scroll: ScrollView
    private var isBackup = true
    private var userId = 0
    private lateinit var pkgs: List<String>
    @Volatile private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_backup_restore)

        isBackup = intent.getBooleanExtra("isBackup", true)
        userId = intent.getIntExtra("userId", 0)
        pkgs = intent.getStringArrayExtra("pkgs")?.toList() ?: emptyList()

        title = if (isBackup) "备份 (${pkgs.size})" else "恢复 (${pkgs.size})"
        output = findViewById(R.id.output)
        progress = findViewById(R.id.progress)
        scroll = output.parent as ScrollView
        findViewById<TextView>(R.id.hint).text =
            "apk: 应用安装包(含Split)　user: /data/user 数据　data: Android/data 数据"

        findViewById<Button>(R.id.btnRun).setOnClickListener {
            if (!running) run()
        }

        // 外部指定模式（应用信息页备份弹窗）则预选并自动开始
        intent.getStringExtra("mode")?.let { m ->
            findViewById<CheckBox>(R.id.opApk).isChecked = m.contains("apk")
            findViewById<CheckBox>(R.id.opUser).isChecked = m.contains("user")
            findViewById<CheckBox>(R.id.opData).isChecked = m.contains("data")
        }
        if (intent.getBooleanExtra("autoRun", false)) {
            run()
        } else {
            appendLine("共 ${pkgs.size} 个应用，点击「开始」执行")
        }
    }

    private fun mode(): String {
        val ops = ArrayList<String>()
        if (findViewById<CheckBox>(R.id.opApk).isChecked) ops.add("apk")
        if (findViewById<CheckBox>(R.id.opUser).isChecked) ops.add("user")
        if (findViewById<CheckBox>(R.id.opData).isChecked) ops.add("data")
        return ops.joinToString("; ")
    }

    private fun run() {
        // modes/cpIds：与 pkgs 平行的逐应用数组（选择页传入），缺省回退到本页复选框 / cpId
        val modesArr = intent.getStringArrayExtra("modes")
        val cpIdsArr = intent.getStringArrayExtra("cpIds")
        val defaultMode = mode()
        if (modesArr == null && defaultMode.isEmpty()) {
            appendLine("至少要选择一项")
            return
        }
        running = true
        progress.visibility = View.VISIBLE
        Thread {
            val entries = pkgs.map { pkg ->
                AppEntry(pkg).also { e ->
                    if (userId == 0) {
                        try {
                            val pi = packageManager.getPackageInfo(pkg, 0)
                            e.label = packageManager.getApplicationLabel(pi.applicationInfo).toString()
                            e.versionName = pi.versionName ?: ""
                            e.versionCode = pi.longVersionCode
                            e.lastUpdate = pi.lastUpdateTime
                        } catch (_: Throwable) {}
                    }
                }
            }
            val globalCpId = intent.getStringExtra("cpId")?.takeIf { it.isNotEmpty() }
            fun modeAt(i: Int): String =
                if (modesArr != null) modesArr.getOrNull(i) ?: "" else defaultMode
            fun cpAt(i: Int): String? =
                cpIdsArr?.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: globalCpId
            var ok = true
            if (isBackup) {
                // 按 (模式, cpId) 分组，同组一次 shell 会话完成
                val groups = LinkedHashMap<Pair<String, String?>, MutableList<AppEntry>>()
                entries.forEachIndexed { i, e ->
                    val m = modeAt(i)
                    if (m.isEmpty()) return@forEachIndexed
                    groups.getOrPut(m to cpAt(i)) { ArrayList() }.add(e)
                }
                if (groups.isEmpty()) {
                    appendLine("没有需要备份的分区")
                    ok = false
                }
                for ((key, list) in groups) {
                    val r = BackupManager.backupApps(userId, list, key.first, key.second) { line ->
                        appendLine(line)
                    }
                    if (!r) ok = false
                }
                if (ok && Prefs.backupSelf && globalCpId == null && cpIdsArr == null) backupSelf()
            } else {
                val backups = try { BackupManager.listBackups().associateBy { it.pkg } } catch (t: Throwable) {
                    Logger.log("listBackups", t); emptyMap()
                }
                val groups = LinkedHashMap<String, MutableList<Pair<AppEntry, String>>>()
                entries.forEachIndexed { i, e ->
                    val m = modeAt(i)
                    if (m.isEmpty()) return@forEachIndexed
                    val cp = cpAt(i) ?: backups[e.pkg]?.latestCpId ?: ""
                    groups.getOrPut(m) { ArrayList() }.add(e to cp)
                }
                if (groups.isEmpty()) {
                    appendLine("没有需要恢复的分区")
                    ok = false
                }
                for ((m, targets) in groups) {
                    val r = BackupManager.restoreApps(userId, targets, m) { line -> appendLine(line) }
                    if (!r) ok = false
                }
            }
            runOnUiThread {
                progress.visibility = View.GONE
                appendLine(if (ok) "== 全部完成 ==" else "== 存在失败项，请检查上方日志 ==")
                if (ok && entries.size == 1) {
                    android.widget.Toast.makeText(
                        this@AppBackupRestoreActivity,
                        "${entries[0].displayLabel} ${if (isBackup) "备份" else "恢复"}成功",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
            running = false
        }.start()
    }

    private fun backupSelf() {
        try {
            val src = applicationInfo.sourceDir
            val dst = "${BackupManager.backupHome()}/萌新小莫.apk"
            Root.su("cp -f ${Root.esc(src)} ${Root.esc(dst)}")
            appendLine("已备份自身到 $dst")
        } catch (t: Throwable) {
            Logger.log("backupSelf", t)
        }
    }

    private fun appendLine(line: String) {
        runOnUiThread {
            output.append(line + "\n")
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }
}
