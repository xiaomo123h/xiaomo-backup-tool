package r2ixzp.toolkit.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import r2ixzp.toolkit.R

class TutorialActivity : AppCompatActivity() {

    private val steps = listOf(
        "授权 Root" to "首次打开软件会弹出 Root(超级用户)授权请求，请选择「允许」。\n如果没弹出或误点了拒绝，请到 KernelSU / Magisk 的超级用户列表里，给「小莫备份工具」开启授权，然后重新打开本软件。",
        "设置备份目录" to "主页最上方「备份目录」一行显示备份保存位置，长按它可以修改（支持内置存储、SD卡、U盘）。\n所有备份文件都保存在该目录的 AppBackup 文件夹里。\n注意：选择目录时要选「AppBackup 所在的那一层」，不要点进 AppBackup 文件夹里面再确定，否则会识别不到备份。",
        "备份应用" to "右上角「⋮」菜单 → 新建应用备份：\n1. 用顶部搜索快速找到要备份的应用\n2. 勾选应用，右侧四个框是分区（默认全选）：\n安装包（apk）＝程序本体\n应用数据（user）＝存档、账号、登录状态、设置\n外部数据（data）＝Android/data 资源素材（模型/图片/音效）\n媒体文件（media）＝Android/media 媒体文件（应用保存的音视频/录音等，卸载后通常保留）\n3. 名称旁带「安卓ID（SSAID）」标签的应用，备份时会一并记录它的应用级 Android ID，恢复时自动写回（需重启手机后生效）\n4. 点底部「备份」按钮，等待进度完成即可",
        "查看备份" to "主页每个应用名称下方显示「N个备份」和最后一次备份时间。\n点应用进入详情页，可以看到每一次备份的时间和编号；长按某条备份还能给它设置自定义名称，方便区分不同备份。",
        "管理备份" to "右上角菜单 → 管理应用备份：\n勾选应用后可以批量「删除 / 恢复」。\n点某条备份的「管理」会弹出四张分区卡片（安装包 / 应用数据 / 外部数据 / 媒体文件），显示各自大小，点卡片即可勾选；这次备份里没有的分区显示「无」且不可选。\n恢复时卡片下方可勾选「强制恢复（测试版）」：拿不到应用 UID 或解压出错时也继续恢复、不回滚。\n删除时只删除勾选的分区，不会误删其他分区。",
        "恢复应用" to "两种方式：\n1. 管理应用备份里勾选后点「恢复」\n2. 点应用进详情页，在某条备份上点「管理」→「恢复」\n已卸载的应用也会显示在主页（名字带删除线），点进去可以直接恢复。",
        "换机迁移" to "把整个备份目录拷贝到新手机（数据线、网盘均可），在新手机上打开本软件，长按主页「备份目录」选择拷贝过来的文件夹，即可直接恢复所有备份。\n注意：不要重命名 AppBackup 文件夹和里面的包名文件夹、备份文件，改了名字就无法识别。",
        "局域网互传" to "右上角「⋮」菜单 → 局域网互传：\n【发送方】切到「发送（本机共享）」页，两台手机先连同一个 WiFi（或发送方打开个人热点、接收方连上该热点），再点「启动服务」，页面会显示一个地址（如 192.168.1.5:8080）。\n【接收方】切到「接收（从对方下载）」页，输入发送方显示的地址，点「连接并浏览对方备份」。\n连接成功后会列出对方所有备份：\n• 想批量传：勾选要的备份（可点顶部「全选」），再点「接收选中」开始下载\n• 想只传某一条：点该行的「接收」按钮，在弹窗里点选四张分区卡片（安装包 / 应用数据 / 外部数据 / 媒体文件，对方没有的分区显示「无」），再点「接收」\n接收过程会弹出进度条，可随时点「取消」中断；传输期间息屏或切后台都不会中断。",
        "电脑互传" to "右上角「⋮」菜单 → 局域网互传 → 切到「电脑互传」页：\n1. 电脑和手机连同一个 WiFi（同一个路由器）\n2. 点「启动服务」，页面会显示 ftp://192.168.1.5:2121 这样的地址\n3. 【电脑】打开「此电脑 / 资源管理器」，地址栏粘贴这一整串地址后回车（用户名密码随便填）\n4. 【手机文件管理器】MT 管理器 / ES 文件浏览器等：新建 FTP，类型选 FTP\n     · 主机：只填冒号前面的 IP（如 192.168.1.5），不要带 ftp://，不要带冒号\n     · 端口：只填冒号后面的数字（如 2121）\n     · 用户名填 anonymous，密码留空\n5. 连上后就能像 U 盘一样浏览手机内部存储：下载、上传、删除、改名都可以\n\n⚠️ 一句话记法：ftp://IP:端口 —— ftp:// 不用填，「:」前面是主机，「:」后面是端口。整串直接粘到「主机」里是连不上的。\n\n想直接找备份，按首页显示的备份目录进入即可（FTP 里的路径 = 内部存储下的相对目录）。\n首页的「备份目录」点一下就能复制当前目录路径，长按可以修改。\n\n注意：传输期间保持本页面打开，不要退出。"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        fun pad(v: Int) = (v * dp).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad(20), pad(16), pad(20), pad(24))
        }
        container.addView(TextView(this).apply {
            text = "新手教程"
            textSize = 22f
            setTextColor(0xFF0061A3.toInt())
            setTypeface(typeface, Typeface.BOLD)
        })
        container.addView(TextView(this).apply {
            text = "按照下面的步骤，轻松完成应用备份与恢复"
            textSize = 13f
            setPadding(0, pad(4), 0, pad(6))
        })

        steps.forEachIndexed { i, (title, body) ->
            container.addView(TextView(this).apply {
                text = "${i + 1}. $title"
                textSize = 16f
                setTextColor(0xFF0061A3.toInt())
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, pad(16), 0, pad(4))
            })
            container.addView(TextView(this).apply {
                text = body
                textSize = 14f
                setTextColor(0xFF333333.toInt())
                setLineSpacing(dp * 3, 1f)
            })
        }

        // 间隔
        container.addView(View(this), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, pad(20)
        ))
        // 常见错误（重点）
        container.addView(TextView(this).apply {
            text = "常见错误（会导致识别不到备份、无法恢复）：\n1. 备份目录选到了 AppBackup 文件夹里面 —— 正确做法是选 AppBackup 的上一层目录\n2. 修改了 AppBackup、包名文件夹或备份文件的名称\n如果已经改错：把名称改回原样即可恢复识别。"
            textSize = 13f
            setTextColor(0xFFB71C1C.toInt())
            background = GradientDrawable().apply {
                cornerRadius = pad(14).toFloat()
                setColor(0xFFFFEBEE.toInt())
            }
            setPadding(pad(12), pad(10), pad(12), pad(10))
        })
        container.addView(View(this), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, pad(10)
        ))
        // 小提示
        container.addView(TextView(this).apply {
            text = "小提示：四个分区不确定就全勾，备份最全；只想要账号和进度至少勾 user。恢复时勾哪部分就恢复哪部分，恢复会覆盖应用现有数据，重要数据请先备份。"
            textSize = 13f
            setTextColor(0xFF8A5A00.toInt())
            background = GradientDrawable().apply {
                cornerRadius = pad(14).toFloat()
                setColor(0xFFFFF6E0.toInt())
            }
            setPadding(pad(12), pad(10), pad(12), pad(10))
        })

        val btn = Button(this).apply {
            text = "我已了解，开始使用"
            background = getDrawable(R.drawable.btn_lightblue)
            setTextColor(0xFF0061A3.toInt())
            setAllCaps(false)
            setOnClickListener { finish() }
        }
        container.addView(btn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, pad(48)
        ).apply { topMargin = pad(20) })

        setContentView(ScrollView(this).apply {
            // 显式铺底，虚拟机/老系统上不依赖窗口背景，避免整页发黑
            setBackgroundColor(0xFFF7EEFD.toInt())
            addView(container)
        })
    }
}
