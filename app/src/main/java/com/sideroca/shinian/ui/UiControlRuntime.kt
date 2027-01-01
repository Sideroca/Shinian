package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiControlRegistry
import com.sideroca.shinian.core.ui.UiControlRegistryBuilder
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPackStore
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * UI 自由化的运行时入口：控件目录 + 用户 UiPack 文件 + View 应用。
 * 第一阶段先走首页 5 个按钮的试点，后续页面按同一接口登记。
 */
object UiControlRuntime {
    const val HOME_PAGE = "home"

    const val NOTE_PAGE = "note"
    const val LOOK_PAGE = "look"
    const val CANVAS_PAGE = "canvas"
    const val DIALOG_PAGE = "dialog"

    fun discoveredDescriptors(ctx: Context, page: String): List<UiControlDescriptor> =
        UiControlCatalogStore.discoveredDescriptors(ctx, page)

    /** 页面运行时发现一个可调控件（如设置页的文本按钮）并永久登记到该页目录。 */
    fun discoverControl(ctx: Context, page: String, descriptor: UiControlDescriptor) {
        UiControlCatalogStore.discoverControl(ctx, page, descriptor)
    }

    fun homeDescriptors(): List<UiControlDescriptor> = UiControlCatalog.homeDescriptors()

    fun noteDescriptors(): List<UiControlDescriptor> = UiControlCatalog.noteDescriptors()

    fun descriptors(page: String): List<UiControlDescriptor> = when (page) {
        HOME_PAGE -> homeDescriptors()
        NOTE_PAGE -> noteDescriptors()
        LOOK_PAGE -> com.sideroca.shinian.core.ui.UiPageSpecCatalog.descriptors(page, SettingsPageSpec.default())
        "lab" -> com.sideroca.shinian.core.ui.UiPageSpecCatalog.descriptors(page, LabPageSpec.default())
        "custom_home" -> com.sideroca.shinian.core.ui.UiPageSpecCatalog.descriptors(page, CustomHomePageSpec.default())
        "theme_mix" -> com.sideroca.shinian.core.ui.UiPageSpecCatalog.descriptors(page, ThemeMixPageSpec.default())
        else -> {
            val cardSpec = com.sideroca.shinian.core.ui.UiCardSpecs.defaultSpec(page)
            if (cardSpec != null) {
                com.sideroca.shinian.core.ui.UiPageSpecCatalog.descriptors(page, cardSpec)
            } else emptyList()
        }
    }

    fun descriptors(ctx: Context, page: String): List<UiControlDescriptor> {
        val base = descriptors(page)
        val discovered = discoveredDescriptors(ctx, page)
        return UiControlRegistryBuilder.mergeDescriptors(base, discovered)
    }

    private fun store(ctx: Context) = FileUiPackStore(ctx.filesDir)

    fun packFile(ctx: Context): File = File(ctx.filesDir, UiPackStore.PACK_FILE)

    fun loadPack(ctx: Context): UiPack = UiPackStore.loadPack(store(ctx))

    fun savePack(ctx: Context, pack: UiPack) {
        UiPackStore.savePack(store(ctx), pack)
    }

    /** 修改前备份上一份 pack，编辑器“撤销上一步”用。 */
    fun backupPack(ctx: Context) {
        UiPackStore.backupPack(store(ctx))
    }

    fun hasBackup(ctx: Context): Boolean = UiPackStore.hasBackup(store(ctx))

