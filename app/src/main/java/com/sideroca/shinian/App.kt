package com.sideroca.shinian

import android.app.Application
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 黑匣子：任何崩溃都把堆栈存下来，下次打开 App 时展示（方便截图反馈）
 * 同时写进 [Logs] 的运行日志 —— 崩溃前那几十条日志往往比堆栈更能说明发生了什么。
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        AiApiServer.start(this)
        // 自定义模式（狙击镜）的跨页面入口球 + 自动还原 + 返回键拦截
        UiEditHost.install(this)
        // ★ 在 Repo.init 打开数据库之前，先把旧库原样复制一份（升级迁移的最后保险）
        Backup.snapshotDbBeforeOpen(this)
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                Logs.e("CRASH", e, "线程 " + t.name)
                Logs.saveCrash(this, "—— 上次崩溃 ——")

                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA)
                    .format(java.util.Date())
                val full = "拾念崩溃日志\n版本：" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n时间：" + stamp + "\n线程：" + t.name + "\n\n" + sw.toString()
                getSharedPreferences("crash", MODE_PRIVATE).edit().putString("last", full).commit()
            } catch (ignored: Exception) {
            }
            old?.uncaughtException(t, e)
        }
    }
}
