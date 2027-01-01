package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject

/**
 * UiPack 的差分补丁（可落盘/可导入/可反向回滚）：
 * - overrides / pages 以“整条替换/新增”表达变更，另有 removeOverrides / removePages 表达删除；
 * - theme 可整层替换或清除；wallpapers / audio 按键合并 + 删除集合；batch 整表替换（[] 可清空）；
 * - name / baseThemeId 仅在有变化时写入。
 * 与 [UiPackMutations.mergePack] 的“字段级增量合并导入”互补：本类用于 [UiPackDiff] 产出的精确差异与回滚。
 */
data class UiPackPatch(
    val overrides: Map<String, UiControlOverride> = emptyMap(),
    val removeOverrides: Set<String> = emptySet(),
    val pages: Map<String, UiPageSpec> = emptyMap(),
    val removePages: Set<String> = emptySet(),
    val theme: UiThemeSpec? = null,
    val removeTheme: Boolean = false,
    val wallpapers: Map<String, UiWallpaperSpec> = emptyMap(),
    val removeWallpapers: Set<String> = emptySet(),
    val audio: Map<String, String> = emptyMap(),
    val removeAudio: Set<String> = emptySet(),
    val batch: List<UiBatchRule>? = null,
    val name: String? = null,
    val baseThemeId: String? = null
) {
    fun isEmpty(): Boolean =
        overrides.isEmpty() && removeOverrides.isEmpty() && pages.isEmpty() && removePages.isEmpty() &&
            theme == null && !removeTheme && wallpapers.isEmpty() && removeWallpapers.isEmpty() &&
            audio.isEmpty() && removeAudio.isEmpty() && batch == null && name == null && baseThemeId == null

    fun applyTo(base: UiPack): UiPack {
        val ov = LinkedHashMap(base.overrides)
        for (id in removeOverrides) ov.remove(id)
        for ((id, p) in overrides) ov[id] = p
        val pg = LinkedHashMap(base.pages)
        for (id in removePages) pg.remove(id)
        for ((id, p) in pages) pg[id] = p
        val wp = LinkedHashMap(base.wallpapers)
        for (k in removeWallpapers) wp.remove(k)
        for ((k, v) in wallpapers) wp[k] = v
        val au = LinkedHashMap(base.audio)
        for (k in removeAudio) au.remove(k)
        for ((k, v) in audio) au[k] = v
        return base.copy(
            name = name ?: base.name,
            baseThemeId = baseThemeId ?: base.baseThemeId,
            overrides = ov,
            pages = pg,
            wallpapers = wp,
            audio = au,
            theme = if (removeTheme) null else (theme ?: base.theme),
            batch = batch ?: base.batch
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("patchVersion", 1)
        name?.let { put("name", it) }
        baseThemeId?.let { put("baseThemeId", it) }
        if (overrides.isNotEmpty()) put("overrides", JSONObject().apply {
            for ((id, ov) in overrides) put(id, ov.toJson())
        })
        if (removeOverrides.isNotEmpty()) put("removeOverrides", JSONArray().apply {
            for (id in removeOverrides) put(id)
        })
        if (pages.isNotEmpty()) put("pages", JSONObject().apply {
            for ((id, spec) in pages) put(id, spec.toJson())
        })
        if (removePages.isNotEmpty()) put("removePages", JSONArray().apply {
            for (id in removePages) put(id)
        })
        theme?.let { put("theme", it.toJson()) }
        if (removeTheme) put("removeTheme", true)
        if (wallpapers.isNotEmpty()) put("wallpapers", JSONObject().apply {
            for ((k, v) in wallpapers) put(k, v.toJson())
        })
        if (removeWallpapers.isNotEmpty()) put("removeWallpapers", JSONArray().apply {
            for (k in removeWallpapers) put(k)
        })
        if (audio.isNotEmpty()) put("audio", JSONObject().apply {
            for ((k, v) in audio) put(k, v)
        })
        if (removeAudio.isNotEmpty()) put("removeAudio", JSONArray().apply {
            for (k in removeAudio) put(k)
        })
        batch?.let { list ->
            put("batch", JSONArray().apply { for (b in list) put(b.toJson()) })
        }
    }

    companion object {
        fun looksLikePatch(o: JSONObject): Boolean =
            o.has("patchVersion") || o.has("removeOverrides") || o.has("removePages") ||
                o.has("removeTheme") || o.has("removeWallpapers") || o.has("removeAudio")

        fun fromJson(o: JSONObject): UiPackPatch {
            val ovs = LinkedHashMap<String, UiControlOverride>()
            o.optJSONObject("overrides")?.let { root ->
                for (key in root.keys()) {
                    val c = root.optJSONObject(key) ?: continue
                    val ov = UiControlOverride.fromJson(c)
                    ovs[ov.controlId.ifBlank { key }] = ov
                }
            }
            fun stringSet(key: String): Set<String> {
                val arr = o.optJSONArray(key) ?: return emptySet()
                val out = LinkedHashSet<String>()
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "")
                    if (s.isNotBlank()) out.add(s)
                }
                return out
            }
            val pages = LinkedHashMap<String, UiPageSpec>()
            o.optJSONObject("pages")?.let { ps ->
                for (key in ps.keys()) {
                    val p = ps.optJSONObject(key) ?: continue
                    val spec = UiPageSpec.fromJson(p)
                    pages[spec.pageId.ifBlank { key }] = spec
                }
            }
            val wallpapers = LinkedHashMap<String, UiWallpaperSpec>()
            o.optJSONObject("wallpapers")?.let { wp ->
                for (k in wp.keys()) {
                    val raw = wp.opt(k)
                    val spec = when (raw) {
                        is String -> UiWallpaperSpec(path = raw)
                        is JSONObject -> UiWallpaperSpec.fromJson(raw)
                        else -> null
                    }
                    if (spec != null && spec.path.isNotBlank()) wallpapers[k] = spec
                }
            }
            val audio = LinkedHashMap<String, String>()
            o.optJSONObject("audio")?.let { a ->
                for (k in a.keys()) {
                    val v = a.optString(k, "")
                    if (v.isNotBlank()) audio[k] = v
                }
            }
            val batch: List<UiBatchRule>? = if (o.has("batch")) {
                val arr = o.optJSONArray("batch") ?: JSONArray()
                val list = ArrayList<UiBatchRule>()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(UiBatchRule.fromJson(it)) }
                list
            } else null
            return UiPackPatch(
                overrides = ovs,
                removeOverrides = stringSet("removeOverrides"),
                pages = pages,
                removePages = stringSet("removePages"),
                theme = UiThemeSpec.fromJson(o.optJSONObject("theme")),
                removeTheme = o.optBoolean("removeTheme", false),
                wallpapers = wallpapers,
                removeWallpapers = stringSet("removeWallpapers"),
                audio = audio,
                removeAudio = stringSet("removeAudio"),
                batch = batch,
                name = if (o.has("name")) o.optString("name", "") else null,
                baseThemeId = if (o.has("baseThemeId")) o.optString("baseThemeId", "") else null
            )
        }
    }
}

