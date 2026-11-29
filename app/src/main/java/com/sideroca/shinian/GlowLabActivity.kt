package com.sideroca.shinian

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** 发光实验室：只做正文效果预览，不改正式笔记。 */
class GlowLabActivity : AppCompatActivity() {

    private lateinit var lab: GlowLabView
    private var style = GlowStyle.RED
    private var mode = GlowMode.BREATH
    private var intensity = 70

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFF6F2E8.toInt())
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = "‹"
            textSize = 24f
            setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.ink))
            setPadding(dp(6f), dp(2f), dp(14f), dp(6f))
            setOnClickListener { finish() }
        })
        top.addView(TextView(this).apply {
            text = "发光实验室 · 正文预览"
            textSize = 16f
            setTypeface(Typeface.create("serif", Typeface.NORMAL))
            setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.ink))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val bgBtn = TextView(this).apply {
            text = "纸色"   // 实验室默认深色：字更清楚
            textSize = 12f
            setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.accent))
            setBackgroundResource(R.drawable.bg_btn_line)
            setOnClickListener {
                lab.toggleBackground()
                text = if (lab.isDark) "纸色" else "深色"
            }
        }
        top.addView(bgBtn)
        root.addView(top)

        val hint = TextView(this).apply {
            text = "点正文选中一段；点预设，再点「应用到选中」。这里只预览，不改笔记。"
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.sub))
            setPadding(0, dp(4f), 0, dp(6f))
        }
        root.addView(hint)

        lab = GlowLabView(this)
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(lab, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        // 预设
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, dp(2f))
        }
        val presetChips = ArrayList<TextView>()
        GlowStyle.ALL.forEach { s ->
            val chip = TextView(this).apply {
                text = s.name
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.ink))
                setBackgroundResource(R.drawable.bg_btn_line)
                isClickable = true
                setOnClickListener {
                    style = s
                    refreshChips(presetChips)
                }
            }
            presetChips.add(chip)
            presetRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(5f) })
        }
        val scrollPreset = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(presetRow)
        }
        root.addView(scrollPreset)
        refreshChips(presetChips)

        // 动画模式
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4f), 0, dp(2f))
        }
        val modeChips = ArrayList<TextView>()
        listOf(
            GlowMode.STATIC to "静态",
            GlowMode.BREATH to "呼吸",
            GlowMode.SHIMMER to "流光",
            GlowMode.LEGEND to "传奇旋转"
        ).forEach { (m, label) ->
            val chip = TextView(this).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
                setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.ink))
                setBackgroundResource(R.drawable.bg_btn_line)
                isClickable = true
                setOnClickListener {
                    mode = m
                    refreshChips(modeChips)
                    lab.setMode(m)
                }
            }
            modeChips.add(chip)
            modeRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(5f) })
        }
        root.addView(modeRow)
        refreshChips(modeChips)

        // 强度
        val strengthLabel = TextView(this).apply {
            text = "强度 70%"
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.sub))
            setPadding(0, dp(6f), 0, 0)
        }
        root.addView(strengthLabel)
        val seek = SeekBar(this).apply {
            max = 100
            progress = intensity
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    intensity = p
                    strengthLabel.text = "强度 $p%"
                    lab.setIntensity(p / 100f)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(seek)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(label: String, run: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(10f), dp(8f), dp(10f))
            setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.ink))
            setBackgroundResource(R.drawable.bg_btn_line)
            setOnClickListener { run() }
        }
        buttons.addView(btn("应用到选中") {
            lab.applyEffect(style, mode, false)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5f) })
        buttons.addView(btn("应用全部") {
            lab.applyEffect(style, mode, true)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5f) })
        buttons.addView(btn("清除") { lab.clearEffect() },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(buttons)

        val fps = TextView(this).apply {
            text = "— fps"
            textSize = 10.5f
            setTextColor(ContextCompat.getColor(this@GlowLabActivity, R.color.sub))
            setPadding(0, dp(3f), 0, 0)
        }
        root.addView(fps)
        lab.onFps = { v -> fps.text = "$v fps" }

        setContentView(root)
        lab.setMode(mode)
        lab.setIntensity(intensity / 100f)
    }

    private fun refreshChips(chips: List<TextView>) {
        for ((i, tv) in chips.withIndex()) {
            val on = when (chips.size) {
                GlowStyle.ALL.size -> GlowStyle.ALL[i] === style
                4 -> i == mode.ordinal
                else -> false
            }
            tv.background = ContextCompat.getDrawable(
                this,
                if (on) R.drawable.bg_chip_on else R.drawable.bg_btn_line
            )
            tv.setTextColor(
                ContextCompat.getColor(this, if (on) R.color.accent else R.color.ink)
            )
        }
    }
}

