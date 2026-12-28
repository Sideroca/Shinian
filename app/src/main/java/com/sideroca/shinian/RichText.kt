package com.sideroca.shinian

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import org.json.JSONArray
import org.json.JSONObject
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.ArticlePlainText

/** 富文本序列化：文字 + 格式（加粗/斜体/下划线/删除线/阴影/字号/引用）<-> JSON */
object RichText {

    /** 折叠占位字符（Unicode 私有区，正常文字里不会出现）。渲染由 [FoldSpan] 接管。 */
    const val FOLD_MARK: Char = '\uE000'
    /** 公式占位字符。渲染由 [MathSpan] 接管。 */
    const val MATH_MARK: Char = '\uE001'

    fun fromPlain(text: String): String = toJson(SpannableStringBuilder(text), 1f)

    /**
     * 把折叠的内容**展开**（折叠只是"视图"）。
     *
     * ⚠️ **一处定义、四处使用**：`plain()`（摘要/搜索片段/分享）、`Doc.decode()`（版式预览）、
     * 以后的导出、以及任何"要全文"的地方都走这里。
     * 不这样做的话，版式预览会把占位字符画成一个**豆腐块**。
     */
    fun expanded(rawText: String, spans: JSONArray?): String {
        if (spans == null || rawText.indexOf(FOLD_MARK) < 0) return rawText
        var t = rawText
        val list = ArrayList<Pair<Int, String>>()
        for (i in 0 until spans.length()) {
            val e = spans.optJSONArray(i) ?: continue
            if (e.optString(0) != "FOLD") continue
            val st = e.optInt(1, -1)
            if (st in t.indices && t[st] == FOLD_MARK) list.add(st to foldTextOf(e))
        }
        // 从后往前换：否则前面的替换会让后面的偏移失效
        list.sortedByDescending { it.first }.forEach { pair ->
            t = t.substring(0, pair.first) + pair.second + t.substring(pair.first + 1)
        }
        return t
    }

    /** 摘要/预览用：折叠内容展开，公式占位符还原成 $...$ / $$...$$ 源码 */
    fun expandedAll(rawText: String, spans: JSONArray?): String {
        if (spans == null) return rawText
        if (rawText.indexOf(FOLD_MARK) < 0 && rawText.indexOf(MATH_MARK) < 0) return rawText
        val reps = ArrayList<Pair<Int, String>>()
        for (i in 0 until spans.length()) {
            val e = spans.optJSONArray(i) ?: continue
            val st = e.optInt(1, -1)
            if (st !in rawText.indices) continue
            when (e.optString(0)) {
                "FOLD" -> if (rawText[st] == FOLD_MARK) reps.add(st to foldTextOf(e))
                "MATH" -> if (rawText[st] == MATH_MARK) {
                    val tex = e.optString(3)
                    val disp = e.optInt(4, 0) == 1
                    reps.add(st to if (disp) " $$" + tex + "$$ " else " $" + tex + "$ ")
                }
            }
        }
        var t = rawText
        reps.sortedByDescending { it.first }.forEach { (at, s) ->
            if (at in t.indices) t = t.substring(0, at) + s + t.substring(at + 1)
        }
        return t
    }

    /**
     * 纯文本（摘要 / 搜索片段 / 分享用）。**折叠的内容会被展开** —— 折叠只是"视图"，导出要完整。
     */
    fun plain(json: String): String {
        // 空正文不是“格式错误”：直接返回空串，别在自动备份/首页摘要里刷异常堆栈
        if (json.isBlank()) return ""
        return try {
            val j = JSONObject(json)
            // 新编辑器保存的是 v2 Article JSON：首页摘要/搜索/分享统一从这里还原纯文本。
            if (j.optInt("formatVersion", 0) >= ArticleCodec.FORMAT_VERSION) {
                ArticleCodec.decode(json)?.let { return ArticlePlainText.plain(it) }
            }
            expandedAll(j.optString("t", ""), j.optJSONArray("s")).replace("\uFFFC", "［图片］")
        } catch (e: Exception) {
            // 摘要层也不能静默变空：至少退回原始文本，别让首页/搜索看起来“笔记没了”
            Logs.e("RichText", e, "plain() 解析失败，回退原始文本")
            rawText(json)
        }
    }

