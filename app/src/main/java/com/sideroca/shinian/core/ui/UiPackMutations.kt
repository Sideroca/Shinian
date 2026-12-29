package com.sideroca.shinian.core.ui

/**
 * UiPack 的纯数据变更规则（不依赖 Android / 磁盘）：
 * Android 宿主只负责备份与落盘，其它渲染后端（3D / 桌面）也能复用同一套合并/恢复语义。
 */
object UiPackMutations {
    /** 只清掉某一页的控件覆盖与页面树，其它页原样保留。 */
    fun withoutPage(
        pack: UiPack,
        page: String,
        controlIds: Collection<String>,
        prefixes: List<String>
    ): UiPack {
        val ids = controlIds.toSet() + "__page__"
        val keep = pack.overrides.filterKeys { id ->
            id !in ids && prefixes.none { id.startsWith(it) }
        }
        return pack.copy(overrides = keep, pages = pack.pages - page)
    }

    /**
     * A 模板合并：只替换"填了图"的控件外观，保留该控件原有的 hit/action/zIndex 等字段，
     * base 的其它控件、页面树、批量涂装、主题、壁纸、音频全部保留。
     */
    fun withTemplateVisuals(
        base: UiPack,
        visuals: Map<String, UiVisualSpec>,
        fallbackName: String = ""
    ): UiPack {
        if (visuals.isEmpty()) return base
        val out = LinkedHashMap(base.overrides)
        for ((id, visual) in visuals) {
            val old = out[id] ?: UiControlOverride(controlId = id)
            out[id] = old.copy(removed = false, hidden = false, visual = visual)
        }
        return base.copy(name = base.name.ifBlank { fallbackName }, overrides = out)
    }
}
