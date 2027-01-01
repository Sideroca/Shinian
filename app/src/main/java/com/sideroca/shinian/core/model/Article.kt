package com.sideroca.shinian.core.model

/** 稳定内容块编号。字符串内容由调用方保证唯一；不要用列表下标当编号。 */
data class BlockId(val value: String)

/** 文字流编号（一条文字区域/写作流）。 */
data class StreamId(val value: String)

/**
 * 文字样式。所有格式都只是这一份区间数据的字段（不再依赖 Android Span 当文档真相）。
 * 排版必须用到的：fontScale、quoteIndent、paragraphGapPx；其余供渲染/迁移/AI 使用。
 */
data class TextStyle(
    val fontScale: Float = 1f,
    val quoteIndent: Float = 0f,
    /** 笔画加粗力度；0=不加粗，1=旧版 BoldSpan 默认。 */
    val bold: Float = 0f,
    /** 斜体歪斜量；0=正常，0.28=旧版 ItalicSpan 默认。 */
    val italicSkew: Float = 0f,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val shadow: Boolean = false,
    val color: Int? = null,
    val alpha: Int = 255,
    val paragraphSizeHint: Float? = null,
    val paperColor: Int? = null,
    val paperHeightPct: Int = 35,
    val paperAutoExclude: Boolean = false,
    val paragraphGapPx: Float = 0f,
    /** 字符/标点级视觉微调（批量时每个字各有一份 TextStyle 区间）；null=无调整。 */
    val glyphAdjust: GlyphAdjust? = null,
    /** 片段字体（Fonts 的 key：sans/serif/mono/wenkai/xingshu/xiaowei/smiley）；null=跟随整篇正文字体。 */
    val fontFamily: String? = null,
    /** 下划线颜色；null=跟随文字颜色。 */
    val underlineColor: Int? = null,
    /** 下划线离基线的距离（em）；null=旧默认 2dp。 */
    val underlineOffsetEm: Float? = null,
    /** 下划线粗细（em；按字号缩放）；null=旧默认 max(1dp, 5% 字号)。 */
    val underlineWidthEm: Float? = null
) {
    val isDefault: Boolean
        get() = fontScale == 1f && quoteIndent == 0f && bold == 0f && italicSkew == 0f &&
            !underline && !strike && !shadow && color == null && alpha == 255 &&
            paragraphSizeHint == null && paperColor == null && paperHeightPct == 35 &&
            !paperAutoExclude && paragraphGapPx == 0f && glyphAdjust == null && fontFamily == null &&
            underlineColor == null && underlineOffsetEm == null && underlineWidthEm == null

    /** 叠加一层样式：只覆盖该层明确设置的非默认字段（类似旧版多 Span 叠加）。 */
    fun merged(overlay: TextStyle): TextStyle = TextStyle(
        fontScale = if (overlay.fontScale != 1f) overlay.fontScale else fontScale,
        quoteIndent = if (overlay.quoteIndent != 0f) overlay.quoteIndent else quoteIndent,
        bold = if (overlay.bold != 0f) overlay.bold else bold,
        italicSkew = if (overlay.italicSkew != 0f) overlay.italicSkew else italicSkew,
        underline = underline || overlay.underline,
        strike = strike || overlay.strike,
        shadow = shadow || overlay.shadow,
        color = overlay.color ?: color,
        alpha = if (overlay.alpha != 255) overlay.alpha else alpha,
        paragraphSizeHint = overlay.paragraphSizeHint ?: paragraphSizeHint,
        paperColor = overlay.paperColor ?: paperColor,
        paperHeightPct = if (overlay.paperHeightPct != 35) overlay.paperHeightPct else paperHeightPct,
        paperAutoExclude = paperAutoExclude || overlay.paperAutoExclude,
        paragraphGapPx = if (overlay.paragraphGapPx != 0f) overlay.paragraphGapPx else paragraphGapPx,
        glyphAdjust = overlay.glyphAdjust?.normalized() ?: glyphAdjust,
        fontFamily = overlay.fontFamily ?: fontFamily,
        underlineColor = overlay.underlineColor ?: underlineColor,
        underlineOffsetEm = overlay.underlineOffsetEm ?: underlineOffsetEm,
        underlineWidthEm = overlay.underlineWidthEm ?: underlineWidthEm
    )
}

