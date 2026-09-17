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

/** 富文本序列化：文字 + 格式（加粗/斜体/下划线/删除线/阴影/字号/引用）<-> JSON */
object RichText {

    fun fromPlain(text: String): String = toJson(SpannableStringBuilder(text), 1f)

    fun plain(json: String): String = try {
        JSONObject(json).optString("t", "").replace("\uFFFC", "［图片］")
    } catch (e: Exception) {
        ""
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
                    is BoldSpan -> arr.put(entry("B", st, en, 0f))
                    is StyleSpan -> when (s.style) {
                        Typeface.BOLD -> arr.put(entry("B", st, en, 0f))
                        Typeface.ITALIC -> arr.put(entry("I", st, en, 0f))
                    }
                    is UnderlineSpan -> arr.put(entry("U", st, en, 0f))
                    is StrikethroughSpan -> arr.put(entry("S", st, en, 0f))
                    is ShadowSpan -> arr.put(entry("SH", st, en, 0f))
                    is RelativeSizeSpan -> arr.put(entry("SZ", st, en, s.sizeChange))
                    is QuoteBarSpan -> arr.put(entry("Q", st, en, 0f))
                    is RichImageSpan -> arr.put(imgEntry(st, en, s.widthPx, s.path))
                }
            }
        }
        j.put("s", arr)
        return j.toString()
    }

    private fun imgEntry(start: Int, end: Int, w: Int, path: String): JSONArray {
        val a = JSONArray()
        a.put("IMG")
        a.put(start)
        a.put(end)
        a.put(w)
        a.put(path)
        return a
    }

    private fun entry(type: String, start: Int, end: Int, arg: Float): JSONArray {
        val a = JSONArray()
        a.put(type)
        a.put(start)
        a.put(end)
        a.put(arg.toDouble())
        return a
    }

    fun fromJson(c: Context, json: String, density: Float): CharSequence {
        return try {
            val j = JSONObject(json)
            val sb = SpannableStringBuilder(j.optString("t", ""))
            val arr = j.optJSONArray("s") ?: return sb
            for (i in 0 until arr.length()) {
                val e = arr.optJSONArray(i) ?: continue
                val type = e.optString(0)
                var st = e.optInt(1, 0)
                var en = e.optInt(2, 0)
                st = st.coerceIn(0, sb.length)
                en = en.coerceIn(0, sb.length)
                if (en <= st) continue
                when (type) {
                    "B" -> sb.setSpan(BoldSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "I" -> sb.setSpan(StyleSpan(Typeface.ITALIC), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "U" -> sb.setSpan(UnderlineSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "S" -> sb.setSpan(StrikethroughSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "SH" -> sb.setSpan(ShadowSpan(), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    "SZ" -> {
                        val f = e.optDouble(3, 1.0).toFloat()
                        sb.setSpan(RelativeSizeSpan(f), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    "Q" -> {
                        sb.setSpan(QuoteBarSpan((4 * density).toInt(), 0xFFD8CDB4.toInt()), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sb.setSpan(ForegroundColorSpan(0xFF8D8370.toInt()), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    "IMG" -> {
                        val w = e.optInt(3, 0)
                        val path = e.optString(4)
                        if (w > 0 && path.isNotEmpty()) {
                            val bmp = Settings.decode(path, 1400)
                            if (bmp != null) {
                                sb.setSpan(RichImageSpan(c, bmp, path, w), st, en, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                    }
                }
            }
            sb
        } catch (e: Exception) {
            SpannableStringBuilder("")
        }
    }
}
