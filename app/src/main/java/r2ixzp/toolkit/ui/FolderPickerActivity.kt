package r2ixzp.toolkit.ui

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import r2ixzp.toolkit.BackupManager
import r2ixzp.toolkit.Logger
import r2ixzp.toolkit.Prefs
import r2ixzp.toolkit.R
import r2ixzp.toolkit.Root

/**
 * 选择目录页，分两屏：
 * 1）选择存储设备：内部存储设备 / USB 存储器，显示「剩余 xx | 共 xx」；
 * 2）在所选设备里浏览目录、新建文件夹，点「确定」保存为备份目录。
 */
class FolderPickerActivity : AppCompatActivity() {

    /** 存储设备；total/free 为字节数，null 表示还在读取 */
    private class Vol(val path: String, val title: String, val usb: Boolean) {
        var total: Long? = null
        var free: Long? = null
    }

    private val vols = ArrayList<Vol>()
    private var devicesAdapter: DevicesAdapter? = null
    private var browsing = false

    private lateinit var pathView: EditText
    private val items = mutableListOf<String>()
    private lateinit var adapter: FolderAdapter

    private fun currentPath(): String = pathView.text.toString().trim().ifEmpty { "/" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 浏览目录时按返回键先回到设备列表，而不是直接退出
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (browsing) {
                    showDevices()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
        showDevices()
    }

    override fun onResume() {
        super.onResume()
        // 回到设备列表时重新算一遍容量，插拔 U 盘后不用退出页面
        if (!browsing) loadVolumes()
    }

    // ---------------- 第一屏：选择存储设备 ----------------

    private fun showDevices() {
        browsing = false
        setContentView(R.layout.activity_storage_pick)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "选择目录"
        invalidateOptionsMenu()
        val rv = findViewById<RecyclerView>(R.id.devices)
        rv.layoutManager = LinearLayoutManager(this)
        devicesAdapter = DevicesAdapter(vols) { openVolume(it) }
        rv.adapter = devicesAdapter
        loadVolumes()
    }

    /** 内部存储 + 已挂载的 U 盘/外置存储，容量在后台读取 */
    private fun loadVolumes() {
        Thread {
            val list = ArrayList<Vol>()
            list.add(Vol("/storage/emulated/0", "内部存储设备", false))
            for (p in detectUsbVolumes()) list.add(Vol(p, "USB 存储器", true))
            runOnUiThread {
                if (isFinishing || isDestroyed || browsing) return@runOnUiThread
                vols.clear()
                vols.addAll(list)
                devicesAdapter?.notifyDataSetChanged()
            }
            for (v in list) {
                val size = diskSize(v.path)
                runOnUiThread {
                    if (isFinishing || isDestroyed || browsing) return@runOnUiThread
                    size?.let {
                        v.total = it.first
                        v.free = it.second
                        devicesAdapter?.notifyDataSetChanged()
                    }
                }
            }
        }.start()
    }

    private fun openVolume(v: Vol) {
        val last = Prefs.backupHome.trimEnd('/')
        openBrowser(if (last == v.path || last.startsWith(v.path + "/")) last else v.path)
    }

    // ---------------- 第二屏：浏览目录 ----------------

    private fun openBrowser(start: String) {
        browsing = true
        setContentView(R.layout.activity_folder_picker)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "选择目录"
        invalidateOptionsMenu()

        pathView = findViewById(R.id.path)
        pathView.setText(start)

        val list = findViewById<RecyclerView>(R.id.list)
        adapter = FolderAdapter(items) { name ->
            val cur = currentPath()
            val next = if (name == "..") {
                cur.trimEnd('/').substringBeforeLast('/').ifEmpty { "/" }
            } else {
                cur.trimEnd('/') + "/" + name
            }
            pathView.setText(next)
            load()
        }
        list.layoutManager = LinearLayoutManager(this)
        list.addItemDecoration(DividerItemDecoration(this, RecyclerView.VERTICAL))
        list.adapter = adapter

        findViewById<Button>(R.id.btnCancel).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnOk).setOnClickListener {
            val p = currentPath()
            if (!p.startsWith("/")) {
                Toast.makeText(this, "路径无效", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Prefs.backupHome = p
            // 目录换了，备份列表缓存作废，同时让首页重新扫描
            BackupManager.invalidateBackupsCache()
            BackupManager.dataDirty = true
            finish()
        }

        load()
    }

    override fun onSupportNavigateUp(): Boolean {
        if (browsing) showDevices() else finish()
        return true
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // 设备列表页不需要「新建文件夹 / 刷新」
        if (!browsing) return true
        val add = menu.add(0, 1, 0, "新建文件夹")
        add.setIcon(android.R.drawable.ic_menu_add)
        add.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        val refresh = menu.add(0, 2, 0, "刷新")
        refresh.setIcon(android.R.drawable.ic_popup_sync)
        refresh.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> newFolder()
            2 -> load()
        }
        return super.onOptionsItemSelected(item)
    }

    private fun newFolder() {
        val input = EditText(this)
        AlertDialog.Builder(this)
            .setTitle("新建文件夹")
            .setView(input)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val name = input.text.toString().trim().trim('/')
                if (name.isEmpty()) return@setPositiveButton
                Root.su("mkdir -p ${Root.esc(currentPath().trimEnd('/') + "/" + name)}")
                load()
            }
            .show()
    }

