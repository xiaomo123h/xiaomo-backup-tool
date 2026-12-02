package r2ixzp.toolkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import r2ixzp.toolkit.FtpServer
import r2ixzp.toolkit.LanTransfer
import r2ixzp.toolkit.Logger
import r2ixzp.toolkit.Prefs
import r2ixzp.toolkit.R

/** 局域网互传：同一 WiFi 下两台手机互传备份 */
class TransferActivity : AppCompatActivity() {

    private lateinit var tabSend: TextView
    private lateinit var tabRecv: TextView
    private lateinit var tabPc: TextView
    private lateinit var sendPanel: LinearLayout
    private lateinit var recvPanel: LinearLayout
    private lateinit var pcPanel: LinearLayout

    private lateinit var addrText: TextView
    private lateinit var sendState: TextView
    private lateinit var btnServer: Button

    private lateinit var pcAddr: TextView
    private lateinit var pcHost: TextView
    private lateinit var pcPort: TextView
    private lateinit var pcAuth: TextView
    private lateinit var pcState: TextView
    private lateinit var btnPc: Button

    private lateinit var inputAddr: EditText
    private lateinit var recvState: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var output: TextView
    private lateinit var batchRow: LinearLayout

    private var base = ""
    private val allBackups = ArrayList<Pair<LanTransfer.RemoteGroup, LanTransfer.RemoteBackup>>()
    private val checks = ArrayList<CheckBox>()

    private var progressDialog: AlertDialog? = null
    private var progressBar: ProgressBar? = null
    private var progressText: TextView? = null
    private var totalBytes = 0L
    private var receivedBytes = 0L

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var receiving = false