/** 样式区间：[start,end) 对文字块原文生效。 */
data class TextSpan(
    val start: Int,
    val end: Int,
    val style: TextStyle
)

/**
 * 行内原子对象（折叠胶囊/公式/音频条等）的排版原型。
 * [start,end) 是原文中对应的占位字符范围；排版时作为一个整体盒子消费。
 */
data class InlineObject(
    val id: BlockId,
    val start: Int,
    val end: Int,
    val width: Float,
    val ascent: Float,
    val descent: Float,
    val kind: String = "object",
    /** 对象私有数据（折叠隐藏富文本、公式 latex、跳转目标、音频路径等），迁移时不丢。 */
    val payload: Map<String, String> = emptyMap()
)

sealed interface ContentBlock {
    val id: BlockId
}

/** 文字段：原文与样式分开保存；文本本身永远不改写用于视觉呈现。 */
data class TextBlock(
    override val id: BlockId,
    val text: String = "",
    val spans: List<TextSpan> = emptyList(),
    val objects: List<InlineObject> = emptyList()
) : ContentBlock

enum class MediaKind { IMAGE, GIF, VIDEO, AUDIO }

/** 媒体内容块只保存“是什么”；页面位置在 MediaPlacement 中。 */
data class MediaBlock(
    override val id: BlockId,
    val kind: MediaKind = MediaKind.IMAGE,
    val source: String = "",
    /** 视频方向/旧布局元数据保留字段；新空间尺寸在 MediaPlacement。 */
    val rotationOffsetDeg: Int = 0,
    val baseRotationDeg: Int = -1,
    val legacyMode: String = "",
    val legacyLines: Float = 0f
) : ContentBlock

/** 手动分页占位（后续与多页调度衔接；当前页由 stream/placement 的 pageIndex 指定）。 */
data class PageBreakBlock(override val id: BlockId) : ContentBlock

/**
 * 媒体显示形状预设。只决定绘制裁切，不改变占位/判定框（见 MediaPlacement 的占位框字段）。
 * CUSTOM 预留自定义 Path/多边形（数据在 MediaPlacement.customShapePath / customPolygonPoints）。
 */
enum class MediaShape {
    RECT, ROUND, CIRCLE, OVAL, CAPSULE, CUSTOM;

    companion object {
        /** 兼容旧 JSON 的小写/别名形状名；未知值回落 RECT。 */
        fun fromKey(raw: String?): MediaShape = when (raw?.trim()?.lowercase()) {
            "round", "rounded", "round_rect", "roundrect" -> ROUND
            "circle" -> CIRCLE
            "oval", "ellipse" -> OVAL
            "capsule", "pill" -> CAPSULE
            "custom", "path", "polygon" -> CUSTOM
            else -> RECT
        }

        fun toKey(shape: MediaShape): String = shape.name.lowercase()
    }
}

/** 排版轮廓来源：默认占位矩形（旧笔记零变化）；显式开启后按显示形状轮廓绕排。 */
enum class LayoutContourMode { OCCUPANCY_RECT, OCCUPANCY_SHAPE }

/**
 * 媒体在文章本地坐标中的空间数据（属于页，不随文字流动）。
 *
 * 显示形状与占位/判定框拆开：
 * - 显示框：x/y 为占位框左上角；width/height 为显示框宽高，绘制时按 shape 裁切，画面等比不拉伸；
 * - 占位框：[occupancyWidth]/[occupancyHeight]（默认等于 width/height；可用 placeholderWidth/Height/Scale 覆盖）；
 *   排版、命中、选择、插入避让、面积滑条全部使用占位框；
 * - 旋转绕占位框中心（默认与显示框中心重合）；旋转后的占位框外接矩形用于排版避让。
 * 所有新增字段都有默认值，旧数据 decode 后默认行为与旧版完全一致。
 */
