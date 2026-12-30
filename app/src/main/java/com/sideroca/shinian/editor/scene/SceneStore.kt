package com.sideroca.shinian.editor.scene

import android.content.Context
import com.sideroca.shinian.core.scene.SceneArticleBlock
import com.sideroca.shinian.core.space.ArticleBlockTransform
import com.sideroca.shinian.core.space.CameraState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 终局无限画布状态保存：按“画布”分文件保存文章块摆放变换 + 相机 + z 序 + 成员。
 * - 每篇笔记默认有自己的画布（canvasId = c<noteId>）；
 * - 通过连携/同画布加入的成员会写到 scene_index.json：noteId -> canvasId，之后从这些笔记进入也打开同一画布；
 * - 旧版全局 final_scene.json 首次访问时迁移成 canvas_legacy.json（成员全部指向 legacy）。
 */
object SceneStore {
    private const val LEGACY_FILE = "final_scene.json"
    private const val INDEX_FILE = "scene_index.json"
    private const val VERSION = 3

    data class Saved(
        val transforms: Map<String, ArticleBlockTransform>,
        val camera: CameraState?,
        val members: Set<String> = emptySet(),
        /** 每个文章块的 z 序；旧文件没有时为空，由调用方按顺序补。 */
        val z: Map<String, Int> = emptyMap()
    )

    private fun safeId(id: String): String =
        id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.ifEmpty { "default" }

    private fun canvasFile(ctx: Context, canvasId: String): File =
        File(ctx.filesDir, "canvas_${safeId(canvasId)}.json")

    private fun indexFile(ctx: Context): File = File(ctx.filesDir, INDEX_FILE)

    private fun loadIndex(ctx: Context): MutableMap<String, String> {
        val map = LinkedHashMap<String, String>()
        try {
            val f = indexFile(ctx)
            if (!f.exists()) return map
            val o = JSONObject(f.readText())
            val m = o.optJSONObject("memberToCanvas") ?: return map
            for (k in m.keys()) {
                val v = m.optString(k, "")
                if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
            }
        } catch (_: Throwable) {
        }
        return map
    }

    private fun saveIndex(ctx: Context, map: Map<String, String>) {
        try {
            val o = JSONObject()
            val m = JSONObject()
            for ((k, v) in map) m.put(k, v)
            o.put("version", 1)
            o.put("memberToCanvas", m)
            val tmp = File(ctx.filesDir, "$INDEX_FILE.tmp")
            tmp.writeText(o.toString())
            val dest = indexFile(ctx)
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        } catch (_: Throwable) {
        }
    }

    /** 取某篇笔记所在的画布 id；没有记录则给它自己的新画布 c<noteId>。 */
    fun canvasIdFor(ctx: Context, noteId: Long): String {
        ensureLegacyMigrated(ctx)
        val key = noteId.toString()
        return loadIndex(ctx)[key] ?: "c$key"
    }

    /** 从画布移除某篇笔记（解除 note→canvas 绑定，让它以后回到自己的画布）。 */
    fun unbind(ctx: Context, noteId: Long) {
        ensureLegacyMigrated(ctx)
        val map = loadIndex(ctx)
        if (map.remove(noteId.toString()) != null) saveIndex(ctx, map)
    }

