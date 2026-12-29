package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max

/**
 * 旧 RichText JSON → 终局 Article 的一次性只读迁移。
 * 原则：正文绝不丢；能识别的样式/媒体/折叠/公式/链接/音频全部转成新模型；
 * 单条 span 坏掉只跳过该条，不能把整篇文字吞掉。
 *
 * 旧媒体没有完整空间数据时，新位置只能先给默认值；本迁移的核心是数据无损进入新模型，
 * 具体视觉重排由新编辑器排版计算。
 */
object LegacyRichTextMigration {

    fun interface MediaSizeProvider {
        /** 返回 (宽, 高)（px）；返回 null 时用回退估算。 */
        fun size(kind: MediaKind, source: String, widthPx: Int, legacyLines: Float): Pair<Float, Float>?
    }

    data class Options(
        val contentWidth: Float = 360f,
        val baseFontPx: Float = 15f,
        val density: Float = 1f,
        val quoteGapPx: Float = 16f * density,
        val mediaPadPx: Float = 3f * density,
        val mediaSizeProvider: MediaSizeProvider? = null
    )

    private data class MediaEntry(
        val start: Int,
        val end: Int,
        val block: MediaBlock,
        val placement: MediaPlacement
    )

    /**
     * 旧 RichText → Article。若旧正文含分页符 '\u000C'（旧 Flow 的 \f 页边界），
     * 按页拆分迁移：每页独立文字流/媒体页号，并在 logicalOrder 中插入 PageBreakBlock，
     * 不再把 '\f' 当普通字符留在正文里。
     */
    fun migrate(
        noteId: String,
        title: String,
        legacyJson: String,
        opts: Options = Options()
    ): Article {
        if (legacyJson.isBlank()) return emptyArticle(noteId, title)
        val rawRoot = try { JSONObject(legacyJson) } catch (_: Throwable) { null } ?: return migrateSinglePage(noteId, title, legacyJson, opts)
        val whole = rawRoot.optString("t", "")
        if (whole.indexOf('\u000C') < 0) return migrateSinglePage(noteId, title, legacyJson, opts)
        val parts = whole.split('\u000C')
        val srcSpans = rawRoot.optJSONArray("s") ?: JSONArray()
        val outBlocks = LinkedHashMap<BlockId, ContentBlock>()
        val outOrder = ArrayList<BlockId>()
        val outStreams = ArrayList<TextStream>()
        val outPlacements = LinkedHashMap<BlockId, MediaPlacement>()
        var base = 0
        for ((pageIdx, pageText) in parts.withIndex()) {
            val pageStart = base
            val pageEnd = base + pageText.length
            base = pageEnd + 1 // 跳过 
            val pageSpans = JSONArray()
            for (i in 0 until srcSpans.length()) {
                val e = srcSpans.optJSONArray(i) ?: continue
                val st = e.optInt(1, -1)
                val en = e.optInt(2, -1)
                if (st < 0 || en <= st) continue
                val cs = maxOf(st, pageStart)
                val ce = minOf(en, pageEnd)
                if (ce <= cs) continue
                val ne = JSONArray()
                for (k in 0 until e.length()) ne.put(e.opt(k))
                ne.put(1, cs - pageStart)
                ne.put(2, ce - pageStart)
                pageSpans.put(ne)
            }
            val pageRoot = JSONObject()
            pageRoot.put("t", pageText)
            pageRoot.put("s", pageSpans)
            val part = migrateSinglePage(noteId, title, pageRoot.toString(), opts)
            val prefix = "p${pageIdx}_"
            val idMap = HashMap<BlockId, BlockId>()
            fun mapId(id: BlockId): BlockId = idMap.getOrPut(id) { BlockId(prefix + id.value) }
            val pBlocks = LinkedHashMap<BlockId, ContentBlock>()
            for ((id, block) in part.blocks) {
                val nid = mapId(id)
                pBlocks[nid] = when (block) {
                    is TextBlock -> block.copy(
                        id = nid,
                        objects = block.objects.map { o ->
                            o.copy(
                                id = BlockId(prefix + o.id.value),
                                payload = if (o.kind == "fold") o.payload else o.payload
                            )
                        }
                    )
                    is com.sideroca.shinian.core.model.MediaBlock -> block.copy(id = nid)
                    else -> block
                }
            }
            val pOrder = ArrayList<BlockId>()
            for (id in part.logicalOrder) pOrder.add(mapId(id))
            val pStreams = part.streams.map { st ->
                TextStream(
                    id = StreamId(prefix + st.id.value),
                    pageIndex = pageIdx,
                    anchor = st.anchor,
                    blockIds = st.blockIds.map { mapId(it) },
                    home = null
                )
            }
            val pPl = LinkedHashMap<BlockId, MediaPlacement>()
            for ((id, pl) in part.mediaPlacements) pPl[mapId(id)] = pl.copy(pageIndex = pageIdx)
            outBlocks.putAll(pBlocks)
            outPlacements.putAll(pPl)
            outStreams.addAll(pStreams)
            outOrder.addAll(pOrder)
            if (pageIdx < parts.lastIndex) {
                val pb = BlockId("pb${pageIdx}")
                outBlocks[pb] = com.sideroca.shinian.core.model.PageBreakBlock(pb)
                outOrder.add(pb)
            }
        }
        return Article(
            id = noteId,
            title = title,
            blocks = outBlocks,
            logicalOrder = outOrder,
            streams = outStreams,
            mediaPlacements = outPlacements
        )
    }

