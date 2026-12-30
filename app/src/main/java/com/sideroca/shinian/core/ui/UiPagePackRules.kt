package com.sideroca.shinian.core.ui

/**
 * 路线 C（单页面 AI 数据包）的纯 JVM 范围与合并规则。
 *
 * C 不是“一键导出全 App”，而是只导出当前选中的单个页面：
 * - overrides：只含该页控件的覆盖；
 * - pages：只含该页页面结构（含 dialog.* 这类子页面）；
 * - wallpapers：只含该页对应的壁纸槽；
 * - audio：只含该页相关的点击音；
 * - batch：只含能匹配到该页控件的规则；
 * - 全局 theme / baseThemeId / 其它页面数据不进入单页包。
 *
 * 导入默认按页合并（补丁），不会覆盖其它页面；只有显式“整页替换”时才清除该页
 * 包内未出现的旧覆盖/旧页面结构，其它页面始终不变。
 */
data class UiPagePackStats(
    val added: Int,
    val changed: Int,
    val removed: Int,
    val pagesChanged: Int,
    val skippedOutOfPage: Int = 0
)

data class UiPagePackMergeResult(
    val pack: UiPack,
    val stats: UiPagePackStats
)

object UiPagePackRules {
    fun prefixesFor(page: String): List<String> = when (page) {
        "home" -> listOf("home.")
        "note" -> listOf("note.", "editor.tool.")
        "look" -> listOf("look.")
        "dialog" -> listOf("dialog.")
        "canvas" -> listOf("canvas.", "scene.")
        else -> listOf("$page.")
    }

    fun belongsToPage(page: String, controlId: String, knownControlIds: Set<String>): Boolean {
        if (controlId in knownControlIds) return true
        return prefixesFor(page).any { controlId.startsWith(it) }
    }

    fun specBelongsToPage(page: String, pageId: String): Boolean =
        pageId == page || pageId.startsWith("$page.")

    private fun audioKeyBelongsToPage(
        page: String,
        key: String,
        knownControlIds: Set<String>,
        knownActionIds: Set<String>
    ): Boolean {
        if (key == "click.page.$page") return true
        if (key.startsWith("click.control.")) {
            val id = key.removePrefix("click.control.")
            return belongsToPage(page, id, knownControlIds)
        }
        if (key.startsWith("click.action.")) {
            return key.removePrefix("click.action.") in knownActionIds
        }
        return false
    }

    /** 单页对应的壁纸槽：首页壁纸、设置页壁纸、底部面板壁纸。 */
    fun wallpaperKeysForPage(page: String): Set<String> = when (page) {
        "home" -> setOf("home")
        "look" -> setOf("settings")
        "note" -> setOf("panel")
        else -> emptySet()
    }

    /** 从完整 UiPack 中截出单页数据包（导出用）。 */
    fun filterPack(
        pack: UiPack,
        page: String,
        controlIds: Collection<String>,
        actionIds: Collection<String> = emptyList()
    ): UiPack {
        val knownControls = controlIds.toSet()
        val knownActions = actionIds.toSet()
        val overrides = LinkedHashMap<String, UiControlOverride>()
        for ((id, ov) in pack.overrides) {
            if (belongsToPage(page, id, knownControls)) overrides[id] = ov
        }
        val pages = LinkedHashMap<String, UiPageSpec>()
        for ((id, spec) in pack.pages) {
            if (specBelongsToPage(page, id)) pages[id] = spec
        }
        val wallpaperKeys = wallpaperKeysForPage(page)
        val wallpapers = LinkedHashMap<String, UiWallpaperSpec>()
        for ((key, spec) in pack.wallpapers) {
            if (key in wallpaperKeys) wallpapers[key] = spec
        }
        val batch = pack.batch.filter { rule ->
            controlIds.any { cid -> rule.matches(cid, page) } || rule.matches("", page)
        }
        val audio = LinkedHashMap<String, String>()
        for ((key, path) in pack.audio) {
            if (audioKeyBelongsToPage(page, key, knownControls, knownActions)) audio[key] = path
        }
        return UiPack(
            formatVersion = pack.formatVersion,
            name = pack.name,
            overrides = overrides,
            pages = pages,
            wallpapers = wallpapers,
            batch = batch,
            audio = audio
        )
    }