    private fun ensureLegacyMigrated(ctx: Context) {
        try {
            val idxFile = indexFile(ctx)
            val legacy = File(ctx.filesDir, LEGACY_FILE)
            if (idxFile.exists() || !legacy.exists()) return
            val text = legacy.readText()
            val root = try { JSONObject(text) } catch (_: Throwable) { null } ?: return
            val members = HashSet<String>()
            root.optJSONArray("members")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i, "").takeIf { it.isNotEmpty() }?.let { members.add(it) }
                }
            }
            val dest = canvasFile(ctx, "legacy")
            dest.writeText(text)
            val map = LinkedHashMap<String, String>()
            for (m in members) map[m] = "legacy"
            saveIndex(ctx, map)
            // 旧文件改名保留，避免下次再被当新迁移
            val bak = File(ctx.filesDir, "final_scene.migrated.json")
            if (bak.exists()) bak.delete()
            legacy.renameTo(bak)
        } catch (_: Throwable) {
        }
    }

    fun load(ctx: Context, canvasId: String): Saved {
        val f = canvasFile(ctx, canvasId)
        if (!f.exists()) return Saved(emptyMap(), null, emptySet())
        return try {
            val root = JSONObject(f.readText())
            if (root.optInt("version", 0) < 2) return Saved(emptyMap(), null, emptySet())
            val map = HashMap<String, ArticleBlockTransform>()
            val z = HashMap<String, Int>()
            val arr = root.optJSONArray("blocks") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "")
                if (id.isEmpty()) continue
                map[id] = ArticleBlockTransform(
                    x = o.optDouble("x", 0.0).toFloat(),
                    y = o.optDouble("y", 0.0).toFloat(),
                    scaleX = o.optDouble("scaleX", 1.0).toFloat().takeIf { it > 0.01f } ?: 1f,
                    scaleY = o.optDouble("scaleY", 1.0).toFloat().takeIf { it > 0.01f } ?: 1f,
                    rotationDeg = o.optDouble("rotationDeg", 0.0).toFloat()
                )
                if (o.has("z")) z[id] = o.optInt("z", 0)
            }
            val camera = root.optJSONObject("camera")?.let { o ->
                CameraState(
                    centerX = o.optDouble("centerX", 0.0).toFloat(),
                    centerY = o.optDouble("centerY", 0.0).toFloat(),
                    zoom = o.optDouble("zoom", 1.0).toFloat().coerceAtLeast(0.001f),
                    rotationDeg = o.optDouble("rotationDeg", 0.0).toFloat(),
                    pitchDeg = o.optDouble("pitchDeg", 0.0).toFloat(),
                    yawDeg = o.optDouble("yawDeg", 0.0).toFloat()
                )
            }
            val members = HashSet<String>()
            root.optJSONArray("members")?.let { arr2 ->
                for (i in 0 until arr2.length()) {
                    arr2.optString(i, "").takeIf { it.isNotEmpty() }?.let { members.add(it) }
                }
            }
            Saved(map, camera, members, z)
        } catch (_: Throwable) {
            Saved(emptyMap(), null, emptySet())
        }
    }

    fun save(
        ctx: Context,
        canvasId: String,
        blocks: List<SceneArticleBlock>,
        camera: CameraState,
        members: Set<String> = emptySet()
    ) {
        try {
            ensureLegacyMigrated(ctx)
            val root = JSONObject()
            root.put("version", VERSION)
            root.put("canvasId", canvasId)
            val arr = JSONArray()
            for (b in blocks) {
                val t = b.transform
                arr.put(
                    JSONObject()
                        .put("id", b.articleId)
                        .put("x", t.x.toDouble()).put("y", t.y.toDouble())
                        .put("scaleX", t.scaleX.toDouble()).put("scaleY", t.scaleY.toDouble())
                        .put("rotationDeg", t.rotationDeg.toDouble())
                        .put("z", b.zIndex)
                )
            }
            root.put("blocks", arr)
            root.put("members", JSONArray().apply { for (m in members) put(m) })
            root.put(
                "camera",
                JSONObject()
                    .put("centerX", camera.centerX.toDouble()).put("centerY", camera.centerY.toDouble())
                    .put("zoom", camera.zoom.toDouble()).put("rotationDeg", camera.rotationDeg.toDouble())
                    .put("pitchDeg", camera.pitchDeg.toDouble()).put("yawDeg", camera.yawDeg.toDouble())
            )
            val tmp = File(ctx.filesDir, "canvas_${safeId(canvasId)}.json.tmp")
            tmp.writeText(root.toString())
            val dest = canvasFile(ctx, canvasId)
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
            // 同步 noteId -> canvasId 索引（所有成员，加上画布自己的成员）
            if (members.isNotEmpty()) {
                val map = loadIndex(ctx)
                for (m in members) map[m] = canvasId
                saveIndex(ctx, map)
            }
        } catch (_: Throwable) {
        }
    }
}