enum class GlowMode { STATIC, BREATH, SHIMMER, LEGEND }

data class GlowStyle(
    val name: String,
    val fill: Int,
    val layers: List<Pair<Int, Float>>,
    val gradient: IntArray? = null,
    /** 浅色纸面上的填充色：必须够深，否则会“朦胧” */
    val paperFill: Int = 0xFF2A241C.toInt(),
    val paperGradient: IntArray? = null
) {
    companion object {
        val RED = GlowStyle(
            "赤焰", 0xFFFFE0A8.toInt(),
            listOf(0xFFFF3B00.toInt() to 9f, 0xFFFF8A00.toInt() to 18f, 0xFFFFD36A.toInt() to 30f),
            paperFill = 0xFF6A2400.toInt()
        )
        val THUNDER = GlowStyle(
            "雷霆", 0xFFE8F7FF.toInt(),
            listOf(0xFF3FA9FF.toInt() to 7f, 0xFFB7E9FF.toInt() to 16f, 0xFFFFFFFF.toInt() to 26f),
            paperFill = 0xFF0A3F63.toInt()
        )
        val HOLY = GlowStyle(
            "圣光", 0xFFFFF6D8.toInt(),
            listOf(0xFFFFD36A.toInt() to 11f, 0xFFFFF3B0.toInt() to 24f),
            paperFill = 0xFF6A5310.toInt()
        )
        val POISON = GlowStyle(
            "毒雾", 0xFFDFFFE8.toInt(),
            listOf(0xFF35E06A.toInt() to 8f, 0xFF8A4DFF.toInt() to 20f),
            paperFill = 0xFF0A4A28.toInt()
        )
        val IDV = GlowStyle(
            "第5人格", 0xFFFFFFFF.toInt(),
            listOf(0xFFFFFFFF.toInt() to 6f, 0xFF8AD8FF.toInt() to 14f),
            gradient = intArrayOf(
                0xFFFF6B9A.toInt(), 0xFFFFD36A.toInt(), 0xFF66E0FF.toInt(),
                0xFF9B7BFF.toInt(), 0xFFFF6B9A.toInt()
            ),
            paperFill = 0xFF3A2A4A.toInt(),
            paperGradient = intArrayOf(
                0xFF8A3A5A.toInt(), 0xFF8A6A1A.toInt(), 0xFF1A6A7A.toInt(),
                0xFF4A3A8A.toInt(), 0xFF8A3A5A.toInt()
            )
        )
        val INK = GlowStyle(
            "墨光", 0xFF23201A.toInt(),
            listOf(0xFFFFFFFF.toInt() to 10f, 0xFF8C9BAF.toInt() to 22f),
            paperFill = 0xFF23201A.toInt()
        )
        val ALL = listOf(RED, THUNDER, HOLY, POISON, IDV, INK)
    }
}

class GlowLabSpan(
    private val style: GlowStyle,
    private val width: Int,
    private val matrix: Matrix,
    private val shimmer: Boolean = false,
    private val dark: Boolean = true
) : CharacterStyle(), UpdateAppearance {
    private var shader: Shader? = null
    private var lastWidth = -1

    override fun updateDrawState(tp: TextPaint) {
        tp.color = if (dark) style.fill else style.paperFill
        tp.style = Paint.Style.FILL
        val baseColors = if (dark) style.gradient else style.paperGradient
        val colors = baseColors ?: if (shimmer) {
            intArrayOf(tp.color, 0xFFFFFFFF.toInt(), tp.color)
        } else {
            null
        }
        if (colors != null) {
            if (shader == null || lastWidth != width) {
                val w = width.coerceAtLeast(1).toFloat()
                shader = LinearGradient(
                    0f, 0f, w, 0f, colors, null, Shader.TileMode.CLAMP
                )
                lastWidth = width
            }
            shader?.setLocalMatrix(matrix)
            tp.shader = shader
        } else {
            tp.shader = null
        }
    }
}

