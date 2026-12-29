package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec

/**
 * 首页默认 PageSpec（可被 UiPack.pages["home"] 覆盖）。
 *
 * 当前安全切片（同一份 PageSpec 树里按 nodeId 取子树渲染到各自宿主容器）：
 * - home.chrome.bottom：底部 search/fab chrome（mainContent 外，原 bottomBar）；
 * - home.chrome.pagebar：页面标签栏内容（原 HorizontalScrollView/pageBar 内的 pageRow）；
 * - home.chrome.topbar：顶栏外壳（原 mainContent 第 0 行：tvScopeBack/tvTitle/tvInfo/markView/btnTidy/btnAppear 整体）；
 * - home.chrome.search：搜索层外壳（原顶层 searchLayer：搜索框/结果滚动/清除手势/IME insets 整体）；
 * - home.chrome.canvas：画布动态主体（原 mainContent 内的 CanvasView/rowsBox 整块 NativeSlot，卡片/拖拽/视频/缩放/滚动原样）。
 * 动态 CanvasView/卡片内部不拆；MainActivity 原生宿主保留监听/手势/insets；
 * 各切片用 NativeSlot 把原 btnSearchBar / fabAdd / pageRow View 原样嵌回，
 * 点击监听、Touch、UiControlTags（home.search / home.new_folder / home.surface.pagebar）
 * 和 UiHitOverlay 命中都不变。
 *
 * 兼容 B125 旧覆盖：若 pages["home"] 根节点本身就是 home.chrome.bottom（旧的单切片 Row），
 * 底部切片直接使用整棵树；页面标签栏切片回退默认 pageBar 节点。
 */
object HomePageSpec {
    const val PAGE_ID = "home"

    const val SLICE_BOTTOM = "home.chrome.bottom"
    const val SLICE_PAGEBAR = "home.chrome.pagebar"
    const val SLICE_TOPBAR = "home.chrome.topbar"
    const val SLICE_SEARCH = "home.chrome.search"
    const val SLICE_CANVAS = "home.chrome.canvas"

    const val SLOT_SEARCH = "home.chrome.search"
    const val SLOT_FAB = "home.chrome.fab"
    const val SLOT_PAGEBAR_ROW = "home.pagebar.row"
    const val SLOT_TOPBAR_VIEW = "home.chrome.topbar.view"
    const val SLOT_SEARCH_LAYER = "home.search.layer"
    const val SLOT_CANVAS_VIEW = "home.canvas.view"

    fun default(): UiPageSpec = UiPageSpec(
        pageId = PAGE_ID,
        title = "首页",
        version = 1,
        meta = mapOf(
            "scope" to "chromeSlices",
            "hostChrome" to "$SLICE_BOTTOM,$SLICE_PAGEBAR,$SLICE_TOPBAR,$SLICE_SEARCH,$SLICE_CANVAS"
        ),
        root = UiNode.Column(
            id = "home.root",
            spacingDp = 0f,
            paddingDp = 0f,
            children = listOf(topBarNode(), canvasNode(), bottomChromeNode(), pageBarNode(), searchNode())
        )
    )

    fun bottomChromeNode(): UiNode = UiNode.Row(
        id = SLICE_BOTTOM,
        spacingDp = 10f,
        children = listOf(
            // Row 默认给非 Styled 子项 width=0/weight=1；拆掉 search 时与原来一样让位
            UiNode.NativeSlot(
                id = "home.chrome.search_slot",
                slotId = SLOT_SEARCH,
                kind = "control"
            ),
            UiNode.Styled(
                id = "home.chrome.fab_wrap",
                widthDp = 45f,
                heightDp = 45f,
                children = listOf(
                    UiNode.NativeSlot(
                        id = "home.chrome.fab_slot",
                        slotId = SLOT_FAB,
                        kind = "control"
                    )
                )
            )
        )
    )

    fun pageBarNode(): UiNode = UiNode.NativeSlot(
        id = SLICE_PAGEBAR,
        slotId = SLOT_PAGEBAR_ROW,
        kind = "control"
    )

    /** 顶栏 Row 外壳：NativeSlot 返回原 mainContent 第 0 行 LinearLayout（内部 tvTitle/按钮等完全原样）。 */
    fun topBarNode(): UiNode = UiNode.Row(
        id = SLICE_TOPBAR,
        spacingDp = 0f,
        children = listOf(
            UiNode.NativeSlot(
                id = "home.chrome.topbar_slot",
                slotId = SLOT_TOPBAR_VIEW,
                kind = "control"
            )
        )
    )

    /** 画布动态主体：整块 CanvasView 作为 NativeSlot（不拆卡片内部，保留原 parent/LP/监听）。 */
    fun canvasNode(): UiNode = UiNode.NativeSlot(
        id = SLICE_CANVAS,
        slotId = SLOT_CANVAS_VIEW,
        kind = "canvas"
    )

    /** 搜索层整体作为 NativeSlot（保留原 searchScroll/searchResults 与底部输入行）。 */
    fun searchNode(): UiNode = UiNode.NativeSlot(
        id = SLICE_SEARCH,
        slotId = SLOT_SEARCH_LAYER,
        kind = "overlay"
    )

    /** 从（可能被 UiPack 覆盖的）首页 PageSpec 里取切片子树；找不到时回退默认节点/旧单切片根。 */
    fun slice(spec: UiPageSpec, sliceId: String, fallback: UiNode): UiNode {
        findNode(spec.root, sliceId)?.let { return it }
        if (sliceId == SLICE_BOTTOM && nodeId(spec.root) == SLICE_BOTTOM) return spec.root
        return fallback
    }

    private fun findNode(n: UiNode, id: String): UiNode? {
        if (nodeId(n) == id) return n
        val kids: List<UiNode> = when (n) {
            is UiNode.Column -> n.children
            is UiNode.Row -> n.children
            is UiNode.Grid -> n.children
            is UiNode.Card -> n.children
            is UiNode.Section -> n.children
            is UiNode.Stack -> n.children
            is UiNode.Free -> n.children
            is UiNode.Styled -> n.children
            is UiNode.Condition -> n.children
            is UiNode.Repeat -> n.children
            is UiNode.Tabs -> n.tabs.flatMap { it.children }
            else -> emptyList()
        }
        for (k in kids) findNode(k, id)?.let { return it }
        return null
    }

    private fun nodeId(n: UiNode): String = when (n) {
        is UiNode.Column -> n.id
        is UiNode.Row -> n.id
        is UiNode.Grid -> n.id
        is UiNode.Card -> n.id
        is UiNode.Section -> n.id
        is UiNode.Tabs -> n.id
        is UiNode.Text -> n.id
        is UiNode.Slider -> n.id
        is UiNode.Switch -> n.id
        is UiNode.SearchField -> n.id
        is UiNode.InputField -> n.id
        is UiNode.ChoiceList -> n.id
        is UiNode.Condition -> n.id
        is UiNode.Stack -> n.id
        is UiNode.Styled -> n.id
        is UiNode.Free -> n.id
        is UiNode.ActionRef -> n.id
        is UiNode.ControlRef -> n.id
        is UiNode.NativeSlot -> n.id
        is UiNode.Repeat -> n.id
        is UiNode.Divider -> n.id
        is UiNode.Unknown -> n.id
        else -> ""
    }
}