    fun toJson(text: CharSequence, density: Float): String {
        val j = JSONObject()
        j.put("t", text.toString())
        val arr = JSONArray()
        if (text is Spanned) {
            val spans = text.getSpans(0, text.length, Any::class.java)
            for (s in spans) {
                val st = text.getSpanStart(s)
                val en = text.getSpanEnd(s)
                if (st < 0 || en <= st) continue
                when (s) {
                    is BoldSpan -> arr.put(entry("B", st, en, s.weight))
                    is StyleSpan -> when (s.style) {
                        Typeface.BOLD -> arr.put(entry("B", st, en, 1f))
                        Typeface.ITALIC -> arr.put(entry("I", st, en, 0f))
                    }
                    is ItalicSpan -> arr.put(entry("IT", st, en, s.skew))
                    is UnderlineSpan -> arr.put(entry("U", st, en, 0f))
                    is UnderlineGapSpan -> arr.put(entry("U", st, en, 0f))
                    is StrikeStyleSpan, is StrikethroughSpan -> arr.put(entry("S", st, en, 0f))
                    is ShadowSpan -> arr.put(entry("SH", st, en, 0f))
                    is RelativeSizeSpan -> arr.put(entry("SZ", st, en, s.sizeChange))
                    is TextColorSpan -> arr.put(colorEntry("C", st, en, s.color))
                    is TextAlphaSpan -> arr.put(colorEntry("A", st, en, s.alpha))
                    is PaperBackdropSpan -> arr.put(paperEntry(st, en, s.color, s.heightPct))
                    is PaperAutoExcludeSpan -> arr.put(entry("PX", st, en, 0f))
                    // QuoteTextSpan 是 QuoteBarSpan 的「颜色搭档」，只写一条 Q；
                    // 否则读回来会变成两层引用。
                    is QuoteBarSpan -> arr.put(entry("Q", st, en, 0f))
                    is ParagraphSizeHintSpan -> arr.put(entry("PS", st, en, s.size))
                    is RichImageSpan -> arr.put(imgEntry(st, en, s.widthPx, s.path, s.mode, s.lines, s.flowX(), s.flowY(), s.flowHasExplicitPlacement(), s.flowShape(), s.flowShapeRadius()))
                    is FlowGifSpan -> arr.put(gifEntry("GIF", st, en, s.widthPx, s.path, s.mode, s.lines, s.flowX(), s.flowY(), s.flowHasExplicitPlacement(), s.flowShape(), s.flowShapeRadius()))
                    is FlowVideoSpan -> arr.put(videoEntry(st, en, s.widthPx, s.path, s.mode, s.lines, s.rotationOffsetDeg(), s.baseRotationDeg(), s.flowX(), s.flowY(), s.flowHasExplicitPlacement(), s.flowShape(), s.flowShapeRadius()))
                    is FoldSpan -> arr.put(foldEntry(st, en, toJson(s.hidden, density), s.title))
                    is MathSpan -> arr.put(mathEntry(st, en, s.latex, s.display))
                    is NoteLinkSpan -> arr.put(linkEntry(st, en, s.targetId, s.label))
                    is FlowAudioSpan -> arr.put(audioEntry(st, en, s.path, s.title, s.durationMs))
                }
            }
        }
        j.put("s", arr)
        return j.toString()
    }

    /**
     * 图片条目：[ "IMG", start, end, 宽度px, 路径, 排布方式, 高度(行) ]
     *
     * ★ 后两项是**后加的**，且**就挂在 span 上**——所以它天然跟着文字走，
     *   用户插入/删除/移动图片都不会让元数据错位（如果另存一个 blocks 数组，就会失步）。
     * 旧数据只有前 5 项 → 读取时按默认值兜底，**完全无感兼容**。
     */
    private fun appendPlacement(a: JSONArray, x: Float, y: Float, has: Boolean, shape: String, radius: Float) {
        a.put(if (has) x.toDouble() else -1.0)
        a.put(if (has) y.toDouble() else -1.0)
        a.put(shape)
        a.put(radius.toDouble())
    }

