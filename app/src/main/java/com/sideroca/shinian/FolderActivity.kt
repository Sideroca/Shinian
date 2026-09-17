package com.sideroca.shinian

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.abs

class FolderActivity : AppCompatActivity() {

    private lateinit var colBox: FrameLayout
    private lateinit var colL: FrameLayout
    private lateinit var colR: FrameLayout
    private val leftCards = mutableListOf<FrameLayout>()
    private val rightCards = mutableListOf<FrameLayout>()
    private val cards = mutableListOf<FrameLayout>()
    private val circles = mutableMapOf<FrameLayout, TextView>()
    private val selected = mutableSetOf<FrameLayout>()
    private var selecting = false
    private var step = 0f

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()
    private fun minStep() = dp(14f).toFloat()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_folder)
        Settings.init(this)

        findViewById<TextView>(R.id.tvFolderName).text = intent.getStringExtra("name") ?: "文件夹"
        findViewById<TextView>(R.id.tvBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvSelClose).setOnClickListener { exitSelection() }

        colBox = findViewById(R.id.colBox)
        colL = FrameLayout(this)
        colR = FrameLayout(this)
        colL.layoutParams = FrameLayout.LayoutParams(0, 0)
        colR.layoutParams = FrameLayout.LayoutParams(0, 0)
        val spread = SpreadHost(this)
        spread.addView(colL)
        spread.addView(colR)
        colBox.addView(spread, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        findViewById<LinearLayout>(R.id.actPrivate).setOnClickListener { actPrivate() }
        findViewById<LinearLayout>(R.id.actPin).setOnClickListener { actPin() }
        findViewById<LinearLayout>(R.id.actMove).setOnClickListener { actMove() }
        findViewById<LinearLayout>(R.id.actDel).setOnClickListener { actDel() }

        rebuild()
        applyLook()
    }

    override fun onResume() {
        super.onResume()
        applyLook()
        if (::colL.isInitialized && !selecting) refreshKeepStep()
    }

    override fun onBackPressed() {
        if (selecting) exitSelection() else super.onBackPressed()
    }

    // ===== 两列布局 =====
    private fun rebuild() {
        colL.removeAllViews()
        colR.removeAllViews()
        leftCards.clear()
        rightCards.clear()
        cards.clear()
        circles.clear()
        selected.clear()
        selecting = false
        Data.notes.forEachIndexed { i, n ->
            val c = makeCard(n)
            if (i % 2 == 0) {
                leftCards.add(c)
                colL.addView(c)
            } else {
                rightCards.add(c)
                colR.addView(c)
            }
            cards.add(c)
            circles[c] = c.getChildAt(1) as TextView
        }
        step = dp(32f).toFloat()
        colBox.post { if (colBox.height > 0) setSpread(Math.min(step, maxStep())) else setSpread(step) }
        updateSelectionUi()
    }

    fun setSpread(ns: Float) {
        step = ns
        leftCards.forEachIndexed { i, c -> setTop(c, i * ns) }
        rightCards.forEachIndexed { i, c -> setTop(c, i * ns) }
    }

    private fun setTop(c: FrameLayout, top: Float) {
        val lp = c.layoutParams as FrameLayout.LayoutParams
        lp.topMargin = top.toInt()
        c.layoutParams = lp
    }

    fun maxStep(): Float {
        val hostH = colBox.height
        val avail = (hostH - dp(92f) - dp(12f)).toFloat()
        val n = (maxOf(leftCards.size, rightCards.size) - 1).coerceAtLeast(1)
        return (avail / n).coerceAtLeast(minStep())
    }

    private fun makeCard(n: Data.Note): FrameLayout {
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
            setPadding(dp(12f), dp(9f), dp(36f), 0)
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
        clp.topMargin = dp(6f)
        clp.marginEnd = dp(8f)
        card.addView(circle, clp)

        if (n.isPrivate) card.addView(badge("私", R.color.red))
        if (n.pinned) card.addView(badge("钉", R.color.accent))

        card.setOnClickListener { if (selecting) toggle(card) else openEditor(n) }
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
        lp.marginStart = dp(12f)
        lp.bottomMargin = dp(6f)
        b.layoutParams = lp
        return b
    }

    // ===== 多选 =====
    private fun enterSelection(card: FrameLayout) {
        selecting = true
        toggle(card)
    }

    private fun toggle(card: FrameLayout) {
        if (selected.contains(card)) selected.remove(card) else selected.add(card)
        if (selected.isEmpty()) exitSelection() else updateSelectionUi()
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

    private fun selectedNotes(): List<Data.Note> = selected.mapNotNull { it.tag as? Data.Note }

    private fun actPrivate() {
        selectedNotes().forEach { it.isPrivate = true }
        toast("已设为隐私")
        refreshKeepStep()
    }

    private fun actPin() {
        selectedNotes().forEach { it.pinned = true }
        val sorted = Data.notes.sortedByDescending { if (it.pinned) 1 else 0 }
        Data.notes.clear()
        Data.notes.addAll(sorted)
        toast("已置顶")
        refreshKeepStep()
    }

    private fun actMove() {
        val names = Data.folderNames
        AlertDialog.Builder(this)
            .setTitle("移动到：")
            .setItems(names.toTypedArray()) { _, i ->
                val ns = selectedNotes()
                Data.notes.removeAll(ns)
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
                Data.notes.removeAll(ns)
                toast("已删除 " + ns.size + " 项")
                refreshKeepStep()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun refreshKeepStep() {
        val s = step
        rebuild()
        step = s
        colBox.post { if (colBox.height > 0) setSpread(Math.min(s, maxStep())) else setSpread(s) }
    }

    private fun openEditor(n: Data.Note) {
        val idx = Data.notes.indexOfFirst { it === n }
        if (idx < 0) return
        startActivity(Intent(this, EditActivity::class.java).putExtra("index", idx))
    }

    private fun applyLook() {
        Settings.applyLook(
            this, "page",
            findViewById<ImageView>(R.id.bgImage),
            findViewById<View>(R.id.bgBase),
            findViewById<View>(R.id.bgScrim)
        )
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    // ===== 整层接管手势：手指放哪都能拖 =====
    inner class SpreadHost(context: Context) : FrameLayout(context) {

        private var downY = 0f
        private var startStep = 0f
        private var dragging = false
        private var blankDown = false
        private val slop = ViewConfiguration.get(context).scaledTouchSlop

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            val gap = dp(10f)
            val colW = ((w - gap) / 2).coerceAtLeast(1)
            val lpL = colL.layoutParams as FrameLayout.LayoutParams
            lpL.width = colW
            lpL.height = h
            lpL.leftMargin = 0
            lpL.topMargin = 0
            colL.layoutParams = lpL
            val lpR = colR.layoutParams as FrameLayout.LayoutParams
            lpR.width = colW
            lpR.height = h
            lpR.leftMargin = colW + gap
            lpR.topMargin = 0
            colR.layoutParams = lpR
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
                        setSpread((startStep + delta(dy)).coerceIn(minStep(), maxStep()))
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
