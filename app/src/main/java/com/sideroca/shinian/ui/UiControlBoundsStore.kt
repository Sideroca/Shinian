package com.sideroca.shinian.ui

import android.content.Context
import android.view.View
import org.json.JSONObject
import java.io.File

/** 控件布局 bounds（相对页面根）文件存储：ui_bounds.json；供编辑器预览/命中框换算。 */
object UiControlBoundsStore {
    private const val BOUNDS_FILE = "ui_bounds.json"

    private fun boundsFile(ctx: Context): File = File(ctx.filesDir, BOUNDS_FILE)

    private fun loadAll(ctx: Context): JSONObject {
        val f = boundsFile(ctx)
        if (!f.exists() || f.length() <= 0L) return JSONObject()
        return try { JSONObject(f.readText()) } catch (_: Throwable) { JSONObject() }
    }

    fun record(ctx: Context, page: String, controlId: String, x: Int, y: Int, w: Int, h: Int) {
        if (w <= 0 || h <= 0 || controlId.isBlank()) return
        try {
            val all = loadAll(ctx)
            val pageObj = all.optJSONObject(page) ?: JSONObject().also { all.put(page, it) }
            pageObj.put(controlId, JSONObject().put("x", x).put("y", y).put("w", w).put("h", h))
            boundsFile(ctx).writeText(all.toString())
        } catch (_: Throwable) {
        }
    }

    fun boundsRect(ctx: Context, page: String, controlId: String): IntArray? {
        val o = loadAll(ctx).optJSONObject(page)?.optJSONObject(controlId) ?: return null
        val w = o.optInt("w", 0)
        val h = o.optInt("h", 0)
        if (w <= 0 || h <= 0) return null
        return intArrayOf(o.optInt("x", 0), o.optInt("y", 0), w, h)
    }

    fun bounds(ctx: Context, page: String, controlId: String): IntArray? {
        val r = boundsRect(ctx, page, controlId) ?: return null
        return intArrayOf(r[2], r[3])
    }

    fun pageSize(ctx: Context, page: String): IntArray? {
        val r = boundsRect(ctx, page, "__page__") ?: return null
        return intArrayOf(r[2], r[3])
    }

    fun recordTree(ctx: Context, page: String, root: View) {
        try {
            val f = boundsFile(ctx)
            val oldText = if (f.exists() && f.length() > 0) try { f.readText() } catch (_: Throwable) { "" } else ""
            val all = if (oldText.isBlank()) JSONObject() else try { JSONObject(oldText) } catch (_: Throwable) { JSONObject() }
            val pageObj = all.optJSONObject(page) ?: JSONObject().also { all.put(page, it) }
            fun put(id: String, x: Int, y: Int, w: Int, h: Int) {
                if (id.isBlank() || w <= 0 || h <= 0) return
                pageObj.put(id, JSONObject().put("x", x).put("y", y).put("w", w).put("h", h))
            }
            if (root.width > 0 && root.height > 0) put("__page__", 0, 0, root.width, root.height)
            val rootLoc = IntArray(2)
            root.getLocationOnScreen(rootLoc)
            fun walk(v: View) {
                val id = UiControlTags.idOf(v)
                if (id != null && v.width > 0 && v.height > 0 && v.isShown) {
                    val loc = IntArray(2)
                    v.getLocationOnScreen(loc)
                    put(id, loc[0] - rootLoc[0], loc[1] - rootLoc[1], v.width, v.height)
                }
                if (v is android.view.ViewGroup) {
                    for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
            }
            walk(root)
            val newText = all.toString()
            if (newText != oldText) f.writeText(newText)
        } catch (_: Throwable) {
        }
    }
}
