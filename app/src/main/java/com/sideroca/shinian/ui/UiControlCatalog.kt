package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiControlDescriptor
import com.sideroca.shinian.core.ui.UiHitKind
import com.sideroca.shinian.core.ui.UiHitRegion

/** 拾念 app 层的静态控件目录（页面专属数据，不放进通用引擎 core）；UiControlRuntime 委托这里。 */
object UiControlCatalog {
    private const val HOME_PAGE = "home"
    private const val NOTE_PAGE = "note"

    fun homeDescriptors(): List<UiControlDescriptor> = listOf(
        home("home.search", "搜索", "A01", "home.search"),
        home("home.appearance", "外观", "A02", "home.appearance"),
        home("home.tidy", "整理", "A03", "home.tidy"),
        home("home.new_folder", "新建文件夹", "A04", "home.newFolder"),
        home("home.new_search_folder", "搜索页新建", "A05", "home.newFolder"),
        surface("home.surface.base", "首页底色/壁纸底", "S01"),
        surface("home.surface.page", "页面底盘", "S02"),
        surface("home.card.surface", "笔记卡片底/壁纸", "S03"),
        surface("home.folder.surface", "文件夹按钮底/形状", "S04"),
        surface("home.surface.search", "首页搜索层底色/壁纸", "S05"),
        surface("home.surface.pagebar", "首页页面标签栏底", "S06")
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
        out.add(
            UiControlDescriptor(
                controlId = "note.surface.panel", displayName = "底部操作面板底", shortCode = "N06",
                page = NOTE_PAGE, actionId = "",
                kind = com.sideroca.shinian.core.ui.UiControlKind.SURFACE,
                defaultHit = UiHitRegion(UiHitKind.NONE)
            )
        )
        out.add(
            UiControlDescriptor(
                controlId = "note.surface.topbar", displayName = "笔记顶栏底", shortCode = "N07",
                page = NOTE_PAGE, actionId = "",
                kind = com.sideroca.shinian.core.ui.UiControlKind.SURFACE,
                defaultHit = UiHitRegion(UiHitKind.NONE)
            )
        )
        out.add(
            UiControlDescriptor(
                controlId = "note.surface.selectionbar", displayName = "选区工具条底", shortCode = "N08",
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

}
