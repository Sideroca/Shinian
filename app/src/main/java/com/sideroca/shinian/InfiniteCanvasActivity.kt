package com.sideroca.shinian

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * 无限画布 MVP（实验入口：Look 外观页 →「🧪 无限画布 · Flow 块实验」）。
 *
 * 读取 Repo 中未删除笔记（默认全部；可传 pageId 过滤），每篇 = 一个 Flow 块。
 * 块坐标独立持久化在 prefs `infinite_canvas` / `placements_json`，不碰 note 的 hx/hy/fx/fy。
 * 点/双击块 → FlowEditActivity；返回后 onResume 自动刷新内容与排版。
 */
class InfiniteCanvasActivity : AppCompatActivity() {

    private lateinit var canvas: InfiniteCanvasView
    private var scaleLabel: TextView? = null
    private var firstLoad = true
    private var pageIdFilter = -1L
    private var lastOpenAt = 0L

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        try {
            Repo.init(this)
        } catch (t: Throwable) {
            Logs.e("InfiniteCanvasActivity", t, "初始化 Repo 失败，画布将以空列表打开")
        }
        pageIdFilter = intent.getLongExtra("pageId", -1L)

        val bg = try { Settings.paperColor("page") } catch (_: Throwable) { 0xFFF6F2E8.toInt() }
        val ink = themeColor(R.attr.cInk, 0xFF2B2B2B.toInt())
        val sub = themeColor(R.attr.cSub, 0xFF8A8A8A.toInt())
        val line = themeColor(R.attr.cLine, 0x22000000)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        // 顶部简单栏：返回 / 标题 / 缩放百分比 / Fit 全部 / 重置 100%
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            setBackgroundColor(bg)
        }
        val back = TextView(this).apply {
            text = "‹ 返回"
            textSize = 14f
            setTextColor(ink)
            setPadding(dp(4f), dp(8f), dp(12f), dp(8f))
            isClickable = true
            setOnClickListener { finish() }
        }
        bar.addView(back)

        val title = TextView(this).apply {
            text = "无限画布"
            textSize = 15f
            setTextColor(ink)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(8f), dp(8f), dp(8f))
        }
        bar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val scale = TextView(this).apply {
            text = "100%"
            textSize = 12f
            setTextColor(sub)
            gravity = Gravity.CENTER
            setPadding(dp(6f), dp(8f), dp(10f), dp(8f))
        }
        scaleLabel = scale
        bar.addView(scale)

        val fit = barButton("Fit 全部", R.attr.cAccent) { canvas.fitAll() }
        bar.addView(fit)
        val reset = barButton("100%", R.attr.cInk) { canvas.resetZoom100() }
        bar.addView(reset)

        root.addView(bar)
        root.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))

        canvas = InfiniteCanvasView(this).apply {
            onBlockTap = { b -> openEditor(b) }
            onBlockDoubleTap = { b -> openEditor(b) }
            onViewportChanged = { vp ->
                scaleLabel?.text = (vp.scale * 100f).roundToInt().toString() + "%"
            }
        }
        root.addView(
            canvas,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)
        try { Settings.applyStatusBar(this, "page") } catch (_: Throwable) {}
    }

    override fun onResume() {
        super.onResume()
        reloadNotes()
    }

    private fun reloadNotes() {
        val notes = try {
            Repo.allNotes().filter { it.deletedAt == 0L && (pageIdFilter < 0L || it.pageId == pageIdFilter) }
        } catch (t: Throwable) {
            Logs.e("InfiniteCanvasActivity", t, "读取笔记失败")
            emptyList()
        }
        val hadBlocks = canvas.blockCount() > 0
        canvas.setNotes(notes)
        if (firstLoad) {
            firstLoad = false
            canvas.fitAll()
        } else if (!hadBlocks && notes.isNotEmpty()) {
            canvas.fitAll()
        }
        scaleLabel?.text = (canvas.viewport.scale * 100f).roundToInt().toString() + "%"
    }

    private fun openEditor(b: FlowBlockModel) {
        if (b.noteId <= 0L) return
        val now = System.currentTimeMillis()
        if (now - lastOpenAt < 500L) return
        lastOpenAt = now
        startActivity(Intent(this, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", b.noteId))
    }

    private fun themeColor(attr: Int, fallback: Int): Int {
        return try {
            val tv = android.util.TypedValue()
            if (theme.resolveAttribute(attr, tv, true)) {
                if (tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
                    return tv.data
                }
                if (tv.resourceId != 0) return ContextCompat.getColor(this, tv.resourceId)
            }
            fallback
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun barButton(label: String, colorAttr: Int, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Themes.color(this@InfiniteCanvasActivity, colorAttr))
            setPadding(dp(9f), dp(7f), dp(9f), dp(7f))
            background = ContextCompat.getDrawable(this@InfiniteCanvasActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { action() }
        }
}
