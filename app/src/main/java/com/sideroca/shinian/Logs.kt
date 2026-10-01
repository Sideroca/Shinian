package com.sideroca.shinian

import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 极简运行日志。
 *
 * 目的只有一个：**出问题时，把现场原样复制出来**。
 * 这是个私人自用工具，不需要上报、不需要崩溃平台 —— 只需要一个「能复制的窗口」。
 *
 * 用法约定：
 *  · 新代码里凡是 `catch (e: Exception) {}` 这种"静默吞掉"的地方，**都改成先 `Logs.e(...)` 再吞**。
 *    （静默吞异常是"越修越烂"的头号帮凶：出了问题你连它在哪都不知道。）
 *  · 这个类是进程级单例，切页面不丢；进程被杀才丢 —— 所以崩溃时 [App] 会把缓冲写进 SharedPreferences。
 */
object Logs {

    private const val MAX = 600                       // 环形上限，防止长跑吃内存

    private val buf = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.CHINA)

    @Volatile
    private var crashDump: String? = null             // 上次崩溃的完整现场（含堆栈）

    fun e(tag: String, t: Throwable?, msg: String = "") {
        add("[E] $tag · $msg")
        if (t != null) {
            try {
                val sw = StringWriter()
                t.printStackTrace(PrintWriter(sw))
                sw.toString().trim().split("\n").take(40).forEach { add("      " + it.trim()) }
            } catch (ignored: Throwable) {
            }
        }
    }

    fun w(tag: String, msg: String) = add("[W] $tag · $msg")
    fun i(tag: String, msg: String) = add("[I] $tag · $msg")

    private fun add(line: String) {
        synchronized(buf) {
            buf.addLast(fmt.format(Date()) + "  " + line)
            while (buf.size > MAX) buf.removeFirst()
        }
    }

    /** 当前缓冲；倒序（最新在最上面）更符合排错习惯 */
    fun dumpNewestFirst(): String {
        val all = synchronized(buf) { buf.toList() }
        return if (all.isEmpty()) "（还没有日志）" else all.asReversed().joinToString("\n")
    }

    fun count(): Int = synchronized(buf) { buf.size }

    fun clear() = synchronized(buf) { buf.clear() }

    /** 崩溃时由 [App] 调用：把当前缓冲留一份，供下次打开时查看 */
    fun saveCrash(ctx: android.content.Context, where: String) {
        try {
            ctx.getSharedPreferences("crash", android.content.Context.MODE_PRIVATE)
                .edit().putString("lastLog", where + "\n\n" + dumpNewestFirst()).commit()
        } catch (ignored: Throwable) {
        }
    }

    fun loadCrash(ctx: android.content.Context): String? =
        try {
            ctx.getSharedPreferences("crash", android.content.Context.MODE_PRIVATE)
                .getString("lastLog", null)
        } catch (e: Exception) {
            null
        }

    /** 一段环境头，粘给别人时省得再问"你什么版本什么机器" */
    @Suppress("DEPRECATION")
    fun header(ctx: android.content.Context): String {
        val pm = ctx.packageManager
        var vn = "?"
        var vc = -1L
        try {
            val info = pm.getPackageInfo(ctx.packageName, 0)
            vn = info.versionName ?: "?"
            // ⚠️ longVersionCode 是 API 28+，而 minSdk 是 26 ——
            //   老机器上直接调会抛 NoSuchMethodError，那是 Error 不是 Exception，catch(Exception) 抓不住。
            vc = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode
            else info.versionCode.toLong()
        } catch (t: Throwable) {
            // 故意抓 Throwable：这里要的是"环境头永远能打出来"，不能因为取版本号失败就没日志
        }
        val dm = ctx.resources.displayMetrics
        return "拾念 v$vn ($vc) · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n" +
            "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · ${dm.widthPixels}x${dm.heightPixels} @${dm.density}\n" +
            "日志 ${count()} 条 · 生成于 " + fmt.format(Date())
    }
}
