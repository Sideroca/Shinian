package com.sideroca.shinian.editor.panel

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.sideroca.shinian.CenteredGlyphLabel
import com.sideroca.shinian.R
import com.sideroca.shinian.StrikeLabel
import com.sideroca.shinian.core.action.EditorActionState
import com.sideroca.shinian.editor.ui.SkinStore

/**
 * 终局编辑器底部操作面板（独立模块）。
 * 外观沿用旧版操作按钮：bg_btn_line / bg_chip_on 背景、单字方形按钮、多字胶囊按钮、
 * CenteredGlyphLabel/StrikeLabel 及 B/I/U/阴影特殊字形；点击/长按/拖拽业务仍由 Controller 处理。
 */
class EditorToolPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()

    private val drawer = GridLayout(context).apply {
        columnCount = 5
        visibility = View.GONE
        setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
        elevation = dp(8f).toFloat()
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            val r = dp(20f).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(0xFFF7F4EC.toInt())
        }
    }
    private val bar = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12f), dp(6f), dp(12f), dp(10f))
    }
    private val barScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(bar)
    }
    private val toggle = TextView(context).apply {
        text = "⌃"
        gravity = Gravity.CENTER
        textSize = 16f
        setTextColor(0xFF6F675C.toInt())
        isFocusable = false
        isFocusableInTouchMode = false
        setOnClickListener { setDrawerOpen(!isDrawerOpen) }
    }

    private data class ButtonPair(val compact: TextView, val drawer: TextView?)
    private val buttons = HashMap<String, MutableList<ButtonPair>>()
    private var specs: List<PanelToolSpec> = emptyList()
    private var surfaceColor: Int = 0xFFF7F4EC.toInt()
    private var inkColor: Int = 0xFF3A342B.toInt()
    private var accentColor: Int = 0xFF9C7A54.toInt()
    private var onTap: ((PanelToolSpec) -> Unit)? = null
    private var onLong: ((PanelToolSpec) -> Unit)? = null
    private var onReorder: ((String, String) -> Unit)? = null
    private val allButtons = ArrayList<TextView>()
    private var pullDownRawX = 0f
    private var pullDownRawY = 0f
    private var pullArmed = false
    private var pullConsumed = false
    private var pullCancelled = false

    val isDrawerOpen: Boolean get() = drawer.visibility == View.VISIBLE

    private fun singleButtonHeight(): Int {
        val small = resources.displayMetrics.heightPixels < dp(520f)
        return if (small) dp(34f) else dp(38f)
    }

    private fun gridCellHeight(): Int {
        val hPx = resources.displayMetrics.heightPixels
        val maxDrawer = (hPx * 0.62f).toInt()
        val fixed = dp(40f) + dp(10f)
        val cell = ((maxDrawer - fixed) / 4f).toInt()
        return cell.coerceIn(dp(34f), dp(46f))
    }

    init {
        orientation = VERTICAL
        isFocusable = false
        isFocusableInTouchMode = false
        setBackgroundColor(surfaceColor)
        addView(drawer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(barScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        row.addView(toggle, LayoutParams(dp(40f), dp(40f)))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pullDownRawX = ev.rawX
                pullDownRawY = ev.rawY
                pullArmed = true
                pullConsumed = false
                pullCancelled = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (pullArmed && !pullConsumed && !pullCancelled) {
                    val dx = kotlin.math.abs(ev.rawX - pullDownRawX)
                    val up = pullDownRawY - ev.rawY
                    val down = -up
                    val threshold = 20f * d
                    if (!isDrawerOpen && up > threshold && up > dx * 1.2f) {
                        setDrawerOpen(true)
                        pullConsumed = true
                        pullArmed = false
                        return true
                    }
                    if (isDrawerOpen && down > threshold && down > dx * 1.2f) {
                        setDrawerOpen(false)
                        pullConsumed = true
                        pullArmed = false
                        return true
                    }
                    if (dx > threshold && dx > kotlin.math.max(kotlin.math.abs(up), kotlin.math.abs(down)) * 1.2f) {
                        pullCancelled = true
                        pullArmed = false
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pullArmed = false
                pullConsumed = false
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            pullConsumed = false
            pullArmed = false
            return true
        }
        return pullConsumed || super.onTouchEvent(event)
    }

    fun bind(
        tools: List<PanelToolSpec>,
        onTap: (PanelToolSpec) -> Unit,
        onLong: (PanelToolSpec) -> Unit,
        onReorder: ((String, String) -> Unit)? = null
    ) {
        this.specs = tools
        this.onTap = onTap
        this.onLong = onLong
        this.onReorder = onReorder
        bar.removeAllViews()
        drawer.removeAllViews()
        buttons.clear()
        allButtons.clear()
        val singleH = singleButtonHeight()
        val gridH = gridCellHeight()
        for (spec in tools) {
            val compact = makeButton(spec)
            val single = spec.label.length == 1
            val lp = if (single) {
                LinearLayout.LayoutParams(singleH, singleH).apply { marginEnd = dp(8f) }
            } else {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, singleH).apply { marginEnd = dp(8f) }
            }
            bar.addView(compact, lp)
            var dr: TextView? = null
            if (spec.secondary) {
                dr = makeButton(spec)
                val cell = GridLayout.LayoutParams().apply {
                    width = 0
                    height = gridH
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(3f), dp(5f), dp(3f), dp(5f))
                }
                drawer.addView(dr, cell)
            }
            buttons.getOrPut(spec.id) { ArrayList() }.add(ButtonPair(compact, dr))
        }
        refreshStates(emptyMap())
    }

    private fun buttonBg(specId: String, selected: Boolean, fallbackRes: Int): Drawable? {
        val skin = SkinStore.component(context, "editor.tool.$specId")
        if (skin != null) {
            val path = if (selected && skin.selectedImage.isNotEmpty()) skin.selectedImage else skin.normalImage
            if (path.isNotEmpty()) {
                try {
                    val f = java.io.File(path)
                    if (f.exists()) BitmapFactory.decodeFile(path)?.let { return BitmapDrawable(resources, it) }
                } catch (_: Throwable) {}
            }
            if (selected && skin.normalImage.isNotEmpty()) {
                // 只有普通态图片时，选中态仍用图片，只改文字色
                try {
                    val f = java.io.File(skin.normalImage)
                    if (f.exists()) BitmapFactory.decodeFile(skin.normalImage)?.let { return BitmapDrawable(resources, it) }
                } catch (_: Throwable) {}
            }
        }
        return ContextCompat.getDrawable(context, fallbackRes)
    }

    private fun makeButton(spec: PanelToolSpec): TextView {
        val single = spec.label.length == 1
        val v: TextView = when {
            spec.label == "S" -> StrikeLabel(context)
            single -> CenteredGlyphLabel(context)
            else -> TextView(context)
        }
        v.apply {
            text = spec.label
            textSize = if (single) 17f else 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(inkColor)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            if (single) setPadding(0, 0, 0, dp(2f))
            else setPadding(dp(14f), 0, dp(14f), 0)
            background = buttonBg(spec.id, false, R.drawable.bg_btn_line)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            minimumHeight = 0
            minimumWidth = 0
            includeFontPadding = false
            when (spec.label) {
                "B" -> {
                    paint.style = android.graphics.Paint.Style.FILL_AND_STROKE
                    paint.strokeJoin = android.graphics.Paint.Join.ROUND
                    paint.strokeWidth = 0.9f * d
                }
                "I" -> {
                    setTypeface(typeface, Typeface.ITALIC)
                    paint.textSkewX = -0.05f
                }
                "U" -> paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                "阴影" -> setShadowLayer(dp(2.5f).toFloat(), 0f, dp(1.5f).toFloat(), 0x77000000)
            }
        }
        allButtons.add(v)
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        v.setOnTouchListener(object : View.OnTouchListener {
            private var downRawX = 0f
            private var downRawY = 0f
            private var moved = false
            private var dragging = false
            private var targetId: String? = null
            private var targetView: TextView? = null
            private var longRunnable: Runnable? = null
            private val handler = android.os.Handler(android.os.Looper.getMainLooper())

            private fun clearTarget() {
                targetView?.let { tv -> tv.alpha = 1f }
                targetView = null
            }

            private fun findTarget(rawX: Float, rawY: Float): Pair<String, TextView>? {
                val loc = IntArray(2)
                for (tv in allButtons) {
                    val s = tv.tag as? String ?: continue
                    if (s == spec.id || tv.visibility != View.VISIBLE || !tv.isShown) continue
                    tv.getLocationOnScreen(loc)
                    if (rawX >= loc[0] && rawX <= loc[0] + tv.width && rawY >= loc[1] && rawY <= loc[1] + tv.height) {
                        return s to tv
                    }
                }
                return null
            }

            override fun onTouch(view: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = e.rawX; downRawY = e.rawY
                        moved = false; dragging = false; targetId = null
                        view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).start()
                        val r = Runnable {
                            if (!moved && !dragging) {
                                dragging = true
                                view.alpha = 0.72f
                                try { view.animate().scaleX(1.08f).scaleY(1.08f).setDuration(80).start() } catch (_: Throwable) {}
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            }
                        }
                        longRunnable = r
                        handler.postDelayed(r, 350L)
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downRawX
                        val dy = e.rawY - downRawY
                        if (!dragging && kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > slop) {
                            moved = true
                            longRunnable?.let { handler.removeCallbacks(it) }
                            longRunnable = null
                            view.animate().scaleX(1f).scaleY(1f).setDuration(60).start()
                        }
                        if (dragging) {
                            view.translationX = e.rawX - downRawX
                            view.translationY = e.rawY - downRawY
                            val hit = findTarget(e.rawX, e.rawY)
                            if (hit?.first != targetId) {
                                clearTarget()
                                targetId = hit?.first
                                if (hit != null) {
                                    targetView = hit.second
                                    hit.second.alpha = 0.45f
                                }
                            }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        longRunnable?.let { handler.removeCallbacks(it) }
                        longRunnable = null
                        val wasDragging = dragging
                        val tgt = targetId
                        dragging = false
                        view.alpha = 1f
                        view.translationX = 0f
                        view.translationY = 0f
                        view.animate().scaleX(1f).scaleY(1f).setDuration(60).start()
                        clearTarget()
                        if (e.actionMasked == MotionEvent.ACTION_UP) {
                            if (wasDragging) {
                                if (tgt != null) onReorder?.invoke(spec.id, tgt)
                                else onLong?.invoke(spec)
                            } else if (!moved) {
                                onTap?.invoke(spec)
                            }
                        }
                        targetId = null
                        return true
                    }
                }
                return false
            }
        })
        v.tag = spec.id
        return v
    }

    fun setDrawerOpen(open: Boolean) {
        drawer.visibility = if (open) View.VISIBLE else View.GONE
        toggle.text = if (open) "⌄" else "⌃"
    }

    fun applyTheme(surface: Int, ink: Int, accent: Int) {
        surfaceColor = surface
        inkColor = ink
        accentColor = accent
        setBackgroundColor(surfaceColor)
        (drawer.background as? GradientDrawable)?.setColor(surfaceColor)
        toggle.setTextColor(inkColor)
        refreshStates(emptyMap())
    }

    fun refreshStates(states: Map<String, EditorActionState?>) {
        for (spec in specs) {
            val st = if (spec.actionId != null) states[spec.actionId] else null
            val enabled = st?.enabled ?: true
            val selected = st?.selected == true && enabled
            for (pair in buttons[spec.id].orEmpty()) {
                for (v in listOfNotNull(pair.compact, pair.drawer)) {
                    v.isEnabled = enabled
                    v.alpha = if (enabled) 1f else 0.32f
                    v.setTextColor(if (selected) accentColor else inkColor)
                    v.background = buttonBg(spec.id, selected, if (selected) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                }
            }
        }
    }
}