    private val dp by lazy { resources.displayMetrics.density }
    private fun pad(v: Int) = (v * dp).toInt()
    private fun ui(block: () -> Unit) = runOnUiThread { if (!isFinishing) block() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad(16), pad(12), pad(16), pad(28))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "手机与手机、手机与电脑连接同一个 WiFi（同一路由器），无需数据线、不经过外网。"
            textSize = 13.5f
            setTextColor(0xFF777777.toInt())
            setLineSpacing(pad(3).toFloat(), 1f)
        })

        // 顶部切换
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabSend = tab("发送")
        tabRecv = tab("接收")
        tabPc = tab("电脑互传")
        tabRow.addView(tabSend, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        tabRow.addView(tabRecv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = pad(8)
        })
        tabRow.addView(tabPc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = pad(8)
        })
        root.addView(tabRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(12) })

        buildSendPanel(root)
        buildRecvPanel(root)
        buildPcPanel(root)

        tabSend.setOnClickListener { switchTab(0) }
        tabRecv.setOnClickListener { switchTab(1) }
        tabPc.setOnClickListener { switchTab(2) }
        switchTab(0)
    }

    // ---------------- 发送 ----------------

    private fun buildSendPanel(root: LinearLayout) {
        sendPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(sendPanel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(14) })

        sendPanel.addView(TextView(this).apply {
            text = "使用方法：\n1. 两台手机连接同一个 WiFi（同一路由器）后，再点下面的「启动服务」\n2. 热点互传：发送方打开个人热点，接收方连接该热点后，再点「启动服务」\n3. 在另一台手机上打开本工具，菜单 → 局域网互传 → 接收\n4. 输入下面显示的地址，连接后勾选备份开始接收\n\n传输期间请保持本页面打开，不要退出。"
            textSize = 14f
            setTextColor(0xFF555555.toInt())
            setLineSpacing(pad(4).toFloat(), 1f)
        })

        addrText = TextView(this).apply {
            text = "服务未启动"
            textSize = 22f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(0xFF2F6FD0.toInt())
            gravity = Gravity.CENTER
            setPadding(pad(12), pad(16), pad(12), pad(16))
            isClickable = true
            background = ContextCompat.getDrawable(this@TransferActivity, R.drawable.bg_support_card)
            setOnClickListener { copyAddress(this) }
        }
        sendPanel.addView(addrText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(14) })

        sendState = TextView(this).apply {
            text = ""
            textSize = 13.5f
            setTextColor(0xFF777777.toInt())
            gravity = Gravity.CENTER
        }
        sendPanel.addView(sendState, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(10) })

        btnServer = Button(this).apply {
            text = "启动服务"
            textSize = 16f
            setOnClickListener { toggleServer() }
        }
        sendPanel.addView(btnServer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(14) })
    }

    private fun toggleServer() {
        if (LanTransfer.isRunning) {
            LanTransfer.stop()
            FtpServer.stop()
            refreshServerUi()
            updateLocks()
            return
        }
        btnServer.isEnabled = false
        btnPc.isEnabled = false
        sendState.text = "正在启动…"
        pcState.text = "正在启动…"
        Thread {
            try {
                val port = LanTransfer.start()
                val ftpPort = try {
                    FtpServer.start()
                } catch (t: Throwable) {
                    Logger.log("TransferActivity.ftp", t)
                    -1
                }
                val ip = LanTransfer.localIp()
                ui {
                    btnServer.isEnabled = true
                    btnPc.isEnabled = true
                    if (ip == null) {
                        LanTransfer.stop()
                        FtpServer.stop()
                        addrText.text = "未连接到 WiFi"
                        pcAddr.text = "未连接到 WiFi"
                        setPcParts("", "")
                        sendState.text = "请先连接 WiFi 后再启动"
                        pcState.text = "请先连接 WiFi 后再启动"
                    } else {
                        addrText.text = "$ip:$port"
                        pcAddr.text = if (ftpPort > 0) "ftp://$ip:$ftpPort" else "FTP 启动失败"
                        if (ftpPort > 0) setPcParts(ip, ftpPort.toString()) else setPcParts("", "")
                        sendState.text = "服务已启动，等待对方连接（点地址可复制）"
                        pcState.text = "服务已启动：电脑粘贴上面的 ftp:// 地址；手机文件管理器按下面「主机/端口」分开填"
                        updateLocks()
                    }
                    refreshServerUi()
                }
            } catch (t: Throwable) {
                Logger.log("TransferActivity.start", t)
                ui {
                    btnServer.isEnabled = true
                    btnPc.isEnabled = true
                    sendState.text = "启动失败：${t.message}"
                    pcState.text = "启动失败：${t.message}"
                    refreshServerUi()
                }
            }
        }.start()
    }

    private fun refreshServerUi() {
        pcAuth.text = authText()
        if (LanTransfer.isRunning) {
            btnServer.text = "停止服务"
            btnPc.text = "停止服务"
            if (addrText.text.toString() == "服务未启动") addrText.text = "服务运行中"
        } else {
            btnServer.text = "启动服务"
            btnServer.isEnabled = true
            btnPc.text = "启动服务"
            btnPc.isEnabled = true
            addrText.text = "服务未启动"
            sendState.text = ""
            pcAddr.text = "服务未启动"
            setPcParts("", "")
            pcState.text = ""
        }
    }

    /** 登录账号/密码提示：每次启动服务随机生成 */
    private fun authText(): String =
        if (FtpServer.isRunning && FtpServer.loginUser.isNotEmpty()) {
            "登录账号：${FtpServer.loginUser}　登录密码：${FtpServer.loginPass}\n（每次启动随机生成，点一下复制）"
        } else {
            "登录账号：—　登录密码：—\n（启动服务后显示）"
        }

    /** 更新「主机 / 端口」拆分提示，空值表示隐藏 */
    private fun setPcParts(host: String, port: String) {
        if (host.isEmpty() || port.isEmpty()) {
            pcHost.text = "主机：—"
            pcPort.text = "端口：—"
            return
        }
        pcHost.text = "主机：$host"
        pcPort.text = "端口：$port"
    }

    // ---------------- 电脑互传 ----------------

    /** 备份目录提示：直接显示首页当前选择的备份目录地址 */
    private fun backupDirHint(): String = "提示：备份目录为 ${Prefs.backupHome}"

    private fun buildPcPanel(root: LinearLayout) {
        pcPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = LinearLayout.GONE
        }
        root.addView(pcPanel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(14) })

        pcPanel.addView(TextView(this).apply {
            text = "使用方法：\n1. 电脑和手机连接同一个 WiFi（同一路由器），电脑不需要装任何软件\n2. 点下面「启动服务」\n3. 【电脑】打开「此电脑 / 资源管理器」，地址栏粘贴下面整串 ftp:// 地址后回车，弹窗里填下面显示的账号和密码\n4. 【手机文件管理器】MT 管理器 / ES 文件浏览器等：新建 FTP，类型选 FTP\n     · 主机：填下面「主机」那一行的 IP，例如 192.168.2.102（不带 ftp://，不带冒号）\n     · 端口：填下面「端口」那一行的数字，例如 2121\n     · 用户名 / 密码：填下面「登录账号 / 登录密码」显示的内容\n5. 就能像 U 盘一样直接浏览手机内部存储，下载、上传、删除、改名都可以"
            textSize = 14f
            setTextColor(0xFF555555.toInt())
            setLineSpacing(pad(4).toFloat(), 1f)
        })

        // 备份目录：白色圆角卡片，点一下复制
        pcPanel.addView(TextView(this).apply {
            text = backupDirHint() + "（点一下复制）"
            textSize = 14f
            setTextColor(0xFF555555.toInt())
            setLineSpacing(pad(4).toFloat(), 1f)
            setPadding(pad(12), pad(10), pad(12), pad(10))
            isClickable = true
            background = ContextCompat.getDrawable(this@TransferActivity, R.drawable.bg_support_card)
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("备份目录", Prefs.backupHome))
                Toast.makeText(
                    this@TransferActivity, "备份目录已复制：${Prefs.backupHome}", Toast.LENGTH_SHORT
                ).show()
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(10) })

        pcPanel.addView(TextView(this).apply {
            text = "传输期间请保持本页面打开，不要退出。"
            textSize = 14f
            setTextColor(0xFF555555.toInt())
            setLineSpacing(pad(4).toFloat(), 1f)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(10) })

        pcPanel.addView(TextView(this).apply {
            text = "ftp 地址（资源管理器直接打开，点一下复制）"
            textSize = 12.5f
            setTextColor(0xFF888888.toInt())
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(14) })

        pcAddr = TextView(this).apply {
            text = "服务未启动"
            textSize = 20f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(0xFF2F6FD0.toInt())
            gravity = Gravity.CENTER
            setPadding(pad(12), pad(16), pad(12), pad(16))
            isClickable = true
            background = ContextCompat.getDrawable(this@TransferActivity, R.drawable.bg_support_card)
            setOnClickListener { copyAddress(this) }
        }
        pcPanel.addView(pcAddr, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(6) })

        // 拆解说明：ftp://IP:端口 —— 告诉用户哪段是主机、哪段是端口
        pcPanel.addView(TextView(this).apply {
            text = "↑ 这一串拆开看：ftp:// 是协议不用填；冒号前面是「主机」；冒号后面是「端口」。\n手机文件管理器（MT 管理器等）要分开填，不要整串粘贴到「主机」里。"
            textSize = 12.5f
            setTextColor(0xFF888888.toInt())
            setLineSpacing(pad(3).toFloat(), 1f)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(10) })

        // 主机 / 端口 分开显示，各自点一下可单独复制
        val partsCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(pad(12), pad(10), pad(12), pad(10))
            background = ContextCompat.getDrawable(this@TransferActivity, R.drawable.bg_support_card)
        }
        pcHost = TextView(this).apply {
            text = "主机：—"
            textSize = 15f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(0xFF2F6FD0.toInt())
            setPadding(0, pad(6), 0, pad(6))
            isClickable = true
            setOnClickListener { copyPart(this, "主机") }
        }
        partsCard.addView(pcHost, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f))
        pcPort = TextView(this).apply {
            text = "端口：—"
            textSize = 15f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(0xFF2F6FD0.toInt())
            setPadding(0, pad(6), 0, pad(6))
            isClickable = true
            setOnClickListener { copyPart(this, "端口") }
        }
        partsCard.addView(pcPort, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        pcPanel.addView(partsCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(6) })

        // 每次启动随机生成的登录账号/密码，点一下复制
        pcAuth = TextView(this).apply {
            text = authText()
            textSize = 14f
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(0xFF2F6FD0.toInt())
            setPadding(pad(12), pad(10), pad(12), pad(10))
            isClickable = true
            background = ContextCompat.getDrawable(this@TransferActivity, R.drawable.bg_support_card)
            setOnClickListener {
                if (!FtpServer.isRunning) {
                    Toast.makeText(this@TransferActivity, "请先启动服务", Toast.LENGTH_SHORT).show()
                } else {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(
                        ClipData.newPlainText(
                            "FTP 账号", "${FtpServer.loginUser} / ${FtpServer.loginPass}"
                        )
                    )
                    Toast.makeText(this@TransferActivity, "账号密码已复制", Toast.LENGTH_SHORT).show()
                }
            }
        }
        pcPanel.addView(pcAuth, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(6) })

        pcState = TextView(this).apply {
            text = ""
            textSize = 13.5f
            setTextColor(0xFF777777.toInt())
            gravity = Gravity.CENTER
        }
        pcPanel.addView(pcState, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(10) })

        btnPc = Button(this).apply {
            text = "启动服务"
            textSize = 16f
            setOnClickListener { toggleServer() }
        }
        pcPanel.addView(btnPc, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(14) })
    }

    // ---------------- 接收 ----------------

    private fun buildRecvPanel(root: LinearLayout) {
        recvPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = LinearLayout.GONE
        }
        root.addView(recvPanel, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(14) })

        inputAddr = EditText(this).apply {
            hint = "对方显示的地址，例如 192.168.1.5:8080"
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        recvPanel.addView(inputAddr, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val btnConnect = Button(this).apply {
            text = "连接并浏览对方备份"
            textSize = 15f
            setOnClickListener { connect() }
        }
        recvPanel.addView(btnConnect, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(8) })

        recvState = TextView(this).apply {
            text = "输入对方「发送」页面显示的地址后连接"
            textSize = 13.5f
            setTextColor(0xFF777777.toInt())
        }
        recvPanel.addView(recvState, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(10) })

        batchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = LinearLayout.GONE
        }
        batchRow.addView(Button(this).apply {
            text = "全选"
            textSize = 14f
            setOnClickListener { setAllChecked(true) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        batchRow.addView(Button(this).apply {
            text = "取消全选"
            textSize = 14f
            setOnClickListener { setAllChecked(false) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = pad(6)
        })
        batchRow.addView(Button(this).apply {
            text = "接收选中"
            textSize = 14f
            setOnClickListener { receiveSelected() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = pad(6)
        })
        recvPanel.addView(batchRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(8) })

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        recvPanel.addView(listBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(8) })

        output = TextView(this).apply {
            text = ""
            textSize = 12.5f
            setTextColor(0xFF444444.toInt())
            setTypeface(Typeface.MONOSPACE)
            setLineSpacing(pad(2).toFloat(), 1f)
        }
        recvPanel.addView(output, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(10) })
    }

    private fun connect() {
        val raw = inputAddr.text.toString()
        base = LanTransfer.normalizeBase(raw)
        if (base.isEmpty()) {
            Toast.makeText(this, "请先输入对方地址", Toast.LENGTH_SHORT).show()
            return
        }
        recvState.text = "正在连接…"
        listBox.removeAllViews()
        allBackups.clear()
        checks.clear()
        batchRow.visibility = LinearLayout.GONE
        Thread {
            try {
                val groups = LanTransfer.fetchList(base)
                ui {
                    if (groups.isEmpty()) {
                        recvState.text = "对方没有可传输的备份"
                        return@ui
                    }
                    val total = groups.sumOf { it.backups.size }
                    recvState.text = "共 ${groups.size} 个应用、$total 个备份，勾选后点「接收选中」批量下载"
                    renderGroups(groups)
                    batchRow.visibility = LinearLayout.VISIBLE
                }
            } catch (t: Throwable) {
                Logger.log("TransferActivity.connect", t)
                ui { recvState.text = "连接失败：${t.message ?: "未知错误"}（确认两台手机在同一 WiFi、对方服务已启动）" }
            }
        }.start()
    }

    private fun renderGroups(groups: List<LanTransfer.RemoteGroup>) {
        for (g in groups) {
            listBox.addView(TextView(this).apply {
                text = if (g.versionName.isNotEmpty()) "${g.appName} ${g.versionName}" else g.appName
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(0xFF222222.toInt())
                setPadding(0, pad(12), 0, pad(2))
            })
            for (b in g.backups) {
                val totalSize = b.files.sumOf { it.size }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(pad(4), pad(6), pad(4), pad(6))
                }
                val cb = CheckBox(this)
                row.addView(cb, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ))
                val info = TextView(this).apply {
                    text = "${b.time}\n${LanTransfer.humanSize(totalSize)} · ${b.files.size} 个分区"
                    textSize = 13f
                    setTextColor(0xFF666666.toInt())
                    setLineSpacing(pad(2).toFloat(), 1f)
                }
                row.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = pad(4)
                })
                row.addView(Button(this).apply {
                    text = "接收"
                    textSize = 14f
                    setOnClickListener { showReceiveDialog(g, b) }
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ))
                row.setOnClickListener { cb.isChecked = !cb.isChecked }
                listBox.addView(row)
                allBackups.add(Pair(g, b))
                checks.add(cb)
            }
        }
    }

    /** 只保留 apk / data / user / media 四个核心分区 */
    private fun coreFiles(b: LanTransfer.RemoteBackup): List<LanTransfer.RemoteFile> =
        b.files.filter { it.type == "apk" || it.type == "data" || it.type == "user" || it.type == "media" }

    private fun setAllChecked(on: Boolean) {
        for (cb in checks) cb.isChecked = on
    }

    private fun showReceiveDialog(g: LanTransfer.RemoteGroup, b: LanTransfer.RemoteBackup) {
        val core = coreFiles(b)
        if (core.isEmpty()) {
            Toast.makeText(this, "该备份没有 apk/data/user/media 分区", Toast.LENGTH_SHORT).show()
            return
        }
        // 与备份/恢复弹窗一致的四卡片布局
        val v = layoutInflater.inflate(R.layout.dialog_backup_manage, null)
        v.findViewById<CheckBox>(R.id.mForce).visibility = View.GONE
        val boxes = mapOf(
            "apk" to v.findViewById<CheckBox>(R.id.mApk),
            "user" to v.findViewById<CheckBox>(R.id.mUser),
            "data" to v.findViewById<CheckBox>(R.id.mData),
            "media" to v.findViewById<CheckBox>(R.id.mMedia)
        )
        val cards = mapOf(
            "apk" to v.findViewById<View>(R.id.cardApk),
            "user" to v.findViewById<View>(R.id.cardUser),
            "data" to v.findViewById<View>(R.id.cardData),
            "media" to v.findViewById<View>(R.id.cardMedia)
        )
        val sizeViews = mapOf(
            "apk" to v.findViewById<TextView>(R.id.sizeApk),
            "user" to v.findViewById<TextView>(R.id.sizeUser),
            "data" to v.findViewById<TextView>(R.id.sizeData),
            "media" to v.findViewById<TextView>(R.id.sizeMedia)
        )
        val sizes = core.groupBy { it.type }.mapValues { e -> e.value.sumOf { it.size } }
        for ((k, box) in boxes) {
            val size = sizes[k] ?: 0L
            sizeViews[k]?.text = if (size > 0L) LanTransfer.humanSize(size) else "无"
            if (size <= 0L) {
                box.isChecked = false
                box.isEnabled = false
                cards[k]?.alpha = 0.45f
            }
            cards[k]?.setOnClickListener { if (box.isEnabled) box.isChecked = !box.isChecked }
        }
        AlertDialog.Builder(this)
            .setTitle(if (g.versionName.isNotEmpty()) "${g.appName} ${g.versionName}" else g.appName)
            .setView(v)
            .setPositiveButton("接收") { _, _ ->
                val chosen = core.filter { boxes[it.type]?.isChecked == true }
                if (chosen.isEmpty()) {
                    Toast.makeText(this, "请至少选择一个分区", Toast.LENGTH_SHORT).show()
                } else {
                    receiveFiles(chosen)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun receiveSelected() {
        val chosen = ArrayList<LanTransfer.RemoteFile>()
        for (i in checks.indices) {
            if (checks[i].isChecked) {
                val (_, b) = allBackups[i]
                chosen.addAll(coreFiles(b))
            }
        }
        if (chosen.isEmpty()) {
            Toast.makeText(this, "请先勾选要接收的备份", Toast.LENGTH_SHORT).show()
            return
        }
        receiveFiles(chosen)
    }

    private fun receiveFiles(chosen: List<LanTransfer.RemoteFile>) {
        cancelRequested = false
        receiving = true
        updateLocks()
        totalBytes = chosen.sumOf { it.size }
        receivedBytes = 0L
        append("开始接收 ${chosen.size} 个分区…")
        ui { showProgressDialog(chosen.size) }
        TransferNotify.update(this, "准备接收 ${chosen.size} 个分区…", 0, force = true)
        // 下载与落盘逻辑在 LanReceiver 里，界面只负责展示进度
        val task = LanReceiver(
            ctx = this,
            base = base,
            files = chosen,
            shouldCancel = { cancelRequested },
            onProgress = { f, done, total ->
                receivedBytes = done
                val pct = if (total > 0) (done * 100 / total).toInt() else 0
                val text = "${f.type}  ${LanTransfer.humanSize(done)} / ${LanTransfer.humanSize(total)}  ($pct%)"
                ui {
                    progressBar?.progress = pct
                    progressText?.text = text
                    recvState.text = "接收中：${f.type} $pct%"
                    TransferNotify.update(this@TransferActivity, text, pct)
                }
            },
            onSaved = { f, got ->
                ui { append("已接收：${f.pkg} ${f.type} ${LanTransfer.humanSize(got)}") }
            },
            onFailed = { f, msg ->
                ui {
                    append(
                        if (msg == "保存失败") "保存失败：${f.pkg} ${f.type}"
                        else "失败：${f.type}（${msg ?: "未知错误"}）"
                    )
                }
            }
        )
        Thread {
            val okCount = task.run()
            ui {
                progressDialog?.dismiss()
                progressDialog = null
                receiving = false
                updateLocks()
                TransferNotify.dismiss(this@TransferActivity)
                if (cancelRequested) {
                    recvState.text = "已取消接收（成功 $okCount / ${chosen.size}）"
                    append("== 已取消：成功 $okCount / ${chosen.size} ==")
                } else {
                    recvState.text = "接收完成，成功 $okCount / ${chosen.size}"
                    append("== 完成：成功 $okCount / ${chosen.size} ==")
                }
            }
        }.start()
    }

    private fun showProgressDialog(fileCount: Int) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad(20), pad(4), pad(20), pad(4))
        }
        progressText = TextView(this).apply {
            text = "准备接收 $fileCount 个分区…"
            textSize = 13f
            setTextColor(0xFF444444.toInt())
            setPadding(0, 0, 0, pad(10))
        }
        box.addView(progressText)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
        }
        box.addView(progressBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        progressDialog = AlertDialog.Builder(this)
            .setTitle("正在接收备份")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("取消") { _, _ ->
                cancelRequested = true
                recvState.text = "正在取消…"
            }
            .show()
    }

    // ---------------- 通用 ----------------

    /** 点一下地址即复制到剪贴板 */
    private fun copyAddress(tv: TextView) {
        val text = tv.text.toString().trim()
        if (text.isEmpty() || text.startsWith("服务") || text.startsWith("未连接")) {
            Toast.makeText(this, "请先启动服务", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("局域网互传地址", text))
        Toast.makeText(this, "地址已复制：$text", Toast.LENGTH_SHORT).show()
    }

    /** 复制「主机：xxx」/「端口：xxx」里冒号后面的值 */
    private fun copyPart(tv: TextView, label: String) {
        val value = tv.text.toString().substringAfter("：", "").trim()
        if (value.isEmpty() || value == "—") {
            Toast.makeText(this, "请先启动服务", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(this, "$label 已复制：$value", Toast.LENGTH_SHORT).show()
    }

    /** 服务运行中或正在接收时启动前台服务保活（息屏/后台不中断），否则停止 */
    private fun updateLocks() {
        if (LanTransfer.isRunning || receiving) {
            TransferService.start(this)
        } else {
            TransferService.stop(this)
        }
    }

    private fun append(line: String) {
        ui { output.append(line + "\n") }
    }

    private fun tab(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14.5f
        gravity = Gravity.CENTER
        setPadding(0, pad(11), 0, pad(11))
        setTypeface(typeface, Typeface.BOLD)
    }

    private fun switchTab(mode: Int) {
        sendPanel.visibility = if (mode == 0) LinearLayout.VISIBLE else LinearLayout.GONE
        recvPanel.visibility = if (mode == 1) LinearLayout.VISIBLE else LinearLayout.GONE
        pcPanel.visibility = if (mode == 2) LinearLayout.VISIBLE else LinearLayout.GONE
        styleTab(tabSend, mode == 0)
        styleTab(tabRecv, mode == 1)
        styleTab(tabPc, mode == 2)
    }

    private fun styleTab(t: TextView, active: Boolean) {
        if (active) {
            t.setTextColor(0xFFFFFFFF.toInt())
            t.background = ContextCompat.getDrawable(this, R.drawable.bg_support_banner)
        } else {
            t.setTextColor(0xFF666666.toInt())
            t.background = ContextCompat.getDrawable(this, R.drawable.bg_tab_inactive)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        LanTransfer.stop()
        FtpServer.stop()
        receiving = false
        TransferService.stop(this)
        TransferNotify.dismiss(this)
    }
}
