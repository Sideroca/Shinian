package com.sideroca.shinian.editor

import android.graphics.Typeface
import android.graphics.drawable.Drawable

/** 编辑器渲染主题：只放外观参数，和文档/排版完全分开（后续接 64 主题与卡片外观）。 */
data class EditorRenderTheme(
    val baseFontPx: Float,
    val lineSpacingMultiplier: Float,
    val lineSpacingExtraPx: Float,
    val density: Float,
    val textColor: Int,
    val paperColor: Int,
    val caretColor: Int,
    val accentColor: Int,
    val mediaPlaceholderColor: Int,
    val baseTypeface: Typeface? = null,
    /** 按 TextStyle.fontFamily 取 typeface（null=跟随 baseTypeface）。 */
    val typefaceProvider: ((String?) -> Typeface?)? = null,
    val selectionColor: Int = 0x333B82F6,
    /** 火把/自定义光标图片；null 表示系统细线 */
    val caretDrawable: Drawable? = null,
    /** 光标热点：火把 0.5（杆在中间），导入图 0（左边缘） */
    val caretHotspot: Float = 0.5f
)
