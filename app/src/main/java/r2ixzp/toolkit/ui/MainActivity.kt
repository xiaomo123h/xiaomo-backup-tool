package r2ixzp.toolkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import r2ixzp.toolkit.*

class MainActivity : AppCompatActivity() {

    private lateinit var adapter: AppAdapter
    private lateinit var userText: TextView
    private lateinit var backupDirPath: TextView
    private var users: List<Pair<Int, String>> = listOf(0 to "机主")
    private var userId = 0
    @Volatile private var allApps: List<AppEntry> = emptyList()
    // 单飞 + 短缓存：部分 ROM 批量接口只返回极少数包，需逐个补查近千次，
    // 避免 onResume、菜单操作重复触发全量扫描
    private val loading = java.util.concurrent.atomic.AtomicBoolean(false)
    private var lastLoadAt = 0L
    private val loadCacheMs = 30_000L
    private lateinit var loadingBox: View
    private lateinit var loadingText: TextView
    private var routedPermissionCenter = false
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var searchTask: Runnable? = null

    /** 搜索防抖：连续输入时只过滤最后一次，避免每敲一个字就重算整张列表 */
    private fun scheduleFilter(q: String) {
        searchTask?.let { uiHandler.removeCallbacks(it) }
        val r = Runnable { adapter.applyFilter(q) }
        searchTask = r
        uiHandler.postDelayed(r, 200)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        userText = findViewById(R.id.userText)
        backupDirPath = findViewById(R.id.backupDirPath)
        backupDirPath.text = Prefs.backupHome
        loadingBox = findViewById(R.id.loadingBox)
        loadingText = findViewById(R.id.loadingText)
        val list = findViewById<RecyclerView>(R.id.list)

        val openApp: (AppEntry) -> Unit = { e ->
            startActivity(
                Intent(this, AppInfoActivity::class.java)
                    .putExtra("pkg", e.pkg).putExtra("userId", userId)
            )
        }
        adapter = AppAdapter(onClick = openApp, onLongClick = openApp)
        list.layoutManager = LinearLayoutManager(this)
        list.addItemDecoration(DividerItemDecoration(this, RecyclerView.VERTICAL))
        // 行高固定 + 多缓存几屏，滚动时不再反复测量/重建行
        list.setHasFixedSize(true)
        list.setItemViewCacheSize(16)
        // 关掉条目动画：滚动时图标按需加载会频繁局部刷新，
        // 默认动画会让多行同时做淡入/位移，快速滑动时出现残影和重叠
        list.itemAnimator = null
        list.adapter = adapter

        // 备份目录：点一下复制地址，长按修改
        findViewById<View>(R.id.dirRow).apply {
            setOnLongClickListener {
                editBackupDir()
                true
            }
            setOnClickListener {
                val path = Prefs.backupHome
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("备份目录", path))
                Toast.makeText(this@MainActivity, "备份目录已复制：$path", Toast.LENGTH_SHORT).show()
            }
        }
        // 用户切换
        userText.setOnClickListener { pickUser() }

