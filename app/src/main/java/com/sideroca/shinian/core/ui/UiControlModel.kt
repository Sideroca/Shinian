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
    /**
     * 判定区包围盒：**控件自身本地坐标**（原点 = 控件左上角，单位 px；与 Android View.getLocationOnScreen 逆矩阵后的
     * 本地坐标同一真相）。宽/高 <= 0 表示沿用控件当前宽高（此时 x/y 视作 0）。
     */
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float = 0f,
    val height: Float = 0f,
    val rotationDeg: Float = 0f,
    /** POLYGON：归一化到 [0,1] 的本地点，映射到包围盒内 */
    val points: List<UiPoint> = emptyList(),
    val enabled: Boolean = true,
    /** 增量补丁：显式设置的字段名（空 = 按“与内置默认不同”判定；用于显式回到默认值/清空字段）。 */
    val explicitFields: Set<String> = emptySet()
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

    /** 本判定区作为增量补丁时实际覆盖的字段名。 */
    fun patchFieldNames(): Set<String> {
        val out = LinkedHashSet<String>(explicitFields)
        if (kind != UiHitKind.RECT) out.add("kind")
        if (x != 0f) out.add("x")
        if (y != 0f) out.add("y")
        if (width != 0f) out.add("width")
        if (height != 0f) out.add("height")
        if (rotationDeg != 0f) out.add("rotationDeg")
        if (points.isNotEmpty()) out.add("points")
        if (!enabled) out.add("enabled")
        return out
    }

    fun isPatchEmpty(): Boolean = patchFieldNames().isEmpty()

    /** 显式声明这些字段（即使值等于内置默认也覆盖基线；用于把某个字段清回默认）。 */
    fun explicit(vararg names: String): UiHitRegion =
        copy(explicitFields = explicitFields + names.toList())

    /** 以 base 为默认基线叠加本补丁；返回合并后的完整判定区（不再带补丁隐式语义）。 */
    fun applyPatchTo(base: UiHitRegion): UiHitRegion {
        val names = patchFieldNames()
        if (names.isEmpty()) return base
        return UiHitRegion(
            kind = if ("kind" in names) kind else base.kind,
            x = if ("x" in names) x else base.x,
            y = if ("y" in names) y else base.y,
            width = if ("width" in names) width else base.width,
            height = if ("height" in names) height else base.height,
            rotationDeg = if ("rotationDeg" in names) rotationDeg else base.rotationDeg,
            points = if ("points" in names) points else base.points,
            enabled = if ("enabled" in names) enabled else base.enabled,
            explicitFields = base.explicitFields + names
        )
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

    /** 增量补丁 JSON：只写显式/非默认字段，空字段跟随默认基线。 */
    fun toPatchJson(): JSONObject = JSONObject().apply {
        val names = patchFieldNames()
        if ("kind" in names) put("kind", kind.name)
        if ("x" in names) UiJsonNumbers.put(this, "x", x, 0f)
        if ("y" in names) UiJsonNumbers.put(this, "y", y, 0f)
        if ("width" in names) UiJsonNumbers.put(this, "width", width, 0f)
        if ("height" in names) UiJsonNumbers.put(this, "height", height, 0f)
        if ("rotationDeg" in names) UiJsonNumbers.put(this, "rotationDeg", rotationDeg, 0f)
        if ("enabled" in names) put("enabled", enabled)
        if ("points" in names) put("points", JSONArray().apply {
            for (p in points) put(JSONArray().put(UiJsonNumbers.finite(p.x, 0f).toDouble()).put(UiJsonNumbers.finite(p.y, 0f).toDouble()))
        })
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UiHitRegion) return false
        if (patchFieldNames() != other.patchFieldNames()) return false
        return kind == other.kind && x == other.x && y == other.y && width == other.width &&
            height == other.height && rotationDeg == other.rotationDeg && points == other.points &&
            enabled == other.enabled
    }

    override fun hashCode(): Int {
        var r = patchFieldNames().hashCode()
        r = 31 * r + kind.hashCode()
        r = 31 * r + x.hashCode(); r = 31 * r + y.hashCode()
        r = 31 * r + width.hashCode(); r = 31 * r + height.hashCode()
        r = 31 * r + rotationDeg.hashCode(); r = 31 * r + points.hashCode()
        r = 31 * r + enabled.hashCode()
        return r
    }

    companion object {
        fun fromJson(o: JSONObject?): UiHitRegion {
            if (o == null) return UiHitRegion()
            // 旧版 toJson 永远写满 8 个字段（完整快照）；检测到后按“与内置默认不同”迁移成补丁字段，
            // 旧包里的默认值不再冻结默认皮肤（App 默认命中/皮肤升级能进旧页面）。
            val legacyFull = o.has("kind") && o.has("x") && o.has("y") && o.has("width") &&
                o.has("height") && o.has("rotationDeg") && o.has("enabled") && o.has("points")
            val fields = LinkedHashSet<String>()
            fun mark(key: String, isDefault: Boolean) {
                if (!o.has(key) || o.isNull(key)) return
                if (!legacyFull || !isDefault) fields.add(key)
            }
            val kind = runCatching { UiHitKind.valueOf(o.optString("kind", "RECT")) }.getOrDefault(UiHitKind.RECT)
            val pts = ArrayList<UiPoint>()
            o.optJSONArray("points")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONArray(i) ?: continue
                    pts.add(UiPoint(p.optDouble(0, 0.0).toFloat(), p.optDouble(1, 0.0).toFloat()))
                }
            }
            val x = o.optDouble("x", 0.0).toFloat()
            val y = o.optDouble("y", 0.0).toFloat()
            val w = o.optDouble("width", 0.0).toFloat()
            val h = o.optDouble("height", 0.0).toFloat()
            val rot = o.optDouble("rotationDeg", 0.0).toFloat()
            val enabled = o.optBoolean("enabled", true)
            mark("kind", kind == UiHitKind.RECT)
            mark("x", x == 0f)
            mark("y", y == 0f)
            mark("width", w == 0f)
            mark("height", h == 0f)
            mark("rotationDeg", rot == 0f)
            mark("points", pts.isEmpty())
            mark("enabled", enabled)
            return UiHitRegion(
                kind = kind,
                x = x,
                y = y,
                width = w,
                height = h,
                rotationDeg = rot,
                points = pts,
                enabled = enabled,
                explicitFields = fields
            )
        }
    }
}

