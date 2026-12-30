package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * UI 控件级自由编辑的基础数据模型（纯 JVM，不依赖 Android）。
 *
 * 设计原则：
 * - 外观（Visual）与真实判定区（HitRegion）分离：看起来小可以点得很大，反之亦然；
 * - 控件描述（Descriptor）与用户覆盖（Override）分离：可按 id 拆掉/替换/重绑动作；
 * - 图片皮肤不裁剪，fit 模式可选；批量包 UiPack 可来自模板图/文件清单/AI 生成三种入口。
 */
data class UiPoint(val x: Float, val y: Float)

enum class UiHitKind { RECT, OVAL, POLYGON, NONE }

data class UiHitRegion(
    val kind: UiHitKind = UiHitKind.RECT,
    /** 判定区在控件父容器坐标系中的包围盒 */
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float = 0f,
    val height: Float = 0f,
    val rotationDeg: Float = 0f,
    /** POLYGON：归一化到 [0,1] 的本地点，映射到包围盒内 */
    val points: List<UiPoint> = emptyList(),
    val enabled: Boolean = true
) {
    fun contains(px: Float, py: Float): Boolean {
        if (!enabled || kind == UiHitKind.NONE || width <= 0f || height <= 0f) return false
        val cx = x + width / 2f
        val cy = y + height / 2f
        val dx = px - cx
        val dy = py - cy
        val rad = Math.toRadians(-rotationDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val lx = dx * c - dy * s
        val ly = dx * s + dy * c
        val hw = width / 2f
        val hh = height / 2f
        return when (kind) {
            UiHitKind.RECT -> abs(lx) <= hw && abs(ly) <= hh
            UiHitKind.OVAL -> {
                val nx = lx / hw
                val ny = ly / hh
                nx * nx + ny * ny <= 1f
            }
            UiHitKind.POLYGON -> {
                val pts = if (points.size >= 3) points else listOf(
                    UiPoint(0f, 0f), UiPoint(1f, 0f), UiPoint(1f, 1f), UiPoint(0f, 1f)
                )
                var inside = false
                var j = pts.lastIndex
                for (i in pts.indices) {
                    val xi = -hw + pts[i].x * width
                    val yi = -hh + pts[i].y * height
                    val xj = -hw + pts[j].x * width
                    val yj = -hh + pts[j].y * height
                    val hit = ((yi > ly) != (yj > ly)) &&
                        (lx < (xj - xi) * (ly - yi) / ((yj - yi).let { if (it == 0f) 1e-9f else it }) + xi)
                    if (hit) inside = !inside
                    j = i
                }
                inside
            }
            UiHitKind.NONE -> false
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind.name)
        UiJsonNumbers.put(this, "x", x, 0f)
        UiJsonNumbers.put(this, "y", y, 0f)
        UiJsonNumbers.put(this, "width", width, 0f)
        UiJsonNumbers.put(this, "height", height, 0f)
        UiJsonNumbers.put(this, "rotationDeg", rotationDeg, 0f)
        put("enabled", enabled)
        put("points", JSONArray().apply {
            for (p in points) put(JSONArray().put(UiJsonNumbers.finite(p.x, 0f).toDouble()).put(UiJsonNumbers.finite(p.y, 0f).toDouble()))
        })
    }

    companion object {
        fun fromJson(o: JSONObject?): UiHitRegion {
            if (o == null) return UiHitRegion()
            val kind = runCatching { UiHitKind.valueOf(o.optString("kind", "RECT")) }.getOrDefault(UiHitKind.RECT)
            val pts = ArrayList<UiPoint>()
            o.optJSONArray("points")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONArray(i) ?: continue
                    pts.add(UiPoint(p.optDouble(0, 0.0).toFloat(), p.optDouble(1, 0.0).toFloat()))
                }
            }
            return UiHitRegion(
                kind = kind,
                x = o.optDouble("x", 0.0).toFloat(),
                y = o.optDouble("y", 0.0).toFloat(),
                width = o.optDouble("width", 0.0).toFloat(),
                height = o.optDouble("height", 0.0).toFloat(),
                rotationDeg = o.optDouble("rotationDeg", 0.0).toFloat(),
                points = pts,
                enabled = o.optBoolean("enabled", true)
            )
        }
    }
}

enum class UiImageFit { FIT_CENTER, STRETCH, TILE, NINE_PATCH }

