package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream

/**
 * 终局编辑会话（纯模型，不依赖 Android）：
 * - 唯一文档是 Article；
 * - 光标是完整 CaretPosition；
 * - 所有修改都进撤销栈；
 * - 空区域点击得到虚拟写作位置；第一次输入才在对应文字流里生成真正的文字块/空行。
 */
class EditorSession(
    initialArticle: Article,
    initialCaret: CaretPosition? = null,
    val pageIndex: Int = 0
) {
    var article: Article = initialArticle
        private set
    var caret: CaretPosition? = initialCaret
        private set
    var selectedMedia: BlockId? = null
        private set

    private data class Snapshot(
        val article: Article,
        val caret: CaretPosition?,
        val selectedMedia: BlockId?
    )

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var restoring = false
    private var idCounter = 0

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun layout(
        config: StreamLayoutConfig,
        measurer: TextMeasurer,
        fallback: Map<StreamId, StreamId> = emptyMap()
    ): PageLayoutResult = ArticleLayout.layout(article, pageIndex, config, measurer, fallback)

    private fun pushUndo() {
        if (restoring) return
        undoStack.addLast(Snapshot(article, caret, selectedMedia))
        while (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
    }

    fun clearHistory() {
        undoStack.clear(); redoStack.clear()
    }

    fun undo(): Boolean {
        val snap = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(Snapshot(article, caret, selectedMedia))
        restoring = true
        article = snap.article
        caret = snap.caret
        selectedMedia = snap.selectedMedia
        restoring = false
        return true
    }

    fun redo(): Boolean {
        val snap = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(Snapshot(article, caret, selectedMedia))
        restoring = true
        article = snap.article
        caret = snap.caret
        selectedMedia = snap.selectedMedia
        restoring = false
        return true
    }

    /** 点击：设置完整光标或选中媒体；不修改文档，因此不进撤销栈。 */
    fun placeCaretAt(page: PageLayoutResult, x: Float, y: Float): PageHit {
        val hit = page.hitTest(x, y)
        when (hit) {
            is PageHit.Caret -> {
                caret = hit.position
                selectedMedia = null
            }
            is PageHit.Media -> selectedMedia = hit.blockId
            PageHit.None -> Unit
        }
        return hit
    }

    fun clearSelection() {
        selectedMedia = null
    }

    /** 输入文字（含换行符）。空区域/虚拟行会先物化对应文字流里的块和前导空行。 */
    fun insertText(text: String, page: PageLayoutResult? = null): Boolean {
        if (text.isEmpty()) return false
        if (caret == null) {
            val first = article.streams.firstOrNull { it.pageIndex == pageIndex } ?: return false
            caret = CaretPosition(
                pageIndex = pageIndex,
                streamId = first.id,
                blockId = null,
                offsetInBlock = 0,
                affinity = CaretAffinity.DOWNSTREAM,
                virtualY = first.anchor.y,
                virtualRowIndex = 0
            )
        }
        val pos = caret!!
        if (pos.pageIndex != pageIndex) return false
        val stream = article.streams.firstOrNull { it.id == pos.streamId } ?: return false

        if (pos.blockId == null) {
            // 空区域写作位置：按虚拟行生成前导空段落，再写字。
            val existingLines = page?.stream(pos.streamId)?.lines?.size ?: 0
            val virtualRow = if (pos.virtualRowIndex >= 0) pos.virtualRowIndex else existingLines
            val leading = (virtualRow - existingLines).coerceAtLeast(0)
            val newId = nextBlockId("t")
            val leadingText = "\n".repeat(leading)
            val blockText = leadingText + text
            val block = TextBlock(newId, blockText)
            pushUndo()
            val newBlocks = LinkedHashMap(article.blocks)
            newBlocks[newId] = block
            val newStreams = article.streams.map {
                if (it.id == stream.id) it.copy(blockIds = it.blockIds + newId) else it
            }
            val newOrder = insertInLogicalOrder(newId, stream.blockIds.toSet())
            article = article.copy(blocks = newBlocks, streams = newStreams, logicalOrder = newOrder)
            caret = CaretPosition(
                pageIndex = pageIndex,
                streamId = stream.id,
                blockId = newId,
                offsetInBlock = leadingText.length + text.length,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = -1
            )
            selectedMedia = null
            return true
        }

        val block = article.blocks[pos.blockId] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        val newText = block.text.substring(0, at) + text + block.text.substring(at)
        val newBlock = block.copy(
            text = newText,
            spans = shiftSpansInsert(block.spans, at, text.length),
            objects = shiftObjectsInsert(block.objects, at, text.length)
        )
        pushUndo()
        replaceBlock(newBlock)
        caret = pos.copy(
            offsetInBlock = at + text.length,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1,
            virtualY = null,
            virtualRowIndex = -1
        )
        selectedMedia = null
        return true
    }

    /** 退格：删除光标前字符；在文字块开头则与同一文字流的上一个文字块合并。保留光标删媒体的规则，媒体删除由后续命令层处理。 */
    fun deleteBackward(count: Int = 1): Boolean {
        val pos = caret ?: return false
        val bid = pos.blockId ?: return false
        val block = article.blocks[bid] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)

        if (at > 0) {
            val start = moveBackCodePoints(block.text, at, count.coerceAtLeast(1))
            if (start == at) return false
            val removed = at - start
            val newText = block.text.removeRange(start, at)
            val newBlock = block.copy(
                text = newText,
                spans = shiftSpansDelete(block.spans, start, at),
                objects = shiftObjectsDelete(block.objects, start, at)
            )
            pushUndo()
            replaceBlock(newBlock)
            caret = pos.copy(
                offsetInBlock = start,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = -1,
                virtualY = null,
                virtualRowIndex = -1
            )
            return true
        }

        // 块首：如果逻辑顺序前一个是媒体，光标退格先删媒体（保留用户要求的“光标可删除媒体”）。
        val orderIdx = article.logicalOrder.indexOf(bid)
        if (orderIdx > 0) {
            val prevLogical = article.blocks[article.logicalOrder[orderIdx - 1]]
            if (prevLogical is com.sideroca.shinian.core.model.MediaBlock) {
                return deleteMediaBlock(prevLogical.id)
            }
        }

        // 块首：合并同流上一个文字块
        val stream = article.streams.firstOrNull { it.id == pos.streamId } ?: return false
        val idx = stream.blockIds.indexOf(bid)
        if (idx <= 0) return false
        val prevId = stream.blockIds[idx - 1]
        val prev = article.blocks[prevId] as? TextBlock ?: return false
        val prevLen = prev.text.length
        val merged = prev.copy(
            text = prev.text + block.text,
            spans = prev.spans + block.spans.map {
                it.copy(start = it.start + prevLen, end = it.end + prevLen)
            },
            objects = prev.objects + block.objects.map {
                it.copy(start = it.start + prevLen, end = it.end + prevLen)
            }
        )
        pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[prevId] = merged
        newBlocks.remove(bid)
        val newStreams = article.streams.map {
            if (it.id == stream.id) it.copy(blockIds = it.blockIds.filter { x -> x != bid }) else it
        }
        val newOrder = article.logicalOrder.filter { it != bid }
        article = article.copy(blocks = newBlocks, streams = newStreams, logicalOrder = newOrder)
        caret = CaretPosition(
            pageIndex = pageIndex,
            streamId = stream.id,
            blockId = prevId,
            offsetInBlock = prevLen,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        selectedMedia = null
        return true
    }

    /** 向前删除（Delete 键）：删光标后字符；块尾则吞并同一文字流下一个文字块。 */
    fun deleteForward(count: Int = 1): Boolean {
        val pos = caret ?: return false
        val bid = pos.blockId ?: return false
        val block = article.blocks[bid] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        if (at < block.text.length) {
            val end = moveForwardCodePoints(block.text, at, count.coerceAtLeast(1))
            val newText = block.text.removeRange(at, end)
            val newBlock = block.copy(
                text = newText,
                spans = shiftSpansDelete(block.spans, at, end),
                objects = shiftObjectsDelete(block.objects, at, end)
            )
            pushUndo()
            replaceBlock(newBlock)
            caret = pos.copy(
                offsetInBlock = at,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = -1
            )
            return true
        }
        // 块尾：如果逻辑顺序后一个是媒体，向前删除先删媒体。
        val orderIdx = article.logicalOrder.indexOf(bid)
        if (orderIdx >= 0 && orderIdx + 1 < article.logicalOrder.size) {
            val nextLogical = article.blocks[article.logicalOrder[orderIdx + 1]]
            if (nextLogical is com.sideroca.shinian.core.model.MediaBlock) {
                return deleteMediaBlock(nextLogical.id)
            }
        }
        val stream = article.streams.firstOrNull { it.id == pos.streamId } ?: return false
        val idx = stream.blockIds.indexOf(bid)
        if (idx < 0 || idx + 1 >= stream.blockIds.size) return false
        val nextId = stream.blockIds[idx + 1]
        val next = article.blocks[nextId] as? TextBlock ?: return false
        val merged = block.copy(
            text = block.text + next.text,
            spans = block.spans + next.spans.map {
                it.copy(start = it.start + block.text.length, end = it.end + block.text.length)
            },
            objects = block.objects + next.objects.map {
                it.copy(start = it.start + block.text.length, end = it.end + block.text.length)
            }
        )
        pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[bid] = merged
        newBlocks.remove(nextId)
        val newStreams = article.streams.map {
            if (it.id == stream.id) it.copy(blockIds = it.blockIds.filter { x -> x != nextId }) else it
        }
        val newOrder = article.logicalOrder.filter { it != nextId }
        article = article.copy(blocks = newBlocks, streams = newStreams, logicalOrder = newOrder)
        caret = pos.copy(offsetInBlock = block.text.length, rowHint = -1)
        return true
    }

    /** 删除媒体块及其空间位置；内容块编号从逻辑顺序移除；可撤销。 */
    fun deleteMediaBlock(blockId: BlockId): Boolean {
        val block = article.blocks[blockId] as? com.sideroca.shinian.core.model.MediaBlock ?: return false
        pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks.remove(blockId)
        val newPlacements = LinkedHashMap(article.mediaPlacements)
        newPlacements.remove(blockId)
        val newOrder = article.logicalOrder.filter { it != blockId }
        article = article.copy(
            blocks = newBlocks,
            mediaPlacements = newPlacements,
            logicalOrder = newOrder
        )
        if (selectedMedia == blockId) selectedMedia = null
        return true
    }

    fun insertNewline(page: PageLayoutResult? = null): Boolean = insertText("\n", page)

    /** 给输入法检查光标前后文用（只读，不暴露可变文本）。 */
    fun textBeforeCursor(maxChars: Int): String {
        val pos = caret ?: return ""
        val bid = pos.blockId ?: return ""
        val b = article.blocks[bid] as? TextBlock ?: return ""
        val at = pos.offsetInBlock.coerceIn(0, b.text.length)
        val from = (at - maxChars.coerceAtLeast(0)).coerceAtLeast(0)
        return b.text.substring(from, at)
    }

    fun textAfterCursor(maxChars: Int): String {
        val pos = caret ?: return ""
        val bid = pos.blockId ?: return ""
        val b = article.blocks[bid] as? TextBlock ?: return ""
        val at = pos.offsetInBlock.coerceIn(0, b.text.length)
        val to = (at + maxChars.coerceAtLeast(0)).coerceAtMost(b.text.length)
        return b.text.substring(at, to)
    }

    private fun replaceBlock(newBlock: TextBlock) {
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[newBlock.id] = newBlock
        article = article.copy(blocks = newBlocks)
    }

    private fun nextBlockId(prefix: String): BlockId {
        while (true) {
            val candidate = BlockId("${prefix}_${idCounter++}")
            if (!article.blocks.containsKey(candidate)) return candidate
        }
    }

    private fun insertInLogicalOrder(newId: BlockId, streamBlocksBefore: Set<BlockId>): List<BlockId> {
        val order = article.logicalOrder.toMutableList()
        var insertAt = order.size
        for (i in order.indices.reversed()) {
            if (order[i] in streamBlocksBefore) {
                insertAt = i + 1
                break
            }
        }
        order.add(insertAt, newId)
        return order
    }

    private fun moveBackCodePoints(s: String, from: Int, count: Int): Int {
        var p = from
        repeat(count) {
            if (p <= 0) return p
            p = s.offsetByCodePoints(p, -1)
        }
        return p
    }

    private fun moveForwardCodePoints(s: String, from: Int, count: Int): Int {
        var p = from
        repeat(count) {
            if (p >= s.length) return p
            p = s.offsetByCodePoints(p, 1)
        }
        return p
    }

    private fun shiftSpansInsert(spans: List<TextSpan>, at: Int, len: Int): List<TextSpan> =
        spans.mapNotNull { sp ->
            val ns = when {
                sp.end <= at -> sp
                sp.start >= at -> sp.copy(start = sp.start + len, end = sp.end + len)
                else -> sp.copy(end = sp.end + len)
            }
            if (ns.end > ns.start) ns else null
        }

    private fun shiftSpansDelete(spans: List<TextSpan>, start: Int, end: Int): List<TextSpan> {
        val len = end - start
        return spans.mapNotNull { sp ->
            if (sp.end <= start) sp
            else if (sp.start >= end) sp.copy(start = sp.start - len, end = sp.end - len)
            else {
                val ns = if (sp.start >= end) sp.start - len else minOf(sp.start, start)
                val ne = if (sp.end >= end) sp.end - len else if (sp.end <= start) sp.end else start
                sp.copy(start = ns.coerceAtLeast(0), end = ne.coerceAtLeast(0))
            }.takeIf { it.end > it.start }
        }
    }

    private fun shiftObjectsInsert(objects: List<InlineObject>, at: Int, len: Int): List<InlineObject> =
        objects.map { o ->
            when {
                o.end <= at -> o
                o.start >= at -> o.copy(start = o.start + len, end = o.end + len)
                else -> o.copy(end = o.end + len)
            }
        }

    private fun shiftObjectsDelete(objects: List<InlineObject>, start: Int, end: Int): List<InlineObject> {
        val len = end - start
        return objects.mapNotNull { o ->
            if (o.end <= start) o
            else if (o.start >= end) o.copy(start = o.start - len, end = o.end - len)
            else {
                val ns = if (o.start >= end) o.start - len else minOf(o.start, start)
                val ne = if (o.end >= end) o.end - len else if (o.end <= start) o.end else start
                if (ne > ns) o.copy(start = ns, end = ne) else null
            }
        }
    }
}
