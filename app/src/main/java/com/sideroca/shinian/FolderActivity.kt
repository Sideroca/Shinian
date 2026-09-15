package com.sideroca.shinian

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.abs

class FolderActivity : AppCompatActivity() {

    private data class Note(
        val title: String,
        val body: String,
        val tag: String,
        var pinned: Boolean = false,
        var isPrivate: Boolean = false
    )

    private val notes = mutableListOf(
        Note("主角失忆的第二种处理", "不直接失忆，而是「记忆被替换」——旧照片里的自己，他完全不认识了。", "剧情"),
        Note("开场十分钟", "十分钟内必须发生一次「反常」，让玩家意识到世界不对劲。", "结构"),
        Note("第二章 · 雨夜", "雨夜是信息交换的场景；伞是道具，也是情绪。", "剧情"),
        Note("动机藏三层", "表层 / 里层 / 真层，逐章剥开。", "剧情"),
        Note("对白节奏笔记", "长句之后跟一个短句，节奏会「落地」。", "写作"),
        Note("道具与伞", "伞在第 2 章出现三次：遮雨、指路、告别。", "道具"),
        Note("主题词：雨", "雨 = 记忆的载体。每场雨都要推进一层。", "主题"),
        Note("下章待办", "列出三件：换场景、引入新角色、回收伏笔。", "待办")
    )

