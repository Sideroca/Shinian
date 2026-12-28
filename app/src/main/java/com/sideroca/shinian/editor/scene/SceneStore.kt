package com.sideroca.shinian.editor.scene

import android.content.Context
import com.sideroca.shinian.core.scene.SceneArticleBlock
import com.sideroca.shinian.core.space.ArticleBlockTransform
import com.sideroca.shinian.core.space.CameraState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 终局无限画布状态保存：文章块的摆放变换 + 相机，不改变文章内部内容。 */
object SceneStore {
    private const val FILE = "final_scene.json"
    private const val VERSION = 2

    data class Saved(
        val transforms: Map<String, ArticleBlockTransform>,
        val camera: CameraState?,
        val members: Set<String> = emptySet()
    )

    private fun file(ctx: Context): File = File(ctx.filesDir, FILE)

    fun load(ctx: Context): Saved {
        val f = file(ctx)
        if (!f.exists()) return Saved(emptyMap(), null, emptySet())
        return try {
            val root = JSONObject(f.readText())
            if (root.optInt("version", 0) < VERSION) return Saved(emptyMap(), null, emptySet())
            val map = HashMap<String, ArticleBlockTransform>()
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
            root.optJSONArray("members")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i, "").takeIf { it.isNotEmpty() }?.let { members.add(it) }
            }
            Saved(map, camera, members)
        } catch (_: Throwable) {
            Saved(emptyMap(), null, emptySet())
        }
    }

    fun save(ctx: Context, blocks: List<SceneArticleBlock>, camera: CameraState, members: Set<String> = emptySet()) {
        try {
            val root = JSONObject()
            root.put("version", VERSION)
            val arr = JSONArray()
            for (b in blocks) {
                val t = b.transform
                arr.put(JSONObject()
                    .put("id", b.articleId)
                    .put("x", t.x.toDouble()).put("y", t.y.toDouble())
                    .put("scaleX", t.scaleX.toDouble()).put("scaleY", t.scaleY.toDouble())
                    .put("rotationDeg", t.rotationDeg.toDouble()))
            }
            root.put("blocks", arr)
            root.put("members", JSONArray().apply { for (m in members) put(m) })
            root.put("camera", JSONObject()
                .put("centerX", camera.centerX.toDouble()).put("centerY", camera.centerY.toDouble())
                .put("zoom", camera.zoom.toDouble()).put("rotationDeg", camera.rotationDeg.toDouble())
                .put("pitchDeg", camera.pitchDeg.toDouble()).put("yawDeg", camera.yawDeg.toDouble()))
            val tmp = File(ctx.filesDir, "$FILE.tmp")
            tmp.writeText(root.toString())
            val dest = file(ctx)
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        } catch (_: Throwable) {
        }
    }
}
