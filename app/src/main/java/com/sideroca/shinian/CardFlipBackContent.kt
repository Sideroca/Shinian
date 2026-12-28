package com.sideroca.shinian

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 笔记卡片背面的可读纸卡内容（原型）。
 *
 * 背面先不接真实「背面笔记」数据，只显示：
 *  - 「背面」小标签 + 笔记标题（可读）；
 *  - 一行说明「背面自由文本 / 点击进入背面笔记」占位；
 *  - 底部日期（与正面保持一致）。
 *
 * 后续接入背面自由文本时，只需要在这里换成真实背面内容，点击事件仍由
 * MainActivity 的 onNoteBackFaceClick 回调统一接管。
 */
object CardFlipBackContent {

    fun build(context: Context, note: Note): View {
        val d = context.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val ink = Themes.color(context, R.attr.cInk)
        val sub = Themes.color(context, R.attr.cSub)
        val accent = Themes.color(context, R.attr.cAccent)
        val back = BackNoteStore.load(context, note.id)
        val title = back?.title?.trim().orEmpty().ifEmpty { note.title.trim().ifEmpty { "无标题" } }
        val preview = BackNoteStore.preview(context, note.id).ifEmpty { "背面还空着，点击进入背面笔记" }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            setPadding(dp(14f), dp(12f), dp(12f), dp(10f))
            contentDescription = "笔记背面：" + title
        }

        root.addView(TextView(context).apply {
            text = "背面"
            textSize = 10f
            letterSpacing = 0.14f
            setTextColor(accent)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })

        root.addView(TextView(context).apply {
            text = title
            textSize = 16f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ink)
            setLineSpacing(dp(1f).toFloat(), 1f)
            typeface = Typeface.create("serif", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(5f) })

        root.addView(TextView(context).apply {
            text = preview + "\n点击进入背面笔记"
            textSize = 11f
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(sub)
            setLineSpacing(dp(1.5f).toFloat(), 1f)
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6f) })

        root.addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))

        val df = SimpleDateFormat("M月d日", Locale.CHINA)
        root.addView(TextView(context).apply {
            text = df.format(Date(note.updatedAt))
            textSize = 11f
            letterSpacing = 0.08f
            setTextColor(sub)
        })

        return root
    }
}
