package r2ixzp.toolkit.ui

import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import r2ixzp.toolkit.R

class AboutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(40, 60, 40, 40)
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
        }
        val name = TextView(this).apply {
            text = getString(R.string.AppName)
            textSize = 22f
            setPadding(0, 16, 0, 4)
        }
        val ver = TextView(this).apply {
            text = "v${packageManager.getPackageInfo(packageName, 0).versionName}（重写版）"
            setTextColor(0xFF666666.toInt())
        }
        val desc = TextView(this).apply {
            text = getString(R.string.about_app)
            setPadding(0, 40, 0, 20)
            textSize = 15f
        }
        val log = TextView(this).apply {
            text = try {
                assets.open("change_log.txt").bufferedReader().readText()
            } catch (t: Throwable) {
                ""
            }
            textSize = 13f
            setTextColor(0xFF666666.toInt())
        }
        root.addView(icon, LinearLayout.LayoutParams(220, 220))
        root.addView(name)
        root.addView(ver)
        root.addView(desc)
        root.addView(log)
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }
}