    private fun gifEntry(kind: String, start: Int, end: Int, w: Int, path: String, mode: String, lines: Float,
                         x: Float = 0f, y: Float = 0f, hasPos: Boolean = false, shape: String = MediaShape.RECT, radius: Float = 0f): JSONArray {
        val a = JSONArray()
        a.put(kind)
        a.put(start)
        a.put(end)
        a.put(w)
        a.put(path)
        a.put(mode)
        a.put(lines.toDouble())
        appendPlacement(a, x, y, hasPos, shape, radius)
        return a
    }

    private fun videoEntry(start: Int, end: Int, w: Int, path: String, mode: String, lines: Float, rotationOffset: Int, baseRotation: Int,
                           x: Float = 0f, y: Float = 0f, hasPos: Boolean = false, shape: String = MediaShape.RECT, radius: Float = 0f): JSONArray {
        val a = JSONArray()
        a.put("VIDEO")
        a.put(start); a.put(end); a.put(w); a.put(path); a.put(mode); a.put(lines.toDouble())
        a.put(rotationOffset)
        a.put(baseRotation)
        appendPlacement(a, x, y, hasPos, shape, radius)
        return a
    }

    private fun imgEntry(start: Int, end: Int, w: Int, path: String, mode: String, lines: Float,
                         x: Float = 0f, y: Float = 0f, hasPos: Boolean = false, shape: String = MediaShape.RECT, radius: Float = 0f): JSONArray {
        val a = JSONArray()
        a.put("IMG")
        a.put(start); a.put(end); a.put(w); a.put(path); a.put(mode); a.put(lines.toDouble())
        appendPlacement(a, x, y, hasPos, shape, radius)
        return a
    }

    /**
     * 折叠条目：[ "FOLD", start, end, **被折内容的富文本 JSON** ]
     *
     * ★ 第 4 项存的是**嵌套的富文本 JSON**（`{"t":…,"s":[…]}`），不是纯文本 ——
     *   因为折起来的内容里可能有图片。只存文字的话，展开后图片会变成 U+FFFC 占位符。
     *   旧数据（纯文本）仍能读：解析时看它是不是以 `{` 开头。
     *
     * 另外，原文也仍然**挂在 span 上**（FoldSpan.hidden），所以它跟着文字走、不会错位。
     */
    /** 公式条目：[ "MATH", start, end, latex, display(0/1) ] */
    private fun audioEntry(start: Int, end: Int, path: String, title: String, durationMs: Long): JSONArray {
        val a = JSONArray()
        a.put("AUDIO"); a.put(start); a.put(end); a.put(path); a.put(title); a.put(durationMs)
        return a
    }

    private fun linkEntry(start: Int, end: Int, targetId: Long, label: String): JSONArray {
        val a = JSONArray()
        a.put("LINK"); a.put(start); a.put(end); a.put(targetId); a.put(label)
        return a
    }

    private fun mathEntry(start: Int, end: Int, latex: String, display: Boolean): JSONArray {
        val a = JSONArray()
        a.put("MATH")
        a.put(start)
        a.put(end)
        a.put(latex)
        a.put(if (display) 1 else 0)
        return a
    }

    private fun foldEntry(start: Int, end: Int, innerJson: String, title: String): JSONArray {
        val a = JSONArray()
        a.put("FOLD")
        a.put(start)
        a.put(end)
        a.put(innerJson)
        // 第 5 项：用户自定义折叠标题（旧数据没有 → 空串 = 自动显示隐藏内容首行）
        if (title.isNotEmpty()) a.put(title) else a.put("")
        return a
    }

