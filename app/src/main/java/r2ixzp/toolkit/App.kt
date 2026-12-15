package r2ixzp.toolkit

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager

class App : Application() {
    companion object {
        lateinit var instance: App
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        // 捕获未处理异常并写入错误日志（原版 v1.0.1 的能力，重建时丢失），便于定位闪退
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Logger.log("崩溃:${t.name}", e)
            prevHandler?.uncaughtException(t, e)
        }

        // 打开应用期间保持屏幕常亮，避免自动熄屏中断传输；
        // 安卓9(含各类安卓9虚拟机)的 GPU 绘制经常出现文字重叠、滑动残影、背景变黑，
        // 整窗改用软件绘制可彻底规避
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                activity.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                    activity.window?.decorView?.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                }
            }
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
