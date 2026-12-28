package com.sideroca.shinian.core.model

/** 稳定内容块编号。字符串内容由调用方保证唯一；不要用列表下标当编号。 */
data class BlockId(val value: String)

/** 文字流编号（一条文字区域/写作流）。 */
data class StreamId(val value: String)

/** 文字样式（后续可扩展颜色/字体等；排版必须用的只有字号比例和引用缩进）。 */
data class TextStyle(
    val fontScale: Float = 1f,
    val quoteIndent: Float = 0f
)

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
    val kind: String = "object"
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
    val source: String = ""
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
 * 一条文字流 = 某块文字区域自己的写作序列。
 * [blockIds] 只是引用；文字内容仍在 Article.blocks 里，不复制一份。
 */
data class TextStream(
    val id: StreamId,
    val pageIndex: Int,
    val anchor: StreamAnchor,
    val blockIds: List<BlockId> = emptyList()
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