    /**
     * 折叠条目里存的可能是「富文本 JSON」（新）也可能是「纯文本」（旧）。
     * 这个函数**只要文字** —— 摘要 / 搜索片段 / 版式预览用。
     */
    private fun foldTextOf(entry: JSONArray): String {
        val v = entry.optString(3, "")
        if (!v.trimStart().startsWith("{")) return v
        return try {
            JSONObject(v).optString("t", "")
        } catch (e: Exception) {
            v
        }
    }

    private fun entry(type: String, start: Int, end: Int, arg: Float): JSONArray {        val a = JSONArray()
        a.put(type)
        a.put(start)
        a.put(end)
        a.put(arg.toDouble())
        return a
    }

    /** 颜色条目：[ "C", start, end, ARGB 整数 ] —— 颜色不能走 Float，会丢精度 */
    private fun colorEntry(type: String, start: Int, end: Int, color: Int): JSONArray {
        val a = JSONArray()
        a.put(type)
        a.put(start)
        a.put(end)
        a.put(color)
        return a
    }

    /** 手动画的纸底条目：[ "PB", start, end, 颜色, 高度% ] */
    private fun paperEntry(start: Int, end: Int, color: Int, heightPct: Int): JSONArray {
        val a = JSONArray()
        a.put("PB")
        a.put(start)
        a.put(end)
        a.put(color)
        a.put(heightPct)
        return a
    }

