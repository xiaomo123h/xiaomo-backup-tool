package r2ixzp.toolkit

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Logger {
    private const val MAX_SIZE = 512L * 1024
    private val logFile: File by lazy { File(App.instance.filesDir, "error.log") }
    private val fmt = SimpleDateFormat("yy-MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun log(tag: String, msg: String) {
        try {
            // 超过 512KB 轮转为 error.log.old，避免日志无限增长占满应用目录
            if (logFile.length() > MAX_SIZE) {
                val old = File(logFile.parentFile, "error.log.old")
                old.delete()
                logFile.renameTo(old)
            }
            logFile.appendText("[${fmt.format(Date())}] $tag: $msg\n")
        } catch (_: Throwable) {
        }
    }

    fun log(tag: String, e: Throwable) {
        log(tag, e.stackTraceToString().take(4000))
    }

    fun read(): String = try {
        if (logFile.exists()) logFile.readText() else ""
    } catch (_: Throwable) {
        ""
    }

    fun clear() {
        try {
            logFile.delete()
        } catch (_: Throwable) {
        }
    }
}
