package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiControlRegistry
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiPack
import org.json.JSONObject
import java.io.File

/**
 * UI 自由化的运行时入口：控件目录 + 用户 UiPack 文件 + View 应用。
 * 第一阶段先走首页 5 个按钮的试点，后续页面按同一接口登记。
 */
object UiControlRuntime {
    const val HOME_PAGE = "home"
    private const val PACK_FILE = "ui_pack.json"
    private const val PACK_BACKUP_FILE = "ui_pack_backup.json"

    fun homeDescriptors(): List<UiControlDescriptor> = listOf(
        home("home.search", "搜索", "A01", "home.search"),
        home("home.appearance", "外观", "A02", "home.appearance"),
        home("home.tidy", "整理", "A03", "home.tidy"),
        home("home.new_folder", "新建文件夹", "A04", "home.newFolder"),
        home("home.new_search_folder", "搜索页新建", "A05", "home.newFolder"),
        surface("home.surface.base", "首页底色/壁纸底", "S01"),
        surface("home.surface.page", "页面底盘", "S02"),
        surface("home.card.surface", "笔记卡片底/壁纸", "S03")
    )

    private fun surface(controlId: String, name: String, code: String): UiControlDescriptor =
        UiControlDescriptor(
            controlId = controlId,
            displayName = name,
            shortCode = code,
            page = HOME_PAGE,
            actionId = "",
            kind = com.sideroca.shinian.core.ui.UiControlKind.SURFACE,
            defaultHit = UiHitRegion(UiHitKind.NONE)
        )

    private fun home(controlId: String, name: String, code: String, actionId: String): UiControlDescriptor =
        UiControlDescriptor(
            controlId = controlId,
            displayName = name,
            shortCode = code,
            page = HOME_PAGE,
            actionId = actionId,
            defaultHit = UiHitRegion(UiHitKind.RECT, 0f, 0f, 0f, 0f)
        )

    const val NOTE_PAGE = "note"
    const val LOOK_PAGE = "look"
    private const val CATALOG_FILE = "ui_catalog.json"
    private const val BOUNDS_FILE = "ui_bounds.json"

    fun noteDescriptors(): List<UiControlDescriptor> {
        val out = ArrayList<UiControlDescriptor>()
        out.add(
            UiControlDescriptor(
                controlId = "note.appearance", displayName = "外观", shortCode = "N01",
                page = NOTE_PAGE, actionId = "note.appearance"
            )
        )
        out.add(
            UiControlDescriptor(
                controlId = "note.canvas", displayName = "画布", shortCode = "N02",
                page = NOTE_PAGE, actionId = "note.canvas"
            )
        )
        out.add(
            UiControlDescriptor(
                controlId = "note.undo", displayName = "撤销", shortCode = "N03",
                page = NOTE_PAGE, actionId = "note.undo"
            )
        )
        out.add(
            UiControlDescriptor(
                controlId = "note.redo", displayName = "重做", shortCode = "N04",
                page = NOTE_PAGE, actionId = "note.redo"
            )
        )
        out.add(
            UiControlDescriptor(
                controlId = "note.surface.paper", displayName = "笔记纸张/底色", shortCode = "N05",
                page = NOTE_PAGE, actionId = "",
                kind = com.sideroca.shinian.core.ui.UiControlKind.SURFACE,
                defaultHit = UiHitRegion(UiHitKind.NONE)
            )
        )
        try {
            com.sideroca.shinian.editor.panel.EditorPanelSpecs.defaultTools().forEachIndexed { i, spec ->
                out.add(
                    UiControlDescriptor(
                        controlId = "editor.tool.${spec.id}",
                        displayName = spec.label,
                        shortCode = "P%02d".format(i + 1),
                        page = NOTE_PAGE,
                        actionId = "editor.tool.${spec.id}"
                    )
                )
            }
        } catch (_: Throwable) {
        }
        return out
    }

