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

enum class MediaShape { RECT, ROUND, CIRCLE }

/** 媒体在文章本地坐标中的固定空间数据（属于页，不随文字流动）。 */
data class MediaPlacement(
    val pageIndex: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val shape: MediaShape = MediaShape.RECT,
    val cornerRadius: Float = 0f,
    val rotationDeg: Float = 0f
)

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
    val mediaPlacements: Map<BlockId, MediaPlacement>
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
