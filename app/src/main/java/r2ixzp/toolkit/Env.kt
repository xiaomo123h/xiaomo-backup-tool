package r2ixzp.toolkit

import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

object Env {
    const val BIN_DIR = "/data/local/tmp/mxtoolkit"
    const val RC = "$BIN_DIR/rc.sh"
    private const val ENV_VERSION = "11"

    /** 环境是否就绪：进程内只读一次 .ver，避免每次进页面都开一次 root shell */
    @Volatile
    private var readyCache: Boolean? = null

    private fun abi(): String {
        val abis = Build.SUPPORTED_ABIS
        return when {
            abis.contains("arm64-v8a") -> "arm64-v8a"
            abis.contains("armeabi-v7a") -> "armeabi-v7a"
            abis.contains("x86_64") -> "x86_64"
            else -> "x86"
        }
    }

    fun isReady(): Boolean {
        if (!Root.isRoot) return false
        readyCache?.let { return it }
        val v = Root.suString("cat $BIN_DIR/.ver 2>/dev/null").trim()
        val ok = v == ENV_VERSION
        readyCache = ok
        return ok
    }

    /** 解压二进制到应用目录，再用 root 部署到 /data/local/tmp */
    fun install(ctx: Context): Boolean {
        readyCache = null
        try {
            val dir = File(ctx.filesDir, "bin").apply { mkdirs() }
            val zipName = "${abi()}.zip"
            val zipFile = File(dir, zipName)
            ctx.assets.open("bin/$zipName").use { input ->
                FileOutputStream(zipFile).use { it.write(input.readBytes()) }
            }
            ZipFile(zipFile).use { zip ->
                for (e in zip.entries()) {
                    val out = File(dir, e.name)
                    zip.getInputStream(e).use { input ->
                        FileOutputStream(out).use { it.write(input.readBytes()) }
                    }
                }
            }
            zipFile.delete()
            val rc = File(dir, "rc.sh")
            ctx.assets.open("root_shrc.sh").use { input ->
                rc.writeBytes(input.readBytes())
            }

            val local = dir.absolutePath
            Root.su(
                "mkdir -p $BIN_DIR",
                "cp -f $local/busybox $local/zstd $local/toolkit $local/rc.sh $BIN_DIR/",
                "chmod 777 $BIN_DIR/busybox $BIN_DIR/zstd $BIN_DIR/toolkit",
                "chmod 644 $BIN_DIR/rc.sh"
            )
            val test = Root.suString("$BIN_DIR/zstd --version 2>&1")
            val ok = test.contains("Zstandard", ignoreCase = true)
            if (!ok) Logger.log("Env.install", "selftest failed: $test")
            if (ok) Root.su("echo $ENV_VERSION > $BIN_DIR/.ver")
            readyCache = ok
            return ok
        } catch (e: Throwable) {
            Logger.log("Env.install", e)
            return false
        }
    }
}