    private fun catalogFile(ctx: Context): File = File(ctx.filesDir, CATALOG_FILE)

    private fun loadDiscoveredAll(ctx: Context): JSONObject {
        val f = catalogFile(ctx)
        if (!f.exists() || f.length() <= 0L) return JSONObject()
        return try { JSONObject(f.readText()) } catch (_: Throwable) { JSONObject() }
    }

    fun discoveredDescriptors(ctx: Context, page: String): List<UiControlDescriptor> {
        val arr = loadDiscoveredAll(ctx).optJSONObject(page)?.optJSONArray("controls") ?: return emptyList()
        val out = ArrayList<UiControlDescriptor>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val d = UiControlDescriptor.fromJson(o)
            if (d.controlId.isNotBlank()) out.add(d)
        }
        return out
    }

    /** 页面运行时发现一个可调控件（如设置页的文本按钮）并永久登记到该页目录。 */
    fun discoverControl(ctx: Context, page: String, descriptor: UiControlDescriptor) {
        if (descriptor.controlId.isBlank()) return
        try {
            val root = loadDiscoveredAll(ctx)
            val pageObj = root.optJSONObject(page) ?: JSONObject().also { root.put(page, it) }
            val arr = pageObj.optJSONArray("controls") ?: org.json.JSONArray().also { pageObj.put("controls", it) }
            for (i in 0 until arr.length()) {
                if (arr.optJSONObject(i)?.optString("controlId", "") == descriptor.controlId) return
            }
            arr.put(descriptor.toJson())
            catalogFile(ctx).writeText(root.toString())
        } catch (_: Throwable) {
        }
    }

    fun descriptors(page: String): List<UiControlDescriptor> = when (page) {
        HOME_PAGE -> homeDescriptors()
        NOTE_PAGE -> noteDescriptors()
        else -> emptyList()
    }

    fun descriptors(ctx: Context, page: String): List<UiControlDescriptor> {
        val base = descriptors(page)
        val discovered = discoveredDescriptors(ctx, page).filter { d -> base.none { it.controlId == d.controlId } }
        return base + discovered
    }

    fun packFile(ctx: Context): File = File(ctx.filesDir, PACK_FILE)

    fun loadPack(ctx: Context): UiPack {
        val f = packFile(ctx)
        if (!f.exists() || f.length() <= 0L) return UiPack()
        return try {
            UiPack.fromJson(JSONObject(f.readText()))
        } catch (_: Throwable) {
            UiPack()
        }
    }

    fun savePack(ctx: Context, pack: UiPack) {
        try {
            packFile(ctx).writeText(pack.toJson().toString())
        } catch (_: Throwable) {
        }
    }

    /** 修改前备份上一份 pack，编辑器“撤销上一步”用。 */
    fun backupPack(ctx: Context) {
        try {
            val cur = packFile(ctx)
            if (cur.exists() && cur.length() > 0) {
                cur.copyTo(File(ctx.filesDir, PACK_BACKUP_FILE), overwrite = true)
            }
        } catch (_: Throwable) {
        }
    }

    fun hasBackup(ctx: Context): Boolean =
        File(ctx.filesDir, PACK_BACKUP_FILE).let { it.exists() && it.length() > 0 }

    fun restoreBackup(ctx: Context): Boolean {
        return try {
            val b = File(ctx.filesDir, PACK_BACKUP_FILE)
            if (!b.exists() || b.length() <= 0) return false
            b.copyTo(packFile(ctx), overwrite = true)
            true
        } catch (_: Throwable) { false }
    }

    /** 兼容旧 ThemeMixActivity 写入的 shinian_skin_overrides 组件图片；只做一次迁移。 */
    fun migrateLegacySkinIfNeeded(ctx: Context) {
        try {
            val sp = ctx.getSharedPreferences("shinian_skin_overrides", Context.MODE_PRIVATE)
            if (sp.getBoolean("ui_pack_migrated", false)) return
            val raw = sp.getString("overrides_json", "") ?: ""
            if (raw.isNotBlank()) {
                val root = JSONObject(raw)
                val comps = root.optJSONObject("components")
                if (comps != null) {
                    val pack = loadPack(ctx)
                    val ovs = LinkedHashMap(pack.overrides)
                    for (id in comps.keys()) {
                        val c = comps.optJSONObject(id) ?: continue
                        val normal = c.optString("normalImage", "")
                        val pressed = c.optString("pressedImage", "")
                        val selected = c.optString("selectedImage", "")
                        if (normal.isBlank() && pressed.isBlank() && selected.isBlank()) continue
                        val old = ovs[id] ?: UiControlOverride(controlId = id)
                        ovs[id] = old.copy(
                            visual = old.visual.copy(
                                normalImage = if (old.visual.normalImage.isBlank()) normal else old.visual.normalImage,
                                pressedImage = if (old.visual.pressedImage.isBlank()) pressed else old.visual.pressedImage,
                                selectedImage = if (old.visual.selectedImage.isBlank()) selected else old.visual.selectedImage
                            )
                        )
                    }
                    savePack(ctx, pack.copy(overrides = ovs))
                }
            }
            sp.edit().putBoolean("ui_pack_migrated", true).apply()
        } catch (_: Throwable) {
        }
    }

    /** 给外部 AI/ChatGPT 的控件目录：稳定 id、中文名、短码、页面、动作、模板格子。 */
    fun catalogJson(ctx: Context, page: String): String {
        val root = JSONObject()
        root.put("formatVersion", 1)
        root.put("page", page)
        root.put("packFile", PACK_FILE)
        val controls = org.json.JSONArray()
        for (d in descriptors(ctx, page)) {
            controls.put(JSONObject().apply {
                put("controlId", d.controlId)
                put("displayName", d.displayName)
                put("shortCode", d.shortCode)
                put("kind", d.kind.name)
                put("actionId", d.actionId)
                put("removable", d.removable)
            })
        }
        root.put("controls", controls)
        root.put("template", com.sideroca.shinian.core.ui.UiTemplateBuilder.build(page, descriptors(ctx, page)).toJson())
        root.put("packSchema", JSONObject().apply {
            put("formatVersion", 1)
            put("overrides", "map controlId -> {removed,hidden,actionId,zIndex,visual,hit}")
            put("visual", "normalImage/pressedImage/selectedImage/disabledImage/fit/alpha/scaleX/scaleY/rotationDeg/offsetX/offsetY/tintColor/fillColor/visible/effectJson")
            put("hit", "kind RECT|OVAL|POLYGON|NONE, x,y,width,height,rotationDeg,points[,enabled]")
        })
        return root.toString(2)
    }

    fun exportPackJson(ctx: Context): String =
        try { loadPack(ctx).toJson().toString(2) } catch (_: Throwable) { "{}" }

    /** B 路线的纯 JSON 入口：导入后由调用页调用 applyPage 刷新；返回 false 不覆盖旧包。 */
    fun importPackJson(ctx: Context, raw: String): Boolean {
        return try {
            val pack = UiPack.fromJson(JSONObject(raw))
            savePack(ctx, pack)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun applyPack(ctx: Context, pack: UiPack) {
        savePack(ctx, pack)
    }

    fun clearOverrides(ctx: Context) {
        savePack(ctx, UiPack())
    }

    fun registry(ctx: Context, page: String): UiControlRegistry {
        val desc = descriptors(ctx, page).associateBy { it.controlId }
        val pack = loadPack(ctx)
        val overrides = LinkedHashMap<String, UiControlOverride>()
        for ((id, ov) in pack.overrides) {
            if (desc.containsKey(id)) overrides[id] = ov
        }
        return UiControlRegistry(desc, overrides)
    }

    /** 自动发现页面里还没手工登记的「可点击文本/图标按钮」，给稳定自动 id 并登记。
     *  只收 TextView/ImageView 类型的 clickable 控件，避免把整块容器/编辑器画布当按钮。 */
    fun autoDiscover(ctx: Context, page: String, root: android.view.View) {
        try {
            if (UiControlTags.idOf(root) == null) {
                val v = root
                val interesting = (v.isClickable && (v is android.widget.TextView || v is android.widget.ImageView)) ||
                    v is android.widget.SeekBar || v is android.widget.CompoundButton
                if (interesting) {
                    var id: String? = null
                    var name: String? = null
                    if (v.id != android.view.View.NO_ID) {
                        val rid = try { ctx.resources.getResourceEntryName(v.id) } catch (_: Throwable) { "" }
                        if (rid.isNotBlank()) {
                            id = "$page.auto.id.$rid"
                            name = (v as? android.widget.TextView)?.text?.toString()?.take(24)?.ifBlank { rid } ?: rid
                        }
                    }
                    if (id == null && v is android.widget.TextView) {
                        val label = v.text?.toString()?.trim().orEmpty()
                        if (label.isNotEmpty() && label.length <= 24) {
                            val slug = label.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff]"), "").take(28)
                            if (slug.isNotBlank()) {
                                id = "$page.auto.txt.$slug"
                                name = label
                            }
                        }
                    }
                    if (id != null) {
                        UiControlTags.tag(v, id)
                        discoverControl(
                            ctx, page,
                            UiControlDescriptor(
                                controlId = id,
                                displayName = name ?: "",
                                page = page
                            )
                        )
                    }
                }
            }
            if (root is android.view.ViewGroup) {
                for (i in 0 until root.childCount) autoDiscover(ctx, page, root.getChildAt(i))
            }
        } catch (_: Throwable) {
        }
    }

    private fun boundsFile(ctx: Context): File = File(ctx.filesDir, BOUNDS_FILE)

    private fun loadBoundsAll(ctx: Context): JSONObject {
        val f = boundsFile(ctx)
        if (!f.exists() || f.length() <= 0L) return JSONObject()
        return try { JSONObject(f.readText()) } catch (_: Throwable) { JSONObject() }
    }

    /** 记录控件真实布局尺寸，供 UI 编辑器的命中框预览/拖动按同一比例换算。 */
    fun recordBounds(ctx: Context, page: String, controlId: String, w: Int, h: Int) {
        if (w <= 0 || h <= 0 || controlId.isBlank()) return
        try {
            val all = loadBoundsAll(ctx)
            val pageObj = all.optJSONObject(page) ?: JSONObject().also { all.put(page, it) }
            pageObj.put(controlId, JSONObject().put("w", w).put("h", h))
            boundsFile(ctx).writeText(all.toString())
        } catch (_: Throwable) {
        }
    }

    fun bounds(ctx: Context, page: String, controlId: String): IntArray? {
        val o = loadBoundsAll(ctx).optJSONObject(page)?.optJSONObject(controlId) ?: return null
        val w = o.optInt("w", 0)
        val h = o.optInt("h", 0)
        return if (w > 0 && h > 0) intArrayOf(w, h) else null
    }

    private fun recordBoundsTree(ctx: Context, page: String, root: android.view.View) {
        try {
            val id = UiControlTags.idOf(root)
            if (id != null && root.width > 0 && root.height > 0) {
                recordBounds(ctx, page, id, root.width, root.height)
            }
            if (root is android.view.ViewGroup) {
                for (i in 0 until root.childCount) recordBoundsTree(ctx, page, root.getChildAt(i))
            }
        } catch (_: Throwable) {
        }
    }

    fun applyPage(ctx: Context, root: android.view.View, page: String) {
        autoDiscover(ctx, page, root)
        recordBoundsTree(ctx, page, root)
        UiControlApplier.apply(root, registry(ctx, page), ctx.filesDir)
    }
}
