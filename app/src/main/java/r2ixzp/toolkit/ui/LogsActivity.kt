package r2ixzp.toolkit.ui

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import r2ixzp.toolkit.Logger
import r2ixzp.toolkit.R

class LogsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // 显式铺底：安卓9虚拟机里窗口背景可能不被绘制，页面会整片发黑
            setBackgroundColor(0xFFF7EEFD.toInt())
        }
        val btn = Button(this).apply { text = "清理日志" }
        val scroll = ScrollView(this)
        val tv = TextView(this).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(20, 20, 20, 20)
            text = Logger.read().ifEmpty { "(无日志)" }
        }
        scroll.addView(tv)
        root.addView(btn)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        btn.setOnClickListener {
            Logger.clear()
            tv.text = "(无日志)"
        }
    }
}