/** CONTROL=按钮/可点控件；SURFACE=壁纸、纸张、卡片/面板底色等背景表面（通常无动作/命中为 NONE）。 */
enum class UiControlKind { CONTROL, SURFACE }

/** 外观与可调参数；图片不要求取景框，保持原图/透明通道。 */
data class UiVisualSpec(
    val normalImage: String = "",
    val pressedImage: String = "",
    val selectedImage: String = "",
    val disabledImage: String = "",
    val fit: UiImageFit = UiImageFit.FIT_CENTER,
    val alpha: Float = 1f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDeg: Float = 0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val tintColor: Int? = null,
    /** 纯色填充（用于壁纸/底色等 Surface，或在无图片时做底色） */
    val fillColor: Int? = null,
    val visible: Boolean = true,
    /** 声明式特效参数（alpha/elevationDp/textColor/文字阴影/文字发光由 UiEffectSpec 解析；不执行任意代码） */
    val effectJson: String = "",
    /** 已登记控件的声明式文字样式（字体/字号/斜体/倾斜角/颜色/字距/行距） */
    val textStyle: UiTextStyle? = null,
    /** 已登记控件的声明式外形样式（背景/渐变/圆角/边框/阴影） */
    val shapeStyle: UiShapeStyle? = null,
    /** true=图片只做背景纹理，保留原文字和图标；false=图片替换整个按钮皮肤（隐藏文字/图标） */
    val backgroundOnly: Boolean = false,
    /** Sprite Sheet 逐帧动画皮肤；存在时优先于 normalImage */
    val spriteSheet: UiSpriteSheetSpec? = null,
    /** Lottie 动画皮肤（本地 JSON）；存在时优先于 normalImage */
    val lottie: UiLottieSpec? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("normalImage", normalImage)
        put("pressedImage", pressedImage)
        put("selectedImage", selectedImage)
        put("disabledImage", disabledImage)
        put("fit", fit.name)
        UiJsonNumbers.put(this, "alpha", alpha, 1f)
        UiJsonNumbers.put(this, "scaleX", scaleX, 1f)
        UiJsonNumbers.put(this, "scaleY", scaleY, 1f)
        UiJsonNumbers.put(this, "rotationDeg", rotationDeg, 0f)
        UiJsonNumbers.put(this, "offsetX", offsetX, 0f)
        UiJsonNumbers.put(this, "offsetY", offsetY, 0f)
        tintColor?.let { put("tintColor", String.format("#%08X", it)) }
        fillColor?.let { put("fillColor", String.format("#%08X", it)) }
        put("visible", visible)
        put("effectJson", effectJson)
        textStyle?.let { put("textStyle", it.toJson()) }
        shapeStyle?.let { put("shapeStyle", it.toJson()) }
        if (backgroundOnly) put("backgroundOnly", true)
        spriteSheet?.let { put("spriteSheet", it.toJson()) }
        lottie?.let { put("lottie", it.toJson()) }
    }

    companion object {
        fun fromJson(o: JSONObject?): UiVisualSpec {
            if (o == null) return UiVisualSpec()
            val tint = o.optString("tintColor", "").takeIf { it.isNotBlank() }?.let { parseHexColor(it) }
            val fill = o.optString("fillColor", "").takeIf { it.isNotBlank() }?.let { parseHexColor(it) }
            return UiVisualSpec(
                normalImage = o.optString("normalImage", ""),
                pressedImage = o.optString("pressedImage", ""),
                selectedImage = o.optString("selectedImage", ""),
                disabledImage = o.optString("disabledImage", ""),
                fit = runCatching { UiImageFit.valueOf(o.optString("fit", "FIT_CENTER")) }
                    .getOrDefault(UiImageFit.FIT_CENTER),
                alpha = o.optDouble("alpha", 1.0).toFloat(),
                scaleX = o.optDouble("scaleX", 1.0).toFloat(),
                scaleY = o.optDouble("scaleY", 1.0).toFloat(),
                rotationDeg = o.optDouble("rotationDeg", 0.0).toFloat(),
                offsetX = o.optDouble("offsetX", 0.0).toFloat(),
                offsetY = o.optDouble("offsetY", 0.0).toFloat(),
                tintColor = tint,
                fillColor = fill,
                visible = o.optBoolean("visible", true),
                effectJson = o.optString("effectJson", ""),
                textStyle = UiTextStyle.fromJson(o.optJSONObject("textStyle")),
                shapeStyle = UiShapeStyle.fromJson(o.optJSONObject("shapeStyle")),
                backgroundOnly = o.optBoolean("backgroundOnly", false),
                spriteSheet = UiSpriteSheetSpec.fromJson(o.optJSONObject("spriteSheet")),
                lottie = UiLottieSpec.fromJson(o.optJSONObject("lottie"))
            )
        }
    }
}

