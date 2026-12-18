package r2ixzp.toolkit

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val DEFAULT_BACKUP_HOME = "/sdcard/备份工具箱"

    private val sp: SharedPreferences by lazy {
        App.instance.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    /** 备份目录：去掉多余/尾部斜杠，空值与根目录回退默认值，避免备份散落到 / 或写成 "//" */
    private fun normalizeHome(raw: String?): String {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty() || !s.startsWith("/")) return DEFAULT_BACKUP_HOME
        s = s.replace(Regex("/{2,}"), "/").trimEnd('/')
        if (s.isEmpty()) return DEFAULT_BACKUP_HOME
        return s
    }

    var backupHome: String
        get() = normalizeHome(sp.getString("backup_home", DEFAULT_BACKUP_HOME))
        set(v) = sp.edit().putString("backup_home", normalizeHome(v)).apply()

    var backupExt: String
        get() = sp.getString("backup_ext", ".tar.zst") ?: ".tar.zst"
        set(v) = sp.edit().putString("backup_ext", v).apply()

    /** 读取整数配置：旧版本或异常写入可能把值存成字符串，这里做类型容错，避免 getInt 强转崩溃 */
    private fun getIntSafe(key: String, def: Int): Int {
        val v = sp.all[key] ?: return def
        return when (v) {
            is Int -> v
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: def
            else -> def
        }
    }

    var compressLevel: Int
        get() = getIntSafe("compress_level", 3)
        set(v) = sp.edit().putInt("compress_level", v.coerceIn(1, 19)).apply()

    var backupSelf: Boolean
        get() = sp.getBoolean("backup_self", false)
        set(v) = sp.edit().putBoolean("backup_self", v).apply()

    var displayTime: Boolean
        get() = sp.getBoolean("display_time", true)
        set(v) = sp.edit().putBoolean("display_time", v).apply()

    var displaySystemApp: Boolean
        get() = sp.getBoolean("display_system_app", false)
        set(v) = sp.edit().putBoolean("display_system_app", v).apply()

    var reverseOrder: Boolean
        get() = sp.getBoolean("reverse_order", false)
        set(v) = sp.edit().putBoolean("reverse_order", v).apply()

    var sortBy: Int
        get() = getIntSafe("sort", 0)
        set(v) = sp.edit().putInt("sort", v).apply()

    var compatibilityMode: Boolean
        get() = sp.getBoolean("compatibility_mode", false)
        set(v) = sp.edit().putBoolean("compatibility_mode", v).apply()

    var introShown: Boolean
        get() = sp.getBoolean("show_app_description", false)
        set(v) = sp.edit().putBoolean("show_app_description", v).apply()

    var tutorialShown: Boolean
        get() = sp.getBoolean("tutorial_shown", false)
        set(v) = sp.edit().putBoolean("tutorial_shown", v).apply()

    /** 权限中心是否已处理过（授权完成或用户主动跳过） */
    var permissionCenterDone: Boolean
        get() = sp.getBoolean("permission_center_done", false)
        set(v) = sp.edit().putBoolean("permission_center_done", v).apply()
}
