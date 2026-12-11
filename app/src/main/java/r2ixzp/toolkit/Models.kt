package r2ixzp.toolkit

import android.content.pm.PackageInfo
import android.graphics.drawable.Drawable
import android.os.Build

/** versionCode 兼容取值：longVersionCode 需要 API 28，Android 7.0~9 用旧的 int 字段 */
val PackageInfo.versionCodeCompat: Long
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode
    else versionCode.toLong()

@Suppress("DEPRECATION")
data class AppEntry(
    val pkg: String,
    var label: String = "",
    var versionName: String = "",
    var versionCode: Long = 0,
    var isSystem: Boolean = false,
    var isFrozen: Boolean = false,
    var installed: Boolean = true,
    var firstInstall: Long = 0,
    var lastUpdate: Long = 0,
    var backupCount: Int = 0,
    /** 最近一次备份的 cpId，用于已卸载应用从备份包提取图标 */
    var cpId: String = "",
    var icon: Drawable? = null,
    var checked: Boolean = false,
    /** 当前系统里有该应用的 SSAID 记录 */
    var hasSsaid: Boolean = false
) {
    val displayLabel: String get() = label.ifEmpty { pkg }
}

data class BackupEntry(
    val pkg: String,
    var name: String = "",
    var note: String = "",
    var versionName: String = "",
    var versionCode: Int = 0,
    var backupTime: Long = 0,
    val cpIds: MutableList<String> = mutableListOf(),
    /** 每次备份实际存在的分区：cpId -> {apk,user,data,media} */
    val cpParts: MutableMap<String, MutableSet<String>> = mutableMapOf(),
    /** 每次备份独立的自定义名称：cpId -> 备注 */
    val cpNotes: MutableMap<String, String> = mutableMapOf(),
    /** 每次备份记录的 SSAID：cpId -> 值 */
    val cpSsaid: MutableMap<String, String> = mutableMapOf()
) {
    fun cpNote(cpId: String): String = cpNotes[cpId].orEmpty()
    fun cpSsaidValue(cpId: String): String = cpSsaid[cpId].orEmpty()
    val displayName: String get() = name.ifEmpty { pkg }
    val latestCpId: String get() = cpIds.maxOrNull() ?: ""
}