private fun parseHexColor(raw: String): Int? {
    val t = raw.trim()
    if (!t.startsWith("#")) return null
    val h = t.substring(1)
    return try {
        when (h.length) {
            6 -> (0xFF000000L or h.toLong(16)).toInt()
            8 -> h.toLong(16).toInt()
            3 -> {
                val r = h[0].digitToInt(16) * 17
                val g = h[1].digitToInt(16) * 17
                val b = h[2].digitToInt(16) * 17
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            else -> null
        }
    } catch (_: Throwable) {
        null
    }
}

/** 全局稳定控件登记信息（不随某一次布局覆盖改变）。 */
data class UiControlDescriptor(
    val controlId: String,
    val displayName: String = "",
    /** 批量图上的短码，如 A01 / B12；用户/AI 可按短码贴图 */
    val shortCode: String = "",
    val page: String = "",
    val actionId: String = "",
    val defaultVisual: UiVisualSpec = UiVisualSpec(),
    val defaultHit: UiHitRegion = UiHitRegion(),
    /** 是否允许被用户移除（永久性入口如系统返回可留 false） */
    val removable: Boolean = true,
    /** 区分按钮/可点控件与背景表面（壁纸、纸张、卡片底、面板底等） */
    val kind: UiControlKind = UiControlKind.CONTROL
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("controlId", controlId)
        put("displayName", displayName)
        put("shortCode", shortCode)
        put("page", page)
        put("actionId", actionId)
        put("removable", removable)
        put("kind", kind.name)
    }

    companion object {
        fun fromJson(o: JSONObject): UiControlDescriptor = UiControlDescriptor(
            controlId = o.optString("controlId", ""),
            displayName = o.optString("displayName", ""),
            shortCode = o.optString("shortCode", ""),
            page = o.optString("page", ""),
            actionId = o.optString("actionId", ""),
            removable = o.optBoolean("removable", true),
            kind = runCatching { UiControlKind.valueOf(o.optString("kind", "CONTROL")) }.getOrDefault(UiControlKind.CONTROL)
        )
    }
}

/** 某个用户布局/皮肤包对单个控件的覆盖。 */
data class UiControlOverride(
    val controlId: String,
    val removed: Boolean = false,
    val hidden: Boolean = false,
    val actionId: String? = null,
    val zIndex: Int = 0,
    val visual: UiVisualSpec = UiVisualSpec(),
    val hit: UiHitRegion = UiHitRegion(),
    /** 该控件专属点击音效路径；空=跟随 actionId/页面/全局默认。 */
    val clickSound: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("controlId", controlId)
        put("removed", removed)
        put("hidden", hidden)
        actionId?.let { put("actionId", it) }
        put("zIndex", zIndex)
        put("visual", visual.toJson())
        put("hit", hit.toJson())
        if (clickSound.isNotBlank()) put("clickSound", clickSound)
    }

    companion object {
        fun fromJson(o: JSONObject): UiControlOverride = UiControlOverride(
            controlId = o.optString("controlId", ""),
            removed = o.optBoolean("removed", false),
            hidden = o.optBoolean("hidden", false),
            actionId = o.optString("actionId", "").takeIf { it.isNotBlank() },
            zIndex = o.optInt("zIndex", 0),
            visual = UiVisualSpec.fromJson(o.optJSONObject("visual")),
            hit = UiHitRegion.fromJson(o.optJSONObject("hit")),
            clickSound = o.optString("clickSound", "")
        )
    }
}