data class MediaPlacement(
    val pageIndex: Int,
    val x: Float,
    val y: Float,
    /** 显示框宽（绘制用）；默认同时是占位框宽。 */
    val width: Float,
    /** 显示框高（绘制用）；默认同时是占位框高。 */
    val height: Float,
    val shape: MediaShape = MediaShape.RECT,
    val cornerRadius: Float = 0f,
    val rotationDeg: Float = 0f,
    /** 占位框宽度覆盖；null = width * placeholderScale（旧数据默认等于原 width）。 */
    val placeholderWidth: Float? = null,
    /** 占位框高度覆盖；null = height * placeholderScale（旧数据默认等于原 height）。 */
    val placeholderHeight: Float? = null,
    /** 占位框整体缩放；默认 1（不改变旧数据占位框）。 */
    val placeholderScale: Float = 1f,
    /** 固定占位框：UI 改显示宽高时保留当前占位框不跟着变。 */
    val placeholderFixed: Boolean = false,
    /** 显示宽高比（w/h）；0 = 跟随显示框/占位框，>0 时显示框在占位框内按该比例居中（CIRCLE+1 得到正圆）。 */
    val shapeAspectRatio: Float = 0f,
    /** 预留：CUSTOM 形状的 Path 数据（rect 局部像素坐标，SVG path 语法）。 */
    val customShapePath: String = "",
    /** 预留：CUSTOM 形状的归一化多边形顶点（"x,y;x,y;..."，0..1 归一坐标或 rect 局部像素）。 */
    val customPolygonPoints: String = "",
    /** 布局轮廓模式；默认 OCCUPANCY_RECT 保持旧矩形避让，显式 OCCUPANCY_SHAPE 才按形状轮廓绕排。 */
    val layoutContour: LayoutContourMode = LayoutContourMode.OCCUPANCY_RECT,
    /** simpleFlow 插入媒体时所在文字块/块内偏移；删除媒体时用于把光标/编辑点还原回原字缝。 */
    val anchorBlockId: BlockId? = null,
    val anchorOffset: Int = -1,
    /** 统一可见轮廓源（归一化 rings + crop）；null 时由旧 shape/customPolygonPoints 派生。 */
    val footprint: MediaFootprint? = null
) {
    /** 占位框宽（排版/命中/选择/避让/面积滑条用）。 */
    val occupancyWidth: Float get() = placeholderWidth ?: (width * placeholderScale)

    /** 占位框高（排版/命中/选择/避让/面积滑条用）。 */
    val occupancyHeight: Float get() = placeholderHeight ?: (height * placeholderScale)

    val hasPlaceholderOverride: Boolean
        get() = placeholderWidth != null || placeholderHeight != null || placeholderScale != 1f

    /** 显示框是否大于占位框（允许溢出绘制；排版/命中/选择仍按占位框）。 */
    val displayExceedsPlaceholder: Boolean
        get() = width > occupancyWidth + 0.5f || height > occupancyHeight + 0.5f

    /** 旧笔记 CIRCLE（未写 shapeAspectRatio）保持旧的椭圆渲染；新卡片选“圆形”会写 aspect=1。 */
    val isLegacyCircleEllipse: Boolean
        get() = shape == MediaShape.CIRCLE && shapeAspectRatio <= 0f

    /**
     * 改显示宽高并保持固定占位框：placeholderFixed 为 true 时先把当前占位框固化为显式覆盖，
     * 这样改显示框不会带着占位框一起变。可被撤销（数据不可变，交给 EditorSession 快照）。
     */
    fun withDisplayWidth(value: Float, preservePlaceholder: Boolean): MediaPlacement {
        if (value <= 0f) return this
        return if (preservePlaceholder) {
            copy(
                width = value,
                placeholderWidth = placeholderWidth ?: occupancyWidth,
                placeholderHeight = placeholderHeight ?: occupancyHeight
            )
        } else copy(width = value)
    }

    fun withDisplayHeight(value: Float, preservePlaceholder: Boolean): MediaPlacement {
        if (value <= 0f) return this
        return if (preservePlaceholder) {
            copy(
                height = value,
                placeholderWidth = placeholderWidth ?: occupancyWidth,
                placeholderHeight = placeholderHeight ?: occupancyHeight
            )
        } else copy(height = value)
    }

    /** 恢复形状/占位/显示默认（显示宽高回到 [displayWidth]×[displayHeight]；保留位置与旋转）。 */
    fun resetShapeDefaults(
        displayWidth: Float = width,
        displayHeight: Float = height
    ): MediaPlacement = copy(
        width = displayWidth.coerceAtLeast(0.01f),
        height = displayHeight.coerceAtLeast(0.01f),
        shape = MediaShape.RECT,
        cornerRadius = 0f,
        placeholderWidth = null,
        placeholderHeight = null,
        placeholderScale = 1f,
        placeholderFixed = false,
        shapeAspectRatio = 0f,
        customShapePath = "",
        customPolygonPoints = "",
        layoutContour = LayoutContourMode.OCCUPANCY_RECT
    )

    /**
     * 把占位框改成目标宽高：显示框按同一比例缩放；显式占位宽高覆盖更新为目标值，
     * 只用 placeholderScale 的情况通过缩放 width/height 保持 scale 语义不变。
     */
    fun withOccupancy(targetWidth: Float, targetHeight: Float): MediaPlacement {
        val ow = occupancyWidth.coerceAtLeast(0.01f)
        val oh = occupancyHeight.coerceAtLeast(0.01f)
        val tw = targetWidth.coerceAtLeast(0.01f)
        val th = targetHeight.coerceAtLeast(0.01f)
        val sx = tw / ow
        val sy = th / oh
        return copy(
            width = (width * sx).coerceAtLeast(0.01f),
            height = (height * sy).coerceAtLeast(0.01f),
            placeholderWidth = placeholderWidth?.let { tw },
            placeholderHeight = placeholderHeight?.let { th }
        )
    }
}

