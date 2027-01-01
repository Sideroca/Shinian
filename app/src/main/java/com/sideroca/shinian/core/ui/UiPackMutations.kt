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
        return pack.copy(overrides = keep, pages = pagesWithoutPage(pack.pages, page, ids, prefixes))
    }

    /** 页面树按 pageId / controlId 前缀清理（保持旧行为：只清 pages[page]）。 */
    private fun pagesWithoutPage(
        pages: Map<String, UiPageSpec>,
        page: String,
        ids: Set<String>,
        prefixes: List<String>
    ): Map<String, UiPageSpec> = pages - page

    /**
     * 字段级覆盖合并：patch 里显式/非默认字段叠加到 base 对应控件上，未写字段继续跟随 base/默认基线。
     * base 没有该控件时直接写入 patch（仍是增量补丁形式）。
     */
    fun mergeOverrides(
        base: Map<String, UiControlOverride>,
        patch: Map<String, UiControlOverride>
    ): Map<String, UiControlOverride> {
        if (patch.isEmpty()) return base
        val out = LinkedHashMap(base)
        for ((id, p) in patch) {
            if (id.isBlank()) continue
            val b = out[id]
            out[id] = if (b == null) p else p.mergeOnto(b)
        }
        return out
    }

    private fun mergeTheme(base: UiThemeSpec?, patch: UiThemeSpec?): UiThemeSpec? {
        if (patch == null) return base
        if (base == null) return patch
        return UiThemeSpec(
            paletteId = patch.paletteId.ifBlank { base.paletteId },
            colors = base.colors + patch.colors,
            shapes = base.shapes + patch.shapes,
            effects = base.effects + patch.effects,
            fontFamily = patch.fontFamily.ifBlank { base.fontFamily },
            noteFontSizeSp = patch.noteFontSizeSp ?: base.noteFontSizeSp,
            bodyStrokePct = patch.bodyStrokePct ?: base.bodyStrokePct,
            audioBar = if (patch.audioBar.isDefault) base.audioBar else patch.audioBar
        )
    }

    /**
     * 增量合并导入（不是整包替换）：overrides 字段级合并；pages/wallpapers/audio 按键合并覆盖；
     * theme 颜色/形状/效果按键合并；batch 在 patch 非空时替换；name/baseThemeId 只有非空才覆盖。
     */
    fun mergePack(base: UiPack, patch: UiPack, mergeThemeLayer: Boolean = true): UiPack {
        if (patch.formatVersion == 1 && patch.name.isBlank() && patch.baseThemeId.isBlank() &&
            patch.overrides.isEmpty() && patch.pages.isEmpty() && patch.wallpapers.isEmpty() &&
            patch.audio.isEmpty() && patch.batch.isEmpty() && patch.theme == null
        ) return base
        return base.copy(
            name = patch.name.ifBlank { base.name },
            baseThemeId = patch.baseThemeId.ifBlank { base.baseThemeId },
            overrides = mergeOverrides(base.overrides, patch.overrides),
            pages = if (patch.pages.isEmpty()) base.pages else base.pages + patch.pages,
            wallpapers = if (patch.wallpapers.isEmpty()) base.wallpapers else base.wallpapers + patch.wallpapers,
            audio = if (patch.audio.isEmpty()) base.audio else base.audio + patch.audio,
            batch = if (patch.batch.isEmpty()) base.batch else patch.batch,
            theme = if (mergeThemeLayer) mergeTheme(base.theme, patch.theme) else (patch.theme ?: base.theme)
        )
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
