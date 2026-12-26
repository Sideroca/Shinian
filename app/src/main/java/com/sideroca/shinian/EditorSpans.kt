package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputFilter
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.LeadingMarginSpan
import android.text.style.LineHeightSpan
import android.text.style.ParagraphStyle
import android.view.inputmethod.BaseInputConnection

/**
 * 下划线：**画在基线下方一点点**，不再和字形完全相切。
 *
 * 系统 UnderlineSpan 的线位置由字体度量决定，和字身贴得很紧；而 Android 没有
 * 公开的「下划线偏移」参数。所以这里做成一个**不画系统线**的标记 span，
 * 由 [NoteEditText.onDraw] 统一按行绘制（可精确控制 2~3dp 的间距）。
 */
class UnderlineGapSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        // 故意不打开系统下划线：绘制交给 NoteEditText
    }
}

/**
 * 自定义字色。用独立 span（不用系统 ForegroundColorSpan）是为了：
 *  · 能被 RichText 序列化成自己的 "C" 条目；
 *  · 不会和「引用」那层灰色 ForegroundColorSpan 混在一起，互相误删。
 */
class TextColorSpan(val color: Int) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        tp.color = color
    }
}

/**
 * 局部文字透明度：在任意字色（主题默认色 / TextColorSpan / 引用灰）之后乘一层 alpha。
 * 0..255，255=不透明（不保存该 span）。随 RichText 序列化成 "A" 条目。
 */
class TextAlphaSpan(val alpha: Int) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        val a = (tp.color ushr 24) and 0xFF
        val na = (a * alpha.coerceIn(0, 255) / 255f).toInt().coerceIn(0, 255)
        tp.color = (tp.color and 0x00FFFFFF) or (na shl 24)
    }
}

/**
 * 手动「纸底」：给选中的文字/段落画一块 RikkaHub 气泡式纸色圆角底。
 * 颜色和高度比例随笔记格式保存（RichText 的 "PB" 条目），由 NoteEditText 在文字下面自绘。
 */
class PaperBackdropSpan(val color: Int, val heightPct: Int) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        // 不参与 Paint 修改，只作为绘制标记
    }
}

/**
 * 自动纸底排除标记：用户明确让某一段/选区不自动垫纸底（方案①）时挂上。
 * 手动纸底（PaperBackdropSpan）优先；随 RichText 序列化为 "PX"。
 */
class PaperAutoExcludeSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        // 绘制无影响，仅供自动纸底判断
    }
}

/**
 * 引用文字色。单独一种 span，不跟 [TextColorSpan] 抢同一层：
 * 引用是「段落样式」，无论正文原本选了什么字色，引用时都应该是灰色；
 * 去掉引用后，原来的 [TextColorSpan] 还在，字色会自己回来。
 */
class QuoteTextSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        val base = RichText.QUOTE_TEXT
        val a = ((base ushr 24) and 0xFF) * Settings.quoteTextAlphaPct() / 100
        tp.color = (base and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    }
}

/** 自定义样式的删除线标记：由 NoteEditText 统一画（粗细/位置/颜色可在长按卡片里调） */
class StrikeStyleSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        // 不打开系统 STRIKE_THRU；绘制交给 NoteEditText
    }
}

/**
 * 「段落字号」的输入提示：只记录**这一段最后一次用的字号**，不参与排版/绘制。
 *
 * 为什么不用 RelativeSizeSpan 挂在换行符上：
 *  · 两条 RelativeSizeSpan 在同一位置会相乘，字号会突然跳大；
 *  · 换行符是下一段的开始边界，INCLUSIVE/EXCLUSIVE 很容易把下一段也带上。
 * 这个 span 只在用户继续输入时被读出来，然后**只给新插入的字**挂 RelativeSizeSpan。
 *
 * 它会被 RichText 序列化成 "PS"，旧版本读到不认识的条目会跳过（正文不受影响）。
 */
class ParagraphSizeHintSpan(var size: Float = 1f) : ParagraphStyle

/**
 * 格式栏容器：在**任何子按钮**收到 ACTION_DOWN 之前先回调一次。
 *
 * 用途：HyperOS 3 会在手指按到格式栏时先收掉 EditText 选区；按钮自己的
 * OnTouchListener 有时来不及跑。这里在 dispatchTouchEvent 的最外层抢存，
 * 保证「长按选中 → 点 U/B/I/字色」一定作用在原来的选区上。
 */
