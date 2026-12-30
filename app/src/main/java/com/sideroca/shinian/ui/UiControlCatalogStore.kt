package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.core.ui.UiControlDescriptor
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 运行时发现的控件目录：filesDir/ui_catalog.json；与静态目录分离，便于纯核心/持久化复用。 */
object UiControlCatalogStore {
    private const val CATALOG_FILE = "ui_catalog.json"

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
        try {
            val root = loadAll(ctx)
            val pageObj = root.optJSONObject(page) ?: JSONObject().also { root.put(page, it) }
            val arr = pageObj.optJSONArray("controls") ?: JSONArray().also { pageObj.put("controls", it) }
            for (i in 0 until arr.length()) {
                if (arr.optJSONObject(i)?.optString("controlId", "") == descriptor.controlId) return
            }
            arr.put(descriptor.toJson())
            catalogFile(ctx).writeText(root.toString())
        } catch (_: Throwable) {
        }
    }
}
