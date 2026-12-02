package r2ixzp.toolkit

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.Collections
import java.util.concurrent.Executors

/**
 * 应用图标按需加载：只有真正绑定到界面的行才去取图标，
 * 取到的图标进内存 LRU，滚动回来不再重复加载（也不再一次性给上千个应用预取）。
 */
object IconLoader {
    private val mem = object : LruCache<String, Drawable>(128) {
        override fun sizeOf(key: String, value: Drawable): Int = 1
    }
    private val pool = Executors.newFixedThreadPool(2)
    private val pending: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val main = Handler(Looper.getMainLooper())

    fun cached(pkg: String): Drawable? = mem.get(pkg)

    /**
     * 后台取图标：内存缓存 → 系统图标 → 本地图标缓存 → 从备份包提取（慢，仅限已卸载应用）。
     * 回调在主线程执行；[stamp] 用于判断本地图标缓存是否还新鲜。
     */
    fun load(ctx: Context, pkg: String, cpId: String, stamp: Long, onLoaded: (Drawable) -> Unit) {
        cached(pkg)?.let {
            onLoaded(it)
            return
        }
        if (!pending.add(pkg)) return
        pool.execute {
            var icon: Drawable? = null
            try {
                icon = BackupManager.icon(ctx, pkg) ?: BackupManager.loadIconCache(ctx, pkg)
                if (icon == null && cpId.isNotEmpty()) {
                    icon = BackupManager.iconFromBackup(ctx, pkg, cpId)
                }
                if (icon != null) {
                    // 有备份的应用缓存图标，卸载后仍能显示
                    BackupManager.saveIconCache(ctx, pkg, icon, stamp)
                    mem.put(pkg, icon)
                }
            } catch (t: Throwable) {
                Logger.log("IconLoader:$pkg", t)
            } finally {
                pending.remove(pkg)
            }
            val d = icon ?: return@execute
            main.post { onLoaded(d) }
        }
    }
}