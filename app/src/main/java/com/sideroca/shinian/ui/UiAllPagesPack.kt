package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.core.ui.UiCardSpecs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 路线 C：全页面 AI 数据包（一键导出所有页面，不需要逐页导出）。
 *
 * 一个 zip 里包含：
 * - manifest.json：当前整套 UiPack（全部 overrides/pages/theme/wallpapers/audio/batch）与素材引用；
 * - catalog_all.json：所有页面的控件目录、默认/当前 PageSpec、动作 id，顶层只放一份 packSchema；
 * - guide.md：全页面速查说明 + 每页控件清单；
 * - palettes.json：64 套基础配色；
 * - images/ walls/ audio/ anim/ assets/：manifest 引用的本地素材。
 *
 * 该 zip 的 manifest 本身是标准 UiPack，可继续用 B/C 的 pack 导入（整包预览）。
 */
object UiAllPagesPack {
    const val ZIP_NAME = "ui_all_pages_ai_pack.zip"

    /** 收集所有应进全页面包的页面 key：主页面 + 卡片 PageSpec + 当前 pack 页面 + 运行时登记页面。 */
    fun pages(ctx: Context): List<String> {
        val out = LinkedHashSet<String>()
        out.addAll(
            listOf(
                UiControlRuntime.HOME_PAGE,
                UiControlRuntime.NOTE_PAGE,
                UiControlRuntime.LOOK_PAGE,
                UiControlRuntime.CANVAS_PAGE,
                UiControlRuntime.DIALOG_PAGE,
                "lab",
                "custom_home",
                "theme_mix"
            )
        )
        try {
            UiCardSpecs.allDefaultSpecs().forEach { if (it.pageId.isNotBlank()) out.add(it.pageId) }
        } catch (_: Throwable) {
        }
        try {
            UiControlRuntime.loadPack(ctx).pages.keys.forEach { if (it.isNotBlank()) out.add(it) }
        } catch (_: Throwable) {
        }
        try {
            UiControlCatalogStore.catalogPages(ctx).forEach { if (it.isNotBlank()) out.add(it) }
        } catch (_: Throwable) {
        }
        return out.toList()
    }

    fun catalogAllJson(ctx: Context, pages: List<String> = pages(ctx)): String {
        val root = JSONObject()
        root.put("formatVersion", 1)
        root.put("scope", "all-pages")
        root.put("pageIds", JSONArray().apply { for (p in pages) put(p) })
        val pageObjs = JSONObject()
        var schema: JSONObject? = null
        for (p in pages) {
            try {
                val obj = JSONObject(UiControlRuntime.catalogJson(ctx, p))
                if (schema == null) schema = obj.optJSONObject("packSchema")
                // 每页都重复一份 packSchema 会膨胀几倍；提升到顶层只留一份。
                obj.remove("packSchema")
                pageObjs.put(p, obj)
            } catch (_: Throwable) {
            }
        }
        root.put("pages", pageObjs)
        schema?.let { root.put("packSchema", it) }
        return root.toString(2)
    }

    fun guideText(ctx: Context, pages: List<String> = pages(ctx)): String {
        val sb = StringBuilder()
        sb.appendLine("拾念 · 全页面 AI 数据包说明")
        sb.appendLine("包含页面（${pages.size}）：${pages.joinToString(", ")}")
        sb.appendLine()
        sb.appendLine("一、这个包里有什么")
        sb.appendLine("1) catalog_all.json：所有页面的控件目录（controlId / 中文名 / 短码 / 类型 / actionId / 可拆）、默认 PageSpec、当前 PageSpec、动作 id；顶层有一份 packSchema。")
        sb.appendLine("2) guide.md：本说明 + 每页控件清单。")
        sb.appendLine("3) palettes.json：64 套基础配色（theme.paletteId 可用其中的 id）。")
        sb.appendLine("4) manifest.json：当前整套 UiPack 数据（overrides / pages / theme / wallpapers / audio / batch）与素材；等价于 B 路线的 pack.json。")
        sb.appendLine("5) images/、wallpapers/、audio/、anim/、assets/：manifest 引用的图片/音频等素材。")
        sb.appendLine()
        sb.appendLine("二、怎么给 AI / 怎么导回")
        sb.appendLine("- 把整个 zip 或解压后的 catalog_all.json + guide.md + palettes.json + manifest.json 给 AI。")
        sb.appendLine("- 让 AI 输出修改后的 pack.json（overrides 按 controlId 写外观/命中/布局；pages 按 pageId 重排页面；theme 写配色等）；字段以 catalog_all.json 的 packSchema 和原 UiPackGuide 为准。")
        sb.appendLine("- 导回：在 B 路线或 C 路线选择 AI 返回的 pack.json / pack.zip；导入预览会显示全部页面的控件/结构变化，应用前自动备份，可撤销上一步。")
        sb.appendLine("- 只想手改一个页面时仍可用下方“导出当前页控件目录 JSON”；主路径是上面的全页面一键导出。")
        sb.appendLine()
        sb.appendLine("三、所有页面的控件清单（controlId · 短码 · 名称 · 类型）")
        for (p in pages) {
            sb.appendLine()
            sb.appendLine("## 页面：$p")
            try {
                val list = UiControlRuntime.descriptors(ctx, p)
                if (list.isEmpty()) {
                    sb.appendLine("（该页当前没有登记的可调控件）")
                } else {
                    for (d in list) {
                        sb.appendLine("${d.controlId}  ${d.shortCode}  ${d.displayName}  ${d.kind}")
                    }
                }
            } catch (t: Throwable) {
                sb.appendLine("（读取控件失败：${t.message}）")
            }
        }
        return sb.toString()
    }

    fun palettesJson(ctx: Context): String = try {
        ctx.assets.open("palettes.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: Throwable) {
        "{}\n"
    }

    fun export(ctx: Context): File? {
        return try {
            val pages = pages(ctx)
            val fullPack = UiThemePackBridge.withCurrentTheme(ctx, UiControlRuntime.loadPack(ctx))
            val extras = LinkedHashMap<String, String>()
            extras["catalog_all.json"] = catalogAllJson(ctx, pages)
            extras["guide.md"] = guideText(ctx, pages)
            extras["palettes.json"] = palettesJson(ctx)
            UiPackZip.exportPack(
                ctx = ctx,
                pack = fullPack,
                name = ZIP_NAME,
                extras = extras,
                manifestMeta = mapOf("scope" to "all-pages")
            )
        } catch (_: Throwable) {
            null
        }
    }
}