    fun restoreBackup(ctx: Context): Boolean = UiPackStore.restoreBackup(store(ctx))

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
        root.put("packFile", UiPackStore.PACK_FILE)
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
        try {
            val defaultSpec = when (page) {
                LOOK_PAGE -> SettingsPageSpec.default()
                "lab" -> LabPageSpec.default()
                "custom_home" -> CustomHomePageSpec.default()
                "theme_mix" -> ThemeMixPageSpec.default()
                else -> com.sideroca.shinian.core.ui.UiCardSpecs.defaultSpec(page)
            }
            val ids = when (page) {
                LOOK_PAGE -> SettingsPageSpec.actionIds
                "lab" -> LabPageSpec.actionIds
                "custom_home" -> CustomHomePageSpec.actionIds
                "theme_mix" -> ThemeMixPageSpec.actionIds
                else -> defaultSpec?.let { com.sideroca.shinian.core.ui.UiCardSpecs.actionIds(it) } ?: emptyList()
            }
            if (defaultSpec != null) {
                root.put("defaultPageSpec", defaultSpec.toJson())
                root.put("actionIds", org.json.JSONArray().apply {
                    for (id in ids) put(id)
                })
            }
            loadPack(ctx).pages[page]?.let { root.put("currentPageSpec", it.toJson()) }
        } catch (_: Throwable) {}
        root.put("packSchema", JSONObject().apply {
            put("formatVersion", 1)
            put("overrides", "map controlId -> 增量补丁 {removed,hidden,actionId,zIndex,visual,hit,clickSound}；空/未写字段跟随默认基线；兼容旧整份快照")
            put("visual", "normalImage/pressedImage/selectedImage/disabledImage/fit/alpha/scaleX/scaleY/rotationDeg/offsetX/offsetY/tintColor/fillColor/visible/effectJson/textStyle/shapeStyle/backgroundOnly/spriteSheet/lottie")
            put("hit", "本地坐标(控件左上为原点) kind RECT|OVAL|POLYGON|NONE, x,y,width,height,rotationDeg,points[,enabled]；width/height=0沿用控件尺寸")
            put("clickSound", "单控件专属点击音效路径；空=跟随 actionId/页面/全局默认")
            val cardPages = com.sideroca.shinian.core.ui.UiCardSpecs.allDefaultSpecs()
                .map { it.pageId }.distinct().joinToString("/")
            put("pages", "map pageId -> UiPageSpec {pageId,title,version,root,meta,enterMotion,transition}; 支持 look/lab/custom_home/theme_mix/$cardPages")
            put("theme", "UiThemeSpec {paletteId,colors,shapes,effects,fontFamily,noteFontSizeSp,bodyStrokePct,audioBar}")
            put("wallpapers", "map home|settings|panel -> {path,fit,crop,focalX,focalY}")
            put("audio", "map click|click.tap|click.cursor|click.page.<page>|click.action.<id>|click.control.<id>|delete|ambient -> 音频路径")
            put("batch", "数组 {id,targets,exclude,image,fit,tintColor,fillColor,alpha,backgroundOnly}")
        })
        return root.toString(2)
    }

    fun exportPackJson(ctx: Context): String = UiPackStore.exportPackJson(store(ctx))

    /** B 路线的纯 JSON 入口：导入后由调用页调用 applyPage 刷新；返回 false 不覆盖旧包。 */
    fun importPackJson(ctx: Context, raw: String): Boolean =
        UiPackStore.importPackJson(store(ctx), raw)

    fun applyPack(ctx: Context, pack: UiPack) {
        UiPackStore.applyPack(store(ctx), pack)
    }

    fun clearOverrides(ctx: Context) {
        UiPackStore.clearOverrides(store(ctx))
    }

    /** 一键恢复软件初始界面：先备份当前 pack（可撤销），再清空所有用户覆盖。 */
    fun resetToDefault(ctx: Context) {
        UiPackStore.resetToDefault(store(ctx))
    }

    fun hasOverrides(ctx: Context): Boolean = UiPackStore.hasOverrides(store(ctx))

    /** 页面优先使用 UiPack.pages[page] 的自定义层级树；没有就用内置默认。 */
    fun loadPageSpec(ctx: Context, page: String, default: com.sideroca.shinian.core.ui.UiPageSpec): com.sideroca.shinian.core.ui.UiPageSpec {
        val loaded = UiPackStore.loadPageSpec(store(ctx), page, default)
        // 旧 UiPack.pages.look 里若仍写 NativeSlot 黑盒，加载时原地替换成新 PageSpec 节点（其余保留）
        return if (page == LOOK_PAGE) SettingsPageSpec.migrateLegacy(loaded) else loaded
    }

    fun savePageSpec(ctx: Context, spec: com.sideroca.shinian.core.ui.UiPageSpec) {
        UiPackStore.savePageSpec(store(ctx), spec)
    }

    fun resetPageSpec(ctx: Context, page: String) {
        UiPackStore.resetPageSpec(store(ctx), page)
    }

    /** 只恢复某一个页面的 UI 覆盖，不动其他页面；先备份上一份 pack。 */
    fun resetPage(ctx: Context, page: String) {
        try {
            val ids = descriptors(ctx, page).map { it.controlId }
            val prefixes = when (page) {
                HOME_PAGE -> listOf("home.")
                NOTE_PAGE -> listOf("note.", "editor.tool.")
                LOOK_PAGE -> listOf("look.")
                CANVAS_PAGE -> listOf("canvas.", "scene.")
                DIALOG_PAGE -> listOf("dialog.")
                else -> listOf("$page.")
            }
            UiPackStore.resetPage(store(ctx), page, ids, prefixes)
        } catch (_: Throwable) {
        }
    }

    fun resetAll(ctx: Context) {
        resetToDefault(ctx)
    }

    fun registry(ctx: Context, page: String): UiControlRegistry {
        val pack = loadPack(ctx)
        return UiControlRegistryBuilder.build(descriptors(ctx, page), pack.overrides, pack.batch, page)
    }

    /** 自动发现页面里还没手工登记的「可点击文本/图标按钮」，给稳定自动 id 并登记。
     *  只收 TextView/ImageView 类型的 clickable 控件，避免把整块容器/编辑器画布当按钮。 */
    fun autoDiscover(ctx: Context, page: String, root: android.view.View) {
        UiControlAutoDiscovery.discover(ctx, page, root) { descriptor -> discoverControl(ctx, page, descriptor) }
    }

    fun recordBounds(ctx: Context, page: String, controlId: String, x: Int, y: Int, w: Int, h: Int) {
        UiControlBoundsStore.record(ctx, page, controlId, x, y, w, h)
    }

    fun boundsRect(ctx: Context, page: String, controlId: String): IntArray? =
        UiControlBoundsStore.boundsRect(ctx, page, controlId)

    fun bounds(ctx: Context, page: String, controlId: String): IntArray? =
        UiControlBoundsStore.bounds(ctx, page, controlId)

    fun pageSize(ctx: Context, page: String): IntArray? =
        UiControlBoundsStore.pageSize(ctx, page)

    private fun recordBoundsTree(ctx: Context, page: String, root: android.view.View) {
        UiControlBoundsStore.recordTree(ctx, page, root)
    }

    fun previewFile(ctx: Context, page: String): File = UiControlPreviewStore.previewFile(ctx, page)

    /** 保存当前页面截图给 UI 编辑器当实时预览底图（页面 onPause 时调用）。 */
    fun capturePreview(ctx: Context, page: String, root: android.view.View) {
        UiControlPreviewStore.capture(ctx, page, root)
    }

    fun applyPage(ctx: Context, root: android.view.View, page: String) {
        autoDiscover(ctx, page, root)
        recordBoundsTree(ctx, page, root)
        UiControlApplier.apply(root, registry(ctx, page), ctx.filesDir)
    }
}
