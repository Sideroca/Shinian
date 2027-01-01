package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaCropRect
import com.sideroca.shinian.core.model.MediaFillRule
import com.sideroca.shinian.core.model.MediaFootprint
import com.sideroca.shinian.core.model.MediaPoint
import com.sideroca.shinian.core.model.MediaRing
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.PageBreakBlock
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.StreamHome
import com.sideroca.shinian.core.model.TextStyle
import org.json.JSONArray
import org.json.JSONObject

/**
 * 终局保存格式 v2（内容与空间布局分开、对象编号稳定、带格式版本）。
 * 这是新编辑器唯一保存格式；旧 RichText JSON 由迁移器一次性读入。
 */
object ArticleCodec {
    const val FORMAT_VERSION = 2

    fun encode(article: Article): String {
        val root = JSONObject()
        root.put("formatVersion", FORMAT_VERSION)
        root.put("id", article.id)
        root.put("title", article.title)

        val order = JSONArray()
        for (id in article.logicalOrder) order.put(id.value)
        root.put("order", order)

        val blocks = JSONArray()
        val seen = HashSet<BlockId>()
        val blockOrder = ArrayList<BlockId>()
        blockOrder.addAll(article.logicalOrder)
        for (id in article.blocks.keys) if (!seen.contains(id)) blockOrder.add(id)
        for (id in blockOrder) {
            if (!seen.add(id)) continue
            val block = article.blocks[id] ?: continue
            blocks.put(encodeBlock(block))
        }
        root.put("blocks", blocks)

        val streams = JSONArray()
        for (st in article.streams) {
            val o = JSONObject()
            o.put("id", st.id.value)
            o.put("page", st.pageIndex)
            o.put("anchorX", st.anchor.x.toDouble())
            o.put("anchorY", st.anchor.y.toDouble())
            st.home?.let { h ->
                o.put("homeX0", h.x0.toDouble())
                o.put("homeX1", h.x1.toDouble())
                o.put("homeY0", h.y0.toDouble())
                o.put("homeY1", h.y1.toDouble())
            }
            val ids = JSONArray()
            for (id in st.blockIds) ids.put(id.value)
            o.put("blocks", ids)
            streams.put(o)
        }
        root.put("streams", streams)

        val media = JSONArray()
        for ((id, pl) in article.mediaPlacements) {
            val o = JSONObject()
            o.put("id", id.value)
            o.put("page", pl.pageIndex)
            o.put("x", pl.x.toDouble()); o.put("y", pl.y.toDouble())
            o.put("width", pl.width.toDouble()); o.put("height", pl.height.toDouble())
            o.put("shape", pl.shape.name)
            o.put("cornerRadius", pl.cornerRadius.toDouble())
            o.put("rotationDeg", pl.rotationDeg.toDouble())
            // 新增字段只在非默认时写出：旧笔记 encode 结果保持旧格式，旧 JSON decode 结果保持默认值。
            pl.placeholderWidth?.let { o.put("placeholderWidth", it.toDouble()) }
            pl.placeholderHeight?.let { o.put("placeholderHeight", it.toDouble()) }
            if (pl.placeholderScale != 1f) o.put("placeholderScale", pl.placeholderScale.toDouble())
            if (pl.placeholderFixed) o.put("placeholderFixed", true)
            if (pl.shapeAspectRatio != 0f) o.put("shapeAspectRatio", pl.shapeAspectRatio.toDouble())
            if (pl.customShapePath.isNotEmpty()) o.put("customShapePath", pl.customShapePath)
            if (pl.customPolygonPoints.isNotEmpty()) o.put("customPolygonPoints", pl.customPolygonPoints)
            if (pl.layoutContour != LayoutContourMode.OCCUPANCY_RECT) {
                o.put("layoutContour", pl.layoutContour.name)
            }
            pl.anchorBlockId?.let { ab ->
                o.put("anchorBlock", ab.value)
                o.put("anchorOffset", pl.anchorOffset)
            }
            pl.footprint?.let { fp ->
                o.put("footprint", JSONObject().apply {
                    put("fillRule", fp.fillRule.name)
                    put("crop", JSONArray().apply {
                        put(fp.crop.left.toDouble()); put(fp.crop.top.toDouble())
                        put(fp.crop.right.toDouble()); put(fp.crop.bottom.toDouble())
                    })
                    put("rings", JSONArray().apply {
                        for (ring in fp.rings) {
                            put(JSONArray().apply {
                                for (p in ring.points) {
                                    put(JSONArray().apply {
                                        put(p.x.toDouble()); put(p.y.toDouble())
                                    })
                                }
                            })
                        }
                    })
                })
            }
            media.put(o)
        }
        root.put("media", media)
        if (article.flowRegions.isNotEmpty()) {
            root.put("flowRegions", JSONArray(com.sideroca.shinian.core.flow.FlowRegionCodec.encode(article.flowRegions)))
        }
        if (article.flowBlockRegions.isNotEmpty()) {
            root.put("flowBlockRegions", JSONArray().apply {
                for ((bid, rid) in article.flowBlockRegions) put(JSONObject().apply {
                    put("block", bid.value); put("region", rid)
                })
            })
        }
        if (article.flowBreaks.isNotEmpty()) {
            root.put("flowBreaks", JSONArray().apply {
                for (b in article.flowBreaks) put(JSONObject().apply {
                    put("block", b.blockId.value); put("offset", b.offset)
                })
            })
        }
        return root.toString()
    }

