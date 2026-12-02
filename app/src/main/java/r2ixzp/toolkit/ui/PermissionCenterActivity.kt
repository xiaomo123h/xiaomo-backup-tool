package r2ixzp.toolkit.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import r2ixzp.toolkit.Prefs
import r2ixzp.toolkit.Root

/**
 * 权限中心：分组展示本工具需要的各项权限，开关实时反映授权状态。
 * 首次打开应用且权限未齐时展示；全部授权或用户点「进入应用」后不再展示。
 */
class PermissionCenterActivity : AppCompatActivity() {

    private class Item(
        val title: String,
        val desc: () -> String,
        val granted: () -> Boolean,
        val request: () -> Unit
    )

    private class Row(val switch: Switch, val desc: TextView, val item: Item)

    private val rows = ArrayList<Row>()
    private lateinit var listBox: LinearLayout
    private lateinit var btnDone: TextView

    private val dp by lazy { resources.displayMetrics.density }
    private fun pad(v: Int) = (v * dp).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyDarkSystemBars()
        buildUi()
        buildGroups()
        refresh()
    }

    private fun applyDarkSystemBars() {
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            // 深色背景 -> 状态栏浅色图标
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(0, 0, 0, pad(24))
        }

        // 顶部：返回 + 居中标题
        val bar = FrameLayout(this)
        bar.addView(TextView(this).apply {
            text = "←"
            textSize = 26f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }, FrameLayout.LayoutParams(pad(56), pad(56), Gravity.START))
        bar.addView(TextView(this).apply {
            text = "权限中心"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, pad(56), Gravity.CENTER
        ))
        root.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, pad(56)
        ))

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)

        btnDone = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, pad(14), 0, pad(14))
            background = GradientDrawable().apply {
                cornerRadius = pad(12).toFloat()
                setColor(Color.parseColor("#2C6BED"))
            }
            setOnClickListener {
                // 权限中心是叠加在首页之上打开的，关闭后直接回首页，不再另开一个首页
                Prefs.permissionCenterDone = true
                finish()
            }
        }
        root.addView(btnDone, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(pad(20), pad(28), pad(20), 0) })

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.BLACK)
            addView(root)
        })
    }

    private fun buildGroups() {
        addGroup("工作模式", listOf(
            Item(
                "使用 ROOT 权限工作",
                { if (Root.isRoot) "已处于 ROOT 工作模式（点击可切换）" else "未获取 ROOT 权限，点击后请在 Magisk / KernelSU 中允许" },
                { Root.isRoot },
                { requestRoot() }
            )
        ))

        addGroup("必备权限", listOf(
            Item(
                "通知权限",
                { if (notificationsGranted()) "已允许显示通知" else "传输进度、后台任务需要显示通知" },
                { notificationsGranted() },
                { requestNotifications() }
            ),
            Item(
                "应用列表权限",
                {
                    if (appListGranted()) "已允许读取手机里安装的应用"
                    else "未授权，可能看不到手机里的应用，点这里去开启"
                },
                { appListGranted() },
                { openAppListSettings() }
            )
        ))

        addGroup("扩展权限组（少部分核心功能需要）", listOf(
            Item(
                "忽略电池优化",
                { if (ignoringBattery()) "已允许后台运行" else "息屏或切到后台时，局域网互传不中断" },
                { ignoringBattery() },
                { requestBattery() }
            )
        ))
    }

    /** 能否正常读取已安装应用（部分系统/隐私保护会拦截「应用列表」） */
    private fun appListGranted(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(i, 0).size >= 2
    }

    private fun openAppListSettings() {
        Toast.makeText(this, "请在权限设置里允许「应用列表 / 读取应用列表」", Toast.LENGTH_LONG).show()
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: Exception) {
        }
    }

    private fun addGroup(title: String, items: List<Item>) {
        listBox.addView(TextView(this).apply {
            text = title
            textSize = 16f
            setTextColor(Color.parseColor("#4C8DFF"))
            setTypeface(typeface, Typeface.BOLD)
            setPadding(pad(20), pad(22), pad(20), pad(6))
        })
        items.forEach { addItem(it) }
    }

    private fun addItem(item: Item) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad(20), pad(14), pad(20), pad(14))
            isClickable = true
            setOnClickListener { item.request() }
        }

        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = item.title
            textSize = 16.5f
            setTextColor(Color.WHITE)
        })
        val desc = TextView(this).apply {
            text = item.desc()
            textSize = 13f
            setTextColor(Color.parseColor("#8E8E93"))
            setPadding(0, pad(4), 0, 0)
        }
        texts.addView(desc)
        row.addView(texts, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))

        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val sw = Switch(this).apply {
            isClickable = false
            isFocusable = false
            thumbTintList = ColorStateList(
                states, intArrayOf(Color.WHITE, Color.parseColor("#8E8E93"))
            )
            trackTintList = ColorStateList(
                states, intArrayOf(Color.parseColor("#2C6BED"), Color.parseColor("#3A3A3C"))
            )
        }
        row.addView(sw)

        listBox.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        listBox.addView(View(this).apply {
            setBackgroundColor(Color.parseColor("#1C1C1E"))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
            setMargins(pad(20), 0, pad(20), 0)
        })

        rows.add(Row(sw, desc, item))
    }

    private fun refresh() {
        rows.forEach { row ->
            row.switch.isChecked = row.item.granted()
            row.desc.text = row.item.desc()
        }
        val all = rows.isNotEmpty() && rows.all { it.item.granted() }
        btnDone.text = if (all) "完成，进入应用" else "进入应用（部分权限未开启）"
    }

    override fun onResume() {
        super.onResume()
        if (::listBox.isInitialized) refresh()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
        // 用户拒绝系统弹窗时，引导到应用通知设置页
        if (requestCode == REQ_NOTIFICATION && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            openNotificationSettings()
        }
    }

    // ---------------- 各项权限 ----------------

    private fun requestRoot() {
        if (Root.isRoot) {
            Toast.makeText(this, "已获取 ROOT 权限", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "正在请求 ROOT 权限…", Toast.LENGTH_SHORT).show()
        Thread {
            Root.ensure()
            runOnUiThread { refresh() }
        }.start()
    }

    private fun notificationsGranted(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(this).areNotificationsEnabled()
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION)
            return
        }
        openNotificationSettings()
    }

    private fun openNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            })
        } catch (t: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                })
            } catch (_: Throwable) {
            }
        }
    }

    private fun ignoringBattery(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestBattery() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        if (ignoringBattery()) {
            Toast.makeText(this, "已允许后台运行", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            })
        } catch (t: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        private const val REQ_NOTIFICATION = 100

        /** 所有权限是否已就绪 */
        fun allGranted(ctx: Context): Boolean {
            if (!Root.isRoot) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return false
            if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) return false
            }
            return true
        }
    }
}
