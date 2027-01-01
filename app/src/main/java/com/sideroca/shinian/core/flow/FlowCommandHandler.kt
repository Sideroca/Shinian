package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamId
import org.json.JSONArray
import org.json.JSONObject

/** AI（App 内 AI / RikkaHub 经 AiApiServer）与用户共用语义层：FlowRegion/锚点/归属/布局只读与写命令。 */
object FlowCommandHandler {
    private val WRITE_ACTIONS = setOf(
        "flow.create_region", "flow.update_region", "flow.delete_region",
        "flow.set_order", "flow.set_anchors", "flow.create_anchor",
        "flow.assign_block", "flow.set_caret",
        "flow.set_correction", "flow.set_markers", "flow.hidden_vertices",
        "flow.clear_breaks", "flow.sanitize"
    )

    fun execute(session: EditorSession, action: String, args: JSONObject): JSONObject {
        return try {
            if (action in WRITE_ACTIONS) {
                expectedRevisionError(session, args)?.let { return it }
            }
            when (action) {
                "flow.state", "flow.list" -> state(session)
                "flow.layout" -> layoutJson(session)
                "flow.create_region" -> createRegion(session, args)
                "flow.update_region" -> updateRegion(session, args)
                "flow.delete_region" -> deleteRegion(session, args)
                "flow.set_order" -> setOrder(session, args)
                "flow.set_anchors" -> setAnchors(session, args)
                "flow.create_anchor" -> createAnchor(session, args)
                "flow.assign_block" -> assignBlock(session, args)
                "flow.set_caret" -> setCaret(session, args)
                "flow.set_correction" -> setCorrection(session, args)
                "flow.set_markers" -> setMarkers(session, args)
                "flow.hidden_vertices" -> hiddenVertices(session, args)
                "flow.clear_breaks" -> clearBreaks(session, args)
                "flow.sanitize" -> sanitizeData(session)
                else -> JSONObject().put("ok", false).put("error", "unknown_action")
            }
        } catch (t: Throwable) {
            JSONObject().put("ok", false).put("error", t.message ?: "flow_command_failed")
        }
    }

    /** expectedRevision 传入且与当前 revision 不一致时返回 stale_revision 错误，否则 null（未传保持旧调用兼容）。 */
    private fun expectedRevisionError(session: EditorSession, args: JSONObject): JSONObject? {
        if (!args.has("expectedRevision") || args.isNull("expectedRevision")) return null
        val raw = args.opt("expectedRevision")
        val expected: Long? = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        if (expected != null && expected == session.revision()) return null
        return JSONObject().put("ok", false).put("error", "stale_revision")
            .put("revision", session.revision())
    }

    fun state(session: EditorSession): JSONObject {
        val article = session.article
        val page = session.currentRenderedPage()
        val fp = session.currentFlowPage()
        val out = JSONObject().put("ok", true)
            .put("currentPage", session.pageIndex)
            .put("revision", session.revision())
            .put("layoutActive", fp != null)
            .put("contentWidth", session.layoutContentWidth().toDouble())
        val regions = JSONArray()
        for (r in article.flowRegions) regions.put(regionJson(r))
        out.put("regions", regions)
        val owners = JSONArray()
        for ((bid, rid) in article.flowBlockRegions) {
            owners.put(JSONObject().put("block", bid.value).put("region", rid))
        }
        out.put("blockRegions", owners)
        val anchorsErrors = JSONArray()
        if (fp != null) {
            for (e in fp.flow.anchorErrors) anchorsErrors.put(e)
            out.put("pendingChars", fp.flow.pending.sumOf { it.end - it.start })
            out.put("overflow", fp.flow.overflow)
            out.put("storyCount", fp.stories.size)
            val exts = JSONObject()
            for ((rid, ext) in fp.flow.extensions) exts.put(rid, JSONObject()
                .put("originalBottom", ext.originalBottom.toDouble())
                .put("extendedBottom", ext.extendedBottom.toDouble()))
            out.put("extensions", exts)
        }
        out.put("anchorErrors", anchorsErrors)
        session.caret?.let { c ->
            out.put("caret", JSONObject()
                .put("page", c.pageIndex)
                .put("streamId", c.streamId.value)
                .put("blockId", c.blockId?.value ?: "")
                .put("offset", c.offsetInBlock)
                .put("affinity", c.affinity.name)
                .put("virtualX", c.virtualX?.toDouble())
                .put("virtualY", c.virtualY?.toDouble())
                .put("flowLineIndex", c.flowLineIndex)
                .put("flowRunIndex", c.flowRunIndex)
                .put("flowRunStartOffset", c.flowRunStartOffset))
        }
        return out
    }

