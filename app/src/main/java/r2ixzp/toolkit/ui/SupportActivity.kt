package r2ixzp.toolkit.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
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