    private lateinit var col: StackColumn
    private val cards = mutableListOf<FrameLayout>()
    private val circles = mutableMapOf<FrameLayout, TextView>()
    private val selected = mutableSetOf<FrameLayout>()
    private var selecting = false

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_folder)

        findViewById<TextView>(R.id.tvFolderName).text = intent.getStringExtra("name") ?: "文件夹"
        findViewById<TextView>(R.id.tvBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvSelClose).setOnClickListener { exitSelection() }

        val host = findViewById<FrameLayout>(R.id.colHost)
        col = StackColumn(this)
        host.addView(col, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ))

        findViewById<LinearLayout>(R.id.actPrivate).setOnClickListener { actPrivate() }
        findViewById<LinearLayout>(R.id.actPin).setOnClickListener { actPin() }
        findViewById<LinearLayout>(R.id.actMove).setOnClickListener { actMove() }
        findViewById<LinearLayout>(R.id.actDel).setOnClickListener { actDel() }

        buildCards()
    }

    override fun onBackPressed() {
        if (selecting) exitSelection() else super.onBackPressed()
    }

    private fun buildCards() {
        col.removeAllViews()
        cards.clear()
        circles.clear()
        selected.clear()
        selecting = false
        notes.forEach { n ->
            val c = makeCard(n)
            cards.add(c)
            circles[c] = c.getChildAt(1) as TextView
            col.addView(c)
        }
        col.step = dp(32f).toFloat()
        col.post { col.applyStep(Math.min(col.step, col.maxStep())) }
        updateSelectionUi()
    }

    private fun makeCard(n: Note): FrameLayout {
        val card = FrameLayout(this)
        card.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(92f))
        card.background = ContextCompat.getDrawable(this, R.drawable.bg_card)
        card.tag = n

        val title = TextView(this).apply {
            text = n.title
            setTextColor(ContextCompat.getColor(this@FolderActivity, R.color.ink))
            textSize = 13.5f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(14f), dp(9f), dp(60f), 0)
        }
        card.addView(title, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))

        val circle = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 12f
            setTextColor(0xFFFFFFFF.toInt())
            background = ContextCompat.getDrawable(this@FolderActivity, R.drawable.circle_off)
            visibility = View.GONE
        }
        val clp = FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.TOP or Gravity.END)
        clp.topMargin = dp(7f)
        clp.marginEnd = dp(12f)
        card.addView(circle, clp)

        if (n.isPrivate) card.addView(badge("私", R.color.red))
        if (n.pinned) card.addView(badge("钉", R.color.accent))

        card.setOnClickListener { if (selecting) toggle(card) else openNote(n) }
        card.setOnLongClickListener {
            if (!selecting) enterSelection(card)
            true
        }
        return card
    }

    private fun badge(text: String, colorRes: Int): TextView {
        val b = TextView(this).apply {
            this.text = text
            textSize = 9f
            setTextColor(ContextCompat.getColor(this@FolderActivity, colorRes))
            setPadding(dp(5f), dp(1f), dp(5f), dp(1f))
            background = ContextCompat.getDrawable(this@FolderActivity, R.drawable.bg_badge)
        }
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
        lp.marginStart = dp(14f)
        lp.bottomMargin = dp(6f)
        b.layoutParams = lp
        return b
    }

    private fun enterSelection(card: FrameLayout) {
        selecting = true
        toggle(card)
    }

    private fun toggle(card: FrameLayout) {
        if (selected.contains(card)) selected.remove(card) else selected.add(card)
        if (selected.isEmpty()) {
            exitSelection()
        } else {
            updateSelectionUi()
        }
    }

    private fun updateSelectionUi() {
        findViewById<TextView>(R.id.tvSelTitle).text = "已选择 " + selected.size + " 项"
        cards.forEach { c ->
            val on = selected.contains(c)
            val circle = circles[c]
            circle?.visibility = if (selecting) View.VISIBLE else View.GONE
            circle?.text = if (on) "✓" else ""
            circle?.background = ContextCompat.getDrawable(this, if (on) R.drawable.circle_on else R.drawable.circle_off)
        }
        val vis = if (selecting) View.VISIBLE else View.GONE
        val normal = if (selecting) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.tvBack).visibility = normal
        findViewById<TextView>(R.id.tvFolderName).visibility = normal
        findViewById<TextView>(R.id.tvSelClose).visibility = vis
        findViewById<TextView>(R.id.tvSelTitle).visibility = vis
        findViewById<LinearLayout>(R.id.selBar).visibility = vis
    }

    private fun exitSelection() {
        selecting = false
        selected.clear()
        updateSelectionUi()
    }

    private fun selectedNotes(): List<Note> = selected.mapNotNull { it.tag as? Note }

    private fun actPrivate() {
        val ns = selectedNotes()
        ns.forEach { it.isPrivate = true }
        toast("已设为隐私")
        refreshKeepStep()
    }

    private fun actPin() {
        val ns = selectedNotes()
        ns.forEach { it.pinned = true }
        val sorted = notes.sortedByDescending { if (it.pinned) 1 else 0 }
        notes.clear()
        notes.addAll(sorted)
        toast("已置顶")
        refreshKeepStep()
    }

    private fun actMove() {
        val names = Data.folderNames
        AlertDialog.Builder(this)
            .setTitle("移动到：")
            .setItems(names.toTypedArray()) { _, i ->
                val ns = selectedNotes()
                notes.removeAll(ns)
                toast("已移动到「" + names[i] + "」（" + ns.size + " 项）")
                refreshKeepStep()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun actDel() {
        val ns = selectedNotes()
        AlertDialog.Builder(this)
            .setTitle("删除 " + ns.size + " 项？")
            .setPositiveButton("删除") { _, _ ->
                notes.removeAll(ns)
                toast("已删除 " + ns.size + " 项")
                refreshKeepStep()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun refreshKeepStep() {
        val s = col.step
        buildCards()
        col.step = s
        col.post { col.applyStep(Math.min(s, col.maxStep())) }
    }

    private fun openNote(n: Note) {
        startActivity(
            Intent(this, NoteActivity::class.java)
                .putExtra("title", n.title)
                .putExtra("body", n.body)
                .putExtra("tag", n.tag)
        )
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    inner class StackColumn(context: Context) : FrameLayout(context) {

        var step = 0f
        private var downY = 0f
        private var startStep = 0f
        private var dragging = false
        private var blankDown = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        fun maxStep(): Float {
            val hostH = (parent as? View)?.height ?: height
            val avail = (hostH - dp(92f) - dp(10f)).toFloat()
            val n = (cards.size - 1).coerceAtLeast(1)
            return (avail / n).coerceAtLeast(dp(14f).toFloat())
        }

        fun applyStep(ns: Float) {
            step = ns
            cards.forEachIndexed { i, c ->
                val lp = c.layoutParams as FrameLayout.LayoutParams
                lp.topMargin = (i * step).toInt()
                c.layoutParams = lp
            }
            val lp = layoutParams as FrameLayout.LayoutParams
            lp.height = ((cards.size - 1) * step).toInt() + dp(92f) + dp(8f)
            layoutParams = lp
        }

        private fun delta(dy: Float): Float {
            val dd = dy.toDouble()
            return if (dd >= 0) {
                (dp(110f) * (1 - Math.exp(-dd / dp(260f)))).toFloat()
            } else {
                (-(dp(90f) * (1 - Math.exp(dd / dp(200f))))).toFloat()
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.y
                    startStep = step
                    dragging = false
                    blankDown = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(ev.y - downY) > slop) dragging = true
                }
            }
            return dragging
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.y
                    startStep = step
                    dragging = false
                    blankDown = true
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - downY
                    if (abs(dy) > slop) dragging = true
                    if (dragging) {
                        val ns = (startStep + delta(dy)).coerceIn(dp(14f).toFloat(), maxStep())
                        applyStep(ns)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging && blankDown && selecting) exitSelection()
                    dragging = false
                    blankDown = false
                    return true
                }
            }
            return true
        }
    }
}
