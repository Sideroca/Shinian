package com.sideroca.shinian

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 本机运行监测：只在用户手动“录制”时工作，不上传、不联网。
 *
 * 录制内容：
 *  · 触摸/生命周期/画布缩放平移/渲染重建/黑洞快照等事件（trace.txt）
 *  · 8fps 的真实窗口帧（frame_000.jpg…），用 PixelCopy 抓取
 *  · 录制开始/结束时的 View 树快照
 *
 * 输出：cacheDir/diag/<时间戳>/ 下的帧 + trace.txt，打包成 diag-<时间戳>.zip。
 */
object Diagnostics {

    private const val MAX_LINES = 6000
    private val buf = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.CHINA)
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    @Volatile var enabled = false
        private set
    @Volatile var recording = false
        private set
    @Volatile var lastZip: File? = null
    @Volatile var lastFrame: Bitmap? = null
    @Volatile private var lastScaled: Bitmap? = null

    private var sessionDir: File? = null
    private var frameIndex = 0
    private var recordStart = 0L
    private var recordMs = 8000L
    private var frameIntervalMs = 125L
    private var captureBmp: Bitmap? = null
    private var capturing = false
    private var lastCanvasLog = 0L
    private val startTime = System.currentTimeMillis()

    private val captureLoop = object : Runnable {
        override fun run() {
            if (!recording) return
            val act = currentActivity ?: return
            if (!act.hasWindowFocus()) {
                handler.postDelayed(this, frameIntervalMs)
                return
            }
            if (SystemClock.uptimeMillis() - recordStart >= recordMs) {
                stop(act)
                return
            }
            captureFrame(act)
            handler.postDelayed(this, frameIntervalMs)
        }
    }

    @Volatile private var currentActivity: Activity? = null

    /** 录制期间页面切换：把抓帧目标切到当前可见的 Activity */
    fun attach(activity: Activity) {
        if (recording) currentActivity = activity
    }

    fun log(tag: String, msg: String) {
        if (!enabled) return
        val line = fmt.format(java.util.Date()) + "  [" + tag + "] " + msg
        synchronized(buf) {
            buf.addLast(line)
            while (buf.size > MAX_LINES) buf.removeFirst()
        }
    }

    fun event(msg: String) = log("EV", msg)

    /** 画布变化：只在录制时记，60ms 节流，避免刷屏 */
    fun canvas(scale: Float, tx: Float, ty: Float) {
        if (!enabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastCanvasLog < 60) return
        lastCanvasLog = now
        log("CANVAS", "s=" + f(scale) + " tx=" + f(tx) + " ty=" + f(ty))
    }

    fun touch(action: String, x: Float, y: Float, extra: String = "") {
        if (!enabled) return
        log("TOUCH", action + " (" + f(x) + "," + f(y) + ") " + extra)
    }

    fun start(activity: Activity, seconds: Int = 8, fps: Int = 8, delayMs: Long = 900L) {
        if (recording) return
        enabled = true
        recording = true
        currentActivity = activity
        synchronized(buf) { buf.clear() }
        frameIndex = 0
        recordMs = seconds * 1000L
        frameIntervalMs = (1000L / fps.coerceIn(2, 15)).coerceAtLeast(60L)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(java.util.Date())
        sessionDir = File(activity.cacheDir, "diag/" + stamp).apply { mkdirs() }
        lastZip = null
        recordStart = SystemClock.uptimeMillis()
        log("SYS", "record start · " + Logs.header(activity).replace("\n", " · "))
        snapshot(activity.window.decorView, "start")
        handler.postDelayed(captureLoop, delayMs.coerceIn(0L, 3000L))
        Toast.makeText(activity, "开始录制 " + seconds + " 秒：回首页复现，结束后自动保存", Toast.LENGTH_LONG).show()
    }

    fun stop(activity: Activity? = null) {
        if (!recording) return
        recording = false
        handler.removeCallbacks(captureLoop)
        val act = activity ?: currentActivity
        if (act != null) snapshot(act.window.decorView, "stop")
        log("SYS", "record stop · frames=" + frameIndex)
        enabled = false
        val dir = sessionDir
        // 帧写入和打包都排到同一个单线程队列，保证 zip 里不会缺最后几帧
        io.execute {
            val zip = if (dir != null) zipDir(dir) else null
            lastZip = zip
            lastFrame = lastScaled
            lastScaled = null
            if (act != null && zip != null) {
                handler.post {
                    Toast.makeText(act, "诊断包已保存：" + zip.name + "（长按版本号 → 运行监测 → 导出）", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun captureOnce(activity: Activity) {
        enabled = true
        currentActivity = activity
        if (sessionDir == null) {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.CHINA).format(java.util.Date())
            sessionDir = File(activity.cacheDir, "diag/" + stamp).apply { mkdirs() }
        }
        captureFrame(activity)
        log("SYS", "single frame captured")
    }

    fun dump(): String {
        val head = "拾念运行监测 · 开始于 " + fmt.format(java.util.Date(startTime)) + "\n"
        val body = synchronized(buf) { buf.joinToString("\n") }
        return head + body + "\n\n" + latestStats
    }

    @Volatile var latestStats = ""

    fun stats(activity: Activity): String {
        val rows = activity.findViewById<ViewGroup>(R.id.rowsBox)
        val hole = activity.findViewById<HoleView>(R.id.holeView)
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val sb = StringBuilder()
        sb.append("rowsBox children=").append(rows?.childCount ?: -1)
        if (rows != null) {
            sb.append(" scale=").append(f(rows.scaleX))
            sb.append(" tx=").append(f(rows.translationX))
            sb.append(" ty=").append(f(rows.translationY))
        }
        sb.append(" contentChildren=").append(content?.childCount ?: -1)
        if (content != null) {
            var ghosts = 0
            for (i in 0 until content.childCount) {
                if (content.getChildAt(i).tag == "drag_ghost") ghosts++
            }
            sb.append(" ghosts=").append(ghosts)
        }
        if (hole != null) sb.append(" ").append(hole.debugState())
        latestStats = sb.toString()
        return latestStats
    }

    fun snapshot(root: View, label: String) {
        if (!enabled) return
        val sb = StringBuilder()
        try {
            dumpView(root, 0, sb, 0)
        } catch (t: Throwable) {
            sb.append("snapshot failed: ").append(t.message)
        }
        log("TREE", label + "\n" + sb.toString())
    }

    private fun dumpView(v: View, depth: Int, sb: StringBuilder, counter: Int): Int {
        var n = counter
        if (n > 260 || depth > 14) return n
        n++
        for (i in 0 until depth) sb.append("  ")
        val id = try {
            if (v.id != View.NO_ID) v.resources.getResourceEntryName(v.id) else "-"
        } catch (t: Throwable) {
            "-"
        }
        sb.append(id).append(" ").append(v.javaClass.simpleName)
        sb.append(" vis=").append(v.visibility)
        sb.append(" a=").append(f(v.alpha))
        sb.append(" xy=").append(f(v.x)).append(",").append(f(v.y))
        sb.append(" wh=").append(v.width).append("x").append(v.height)
        sb.append(" sc=").append(f(v.scaleX)).append("x").append(f(v.scaleY))
        sb.append(" z=").append(f(v.translationZ))
        if (v.tag != null) sb.append(" tag=").append(v.tag)
        sb.append("\n")
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                n = dumpView(v.getChildAt(i), depth + 1, sb, n)
            }
        }
        return n
    }

    private fun captureFrame(activity: Activity) {
        if (capturing) return
        val decor = activity.window.decorView
        val vw = decor.width
        val vh = decor.height
        if (vw <= 2 || vh <= 2) return
        val bmp = captureBmp?.takeIf { it.width == vw && it.height == vh && !it.isRecycled }
            ?: Bitmap.createBitmap(vw, vh, Bitmap.Config.ARGB_8888).also { captureBmp = it }
        capturing = true
        try {
            PixelCopy.request(activity.window, bmp, { result ->
                try {
                    if (result == PixelCopy.SUCCESS) {
                        if (recording) saveFrame(bmp)
                    } else {
                        // 某些 ROM/分屏会拒绝 PixelCopy：退回 View.draw，至少留下逻辑画面
                        try {
                            decor.draw(Canvas(bmp))
                            if (recording) saveFrame(bmp)
                        } catch (t: Throwable) {
                            log("ERR", "capture result=" + result + " fallback=" + t.message)
                        }
                    }
                } catch (t: Throwable) {
                    log("ERR", "save frame: " + t.message)
                } finally {
                    capturing = false
                }
            }, handler)
        } catch (t: Throwable) {
            capturing = false
            // 部分 ROM（尤其软件渲染/分屏）不支持 PixelCopy：退回 View.draw
            try {
                decor.draw(Canvas(bmp))
                saveFrame(bmp)
            } catch (t2: Throwable) {
                log("ERR", "capture fallback: " + t2.message)
            }
        }
    }

    private fun saveFrame(full: Bitmap) {
        val dir = sessionDir ?: return
        val maxW = 720
        val w = if (full.width > maxW) maxW else full.width
        val h = (full.height.toFloat() * w / full.width).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(full, w, h, true)
        val idx = frameIndex++
        io.execute {
            try {
                val f = File(dir, "frame_" + idx.toString().padStart(3, '0') + ".jpg")
                FileOutputStream(f).use { scaled.compress(Bitmap.CompressFormat.JPEG, 68, it) }
                synchronized(buf) {
                    if (buf.size < MAX_LINES) {
                        buf.addLast(fmt.format(java.util.Date()) + "  [FRAME] " + f.name + " " + f.length() + "B")
                    }
                }
                val old = lastScaled
                lastScaled = scaled
                // 只保留最近一帧；DiagnosticsActivity 已关闭，旧帧可以安全回收
                old?.recycle()
            } catch (t: Throwable) {
                log("ERR", "write frame: " + t.message)
                scaled.recycle()
            }
        }
    }

    private fun zipDir(dir: File): File? {
        return try {
            val trace = File(dir, "trace.txt")
            trace.writeText(dump())
            val zip = File(dir.parentFile, dir.name + ".zip")
            ZipOutputStream(FileOutputStream(zip).buffered()).use { zos ->
                dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile) {
                        zos.putNextEntry(ZipEntry(f.name))
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
            zip
        } catch (t: Throwable) {
            Logs.e("Diagnostics", t, "打包诊断失败")
            null
        }
    }

    fun latestZipFile(context: Context): File? {
        lastZip?.takeIf { it.exists() }?.let { return it }
        val root = File(context.cacheDir, "diag")
        return root.listFiles()?.filter { it.isFile && it.name.endsWith(".zip") }
            ?.maxByOrNull { it.lastModified() }
    }

    fun shareLast(context: Context) {
        val z = latestZipFile(context)
        if (z == null) {
            Toast.makeText(context, "还没有诊断包，先录一段", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(context, "com.sideroca.shinian.files", z)
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(i, "导出诊断包"))
        } catch (t: Throwable) {
            Toast.makeText(context, "导出失败：" + t.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun f(v: Float): String = String.format(Locale.CHINA, "%.1f", v)
}