class GlowLabView(context: Context) : View(context) {

    var onSelectionChanged: ((Int, Int) -> Unit)? = null
    var onFps: ((Int) -> Unit)? = null
    var isDark = true
        private set

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = (v * d).toInt()

    private val text = SpannableStringBuilder(
        "拾念是一张纸，也是一扇门。\n" +
            "我们在上面写字，也把没说完的话留在上面。\n\n" +
            "这一段的文字会发光。它不是图片，也不是滤镜，\n" +
            "而是由一层一层的光画出来的。\n\n" +
            "你可以只让其中一段亮起来，\n" +
            "也可以让整页像星图一样呼吸。\n\n" +
            "第三段：有些句子适合安静地躺着，\n" +
            "有些句子适合被看见。"
    )

    private val base = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 17f * resources.displayMetrics.scaledDensity
        typeface = Typeface.create("serif", Typeface.NORMAL)
        color = 0xFFF4EEDF.toInt()   // 默认深色底，用浅色正文
    }
    private val glowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = base.textSize
        typeface = base.typeface
    }
    private var layout: StaticLayout? = null

    private var selStart = -1
    private var selEnd = -1
    private var showSelection = false
    private var effectStart = -1
    private var effectEnd = -1
    private var style = GlowStyle.RED
    private var mode = GlowMode.BREATH
    private var intensity = 0.7f
    private var phase = 0f
    private var lastNs = 0L
    private val matrix = Matrix()
    private val selectionPath = Path()
    private val bounds = RectF()
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x334A90E2
        style = Paint.Style.FILL
    }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var downX = 0f
    private var downY = 0f
    private var anchor = -1
    private var dragging = false
    private var frames = 0
    private var fpsAt = 0L

    init {
        isClickable = true
        setBackgroundColor(if (isDark) 0xFF14161C.toInt() else 0xFFF6F2E8.toInt())
    }

    fun toggleBackground() {
        isDark = !isDark
        base.color = if (isDark) 0xFFF4EEDF.toInt() else 0xFF23201A.toInt()
        setBackgroundColor(if (isDark) 0xFF14161C.toInt() else 0xFFF6F2E8.toInt())
        // 填充色随底色换：纸面用深色填充，深色底用亮色填充
        if (effectStart >= 0 && effectEnd > effectStart) {
            text.getSpans(0, text.length, GlowLabSpan::class.java).forEach { text.removeSpan(it) }
            text.setSpan(
                GlowLabSpan(
                    style, width.coerceAtLeast(1), matrix,
                    shimmer = mode == GlowMode.SHIMMER, dark = isDark
                ),
                effectStart, effectEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        invalidate()
    }

    fun setMode(m: GlowMode) {
        mode = m
        matrix.reset()
        if (effectStart >= 0 && effectEnd > effectStart) {
            text.getSpans(0, text.length, GlowLabSpan::class.java).forEach { text.removeSpan(it) }
            text.setSpan(
                GlowLabSpan(
                    style, width.coerceAtLeast(1), matrix,
                    shimmer = m == GlowMode.SHIMMER, dark = isDark
                ),
                effectStart, effectEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        lastNs = 0L
        invalidate()
    }

    fun setIntensity(v: Float) {
        intensity = v.coerceIn(0.1f, 1f)
        invalidate()
    }

    fun applyEffect(s: GlowStyle, m: GlowMode, all: Boolean) {
        var a: Int
        var b: Int
        if (all) {
            a = 0
            b = text.length
        } else {
            a = selStart
            b = selEnd
            if (a < 0 || b <= a) {
                val p = paragraphAt(if (selStart >= 0) selStart else 0)
                if (p.first < 0) return
                a = p.first
                b = p.second
            }
        }
        text.getSpans(0, text.length, GlowLabSpan::class.java).forEach { text.removeSpan(it) }
        style = s
        mode = m
        effectStart = a
        effectEnd = b
        showSelection = false
        matrix.reset()
        val span = GlowLabSpan(
            s, width.coerceAtLeast(1), matrix,
            shimmer = m == GlowMode.SHIMMER, dark = isDark
        )
        text.setSpan(span, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        phase = 0f
        lastNs = 0L
        invalidate()
    }

    fun clearEffect() {
        text.getSpans(0, text.length, GlowLabSpan::class.java).forEach { text.removeSpan(it) }
        effectStart = -1
        effectEnd = -1
        showSelection = true
        invalidate()
    }

    private fun paragraphAt(pos: Int): Pair<Int, Int> {
        var a = pos.coerceIn(0, text.length)
        while (a > 0 && text[a - 1] != '\n') a--
        var b = pos.coerceIn(0, text.length)
        while (b < text.length && text[b] != '\n') b++
        return a to b
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        if (w > 0) rebuild(w - paddingLeft - paddingRight)
        val h = (layout?.height ?: dp(300f)) + paddingTop + paddingBottom
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    private fun rebuild(w: Int) {
        if (w <= 0) return
        val widthChanged = layout == null || layout!!.width != w
        if (!widthChanged) return
        layout = StaticLayout.Builder.obtain(text, 0, text.length, base, w)
            .setLineSpacing(dp(7f).toFloat(), 1f)
            .build()
        text.getSpans(0, text.length, GlowLabSpan::class.java).forEach { text.removeSpan(it) }
        if (effectStart >= 0 && effectEnd > effectStart) {
            text.setSpan(
                GlowLabSpan(
                    style, w, matrix,
                    shimmer = mode == GlowMode.SHIMMER, dark = isDark
                ),
                effectStart, effectEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        requestLayout()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val lay = layout ?: return
        val now = System.nanoTime()
        val anim = effectStart >= 0 && mode != GlowMode.STATIC
        if (anim) {
            if (lastNs != 0L) phase += ((now - lastNs) / 1_000_000_000f).coerceAtMost(0.05f)
            lastNs = now
            postInvalidateOnAnimation()
        }
        frames++
        if (now - fpsAt > 700_000_000L) {
            val f = (frames * 1_000_000_000L / (now - fpsAt)).toInt()
            onFps?.invoke(f)
            frames = 0
            fpsAt = now
        }

        canvas.save()
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())

        // 选区（应用效果后自动隐藏，避免蓝色矩形看起来像“光源的方框”）
        if (showSelection && selStart >= 0 && selEnd > selStart) {
            selectionPath.reset()
            lay.getSelectionPath(selStart, selEnd, selectionPath)
            canvas.drawPath(selectionPath, selectionPaint)
        }

        // 流光：渐变矩阵随时间扫过
        if (effectStart >= 0 && effectEnd > effectStart && mode == GlowMode.SHIMMER) {
            val w = width.coerceAtLeast(1).toFloat()
            matrix.setTranslate(((phase * 120f) % (w * 1.5f)) - w * 0.25f, 0f)
        }

        // 发光
        if (effectStart >= 0 && effectEnd > effectStart) {
            drawGlow(canvas, lay)
        }

        // 正文（span 会改 shader / 颜色）
        lay.draw(canvas)
        canvas.restore()
    }

    private fun drawGlow(canvas: Canvas, lay: StaticLayout) {
        if (effectStart < 0 || effectEnd <= effectStart) return
        val inten = intensity
        // 呼吸要看得出来：0.35 → 1.05，而不是只抖 0.2
        val breath = if (mode == GlowMode.BREATH) {
            (0.70f + 0.35f * sin(phase * 2.2f)).coerceIn(0.35f, 1.05f)
        } else 1f
        val pulse = (inten * breath).coerceIn(0.15f, 1.2f)
        val first = lay.getLineForOffset(effectStart)
        val last = lay.getLineForOffset((effectEnd - 1).coerceIn(0, lay.text.length - 1))

        for (line in first..last) {
            val lineStart = lay.getLineStart(line)
            val lineEnd = lay.getLineEnd(line)
            val a = max(effectStart, lineStart)
            val b = minOf(effectEnd, lineEnd)
            if (b <= a) continue
            val x = lay.getPrimaryHorizontal(a)
            val baseline = lay.getLineBaseline(line).toFloat()

            // 传奇：先在每个字的中心画旋转光弧；再画字的光
            if (mode == GlowMode.LEGEND) {
                for (i in a until b) {
                    if (text[i] == '\n') continue
                    val cx0 = lay.getPrimaryHorizontal(i)
                    val cx1 = if (i + 1 < text.length) lay.getPrimaryHorizontal(i + 1) else cx0 + base.textSize * 0.5f
                    val cx = (cx0 + cx1) / 2f
                    val cy = baseline - base.textSize * 0.34f
                    drawGlyphRays(canvas, cx, cy, base.textSize * 0.62f, i, pulse)
                }
            }

            for ((color, radius) in style.layers) {
                glowPaint.color = color
                glowPaint.alpha = (235 * pulse).toInt().coerceIn(30, 255)
                glowPaint.setShadowLayer(radius * d * pulse, 0f, 0f, color)
                canvas.drawText(text, a, b, x, baseline, glowPaint)
            }
        }
    }

    /** 每个字自己的旋转光弧，中心 = 这个字的墨迹中心 */
    private fun drawGlyphRays(canvas: Canvas, cx: Float, cy: Float, r: Float, index: Int, pulse: Float) {
        if (r < 4f) return
        rayPaint.strokeWidth = (1.15f * d).coerceAtLeast(1f)
        val spin = phase * 2.1f + index * 0.65f
        val n = 5
        for (k in 0 until n) {
            val ang = spin + k * (Math.PI.toFloat() * 2f / n)
            val inner = r * 0.38f
            val outer = r * (0.88f + 0.12f * sin(phase * 3f + k + index))
            rayPaint.color = style.layers[k % style.layers.size].first
            rayPaint.alpha = (120 * pulse).toInt().coerceIn(20, 200)
            canvas.drawLine(
                cx + cos(ang) * inner, cy + sin(ang) * inner,
                cx + cos(ang) * outer, cy + sin(ang) * outer,
                rayPaint
            )
        }
        particlePaint.style = Paint.Style.FILL
        for (k in 0 until 2) {
            val ang = spin * 1.4f + index + k * 3.1f
            val rr = r * (0.75f + 0.2f * sin(phase * 2.2f + index))
            particlePaint.color = style.layers[(index + k) % style.layers.size].first
            particlePaint.alpha = (110 * pulse).toInt().coerceIn(20, 180)
            canvas.drawCircle(
                cx + cos(ang) * rr, cy + sin(ang) * rr,
                (0.8f + k * 0.5f) * d, particlePaint
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val lay = layout ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                anchor = offsetAt(event.x, event.y)
                dragging = false
                showSelection = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && (abs(event.x - downX) > 12 * d || abs(event.y - downY) > 12 * d)) {
                    dragging = true
                }
                if (dragging && anchor >= 0) {
                    val cur = offsetAt(event.x, event.y)
                    selStart = minOf(anchor, cur)
                    selEnd = maxOf(anchor, cur)
                    onSelectionChanged?.invoke(selStart, selEnd)
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) {
                    val p = paragraphAt(offsetAt(event.x, event.y))
                    selStart = p.first
                    selEnd = p.second
                    onSelectionChanged?.invoke(selStart, selEnd)
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun offsetAt(x: Float, y: Float): Int {
        val lay = layout ?: return 0
        val yy = (y - paddingTop).coerceIn(0f, (lay.height - 1).toFloat())
        val line = lay.getLineForVertical(yy.toInt())
        return lay.getOffsetForHorizontal(line, (x - paddingLeft).coerceAtLeast(0f))
    }
}