    /**
     * 把单页包合并回现有 UiPack。
     * - replacePage=false：只补/改包内出现的项，本页其它旧覆盖保留；
     * - replacePage=true：本页旧的覆盖/页面结构/壁纸/页面级音频被包内内容替换，
     *   包内没写的本页项会被清除；其它页面不受影响。
     */
    fun mergePage(
        old: UiPack,
        incoming: UiPack,
        page: String,
        controlIds: Collection<String>,
        actionIds: Collection<String> = emptyList(),
        replacePage: Boolean = false
    ): UiPagePackMergeResult {
        val knownControls = controlIds.toSet()
        val knownActions = actionIds.toSet()
        val incomingOverrides = LinkedHashMap<String, UiControlOverride>()
        var skipped = 0
        for ((id, ov) in incoming.overrides) {
            if (belongsToPage(page, id, knownControls)) incomingOverrides[id] = ov else skipped++
        }
        val incomingPages = LinkedHashMap<String, UiPageSpec>()
        for ((id, spec) in incoming.pages) {
            if (specBelongsToPage(page, id)) incomingPages[id] = spec
        }
        val wallpaperKeys = wallpaperKeysForPage(page)
        val incomingWallpapers = LinkedHashMap<String, UiWallpaperSpec>()
        for ((key, spec) in incoming.wallpapers) {
            if (key in wallpaperKeys) incomingWallpapers[key] = spec
        }
        val incomingAudio = LinkedHashMap<String, String>()
        for ((key, path) in incoming.audio) {
            if (audioKeyBelongsToPage(page, key, knownControls, knownActions)) incomingAudio[key] = path
        }
        val incomingBatch = incoming.batch.filter { rule ->
            controlIds.any { cid -> rule.matches(cid, page) } || rule.matches("", page)
        }

        val oldPageOverrides = old.overrides.filterKeys { belongsToPage(page, it, knownControls) }
        val oldPagePages = old.pages.filterKeys { specBelongsToPage(page, it) }
        val oldPageWallpapers = old.wallpapers.filterKeys { it in wallpaperKeys }
        val oldPageAudio = old.audio.filterKeys { audioKeyBelongsToPage(page, it, knownControls, knownActions) }

        val nextOverrides = LinkedHashMap(old.overrides)
        if (replacePage) nextOverrides.keys.removeAll(oldPageOverrides.keys)
        for ((id, ov) in incomingOverrides) nextOverrides[id] = ov

        val nextPages = LinkedHashMap(old.pages)
        if (replacePage) nextPages.keys.removeAll(oldPagePages.keys)
        for ((id, spec) in incomingPages) nextPages[id] = spec

        val nextWallpapers = LinkedHashMap(old.wallpapers)
        if (replacePage) nextWallpapers.keys.removeAll(oldPageWallpapers.keys)
        for ((key, spec) in incomingWallpapers) nextWallpapers[key] = spec

        val nextAudio = LinkedHashMap(old.audio)
        if (replacePage) nextAudio.keys.removeAll(oldPageAudio.keys)
        for ((key, path) in incomingAudio) nextAudio[key] = path

        // batch 按 id 合并：同 id 覆盖，新 id 追加；没有 id 的规则直接追加。
        val nextBatch = old.batch.toMutableList()
        for (rule in incomingBatch) {
            if (rule.id.isNotBlank()) {
                val at = nextBatch.indexOfFirst { it.id == rule.id }
                if (at >= 0) {
                    nextBatch[at] = rule
                    continue
                }
            }
            nextBatch.add(rule)
        }

        val added = incomingOverrides.keys.count { it !in oldPageOverrides }
        val changed = incomingOverrides.keys.count { id ->
            val before = oldPageOverrides[id] ?: return@count false
            before.toJson().toString() != incomingOverrides[id]?.toJson().toString()
        }
        val removed = if (replacePage) oldPageOverrides.keys.count { it !in incomingOverrides } else 0
        val pagesChanged = (oldPagePages.keys + incomingPages.keys).distinct().count { id ->
            val before = oldPagePages[id]
            val after = if (replacePage) incomingPages[id] else (incomingPages[id] ?: before)
            before?.toJson()?.toString() != after?.toJson()?.toString()
        }

        val merged = old.copy(
            overrides = nextOverrides,
            pages = nextPages,
            wallpapers = nextWallpapers,
            audio = nextAudio,
            batch = nextBatch
        )
        return UiPagePackMergeResult(
            pack = merged,
            stats = UiPagePackStats(
                added = added,
                changed = changed,
                removed = removed,
                pagesChanged = pagesChanged,
                skippedOutOfPage = skipped
            )
        )
    }
}