    private fun layoutJson(session: EditorSession): JSONObject {
        val fp = session.currentFlowPage() ?: return JSONObject().put("ok", false).put("error", "no_flow_page")
        val out = JSONObject().put("ok", true)
            .put("revision", session.revision())
            .put("storyCount", fp.stories.size)
        val lines = JSONArray()
        for (st in fp.stories) {
            for (ln in st.flow.lines) {
                val lo = JSONObject().put("story", st.sequenceIndex)
                    .put("regionId", ln.regionId).put("lineIndex", ln.lineIndex)
                    .put("y", ln.y.toDouble()).put("height", ln.height.toDouble())
                val runs = JSONArray()
                for (run in ln.runs) {
                    val rg = JSONArray()
                    for (g in run.glyphs) rg.put(JSONObject()
                        .put("block", g.blockId.value).put("from", g.from).put("to", g.to)
                        .put("x", g.x.toDouble()).put("width", g.width.toDouble()))
                    runs.put(JSONObject().put("runIndex", run.runIndex).put("block", run.blockId?.value ?: "")
                        .put("start", run.startOffset).put("end", run.endOffset)
                        .put("x0", run.x0.toDouble()).put("x1", run.x1.toDouble()).put("glyphs", rg))
                }
                lo.put("runs", runs)
                lines.put(lo)
            }
        }
        out.put("lines", lines)
        val pending = JSONArray()
        for (p in fp.flow.pending) pending.put(JSONObject()
            .put("block", p.blockId.value).put("start", p.start).put("end", p.end).put("newlineAfter", p.newlineAfter))
        out.put("pending", pending)
        val errs = JSONArray(); for (e in fp.flow.anchorErrors) errs.put(e)
        out.put("anchorErrors", errs)
        return out
    }

    private fun createRegion(session: EditorSession, args: JSONObject): JSONObject {
        val page = args.optInt("page", args.optInt("pageIndex", session.pageIndex))
        val id = args.optString("id", "").ifBlank { "flow_${System.currentTimeMillis().toString(36)}_${session.article.flowRegions.size + 1}" }
        if (session.article.flowRegions.any { it.id == id }) return err("duplicate_region_id")
        val order = if (args.has("order")) args.optInt("order") else
            ((session.article.flowRegions.filter { it.pageIndex == page }.maxOfOrNull { it.order } ?: 0) + 1)
        val mode = if (args.optString("mode").equals("chained", true)) FlowRegionMode.CHAINED else FlowRegionMode.INDEPENDENT
        val refW = args.optDouble("referenceWidth", session.layoutContentWidth().toDouble()).toFloat().takeIf { it > 0.01f } ?: 300f
        val corrMode = parseCorrectionMode(args.optString("correctionMode", ""))
        val sourceArr = args.optJSONArray("sourceStroke")
        val base: FlowRegion = if (corrMode != null || sourceArr != null) {
            val sourcePts = sourceArr?.let { parsePointArray(it) }
                ?: parseRings(args)?.firstOrNull()?.points
                ?: return err("bad_source_stroke")
            val cm = corrMode ?: SketchCorrectionMode.RAW
            val res = FlowRegionCorrection.createFromStroke(
                id = id, pageIndex = page, order = order, sourceStroke = sourcePts,
                mode = cm, options = parseCorrectionOptions(args), regionMode = mode,
                referenceWidth = refW, closed = args.optBoolean("closed", true)
            ) ?: return err("invalid_correction_geometry")
            res.region.copy(
                start = parsePoint(args.optJSONObject("start")),
                end = parsePoint(args.optJSONObject("end")),
                nextIds = parseStringArray(args.optJSONArray("nextIds")),
                flowFrame = parseFlowFrame(args.optJSONObject("flowFrame"))
            )
        } else {
            val rings = parseRings(args) ?: return err("bad_rings")
            FlowRegion(id, page, rings, order, mode,
                start = parsePoint(args.optJSONObject("start")), end = parsePoint(args.optJSONObject("end")),
                nextIds = parseStringArray(args.optJSONArray("nextIds")),
                referenceWidth = refW,
                flowFrame = parseFlowFrame(args.optJSONObject("flowFrame")))
        }
        val geometryClean = FlowRegionGeometry.sanitize(base) ?: return err("invalid_region_geometry")
        val grid = session.flowRegionGridForCandidate(geometryClean)
        val anchors = parseAnchors(args.optJSONArray("anchors"), id, grid, geometryClean, session.layoutContentWidth())
        val clean = geometryClean.copy(anchors = anchors)
        val structErrors = FlowAnchorPlan.validateStructure(clean)
        if (structErrors.isNotEmpty()) {
            return JSONObject().put("ok", false).put("error", "invalid_anchors")
                .put("errors", JSONArray(structErrors)).put("revision", session.revision())
        }
        if (clean.anchors.isNotEmpty()) {
            val layoutErrors = FlowAnchorPlan.validate(clean, session.layoutContentWidth(), grid.validLineHeight)
            if (layoutErrors.isNotEmpty()) {
                return JSONObject().put("ok", false).put("error", "invalid_anchor_layout")
                    .put("errors", JSONArray(layoutErrors)).put("revision", session.revision())
            }
        }
        if (!session.addFlowRegion(clean)) return err("add_region_failed")
        return JSONObject().put("ok", true).put("region", regionJson(clean))
            .put("revision", session.revision()).put("state", state(session))
    }