class FormatRow @JvmOverloads constructor(
    context: android.content.Context,
    attrs: android.util.AttributeSet? = null
) : android.widget.LinearLayout(context, attrs) {
    var onAnyDown: (() -> Unit)? = null
    /** 在按钮区停一小会儿（~220ms）后往上滑：拉起第 2 排按钮抽屉 */
    var onPullUp: (() -> Unit)? = null
    /** 同样的停留后往下滑：收起抽屉 */
    var onPullDown: (() -> Unit)? = null

    private val pullHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val pullSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var pullDownX = 0f
    private var pullDownY = 0f
    private var pullArmed = false
    private var pullConsumed = false
    private var pullArmRunnable: Runnable? = null

    private fun cancelPullArm() {
        pullArmRunnable?.let { pullHandler.removeCallbacks(it) }
        pullArmRunnable = null
        pullArmed = false
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            onAnyDown?.invoke()
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onInterceptTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                pullDownX = ev.rawX
                pullDownY = ev.rawY
                pullConsumed = false
                cancelPullArm()
                // 不再等 220ms：按住任意底部按钮直接往上滑就能立即拉起抽屉；
                // 完全不移动地长按 → 松手才弹按钮详情卡片。
                pullArmed = true
                return false
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (pullConsumed) return true
                val dx = kotlin.math.abs(ev.rawX - pullDownX)
                val up = pullDownY - ev.rawY
                val threshold = 20f * resources.displayMetrics.density
                if (pullArmed) {
                    if (up > threshold && up > dx * 1.2f && onPullUp != null) {
                        pullConsumed = true
                        pullArmed = false
                        onPullUp?.invoke()
                        return true
                    }
                    if (-up > threshold && -up > dx * 1.2f && onPullDown != null) {
                        pullConsumed = true
                        pullArmed = false
                        onPullDown?.invoke()
                        return true
                    }
                    if (dx > threshold && dx > kotlin.math.abs(up) * 1.2f) pullArmed = false
                }
                return false
            }
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL -> {
                val consumed = pullConsumed
                pullConsumed = false
                cancelPullArm()
                if (consumed) return true
            }
        }
        return false
    }

    override fun onTouchEvent(ev: android.view.MotionEvent): Boolean {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL -> {
                val consumed = pullConsumed
                pullConsumed = false
                cancelPullArm()
                if (consumed) return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (pullConsumed) return true
            }
        }
        return super.onTouchEvent(ev)
    }
}

/**
 * 长横线（「—」按钮）的纯数学：第一下 1/3 屏、第二下续接、第三下补满。
 * 抽出来是为了单元测试能直接验证「两下相接 / 三下满屏 / 不超屏」。
 */
object DividerMath {
    /** 一屏能放多少个横线字符（至少 6 个，避免极窄屏算成 0） */
    fun fullCols(contentWidthPx: Float, dashWidthPx: Float): Int =
        (contentWidthPx / dashWidthPx.coerceAtLeast(0.01f)).toInt().coerceAtLeast(6)

    /** 单次新增的「约 1/3 屏」 */
    fun unit(fullCols: Int): Int = (fullCols / 3).coerceAtLeast(4)

    /**
     * 已有 [have] 个横线时，这一次该加多少个。
     * 返回 0 = 已经铺满，不再增长。
     */
    fun addCount(have: Int, fullCols: Int): Int {
        if (have >= fullCols) return 0
        val u = unit(fullCols)
        val remain = fullCols - have
        // 第三下（剩下不到 1.5 个 unit）直接把右边补完
        return if (remain <= u + 2) remain else minOf(u, remain)
    }
}

/** 引用左侧的竖条 + 一点点留白；颜色固定灰，不跟随字色。 */
class QuoteBarSpan(private val widthPx: Int, private val color: Int) : LeadingMarginSpan {
    private val density: Float get() = android.content.res.Resources.getSystem().displayMetrics.density
    override fun getLeadingMargin(first: Boolean): Int = (Settings.quoteGapDp() * density).toInt()
    override fun drawLeadingMargin(
        c: Canvas?, p: Paint?, x: Int, dir: Int, top: Int, baseline: Int,
        bottom: Int, text: CharSequence?, start: Int, end: Int, first: Boolean, layout: Layout?
    ) {
        if (first && c != null && p != null) {
            val oldStyle = p.style
            val oldColor = p.color
            val oldStroke = p.strokeWidth
            val w = (Settings.quoteBarWidthDp() * density).coerceAtLeast(1f)
            val pref = Settings.quoteBarColor()
            val c0 = if (pref == 0) color else (0xFF000000.toInt() or (pref and 0x00FFFFFF))
            p.style = Paint.Style.FILL
            p.color = c0
            // 圆角竖条：比直角更接近小米笔记的引用块
            val r = w / 2f
            c.drawRoundRect(
                x.toFloat(), top.toFloat() + 1f,
                (x + w), bottom.toFloat() - 1f,
                r, r, p
            )
            p.style = oldStyle
            p.color = oldColor
            p.strokeWidth = oldStroke
        }
    }
}

/**
 * 可调倾斜的斜体。用独立 span 记录 skew，滑条才能继续调同一个选区。
 * 旧笔记里的 StyleSpan(ITALIC) 仍按原样读取。
 */
