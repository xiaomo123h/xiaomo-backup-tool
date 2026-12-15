package r2ixzp.toolkit.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import r2ixzp.toolkit.R

class SupportActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        fun pad(v: Int) = (v * dp).toInt()
        fun lp(w: Int, h: Int, top: Int = 0) = LinearLayout.LayoutParams(w, h).apply { topMargin = pad(top) }

        val scroll = ScrollView(this)
        // 显式铺底：安卓9虚拟机里窗口背景可能不被绘制，页面会整片发黑
        scroll.setBackgroundColor(0xFFF7EEFD.toInt())
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad(14), pad(10), pad(14), pad(24))
        }
        scroll.addView(root)
        setContentView(scroll)

        // 顶部横幅
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SupportActivity, R.drawable.bg_support_banner)
            setPadding(pad(22), pad(26), pad(22), pad(26))
        }
        banner.addView(TextView(this).apply {
            text = "谢谢支持"
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(typeface, Typeface.BOLD)
        })
        banner.addView(TextView(this).apply {
            text = "觉得有帮助的话，给作者加油打气一下吧"
            textSize = 15f
            setTextColor(0xFFF3E3DA.toInt())
        }, lp(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 6))
        banner.addView(authorRow(dp), lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 16))
        root.addView(banner, lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 微信卡片
        root.addView(card("微信扫码捐赠", R.drawable.donate_wechat,
            "保存二维码后，打开微信「扫一扫」即可捐赠", lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 16), dp))

        // 支付宝卡片
        root.addView(card("支付宝扫码捐赠", R.drawable.donate_alipay,
            "打开支付宝「扫一扫」即可捐赠", lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 16), dp))

        // 支付宝领红包卡片
        root.addView(card("支付宝领红包", R.drawable.donate_hongbao,
            "打开支付宝「扫一扫」即可领红包", lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 16), dp, chip = null))

        // 底部祝福
        val note = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@SupportActivity, R.drawable.bg_support_note)
            setPadding(pad(18), pad(16), pad(18), pad(16))
        }
        note.addView(TextView(this).apply {
            text = "数据是回忆，也是生活。\n愿你备份的每一步都顺利，恢复的每一项都完整。\n换机无忧，平安喜乐，好运常在！"
            textSize = 15f
            setTextColor(0xFF7A3B3B.toInt())
            setLineSpacing(pad(4).toFloat(), 1f)
        })
        root.addView(note, lp(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 16))
    }

    /** 作者信息：头像 + 名字 + 开源地址（点击打开仓库，长按复制地址） */
    private fun authorRow(dp: Float): LinearLayout {
        fun pad(v: Int) = (v * dp).toInt()
        val repo = "https://github.com/xiaomo123h/xiaomo-backup-tool"
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatar = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = ContextCompat.getDrawable(this@SupportActivity, R.drawable.bg_support_avatar)
            clipToOutline = true
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
        row.addView(avatar, LinearLayout.LayoutParams(pad(48), pad(48)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = "小莫"
            textSize = 17f
            setTextColor(0xFFFFFFFF.toInt())
            setTypeface(typeface, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "开源地址：github.com/xiaomo123h/xiaomo-backup-tool"
            textSize = 12.5f
            setTextColor(0xFFF3E3DA.toInt())
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            isClickable = true
            setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo)))
                } catch (t: Throwable) {
                    Toast.makeText(this@SupportActivity, repo, Toast.LENGTH_LONG).show()
                }
            }
            setOnLongClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("开源地址", repo))
                Toast.makeText(this@SupportActivity, "开源地址已复制", Toast.LENGTH_SHORT).show()
                true
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = pad(3) })
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = pad(12)
        })
        return row
    }

    private fun card(title: String, imgRes: Int, tip: String, params: LinearLayout.LayoutParams, dp: Float, chip: String? = "作者 小莫"): LinearLayout {
        fun pad(v: Int) = (v * dp).toInt()
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ContextCompat.getDrawable(this@SupportActivity, R.drawable.bg_support_card)
            setPadding(pad(16), pad(16), pad(16), pad(16))
        }
        c.addView(TextView(this).apply {
            text = title
            textSize = 20f
            setTextColor(0xFF8A2F2F.toInt())
            setTypeface(typeface, Typeface.BOLD)
        })
        if (chip != null) {
            c.addView(TextView(this).apply {
                text = chip
                textSize = 13f
                setTextColor(0xFF8A2F2F.toInt())
                background = ContextCompat.getDrawable(this@SupportActivity, R.drawable.bg_support_chip)
                setPadding(pad(14), pad(3), pad(14), pad(3))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad(8) })
        }
        c.addView(ImageView(this).apply {
            setImageResource(imgRes)
            adjustViewBounds = true
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad(12) })
        c.addView(TextView(this).apply {
            text = tip
            textSize = 14f
            setTextColor(0xFF777777.toInt())
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad(10) })
        return c
    }
}