/** 一个完整 UI 皮肤/布局包：模板图、ZIP 清单、AI 输出最终都转成它。 */
data class UiPack(
    val formatVersion: Int = 1,
    val name: String = "",
    val baseThemeId: String = "",
    val overrides: Map<String, UiControlOverride> = emptyMap(),
    /** 可被 AI 改写的页面层级树：pageId → PageSpec（例如 look 设置页）。 */
    val pages: Map<String, UiPageSpec> = emptyMap(),
    /** 主题包携带的壁纸：key=home/settings/panel，值含路径/fit/crop */
    val wallpapers: Map<String, UiWallpaperSpec> = emptyMap(),
    /** 批量涂装规则：一张图片/底色应用到匹配控件（显式 override 优先） */
    val batch: List<UiBatchRule> = emptyList(),
    /** 统一主题包配色/形状/质感层（palette id + 11 槽/形状/质感覆盖） */
    val theme: UiThemeSpec? = null,
    /** 主题包音频：click=全局点击音，click.tap=空白点击，click.cursor=光标点击，delete=删除燃烧音效，ambient=当前首页氛围音乐，click.page.<page>/click.action.<id>/click.control.<id>=分层覆盖 */
    val audio: Map<String, String> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("formatVersion", formatVersion)
        put("name", name)
        put("baseThemeId", baseThemeId)
        put("overrides", JSONObject().apply {
            for ((id, ov) in overrides) put(id, ov.toJson())
        })
        if (pages.isNotEmpty()) {
            put("pages", JSONObject().apply {
                for ((id, spec) in pages) put(id, spec.toJson())
            })
        }
        if (wallpapers.isNotEmpty()) {
            put("wallpapers", JSONObject().apply {
                for ((k, v) in wallpapers) put(k, v.toJson())
            })
        }
        if (batch.isNotEmpty()) {
            put("batch", JSONArray().apply { for (b in batch) put(b.toJson()) })
        }
        theme?.let { put("theme", it.toJson()) }
        if (audio.isNotEmpty()) {
            put("audio", JSONObject().apply { for ((k, v) in audio) put(k, v) })
        }
    }

    companion object {
        fun fromJson(o: JSONObject): UiPack {
            val ovs = LinkedHashMap<String, UiControlOverride>()
            o.optJSONObject("overrides")?.let { root ->
                for (key in root.keys()) {
                    val c = root.optJSONObject(key) ?: continue
                    val ov = UiControlOverride.fromJson(c)
                    ovs[ov.controlId.ifBlank { key }] = ov
                }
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
            val batch = ArrayList<UiBatchRule>()
            o.optJSONArray("batch")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { batch.add(UiBatchRule.fromJson(it)) }
                }
            }
            val audio = LinkedHashMap<String, String>()
            o.optJSONObject("audio")?.let { a ->
                for (k in a.keys()) {
                    val v = a.optString(k, "")
                    if (v.isNotBlank()) audio[k] = v
                }
            }
            return UiPack(
                formatVersion = o.optInt("formatVersion", 1),
                name = o.optString("name", ""),
                baseThemeId = o.optString("baseThemeId", ""),
                overrides = ovs,
                pages = pages,
                wallpapers = wallpapers,
                batch = batch,
                theme = UiThemeSpec.fromJson(o.optJSONObject("theme")),
                audio = audio
            )
        }
    }
}

/** 批量模板图里一个控件格子的元数据；格子只是打包容器，不是最终按钮形状框。 */
data class UiTemplateSlot(
    val code: String,
    val controlId: String,
    val page: String = "",
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val state: String = "normal",
    /** App 生成模板时的空白/占位指纹；导入时相同则跳过未修改格子 */
    val placeholderHash: String = "",
    /** 格子内部真正放图片的矩形（避开编号条）；0 表示与格子相同 */
    val contentX: Int = 0,
    val contentY: Int = 0,
    val contentWidth: Int = 0,
    val contentHeight: Int = 0
) {
    val contentRect: IntArray
        get() = if (contentWidth > 0 && contentHeight > 0) {
            intArrayOf(contentX, contentY, contentWidth, contentHeight)
        } else {
            intArrayOf(x, y, width, height)
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("code", code)
        put("controlId", controlId)
        put("page", page)
        put("x", x)
        put("y", y)
        put("width", width)
        put("height", height)
        put("state", state)
        put("placeholderHash", placeholderHash)
        put("contentX", contentX)
        put("contentY", contentY)
        put("contentWidth", contentWidth)
        put("contentHeight", contentHeight)
    }

    companion object {
        fun fromJson(o: JSONObject): UiTemplateSlot? {
            val code = o.optString("code", "")
            val id = o.optString("controlId", "")
            if (code.isBlank() || id.isBlank()) return null
            return UiTemplateSlot(
                code = code,
                controlId = id,
                page = o.optString("page", ""),
                x = o.optInt("x", 0),
                y = o.optInt("y", 0),
                width = o.optInt("width", 0),
                height = o.optInt("height", 0),
                state = o.optString("state", "normal"),
                placeholderHash = o.optString("placeholderHash", ""),
                contentX = o.optInt("contentX", 0),
                contentY = o.optInt("contentY", 0),
                contentWidth = o.optInt("contentWidth", 0),
                contentHeight = o.optInt("contentHeight", 0)
            )
        }
    }
}

