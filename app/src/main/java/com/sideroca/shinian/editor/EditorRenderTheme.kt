package com.sideroca.shinian.editor

import android.graphics.Typeface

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
    val selectionColor: Int = 0x333B82F6
)
