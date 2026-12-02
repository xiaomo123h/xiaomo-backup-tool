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
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import r2ixzp.toolkit.AppEntry
import r2ixzp.toolkit.BackupManager
import r2ixzp.toolkit.IconLoader
import r2ixzp.toolkit.Logger
import r2ixzp.toolkit.Prefs
import r2ixzp.toolkit.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 新建应用备份 / 管理应用备份 共用选择页（与原版一致），extra: mode="new"/"manage", userId */
private const val PAYLOAD_CHECK = 1
private const val PAYLOAD_ICON = 2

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
        var icon: Drawable?,
        val avail: BooleanArray,
        val checked: BooleanArray,
        /** 该应用（或这次备份）是否有 SSAID 记录 */
        val hasSsaid: Boolean = false
    ) {
        val displayLabel: String get() = label.ifEmpty { pkg }

        fun selectedMode(): String {
            val ops = ArrayList<String>()
            if (checked[0]) ops.add("apk")
            if (checked[1]) ops.add("user")
            if (checked[2]) ops.add("data")
            if (checked[3]) ops.add("media")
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
    private lateinit var loadingBox: View
    private val masters = arrayOfNulls<CheckBox>(5) // 0=all 1=apk 2=user 3=data 4=media
    private val outFmt = SimpleDateFormat("yy-MM-dd HH:mm:ss", Locale.US)
    private val cpIdFmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
    private val defaultIcon: Drawable? by lazy { getDrawable(android.R.drawable.sym_def_app_icon) }
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var searchTask: Runnable? = null

    /** 搜索防抖：连续输入时只过滤最后一次 */
    private fun scheduleFilter(q: String) {
        searchTask?.let { uiHandler.removeCallbacks(it) }
        val r = Runnable { applyFilter(q) }
        searchTask = r
        uiHandler.postDelayed(r, 200)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_select)
        manage = intent.getStringExtra("mode") == "manage"
        userId = intent.getIntExtra("userId", 0)
        title = if (manage) "管理应用备份" else "新建应用备份"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        headLine1 = findViewById(R.id.headLine1)
        headLine2 = findViewById(R.id.headLine2)
        loadingBox = findViewById(R.id.loadingBox)
        masters[0] = findViewById(R.id.mAll)
        masters[1] = findViewById(R.id.mApk)
        masters[2] = findViewById(R.id.mUser)
        masters[3] = findViewById(R.id.mData)
        masters[4] = findViewById(R.id.mMedia)
        for (i in 0..4) masters[i]?.setOnClickListener { masterClick(i) }

        val rv = findViewById<RecyclerView>(R.id.list)
        selAdapter = SelAdapter()
        rv.layoutManager = LinearLayoutManager(this)
        rv.addItemDecoration(DividerItemDecoration(this, RecyclerView.VERTICAL))
        rv.setHasFixedSize(true)
        rv.setItemViewCacheSize(24)
        // 关掉条目动画，避免图标按需加载时的局部刷新在快速滑动中叠加成残影
        rv.itemAnimator = null
        rv.adapter = selAdapter

        if (manage) {
            findViewById<Button>(R.id.btnBackup).visibility = View.GONE
            findViewById<LinearLayout>(R.id.bottomManage).visibility = View.VISIBLE
            findViewById<Button>(R.id.btnDelete).setOnClickListener { doDelete() }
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
        // 加载态：列表区中间转圈 + 下方文字，头部统计先留空
        headLine1.text = ""
        headLine2.text = ""
        loadingBox.visibility = View.VISIBLE
        Thread {
            try {
                val backups = try { BackupManager.listBackups() } catch (t: Throwable) {
                    Logger.log("listBackups", t); emptyList()
                }
                // SSAID 列表：新建备份时用当前系统记录，管理页用备份里记录的值
                val ssaidSet = try {
                    if (manage) emptySet() else BackupManager.ssaidPackages(userId)
                } catch (t: Throwable) {
                    Logger.log("ssaidPackages", t); emptySet()
                }
                val list = if (manage) buildManage(backups) else buildNew(backups, ssaidSet)
                rows.clear()
                rows.addAll(list)
                runOnUiThread {
                    applyFilter(query)
                    refreshHead()
                    loadingBox.visibility = View.GONE
                }
            } catch (t: Throwable) {
                Logger.log("loadRows", t)
                runOnUiThread {
                    loadingBox.visibility = View.GONE
                    headLine1.text = "加载失败：${t.message}"
                }
            }
        }.start()
    }

    /** 新建模式：已安装应用，四个分区均可选且默认全选 */
    private fun buildNew(
        backups: List<r2ixzp.toolkit.BackupEntry>,
        ssaidSet: Set<String>
    ): List<Row> {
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
            // 图标不在加载阶段取：列表先显示，再由 backfillIcons() 后台逐个补齐，
            // 避免几百次 loadIcon 把首屏拖到好几秒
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
                avail = booleanArrayOf(true, true, true, true),
                checked = booleanArrayOf(true, true, true, true),
                hasSsaid = e.pkg in ssaidSet
            )
        }
    }

    /** 管理模式：有备份的应用，每行代表最新一次备份，勾选状态对应该备份实际分区 */
    private fun buildManage(backups: List<r2ixzp.toolkit.BackupEntry>): List<Row> {
        val list = backups.filter { it.cpIds.isNotEmpty() }.map { b ->
            val cp = b.latestCpId
            val parts = b.cpParts[cp] ?: emptySet()
            // 已安装与否只查包信息，图标交给列表按需加载（滚动到才取）
            val installed = try {
                packageManager.getPackageInfo(b.pkg, 0)
                true
            } catch (t: Throwable) {
                false
            }
            val avail = booleanArrayOf("apk" in parts, "user" in parts, "data" in parts, "media" in parts)
            Row(
                pkg = b.pkg,
                label = b.name,
                versionName = b.versionName,
                versionCode = b.versionCode.toLong(),
                backupCount = b.cpIds.size,
                backupTime = cpMillis(cp) ?: b.backupTime,
                cpId = cp,
                installed = installed,
                icon = null,
                avail = avail,
                checked = avail.copyOf(),
                hasSsaid = b.cpSsaidValue(cp).isNotEmpty()
            )
        }
        return list.sortedBy { it.displayLabel.lowercase() }
            .let { if (Prefs.reverseOrder) it.reversed() else it }
    }

    // ---------------- 头部 / 主控复选框 ----------------

    private fun refreshHead() {
        val c = intArrayOf(0, 0, 0, 0)
        for (r in rows) for (j in 0..3) if (r.checked[j]) c[j]++
        val nSsaid = rows.count { it.hasSsaid }
        headLine1.text = if (manage) "${rows.size}个应用有备份" else "${rows.size}个应用"
        headLine2.text = "已选择: apk:${c[0]} user:${c[1]} data:${c[2]} media:${c[3]}" +
            if (nSsaid > 0) "\n安卓ID（SSAID）:$nSsaid" else ""
        // 主控状态：某列所有可用行都已勾则勾（用 OnClick 监听，setChecked 不会递归）
        // 整列没有任何可用行时（例如这批备份都没有 media），主控置为未勾并禁用，避免出现「全勾但 media:0」
        val availCols = (0..3).filter { j -> rows.any { it.avail[j] } }
        for (j in 0..3) {
            val any = j in availCols
            val m = masters[j + 1] ?: continue
            m.isChecked = any && rows.all { !it.avail[j] || it.checked[j] }
            m.isEnabled = any
            m.alpha = if (any) 1f else 0.35f
        }
        masters[0]?.apply {
            isChecked = availCols.isNotEmpty() && availCols.all { masters[it + 1]?.isChecked == true }
            isEnabled = availCols.isNotEmpty()
            alpha = if (availCols.isNotEmpty()) 1f else 0.35f
        }
    }

    private fun masterClick(i: Int) {
        val target = masters[i]?.isChecked ?: return
        if (i == 0) {
            for (r in rows) for (j in 0..3) if (r.avail[j]) r.checked[j] = target
        } else {
            val j = i - 1
            for (r in rows) if (r.avail[j]) r.checked[j] = target
        }
        // 只刷新勾选框，避免全表重绑（几十上百行逐行重建 Spannable / 图标）
        selAdapter.notifyItemRangeChanged(0, shown.size, PAYLOAD_CHECK)
        refreshHead()
    }

    // ---------------- 底部操作 ----------------

    private fun selectedRows(): List<Row> = rows.filter {
        it.checked[0] || it.checked[1] || it.checked[2] || it.checked[3]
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
                        if (r.checked[3]) parts.add("media")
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
        val needle = q.trim().lowercase()
        val newShown = if (needle.isEmpty()) {
            ArrayList(rows)
        } else {
            rows.filter {
                it.pkg.lowercase().contains(needle) || it.displayLabel.lowercase().contains(needle)
            }
        }
        selAdapter.submit(newShown)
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
                scheduleFilter(newText ?: "")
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

    private fun bindChecks(h: SelAdapter.VH, r: Row) {
        for (j in 0..3) {
            val box = h.boxes[j]
            box.setOnCheckedChangeListener(null)
            box.isEnabled = r.avail[j]
            box.isChecked = r.checked[j]
            box.setOnCheckedChangeListener { _, isChecked ->
                r.checked[j] = isChecked
                refreshHead()
            }
        }
    }

    private inner class SelAdapter : RecyclerView.Adapter<SelAdapter.VH>() {
        private val oldShown = ArrayList<Row>()

        private val diffCb = object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldShown.size
            override fun getNewListSize(): Int = shown.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean {
                val a = oldShown[oldPos]
                val b = shown[newPos]
                return a.pkg == b.pkg && a.cpId == b.cpId
            }

            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                oldShown[oldPos] == shown[newPos]
        }

        /** DiffUtil 局部刷新：过滤/重新加载后只动真正变化的行 */
        fun submit(list: List<Row>) {
            oldShown.clear()
            oldShown.addAll(shown)
            shown.clear()
            shown.addAll(list)
            DiffUtil.calculateDiff(diffCb, true).dispatchUpdatesTo(this)
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.icon)
            val name: TextView = v.findViewById(R.id.name)
            val tagSsaid: TextView = v.findViewById(R.id.tagSsaid)
            val info: TextView = v.findViewById(R.id.info)
            val time: TextView = v.findViewById(R.id.time)
            val boxes: Array<CheckBox> = arrayOf(
                v.findViewById(R.id.cApk),
                v.findViewById(R.id.cUser),
                v.findViewById(R.id.cData),
                v.findViewById(R.id.cMedia)
            )
        }

        override fun onCreateViewHolder(p: ViewGroup, vt: Int): VH {
            val v = LayoutInflater.from(p.context).inflate(R.layout.item_app_select, p, false)
            return VH(v)
        }

        override fun onBindViewHolder(h: VH, pos: Int, payloads: MutableList<Any>) {
            // 局部刷新：只改勾选框 / 只换图标，不重绑整行
            if (payloads.isNotEmpty()) {
                val r = shown.getOrNull(pos) ?: return
                when (payloads[0]) {
                    PAYLOAD_CHECK -> bindChecks(h, r)
                    PAYLOAD_ICON -> h.icon.setImageDrawable(r.icon ?: defaultIcon)
                }
                return
            }
            super.onBindViewHolder(h, pos, payloads)
        }

        override fun getItemCount() = shown.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val r = shown[pos]
            h.name.text = if (r.versionName.isNotEmpty())
                "${r.displayLabel} ${r.versionName}(${r.versionCode})" else r.displayLabel
            h.tagSsaid.visibility = if (r.hasSsaid) View.VISIBLE else View.GONE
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
            // 图标按需加载：滚动到这一行才取，取到后只刷新这一行
            val ic = r.icon ?: IconLoader.cached(r.pkg)
            if (ic != null) {
                r.icon = ic
                h.icon.setImageDrawable(ic)
            } else {
                h.icon.setImageDrawable(defaultIcon)
                IconLoader.load(h.itemView.context.applicationContext, r.pkg, r.cpId, 0L) { d ->
                    r.icon = d
                    val pos = shown.indexOfFirst { it === r }
                    if (pos >= 0) notifyItemChanged(pos, PAYLOAD_ICON)
                }
            }
            bindChecks(h, r)
            h.itemView.setOnClickListener {
                startActivity(
                    Intent(this@AppSelectActivity, AppInfoActivity::class.java)
                        .putExtra("pkg", r.pkg).putExtra("userId", userId)
                )
            }
        }
    }
}
