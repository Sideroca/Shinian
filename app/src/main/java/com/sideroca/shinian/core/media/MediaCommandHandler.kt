package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaClipPreset
import com.sideroca.shinian.core.model.MediaClipShapeBinder
import com.sideroca.shinian.core.model.MediaClipShapeOps
import com.sideroca.shinian.core.model.MediaCropRect
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaPoint
import com.sideroca.shinian.core.model.MediaRing
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * 媒体表现形状（统一 MediaFootprint）的 AI/脚本语义层（纯 JVM）：
 * - `media.set_clip_shape`：预设（RECT/TRIANGLE/CIRCLE/ELLIPSE/POLYGON）、归一化轮廓或页面轮廓；
 * - `media.draw_clip_shape`：页面坐标手绘外环/洞，自动裁回占位框/显示框并归一化；
 * - `media.get_clip_shape`：只读当前轮廓概要（轮廓环数/面积/是否显式 footprint）。
 * 只通过 [MediaClipShapeBinder] 写 `MediaPlacement.footprint`（唯一真相），
 * 不改媒体 x/y/宽高/占位/旋转，不挤压文字，不触碰 SimpleMediaAreaSolver。
 */
object MediaCommandHandler {
    private val WRITE_ACTIONS = setOf("media.set_clip_shape", "media.draw_clip_shape")

    fun execute(session: EditorSession, action: String, args: JSONObject): JSONObject {
        return try {
            if (action in WRITE_ACTIONS) {
                staleRevision(session, args)?.let { return it }
            }
            when (action) {
                "media.set_clip_shape" -> setClipShape(session, args)
                "media.draw_clip_shape" -> drawClipShape(session, args)
                "media.get_clip_shape" -> {
                    val (bid, pl, errObj) = resolveMedia(session, args)
                    if (errObj != null) return errObj
                    clipInfo(pl!!).put("ok", true).put("mediaId", bid!!.value).put("revision", session.revision())
                }
                else -> err("unknown_action")
            }
        } catch (t: Throwable) {
            err(t.message ?: "media_command_failed")
        }
    }

    private fun staleRevision(session: EditorSession, args: JSONObject): JSONObject? {
        if (!args.has("expectedRevision") || args.isNull("expectedRevision")) return null
        val raw = args.opt("expectedRevision")
        val expected: Long? = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        if (expected != null && expected == session.revision()) return null
        return err("stale_revision").put("revision", session.revision())
    }

    private fun setClipShape(session: EditorSession, args: JSONObject): JSONObject {
        val (bid, old, errObj) = resolveMedia(session, args)
        if (errObj != null) return errObj
        val clear = args.optBoolean("clear", false)
        val presetRaw = args.optString("preset", "").trim().uppercase()
        if (clear || presetRaw in setOf("CLEAR", "NONE", "RESTORE")) {
            val next = MediaClipShapeBinder.clearFootprint(old!!)
            return commit(session, bid!!, old, next)
        }
        val outerTokens = firstArray(args, "outer", "points", "polygon")
        val crop = parseCrop(args.optJSONArray("crop"))
        val normalizedSpace = args.optString("space", "normalized").trim().lowercase() != "page"
        val holesArr = args.optJSONArray("holes")
        val next: MediaPlacement? = when {
            outerTokens != null -> {
                val outer = parsePoints(outerTokens) ?: return err("invalid_points")
                if (normalizedSpace) {
                    val holes = parseRings(holesArr) ?: return err("invalid_holes")
                    MediaClipShapeBinder.applyNormalizedShape(old!!, outer, holes, crop)
                } else {
                    val holes = parsePageHoles(holesArr) ?: return err("invalid_holes")
                    MediaClipShapeBinder.applyPageStroke(old!!, outer, holes, crop)
                }
            }
            presetRaw.isNotEmpty() -> when (presetRaw) {
                "RECT", "RECTANGLE" -> MediaClipShapeBinder.applyPreset(old!!, MediaClipPreset.RECT, crop)
                "TRIANGLE", "TRI" -> MediaClipShapeBinder.applyPreset(old!!, MediaClipPreset.TRIANGLE, crop)
                "CIRCLE" -> MediaClipShapeBinder.applyPreset(old!!, MediaClipPreset.CIRCLE, crop)
                "ELLIPSE", "OVAL" -> MediaClipShapeBinder.applyPreset(old!!, MediaClipPreset.ELLIPSE, crop)
                else -> null
            }
            else -> null
        }
        if (next == null) return err("invalid_shape")
        return commit(session, bid!!, old!!, next)
    }

    private fun drawClipShape(session: EditorSession, args: JSONObject): JSONObject {
        val (bid, old, errObj) = resolveMedia(session, args)
        if (errObj != null) return errObj
        val outerTokens = firstArray(args, "outer", "points", "stroke")
            ?: return err("missing_outer")
        val outer = parsePoints(outerTokens) ?: return err("invalid_points")
        val holesArr = args.optJSONArray("holes")
        val crop = parseCrop(args.optJSONArray("crop"))
        val space = args.optString("space", "page").trim().lowercase()
        val next = if (space == "normalized" || space == "unit") {
            val holes = parseRings(holesArr) ?: return err("invalid_holes")
            MediaClipShapeBinder.applyNormalizedShape(old!!, outer, holes, crop)
        } else {
            val holes = parsePageHoles(holesArr) ?: return err("invalid_holes")
            MediaClipShapeBinder.applyPageStroke(old!!, outer, holes, crop)
        } ?: return err("invalid_shape")
        return commit(session, bid!!, old!!, next)
    }

