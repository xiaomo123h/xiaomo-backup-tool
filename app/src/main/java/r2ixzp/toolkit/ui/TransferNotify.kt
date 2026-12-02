package r2ixzp.toolkit.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import r2ixzp.toolkit.Logger

/** 局域网互传的进度通知（300ms 节流），从 TransferActivity 拆出 */
object TransferNotify {
    private const val CHANNEL = "transfer_progress"
    private const val NOTIF_ID = 1001
    private var lastAt = 0L

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL, "传输进度", NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "局域网互传时在通知栏显示接收进度"
                        setShowBadge(false)
                    }
                )
            }
        }
    }

    /** 更新通知栏进度（需在 UI 线程调用） */
    fun update(ctx: Context, text: String, pct: Int, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastAt < 300) return
        lastAt = now
        ensureChannel(ctx)
        val pi = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, TransferActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在接收备份")
            .setContentText(text)
            .setProgress(100, pct, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n)
        } catch (t: Throwable) {
            Logger.log("TransferNotify.update", t)
        }
    }

    fun dismiss(ctx: Context) {
        lastAt = 0
        try {
            NotificationManagerCompat.from(ctx).cancel(NOTIF_ID)
        } catch (_: Throwable) {
        }
    }
}