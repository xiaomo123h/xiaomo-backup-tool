package r2ixzp.toolkit.ui

import android.content.Context
import r2ixzp.toolkit.LanTransfer
import r2ixzp.toolkit.Logger
import java.io.File

/**
 * 局域网接收任务：逐个下载选中的分区并写入本机备份目录，
 * 全程可取消；下载进度以「已完成字节 / 总字节」回调给界面。
 * 从 TransferActivity 拆出，界面只负责展示。
 */
class LanReceiver(
    private val ctx: Context,
    private val base: String,
    private val files: List<LanTransfer.RemoteFile>,
    private val shouldCancel: () -> Boolean,
    private val onProgress: (LanTransfer.RemoteFile, Long, Long) -> Unit,
    private val onSaved: (LanTransfer.RemoteFile, Long) -> Unit,
    private val onFailed: (LanTransfer.RemoteFile, String?) -> Unit
) {
    /** 返回成功保存的分区数 */
    fun run(): Int {
        val total = files.sumOf { it.size }
        var received = 0L
        var okCount = 0
        for (f in files) {
            if (shouldCancel()) break
            val tmp = File(ctx.cacheDir, "lan/${f.pkg}/${f.name}")
            val offset = received
            val got = try {
                LanTransfer.download(
                    base, f, tmp,
                    onProgress = { done -> onProgress(f, offset + done, total) },
                    shouldCancel = shouldCancel
                )
            } catch (t: Throwable) {
                Logger.log("LanReceiver.download", t)
                onFailed(f, t.message)
                0L
            }
            if (shouldCancel()) {
                tmp.delete()
                break
            }
            if (got > 0L && LanTransfer.saveToBackup(tmp, f.pkg, f.name)) {
                okCount++
                received = offset + f.size
                onSaved(f, got)
            } else if (got > 0L) {
                onFailed(f, "保存失败")
            }
            tmp.delete()
        }
        return okCount
    }
}