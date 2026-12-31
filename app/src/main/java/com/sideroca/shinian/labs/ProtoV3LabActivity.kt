package com.sideroca.shinian.labs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.proto.Article
import com.sideroca.shinian.core.proto.BlockId
import com.sideroca.shinian.core.proto.CaretPos
import com.sideroca.shinian.core.proto.EditorSession
import com.sideroca.shinian.core.proto.Hit
import com.sideroca.shinian.core.proto.Layout
import com.sideroca.shinian.core.proto.LayoutConfig
import com.sideroca.shinian.core.proto.MediaBlock
import com.sideroca.shinian.core.proto.MediaPlacement
import com.sideroca.shinian.core.proto.Paragraph
import com.sideroca.shinian.core.proto.Point
import com.sideroca.shinian.core.proto.ShapeKind
import com.sideroca.shinian.core.proto.TextFlow

/**
 * 实验室·v3 排版原型（纯 JVM 原型的 Android 试玩壳）。
 * 不接旧编辑器数据/存储；只验证最难场景：左右独立段、段中插媒体、回车、点击、面积、重叠/形状占位。
 */
class ProtoV3LabActivity : AppCompatActivity() {
    private lateinit var view: ProtoV3View
    private lateinit var status: TextView
    private var mediaSeq = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val d = resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(247, 244, 238))
        }
        status = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.rgb(60, 55, 48))
            setPadding(dp(12f), dp(10f), dp(12f), dp(6f))
            setTextIsSelectable(false)
        }
        root.addView(status)
        view = ProtoV3View(this)
        root.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6f), dp(4f), dp(6f), dp(8f))
        }
        fun addBtn(label: String, click: () -> Unit) {
            bar.addView(Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                setOnClickListener { click() }
            })
        }
        addBtn("插入媒体") {
            if (view.session?.caret == null && view.session?.virtualCaret == null) {
                toast("先点击屏幕定位光标")
            } else {
                val ok = view.session?.insertMedia(BlockId("m_${mediaSeq++}"), 90f * d, 60f * d, ShapeKind.RECT, emptyList(), TextFlow.RECT) ?: false
                if (ok) { view.refresh(); toast("已插入媒体") } else toast("插入失败（先点击有效位置）")
            }
        }
        addBtn("删最后媒体") {
            val s = view.session ?: return@addBtn
            val last = s.article.media.lastOrNull() ?: return@addBtn toast("没有媒体")
            s.deleteMedia(last.id); view.refresh(); toast("已删除")
        }
        addBtn("缩小") {
            val s = view.session ?: return@addBtn
            val last = s.article.media.lastOrNull() ?: return@addBtn toast("没有媒体")
            s.scaleMedia(last.id, 0.8f); view.refresh()
        }
        addBtn("放大") {
            val s = view.session ?: return@addBtn
            val last = s.article.media.lastOrNull() ?: return@addBtn toast("没有媒体")
            s.scaleMedia(last.id, 1.25f); view.refresh()
        }
        addBtn("撤销") { view.session?.undo(); view.refresh() }
        addBtn("重做") { view.session?.redo(); view.refresh() }
        addBtn("复制文本") {
            val text = view.session?.copyAllText().orEmpty()
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("v3", text))
            toast("已复制：${text.replace("\n", " / ").take(40)}")
        }
        addBtn("重置") { view.reset(); refreshStatus() }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(bar) })
        setContentView(root)
        view.onSessionChanged = { refreshStatus() }
        view.requestFocus()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun refreshStatus() {
        val s = view.session
        if (s == null) { status.text = "初始化中…"; return }
        val caret = s.caret?.let { "${it.blockId.v}@${it.offset}" }
            ?: s.virtualCaret?.let { "虚拟(${it.point.x.toInt()},${it.point.y.toInt()})" } ?: "无"
        status.text = "段落 ${s.article.paragraphs.size} · 媒体 ${s.article.media.size} · 光标 $caret\n" +
            "复制顺序：" + s.copyAllText().replace("\n", " ⏎ ").take(80)
    }

    inner class ProtoV3View(context: Context) : View(context) {
        var session: EditorSession? = null
        var onSessionChanged: (() -> Unit)? = null
        private val d = resources.displayMetrics.density
        private val pad = 14f * d
        private var baseFontPx = 16f * d
        private var cfg: LayoutConfig? = null
        private var lastWidth = -1
        private var composing = ""
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(35, 32, 28) }
        private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val caretPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(180, 50, 40); strokeWidth = 2.4f * d }
        private val mediaFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(214, 209, 199) }
        private val mediaStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(140, 133, 122); style = Paint.Style.STROKE; strokeWidth = 1.2f * d }
        private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(170, 170, 170) }

        init {
            isFocusable = true
            isFocusableInTouchMode = true
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && w != lastWidth) {
                lastWidth = w
                val cw = (w - pad * 2).coerceAtLeast(80f)
                val newCfg = buildConfig(cw)
                cfg = newCfg
                val old = session
                session = if (old == null) EditorSession(buildInitialArticle(cw), newCfg)
                else EditorSession(old.article, newCfg, old.caret).also { it.virtualCaret = old.virtualCaret }
                refresh()
            }
        }

        private fun buildInitialArticle(cw: Float): Article {
            val mediaW = cw * 0.26f
            val mediaH = 110f * d
            val mediaX = (cw - mediaW) / 2f
            val media = MediaBlock(
                BlockId("video"),
                MediaPlacement(mediaX, 8f * d, mediaW, mediaH)
            )
            val left = Paragraph(BlockId("p_left"), "左边区域第一行写一半", hint = Point(0f, 0f))
            val right = Paragraph(BlockId("p_right"), "右边区域写点字", hint = Point(cw - 1f, 0f))
            return Article(listOf(left, right), listOf(media))
        }

        private fun buildConfig(cw: Float): LayoutConfig {
            measurePaint.typeface = textPaint.typeface
            return LayoutConfig(
                contentWidth = cw,
                baseFontPx = baseFontPx,
                textGap = 4f * d,
                minTextWidth = baseFontPx * 0.7f,
                lineSpacing = 2f * d,
                measureChar = { ch, fs ->
                    measurePaint.textSize = fs
                    measurePaint.measureText(ch.toString())
                },
                measureVertical = { fs ->
                    measurePaint.textSize = fs
                    val fm = measurePaint.fontMetrics
                    (-fm.ascent) to fm.descent
                }
            )
        }

        fun reset() {
            val cw = (width - pad * 2).coerceAtLeast(80f)
            val newCfg = buildConfig(cw)
            session = EditorSession(buildInitialArticle(cw), newCfg)
            composing = ""
            refresh()
        }

        fun refresh() {
            invalidate()
            onSessionChanged?.invoke()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val s = session ?: return
            val layout = s.layout
            canvas.save()
            canvas.translate(pad, pad)
            // 内容区参考边线
            canvas.drawLine(0f, 0f, layout.config.contentWidth, 0f, hintPaint)
            // 媒体
            for (pm in layout.media) {
                val pl = pm.block.placement
                canvas.drawRect(pl.x, pl.y, pl.x + pl.w, pl.y + pl.h, mediaFill)
                canvas.drawRect(pl.x, pl.y, pl.x + pl.w, pl.y + pl.h, mediaStroke)
                textPaint.textSize = 12f * d
                textPaint.color = Color.rgb(110, 104, 95)
                canvas.drawText("媒体占位", pl.x + 8f * d, pl.y + 20f * d, textPaint)
                textPaint.color = Color.rgb(35, 32, 28)
            }
            // 文字
            for (line in layout.lines) {
                for (seg in line.segments) {
                    val p = layout.article.paragraphs.firstOrNull { it.id == seg.blockId } ?: continue
                    for (g in seg.glyphs) {
                        if (g.from >= p.text.length || g.to > p.text.length) continue
                        textPaint.textSize = baseFontPx * g.scale
                        textPaint.color = if (g.hang) Color.rgb(160, 80, 40) else Color.rgb(35, 32, 28)
                        canvas.drawText(p.text.substring(g.from, g.to), g.x, line.baseline, textPaint)
                    }
                }
            }
            // 组合输入占位（简化：画在光标后）
            val caret = s.caret
            if (caret != null) {
                val slot = layout.resolveCaret(caret)
                if (slot != null) {
                    canvas.drawLine(slot.x, slot.top, slot.x, slot.bottom, caretPaint)
                    if (composing.isNotEmpty()) {
                        textPaint.textSize = baseFontPx
                        textPaint.color = Color.rgb(40, 100, 160)
                        canvas.drawText(composing, slot.x + 2f * d, slot.bottom - 2f * d, textPaint)
                    }
                }
            } else {
                val v = s.virtualCaret
                if (v != null) {
                    canvas.drawLine(v.point.x, v.point.y, v.point.x, v.point.y + baseFontPx, caretPaint)
                }
            }
            canvas.restore()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action == MotionEvent.ACTION_UP) {
                val s = session
                if (s != null) {
                    requestFocus()
                    val lx = (event.x - pad).coerceIn(0f, (width - pad * 2).coerceAtLeast(1f))
                    val ly = (event.y - pad).coerceAtLeast(0f)
                    val hit = s.click(lx, ly)
                    if (hit is Hit.Media) toast("点到媒体：${hit.id.v}（原型只做占位）")
                    refresh()
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                }
                performClick()
                return true
            }
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        override fun onCheckIsTextEditor(): Boolean = true

        override fun onCreateInputConnection(outAttrs: EditorInfo): android.view.inputmethod.InputConnection? {
            outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION
            return object : BaseInputConnection(this@ProtoV3View, false) {
                override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    val raw = text?.toString().orEmpty()
                    composing = ""
                    val s = session ?: return true
                    if (raw.contains('\n')) {
                        val parts = raw.split('\n')
                        for ((i, part) in parts.withIndex()) {
                            if (part.isNotEmpty()) s.insertText(part)
                            if (i < parts.size - 1) s.enter()
                        }
                    } else if (raw.isNotEmpty()) {
                        s.insertText(raw)
                    }
                    refresh()
                    return true
                }

                override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                    composing = text?.toString().orEmpty()
                    invalidate()
                    return true
                }

                override fun finishComposingText(): Boolean {
                    if (composing.isNotEmpty()) {
                        val c = composing
                        composing = ""
                        session?.insertText(c)
                        refresh()
                    } else invalidate()
                    return true
                }

                override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                    val s = session ?: return true
                    repeat(beforeLength.coerceAtMost(8)) { s.deleteBackward() }
                    refresh()
                    return true
                }

                override fun sendKeyEvent(event: android.view.KeyEvent?): Boolean {
                    if (event == null || event.action != android.view.KeyEvent.ACTION_DOWN) return false
                    return when (event.keyCode) {
                        android.view.KeyEvent.KEYCODE_DEL -> { session?.deleteBackward(); refresh(); true }
                        android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            session?.enter(); refresh(); true
                        }
                        else -> false
                    }
                }
            }
        }
    }
}