    fun decode(json: String): Article? {
        if (json.isBlank()) return null
        return try {
            val root = JSONObject(json)
            if (root.optInt("formatVersion", 0) != FORMAT_VERSION) return null
            val id = root.optString("id", "")
            val title = root.optString("title", "")

            val orderArr = root.optJSONArray("order") ?: JSONArray()
            val order = ArrayList<BlockId>()
            for (i in 0 until orderArr.length()) order.add(BlockId(orderArr.optString(i)))

            val blocks = LinkedHashMap<BlockId, ContentBlock>()
            val blockArr = root.optJSONArray("blocks") ?: JSONArray()
            for (i in 0 until blockArr.length()) {
                val o = blockArr.optJSONObject(i) ?: continue
                val b = decodeBlock(o) ?: continue
                blocks[b.id] = b
            }

            val streams = ArrayList<TextStream>()
            val streamArr = root.optJSONArray("streams") ?: JSONArray()
            for (i in 0 until streamArr.length()) {
                val o = streamArr.optJSONObject(i) ?: continue
                val ids = ArrayList<BlockId>()
                val ba = o.optJSONArray("blocks") ?: JSONArray()
                for (j in 0 until ba.length()) ids.add(BlockId(ba.optString(j)))
                streams.add(
                    TextStream(
                        id = StreamId(o.optString("id")),
                        pageIndex = o.optInt("page", 0),
                        anchor = StreamAnchor(
                            o.optDouble("anchorX", 0.0).toFloat(),
                            o.optDouble("anchorY", 0.0).toFloat()
                        ),
                        blockIds = ids,
                        home = if (o.has("homeX0") && o.has("homeX1")) {
                            StreamHome(
                                o.optDouble("homeX0", 0.0).toFloat(),
                                o.optDouble("homeX1", 0.0).toFloat(),
                                o.optDouble("homeY0", 0.0).toFloat(),
                                o.optDouble("homeY1", 0.0).toFloat()
                            )
                        } else null
                    )
                )
            }

            val placements = LinkedHashMap<BlockId, MediaPlacement>()
            val mediaArr = root.optJSONArray("media") ?: JSONArray()
            for (i in 0 until mediaArr.length()) {
                val o = mediaArr.optJSONObject(i) ?: continue
                val bid = BlockId(o.optString("id"))
                placements[bid] = MediaPlacement(
                    pageIndex = o.optInt("page", 0),
                    x = o.optDouble("x", 0.0).toFloat(),
                    y = o.optDouble("y", 0.0).toFloat(),
                    width = o.optDouble("width", 1.0).toFloat(),
                    height = o.optDouble("height", 1.0).toFloat(),
                    shape = MediaShape.fromKey(o.optString("shape", "RECT")),
                    cornerRadius = o.optDouble("cornerRadius", 0.0).toFloat(),
                    rotationDeg = o.optDouble("rotationDeg", 0.0).toFloat(),
                    placeholderWidth = if (o.has("placeholderWidth") && !o.isNull("placeholderWidth")) {
                        o.optDouble("placeholderWidth", 0.0).toFloat()
                    } else null,
                    placeholderHeight = if (o.has("placeholderHeight") && !o.isNull("placeholderHeight")) {
                        o.optDouble("placeholderHeight", 0.0).toFloat()
                    } else null,
                    placeholderScale = o.optDouble("placeholderScale", 1.0).toFloat(),
                    placeholderFixed = o.optBoolean("placeholderFixed", false),
                    shapeAspectRatio = o.optDouble("shapeAspectRatio", 0.0).toFloat(),
                    customShapePath = o.optString("customShapePath", ""),
                    customPolygonPoints = o.optString("customPolygonPoints", ""),
                    layoutContour = when (o.optString("layoutContour", "OCCUPANCY_RECT")) {
                        "OCCUPANCY_SHAPE" -> LayoutContourMode.OCCUPANCY_SHAPE
                        else -> LayoutContourMode.OCCUPANCY_RECT
                    },
                    anchorBlockId = o.optString("anchorBlock", "").takeIf { it.isNotEmpty() }?.let { BlockId(it) },
                    anchorOffset = o.optInt("anchorOffset", -1),
                    footprint = parseFootprint(o.optJSONObject("footprint"))
                )
            }
            val rawBreaks = root.optJSONArray("flowBreaks")?.let { ba ->
                (0 until ba.length()).mapNotNull { i ->
                    val o = ba.optJSONObject(i) ?: return@mapNotNull null
                    val bid = o.optString("block", "").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    com.sideroca.shinian.core.flow.FlowBreak(BlockId(bid), o.optInt("offset", 0))
                }
            }.orEmpty()
            val rawFlowBlockRegions = LinkedHashMap<BlockId, String>()
            root.optJSONArray("flowBlockRegions")?.let { fa ->
                for (i in 0 until fa.length()) {
                    val o = fa.optJSONObject(i) ?: continue
                    val bid = o.optString("block", "").takeIf { it.isNotEmpty() } ?: continue
                    val rid = o.optString("region", "").takeIf { it.isNotEmpty() } ?: continue
                    rawFlowBlockRegions[BlockId(bid)] = rid
                }
            }
            val decodedRegions = root.optJSONArray("flowRegions")
                ?.let { com.sideroca.shinian.core.flow.FlowRegionCodec.decode(it) }.orEmpty()
            val flowBlockRegions = com.sideroca.shinian.core.flow.FlowBlockRegionMaintenance.sanitize(
                rawFlowBlockRegions, blocks, decodedRegions.mapTo(HashSet()) { it.id }
            )
            Article(
                id, title, blocks, order, streams, placements,
                flowRegions = decodedRegions,
                flowBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(rawBreaks, blocks),
                flowBlockRegions = flowBlockRegions
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseFootprint(o: JSONObject?): MediaFootprint? {
        if (o == null) return null
        val cropArr = o.optJSONArray("crop")
        val crop = if (cropArr != null && cropArr.length() >= 4) {
            MediaCropRect(
                cropArr.optDouble(0, 0.0).toFloat(),
                cropArr.optDouble(1, 0.0).toFloat(),
                cropArr.optDouble(2, 1.0).toFloat(),
                cropArr.optDouble(3, 1.0).toFloat()
            ).sanitized()
        } else MediaCropRect()
        val ringsArr = o.optJSONArray("rings") ?: return null
        val rings = ArrayList<MediaRing>()
        for (i in 0 until ringsArr.length()) {
            val ra = ringsArr.optJSONArray(i) ?: continue
            val pts = ArrayList<MediaPoint>()
            for (j in 0 until ra.length()) {
                val pa = ra.optJSONArray(j) ?: continue
                if (pa.length() >= 2) {
                    val x = pa.optDouble(0, Double.NaN).toFloat()
                    val y = pa.optDouble(1, Double.NaN).toFloat()
                    if (x.isFinite() && y.isFinite()) pts.add(MediaPoint(x, y))
                }
            }
            if (pts.size >= 3) rings.add(MediaRing(pts))
        }
        val rule = when (o.optString("fillRule", "EVEN_ODD")) {
            "EVEN_ODD" -> MediaFillRule.EVEN_ODD
            else -> MediaFillRule.EVEN_ODD
        }
        return MediaFootprint(rings, crop, rule).sanitized()
    }

    private fun encodeBlock(block: ContentBlock): JSONObject {
        val o = JSONObject()
        o.put("id", block.id.value)
        when (block) {
            is TextBlock -> {
                o.put("type", "text")
                o.put("text", block.text)
                val spans = JSONArray()
                for (sp in block.spans) {
                    val so = JSONObject()
                    so.put("start", sp.start); so.put("end", sp.end)
                    so.put("style", encodeStyle(sp.style))
                    spans.put(so)
                }
                o.put("spans", spans)
                val objs = JSONArray()
                for (obj in block.objects) {
                    val oo = JSONObject()
                    oo.put("id", obj.id.value)
                    oo.put("start", obj.start); oo.put("end", obj.end)
                    oo.put("width", obj.width.toDouble())
                    oo.put("ascent", obj.ascent.toDouble()); oo.put("descent", obj.descent.toDouble())
                    oo.put("kind", obj.kind)
                    val pay = JSONObject()
                    for ((k, v) in obj.payload) pay.put(k, v)
                    oo.put("payload", pay)
                    objs.put(oo)
                }
                o.put("objects", objs)
            }
            is MediaBlock -> {
                o.put("type", "media")
                o.put("kind", block.kind.name)
                o.put("source", block.source)
                o.put("rotationOffsetDeg", block.rotationOffsetDeg)
                o.put("baseRotationDeg", block.baseRotationDeg)
                o.put("legacyMode", block.legacyMode)
                o.put("legacyLines", block.legacyLines.toDouble())
            }
            is PageBreakBlock -> o.put("type", "pageBreak")
        }
        return o
    }

    private fun decodeBlock(o: JSONObject): ContentBlock? {
        val id = BlockId(o.optString("id"))
        if (id.value.isEmpty()) return null
        return when (o.optString("type")) {
            "text" -> {
                val spans = ArrayList<TextSpan>()
                val sa = o.optJSONArray("spans") ?: JSONArray()
                for (i in 0 until sa.length()) {
                    val so = sa.optJSONObject(i) ?: continue
                    val style = so.optJSONObject("style")?.let { decodeStyle(it) } ?: TextStyle()
                    spans.add(TextSpan(so.optInt("start"), so.optInt("end"), style))
                }
                val objs = ArrayList<InlineObject>()
                val oa = o.optJSONArray("objects") ?: JSONArray()
                for (i in 0 until oa.length()) {
                    val oo = oa.optJSONObject(i) ?: continue
                    val pay = LinkedHashMap<String, String>()
                    oo.optJSONObject("payload")?.let { pj ->
                        val it = pj.keys()
                        while (it.hasNext()) {
                            val k = it.next()
                            pay[k] = pj.optString(k, "")
                        }
                    }
                    objs.add(
                        InlineObject(
                            id = BlockId(oo.optString("id")),
                            start = oo.optInt("start"), end = oo.optInt("end"),
                            width = oo.optDouble("width", 0.0).toFloat(),
                            ascent = oo.optDouble("ascent", -1.0).toFloat(),
                            descent = oo.optDouble("descent", 0.0).toFloat(),
                            kind = oo.optString("kind", "object"),
                            payload = pay
                        )
                    )
                }
                TextBlock(id, o.optString("text"), spans, objs)
            }
            "media" -> MediaBlock(
                id = id,
                kind = runCatching { MediaKind.valueOf(o.optString("kind", "IMAGE")) }.getOrDefault(MediaKind.IMAGE),
                source = o.optString("source", ""),
                rotationOffsetDeg = o.optInt("rotationOffsetDeg", 0),
                baseRotationDeg = o.optInt("baseRotationDeg", -1),
                legacyMode = o.optString("legacyMode", ""),
                legacyLines = o.optDouble("legacyLines", 0.0).toFloat()
            )
            "pageBreak" -> PageBreakBlock(id)
            else -> null
        }
    }

    private fun encodeStyle(s: TextStyle): JSONObject = JSONObject().apply {
        put("fontScale", s.fontScale.toDouble())
        put("quoteIndent", s.quoteIndent.toDouble())
        put("bold", s.bold.toDouble())
        put("italicSkew", s.italicSkew.toDouble())
        put("underline", s.underline)
        put("strike", s.strike)
        put("shadow", s.shadow)
        if (s.color == null) put("color", JSONObject.NULL) else put("color", s.color)
        put("alpha", s.alpha)
        if (s.paragraphSizeHint == null) put("paragraphSizeHint", JSONObject.NULL) else put("paragraphSizeHint", s.paragraphSizeHint.toDouble())
        if (s.paperColor == null) put("paperColor", JSONObject.NULL) else put("paperColor", s.paperColor)
        put("paperHeightPct", s.paperHeightPct)
        put("paperAutoExclude", s.paperAutoExclude)
        put("paragraphGapPx", s.paragraphGapPx.toDouble())
        s.fontFamily?.takeIf { it.isNotBlank() }?.let { ff -> put("fontFamily", ff) }
        s.underlineColor?.let { put("underlineColor", it) }
        s.underlineOffsetEm?.let { put("underlineOffsetEm", it.toDouble()) }
        s.underlineWidthEm?.let { put("underlineWidthEm", it.toDouble()) }
        s.glyphAdjust?.takeIf { !it.isDefault }?.let { ga ->
            put("glyphAdjust", JSONObject().apply {
                put("spaceBeforeEm", ga.spaceBeforeEm.toDouble())
                put("spaceAfterEm", ga.spaceAfterEm.toDouble())
                put("offsetXEm", ga.offsetXEm.toDouble())
                put("offsetYEm", ga.offsetYEm.toDouble())
                if (ga.hangToPrevLine) put("hangToPrevLine", true)
                if (ga.pitchDeg != 0f) put("pitchDeg", ga.pitchDeg.toDouble())
                if (ga.rotationDeg != 0f) put("rotationDeg", ga.rotationDeg.toDouble())
            })
        }
    }

    private fun decodeStyle(o: JSONObject): TextStyle = TextStyle(
        fontScale = o.optDouble("fontScale", 1.0).toFloat(),
        quoteIndent = o.optDouble("quoteIndent", 0.0).toFloat(),
        bold = o.optDouble("bold", 0.0).toFloat(),
        italicSkew = o.optDouble("italicSkew", 0.0).toFloat(),
        underline = o.optBoolean("underline", false),
        strike = o.optBoolean("strike", false),
        shadow = o.optBoolean("shadow", false),
        color = if (o.has("color") && !o.isNull("color")) o.optLong("color").toInt() else null,
        alpha = o.optInt("alpha", 255),
        paragraphSizeHint = if (o.has("paragraphSizeHint") && !o.isNull("paragraphSizeHint")) o.optDouble("paragraphSizeHint").toFloat() else null,
        paperColor = if (o.has("paperColor") && !o.isNull("paperColor")) o.optLong("paperColor").toInt() else null,
        paperHeightPct = o.optInt("paperHeightPct", 35),
        paperAutoExclude = o.optBoolean("paperAutoExclude", false),
        paragraphGapPx = o.optDouble("paragraphGapPx", 0.0).toFloat(),
        fontFamily = o.optString("fontFamily", "").takeIf { it.isNotBlank() },
        underlineColor = if (o.has("underlineColor") && !o.isNull("underlineColor")) o.optLong("underlineColor").toInt() else null,
        underlineOffsetEm = if (o.has("underlineOffsetEm") && !o.isNull("underlineOffsetEm")) o.optDouble("underlineOffsetEm").toFloat() else null,
        underlineWidthEm = if (o.has("underlineWidthEm") && !o.isNull("underlineWidthEm")) o.optDouble("underlineWidthEm").toFloat() else null,
        glyphAdjust = o.optJSONObject("glyphAdjust")?.let { ga ->
            GlyphAdjust(
                spaceBeforeEm = ga.optDouble("spaceBeforeEm", 0.0).toFloat(),
                spaceAfterEm = ga.optDouble("spaceAfterEm", 0.0).toFloat(),
                offsetXEm = ga.optDouble("offsetXEm", 0.0).toFloat(),
                offsetYEm = ga.optDouble("offsetYEm", 0.0).toFloat(),
                hangToPrevLine = ga.optBoolean("hangToPrevLine", false),
                pitchDeg = ga.optDouble("pitchDeg", 0.0).toFloat(),
                rotationDeg = ga.optDouble("rotationDeg", 0.0).toFloat()
            ).normalized()
        }
    )
}