class ItalicSpan(var skew: Float = 0.28f) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        tp.typeface = android.graphics.Typeface.create(
            tp.typeface ?: android.graphics.Typeface.DEFAULT,
            android.graphics.Typeface.ITALIC
        )
        tp.textSkewX = -skew.coerceIn(0f, 0.8f)
    }
}

/**
 * 段落间距：挂在换行符上，让「回车」处的空行高度可调。
 *
 * 为什么挂在 `\n` 上：`LineHeightSpan` 增加的是**这一行**的高度，
 * 而换行符属于上一段的最后一行 —— 所以只会拉开段落之间，不会影响段内行距。
 */
class ParagraphGapSpan(var extra: Int) : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence?, start: Int, end: Int, spanstartv: Int, v: Int,
        fm: android.graphics.Paint.FontMetricsInt
    ) {
        if (extra > 0) {
            fm.descent += extra
            fm.bottom += extra
        } else if (extra < 0) {
            // 不能把行高压到 0 以下：至少给字形留出 ascent..descent 的空间
            val minBottom = fm.ascent + (fm.descent - fm.ascent).coerceAtLeast(1)
            fm.descent = (fm.descent + extra).coerceAtLeast(fm.ascent + 1)
            fm.bottom = (fm.bottom + extra).coerceAtLeast(minBottom)
        }
    }
}

/**
 * 输入时的「排版小习惯」：
 *
 *  · 数字左右各留一个空格：`我3个` → `我 3 个`（连续数字算一个整体，`3.14` 也算一个）
 *  · 感叹号前必须有一个空格：`我!` → `我 !`，`我!!` → `我 ! !`
 *
 * 做成 [InputFilter] 而不是 TextWatcher：filter 在**文字真正落进 Editable 之前**
 * 就改好，光标天然停在正确位置，不会出现「先插入再挪光标」的闪动。
 *
 * 只在**用户输入/粘贴**时生效，不会回头改写已经写好的旧笔记。
 */
class AutoSpaceFilter(private val enabled: () -> Boolean = { true }) : InputFilter {

    override fun filter(
        source: CharSequence?, start: Int, end: Int,
        dest: Spanned?, dstart: Int, dend: Int
    ): CharSequence? {
        if (!enabled()) return null
        if (source == null || dest == null || end <= start) return null
        val raw = source.subSequence(start, end)
        if (raw.isEmpty()) return null
        // ★ 粘贴/批量插入不套用「打字小习惯」。
        //   旧实现连粘贴也跑数字/感叹号规则，会把 AI 文本里的每个数字两边都塞空格，
        //   看起来就是“奇怪的空格”。这里按长度/换行判断：正常单字输入不受影响。
        if (raw.length > 12 || raw.indexOf('\n') >= 0) return null
        // 输入法拼写中（有 composing span）：只跳过**含拉丁字母**的拼音串，
        // 不要把空格习惯也一起跳掉。Gboard / HyperOS 输入法给数字、感叹号
        // 也可能带 composing span，旧写法会让「3」「!」完全不补空格。
        if (source is Spanned) {
            val comp = (source as? Spannable)?.let {
                BaseInputConnection.getComposingSpanStart(it)
            } ?: -1
            if (comp >= 0) {
                val hasLatin = raw.any { c ->
                    c.isLetter() && c.code !in 0x3040..0x30FF &&
                        c.code !in 0x3400..0x9FFF && c.code !in 0xAC00..0xD7AF
                }
                if (hasLatin) return null
            }
        }

        val out = SpannableStringBuilder(raw)
        var changed = false

        // ── 1. 感叹号：前面补一个空格（行首/已有空白除外） ──
        // 从后往前插，避免位置偏移；连续两个 !! 会各补一个。
        for (i in out.length - 1 downTo 0) {
            val c = out[i]
            if (c != '!' && c != '！') continue
            val prev = if (i > 0) out[i - 1] else if (dstart > 0) dest[dstart - 1] else '\n'
            if (!prev.isWhitespace() && prev != '\n') {
                out.insert(i, " ")
                changed = true
            }
        }

        // ── 2. 数字左右各留空格 ──
        // 先处理「插入内容与上下文之间」的边界，再处理插入内容内部的数字串。
        val before = if (dstart > 0) dest[dstart - 1] else '\n'
        val after = if (dend < dest.length) dest[dend] else '\n'
        val first = if (out.isNotEmpty()) out[0] else '\n'
        val last = if (out.isNotEmpty()) out[out.length - 1] else '\n'

        // 插入内容以数字开头，而左边是文字（不是数字/连接符）→ 前面补空格
        if (isDigit(first) && needsSpaceBetween(before, first, dest, dstart, true)) {
            out.insert(0, " ")
            changed = true
        }
        // 插入内容以文字开头，而左边是数字 → 前面补空格（在数字后继续写汉字）
        if (isWord(first) && isDigit(before) && !isDigit(last)) {
            out.insert(0, " ")
            changed = true
        }
        // 插入内容以数字结尾，而右边是文字 → 后面补空格
        if (isDigit(last) && needsSpaceBetween(last, after, dest, dstart + (out.length), false)) {
            out.append(" ")
            changed = true
        }
        // 插入内容以文字结尾，而左边……不对，是右边紧接数字 → 后面补空格
        if (isWord(last) && isDigit(after)) {
            out.append(" ")
            changed = true
        }

        // 插入内容内部的数字串：在前后补空格
        var i = 0
        while (i < out.length) {
            if (!isDigit(out[i])) {
                i++
                continue
            }
            var j = i
            while (j < out.length && isNumberChar(out[j])) j++
            val left = if (i > 0) out[i - 1] else '\n'
            val right = if (j < out.length) out[j] else '\n'
            if (i > 0 && needsSpaceBetween(left, out[i], null, 0, true)) {
                out.insert(i, " ")
                changed = true
                i++
                j++
            }
            if (j < out.length && needsSpaceBetween(out[j - 1], right, null, 0, false)) {
                out.insert(j, " ")
                changed = true
                j++
            }
            i = j
        }

        // 没有改动就返回 null（让系统走原路径，保留原有 span 行为）
        return if (changed) out else null
    }