    private fun commit(
        session: EditorSession,
        blockId: BlockId,
        old: MediaPlacement,
        next: MediaPlacement
    ): JSONObject {
        if (next == old) {
            return clipInfo(old).put("ok", true).put("mediaId", blockId.value)
                .put("changed", false).put("revision", session.revision())
        }
        val ok = session.updateMediaPlacement(blockId) { next }
        if (!ok) return err("update_failed")
        return clipInfo(next).put("ok", true).put("mediaId", blockId.value)
            .put("changed", true).put("revision", session.revision())
    }

    private fun clipInfo(pl: MediaPlacement): JSONObject {
        val fp = MediaGeometry.footprintOf(pl)
        val area = MediaClipShapeOps.normalizedArea(fp)
        val rings = JSONArray()
        for (ring in fp.rings) {
            rings.put(JSONArray().apply {
                for (p in ring.points) put(JSONArray().apply {
                    put(p.x.toDouble()); put(p.y.toDouble())
                })
            })
        }
        val crop = fp.crop
        return JSONObject()
            .put("hasExplicitFootprint", pl.footprint != null)
            .put("ringCount", fp.rings.size)
            .put("area", area.toDouble())
            .put("shape", pl.shape.name)
            .put("rings", rings)
            .put("crop", JSONArray().apply {
                put(crop.left.toDouble()); put(crop.top.toDouble())
                put(crop.right.toDouble()); put(crop.bottom.toDouble())
            })
    }

    private fun resolveMedia(
        session: EditorSession,
        args: JSONObject
    ): Triple<BlockId?, MediaPlacement?, JSONObject?> {
        val raw = args.optString("mediaId", "").ifBlank { args.optString("id", "") }
            .ifBlank { args.optString("blockId", "") }.trim()
        if (raw.isEmpty()) return Triple(null, null, err("missing_media_id"))
        val bid = BlockId(raw)
        if (session.article.blocks[bid] !is MediaBlock) return Triple(null, null, err("media_not_found"))
        val pl = session.article.mediaPlacements[bid] ?: return Triple(null, null, err("media_not_found"))
        return Triple(bid, pl, null)
    }

    private fun firstArray(args: JSONObject, vararg keys: String): JSONArray? {
        for (k in keys) {
            val a = args.optJSONArray(k)
            if (a != null) return a
        }
        return null
    }

    /** 点数组：支持 [[x,y],...] 或 [{"x":..,"y":..},...]。 */
    private fun parsePoints(arr: JSONArray): List<MediaPoint>? {
        if (arr.length() < 3) return null
        val out = ArrayList<MediaPoint>(arr.length())
        for (i in 0 until arr.length()) {
            val p = parsePoint(arr.opt(i)) ?: return null
            out.add(p)
        }
        return out
    }

    private fun parsePoint(raw: Any?): MediaPoint? = when (raw) {
        is JSONArray -> {
            if (raw.length() < 2) null else {
                val x = raw.optDouble(0, Double.NaN).toFloat()
                val y = raw.optDouble(1, Double.NaN).toFloat()
                if (x.isFinite() && y.isFinite()) MediaPoint(x, y) else null
            }
        }
        is JSONObject -> {
            val x = raw.optDouble("x", Double.NaN).toFloat()
            val y = raw.optDouble("y", Double.NaN).toFloat()
            if (x.isFinite() && y.isFinite()) MediaPoint(x, y) else null
        }
        else -> null
    }

    private fun parseRings(arr: JSONArray?): List<MediaRing>? {
        if (arr == null) return emptyList()
        val out = ArrayList<MediaRing>()
        for (i in 0 until arr.length()) {
            val ringArr = arr.optJSONArray(i) ?: return null
            val pts = parsePoints(ringArr) ?: return null
            out.add(MediaRing(pts))
        }
        return out
    }

    private fun parsePageHoles(arr: JSONArray?): List<List<MediaPoint>>? {
        if (arr == null) return emptyList()
        val out = ArrayList<List<MediaPoint>>()
        for (i in 0 until arr.length()) {
            val ringArr = arr.optJSONArray(i) ?: return null
            out.add(parsePoints(ringArr) ?: return null)
        }
        return out
    }

    private fun parseCrop(arr: JSONArray?): MediaCropRect? {
        if (arr == null || arr.length() < 4) return null
        val l = arr.optDouble(0, 0.0).toFloat()
        val t = arr.optDouble(1, 0.0).toFloat()
        val r = arr.optDouble(2, 1.0).toFloat()
        val b = arr.optDouble(3, 1.0).toFloat()
        if (!l.isFinite() || !t.isFinite() || !r.isFinite() || !b.isFinite()) return null
        return MediaCropRect(l, t, r, b).sanitized()
    }

    /** 诊断用：轮廓是否退化（面积接近 0）。 */
    fun isDegenerate(pl: MediaPlacement): Boolean {
        val area = MediaClipShapeOps.normalizedArea(MediaGeometry.footprintOf(pl))
        return abs(area) <= 1e-5f
    }

    private fun err(msg: String) = JSONObject().put("ok", false).put("error", msg)
}
