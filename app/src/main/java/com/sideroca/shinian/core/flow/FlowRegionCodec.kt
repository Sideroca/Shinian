package com.sideroca.shinian.core.flow

import org.json.JSONArray
import org.json.JSONObject

/** 手画区域 JSON 编解码（ArticleCodec 可嵌入 flowRegions 数组）。 */
object FlowRegionCodec {
    fun encode(regions: List<FlowRegion>): String {
        val arr = JSONArray()
        for (r in regions) arr.put(encodeRegion(r))
        return arr.toString()
    }

    fun encodeRegion(r: FlowRegion): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("page", r.pageIndex)
        put("order", r.order)
        put("mode", r.mode.name)
        put("referenceWidth", r.referenceWidth.toDouble())
        put("hiddenVertices", r.hiddenVertices)
        put("start", r.start?.let(::pointJson))
        put("end", r.end?.let(::pointJson))
        put("rings", JSONArray().apply {
            for (ring in r.rings) put(JSONArray().apply {
                for (p in ring.points) put(pointJson(p))
            })
        })
        put("nextIds", JSONArray(r.nextIds))
        r.correctionMode?.let { put("correctionMode", it.name) }
        r.sourceStroke?.let { stroke ->
            put("sourceStroke", JSONArray().apply {
                for (p in stroke) put(pointJson(p))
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
                if (ff.ribbonCenterline.isNotEmpty()) {
                    put("ribbonCenterline", JSONArray().apply {
                        for (p in ff.ribbonCenterline) put(pointJson(p))
                    })
                }
            })
        }
        if (r.anchors.isNotEmpty()) {
            put("anchors", JSONArray().apply {
                for (a in r.anchors) put(JSONObject().apply {
                    put("id", a.id); put("regionId", a.regionId)
                    put("x", a.x.toDouble()); put("y", a.y.toDouble()); put("order", a.order)
                })
            })
        }
        put("markers", JSONArray().apply {
            for (m in r.markers) put(JSONObject().apply {
                put("id", m.id); put("x", m.x.toDouble()); put("y", m.y.toDouble())
                put("number", m.number); put("vertexIndex", m.vertexIndex)
            })
        })
    }

    fun decode(raw: String?): List<FlowRegion> {
        if (raw.isNullOrBlank()) return emptyList()
        return try { decode(JSONArray(raw)) } catch (_: Throwable) { emptyList() }
    }

    fun decode(arr: JSONArray?): List<FlowRegion> {
        if (arr == null) return emptyList()
        val out = ArrayList<FlowRegion>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rings = ArrayList<FlowRing>()
            val ra = o.optJSONArray("rings") ?: continue
            for (ri in 0 until ra.length()) {
                val pa = ra.optJSONArray(ri) ?: continue
                val pts = ArrayList<FlowPoint>()
                for (pi in 0 until pa.length()) {
                    val po = pa.optJSONObject(pi) ?: continue
                    pts.add(FlowPoint(po.optDouble("x", 0.0).toFloat(), po.optDouble("y", 0.0).toFloat()))
                }
                rings.add(FlowRing(pts))
            }
            val markers = ArrayList<FlowMarker>()
            o.optJSONArray("markers")?.let { ma ->
                for (mi in 0 until ma.length()) {
                    val mo = ma.optJSONObject(mi) ?: continue
                    markers.add(FlowMarker(
                        id = mo.optString("id"), x = mo.optDouble("x", 0.0).toFloat(),
                        y = mo.optDouble("y", 0.0).toFloat(), number = mo.optInt("number", 0),
                        vertexIndex = mo.optInt("vertexIndex", -1)
                    ))
                }
            }
            val anchors = ArrayList<FlowAnchor>()
            o.optJSONArray("anchors")?.let { aa ->
                for (ai in 0 until aa.length()) {
                    val ao = aa.optJSONObject(ai) ?: continue
                    anchors.add(FlowAnchor(
                        id = ao.optString("id"),
                        regionId = ao.optString("regionId", o.optString("id")),
                        x = ao.optDouble("x", 0.0).toFloat(),
                        y = ao.optDouble("y", 0.0).toFloat(),
                        order = ao.optInt("order", 0)
                    ))
                }
            }
            val sourceStroke = o.optJSONArray("sourceStroke")?.let { sa ->
                val pts = ArrayList<FlowPoint>()
                for (si in 0 until sa.length()) {
                    val po = sa.optJSONObject(si) ?: continue
                    pts.add(FlowPoint(po.optDouble("x", 0.0).toFloat(), po.optDouble("y", 0.0).toFloat()))
                }
                if (pts.size >= 2) pts else null
            }
            val correctionMode = o.optString("correctionMode", "").takeIf { it.isNotEmpty() }?.let { raw ->
                runCatching { SketchCorrectionMode.valueOf(raw.uppercase()) }.getOrNull()
            }
            val flowFrame = o.optJSONObject("flowFrame")?.let { fo ->
                val preset = runCatching {
                    FlowFramePreset.valueOf(fo.optString("preset", "HORIZONTAL_LTR").uppercase())
                }.getOrDefault(FlowFramePreset.HORIZONTAL_LTR)
                val center = ArrayList<FlowPoint>()
                fo.optJSONArray("ribbonCenterline")?.let { ca ->
                    for (ci in 0 until ca.length()) {
                        val po = ca.optJSONObject(ci) ?: continue
                        val px = po.optDouble("x", Double.NaN)
                        val py = po.optDouble("y", Double.NaN)
                        if (px.isFinite() && py.isFinite()) center.add(FlowPoint(px.toFloat(), py.toFloat()))
                    }
                }
                FlowFrameSpec(
                    preset = preset,
                    angleDeg = fo.optDouble("angleDeg", 0.0).toFloat(),
                    shearDeg = fo.optDouble("shearDeg", 0.0).toFloat(),
                    originX = fo.optDouble("originX", 0.0).toFloat(),
                    originY = fo.optDouble("originY", 0.0).toFloat(),
                    ribbonCenterline = center,
                    ribbonWidth = fo.optDouble("ribbonWidth", 0.0).toFloat(),
                    glyphFollowPath = fo.optBoolean("glyphFollowPath", false)
                )
            }
            val region = FlowRegion(
                id = o.optString("id"),
                pageIndex = o.optInt("page", 0),
                rings = rings,
                order = o.optInt("order", 0),
                mode = runCatching { FlowRegionMode.valueOf(o.optString("mode", "INDEPENDENT")) }.getOrDefault(FlowRegionMode.INDEPENDENT),
                start = parsePoint(o.optJSONObject("start")),
                end = parsePoint(o.optJSONObject("end")),
                nextIds = o.optJSONArray("nextIds")?.let { na -> (0 until na.length()).map { na.optString(it) } }.orEmpty(),
                markers = markers,
                hiddenVertices = o.optBoolean("hiddenVertices", false),
                referenceWidth = o.optDouble("referenceWidth", 300.0).toFloat().takeIf { it > 0.01f } ?: 300f,
                anchors = anchors,
                sourceStroke = sourceStroke,
                correctionMode = correctionMode,
                flowFrame = flowFrame
            )
            FlowRegionGeometry.sanitize(region)?.let { out.add(it) }
        }
        return out
    }

    private fun pointJson(p: FlowPoint) = JSONObject().apply {
        put("x", p.x.toDouble()); put("y", p.y.toDouble())
    }

    private fun parsePoint(o: JSONObject?): FlowPoint? =
        o?.let { FlowPoint(it.optDouble("x", 0.0).toFloat(), it.optDouble("y", 0.0).toFloat()) }
}
