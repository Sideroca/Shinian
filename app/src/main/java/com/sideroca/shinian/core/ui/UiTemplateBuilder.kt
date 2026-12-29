package com.sideroca.shinian.core.ui

/**
 * 路线 A 模板图的纯几何生成器：只决定“每个控件在模板图的哪个格子里、带什么短码”，
 * 不依赖 Android 位图。真正画模板图/切片由 Android 层按这份 UiTemplateSheet 执行。
 *
 * 格子只是打包容器，不是按钮最终形状；导入后图片按原样保留（fit 模式由 visual 决定）。
 */
object UiTemplateBuilder {
    fun build(
        page: String,
        descriptors: List<UiControlDescriptor>,
        columns: Int = 4,
        cellWidth: Int = 256,
        cellHeight: Int = 192,
        gap: Int = 16,
        margin: Int = 24,
        headerHeight: Int = 64
    ): UiTemplateSheet {
        val cols = columns.coerceAtLeast(1)
        val list = descriptors.filter { it.page.isBlank() || it.page == page }
        val rows = if (list.isEmpty()) 0 else (list.size + cols - 1) / cols
        val width = margin * 2 + cols * cellWidth + (cols - 1) * gap
        val height = headerHeight + margin * 2 + rows * cellHeight + (rows - 1).coerceAtLeast(0) * gap
        val slots = ArrayList<UiTemplateSlot>()
        list.forEachIndexed { i, d ->
            val col = i % cols
            val row = i / cols
            val x = margin + col * (cellWidth + gap)
            val y = headerHeight + margin + row * (cellHeight + gap)
            val code = d.shortCode.ifBlank { "A%02d".format(i + 1) }
            val hash = "${code}|${d.controlId}|${cellWidth}x${cellHeight}"
            slots.add(UiTemplateSlot(
                code = code,
                controlId = d.controlId,
                page = d.page.ifBlank { page },
                x = x,
                y = y,
                width = cellWidth,
                height = cellHeight,
                state = "normal",
                placeholderHash = hash,
                // 上方 32px 留编号/名称条，内容区避开它；导入只取内容区
                contentX = x + 8,
                contentY = y + 36,
                contentWidth = (cellWidth - 16).coerceAtLeast(1),
                contentHeight = (cellHeight - 44).coerceAtLeast(1)
            ))
        }
        return UiTemplateSheet(
            templateId = "${page}_${list.size}_v1",
            version = 1,
            page = page,
            width = width,
            height = height,
            slots = slots
        )
    }

    fun slotByCode(sheet: UiTemplateSheet, code: String): UiTemplateSlot? =
        sheet.slots.firstOrNull { it.code == code }
}