    private fun updateRegion(session: EditorSession, args: JSONObject): JSONObject {
        val id = args.optString("id")
        val old = session.article.flowRegions.firstOrNull { it.id == id } ?: return err("region_not_found")
        val ringsProvided = args.has("rings") || args.has("points")
        val rings = if (ringsProvided) parseRings(args) ?: return err("bad_rings") else old.rings
        val explicitAnchors = args.has("anchors")
        val order = if (args.has("order")) args.optInt("order") else old.order
        val mode = if (args.has("mode")) {
            if (args.optString("mode").equals("chained", true)) FlowRegionMode.CHAINED else FlowRegionMode.INDEPENDENT
        } else old.mode
        val refW = if (args.has("referenceWidth")) args.optDouble("referenceWidth").toFloat().takeIf { it > 0.01f } ?: old.referenceWidth else old.referenceWidth
        val anchorPolicyArg = args.optString("anchorPolicy", "").trim().lowercase()
        val dropInvalid = args.optBoolean("dropInvalidAnchors", false) || anchorPolicyArg == "drop_invalid"
        val dropInvalidStartEnd = args.optBoolean("dropInvalidStartEnd", dropInvalid)
        val startProvided = args.has("start")
        val endProvided = args.has("end")

        val geometryCandidate = old.copy(
            rings = rings, anchors = emptyList(), order = order, mode = mode, referenceWidth = refW,
            start = if (startProvided) parsePoint(args.optJSONObject("start")) else old.start,
            end = if (endProvided) parsePoint(args.optJSONObject("end")) else old.end,
            flowFrame = if (args.has("flowFrame")) parseFlowFrame(args.optJSONObject("flowFrame")) else old.flowFrame
        )
        val geometryClean = FlowRegionGeometry.sanitize(geometryCandidate) ?: return err("invalid_region_geometry")
        val shapeChanged = geometryClean.rings != old.rings ||
            geometryClean.referenceWidth != old.referenceWidth ||
            geometryClean.flowFrame != old.flowFrame
        val grid = session.flowRegionGridForCandidate(geometryClean)
        val cw = session.layoutContentWidth()

        var start = geometryClean.start
        var end = geometryClean.end
        var clearedStart = false
        var clearedEnd = false
        if (shapeChanged || startProvided || endProvided) {
            val startBad = start != null && !FlowRegionGeometry.contains(geometryClean, start!!.x, start!!.y, 1f)
            val endBad = end != null && !FlowRegionGeometry.contains(geometryClean, end!!.x, end!!.y, 1f)
            if (startBad || endBad) {
                if (dropInvalidStartEnd) {
                    if (startBad) { start = null; clearedStart = true }
                    if (endBad) { end = null; clearedEnd = true }
                } else {
                    val msgs = ArrayList<String>()
                    if (startBad) msgs.add("start 在新形状外")
                    if (endBad) msgs.add("end 在新形状外")
                    return errorWithErrors("start_end_invalid_after_shape_change", msgs, session)
                }
            }
        }

        val anchors = if (explicitAnchors) parseAnchors(args.optJSONArray("anchors"), id, grid, geometryClean, cw) else old.anchors
        var finalRegion: FlowRegion
        if (explicitAnchors) {
            val candidate = geometryClean.copy(anchors = anchors, start = start, end = end)
            val structErr = FlowAnchorPlan.validateStructure(candidate)
            if (structErr.isNotEmpty()) return errorWithErrors("invalid_anchors", structErr, session)
            if (candidate.anchors.isNotEmpty()) {
                val layErr = FlowAnchorPlan.validate(candidate, cw, grid.validLineHeight)
                if (layErr.isNotEmpty()) return errorWithErrors("invalid_anchor_layout", layErr, session)
            }
            finalRegion = candidate
        } else if (shapeChanged) {
            val candidate = geometryClean.copy(anchors = old.anchors, start = start, end = end)
            val allErr = (FlowAnchorPlan.validateStructure(candidate) +
                if (candidate.anchors.isEmpty()) emptyList() else FlowAnchorPlan.validate(candidate, cw, grid.validLineHeight)).distinct()
            if (allErr.isEmpty()) {
                finalRegion = candidate
            } else if (!dropInvalid) {
                return errorWithErrors("anchors_invalid_after_shape_change", allErr, session)
            } else {
                val kept = ArrayList<FlowAnchor>()
                val dropped = ArrayList<FlowAnchor>()
                for (a in old.anchors) {
                    val test = geometryClean.copy(anchors = kept + a, start = start, end = end)
                    val testErrors = FlowAnchorPlan.validateStructure(test) +
                        if (test.anchors.isEmpty()) emptyList() else FlowAnchorPlan.validate(test, cw, grid.validLineHeight)
                    if (testErrors.isEmpty()) kept.add(a) else dropped.add(a)
                }
                finalRegion = geometryClean.copy(anchors = kept, start = start, end = end)
                if (!session.replaceFlowRegion(finalRegion)) return err("update_region_failed")
                val out = JSONObject().put("ok", true).put("region", regionJson(finalRegion))
                    .put("revision", session.revision()).put("anchorPolicy", "drop_invalid")
                out.put("droppedAnchors", JSONArray(dropped.map { it.id }))
                if (clearedStart) out.put("clearedStart", true)
                if (clearedEnd) out.put("clearedEnd", true)
                return out
            }
        } else {
            val candidate = geometryClean.copy(anchors = old.anchors, start = start, end = end)
            val structErr = FlowAnchorPlan.validateStructure(candidate)
            if (structErr.isNotEmpty()) return errorWithErrors("invalid_anchors", structErr, session)
            finalRegion = candidate
        }
        if (!session.replaceFlowRegion(finalRegion)) return err("update_region_failed")
        val out = JSONObject().put("ok", true).put("region", regionJson(finalRegion))
            .put("revision", session.revision())
            .put("anchorPolicy", if (dropInvalid) "drop_invalid" else "strict")
        if (clearedStart) out.put("clearedStart", true)
        if (clearedEnd) out.put("clearedEnd", true)
        return out
    }