        // 启动只停留在首页：先看简介，然后在首页内显示「加载中」做 Root/环境初始化，
        // 初始化完直接加载应用列表，不再先跳一个单独的加载页再跳回来
        if (!Prefs.introShown) {
            AlertDialog.Builder(this)
                .setTitle(R.string.AppName)
                .setMessage(getString(R.string.app_description))
                .setCancelable(false)
                .setPositiveButton(R.string.ok) { _, _ ->
                    Prefs.introShown = true
                    startInit()
                }
                .setNegativeButton(R.string.cancel) { _, _ -> finish() }
                .show()
        } else {
            startInit()
        }
    }

    /** 初始化 Root / 运行环境，期间首页显示加载中，完成后直接拉起应用列表 */
    private fun startInit() {
        loadingBox.visibility = View.VISIBLE
        loadingText.text = "正在检查 Root 权限…"
        Thread {
            if (!Root.ensure()) {
                runOnUiThread { initFail(getString(R.string.no_root_permission)) }
                return@Thread
            }
            if (!Env.isReady()) {
                runOnUiThread { loadingText.text = "初始化环境…" }
                if (!Env.install(this)) {
                    runOnUiThread { initFail("环境错误：二进制部署失败，请查看错误日志") }
                    return@Thread
                }
            }
            runOnUiThread {
                loadingText.text = "加载中…"
                loadUsers()
                loadApps()
                // 权限未齐时叠加权限中心，关掉后直接回到已加载好的首页
                if (!routedPermissionCenter &&
                    !PermissionCenterActivity.allGranted(this) && !Prefs.permissionCenterDone
                ) {
                    routedPermissionCenter = true
                    startActivity(Intent(this, PermissionCenterActivity::class.java))
                }
                showFirstRunGuide()
            }
        }.start()
    }

    private fun initFail(msg: String) {
        loadingBox.visibility = View.GONE
        AlertDialog.Builder(this)
            .setTitle(R.string.AppName)
            .setMessage(msg)
            .setCancelable(false)
            // 授权 root 后不用退出应用，直接点刷新重新探测
            .setPositiveButton("刷新") { _, _ ->
                Root.reset()
                startInit()
            }
            .setNegativeButton("退出") { _, _ -> finish() }
            .show()
    }

    /** 首次启动引导：弹出查看新手教程 */
    private fun showFirstRunGuide() {
        if (Prefs.tutorialShown) return
        Prefs.tutorialShown = true
        AlertDialog.Builder(this)
            .setTitle("新手教程")
            .setMessage("第一次使用本工具？\n\n新手教程包含 Root 授权、备份目录、备份/恢复、换机迁移的完整步骤说明。")
            .setPositiveButton("立即查看") { _, _ ->
                startActivity(Intent(this, TutorialActivity::class.java))
            }
            .setNegativeButton("下次再说", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        backupDirPath.text = Prefs.backupHome
        if (allApps.isNotEmpty()) {
            // 备份/恢复/删除过才强制重扫，其余情况走短缓存，避免每次返回首页都全量扫一遍
            val dirty = BackupManager.dataDirty
            BackupManager.dataDirty = false
            loadApps(force = dirty)
        }
    }

    /** 修改备份目录：打开文件夹选择页（与原版一致） */
    private fun editBackupDir() {
        startActivity(Intent(this, FolderPickerActivity::class.java))
    }

    /** 切换用户 */
    private fun pickUser() {
        if (users.size <= 1) return
        val names = users.map { "用户${it.first}:${it.second}" }.toTypedArray()
        val cur = users.indexOfFirst { it.first == userId }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setSingleChoiceItems(names, cur) { d, which ->
                d.dismiss()
                val newUser = users[which].first
                if (newUser != userId) {
                    userId = newUser
                    refreshUserText()
                    loadApps()
                }
            }
            .show()
    }

    private fun refreshUserText() {
        val name = users.firstOrNull { it.first == userId }?.second ?: ""
        userText.text = "用户$userId:$name"
    }

    private fun loadUsers() {
        Thread {
            val u = try { BackupManager.listUsers() } catch (t: Throwable) {
                Logger.log("listUsers", t); listOf(0 to "机主")
            }
            runOnUiThread {
                users = u
                refreshUserText()
            }
        }.start()
    }

    private fun loadApps(force: Boolean = true) {
        // 未强制刷新时，30 秒内复用上次结果
        if (!force && allApps.isNotEmpty() &&
            System.currentTimeMillis() - lastLoadAt < loadCacheMs
        ) return
        // 单飞：已在加载中就直接返回，避免并发重扫
        if (!loading.compareAndSet(false, true)) return
        // 首次加载（列表还是空的）期间在页面中间显示加载中，加载完再一次性露出列表
        val cold = allApps.isEmpty()
        if (cold) {
            loadingBox.visibility = View.VISIBLE
            loadingText.text = "加载中…"
        }
        Thread {
            try {
                val (pkgs, sys, frozen) = BackupManager.listPackages(userId, Prefs.displaySystemApp)
                val backups = try { BackupManager.listBackups() } catch (t: Throwable) {
                    Logger.log("listBackups", t); emptyList()
                }
                val countMap = HashMap<String, Int>()
                for (b in backups) countMap[b.pkg] = b.cpIds.size
                val entries = pkgs.map { pkg ->
                    AppEntry(
                        pkg = pkg,
                        isSystem = pkg in sys,
                        isFrozen = pkg in frozen,
                        backupCount = countMap[pkg] ?: 0
                    )
                }.toMutableList()
                // 每个应用最新一次备份的 cpId，用于已卸载应用按需从备份包提取图标
                val latestCp = HashMap<String, String>()
                for (b in backups) if (b.cpIds.isNotEmpty()) latestCp[b.pkg] = b.latestCpId
                if (userId == 0) {
                    BackupManager.enrichUser0(this, entries)
                } else {
                    // 非机主用户（双开/多开）：PackageManager 拿不到该用户的应用信息，
                    // 名称/版本优先取备份元数据，避免只显示包名
                    val meta = backups.associateBy { it.pkg }
                    for (e in entries) {
                        val b = meta[e.pkg] ?: continue
                        if (b.name.isNotEmpty()) e.label = b.name
                        e.versionName = b.versionName
                        e.versionCode = b.versionCode.toLong()
                    }
                    // 备份里没有的应用，用机主包信息兜底（双开应用通常同版本）
                    BackupManager.enrichFallback(this, entries)
                }
                for (e in entries) e.cpId = latestCp[e.pkg] ?: ""
                // 图标不在这里预取：列表先用默认图标显示，滚动到哪一行才加载哪一行（IconLoader）
                // 已卸载但有备份的应用也显示在列表（用于恢复），图标同样按需加载
                val installedSet = HashSet(pkgs)
                for (b in backups) {
                    if (b.pkg !in installedSet && b.cpIds.isNotEmpty()) {
                        val e = AppEntry(
                            pkg = b.pkg,
                            label = b.name.ifEmpty { b.pkg },
                            versionName = b.versionName,
                            versionCode = b.versionCode.toLong(),
                            backupCount = b.cpIds.size,
                            cpId = b.latestCpId,
                            lastUpdate = b.backupTime,
                            installed = false
                        )
                        entries.add(e)
                    }
                }
                // 标记有 SSAID 记录的应用（读 settings_ssaid.xml，只影响标签显示）
                val ssaidSet = try {
                    BackupManager.ssaidPackages(userId)
                } catch (t: Throwable) {
                    Logger.log("ssaidPackages", t); emptySet()
                }
                for (e in entries) e.hasSsaid = e.installed && e.pkg in ssaidSet
                sort(entries)
                allApps = entries
                runOnUiThread {
                    adapter.setData(entries, Prefs.displayTime)
                    loadingBox.visibility = View.GONE
                }
                lastLoadAt = System.currentTimeMillis()
            } catch (t: Throwable) {
                Logger.log("loadApps", t)
                runOnUiThread {
                    loadingBox.visibility = View.GONE
                    Toast.makeText(this, "加载失败：${t.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                loading.set(false)
            }
        }.start()
    }

    /** 只按当前排序规则重排已有数据，不重新扫描应用列表 */
    private fun resortOnly() {
        val list = allApps.toMutableList()
        sort(list)
        allApps = list
        adapter.setData(list, Prefs.displayTime)
    }

    private fun sort(list: MutableList<AppEntry>) {
        when (Prefs.sortBy) {
            0 -> list.sortBy { it.displayLabel.lowercase() }
            1 -> list.sortBy { it.firstInstall }
            2 -> list.sortBy { it.lastUpdate }
            3 -> list.sortBy { it.backupCount }
        }
        if (Prefs.reverseOrder) list.reverse()
    }

    /** 刷新：清掉 root / 命名空间的缓存判断重新探测，并强制重扫应用列表 */
    private fun refresh() {
        backupDirPath.text = Prefs.backupHome
        Toast.makeText(this, "正在刷新…", Toast.LENGTH_SHORT).show()
        Root.reset()
        BackupManager.invalidateBackupsCache()
        startInit()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // 标题栏搜索（与原版一致）
        val searchItem = menu.add(0, 0, 0, "搜索")
        searchItem.setIcon(android.R.drawable.ic_menu_search)
        searchItem.setShowAsAction(
            MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW
        )
        val sv = androidx.appcompat.widget.SearchView(this)
        sv.queryHint = getString(R.string.search_hint)
        sv.setOnQueryTextListener(object : androidx.appcompat.widget.SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(q: String?) = true
            override fun onQueryTextChange(newText: String?): Boolean {
                scheduleFilter(newText ?: "")
                return true
            }
        })
        searchItem.actionView = sv
        val refreshItem = menu.add(0, 16, 0, "刷新")
        refreshItem.setIcon(android.R.drawable.ic_popup_sync)
        refreshItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        // 与原版一致的菜单顺序
        menu.add(0, 4, 0, "重新加载")
        menu.add(0, 10, 0, "新建应用备份")
        menu.add(0, 11, 0, "管理应用备份")
        menu.add(0, 6, 0, "运行命令")
        menu.add(0, 7, 0, "设置")
        menu.add(0, 12, 0, "新手教程")
        menu.add(0, 14, 0, "局域网互传")
        menu.add(0, 15, 0, "权限中心")
        menu.add(0, 13, 0, "谢谢支持")
        menu.add(0, 9, 0, "应用版本")
        menu.add(0, 8, 0, "错误日志")
        menu.add(0, 1, 0, "排序").setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(0, 2, 0, "显示系统应用").setCheckable(true).setChecked(Prefs.displaySystemApp)
        menu.add(0, 3, 0, "倒序").setCheckable(true).setChecked(Prefs.reverseOrder)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> {
                val names = arrayOf("应用名称", "安装时间", "更新时间", "备份时间")
                AlertDialog.Builder(this)
                    .setTitle("排序")
                    .setSingleChoiceItems(names, Prefs.sortBy) { d, which ->
                        Prefs.sortBy = which
                        d.dismiss()
                        resortOnly()
                    }.show()
            }
            2 -> {
                Prefs.displaySystemApp = !Prefs.displaySystemApp
                item.isChecked = Prefs.displaySystemApp
                // 应用集合变化，需要重扫
                loadApps(force = true)
            }
            3 -> {
                Prefs.reverseOrder = !Prefs.reverseOrder
                item.isChecked = Prefs.reverseOrder
                resortOnly()
            }
            4 -> refresh()
            16 -> refresh()
            6 -> startActivity(Intent(this, RunCmdActivity::class.java))
            7 -> startActivity(Intent(this, SettingsActivity::class.java))
            8 -> startActivity(Intent(this, LogsActivity::class.java))
            9 -> startActivity(Intent(this, AboutActivity::class.java))
            12 -> startActivity(Intent(this, TutorialActivity::class.java))
            13 -> startActivity(Intent(this, SupportActivity::class.java))
            14 -> startActivity(Intent(this, TransferActivity::class.java))
            15 -> startActivity(Intent(this, PermissionCenterActivity::class.java))
            10 -> startActivity(
                Intent(this, AppSelectActivity::class.java)
                    .putExtra("mode", "new").putExtra("userId", userId)
            )
            11 -> startActivity(
                Intent(this, AppSelectActivity::class.java)
                    .putExtra("mode", "manage").putExtra("userId", userId)
            )
        }
        return super.onOptionsItemSelected(item)
    }
}
