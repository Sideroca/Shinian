package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.core.ui.UiControlDescriptor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 运行时发现的控件目录：filesDir/ui_catalog.json；与静态目录分离，便于纯核心/持久化复用。
 * 支持线程内批处理（UiPageSpecRenderer.render 外层 beginBatch/endBatch）：一页首次渲染的 N 个控件
 * 只读一次/写一次文件，避免“每发现一个控件就整文件 IO 一次”。
 */
object UiControlCatalogStore {
    private const val CATALOG_FILE = "ui_catalog.json"
    private val lock = Any()
    private val batchDepth = ThreadLocal<Int>()
    private val batchQueue =
        ThreadLocal<MutableMap<String, Pair<Context, MutableMap<String, MutableList<UiControlDescriptor>>>>>()

    private fun catalogFile(ctx: Context): File = File(ctx.filesDir, CATALOG_FILE)

    private fun loadAll(ctx: Context): JSONObject {
        val f = catalogFile(ctx)
        if (!f.exists() || f.length() <= 0L) return JSONObject()
        return try { JSONObject(f.readText()) } catch (_: Throwable) { JSONObject() }
    }

    /** 运行时登记过的所有页面 key（供全页面目录/导出使用）。 */
    fun catalogPages(ctx: Context): List<String> {
        val all = loadAll(ctx)
        return all.keys().asSequence().map { it }.filter { it.isNotBlank() }.toList()
    }

    fun discoveredDescriptors(ctx: Context, page: String): List<UiControlDescriptor> {
        val arr = loadAll(ctx).optJSONObject(page)?.optJSONArray("controls") ?: return emptyList()
        val out = ArrayList<UiControlDescriptor>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val d = UiControlDescriptor.fromJson(o)
            if (d.controlId.isNotBlank()) out.add(d)
        }
        return out
    }

    fun discoverControl(ctx: Context, page: String, descriptor: UiControlDescriptor) {
        if (descriptor.controlId.isBlank()) return
        val depth = batchDepth.get() ?: 0
        if (depth > 0) {
            val q = batchQueue.get() ?: LinkedHashMap<String, Pair<Context, MutableMap<String, MutableList<UiControlDescriptor>>>>().also {
                batchQueue.set(it)
            }
            val key = ctx.filesDir.absolutePath
            val entry = q.getOrPut(key) { ctx to LinkedHashMap() }
            entry.second.getOrPut(page) { ArrayList() }.add(descriptor)
            return
        }
        discoverControls(ctx, page, listOf(descriptor))
    }

    /** 批量登记（一次读写）：用于运行时一次发现多个控件的调用方。 */
    fun discoverControls(ctx: Context, page: String, descriptors: List<UiControlDescriptor>) {
        if (descriptors.isEmpty()) return
        synchronized(lock) {
            try {
                val root = loadAll(ctx)
                val pageObj = root.optJSONObject(page) ?: JSONObject().also { root.put(page, it) }
                val arr = pageObj.optJSONArray("controls") ?: JSONArray().also { pageObj.put("controls", it) }
                val seen = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("controlId", "") ?: ""
                    if (id.isNotBlank()) seen.add(id)
                }
                var changed = false
                for (d in descriptors) {
                    if (d.controlId.isBlank() || !seen.add(d.controlId)) continue
                    arr.put(d.toJson())
                    changed = true
                }
                if (changed) catalogFile(ctx).writeText(root.toString())
            } catch (_: Throwable) {
            }
        }
    }

    /** 在页面渲染外层开启线程内批处理：多次 discoverControl 只在 endBatch 时一页写一次盘。 */
    fun beginBatch() {
        val d = batchDepth.get() ?: 0
        batchDepth.set(d + 1)
        if (d == 0) batchQueue.set(LinkedHashMap())
    }

    fun endBatch() {
        val d = (batchDepth.get() ?: 0) - 1
        if (d > 0) {
            batchDepth.set(d)
            return
        }
        batchDepth.set(0)
        val q = batchQueue.get()
        batchQueue.set(null)
        if (q == null) return
        for ((_, entry) in q) {
            val ctx = entry.first
            for ((page, list) in entry.second) {
                discoverControls(ctx, page, list)
            }
        }
    }
}