data class UiTemplateSheet(
    val templateId: String,
    val version: Int = 1,
    val page: String = "",
    val width: Int,
    val height: Int,
    val slots: List<UiTemplateSlot> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("templateId", templateId)
        put("version", version)
        put("page", page)
        put("width", width)
        put("height", height)
        put("slots", JSONArray().apply { for (s in slots) put(s.toJson()) })
    }

    companion object {
        fun fromJson(o: JSONObject): UiTemplateSheet {
            val arr = o.optJSONArray("slots") ?: JSONArray()
            val slots = ArrayList<UiTemplateSlot>()
            for (i in 0 until arr.length()) {
                val so = arr.optJSONObject(i) ?: continue
                slots.add(UiTemplateSlot.fromJson(so) ?: continue)
            }
            return UiTemplateSheet(
                templateId = o.optString("templateId", ""),
                version = o.optInt("version", 1),
                page = o.optString("page", ""),
                width = o.optInt("width", 0),
                height = o.optInt("height", 0),
                slots = slots
            )
        }
    }
}

/** 默认值与用户覆盖合并后的运行期解析结果。 */
class UiControlRegistry(
    val descriptors: Map<String, UiControlDescriptor> = emptyMap(),
    val overrides: Map<String, UiControlOverride> = emptyMap()
) {
    fun descriptor(id: String): UiControlDescriptor? = descriptors[id]

    fun visual(id: String): UiVisualSpec? {
        val ov = overrides[id]
        if (ov?.removed == true || ov?.hidden == true) return null
        return ov?.visual ?: descriptors[id]?.defaultVisual
    }

    fun hit(id: String): UiHitRegion? {
        val ov = overrides[id]
        if (ov?.removed == true || ov?.hidden == true) return null
        return ov?.hit ?: descriptors[id]?.defaultHit
    }

    fun actionId(id: String): String? =
        overrides[id]?.actionId ?: descriptors[id]?.actionId

    fun isRemoved(id: String): Boolean = overrides[id]?.removed == true

    /** 冲突合并：descriptor 表不在这里变，只叠加 override；空 override 可清除恢复默认。 */
    fun apply(pack: UiPack): UiControlRegistry {
        val merged = LinkedHashMap(overrides)
        merged.putAll(pack.overrides)
        return UiControlRegistry(descriptors, merged)
    }

    fun clearOverride(id: String): UiControlRegistry {
        if (!overrides.containsKey(id)) return this
        val next = LinkedHashMap(overrides)
        next.remove(id)
        return UiControlRegistry(descriptors, next)
    }

    fun toVisualOverrideMap(): Map<String, UiVisualSpec> =
        overrides.mapValues { it.value.visual }
}

/** 命中判定：按 zIndex 高到低、再按给定顺序，找第一个真正命中的、未被移除/隐藏/禁用的控件。 */
object UiControlHitTest {
    fun pick(
        x: Float,
        y: Float,
        overrides: Collection<UiControlOverride>,
        order: Map<String, Int> = emptyMap()
    ): String? {
        val candidates = overrides.asSequence()
            .filter { !it.removed && !it.hidden && it.hit.enabled && it.hit.kind != UiHitKind.NONE }
            .sortedWith(compareByDescending<UiControlOverride> { it.zIndex }
                .thenBy { order[it.controlId] ?: Int.MAX_VALUE })
        for (ov in candidates) {
            if (ov.hit.contains(x, y)) return ov.controlId
        }
        return null
    }

    fun pick(registry: UiControlRegistry, x: Float, y: Float): String? {
        val candidates = registry.overrides.values.asSequence()
            .filter { !it.removed && !it.hidden && registry.descriptor(it.controlId)?.kind != UiControlKind.SURFACE }
            .map { ov ->
                val hit = if (ov.hit.width > 0f && ov.hit.height > 0f) ov.hit
                else registry.descriptors[ov.controlId]?.defaultHit ?: ov.hit
                ov.copy(hit = hit)
            }
            .filter { it.hit.enabled && it.hit.kind != UiHitKind.NONE }
            .sortedByDescending { it.zIndex }
        for (ov in candidates) if (ov.hit.contains(x, y)) return ov.controlId
        return null
    }
}
