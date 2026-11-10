package r2ixzp.toolkit.ui

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import r2ixzp.toolkit.AppEntry
import r2ixzp.toolkit.BackupManager
import r2ixzp.toolkit.Logger
import r2ixzp.toolkit.Prefs
import r2ixzp.toolkit.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 新建应用备份 / 管理应用备份 共用选择页（与原版一致），extra: mode="new"/"manage", userId */
class AppSelectActivity : AppCompatActivity() {

    private data class Row(
        val pkg: String,
        val label: String,
        val versionName: String,
        val versionCode: Long,
        val backupCount: Int,
        val backupTime: Long,
        val cpId: String,
        val installed: Boolean,
        val icon: Drawable?,
        val avail: BooleanArray,
        val checked: BooleanArray
    ) {
        val displayLabel: String get() = label.ifEmpty { pkg }

        fun selectedMode(): String {
            val ops = ArrayList<String>()
            if (checked[0]) ops.add("apk")
            if (checked[1]) ops.add("user")
            if (checked[2]) ops.add("data")
            return ops.joinToString("; ")
        }
    }

    private var manage = false
    private var userId = 0
    private val rows = ArrayList<Row>()
    private val shown = ArrayList<Row>()
    private var query = ""
    private lateinit var selAdapter: SelAdapter
    private lateinit var headLine1: TextView
    private lateinit var headLine2: TextView
    private val masters = arrayOfNulls<CheckBox>(4) // 0=all 1=apk 2=user 3=data
    private val outFmt = SimpleDateFormat("yy-MM-dd HH:mm:ss", Locale.US)
    private val cpIdFmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_select)
        manage = intent.getStringExtra("mode") == "manage"
        userId = intent.getIntExtra("userId", 0)
        title = if (manage) "管理应用备份" else "新建应用备份"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        headLine1 = findViewById(R.id.headLine1)
        headLine2 = findViewById(R.id.headLine2)
        masters[0] = findViewById(R.id.mAll)
        masters[1] = findViewById(R.id.mApk)
        masters[2] = findViewById(R.id.mUser)
        masters[3] = findViewById(R.id.mData)
        for (i in 0..3) masters[i]?.setOnClickListener { masterClick(i) }

        val rv = findViewById<RecyclerView>(R.id.list)
        selAdapter = SelAdapter()
        rv.layoutManager = LinearLayoutManager(this)
        rv.addItemDecoration(DividerItemDecoration(this, RecyclerView.VERTICAL))
        rv.adapter = selAdapter

        if (manage) {
            findViewById<Button>(R.id.btnBackup).visibility = View.GONE
            findViewById<LinearLayout>(R.id.bottomManage).visibility = View.VISIBLE
            findViewById<Button>(R.id.btnDelete).setOnClickListener { doDelete() }
            findViewById<Button>(R.id.btnOverwrite).setOnClickListener { launchOps(isRestore = false) }
            findViewById<Button>(R.id.btnRestore).setOnClickListener { launchOps(isRestore = true) }
        } else {
            findViewById<Button>(R.id.btnBackup).setOnClickListener { launchOps(isRestore = false) }
        }
        loadRows()
    }

    // ---------------- 数据加载 ----------------

    private fun cpMillis(cpId: String): Long? {
        return if (cpId.length == 14 && cpId.startsWith("20")) {
            try { cpIdFmt.parse(cpId)?.time } catch (t: Throwable) { null }
        } else cpId.toLongOrNull()
    }

    private fun loadRows() {
        headLine1.text = getString(R.string.loading)
        Thread {
            try {
                val backups = try { BackupManager.listBackups() } catch (t: Throwable) {
                    Logger.log("listBackups", t); emptyList()
                }
                val list = if (manage) buildManage(backups) else buildNew(backups)
                rows.clear()
                rows.addAll(list)
                applyFilter(query)
                runOnUiThread {
                    selAdapter.notifyDataSetChanged()
                    refreshHead()
                }
            } catch (t: Throwable) {
                Logger.log("loadRows", t)
                runOnUiThread { headLine1.text = "加载失败：${t.message}" }
            }
        }.start()
    }

    /** 新建模式：已安装应用，三分区均可选且默认全选 */
    private fun buildNew(backups: List<r2ixzp.toolkit.BackupEntry>): List<Row> {
        val (pkgs, sys, frozen) = BackupManager.listPackages(userId, Prefs.displaySystemApp)
        val countMap = HashMap<String, Int>()
        for (b in backups) countMap[b.pkg] = b.cpIds.size
        val entries = pkgs.map { pkg ->
            AppEntry(
                pkg = pkg,
                isSystem = pkg in sys,
                isFrozen = pkg in frozen,
                backupCount = countMap[pkg] ?: 0
            )
        }
        if (userId == 0) {
            BackupManager.enrichUser0(this, entries)
            for (e in entries) e.icon = BackupManager.icon(this, e.pkg)
            for (e in entries) {
                if (e.backupCount > 0) BackupManager.saveIconCache(this, e.pkg, e.icon)
            }
        }
        val sorted = entries.sortedBy { it.displayLabel.lowercase() }
            .let { if (Prefs.reverseOrder) it.reversed() else it }
        return sorted.map { e ->
            Row(
                pkg = e.pkg,
                label = e.displayLabel,
                versionName = e.versionName,
                versionCode = e.versionCode,
                backupCount = e.backupCount,
                backupTime = 0,
                cpId = "",
                installed = true,
                icon = e.icon,
                avail = booleanArrayOf(true, true, true),
                checked = booleanArrayOf(true, true, true)
            )
        }
    }

    /** 管理模式：有备份的应用，每行代表最新一次备份，勾选状态对应该备份实际分区 */
    private fun buildManage(backups: List<r2ixzp.toolkit.BackupEntry>): List<Row> {
        val defIcon = getDrawable(android.R.drawable.sym_def_app_icon)
        val list = backups.filter { it.cpIds.isNotEmpty() }.map { b ->
            val cp = b.latestCpId
            val parts = b.cpParts[cp] ?: emptySet()
            val pmIcon = BackupManager.icon(this, b.pkg)
            val icon = pmIcon ?: BackupManager.loadIconCache(this, b.pkg)
                ?: BackupManager.iconFromBackup(this, b.pkg, cp)?.also {
                    BackupManager.saveIconCache(this, b.pkg, it)
                } ?: defIcon
            val avail = booleanArrayOf("apk" in parts, "user" in parts, "data" in parts)
            Row(
                pkg = b.pkg,
                label = b.name,
                versionName = b.versionName,
                versionCode = b.versionCode.toLong(),
                backupCount = b.cpIds.size,
                backupTime = cpMillis(cp) ?: b.backupTime,
                cpId = cp,
                installed = pmIcon != null,
                icon = icon,
                avail = avail,
                checked = avail.copyOf()
            )
        }
        return list.sortedBy { it.displayLabel.lowercase() }
            .let { if (Prefs.reverseOrder) it.reversed() else it }
    }

    // ---------------- 头部 / 主控复选框 ----------------

    private fun refreshHead() {
        val c = intArrayOf(0, 0, 0)
        for (r in rows) for (j in 0..2) if (r.checked[j]) c[j]++
        headLine1.text = if (manage) "${rows.size}个应用有备份" else "${rows.size}个应用"
        headLine2.text = "已选择: apk:${c[0]} user:${c[1]} data:${c[2]}"
        // 主控状态：某列所有可用行都已勾则勾（用 OnClick 监听，setChecked 不会递归）
        for (j in 0..2) {
            masters[j + 1]?.isChecked = rows.isNotEmpty() && rows.all { !it.avail[j] || it.checked[j] }
        }
        masters[0]?.isChecked = rows.isNotEmpty() && (1..3).all { masters[it]?.isChecked == true }
    }

    private fun masterClick(i: Int) {
        val target = masters[i]?.isChecked ?: return
        if (i == 0) {
            for (r in rows) for (j in 0..2) if (r.avail[j]) r.checked[j] = target
        } else {
            val j = i - 1
            for (r in rows) if (r.avail[j]) r.checked[j] = target
        }
        selAdapter.notifyDataSetChanged()
        refreshHead()
    }

    // ---------------- 底部操作 ----------------

    private fun selectedRows(): List<Row> = rows.filter {
        it.checked[0] || it.checked[1] || it.checked[2]
    }

    private fun launchOps(isRestore: Boolean) {
        val sel = selectedRows()
        if (sel.isEmpty()) {
            Toast.makeText(this, "未选择任何应用", Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(this, AppBackupRestoreActivity::class.java)
            .putExtra("isBackup", !isRestore)
            .putExtra("userId", userId)
            .putExtra("pkgs", sel.map { it.pkg }.toTypedArray())
            .putExtra("modes", sel.map { it.selectedMode() }.toTypedArray())
        if (manage) i.putExtra("cpIds", sel.map { it.cpId }.toTypedArray())
        startActivity(i)
    }

    private fun doDelete() {
        val sel = selectedRows()
        if (sel.isEmpty()) {
            Toast.makeText(this, "未选择任何应用", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setMessage("是否删除所选 ${sel.size} 个应用勾选的备份分区？")
            .setPositiveButton(R.string.ok) { _, _ ->
                Thread {
                    for (r in sel) {
                        val parts = HashSet<String>()
                        if (r.checked[0]) parts.add("apk")
                        if (r.checked[1]) parts.add("user")
                        if (r.checked[2]) parts.add("data")
                        try {
                            BackupManager.deleteBackupParts(r.pkg, r.cpId, parts)
                        } catch (t: Throwable) {
                            Logger.log("deleteParts:${r.pkg}", t)
                        }
                    }
                    runOnUiThread { loadRows() }
                }.start()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ---------------- 搜索 / 菜单 ----------------

    private fun applyFilter(q: String) {
        query = q
        shown.clear()
        val needle = q.trim().lowercase()
        if (needle.isEmpty()) {
            shown.addAll(rows)
        } else {
            shown.addAll(rows.filter {
                it.pkg.lowercase().contains(needle) || it.displayLabel.lowercase().contains(needle)
            })
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val searchItem = menu.add(0, 0, 0, "搜索")
        searchItem.setIcon(android.R.drawable.ic_menu_search)
        searchItem.setShowAsAction(
            MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW
        )
        val sv = SearchView(this)
        sv.queryHint = getString(R.string.search_hint)
        sv.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(q: String?) = true
            override fun onQueryTextChange(newText: String?): Boolean {
                applyFilter(newText ?: "")
                selAdapter.notifyDataSetChanged()
                return true
            }
        })
        searchItem.actionView = sv
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    // ---------------- 列表 ----------------

    private inner class SelAdapter : RecyclerView.Adapter<SelAdapter.VH>() {
        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.icon)
            val name: TextView = v.findViewById(R.id.name)
            val info: TextView = v.findViewById(R.id.info)
            val time: TextView = v.findViewById(R.id.time)
            val boxes: Array<CheckBox> = arrayOf(
                v.findViewById(R.id.cApk),
                v.findViewById(R.id.cUser),
                v.findViewById(R.id.cData)
            )
        }

        override fun onCreateViewHolder(p: ViewGroup, vt: Int): VH {
            val v = LayoutInflater.from(p.context).inflate(R.layout.item_app_select, p, false)
            return VH(v)
        }

        override fun getItemCount() = shown.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val r = shown[pos]
            h.name.text = if (r.versionName.isNotEmpty())
                "${r.displayLabel} ${r.versionName}(${r.versionCode})" else r.displayLabel
            // 已卸载应用名称加删除线（与原版一致）
            h.name.paintFlags = if (r.installed) {
                h.name.paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG.inv()
            } else {
                h.name.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
            }
            // 第二行："N个备份 包名"（包名蓝色）
            val count = "${r.backupCount}个备份 "
            val span = SpannableString(count + r.pkg)
            span.setSpan(
                ForegroundColorSpan(0xff0061a3.toInt()),
                count.length, span.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            h.info.text = span
            // 管理模式多一行备份时间
            if (manage && r.backupTime > 0) {
                h.time.visibility = View.VISIBLE
                h.time.text = "备份时间:" + outFmt.format(Date(r.backupTime))
            } else {
                h.time.visibility = View.GONE
            }
            h.icon.setImageDrawable(r.icon)
            for (j in 0..2) {
                val box = h.boxes[j]
                box.setOnCheckedChangeListener(null)
                box.isEnabled = r.avail[j]
                box.isChecked = r.checked[j]
                box.setOnCheckedChangeListener { _, isChecked ->
                    r.checked[j] = isChecked
                    refreshHead()
                }
            }
            h.itemView.setOnClickListener {
                startActivity(
                    Intent(this@AppSelectActivity, AppInfoActivity::class.java)
                        .putExtra("pkg", r.pkg).putExtra("userId", userId)
                )
            }
        }
    }
}