/** 两份 UiPack 的精确差异/回滚补丁：apply(diff(from, to)) == to；回滚用 diff(to, from)。 */
object UiPackDiff {
    fun diff(from: UiPack, to: UiPack): UiPackPatch {
        val ovSet = LinkedHashMap<String, UiControlOverride>()
        val ovRemove = LinkedHashSet<String>()
        for (id in LinkedHashSet(from.overrides.keys + to.overrides.keys)) {
            val a = from.overrides[id]
            val b = to.overrides[id]
            when {
                a == null && b != null -> ovSet[id] = b
                a != null && b == null -> ovRemove.add(id)
                a != null && b != null && a != b -> ovSet[id] = b
            }
        }
        val pgSet = LinkedHashMap<String, UiPageSpec>()
        val pgRemove = LinkedHashSet<String>()
        for (id in LinkedHashSet(from.pages.keys + to.pages.keys)) {
            val a = from.pages[id]
            val b = to.pages[id]
            when {
                a == null && b != null -> pgSet[id] = b
                a != null && b == null -> pgRemove.add(id)
                a != null && b != null && a != b -> pgSet[id] = b
            }
        }
        val wpSet = LinkedHashMap<String, UiWallpaperSpec>()
        val wpRemove = LinkedHashSet<String>()
        for (k in LinkedHashSet(from.wallpapers.keys + to.wallpapers.keys)) {
            val a = from.wallpapers[k]
            val b = to.wallpapers[k]
            when {
                a == null && b != null -> wpSet[k] = b
                a != null && b == null -> wpRemove.add(k)
                a != null && b != null && a != b -> wpSet[k] = b
            }
        }
        val auSet = LinkedHashMap<String, String>()
        val auRemove = LinkedHashSet<String>()
        for (k in LinkedHashSet(from.audio.keys + to.audio.keys)) {
            val a = from.audio[k]
            val b = to.audio[k]
            when {
                a == null && b != null -> auSet[k] = b
                a != null && b == null -> auRemove.add(k)
                a != null && b != null && a != b -> auSet[k] = b
            }
        }
        val themeChanged = from.theme != to.theme
        return UiPackPatch(
            overrides = ovSet,
            removeOverrides = ovRemove,
            pages = pgSet,
            removePages = pgRemove,
            theme = if (themeChanged) to.theme else null,
            removeTheme = themeChanged && to.theme == null,
            wallpapers = wpSet,
            removeWallpapers = wpRemove,
            audio = auSet,
            removeAudio = auRemove,
            batch = if (from.batch != to.batch) to.batch else null,
            name = if (from.name != to.name) to.name else null,
            baseThemeId = if (from.baseThemeId != to.baseThemeId) to.baseThemeId else null
        )
    }

    /** 从 from → to 的变更里生成“回滚到 from”的补丁。 */
    fun rollback(from: UiPack, to: UiPack): UiPackPatch = diff(to, from)
}
