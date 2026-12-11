package r2ixzp.toolkit

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import com.topjohnwu.superuser.Shell

class App : Application() {
    companion object {
        lateinit var instance: App
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Shell.enableVerboseLogging = false
        Shell.setDefaultBuilder(
            Shell.Builder.create()
                .setFlags(Shell.FLAG_MOUNT_MASTER)
                .setTimeout(20)
        )

        // 捕获未处理异常并写入错误日志（原版 v1.0.1 的能力，重建时丢失），便于定位闪退
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Logger.log("崩溃:${t.name}", e)
            prevHandler?.uncaughtException(t, e)
        }

        // 打开应用期间保持屏幕常亮，避免自动熄屏中断传输
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                activity.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                // Android 7.x 上部分老机型和虚拟机的 GPU 合成会花屏（列表区出现噪点、同一界面重影），
                // 这些版本整机改用软件绘制，画面正常，老设备性能也够用
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    activity.window?.decorView?.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
