package com.sideroca.shinian

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.sideroca.shinian.editor.audio.AmbientAudioController
import java.io.PrintWriter
import java.io.StringWriter

/**
 * 黑匣子：任何崩溃都把堆栈存下来，下次打开 App 时展示（方便截图反馈）
 * 同时写进 [Logs] 的运行日志 —— 崩溃前那几十条日志往往比堆栈更能说明发生了什么。
 */
class App : Application() {

    companion object {
        /** 供进程级播放器启动后台音频服务使用（Application.onCreate 最早设置） */
        @Volatile
        var appContext: android.content.Context? = null
    }

    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        Settings.init(this)
        AiApiServer.start(this)
        // 全局点击音播放器：建池并预加载内置默认短音（无自定义音时也保证有点击声）。
        // Robolectric 全量测试里 Application 反复重建，提前在 onCreate 建 SoundPool 会触发
        // ShadowPlayerBase 代理类初始化失败并污染后续点击音测试；测试由用例自己显式 warmUp。
        val isUnitTest = try { Class.forName("org.robolectric.RobolectricTestRunner"); true } catch (_: Throwable) { false }
        if (!isUnitTest) {
            try { com.sideroca.shinian.ui.UiClickSound.warmUp(this) } catch (_: Throwable) {}
        }
        // 自定义模式（狙击镜）的跨页面入口球 + 自动还原 + 返回键拦截
        UiEditHost.install(this)
        // 氛围音乐全局前后台：App 切到别的软件暂停并保留进度，回来继续播放
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { AmbientAudioController.onActivityStarted() }
            override fun onActivityStopped(activity: Activity) { AmbientAudioController.onActivityStopped() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                try { com.sideroca.shinian.ui.ClickSoundRuntime.installActivity(activity) } catch (_: Throwable) {}
            }
            override fun onActivityResumed(activity: Activity) {
                try { com.sideroca.shinian.ui.ClickSoundRuntime.installActivity(activity) } catch (_: Throwable) {}
                try { SettingsSearchUi.highlightFromIntent(activity) } catch (_: Throwable) {}
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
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