enum class UiImageFit { FIT_CENTER, STRETCH, TILE, NINE_PATCH }

/** CONTROL=按钮/可点控件；SURFACE=壁纸、纸张、卡片/面板底色等背景表面（通常无动作/命中为 NONE）。 */
enum class UiControlKind { CONTROL, SURFACE }

/**
 * 外观与可调参数；图片不要求取景框，保持原图/透明通道。
 *
 * **增量补丁语义**：作为 [UiControlOverride.visual] 时只保存显式/非默认字段，空字段在运行时跟随
 * `UiControlDescriptor.defaultVisual`（默认基线）；因此 App 默认皮肤升级能直接进入旧页面。
 * `explicitFields` 可显式声明“等于内置默认也要覆盖基线”的字段（例如把基线 alpha=0.6 清回 1.0）。
 */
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
    val lottie: UiLottieSpec? = null,
    /** #24 删除/隐藏按钮文字（只保留图片/形状/命中；不改变布局占位）。 */
    val hideText: Boolean = false,
    /** 增量补丁：显式设置的字段名（空 = 按“与内置默认不同”判定）。 */
    val explicitFields: Set<String> = emptySet()
) {
    /** 本外观作为增量补丁时实际覆盖的字段名。 */
    fun patchFieldNames(): Set<String> {
        val out = LinkedHashSet<String>(explicitFields)
        if (normalImage.isNotEmpty()) out.add("normalImage")
        if (pressedImage.isNotEmpty()) out.add("pressedImage")
        if (selectedImage.isNotEmpty()) out.add("selectedImage")
        if (disabledImage.isNotEmpty()) out.add("disabledImage")
        if (fit != UiImageFit.FIT_CENTER) out.add("fit")
        if (alpha != 1f) out.add("alpha")
        if (scaleX != 1f) out.add("scaleX")
        if (scaleY != 1f) out.add("scaleY")
        if (rotationDeg != 0f) out.add("rotationDeg")
        if (offsetX != 0f) out.add("offsetX")
        if (offsetY != 0f) out.add("offsetY")
        if (tintColor != null) out.add("tintColor")
        if (fillColor != null) out.add("fillColor")
        if (!visible) out.add("visible")
        if (effectJson.isNotEmpty()) out.add("effectJson")
        if (textStyle != null) out.add("textStyle")
        if (shapeStyle != null) out.add("shapeStyle")
        if (backgroundOnly) out.add("backgroundOnly")
        if (spriteSheet != null) out.add("spriteSheet")
        if (lottie != null) out.add("lottie")
        if (hideText) out.add("hideText")
        return out
    }

    fun isPatchEmpty(): Boolean = patchFieldNames().isEmpty()

    /** 显式声明这些字段（即使值等于内置默认也覆盖基线；用于清空/回到默认）。 */
    fun explicit(vararg names: String): UiVisualSpec =
        copy(explicitFields = explicitFields + names.toList())

    /** 以 base 为默认基线叠加本补丁；返回合并后的完整外观（不再带补丁隐式语义）。 */
    fun applyPatchTo(base: UiVisualSpec): UiVisualSpec {
        val names = patchFieldNames()
        if (names.isEmpty()) return base
        return UiVisualSpec(
            normalImage = if ("normalImage" in names) normalImage else base.normalImage,
            pressedImage = if ("pressedImage" in names) pressedImage else base.pressedImage,
            selectedImage = if ("selectedImage" in names) selectedImage else base.selectedImage,
            disabledImage = if ("disabledImage" in names) disabledImage else base.disabledImage,
            fit = if ("fit" in names) fit else base.fit,
            alpha = if ("alpha" in names) alpha else base.alpha,
            scaleX = if ("scaleX" in names) scaleX else base.scaleX,
            scaleY = if ("scaleY" in names) scaleY else base.scaleY,
            rotationDeg = if ("rotationDeg" in names) rotationDeg else base.rotationDeg,
            offsetX = if ("offsetX" in names) offsetX else base.offsetX,
            offsetY = if ("offsetY" in names) offsetY else base.offsetY,
            tintColor = if ("tintColor" in names) tintColor else base.tintColor,
            fillColor = if ("fillColor" in names) fillColor else base.fillColor,
            visible = if ("visible" in names) visible else base.visible,
            effectJson = if ("effectJson" in names) effectJson else base.effectJson,
            textStyle = if ("textStyle" in names) {
                textStyle?.mergePatchOnto(base.textStyle)
            } else base.textStyle,
            shapeStyle = if ("shapeStyle" in names) {
                shapeStyle?.mergePatchOnto(base.shapeStyle)
            } else base.shapeStyle,
            backgroundOnly = if ("backgroundOnly" in names) backgroundOnly else base.backgroundOnly,
            spriteSheet = if ("spriteSheet" in names) spriteSheet else base.spriteSheet,
            lottie = if ("lottie" in names) lottie else base.lottie,
            hideText = if ("hideText" in names) hideText else base.hideText,
            explicitFields = base.explicitFields + names
        )
    }

    /** 旧版完整 JSON（固定写入所有字段）；保留给需要完整外观快照的调用方/测试。 */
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
        if (hideText) put("hideText", true)
    }

    /** 增量补丁 JSON：只写显式/非默认字段；空字段由默认基线提供。 */
    fun toPatchJson(): JSONObject = JSONObject().apply {
        val names = patchFieldNames()
        if ("normalImage" in names) put("normalImage", normalImage)
        if ("pressedImage" in names) put("pressedImage", pressedImage)
        if ("selectedImage" in names) put("selectedImage", selectedImage)
        if ("disabledImage" in names) put("disabledImage", disabledImage)
        if ("fit" in names) put("fit", fit.name)
        if ("alpha" in names) UiJsonNumbers.put(this, "alpha", alpha, 1f)
        if ("scaleX" in names) UiJsonNumbers.put(this, "scaleX", scaleX, 1f)
        if ("scaleY" in names) UiJsonNumbers.put(this, "scaleY", scaleY, 1f)
        if ("rotationDeg" in names) UiJsonNumbers.put(this, "rotationDeg", rotationDeg, 0f)
        if ("offsetX" in names) UiJsonNumbers.put(this, "offsetX", offsetX, 0f)
        if ("offsetY" in names) UiJsonNumbers.put(this, "offsetY", offsetY, 0f)
        if ("tintColor" in names) put("tintColor", tintColor?.let { String.format("#%08X", it) } ?: JSONObject.NULL)
        if ("fillColor" in names) put("fillColor", fillColor?.let { String.format("#%08X", it) } ?: JSONObject.NULL)
        if ("visible" in names) put("visible", visible)
        if ("effectJson" in names) put("effectJson", effectJson)
        if ("textStyle" in names) put("textStyle", textStyle?.toJson() ?: JSONObject.NULL)
        if ("shapeStyle" in names) put("shapeStyle", shapeStyle?.toJson() ?: JSONObject.NULL)
        if ("backgroundOnly" in names) put("backgroundOnly", backgroundOnly)
        if ("spriteSheet" in names) put("spriteSheet", spriteSheet?.toJson() ?: JSONObject.NULL)
        if ("lottie" in names) put("lottie", lottie?.toJson() ?: JSONObject.NULL)
        if ("hideText" in names) put("hideText", hideText)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UiVisualSpec) return false
        if (patchFieldNames() != other.patchFieldNames()) return false
        return normalImage == other.normalImage && pressedImage == other.pressedImage &&
            selectedImage == other.selectedImage && disabledImage == other.disabledImage &&
            fit == other.fit && alpha == other.alpha && scaleX == other.scaleX && scaleY == other.scaleY &&
            rotationDeg == other.rotationDeg && offsetX == other.offsetX && offsetY == other.offsetY &&
            tintColor == other.tintColor && fillColor == other.fillColor && visible == other.visible &&
            effectJson == other.effectJson && textStyle == other.textStyle && shapeStyle == other.shapeStyle &&
            backgroundOnly == other.backgroundOnly && spriteSheet == other.spriteSheet && lottie == other.lottie &&
            hideText == other.hideText
    }

    override fun hashCode(): Int {
        var r = patchFieldNames().hashCode()
        r = 31 * r + normalImage.hashCode(); r = 31 * r + pressedImage.hashCode()
        r = 31 * r + selectedImage.hashCode(); r = 31 * r + disabledImage.hashCode()
        r = 31 * r + fit.hashCode(); r = 31 * r + alpha.hashCode()
        r = 31 * r + scaleX.hashCode(); r = 31 * r + scaleY.hashCode()
        r = 31 * r + rotationDeg.hashCode(); r = 31 * r + offsetX.hashCode(); r = 31 * r + offsetY.hashCode()
        r = 31 * r + (tintColor ?: 0); r = 31 * r + (fillColor ?: 0)
        r = 31 * r + visible.hashCode(); r = 31 * r + effectJson.hashCode()
        r = 31 * r + (textStyle?.hashCode() ?: 0); r = 31 * r + (shapeStyle?.hashCode() ?: 0)
        r = 31 * r + backgroundOnly.hashCode()
        r = 31 * r + (spriteSheet?.hashCode() ?: 0); r = 31 * r + (lottie?.hashCode() ?: 0)
        r = 31 * r + hideText.hashCode()
        return r
    }

    companion object {
        fun fromJson(o: JSONObject?): UiVisualSpec {
            if (o == null) return UiVisualSpec()
            val legacyFull = o.has("normalImage") && o.has("pressedImage") && o.has("selectedImage") &&
                o.has("disabledImage") && o.has("fit") && o.has("alpha") && o.has("scaleX") &&
                o.has("scaleY") && o.has("rotationDeg") && o.has("offsetX") && o.has("offsetY") &&
                o.has("visible") && o.has("effectJson")
            val fields = LinkedHashSet<String>()
            fun mark(key: String, isDefault: Boolean) {
                if (!o.has(key)) return
                if (!legacyFull || !isDefault) fields.add(key)
            }
            fun hasValue(key: String): Boolean = o.has(key) && !o.isNull(key)
            val normalImage = o.optString("normalImage", "")
            val pressedImage = o.optString("pressedImage", "")
            val selectedImage = o.optString("selectedImage", "")
            val disabledImage = o.optString("disabledImage", "")
            val fit = runCatching { UiImageFit.valueOf(o.optString("fit", "FIT_CENTER")) }
                .getOrDefault(UiImageFit.FIT_CENTER)
            val alpha = if (hasValue("alpha")) o.optDouble("alpha", 1.0).toFloat() else 1f
            val scaleX = if (hasValue("scaleX")) o.optDouble("scaleX", 1.0).toFloat() else 1f
            val scaleY = if (hasValue("scaleY")) o.optDouble("scaleY", 1.0).toFloat() else 1f
            val rotationDeg = if (hasValue("rotationDeg")) o.optDouble("rotationDeg", 0.0).toFloat() else 0f
            val offsetX = if (hasValue("offsetX")) o.optDouble("offsetX", 0.0).toFloat() else 0f
            val offsetY = if (hasValue("offsetY")) o.optDouble("offsetY", 0.0).toFloat() else 0f
            val tint = if (hasValue("tintColor")) parseHexColor(o.optString("tintColor", "")) else null
            val fill = if (hasValue("fillColor")) parseHexColor(o.optString("fillColor", "")) else null
            val visible = if (hasValue("visible")) o.optBoolean("visible", true) else true
            val effectJson = o.optString("effectJson", "")
            val backgroundOnly = if (hasValue("backgroundOnly")) o.optBoolean("backgroundOnly", false) else false
            val textStyle = UiTextStyle.fromJson(o.optJSONObject("textStyle"))
            val shapeStyle = UiShapeStyle.fromJson(o.optJSONObject("shapeStyle"))
            val spriteSheet = UiSpriteSheetSpec.fromJson(o.optJSONObject("spriteSheet"))
            val lottie = UiLottieSpec.fromJson(o.optJSONObject("lottie"))
            val hideText = if (hasValue("hideText")) o.optBoolean("hideText", false) else false
            mark("normalImage", normalImage.isEmpty())
            mark("pressedImage", pressedImage.isEmpty())
            mark("selectedImage", selectedImage.isEmpty())
            mark("disabledImage", disabledImage.isEmpty())
            mark("fit", fit == UiImageFit.FIT_CENTER)
            mark("alpha", alpha == 1f)
            mark("scaleX", scaleX == 1f)
            mark("scaleY", scaleY == 1f)
            mark("rotationDeg", rotationDeg == 0f)
            mark("offsetX", offsetX == 0f)
            mark("offsetY", offsetY == 0f)
            if (o.has("tintColor")) {
                if (o.isNull("tintColor")) fields.add("tintColor")
                else mark("tintColor", tint == null)
            }
            if (o.has("fillColor")) {
                if (o.isNull("fillColor")) fields.add("fillColor")
                else mark("fillColor", fill == null)
            }
            mark("visible", visible)
            mark("effectJson", effectJson.isEmpty())
            if (o.has("textStyle")) {
                if (o.isNull("textStyle")) fields.add("textStyle") else if (textStyle != null) fields.add("textStyle")
            }
            if (o.has("shapeStyle")) {
                if (o.isNull("shapeStyle")) fields.add("shapeStyle") else if (shapeStyle != null) fields.add("shapeStyle")
            }
            if (o.has("backgroundOnly")) mark("backgroundOnly", !backgroundOnly)
            if (o.has("spriteSheet")) {
                if (o.isNull("spriteSheet")) fields.add("spriteSheet") else if (spriteSheet != null) fields.add("spriteSheet")
            }
            if (o.has("lottie")) {
                if (o.isNull("lottie")) fields.add("lottie") else if (lottie != null) fields.add("lottie")
            }
            if (o.has("hideText")) mark("hideText", !hideText)
            return UiVisualSpec(
                normalImage = normalImage,
                pressedImage = pressedImage,
                selectedImage = selectedImage,
                disabledImage = disabledImage,
                fit = fit,
                alpha = alpha,
                scaleX = scaleX,
                scaleY = scaleY,
                rotationDeg = rotationDeg,
                offsetX = offsetX,
                offsetY = offsetY,
                tintColor = tint,
                fillColor = fill,
                visible = visible,
                effectJson = effectJson,
                textStyle = textStyle,
                shapeStyle = shapeStyle,
                backgroundOnly = backgroundOnly,
                spriteSheet = spriteSheet,
                lottie = lottie,
                hideText = hideText,
                explicitFields = fields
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

/**
 * 某个用户布局/皮肤包对单个控件的**增量覆盖补丁**。
 *
 * - visual/hit 只保存显式/非默认字段（空 = 跟随 [UiControlDescriptor] 默认基线）；
 * - removed/hidden/zIndex/actionId/clickSound 也按“显式字段”合并，支持把字段清回默认；
 * - 旧版整份快照 JSON 在 fromJson 时自动迁移：旧默认值不再写死，App 默认皮肤/命中升级能进旧页面。
 */
data class UiControlOverride(
    val controlId: String,
    val removed: Boolean = false,
    val hidden: Boolean = false,
    val actionId: String? = null,
    val zIndex: Int = 0,
    val visual: UiVisualSpec = UiVisualSpec(),
    val hit: UiHitRegion = UiHitRegion(),
    /** 该控件专属点击音效路径；空=跟随 actionId/页面/全局默认。 */
    val clickSound: String = "",
    /** 显式设置过的覆盖字段名（用于在值等于默认时仍保留“清回默认/取消”的语义）。 */
    val explicitFields: Set<String> = emptySet()
) {
    /** 本覆盖作为增量补丁时实际涉及（非默认或显式设置）的字段名（不含 controlId）。 */
    fun patchFieldNames(): Set<String> {
        val out = LinkedHashSet<String>(explicitFields)
        if (removed) out.add("removed")
        if (hidden) out.add("hidden")
        if (actionId != null) out.add("actionId")
        if (zIndex != 0) out.add("zIndex")
        if (!visual.isPatchEmpty()) out.add("visual")
        if (!hit.isPatchEmpty()) out.add("hit")
        if (clickSound.isNotBlank()) out.add("clickSound")
        return out
    }

    fun isPatchEmpty(): Boolean = patchFieldNames().isEmpty()

    fun explicit(vararg names: String): UiControlOverride =
        copy(explicitFields = explicitFields + names.toList())

    /** 把本补丁叠加到已有覆盖 base 上（字段级合并；本补丁显式字段优先）。 */
    fun mergeOnto(base: UiControlOverride): UiControlOverride {
        val names = patchFieldNames()
        if (names.isEmpty()) return base
        val mergedVisual = if ("visual" in names) visual.applyPatchTo(base.visual) else base.visual
        val mergedHit = if ("hit" in names) hit.applyPatchTo(base.hit) else base.hit
        val mergedExplicit = LinkedHashSet(base.explicitFields)
        mergedExplicit.addAll(explicitFields)
        if ("visual" in names && visual.isPatchEmpty()) mergedExplicit.add("visual")
        if ("hit" in names && hit.isPatchEmpty()) mergedExplicit.add("hit")
        if ("actionId" in names && actionId == null) mergedExplicit.add("actionId")
        if ("clickSound" in names && clickSound.isEmpty()) mergedExplicit.add("clickSound")
        return UiControlOverride(
            controlId = controlId.ifBlank { base.controlId },
            removed = if ("removed" in names) removed else base.removed,
            hidden = if ("hidden" in names) hidden else base.hidden,
            actionId = if ("actionId" in names) actionId else base.actionId,
            zIndex = if ("zIndex" in names) zIndex else base.zIndex,
            visual = mergedVisual,
            hit = mergedHit,
            clickSound = if ("clickSound" in names) clickSound else base.clickSound,
            explicitFields = mergedExplicit
        )
    }

    /** 增量补丁 JSON：只写显式/非默认字段；空字段由默认基线提供。 */
    fun toJson(): JSONObject = JSONObject().apply {
        put("controlId", controlId)
        val names = patchFieldNames()
        if ("removed" in names) put("removed", removed)
        if ("hidden" in names) put("hidden", hidden)
        if ("actionId" in names) put("actionId", actionId ?: "")
        if ("zIndex" in names) put("zIndex", zIndex)
        if ("visual" in names) put("visual", visual.toPatchJson())
        if ("hit" in names) put("hit", hit.toPatchJson())
        if ("clickSound" in names) put("clickSound", clickSound)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is UiControlOverride) return false
        if (patchFieldNames() != other.patchFieldNames()) return false
        return controlId == other.controlId && removed == other.removed && hidden == other.hidden &&
            actionId == other.actionId && zIndex == other.zIndex && visual == other.visual &&
            hit == other.hit && clickSound == other.clickSound
    }

    override fun hashCode(): Int {
        var r = patchFieldNames().hashCode()
        r = 31 * r + controlId.hashCode(); r = 31 * r + removed.hashCode(); r = 31 * r + hidden.hashCode()
        r = 31 * r + (actionId?.hashCode() ?: 0); r = 31 * r + zIndex
        r = 31 * r + visual.hashCode(); r = 31 * r + hit.hashCode(); r = 31 * r + clickSound.hashCode()
        return r
    }

    companion object {
        fun fromJson(o: JSONObject): UiControlOverride {
            // 旧版 toJson 固定写满 controlId/removed/hidden/zIndex/visual/hit；检测到后按“默认值不写死”迁移。
            val legacySnapshot = o.has("removed") && o.has("hidden") && o.has("zIndex") &&
                o.has("visual") && o.has("hit")
            val fields = LinkedHashSet<String>()
            val removed = o.optBoolean("removed", false)
            val hidden = o.optBoolean("hidden", false)
            val zIndex = o.optInt("zIndex", 0)
            val visual = UiVisualSpec.fromJson(o.optJSONObject("visual"))
            val hit = UiHitRegion.fromJson(o.optJSONObject("hit"))
            val hasAction = o.has("actionId") && !o.isNull("actionId")
            val rawAction = if (hasAction) o.optString("actionId", "") else ""
            val actionId = rawAction.takeIf { it.isNotBlank() }
            val hasSound = o.has("clickSound") && !o.isNull("clickSound")
            val rawSound = if (hasSound) o.optString("clickSound", "") else ""
            val clickSound = rawSound
            if (!legacySnapshot) {
                if (o.has("removed") && !o.isNull("removed")) fields.add("removed")
                if (o.has("hidden") && !o.isNull("hidden")) fields.add("hidden")
                if (o.has("zIndex") && !o.isNull("zIndex")) fields.add("zIndex")
                if (hasAction) fields.add("actionId")
                if (hasSound) fields.add("clickSound")
            } else {
                if (removed) fields.add("removed")
                if (hidden) fields.add("hidden")
                if (zIndex != 0) fields.add("zIndex")
                if (actionId != null) fields.add("actionId")
                if (clickSound.isNotBlank()) fields.add("clickSound")
            }
            if (!visual.isPatchEmpty()) fields.add("visual")
            if (!hit.isPatchEmpty()) fields.add("hit")
            return UiControlOverride(
                controlId = o.optString("controlId", ""),
                removed = removed,
                hidden = hidden,
                actionId = actionId,
                zIndex = zIndex,
                visual = visual,
                hit = hit,
                clickSound = clickSound,
                explicitFields = fields
            )
        }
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

/** 默认值与用户覆盖补丁合并后的运行期解析结果（默认基线 + 增量覆盖 = 完整视觉/命中）。 */
class UiControlRegistry(
    val descriptors: Map<String, UiControlDescriptor> = emptyMap(),
    /** 保留全部覆盖（包括尚未登记的控件），避免旧 pack/弹窗/AI 覆盖在登记前被静默丢弃。 */
    val overrides: Map<String, UiControlOverride> = emptyMap()
) {
    fun descriptor(id: String): UiControlDescriptor? = descriptors[id]

    /** 合并后的完整外观：override 里没写的字段跟随 descriptor.defaultVisual。 */
    fun visual(id: String): UiVisualSpec? {
        val ov = overrides[id]
        if (ov?.removed == true || ov?.hidden == true) return null
        val desc = descriptors[id]
        if (ov == null) return desc?.defaultVisual
        val base = desc?.defaultVisual ?: UiVisualSpec()
        return ov.visual.applyPatchTo(base)
    }

    /** 合并后的完整判定区：override.hit 为空字段跟随 descriptor.defaultHit。 */
    fun hit(id: String): UiHitRegion? {
        val ov = overrides[id]
        if (ov?.removed == true || ov?.hidden == true) return null
        val desc = descriptors[id]
        if (ov == null) return desc?.defaultHit
        val base = desc?.defaultHit ?: UiHitRegion()
        return ov.hit.applyPatchTo(base)
    }

    fun actionId(id: String): String? =
        overrides[id]?.actionId ?: descriptors[id]?.actionId

    fun isRemoved(id: String): Boolean = overrides[id]?.removed == true

    fun isHidden(id: String): Boolean = overrides[id]?.hidden == true

    /** 冲突合并：descriptor 表不在这里变，只按字段叠加 override 补丁。 */
    fun apply(pack: UiPack): UiControlRegistry {
        val merged = LinkedHashMap(overrides)
        for ((id, patch) in pack.overrides) {
            val base = merged[id]
            merged[id] = if (base == null) patch else patch.mergeOnto(base)
        }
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

/**
 * 统一命中判定（core 与 Android 同一真相）。
 *
 * 坐标语义：x/y 是**控件本地坐标**（原点=控件左上，px）；判定区宽高 <= 0 时用控件当前宽高（x/y 归 0）。
 * 排序：zIndex 高 → 先；同 zIndex 按给定登记顺序。被 removed/hidden/禁用/NONE 的控件不参与。
 */
object UiControlHitTest {
    data class Candidate(
        val controlId: String,
        val hit: UiHitRegion,
        val zIndex: Int = 0,
        val order: Int = Int.MAX_VALUE
    )

    /** 补丁判定区 + 控件当前尺寸 → 生效判定区（宽/高 <= 0 = 沿用原控件尺寸）。 */
    fun effectiveHit(hit: UiHitRegion, viewWidth: Float, viewHeight: Float): UiHitRegion {
        if (hit.width > 0f && hit.height > 0f) return hit
        return UiHitRegion(
            kind = hit.kind,
            x = 0f,
            y = 0f,
            width = viewWidth.coerceAtLeast(0f),
            height = viewHeight.coerceAtLeast(0f),
            rotationDeg = hit.rotationDeg,
            points = hit.points,
            enabled = hit.enabled
        )
    }

    /** 单控件本地坐标命中（Android/桌面渲染后端共用）：x/y 为控件本地坐标，viewWidth/Height 为控件当前尺寸。 */
    fun containsLocal(hit: UiHitRegion, viewWidth: Float, viewHeight: Float, localX: Float, localY: Float): Boolean {
        val eff = effectiveHit(hit, viewWidth, viewHeight)
        return eff.enabled && eff.kind != UiHitKind.NONE && eff.contains(localX, localY)
    }

    /** 所有可参与命中的覆盖按 zIndex 高→低、同 z 按登记顺序排序（用于旁路层/点击音统一优先级）。 */
    fun orderedHitIds(registry: UiControlRegistry, order: Map<String, Int> = emptyMap()): List<String> {
        return registry.overrides.values.asSequence()
            .filter { !it.removed && !it.hidden && registry.descriptor(it.controlId)?.kind != UiControlKind.SURFACE }
            .sortedWith(compareByDescending<UiControlOverride> { it.zIndex }
                .thenBy { order[it.controlId] ?: Int.MAX_VALUE })
            .map { it.controlId }
            .toList()
    }

    /** 按优先级从候选里选第一个命中的控件（x/y 与候选 hit 处于同一本地坐标空间）。 */
    fun pick(x: Float, y: Float, candidates: Collection<Candidate>): String? {
        val sorted = candidates.asSequence()
            .filter { it.hit.enabled && it.hit.kind != UiHitKind.NONE && it.hit.width > 0f && it.hit.height > 0f }
            .sortedWith(compareByDescending<Candidate> { it.zIndex }.thenBy { it.order })
        for (c in sorted) {
            if (c.hit.contains(x, y)) return c.controlId
        }
        return null
    }

    /** 便捷重载：每个 override 自带完整判定区（纯 JVM 测试/离线校验用）。 */
    fun pick(
        x: Float,
        y: Float,
        overrides: Collection<UiControlOverride>,
        order: Map<String, Int> = emptyMap()
    ): String? {
        val candidates = overrides
            .filter { !it.removed && !it.hidden }
            .map { Candidate(it.controlId, it.hit, it.zIndex, order[it.controlId] ?: Int.MAX_VALUE) }
        return pick(x, y, candidates)
    }

    /** 表驱动重载：用 registry 合并后的完整命中区（x/y 为同一本地坐标空间）。 */
    fun pick(registry: UiControlRegistry, x: Float, y: Float, order: Map<String, Int> = emptyMap()): String? {
        val candidates = ArrayList<Candidate>()
        for ((i, entry) in registry.overrides.entries.withIndex()) {
            val ov = entry.value
            if (ov.removed || ov.hidden) continue
            if (registry.descriptor(ov.controlId)?.kind == UiControlKind.SURFACE) continue
            val hit = registry.hit(ov.controlId) ?: continue
            candidates.add(Candidate(ov.controlId, hit, ov.zIndex, order[ov.controlId] ?: i))
        }
        return pick(x, y, candidates)
    }
}
