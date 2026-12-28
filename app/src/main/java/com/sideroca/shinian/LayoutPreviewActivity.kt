package com.sideroca.shinian

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * 版式预览 —— 架构总纲「阶段 3」。
 *
 * 目的**不是**给用户用的功能，而是**验证整条链路**：
 *   内容层(②) → 几何层(③) → 排版层(④) → 渲染层(⑤)
 *
 * 它读真笔记（读不改）；只在按「存进笔记」时才写**一个键**（`layout`）。
 * 因为编辑器保存已会「透传」未知字段，所以这个键不会被抹掉。
 *
 * 入口：首页长按「整理」/ 编辑器里长按「外观」。
 */
class LayoutPreviewActivity : AppCompatActivity() {

    private lateinit var view: LayoutView
    private lateinit var tip: TextView

    private var note: Doc.Note? = null
    private var noteId = -1L
    private var isReal = false
    private var ids: List<Long> = emptyList()
    private var idx = 0

    private val surfaces = arrayOf(
        Geo.Surface.FLAT, Geo.Surface.CYLINDER, Geo.Surface.PRISM3, Geo.Surface.SPHERE
    )

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Repo.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Settings.paperColor("note"))
        }

        // ① 曲面切换（"平面只是众多映射里的默认那一种"）
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10f), dp(10f), dp(10f), dp(4f))
        }
        surfaces.forEach { s -> row1.addView(chip(s.label) { setSurface(s) }, weight()) }
        root.addView(row1)

        // ② 字号 / 曲率 / 网格
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10f), dp(2f), dp(10f), dp(4f))
        }
        row2.addView(chip("字号−") { bumpFont(-2f) }, weight())
        row2.addView(chip("字号＋") { bumpFont(+2f) }, weight())
        row2.addView(chip("曲率−") { bumpCurl(-0.15f) }, weight())
        row2.addView(chip("曲率＋") { bumpCurl(+0.15f) }, weight())
        row2.addView(chip("网格") { view.showGuides = !view.showGuides }, weight())
        root.addView(row2)

        // ③ 存储 / 换篇
        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(10f), dp(2f), dp(10f), dp(6f))
        }
        row3.addView(chip("存进笔记") { save() }, weight())
        row3.addView(chip("换一篇") { nextNote() }, weight())
        row3.addView(chip("新编辑器") {
            if (noteId > 0L) {
                startActivity(android.content.Intent(this@LayoutPreviewActivity, com.sideroca.shinian.editor.FinalEditActivity::class.java).putExtra("id", noteId))
            } else toast("先在首页选一篇真实笔记")
        }, weight())
        root.addView(row3)

        tip = TextView(this).apply {
            textSize = 10.5f
            setTextColor(Themes.color(this@LayoutPreviewActivity, R.attr.cSub))
            gravity = Gravity.CENTER
            setPadding(dp(8f), 0, dp(8f), dp(6f))
        }
        root.addView(tip)

        view = LayoutView(this)
        root.addView(
            view,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)

        // 载入：给了 id 就读那篇；否则读「最近更新的一篇真笔记」；都没有才用内置示例
        val id = intent.getLongExtra("id", -1L)
        // 只认「未删除」的笔记；含回收站里的会让「换一篇」轮到不该看的
        ids = Repo.allNotes()
            .filter { it.deletedAt == 0L }
            .sortedByDescending { it.updatedAt }
            .map { it.id }
        if (id > 0L) {
            // 给进来的这篇可能不在列表里（比如已被删）→ indexOf 得 -1，下一次「换一篇」正好回到第 0 篇
            idx = ids.indexOf(id)
            loadId(id)
        } else if (ids.isNotEmpty()) {
            idx = 0
            loadId(ids[0])
        } else {
            setNote(demo(), false)
        }
    }

    // ───────────────────────── 载入 ─────────────────────────

    private fun loadId(id: Long) {
        val row = Repo.byId(id)
        // 判据用 content 本身，而不是解出来的 text：
        // 否则「正文里只有图」或「内容合法但正文为空」的真实笔记会被误判成示例
        if (row != null && row.content.isNotEmpty()) {
            noteId = id
            setNote(Doc.decode(row.content), true)
        } else {
            noteId = -1L
            setNote(demo(), false)
        }
    }

    private fun setNote(n: Doc.Note, real: Boolean) {
        note = n
        isReal = real
        view.note = n
        view.surface = n.layout.surface      // 版式从笔记里读出来
        view.curl = n.layout.curl
        tip.text = if (real) "真实笔记 · " + shortId(noteId) + " · 曲面 " + n.layout.surface.label
        else "内置示例（没有可用的笔记）"
    }

    private fun shortId(id: Long) = "id=" + id

    private fun nextNote() {
        if (ids.isEmpty()) {
            toast("没有其它笔记")
            return
        }
        idx = (idx + 1) % ids.size
        loadId(ids[idx])
        toast("第 " + (idx + 1) + " / " + ids.size + " 篇")
    }

    // ───────────────────────── 改动 ─────────────────────────

    private fun setSurface(s: Geo.Surface) {
        view.surface = s
        note?.layout?.surface = s           // 同步进模型（存的时候才写得出）
        tip.text = "曲面：" + s.label
    }

    private fun bumpFont(delta: Float) {
        view.fontPx = (view.fontPx + delta).coerceIn(22f, 84f)
    }

    private fun bumpCurl(delta: Float) {
        val v = (view.curl + delta).coerceIn(0.15f, 1.2f)
        view.curl = v
        note?.layout?.curl = v
    }

    // ───────────────────────── 保存（本批唯一的写路径）─────────────────────────

    private fun save() {
        val n = note ?: return
        if (!isReal || noteId <= 0L) {
            toast("示例内容不可保存")
            return
        }
        val row = Repo.byId(noteId) ?: return
        // ★ 只写 layout 这一个键；t/s 与其它字段原样保留
        Repo.update(
            row.copy(
                content = Doc.writeLayout(row.content, n.layout),
                updatedAt = System.currentTimeMillis()
            )
        )
        toast("已把版式存进这篇笔记")
        Logs.i("Layout", "写入 layout · note=" + noteId + " · " + n.layout.surface.label + " curl=" + n.layout.curl)
    }

    // ───────────────────────── UI ─────────────────────────

    private fun weight() = LinearLayout.LayoutParams(0, dp(38f), 1f).apply {
        marginEnd = dp(6f)
    }

    private fun chip(label: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Themes.color(this@LayoutPreviewActivity, R.attr.cInk))
            background = ContextCompat.getDrawable(this@LayoutPreviewActivity, R.drawable.bg_btn_line)
            isClickable = true
            setOnClickListener { action() }
            Touch.press(this, 0.95f)
        }

    /** 兜底示例：一条文字流 + 一张「居中」的图 → 每行被切成左右两段 */
    private fun demo(): Doc.Note {
        val n = Doc.Note()
        n.text = "这是一条文字流，不是两块不相干的内容。它从最上面开始往下排，"
            .plus("排到中间那张图的时候，每一行会被切成左右两个区间：左段写完，接着写右段。")
            .plus(Doc.PH)
            .plus("所以你看到的是同一句话，在同一行里跨过了那张图。")
            .plus("图的上、左、右、下，全都是同一段连续的、一个字也没被打乱的文字。\n")
            .plus("切一下上面的按钮看看：平面、圆柱、三棱柱、球体。")
            .plus("注意内容一个字都没动——变的只是「平面坐标怎么映射到曲面上」。")
        n.blocks.add(
            Doc.Block(
                kind = Doc.Kind.IMAGE,
                mediaId = "(示例)",
                pxW = 260,
                lines = 6f,
                float = Doc.FloatMode.CENTER
            )
        )
        n.layout = Doc.Layout(Geo.Surface.FLAT, 0.75f, 1, 2.2f)
        return n
    }
}
