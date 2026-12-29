package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec

/**
 * 首页默认 PageSpec（可被 UiPack.pages["home"] 覆盖）。
 *
 * 当前安全切片：首页底部 search/fab chrome。
 * 动态 CanvasView/卡片/搜索层/视频/拖拽/insets 仍由 MainActivity 原生宿主保留；
 * 这里用 Styled(weight/width/height) + NativeSlot 把原 btnSearchBar / fabAdd 两个 View
 * 原样嵌回 PageSpec 布局，点击监听、Touch 按压、UiControlTags（home.search / home.new_folder）
 * 和 UiHitOverlay 命中都不变。
 */
object HomePageSpec {
    const val PAGE_ID = "home"

    const val SLOT_SEARCH = "home.chrome.search"
    const val SLOT_FAB = "home.chrome.fab"

    fun default(): UiPageSpec = UiPageSpec(
        pageId = PAGE_ID,
        title = "首页",
        version = 1,
        meta = mapOf(
            "scope" to "bottomChrome",
            "hostChrome" to "home.chrome.bottom"
        ),
        root = UiNode.Row(
            id = "home.chrome.bottom",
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
    )
}