    /**
     * 解析正文 JSON。**null 只表示 JSON 本身解析失败**；
     * 合法的空正文（"" 或 {"t":"","s":[]}）返回空 Spannable，不算错误。
     */
    fun fromJsonOrNull(c: Context, json: String, density: Float): CharSequence? {
        if (json.isBlank()) return SpannableStringBuilder("")
        val j = try {
            JSONObject(json)
        } catch (e: Exception) {
            Logs.e("RichText", e, "正文 JSON 解析失败")
            return null
        }

        // ★ 关键：先无条件取回正文文字。后面的 span 哪怕有一条坏掉，
        //   也绝不能把整篇文字丢掉 —— 旧实现 catch 后返回空串，用户会看到“笔记突然空了”。
        val sb = SpannableStringBuilder(j.optString("t", ""))
        val arr = j.optJSONArray("s") ?: return sb
        for (i in 0 until arr.length()) {
            try {
                val e = arr.optJSONArray(i) ?: continue
                val type = e.optString(0)
                var st = e.optInt(1, 0)
                var en = e.optInt(2, 0)
                st = st.coerceIn(0, sb.length)
                en = en.coerceIn(0, sb.length)
                if (en <= st) continue
                when (type) {
                    "B" -> {
                        val w = e.optDouble(3, 1.0).toFloat().let { if (it <= 0.01f) 1f else it }
                        sb.setSpan(BoldSpan(w), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    "I" -> sb.setSpan(StyleSpan(Typeface.ITALIC), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "IT" -> {
                        val skew = e.optDouble(3, 0.28).toFloat().coerceIn(0f, 0.8f)
                        sb.setSpan(ItalicSpan(skew), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    "U" -> sb.setSpan(UnderlineGapSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "S" -> sb.setSpan(StrikeStyleSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "SH" -> sb.setSpan(ShadowSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "SZ" -> {
                        val f = e.optDouble(3, 1.0).toFloat()
                        // 段尾继续写字时沿用这一档字号（段落字号继承的第一层保险）
                        sb.setSpan(RelativeSizeSpan(f), st, en, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
                    }
                    "C" -> {
                        val color = e.optInt(3, 0)
                        if (color != 0) {
                            sb.setSpan(
                                TextColorSpan(color), st, en,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or (0x20 shl 16)
                            )
                        }
                    }
                    "A" -> {
                        val a = e.optInt(3, 255).coerceIn(0, 255)
                        if (a < 255) {
                            // 最低优先级(0)：Android 按优先级从高到低应用，透明最后乘在字色/引用上
                            sb.setSpan(
                                TextAlphaSpan(a), st, en,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    "PX" -> {
                        sb.setSpan(
                            PaperAutoExcludeSpan(), st, en,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                    "PB" -> {
                        val color = e.optInt(3, 0)
                        val h = e.optInt(4, 35).coerceIn(0, 100)
                        if (color != 0) {
                            sb.setSpan(
                                PaperBackdropSpan(color, h), st, en,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    "Q" -> {
                        sb.setSpan(QuoteBarSpan((4 * density).toInt(), QUOTE_BAR), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        // 0x10：低于 TextColorSpan(0x20)、高于 TextAlphaSpan(0)，
                        // 应用顺序 字色→引用灰→透明，既盖过自定义字色又能被透明度乘
                        val priority = 0x10 shl 16
                        sb.setSpan(
                            QuoteTextSpan(), st, en,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or priority
                        )
                    }
                    "PS" -> {
                        val v = e.optDouble(3, 1.0).toFloat().coerceIn(0.5f, 3f)
                        sb.setSpan(
                            ParagraphSizeHintSpan(v), st, en,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                    "IMG" -> {
                        val w = e.optInt(3, 0)
                        val path = e.optString(4)
                        val mode = e.optString(5, Doc.FloatMode.INLINE)
                        val lines = e.optDouble(6, 0.0).toFloat()
                        val ex = e.optDouble(7, -1.0).toFloat()
                        val ey = e.optDouble(8, -1.0).toFloat()
                        val shape = e.optString(9, MediaShape.RECT)
                        val radius = e.optDouble(10, 0.0).toFloat()
                        if (w > 0 && path.isNotEmpty()) {
                            // 按正文实际显示宽度解码，避免竖图被 1400 长边限制压窄后再拉伸
                            val bmp = Settings.decodeToWidth(path, w)
                            if (bmp != null) {
                                sb.setSpan(
                                    RichImageSpan(c, bmp, path, w, mode, lines,
                                        if (ex >= 0f && ey >= 0f) ex else null,
                                        if (ex >= 0f && ey >= 0f) ey else null, shape, radius),
                                    st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                                )
                            }
                        }
                    }
                    "GIF" -> {
                        val w = e.optInt(3, 0)
                        val path = e.optString(4)
                        val mode = e.optString(5, Doc.FloatMode.INLINE)
                        val lines = e.optDouble(6, 0.0).toFloat()
                        val ex = e.optDouble(7, -1.0).toFloat()
                        val ey = e.optDouble(8, -1.0).toFloat()
                        val shape = e.optString(9, MediaShape.RECT)
                        val radius = e.optDouble(10, 0.0).toFloat()
                        if (w > 0 && path.isNotEmpty() && java.io.File(path).exists()) {
                            sb.setSpan(
                                FlowGifSpan(path, w, mode, lines, null,
                                    if (ex >= 0f && ey >= 0f) ex else null,
                                    if (ex >= 0f && ey >= 0f) ey else null, shape, radius),
                                st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    "VIDEO" -> {
                        val w = e.optInt(3, 0)
                        val path = e.optString(4)
                        val mode = e.optString(5, Doc.FloatMode.INLINE)
                        val lines = e.optDouble(6, 0.0).toFloat()
                        val rotOffset = e.optInt(7, 0)
                        val baseRot = if (e.length() > 8) e.optInt(8, -1) else -1
                        val ex = e.optDouble(9, -1.0).toFloat()
                        val ey = e.optDouble(10, -1.0).toFloat()
                        val shape = e.optString(11, MediaShape.RECT)
                        val radius = e.optDouble(12, 0.0).toFloat()
                        if (w > 0 && path.isNotEmpty() && java.io.File(path).exists()) {
                            sb.setSpan(
                                FlowVideoSpan(path, w, mode, lines, rotOffset, if (baseRot >= 0) baseRot else null,
                                    if (ex >= 0f && ey >= 0f) ex else null,
                                    if (ex >= 0f && ey >= 0f) ey else null, shape, radius),
                                st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    "AUDIO" -> {
                        val path = e.optString(3, "")
                        val title = e.optString(4, "语音")
                        val dur = e.optLong(5, 0L)
                        if (path.isNotEmpty() && java.io.File(path).exists()) {
                            sb.setSpan(
                                FlowAudioSpan(path, title, dur, density),
                                st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    "LINK" -> {
                        val target = e.optLong(3, -1L)
                        val label = e.optString(4, "跳转笔记")
                        if (target > 0) {
                            sb.setSpan(
                                NoteLinkSpan(target, label, density),
                                st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    "MATH" -> {
                        val latex = e.optString(3, "")
                        if (latex.isNotEmpty()) {
                            sb.setSpan(
                                MathSpan(latex, e.optInt(4, 0) == 1, density),
                                st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                            )
                        }
                    }
                    "FOLD" -> {
                        val raw = e.optString(3, "")
                        if (raw.isNotEmpty()) {
                            // 新格式是富文本 JSON（可能含图片）；旧格式是纯文本 —— 两种都要能读
                            val hid: CharSequence = if (raw.trimStart().startsWith("{")) {
                                fromJson(c, raw, density)
                            } else {
                                SpannableStringBuilder(raw)
                            }
                            if (hid.isNotEmpty()) {
                                sb.setSpan(
                                    FoldSpan(hid, density, e.optString(4, "")),
                                    st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // 单条 span 坏掉 → 跳过它，正文继续保留
                Logs.e("RichText", e, "第 " + i + " 条格式解析失败（正文已保留）")
            }
        }
        return sb
    }

    fun fromJson(c: Context, json: String, density: Float): CharSequence =
        fromJsonOrNull(c, json, density) ?: SpannableStringBuilder("")

    /** 应急：不解析 span，只把 JSON 里的 `t` 原样捞出来；连 JSON 都不是就直接返回原文。 */
    fun rawText(json: String): String {
        return try {
            val j = JSONObject(json)
            if (j.optInt("formatVersion", 0) >= ArticleCodec.FORMAT_VERSION) {
                ArticleCodec.decode(json)?.let { return ArticlePlainText.plain(it) }
            }
            j.optString("t", json)
        } catch (e: Exception) {
            json
        }
    }

    /** 引用的文字颜色：中性灰，不是橙；竖条比正文再浅一档。 */
    val QUOTE_TEXT = 0xFF8A8A8A.toInt()
    val QUOTE_BAR = 0xFFC2C2C2.toInt()

    // ───────────────────────── 透传（★ 写新格式的前置条件）─────────────────────────

    /**
     * 取出原文里「本类读不懂的键」。
     *
     * 为什么需要：`toJson` 只会写 `t` 和 `s`。如果正文里还有别的字段（比如未来的 `layout`），
     * 用户打开笔记再退出就会被**静默抹掉**。所以保存时必须把它们原样带回去。
     *
     * 在笔记加载时调用**一次**，缓存起来，避免每次自动保存都解析一遍。
     */
    fun extractExtra(oldJson: String?): JSONObject? {
        if (oldJson.isNullOrEmpty()) return null
        return try {
            val old = JSONObject(oldJson)
            val out = JSONObject()
            val ks = old.keys()
            var any = false
            while (ks.hasNext()) {
                val k = ks.next()
                if (k == "t" || k == "s") continue
                out.put(k, old.get(k))
                any = true
            }
            if (any) out else null
        } catch (e: Exception) {
            null
        }
    }

    /** 保存用：写出新的 t/s，同时把「读不懂的键」原样带上（透传）。 */
    fun toJsonKeeping(text: CharSequence, density: Float, extra: JSONObject?): String {
        val fresh = JSONObject(toJson(text, density))
        if (extra == null) return fresh.toString()
        val out = JSONObject()
        val ks = extra.keys()
        while (ks.hasNext()) {
            val k = ks.next()
            out.put(k, extra.get(k))
        }
        out.put("t", fresh.optString("t", ""))
        out.put("s", fresh.optJSONArray("s") ?: JSONArray())
        return out.toString()
    }
}