    private fun isDigit(c: Char): Boolean =
        c in '0'..'9' || c in '０'..'９'

    /** 数字内部字符：小数点/千分位/冒号/斜杠/负号，只在两边都是数字时才并进同一串 */
    private fun isNumberChar(c: Char): Boolean =
        isDigit(c) || c == '.' || c == '，' || c == ',' || c == ':' || c == '：' ||
            c == '/' || c == '-' || c == '－'

    private fun isWord(c: Char): Boolean {
        if (c.isWhitespace() || c == '\n') return false
        if (isDigit(c)) return false
        if (c.isLetter()) return true
        // 汉字、假名、韩文等：isLetter() 已经覆盖大部分；这里补上 CJK 标点之外的文字区
        return c.code in 0x3040..0x30FF || c.code in 0x3400..0x9FFF ||
            c.code in 0xAC00..0xD7AF
    }

    /** 标点/括号/引号等：这些旁边不自动加空格（否则会变成「3 ，」） */
    private fun isPunctuation(c: Char): Boolean {
        if (c.isWhitespace() || c == '\n') return true
        if (isDigit(c)) return false
        if (isWord(c)) return false
        if (c == '!' || c == '！') return true
        return true
    }

    /**
     * 两个字符之间要不要空格。
     *
     * @param leftIsInserted 左侧字符是否来自「刚插入的内容」
     * @param atLeftBoundary 是否是插入内容的左边界（需要看 dest 里更早的字符判断小数点）
     */
    private fun needsSpaceBetween(
        a: Char, b: Char, dest: Spanned?, at: Int, atLeftBoundary: Boolean
    ): Boolean {
        if (a == '\n' || b == '\n') return false
        if (a.isWhitespace() || b.isWhitespace()) return false
        if (isDigit(a) && isDigit(b)) return false
        if (isDigit(a) && isNumberChar(b)) return false
        if (isNumberChar(a) && isDigit(b)) {
            // `3.` + `1`：如果小数点在数字后面，继续算同一个数
            if (atLeftBoundary && dest != null && at > 0) {
                var k = at - 1
                if (k >= 0 && isNumberChar(dest[k])) k--
                if (k >= 0 && isDigit(dest[k])) return false
            }
            return false
        }
        if (isPunctuation(a) || isPunctuation(b)) return false
        return true
    }
}

class ShadowSpan : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        val d = android.content.res.Resources.getSystem().displayMetrics.density
        val rgb = Settings.shadowColor() and 0x00FFFFFF
        val alpha = (Settings.shadowAlpha().coerceIn(0, 100) * 255 / 100) shl 24
        tp.setShadowLayer(
            Settings.shadowRadiusDp() * d,
            Settings.shadowDxDp() * d,
            Settings.shadowDyDp() * d,
            rgb or alpha
        )
    }
}

/** 线条加粗：保持原字面宽度，只加描边厚度；weight 约 1.0–1.6。 */
class BoldSpan(var weight: Float = 1f) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        // ★ 不换 BOLD 字面：BOLD 会把字面变宽、整体面积变大。
        //   这里保留原字面，只把笔画描粗。
        tp.isFakeBoldText = false
        tp.style = android.graphics.Paint.Style.FILL_AND_STROKE
        tp.strokeWidth = (tp.textSize * (0.045f + 0.030f * weight.coerceIn(0f, 1.8f)))
            .coerceAtLeast(0.4f)
    }
}