    /** 读取挂载点剩余/总容量，返回 (总量, 剩余)，单位字节 */
    private fun diskSize(path: String): Pair<Long, Long>? {
        return try {
            val line = Root.su("df -k ${Root.esc(path)} 2>/dev/null")
                .drop(1)
                .firstOrNull { it.isNotBlank() } ?: return null
            val f = line.trim().split(Regex("\\s+"))
            if (f.size < 4) return null
            val total = f[1].toLongOrNull() ?: return null
            val free = f[3].toLongOrNull() ?: return null
            total * 1024 to free * 1024
        } catch (t: Throwable) {
            Logger.log("FolderPicker.diskSize", t)
            null
        }
    }

    /** 检测已挂载的 U 盘/外置存储，返回 /storage/XXXX-XXXX 挂载点 */
    private fun detectUsbVolumes(): List<String> {
        val ids = LinkedHashSet<String>()
        try {
            val out = Root.su(
                "echo '##SM'", "sm list-volumes all 2>/dev/null",
                "echo '##LS'", "ls -1 /storage 2>/dev/null"
            )
            var section = 0
            val uuidRe = Regex("^[0-9A-Za-z]{4}-[0-9A-Za-z]{4}$")
            for (raw in out) {
                val line = raw.trim()
                when (line) {
                    "##SM" -> { section = 0; continue }
                    "##LS" -> { section = 1; continue }
                }
                if (line.isEmpty()) continue
                if (section == 0) {
                    // AOSP 输出：public:8,1 mounted 1A2B-3C4D
                    // 部分 ROM 输出：public;8,1 mounted 1A2B-3C4D
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size < 3 || parts[1] != "mounted") continue
                    val type = parts[0].substringBefore(':').substringBefore(';')
                    if (type != "public") continue
                    val uuid = parts.last()
                    if (uuid != "null" && uuid.isNotEmpty()) ids.add(uuid)
                } else {
                    if (line == "emulated" || line == "self") continue
                    if (uuidRe.matches(line)) ids.add(line)
                }
            }
        } catch (t: Throwable) {
            Logger.log("FolderPicker.usb", t)
        }
        val roots = ids.map { "/storage/$it" }
        if (roots.isEmpty()) return emptyList()
        // 只保留真实存在的目录
        val exist = try {
            Root.su(*(roots.map { "[ -d ${Root.esc(it)} ] && echo ${Root.esc(it)}" }.toTypedArray()))
                .map { it.trim() }.filter { it.isNotEmpty() }
        } catch (t: Throwable) {
            Logger.log("FolderPicker.usbExist", t)
            emptyList()
        }
        return exist
    }

    private fun load() {
        val p = currentPath()
        Thread {
            val dirs = try {
                // /sdcard 这类路径是指向 /storage/self/primary 的符号链接，先解析成真实路径再列目录
                val real = Root.su("realpath ${Root.esc(p)} 2>/dev/null").firstOrNull()?.trim().orEmpty()
                val target = if (real.startsWith("/")) real else p
                Root.su("find ${Root.esc(target)} -mindepth 1 -maxdepth 1 -type d 2>/dev/null")
                    .map { it.trim().substringAfterLast('/') }
                    .filter { it.isNotEmpty() }
                    .sortedBy { it.lowercase() }
            } catch (t: Throwable) {
                Logger.log("FolderPicker.load", t)
                emptyList()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || !browsing) return@runOnUiThread
                items.clear()
                // 已经在设备根目录（如 /storage/emulated/0、/storage/XXXX-XXXX）时不再显示「..」
                val depth = p.trim('/').split('/').count { it.isNotEmpty() }
                val atRoot = p == "/" || (p.startsWith("/storage/") && depth <= 3)
                if (!atRoot) items.add("..")
                items.addAll(dirs)
                adapter.notifyDataSetChanged()
            }
        }.start()
    }

    // ---------------- 适配器 ----------------

    private inner class DevicesAdapter(
        val data: List<Vol>,
        val onClick: (Vol) -> Unit
    ) : RecyclerView.Adapter<DevicesAdapter.H>() {

        inner class H(parent: ViewGroup) : RecyclerView.ViewHolder(
            layoutInflater.inflate(R.layout.item_storage, parent, false)
        ) {
            val icon: ImageView = itemView.findViewById(R.id.icon)
            val title: TextView = itemView.findViewById(R.id.title)
            val size: TextView = itemView.findViewById(R.id.size)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(parent)
        override fun getItemCount() = data.size

        override fun onBindViewHolder(h: H, position: Int) {
            val v = data[position]
            h.icon.setBackgroundResource(if (v.usb) R.drawable.bg_usb_icon else R.drawable.bg_storage_icon)
            h.icon.setImageResource(if (v.usb) R.drawable.ic_usb_white else R.drawable.ic_folder_white)
            h.title.text = v.title
            h.size.text = if (v.total != null && v.free != null)
                "剩余${fmtSize(v.free!!)} | 共${fmtSize(v.total!!)}"
            else "容量读取中…"
            h.itemView.setOnClickListener { onClick(v) }
        }
    }

    private class FolderAdapter(
        val items: List<String>,
        val onClick: (String) -> Unit
    ) : RecyclerView.Adapter<FolderAdapter.H>() {

        class H(parent: ViewGroup) : RecyclerView.ViewHolder(
            android.view.LayoutInflater.from(parent.context)
                .inflate(R.layout.item_folder, parent, false)
        ) {
            val name: TextView = itemView.findViewById(R.id.name)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(parent)
        override fun getItemCount() = items.size
        override fun onBindViewHolder(h: H, position: Int) {
            h.name.text = items[position]
            h.itemView.setOnClickListener { onClick(items[h.bindingAdapterPosition]) }
        }
    }

    private fun fmtSize(bytes: Long): String {
        val gb = bytes / 1073741824.0
        if (gb >= 0.01) return String.format("%.2f GB", gb)
        return String.format("%.0f MB", bytes / 1048576.0)
    }
}