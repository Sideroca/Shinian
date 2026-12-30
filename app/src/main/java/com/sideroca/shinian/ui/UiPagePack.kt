package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.core.ui.UiPagePackMergeResult
import com.sideroca.shinian.core.ui.UiPagePackRules
import com.sideroca.shinian.core.ui.UiPack
import org.json.JSONObject
import java.io.File

/**
 * 路线 C：单个页面的 AI 数据包。
 * 导出为一个 zip（只含当前页面）：catalog.json + guide.md + manifest.json（当前页数据与素材）。
 * 导入只影响当前页面；默认按页合并，可选择整页替换（只替换当前页，其它页不动）。
 */
object UiPagePack {
    fun zipName(page: String): String = "ui_page_${page}.zip"

    private fun controlIds(ctx: Context, page: String): List<String> =
        UiControlRuntime.descriptors(ctx, page).map { it.controlId }

    private fun actionIds(ctx: Context, page: String): List<String> =
        UiControlRuntime.descriptors(ctx, page).mapNotNull { it.actionId.takeIf { id -> id.isNotBlank() } }

    fun export(ctx: Context, page: String): File? {
        return try {
            val full = UiThemePackBridge.withCurrentTheme(ctx, UiControlRuntime.loadPack(ctx))
            val scoped = UiPagePackRules.filterPack(
                full, page, controlIds(ctx, page), actionIds(ctx, page)
            )
            val extras = LinkedHashMap<String, String>()
            extras["catalog.json"] = UiControlRuntime.catalogJson(ctx, page)
            extras["guide.md"] = UiPackGuide.text(ctx, page)
            UiPackZip.exportPack(
                ctx = ctx,
                pack = scoped,
                name = zipName(page),
                extras = extras,
                manifestMeta = mapOf("page" to page, "scope" to "single-page")
            )
        } catch (_: Throwable) {
            null
        }
    }

    /** 从 JSON 字符串读取单页包（供 AI 直接返回 pack.json 的情况）。 */
    fun parseJson(raw: String): UiPack? = try {
        UiPack.fromJson(JSONObject(raw))
    } catch (_: Throwable) {
        null
    }

    fun declaredPageJson(raw: String): String = try {
        JSONObject(raw).optString("page", "")
    } catch (_: Throwable) {
        ""
    }

    fun merge(
        ctx: Context,
        old: UiPack,
        incoming: UiPack,
        page: String,
        replacePage: Boolean
    ): UiPagePackMergeResult = UiPagePackRules.mergePage(
        old = old,
        incoming = incoming,
        page = page,
        controlIds = controlIds(ctx, page),
        actionIds = actionIds(ctx, page),
        replacePage = replacePage
    )

    fun pageLabel(page: String): String = when (page) {
        UiControlRuntime.HOME_PAGE -> "首页"
        UiControlRuntime.NOTE_PAGE -> "笔记"
        UiControlRuntime.LOOK_PAGE -> "外观页"
        UiControlRuntime.DIALOG_PAGE -> "弹窗"
        UiControlRuntime.CANVAS_PAGE -> "画布"
        else -> page
    }
}