    private fun migrateSinglePage(
        noteId: String,
        title: String,
        legacyJson: String,
        opts: Options = Options()
    ): Article {
        if (legacyJson.isBlank()) return emptyArticle(noteId, title)
        val root = try {
            JSONObject(legacyJson)
        } catch (_: Throwable) {
            // 连 JSON 都坏了：保留原始字符串为正文，不丢内容。
            return singleTextArticle(noteId, title, legacyJson, opts)
        }
        val rawText = root.optString("t", "")
        val spansArr = root.optJSONArray("s") ?: JSONArray()
        val entries = ArrayList<JSONArray>()
        for (i in 0 until spansArr.length()) spansArr.optJSONArray(i)?.let { entries.add(it) }

        // 1) 收集可迁移的媒体（位于正文占位符上的 IMG/GIF/VIDEO）
        val medias = ArrayList<MediaEntry>()
        val usedMediaStarts = HashSet<Int>()
        for (e in entries) {
            val type = e.optString(0)
            if (type != "IMG" && type != "GIF" && type != "VIDEO") continue
            val st = e.optInt(1, -1)
            val en = e.optInt(2, -1)
            if (st !in rawText.indices) continue
            if (st in usedMediaStarts) continue
            val path = e.optString(4, "")
            val w = e.optInt(3, 0).toFloat()
            if (path.isEmpty() || w <= 0f) continue
            val kind = when (type) {
                "GIF" -> MediaKind.GIF
                "VIDEO" -> MediaKind.VIDEO
                else -> MediaKind.IMAGE
            }
            val mode = e.optString(5, "inline")
            val lines = e.optDouble(6, 0.0).toFloat()
            val rotOff: Int
            val baseRot: Int
            val ex: Float
            val ey: Float
            val shapeStr: String
            val radius: Float
            if (type == "VIDEO") {
                rotOff = e.optInt(7, 0)
                baseRot = e.optInt(8, -1)
                ex = e.optDouble(9, -1.0).toFloat()
                ey = e.optDouble(10, -1.0).toFloat()
                shapeStr = e.optString(11, "rect")
                radius = e.optDouble(12, 0.0).toFloat()
            } else {
                rotOff = 0
                baseRot = -1
                ex = e.optDouble(7, -1.0).toFloat()
                ey = e.optDouble(8, -1.0).toFloat()
                shapeStr = e.optString(9, "rect")
                radius = e.optDouble(10, 0.0).toFloat()
            }
            val fallbackH = if (lines > 0f) lines * (opts.baseFontPx * 1.35f) else w * 0.75f
            val sized = opts.mediaSizeProvider?.size(kind, path, w.toInt(), lines)
            val mw = sized?.first?.takeIf { it > 0f } ?: w
            val mh = sized?.second?.takeIf { it > 0f } ?: fallbackH
            val x = if (ex >= 0f) ex else 0f
            val y = if (ey >= 0f) ey else 0f
            val mid = BlockId("m${medias.size}")
            val shape = when (shapeStr.lowercase()) {
                "round" -> MediaShape.ROUND
                "circle" -> MediaShape.CIRCLE
                else -> MediaShape.RECT
            }
            val block = MediaBlock(
                id = mid,
                kind = kind,
                source = path,
                rotationOffsetDeg = rotOff,
                baseRotationDeg = baseRot,
                legacyMode = mode,
                legacyLines = lines
            )
            val placement = MediaPlacement(
                pageIndex = 0,
                x = x, y = y, width = mw, height = mh,
                shape = shape,
                cornerRadius = radius,
                rotationDeg = 0f
            )
            medias.add(MediaEntry(st, max(en, st + 1), block, placement))
            usedMediaStarts.add(st)
        }
        medias.sortBy { it.start }

        // 2) 把正文按媒体占位符切成文字段，保留其余 span（样式/行内对象）。
        val blocks = LinkedHashMap<BlockId, ContentBlock>()
        val order = ArrayList<BlockId>()
        val placements = LinkedHashMap<BlockId, MediaPlacement>()
        val segmentMeta = ArrayList<SegmentMeta>()
        var mediaCursor = 0
        var textCursor = 0
        var textIndex = 0
        var objIndex = 0

        fun addTextSegment(segStart: Int, segEnd: Int, previousMediaIndex: Int, nextMediaIndex: Int) {
            if (segEnd < segStart) return
            // 空段不单独建块，除非整篇没有别的文字。
            val segText = rawText.substring(segStart, segEnd)
            if (segText.isEmpty()) return
            val bid = BlockId("t${textIndex++}")
            val spans = ArrayList<TextSpan>()
            val objects = ArrayList<InlineObject>()
            for (e in entries) {
                val type = e.optString(0)
                if (type == "IMG" || type == "GIF" || type == "VIDEO") continue
                val st = e.optInt(1, -1)
                val en = e.optInt(2, -1)
                if (st < 0 || en <= st) continue
                val clippedStart = max(st, segStart)
                val clippedEnd = minOf(en, segEnd)
                if (clippedEnd <= clippedStart) continue
                val localStart = clippedStart - segStart
                val localEnd = clippedEnd - segStart
                when (type) {
                    "B" -> {
                        val w = e.optDouble(3, 1.0).toFloat().let { if (it <= 0.01f) 1f else it }
                        spans.add(TextSpan(localStart, localEnd, TextStyle(bold = w)))
                    }
                    "I" -> spans.add(TextSpan(localStart, localEnd, TextStyle(italicSkew = 0.28f)))
                    "IT" -> {
                        val skew = e.optDouble(3, 0.28).toFloat().coerceIn(0f, 0.8f)
                        if (skew > 0f) spans.add(TextSpan(localStart, localEnd, TextStyle(italicSkew = skew)))
                    }
                    "U" -> spans.add(TextSpan(localStart, localEnd, TextStyle(underline = true)))
                    "S" -> spans.add(TextSpan(localStart, localEnd, TextStyle(strike = true)))
                    "SH" -> spans.add(TextSpan(localStart, localEnd, TextStyle(shadow = true)))
                    "SZ" -> {
                        val f = e.optDouble(3, 1.0).toFloat()
                        if (f > 0f && f != 1f) spans.add(TextSpan(localStart, localEnd, TextStyle(fontScale = f)))
                    }
                    "C" -> {
                        val c = e.optInt(3, 0)
                        if (c != 0) spans.add(TextSpan(localStart, localEnd, TextStyle(color = c)))
                    }
                    "A" -> {
                        val a = e.optInt(3, 255).coerceIn(0, 255)
                        if (a != 255) spans.add(TextSpan(localStart, localEnd, TextStyle(alpha = a)))
                    }
                    "Q" -> spans.add(TextSpan(localStart, localEnd, TextStyle(quoteIndent = opts.quoteGapPx)))
                    "PS" -> {
                        val v = e.optDouble(3, 1.0).toFloat().coerceIn(0.5f, 3f)
                        spans.add(TextSpan(localStart, localEnd, TextStyle(paragraphSizeHint = v)))
                    }
                    "PB" -> {
                        val c = e.optInt(3, 0)
                        val h = e.optInt(4, 35).coerceIn(0, 100)
                        if (c != 0) spans.add(TextSpan(localStart, localEnd, TextStyle(paperColor = c, paperHeightPct = h)))
                    }
                    "PX" -> spans.add(TextSpan(localStart, localEnd, TextStyle(paperAutoExclude = true)))
                    "FOLD" -> {
                        val raw = e.optString(3, "")
                        if (raw.isNotEmpty()) {
                            val title2 = e.optString(4, "")
                            val oid = BlockId("o${objIndex++}")
                            val labelLen = if (title2.isNotEmpty()) title2.length else 4
                            val width = max(48f * opts.density, labelLen * opts.baseFontPx * 0.9f + 34f * opts.density)
                            objects.add(
                                InlineObject(
                                    id = oid, start = localStart, end = localEnd,
                                    width = width,
                                    ascent = -opts.baseFontPx * 1.25f,
                                    descent = opts.baseFontPx * 0.35f,
                                    kind = "fold",
                                    payload = mapOf("hidden" to raw, "title" to title2)
                                )
                            )
                        }
                    }
                    "MATH" -> {
                        val latex = e.optString(3, "")
                        if (latex.isNotEmpty()) {
                            val display = e.optInt(4, 0) == 1
                            val oid = BlockId("o${objIndex++}")
                            val width = if (display) max(80f * opts.density, opts.contentWidth * 0.55f)
                            else max(36f * opts.density, latex.length * opts.baseFontPx * 0.55f)
                            objects.add(
                                InlineObject(
                                    id = oid, start = localStart, end = localEnd,
                                    width = width,
                                    ascent = -opts.baseFontPx * 1.5f,
                                    descent = opts.baseFontPx * 0.4f,
                                    kind = "math",
                                    payload = mapOf("latex" to latex, "display" to if (display) "1" else "0")
                                )
                            )
                        }
                    }
                    "LINK" -> {
                        val target = e.optLong(3, -1L)
                        val label = e.optString(4, "跳转笔记")
                        if (target > 0) {
                            val oid = BlockId("o${objIndex++}")
                            val width = max(56f * opts.density, label.length * opts.baseFontPx + 26f * opts.density)
                            objects.add(
                                InlineObject(
                                    id = oid, start = localStart, end = localEnd,
                                    width = width,
                                    ascent = -opts.baseFontPx * 1.2f,
                                    descent = opts.baseFontPx * 0.35f,
                                    kind = "link",
                                    payload = mapOf("targetId" to target.toString(), "label" to label)
                                )
                            )
                        }
                    }
                    "AUDIO" -> {
                        val path = e.optString(3, "")
                        val atitle = e.optString(4, "语音")
                        val dur = e.optLong(5, 0L)
                        if (path.isNotEmpty()) {
                            val oid = BlockId("o${objIndex++}")
                            objects.add(
                                InlineObject(
                                    id = oid, start = localStart, end = localEnd,
                                    width = 180f * opts.density,
                                    ascent = -opts.baseFontPx * 1.4f,
                                    descent = opts.baseFontPx * 0.4f,
                                    kind = "audio",
                                    payload = mapOf("path" to path, "title" to atitle, "durationMs" to dur.toString())
                                )
                            )
                        }
                    }
                }
            }
            blocks[bid] = TextBlock(bid, segText, spans, objects)
            order.add(bid)
            segmentMeta.add(SegmentMeta(bid, previousMediaIndex, nextMediaIndex))
        }

        // 按媒体位置切成段：段 i 在 media[i-1] 与 media[i] 之间
        for (mi in medias.indices) {
            val me = medias[mi]
            addTextSegment(textCursor, me.start, mi - 1, mi)
            blocks[me.block.id] = me.block
            placements[me.block.id] = me.placement
            order.add(me.block.id)
            textCursor = me.end
        }
        addTextSegment(textCursor, rawText.length, medias.lastIndex, -1)

        // 整篇无文字（比如只有图片/空笔记）：放一个空文字块和主流，保证可点击编辑。
        if (blocks.values.none { it is TextBlock }) {
            val bid = BlockId("t0")
            blocks[bid] = TextBlock(bid, "")
            order.add(0, bid)
            segmentMeta.add(SegmentMeta(bid, -1, if (medias.isNotEmpty()) 0 else -1))
        }

        // 3) 建文字流：旧笔记文字通常在媒体左侧/右侧；无媒体时只有一条主流。
        val streams = ArrayList<TextStream>()
        if (medias.isEmpty()) {
            val textIds = order.filter { blocks[it] is TextBlock }
            streams.add(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), textIds))
        } else {
            var streamNo = 0
            for (meta in segmentMeta) {
                val block = blocks[meta.blockId] as? TextBlock ?: continue
                val prev = meta.previousMediaIndex.takeIf { it in medias.indices }?.let { medias[it] }
                val next = meta.nextMediaIndex.takeIf { it in medias.indices }?.let { medias[it] }
                val anchor: StreamAnchor = when {
                    prev != null && next != null -> StreamAnchor(1f, max(prev.placement.y, next.placement.y) + 1f)
                    prev != null -> {
                        val rightStart = prev.placement.x + prev.placement.width + opts.mediaPadPx
                        val rightWidth = opts.contentWidth - rightStart
                        if (rightWidth >= opts.baseFontPx * 0.7f) {
                            StreamAnchor(opts.contentWidth - 1f, max(1f, prev.placement.y + 1f))
                        } else {
                            StreamAnchor(1f, prev.placement.y + prev.placement.height + opts.mediaPadPx + 1f)
                        }
                    }
                    next != null -> {
                        val leftWidth = next.placement.x - opts.mediaPadPx
                        if (leftWidth >= opts.baseFontPx * 0.7f) {
                            StreamAnchor(1f, max(1f, next.placement.y + 1f))
                        } else {
                            StreamAnchor(1f, next.placement.y + next.placement.height + opts.mediaPadPx + 1f)
                        }
                    }
                    else -> StreamAnchor(1f, 1f)
                }
                streams.add(
                    TextStream(
                        id = StreamId("s${streamNo++}"),
                        pageIndex = 0,
                        anchor = anchor,
                        blockIds = listOf(meta.blockId)
                    )
                )
                // 空文字块没有任何可见内容时也保留它所属流，便于继续输入。
                if (block.text.isEmpty()) continue
            }
        }
        return Article(
            id = noteId,
            title = title,
            blocks = blocks,
            logicalOrder = order,
            streams = streams,
            mediaPlacements = placements
        )
    }

    private data class SegmentMeta(
        val blockId: BlockId,
        val previousMediaIndex: Int,
        val nextMediaIndex: Int
    )

    private fun emptyArticle(noteId: String, title: String): Article =
        singleTextArticle(noteId, title, "", Options())

    private fun singleTextArticle(noteId: String, title: String, text: String, opts: Options): Article {
        val bid = BlockId("t0")
        return Article(
            id = noteId,
            title = title,
            blocks = mapOf(bid to TextBlock(bid, text)),
            logicalOrder = listOf(bid),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(bid))),
            mediaPlacements = emptyMap()
        )
    }
}