/** 锚点是页内坐标中的一个取样点，用来在媒体切出的区域里认出这条文字流。 */
data class StreamAnchor(val x: Float, val y: Float)

/**
 * 文字流的弹性原位置：现在只作「列偏好 [x0,x1] + 起始 y0」使用（无限 y）。
 * 旧数据里的 y1 仍读入/保存以兼容，但布局不再用 y1 截断文字（避免把流钉在媒体旁窄框里）。
 */
data class StreamHome(val x0: Float, val x1: Float, val y0: Float, val y1: Float)

/**
 * 一条文字流 = 某块文字区域自己的写作序列。
 * [blockIds] 只是引用；文字内容仍在 Article.blocks 里，不复制一份。
 */
data class TextStream(
    val id: StreamId,
    val pageIndex: Int,
    val anchor: StreamAnchor,
    val blockIds: List<BlockId> = emptyList(),
    /** 弹性原区域：媒体临时挤压时保留；媒体最终不遮挡此区域时优先回到这里。 */
    val home: StreamHome? = null
)

/**
 * 文章内容 + 空间布局。排版结果由 ArticleLayout 计算，不存回这里。
 */
data class Article(
    val id: String,
    val title: String = "",
    val blocks: Map<BlockId, ContentBlock>,
    val logicalOrder: List<BlockId>,
    val streams: List<TextStream>,
    val mediaPlacements: Map<BlockId, MediaPlacement>,
    /** 手画文字流动区域（新模型；旧笔记为空 = 继续走 legacy 排版）。 */
    val flowRegions: List<com.sideroca.shinian.core.flow.FlowRegion> = emptyList(),
    /** 显式段内跳段断点（插入时若归属后一个 run 则在插入点建立，保证不回流）。 */
    val flowBreaks: List<com.sideroca.shinian.core.flow.FlowBreak> = emptyList(),
    /** 显式 block → FlowRegion 归属表：块归该区域所在 story；缺省时 adapter 回退流顺序规则。 */
    val flowBlockRegions: Map<BlockId, String> = emptyMap()
) {
    /**
     * 结构自检：给编辑命令/迁移器使用。返回空列表才算结构完整。
     * 这里不做过于严格的“每块必须出现”的拒绝，因为迁移中间态可能暂存孤立块，
     * 但会明确报告重复、缺失、流里放媒体等错误。
     */
    fun validate(): List<String> {
        val errors = ArrayList<String>()
        if (id.isBlank()) errors.add("文章 id 不能为空")

        val duplicates = logicalOrder.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        if (duplicates.isNotEmpty()) errors.add("逻辑顺序有重复块：${duplicates.joinToString { it.value }}")
        for (bid in logicalOrder) {
            if (!blocks.containsKey(bid)) errors.add("逻辑顺序引用了不存在的块：${bid.value}")
        }
        val orderSet = logicalOrder.toSet()
        for (bid in blocks.keys) {
            if (bid !in orderSet) errors.add("块未进入逻辑顺序：${bid.value}")
        }

        val seenStreamIds = HashSet<StreamId>()
        val assignedTextBlocks = HashSet<BlockId>()
        for (stream in streams) {
            if (!seenStreamIds.add(stream.id)) errors.add("文字流 id 重复：${stream.id.value}")
            if (stream.pageIndex < 0) errors.add("文字流 ${stream.id.value} 页号为负")
            for (bid in stream.blockIds) {
                val block = blocks[bid]
                if (block == null) {
                    errors.add("文字流 ${stream.id.value} 引用了不存在的块：${bid.value}")
                    continue
                }
                if (block !is TextBlock) {
                    errors.add("文字流 ${stream.id.value} 只能放文字块，实际是 ${block::class.simpleName}：${bid.value}")
                }
                if (!assignedTextBlocks.add(bid)) errors.add("文字块被多个文字流/多次引用：${bid.value}")
            }
        }

        for ((bid, block) in blocks) {
            when (block) {
                is TextBlock -> {
                    if (bid !in assignedTextBlocks) errors.add("文字块未分配文字流：${bid.value}")
                    val last = block.text.length
                    for (span in block.spans) {
                        if (span.start < 0 || span.end < span.start || span.end > last) {
                            errors.add("文字块 ${bid.value} 样式区间越界：${span.start}..${span.end}")
                        }
                        if (span.style.fontScale <= 0f) errors.add("文字块 ${bid.value} 字号比例必须为正")
                    }
                    for (obj in block.objects) {
                        if (obj.start < 0 || obj.end <= obj.start || obj.end > last) {
                            errors.add("文字块 ${bid.value} 行内对象区间越界：${obj.start}..${obj.end}")
                        }
                        if (obj.width < 0f) errors.add("文字块 ${bid.value} 行内对象宽度不能为负")
                    }
                }
                is MediaBlock -> {
                    val pl = mediaPlacements[bid]
                    if (pl == null) errors.add("媒体块缺少空间位置：${bid.value}")
                    else {
                        if (pl.width <= 0f || pl.height <= 0f) errors.add("媒体 ${bid.value} 宽高必须为正")
                        if (pl.occupancyWidth <= 0f || pl.occupancyHeight <= 0f) {
                            errors.add("媒体 ${bid.value} 占位宽高必须为正")
                        }
                        pl.placeholderWidth?.let { if (it <= 0f) errors.add("媒体 ${bid.value} 占位宽必须为正") }
                        pl.placeholderHeight?.let { if (it <= 0f) errors.add("媒体 ${bid.value} 占位高必须为正") }
                        if (pl.placeholderScale <= 0f) errors.add("媒体 ${bid.value} 占位缩放必须为正")
                        if (pl.cornerRadius < 0f) errors.add("媒体 ${bid.value} 圆角半径不能为负")
                        if (pl.shapeAspectRatio < 0f) errors.add("媒体 ${bid.value} 形状宽高比不能为负")
                    }
                }
                is PageBreakBlock -> Unit
            }
        }
        for ((bid, pl) in mediaPlacements) {
            val block = blocks[bid]
            if (block == null) errors.add("媒体位置引用了不存在的块：${bid.value}")
            else if (block !is MediaBlock) errors.add("媒体位置挂在了非媒体块上：${bid.value}")
            if (pl.pageIndex < 0) errors.add("媒体 ${bid.value} 页号为负")
        }
        return errors
    }
}
