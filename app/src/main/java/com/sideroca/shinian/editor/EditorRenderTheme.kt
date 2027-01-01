package com.sideroca.shinian.editor

import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.sideroca.shinian.core.paper.PaperAutoRenderSpec
import com.sideroca.shinian.core.ui.AudioBarColors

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
    val caretHotspot: Float = 0.5f,
    /** 删除线样式（来自 Settings.strike*；默认值同 Settings 默认）。 */
    val strikeWidthDp: Float = 1.1f,
    val strikePosPct: Int = 0,
    /** 0 = 跟随文字颜色；否则为 ARGB/RGB 色值。 */
    val strikeColor: Int = 0,
    /** 阴影样式（来自 Settings.shadow*；默认值同 Settings 默认）。 */
    val shadowRadiusDp: Float = 5f,
    val shadowDxDp: Float = 0f,
    val shadowDyDp: Float = 2f,
    val shadowColor: Int = 0xFF000000.toInt(),
    val shadowAlphaPct: Int = 60,
    /** 音频条配色；null=按 accent/paper/text 的旧默认（旧调用方零变化）。 */
    val audioBarColors: AudioBarColors? = null,
    /** 自动可读性纸底缓存（null=关闭/无壁纸/未加载；壁纸或主题变化才更新，不每帧重采样）。 */
    val autoPaper: PaperAutoRenderSpec? = null,
    /** 引用竖条样式（Settings.quote*；默认值与旧渲染一致 3dp/8dp/强调色/100%）。 */
    val quoteBarWidthDp: Float = 3f,
    val quoteGapDp: Float = 8f,
    /** 0 = 跟随主题强调色；否则为 RGB/ARGB 色。 */
    val quoteBarColor: Int = 0,
    val quoteTextAlphaPct: Int = 100,
    /** 折叠胶囊底色浓度（Settings.foldChipAlphaPct；100 = 旧外观）。 */
    val foldChipAlphaPct: Int = 100
)
