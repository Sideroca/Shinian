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

    fun homeDescriptors(): List<UiControlDescriptor> = listOf(
        home("home.search", "搜索", "A01", "home.search"),
        home("home.appearance", "外观", "A02", "home.appearance"),
        home("home.tidy", "整理", "A03", "home.tidy"),
        home("home.new_folder", "新建文件夹", "A04", "home.newFolder"),
        home("home.new_search_folder", "搜索页新建", "A05", "home.newFolder"),
        surface("home.surface.base", "首页底色/壁纸底", "S01"),
        surface("home.surface.page", "页面底盘", "S02")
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

    fun descriptors(page: String): List<UiControlDescriptor> = when (page) {
        HOME_PAGE -> homeDescriptors()
        NOTE_PAGE -> noteDescriptors()
        else -> emptyList()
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

    /** 给外部 AI/ChatGPT 的控件目录：稳定 id、中文名、短码、页面、动作、模板格子。 */
    fun catalogJson(page: String): String {
        val root = JSONObject()
        root.put("formatVersion", 1)
        root.put("page", page)
        root.put("packFile", PACK_FILE)
        val controls = org.json.JSONArray()
        for (d in descriptors(page)) {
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
        root.put("template", com.sideroca.shinian.core.ui.UiTemplateBuilder.build(page, descriptors(page)).toJson())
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
        val desc = descriptors(page).associateBy { it.controlId }
        val pack = loadPack(ctx)
        val overrides = LinkedHashMap<String, UiControlOverride>()
        for ((id, ov) in pack.overrides) {
            if (desc.containsKey(id)) overrides[id] = ov
        }
        return UiControlRegistry(desc, overrides)
    }

    fun applyPage(ctx: Context, root: android.view.View, page: String) {
        UiControlApplier.apply(root, registry(ctx, page), ctx.filesDir)
    }
}
