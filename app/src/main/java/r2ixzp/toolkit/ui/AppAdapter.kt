package r2ixzp.toolkit.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import r2ixzp.toolkit.AppEntry
import r2ixzp.toolkit.IconLoader
import r2ixzp.toolkit.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PAYLOAD_ICON = 1

class AppAdapter(
    private val onClick: (AppEntry) -> Unit,
    private val onLongClick: (AppEntry) -> Unit
) : RecyclerView.Adapter<AppAdapter.VH>() {

    private val all = ArrayList<AppEntry>()
    private val shown = ArrayList<AppEntry>()
    private var oldList: List<AppEntry> = emptyList()
    private var defIcon: android.graphics.drawable.Drawable? = null

    private val diffCb = object : DiffUtil.Callback() {
        override fun getOldListSize(): Int = oldList.size
        override fun getNewListSize(): Int = shown.size
        override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
            oldList[oldPos].pkg == shown[newPos].pkg

        override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean {
            val a = oldList[oldPos]
            val b = shown[newPos]
            return a.displayLabel == b.displayLabel && a.versionName == b.versionName &&
                a.versionCode == b.versionCode && a.backupCount == b.backupCount &&
                a.isFrozen == b.isFrozen && a.hasSsaid == b.hasSsaid &&
                a.installed == b.installed && a.lastUpdate == b.lastUpdate && a.icon === b.icon
        }
    }

    var selectionMode = false
        set(v) {
            field = v
            notifyDataSetChanged()
        }
    var query = ""
        private set
    private var showTime = true
    private val timeFmt = SimpleDateFormat("yy-MM-dd HH:mm:ss", Locale.US)

    /** 用 DiffUtil 做局部刷新：排序/过滤变化时只动真正变化的行，不再整表重绑 */
    private fun submit(newShown: List<AppEntry>) {
        oldList = ArrayList(shown)
        shown.clear()
        shown.addAll(newShown)
        DiffUtil.calculateDiff(diffCb, true).dispatchUpdatesTo(this)
    }

    fun setData(list: List<AppEntry>, showTime: Boolean) {
        all.clear()
        all.addAll(list)
        this.showTime = showTime
        submit(filterList(query))
    }

    fun applyFilter(q: String) {
        query = q
        submit(filterList(q))
    }

    private fun filterList(q: String): List<AppEntry> {
        val needle = q.trim().lowercase()
        if (needle.isEmpty()) return ArrayList(all)
        return all.filter {
            it.pkg.lowercase().contains(needle) || it.displayLabel.lowercase().contains(needle)
        }
    }

    fun checkedItems(): List<AppEntry> = all.filter { it.checked }

    fun clearChecks() {
        all.forEach { it.checked = false }
        selectionMode = false
    }

    /** 后台取到图标后按包名刷新对应行，只重绘图标，避免整行重绑 */
    fun notifyIconChanged(pkg: String) {
        val pos = shown.indexOfFirst { it.pkg == pkg }
        if (pos >= 0) notifyItemChanged(pos, PAYLOAD_ICON)
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.icon)
        val name: TextView = v.findViewById(R.id.name)
        val tagSsaid: TextView = v.findViewById(R.id.tagSsaid)
        val pkg: TextView = v.findViewById(R.id.pkg)
        val info: TextView = v.findViewById(R.id.info)
        val box: CheckBox = v.findViewById(R.id.box)
        val rootRow: LinearLayout = v.findViewById(R.id.row)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        if (defIcon == null) defIcon = parent.context.getDrawable(android.R.drawable.sym_def_app_icon)
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = shown.size

    override fun onBindViewHolder(h: VH, position: Int, payloads: MutableList<Any>) {
        // 局部刷新：图标后到只换图片，不重绑整行（快速滑动时也不会整屏重绘）
        if (payloads.contains(PAYLOAD_ICON)) {
            val e = shown.getOrNull(position) ?: return
            h.icon.setImageDrawable(e.icon ?: defIcon)
            return
        }
        super.onBindViewHolder(h, position, payloads)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val e = shown[position]
        // 第一行：名称 版本名(版本号)，与原版一致
        h.name.text = if (e.versionName.isNotEmpty())
            "${e.displayLabel} ${e.versionName}(${e.versionCode})" else e.displayLabel
        h.tagSsaid.visibility = if (e.hasSsaid) View.VISIBLE else View.GONE
        // 已卸载但有备份：名称加删除线（与原版一致）
        h.name.paintFlags = if (e.installed) {
            h.name.paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG.inv()
        } else {
            h.name.paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG
        }
        // 第二行：始终显示备份数（与原版一致），附加冻结/更新时间
        val sb = StringBuilder("${e.backupCount}个备份")
        if (e.isFrozen) sb.append(" · ❄已冻结")
        if (showTime && e.lastUpdate > 0) {
            sb.append(" · ").append(timeFmt.format(Date(e.lastUpdate)))
        }
        h.info.text = sb.toString()
        h.info.visibility = View.VISIBLE
        // 第三行：包名
        h.pkg.text = e.pkg
        // 图标按需加载：先占位默认图标，滚动到这一行才真正取图标，取到后只刷新这一行
        val ic = e.icon ?: IconLoader.cached(e.pkg)
        if (ic != null) {
            e.icon = ic
            h.icon.setImageDrawable(ic)
        } else {
            h.icon.setImageDrawable(defIcon)
            IconLoader.load(
                h.itemView.context.applicationContext, e.pkg, e.cpId, e.lastUpdate
            ) { d ->
                e.icon = d
                notifyIconChanged(e.pkg)
            }
        }
        h.box.visibility = if (selectionMode) View.VISIBLE else View.GONE
        h.box.setOnCheckedChangeListener(null)
        h.box.isChecked = e.checked
        h.box.setOnCheckedChangeListener { _, isChecked -> e.checked = isChecked }
        h.rootRow.setOnClickListener {
            if (selectionMode) {
                e.checked = !e.checked
                h.box.isChecked = e.checked
            } else onClick(e)
        }
        h.rootRow.setOnLongClickListener {
            onLongClick(e)
            true
        }
    }
}