    private fun errorWithErrors(error: String, errors: List<String>, session: EditorSession): JSONObject =
        JSONObject().put("ok", false).put("error", error)
            .put("errors", JSONArray(errors)).put("revision", session.revision())

    private fun deleteRegion(session: EditorSession, args: JSONObject): JSONObject {
        val id = args.optString("id")
        if (!session.removeFlowRegion(id)) return err("region_not_found")
        return JSONObject().put("ok", true).put("deleted", id).put("revision", session.revision())
    }

    private fun setOrder(session: EditorSession, args: JSONObject): JSONObject {
        val updates = ArrayList<Pair<String, Int>>()
        val arr = args.optJSONArray("updates")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id"); if (id.isNotEmpty() && o.has("order")) updates.add(id to o.optInt("order"))
            }
        } else if (args.optString("id").isNotEmpty()) {
            updates.add(args.optString("id") to args.optInt("order"))
        }
        if (updates.isEmpty()) return JSONObject().put("ok", false).put("error", "missing_updates").put("revision", session.revision())
        val errors = session.setFlowRegionOrders(updates)
        if (errors.isNotEmpty()) {
            return JSONObject().put("ok", false).put("error", errors.first())
                .put("errors", JSONArray(errors)).put("revision", session.revision())
        }
        return JSONObject().put("ok", true).put("revision", session.revision()).put("state", state(session))
    }

    private fun setAnchors(session: EditorSession, args: JSONObject): JSONObject {
        val id = args.optString("id")
        val old = session.article.flowRegions.firstOrNull { it.id == id } ?: return err("region_not_found")
        val raw = args.optJSONArray("anchors") ?: return err("missing_anchors")
        val grid = session.flowRegionGrid(id)
        val anchors = normalizeAnchors(old, raw, grid, session.layoutContentWidth())
        val clean = old.copy(anchors = anchors)
        val structErr = FlowAnchorPlan.validateStructure(clean)
        if (structErr.isNotEmpty()) return errorWithErrors("invalid_anchors", structErr, session)
        val cw = session.layoutContentWidth()
        val lh = (grid ?: FlowAnchorPlan.gridFor(old, 13f)).validLineHeight
        val valErr = FlowAnchorPlan.validate(clean, cw, lh)
        if (valErr.isNotEmpty()) return errorWithErrors("invalid_anchor_layout", valErr, session)
        if (!session.replaceFlowRegion(clean)) return err("set_anchors_failed")
        return JSONObject().put("ok", true).put("region", regionJson(clean)).put("revision", session.revision())
    }

    private fun createAnchor(session: EditorSession, args: JSONObject): JSONObject {
        val rid = args.optString("regionId", args.optString("region", ""))
        val region = session.article.flowRegions.firstOrNull { it.id == rid } ?: return err("region_not_found")
        val grid = session.flowRegionGrid(rid) ?: FlowAnchorPlan.gridFor(region, 13f)
        val order = if (args.has("order")) args.optInt("order")
        else (region.anchors.maxOfOrNull { it.order } ?: 0) + 1
        val id = args.optString("id", "").ifBlank { "a_${rid}_$order" }
        val anchor: FlowAnchor = if (args.has("rowIndex")) {
            val flowU = if (args.has("u")) args.optDouble("u") else if (args.has("along")) args.optDouble("along")
            else if (args.has("x")) args.optDouble("x") else null
            makeRowAnchor(region, session.layoutContentWidth(), grid, args.optInt("rowIndex"),
                if (args.has("x")) args.optDouble("x") else (region.bounds?.left ?: 0f).toDouble(),
                flowU, order, id, defaultRefX = (region.bounds?.left ?: 0f).toFloat())
        } else if (args.has("y")) {
            val y = args.optDouble("y").toFloat()
            val x = if (args.has("x")) args.optDouble("x").toFloat() else (region.bounds?.left ?: 0f)
            FlowAnchor(id, rid, x, y, order)
        } else return err("missing_y_or_rowIndex")
        if (!session.addFlowAnchor(rid, anchor)) {
            return JSONObject().put("ok", false).put("error", "invalid_anchor")
                .put("revision", session.revision())
        }
        return JSONObject().put("ok", true).put("anchor", anchorJson(anchor)).put("revision", session.revision())
    }

    private fun assignBlock(session: EditorSession, args: JSONObject): JSONObject {
        val bid = args.optString("blockId", args.optString("block", ""))
        if (bid.isEmpty()) return err("missing_block")
        val rid = args.optString("regionId", args.optString("region", "")).takeIf { it.isNotEmpty() }
        if (!session.assignFlowBlockRegion(BlockId(bid), rid)) {
            return JSONObject().put("ok", false).put("error", "assign_block_failed")
                .put("revision", session.revision())
        }
        return JSONObject().put("ok", true).put("revision", session.revision())
    }

    private fun setCaret(session: EditorSession, args: JSONObject): JSONObject {
        val fp = session.currentFlowPage() ?: return err("no_flow_page")
        val bidStr = args.optString("blockId", args.optString("block", ""))
        if (bidStr.isEmpty()) return err("missing_block")
        val bid = BlockId(bidStr)
        val offset = args.optInt("offset", 0)
        val affinity = if (args.optString("affinity").equals("upstream", true)) CaretAffinity.UPSTREAM else CaretAffinity.DOWNSTREAM
        val prefRun = if (args.has("runIndex")) args.optInt("runIndex") else null
        val prefLine = if (args.has("lineIndex")) args.optInt("lineIndex") else null
        var found: Pair<FlowStoryLayout, FlowCaret>? = null
        for (st in fp.stories) {
            val fc = FlowEditRules.resolveCaret(st.flow, bid, offset, prefRun, affinity, prefLine) ?: continue
            found = st to fc; break
        }
        val (story, fc) = found ?: return err("caret_not_found")
        val pos = FlowPageAdapter.flowCaretToPosition(story, fc)
        session.setCaretPosition(pos)
        return JSONObject().put("ok", true).put("revision", session.revision()).put("caret", JSONObject()
            .put("blockId", fc.blockId?.value ?: "").put("offset", fc.offset)
            .put("lineIndex", fc.lineIndex).put("runIndex", fc.runIndex))
    }

    private fun parseCorrectionMode(raw: String): SketchCorrectionMode? {
        if (raw.isBlank()) return null
        return when (raw.trim().uppercase()) {
            "FILL", "STRONG", "STRONG_FILL" -> SketchCorrectionMode.FILL
            "POLYGONIZE", "WEAK", "POLYGON" -> SketchCorrectionMode.POLYGONIZE
            "RAW", "NONE", "OFF" -> SketchCorrectionMode.RAW
            else -> null
        }
    }

    private fun parseCorrectionOptions(args: JSONObject): SketchCorrectionOptions {
        val opt = args.optJSONObject("correctionOptions") ?: args
        return SketchCorrectionOptions(
            cellSize = opt.optDouble("cellSize", 8.0).toFloat().takeIf { it > 0.01f } ?: 8f,
            originX = opt.optDouble("originX", 0.0).toFloat(),
            originY = opt.optDouble("originY", 0.0).toFloat(),
            polygonEpsilon = opt.optDouble("polygonEpsilon", 1.5).toFloat().coerceAtLeast(0.01f)
        )
    }

    private fun setCorrection(session: EditorSession, args: JSONObject): JSONObject {
        val id = args.optString("regionId", args.optString("id", ""))
        val old = session.article.flowRegions.firstOrNull { it.id == id } ?: return err("region_not_found")
        val cm = parseCorrectionMode(args.optString("correctionMode", args.optString("mode", "")))
            ?: return err("missing_correction_mode")
        val source = args.optJSONArray("sourceStroke")?.let { parsePointArray(it) }
            ?: old.sourceStroke ?: old.outer?.points ?: return err("no_source_stroke")
        val base = old.copy(sourceStroke = source, correctionMode = cm)
        val res = FlowRegionCorrection.correct(base, cm, parseCorrectionOptions(args),
            args.optBoolean("closed", true)) ?: return err("invalid_correction_geometry")
        var candidate = res.region
        val grid = session.flowRegionGridForCandidate(candidate)
        val structErr = FlowAnchorPlan.validateStructure(candidate).toMutableList()
        val layoutErr = if (candidate.anchors.isNotEmpty())
            FlowAnchorPlan.validate(candidate, session.layoutContentWidth(), grid.validLineHeight).toMutableList()
        else mutableListOf()
        val errors = (structErr + layoutErr).distinct()
        val dropped = ArrayList<String>()
        if (errors.isNotEmpty()) {
            val drop = args.optBoolean("dropInvalidAnchors", false) ||
                args.optString("anchorPolicy", "").equals("drop_invalid", true)
            if (!drop) return errorWithErrors("anchors_invalid_after_shape_change", errors, session)
            val kept = ArrayList<FlowAnchor>()
            for (a in candidate.anchors) {
                val test = candidate.copy(anchors = kept + a)
                val te = FlowAnchorPlan.validateStructure(test) +
                    if (test.anchors.isEmpty()) emptyList() else FlowAnchorPlan.validate(test, session.layoutContentWidth(), grid.validLineHeight)
                if (te.isEmpty()) kept.add(a) else dropped.add(a.id)
            }
            candidate = candidate.copy(anchors = kept)
            if (FlowAnchorPlan.validateStructure(candidate).isNotEmpty()) return err("invalid_anchors")
        }
        if (!session.replaceFlowRegion(candidate)) return err("set_correction_failed")
        val out = JSONObject().put("ok", true).put("region", regionJson(candidate))
            .put("correctionMode", candidate.correctionMode?.name).put("area", FlowRegionCorrection.area(candidate).toDouble())
            .put("revision", session.revision())
        if (dropped.isNotEmpty()) out.put("droppedAnchors", JSONArray(dropped))
        return out
    }

    private fun setMarkers(session: EditorSession, args: JSONObject): JSONObject {
        val id = args.optString("regionId", args.optString("id", ""))
        val old = session.article.flowRegions.firstOrNull { it.id == id } ?: return err("region_not_found")
        val arr = args.optJSONArray("markers") ?: return err("missing_markers")
        val markers = ArrayList<FlowMarker>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val x = o.optDouble("x", Double.NaN).toFloat()
            val y = o.optDouble("y", Double.NaN).toFloat()
            if (!x.isFinite() || !y.isFinite()) continue
            markers.add(FlowMarker(
                id = o.optString("id", "m_${id}_${i + 1}"),
                x = x, y = y,
                number = o.optInt("number", i + 1),
                vertexIndex = o.optInt("vertexIndex", -1)
            ))
        }
        val candidate = old.copy(markers = markers)
        if (!session.replaceFlowRegion(candidate)) return err("set_markers_failed")
        return JSONObject().put("ok", true).put("region", regionJson(candidate)).put("revision", session.revision())
    }

    private fun hiddenVertices(session: EditorSession, args: JSONObject): JSONObject {
        val id = args.optString("regionId", args.optString("id", ""))
        val old = session.article.flowRegions.firstOrNull { it.id == id } ?: return err("region_not_found")
        val hidden = if (args.has("hidden")) args.optBoolean("hidden") else true
        val candidate = old.copy(hiddenVertices = hidden)
        if (!session.replaceFlowRegion(candidate)) return err("hidden_vertices_failed")
        return JSONObject().put("ok", true).put("region", regionJson(candidate)).put("revision", session.revision())
    }

    /** flow.clear_breaks：清全部或指定块（block/blockId）的段内断点；返回删除条数与当前剩余数。 */
    private fun clearBreaks(session: EditorSession, args: JSONObject): JSONObject {
        val raw = args.optString("block", args.optString("blockId", "")).trim()
        val bid = raw.takeIf { it.isNotEmpty() }?.let { BlockId(it) }
        if (bid != null && session.article.blocks[bid] !is com.sideroca.shinian.core.model.TextBlock) {
            return err("block_not_found")
        }
        val removed = session.clearFlowBreaks(bid)
        return JSONObject()
            .put("ok", true)
            .put("removed", removed)
            .put("breaks", session.article.flowBreaks.size)
            .put("revision", session.revision())
    }

    /** flow.sanitize：清洗无效/重复 FlowBreak 与归属引用（有变化才一步 undo）。 */
    private fun sanitizeData(session: EditorSession): JSONObject {
        val res = session.sanitizeFlowData()
        return JSONObject()
            .put("ok", true)
            .put("removedBreaks", res.removedBreaks)
            .put("removedOwners", res.removedOwners)
            .put("changed", res.changed)
            .put("revision", session.revision())
    }

    private fun err(msg: String) = JSONObject().put("ok", false).put("error", msg)

    private fun regionJson(r: FlowRegion): JSONObject = JSONObject().apply {
        put("id", r.id); put("page", r.pageIndex); put("order", r.order); put("mode", r.mode.name.lowercase())
        put("referenceWidth", r.referenceWidth.toDouble())
        put("start", r.start?.let { JSONObject().put("x", it.x.toDouble()).put("y", it.y.toDouble()) })
        put("end", r.end?.let { JSONObject().put("x", it.x.toDouble()).put("y", it.y.toDouble()) })
        put("rings", JSONArray().apply { for (ring in r.rings) put(JSONArray().apply {
            for (p in ring.points) put(JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()))
        }) })
        put("anchors", JSONArray().apply { for (a in r.anchors) put(anchorJson(a)) })
        r.correctionMode?.let { put("correctionMode", it.name) }
        r.sourceStroke?.let { stroke ->
            put("sourceStroke", JSONArray().apply {
                for (p in stroke) put(JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()))
            })
        }
        r.flowFrame?.let { ff ->
            put("flowFrame", JSONObject().apply {
                put("preset", ff.preset.name)
                put("angleDeg", ff.angleDeg.toDouble())
                put("shearDeg", ff.shearDeg.toDouble())
                put("originX", ff.originX.toDouble())
                put("originY", ff.originY.toDouble())
                put("ribbonWidth", ff.ribbonWidth.toDouble())
                put("glyphFollowPath", ff.glyphFollowPath)
                if (ff.ribbonCenterline.isNotEmpty()) put("ribbonCenterline", JSONArray().apply {
                    for (p in ff.ribbonCenterline) put(JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()))
                })
            })
        }
        put("area", FlowRegionCorrection.area(r).toDouble())
    }

    private fun parseFlowFrame(o: JSONObject?): FlowFrameSpec? {
        if (o == null) return null
        val preset = runCatching {
            FlowFramePreset.valueOf(o.optString("preset", "HORIZONTAL_LTR").uppercase())
        }.getOrDefault(FlowFramePreset.HORIZONTAL_LTR)
        val center = ArrayList<FlowPoint>()
        o.optJSONArray("ribbonCenterline")?.let { arr ->
            for (i in 0 until arr.length()) {
                val po = arr.optJSONObject(i) ?: continue
                val px = po.optDouble("x", Double.NaN)
                val py = po.optDouble("y", Double.NaN)
                if (px.isFinite() && py.isFinite()) center.add(FlowPoint(px.toFloat(), py.toFloat()))
            }
        }
        return FlowFrameSpec(
            preset = preset,
            angleDeg = o.optDouble("angleDeg", 0.0).toFloat(),
            shearDeg = o.optDouble("shearDeg", 0.0).toFloat(),
            originX = o.optDouble("originX", 0.0).toFloat(),
            originY = o.optDouble("originY", 0.0).toFloat(),
            ribbonCenterline = center,
            ribbonWidth = o.optDouble("ribbonWidth", 0.0).toFloat(),
            glyphFollowPath = o.optBoolean("glyphFollowPath", false)
        )
    }

    private fun anchorJson(a: FlowAnchor) = JSONObject()
        .put("id", a.id).put("regionId", a.regionId)
        .put("x", a.x.toDouble()).put("y", a.y.toDouble()).put("order", a.order)

    private fun parsePoint(o: JSONObject?): FlowPoint? {
        if (o == null) return null
        val x = o.optDouble("x", Double.NaN); val y = o.optDouble("y", Double.NaN)
        return if (x.isFinite() && y.isFinite()) FlowPoint(x.toFloat(), y.toFloat()) else null
    }

    private fun parseStringArray(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
    }

    private fun parseRings(args: JSONObject): List<FlowRing>? {
        val ringArrays = args.optJSONArray("rings")
        if (ringArrays != null) {
            val rings = ArrayList<FlowRing>()
            for (ri in 0 until ringArrays.length()) {
                val arr = ringArrays.optJSONArray(ri) ?: continue
                val pts = parsePointArray(arr) ?: return null
                rings.add(FlowRing(pts))
            }
            return rings.ifEmpty { null }
        }
        val pts = args.optJSONArray("points")?.let { parsePointArray(it) } ?: return null
        return listOf(FlowRing(pts))
    }

    private fun parsePointArray(arr: JSONArray): List<FlowPoint>? {
        val pts = ArrayList<FlowPoint>()
        for (i in 0 until arr.length()) {
            val v = arr.opt(i)
            when (v) {
                is JSONObject -> parsePoint(v)?.let { pts.add(it) }
                is JSONArray -> if (v.length() >= 2) {
                    val x = v.optDouble(0, Double.NaN); val y = v.optDouble(1, Double.NaN)
                    if (x.isFinite() && y.isFinite()) pts.add(FlowPoint(x.toFloat(), y.toFloat()))
                }
            }
        }
        return pts.takeIf { it.size >= 3 }
    }

    private fun parseAnchors(
        arr: JSONArray?, regionId: String, grid: FlowRegionLineGrid? = null,
        region: FlowRegion? = null, contentWidth: Float = 0f
    ): List<FlowAnchor> {
        if (arr == null) return emptyList()
        val out = ArrayList<FlowAnchor>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val order = o.optInt("order", i + 1)
            val id = o.optString("id", "a_${regionId}_$order")
            if (o.has("rowIndex") && region != null) {
                val flowU = if (o.has("u")) o.optDouble("u") else if (o.has("along")) o.optDouble("along")
                else if (o.has("x")) o.optDouble("x") else null
                out.add(makeRowAnchor(region, contentWidth, grid, o.optInt("rowIndex"),
                    o.optDouble("x", 0.0), flowU, order, id, defaultRefX = 0f))
                continue
            }
            val y = if (o.has("rowIndex") && grid != null) grid.yForRow(o.optInt("rowIndex"))
            else o.optDouble("y", 0.0).toFloat()
            out.add(FlowAnchor(id, regionId, o.optDouble("x", 0.0).toFloat(), y, order))
        }
        return out
    }

    private fun normalizeAnchors(
        region: FlowRegion, arr: JSONArray, grid: FlowRegionLineGrid?,
        contentWidth: Float = 0f
    ): List<FlowAnchor> {
        val g = grid ?: FlowAnchorPlan.gridFor(region, 13f)
        val out = ArrayList<FlowAnchor>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val order = o.optInt("order", i + 1)
            val id = o.optString("id", "a_${region.id}_$order")
            if (o.has("rowIndex")) {
                val flowU = if (o.has("u")) o.optDouble("u") else if (o.has("along")) o.optDouble("along")
                else if (o.has("x")) o.optDouble("x") else null
                out.add(makeRowAnchor(region, contentWidth, g, o.optInt("rowIndex"),
                    if (o.has("x")) o.optDouble("x") else (region.bounds?.left ?: 0f).toDouble(),
                    flowU, order, id, defaultRefX = (region.bounds?.left ?: 0f)))
                continue
            }
            val y = o.optDouble("y", 0.0).toFloat()
            val x = if (o.has("x")) o.optDouble("x").toFloat() else (region.bounds?.left ?: 0f)
            out.add(FlowAnchor(id, region.id, x, y, order))
        }
        return out
    }

    /** 行/列网格 rowIndex → 页面锚点；默认横排保持旧 x/y 语义，任意流向经 FlowFrameSpace 映射回页面坐标。 */
    private fun makeRowAnchor(
        region: FlowRegion, contentWidth: Float, grid: FlowRegionLineGrid?, rowIndex: Int,
        refXArg: Double, flowUOverride: Double?, order: Int, id: String, defaultRefX: Float
    ): FlowAnchor {
        val g = grid ?: FlowAnchorPlan.gridFor(region, 13f)
        if (region.effectiveFlowFrame.isDefaultHorizontal) {
            val y = g.yForRow(rowIndex)
            val raw = refXArg.toFloat()
            val x = if (raw.isFinite()) raw else defaultRefX
            return FlowAnchor(id, region.id, x, y, order)
        }
        val cw = contentWidth.takeIf { it > 0.01f } ?: region.referenceWidth.coerceAtLeast(1f)
        val space = FlowFrameSpace.of(region, cw)
        val flowV = g.yForRow(rowIndex)
        val flowU = flowUOverride?.toFloat() ?: (space.layoutRegion.bounds?.left ?: 0f)
        val page = space.flowToPage(flowU, flowV)
        val sx = cw / region.referenceWidth.coerceAtLeast(0.01f)
        return FlowAnchor(id, region.id, page.x / sx.coerceAtLeast(0.01f), page.y, order)
    }
}
