package com.sideroca.shinian.editor.panel

import com.sideroca.shinian.core.action.EditorActionIds

/**
 * 面板工具按钮定义：只描述“按哪个 id、显示什么、没有参数时是否弹参数框”，
 * 实际效果统一走动作层或页面模块，面板本身不写业务逻辑。
 */
data class PanelToolSpec(
    val id: String,
    val label: String,
    val actionId: String? = null,
    val defaultArg: String? = null,
    val argRequiredOnTap: Boolean = false,
    val paramHint: String? = null,
    /** 放到抽屉第二页/更多区。 */
    val secondary: Boolean = false
)

object EditorPanelSpecs {
    fun defaultTools(): List<PanelToolSpec> = listOf(
        PanelToolSpec("bold", "B", EditorActionIds.BOLD, defaultArg = "1.0", paramHint = "加粗力度 0.1–1.6"),
        PanelToolSpec("italic", "I", EditorActionIds.ITALIC, defaultArg = "0.32", paramHint = "倾斜程度 0.05–0.8"),
        PanelToolSpec("underline", "U", EditorActionIds.UNDERLINE),
        PanelToolSpec("strike", "S", EditorActionIds.STRIKE),
        PanelToolSpec("shadow", "阴影", EditorActionIds.SHADOW),
        PanelToolSpec("color", "字色", EditorActionIds.COLOR, defaultArg = "0xFFB33A3A", argRequiredOnTap = true, paramHint = "ARGB 颜色，如 0xFFB33A3A 或 #B33A3A"),
        PanelToolSpec("alpha", "透明", EditorActionIds.ALPHA, defaultArg = "180", argRequiredOnTap = true, paramHint = "透明度 0–255"),
        PanelToolSpec("font_size", "字号", EditorActionIds.FONT_SIZE, defaultArg = "1.0", argRequiredOnTap = true, paramHint = "字号比例 0.5–3.0"),
        PanelToolSpec("quote", "引用", EditorActionIds.QUOTE, defaultArg = "16", paramHint = "引用缩进像素 4–200"),
        PanelToolSpec("para_gap", "段距", EditorActionIds.PARA_GAP, defaultArg = "6", argRequiredOnTap = true, paramHint = "段距额外像素（可为负）"),
        PanelToolSpec("paper", "纸底", EditorActionIds.PAPER, defaultArg = "0,35", argRequiredOnTap = false, paramHint = "颜色ARGB,高度百分比，如 0xFFFFE8A3,35"),
        PanelToolSpec("image", "图片", secondary = true),
        PanelToolSpec("video", "视频", secondary = true),
        PanelToolSpec("gif", "动态图", secondary = true),
        PanelToolSpec("audio", "音频", secondary = true),
        PanelToolSpec("formula", "公式", secondary = true),
        PanelToolSpec("fold", "折叠", secondary = true),
        PanelToolSpec("link", "跳转", secondary = true),
        PanelToolSpec("divider", "分割线", secondary = true),
        PanelToolSpec("indent", "缩进", secondary = true),
        PanelToolSpec("big_space", "大空格", secondary = true),
        PanelToolSpec("cleanup", "清理", secondary = true),
        PanelToolSpec("search", "搜索", secondary = true),
        PanelToolSpec("flow_region", "画区", secondary = true),
        PanelToolSpec("new_page", "新页", secondary = true),
        PanelToolSpec("book_mode", "书页", secondary = true),
        PanelToolSpec("punct_hang", "回行", secondary = true),
        PanelToolSpec("char_spacing", "字距", secondary = true),
        PanelToolSpec("char_font", "字体", secondary = true),
        PanelToolSpec("region_hint", "区域框", secondary = true),
        PanelToolSpec("ai", "AI", secondary = true),
        PanelToolSpec("ambient", "氛围", secondary = true),
        PanelToolSpec("undo", "↺", EditorActionIds.UNDO),
        PanelToolSpec("redo", "↻", EditorActionIds.REDO)
    )
}
