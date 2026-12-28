package com.sideroca.shinian.editor.panel

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.sideroca.shinian.core.action.EditorActionState

/**
 * 终局编辑器底部操作面板（独立模块）：
 * 单行操作栏 + 可展开的更多工具抽屉；按钮只回传 PanelToolSpec id，业务全在 Controller/动作层。
 * 后续可在此接拖拽排序、面板壁纸、选区操作条，不影响编辑器其他模块。
 */
class EditorToolPanel @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()

    private val drawer = GridLayout(context).apply {
        columnCount = 4
        visibility = View.GONE
        setPadding(dp(6f), dp(6f), dp(6f), dp(4f))
    }
    private val bar = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
    }
    private val barScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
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
    private val buttons = HashMap<String, MutableList<ButtonPair>>() // toolId -> button pairs (bar/drawer)
    private var specs: List<PanelToolSpec> = emptyList()
    private var surfaceColor: Int = 0xFFF7F4EC.toInt()
    private var inkColor: Int = 0xFF3A342B.toInt()
    private var accentColor: Int = 0xFF9C7A54.toInt()
    private var onTap: ((PanelToolSpec) -> Unit)? = null
    private var onLong: ((PanelToolSpec) -> Unit)? = null
    private var onReorder: ((String, String) -> Unit)? = null
    private val allButtons = ArrayList<TextView>()

    val isDrawerOpen: Boolean get() = drawer.visibility == View.VISIBLE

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
        row.addView(toggle, LayoutParams(dp(42f), dp(44f)))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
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
        for (spec in tools) {
            val compact = makeButton(spec)
            bar.addView(compact, LinearLayout.LayoutParams(dp(44f), dp(42f)).apply {
                marginStart = dp(2f); marginEnd = dp(2f)
            })
            var dr: TextView? = null
            if (spec.secondary) {
                dr = makeButton(spec)
                val cell = GridLayout.LayoutParams().apply {
                    width = 0; height = dp(44f)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
                }
                drawer.addView(dr, cell)
            }
            buttons.getOrPut(spec.id) { ArrayList() }.add(ButtonPair(compact, dr))
        }
    }

    private fun makeButton(spec: PanelToolSpec): TextView {
        val v = TextView(context).apply {
            text = spec.label
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(inkColor)
            isFocusable = false
            isFocusableInTouchMode = false
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 9f * d
                setColor(0x00000000)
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
                targetView?.let { tv ->
                    (tv.background as? GradientDrawable)?.setColor(Color.TRANSPARENT)
                    tv.setTextColor(inkColor)
                }
                targetView = null
            }

            private fun findTarget(rawX: Float, rawY: Float): Pair<String, TextView>? {
                val loc = IntArray(2)
                for (tv in allButtons) {
                    val s = tv.tag as? String ?: continue
                    if (s == spec.id || tv.visibility != View.VISIBLE) continue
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
                        val r = Runnable {
                            if (!moved && !dragging) {
                                dragging = true
                                view.alpha = 0.55f
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                            }
                        }
                        longRunnable = r
                        handler.postDelayed(r, 340L)
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downRawX
                        val dy = e.rawY - downRawY
                        if (!dragging && kotlin.math.hypot(dx.toDouble(), dy.toDouble()) > slop) {
                            moved = true
                            longRunnable?.let { handler.removeCallbacks(it) }
                            longRunnable = null
                        }
                        if (dragging) {
                            val hit = findTarget(e.rawX, e.rawY)
                            if (hit?.first != targetId) {
                                clearTarget()
                                targetId = hit?.first
                                if (hit != null) {
                                    val tv = hit.second
                                    targetView = tv
                                    (tv.background as? GradientDrawable)?.setColor(accentColor)
                                    tv.setTextColor(Color.WHITE)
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
        toggle.rotation = if (open) 0f else 0f
    }

    fun applyTheme(surface: Int, ink: Int, accent: Int) {
        surfaceColor = surface
        inkColor = ink
        accentColor = accent
        setBackgroundColor(surfaceColor)
        toggle.setTextColor(inkColor)
        for (pairs in buttons.values) {
            for (pair in pairs) {
                for (v in listOfNotNull(pair.compact, pair.drawer)) {
                    v.setTextColor(inkColor)
                    (v.background as? GradientDrawable)?.setColor(Color.TRANSPARENT)
                }
            }
        }
    }

    fun refreshStates(states: Map<String, EditorActionState?>) {
        for (spec in specs) {
            val st = if (spec.actionId != null) states[spec.actionId] else null
            val enabled = st?.enabled ?: true
            val selected = st?.selected == true && enabled
            for (pair in buttons[spec.id].orEmpty()) {
                for (v in listOfNotNull(pair.compact, pair.drawer)) {
                    v.isEnabled = enabled
                    v.alpha = if (enabled) 1f else 0.35f
                    v.setTextColor(if (selected) 0xFFFFFFFF.toInt() else inkColor)
                    (v.background as? GradientDrawable)?.setColor(
                        if (selected) accentColor else Color.TRANSPARENT
                    )
                }
            }
        }
    }
}
