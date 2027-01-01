package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject

/** 页面树里一个标签页（用于 Tabs 节点）。 */
data class UiTabSpec(
    val id: String = "",
    val label: String = "",
    val children: List<UiNode> = emptyList()
)

/**
 * 页面结构与层级描述（页面本地语义，不绑定 Android View、不存屏幕像素）。
 * 阶段 B 可把同一份 PageSpec 交给 3D/其他渲染后端；阶段 A 先让设置页完全数据化。
 */
sealed class UiNode {
    data class Column(
        val id: String = "",
        val children: List<UiNode> = emptyList(),
        val spacingDp: Float = 6f,
        val paddingDp: Float = 0f,
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Row(
        val id: String = "",
        val children: List<UiNode> = emptyList(),
        val spacingDp: Float = 6f,
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Grid(
        val id: String = "",
        val columns: Int = 4,
        val children: List<UiNode> = emptyList(),
        val spacingDp: Float = 8f,
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Card(
        val id: String = "",
        val children: List<UiNode> = emptyList(),
        val collapsible: Boolean = false,
        val title: String = "",
        val paddingDp: Float = 12f,
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Section(
        val id: String = "",
        val title: String = "",
        val collapsible: Boolean = true,
        val defaultOpen: Boolean = true,
        val children: List<UiNode> = emptyList(),
        /** 可选稳定控件 id（分区容器可被 UiPack.overrides 改样式/可见性/命中区）。 */
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Tabs(
        val id: String = "",
        val tabs: List<UiTabSpec> = emptyList(),
        val defaultTab: Int = 0,
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Text(
        val id: String = "",
        val text: String = "",
        val style: String = "body", // title / subtitle / body / hint
        val textStyle: UiTextStyle? = null,
        /** 可选稳定控件 id：有值时渲染层打 tag，可按 UiPack.overrides 改文字样式/隐藏/命中区。 */
        val controlId: String = ""
    ) : UiNode()

    data class Slider(
        val id: String = "",
        val label: String = "",
        val desc: String = "",
        val actionId: String = "",
        val controlId: String = "",
        val min: Int = 0,
        val max: Int = 100,
        val value: Int = 0,
        val unit: String = "",
        /** 仅影响显示：显示值 = value * valueScale；存储/动作仍是原整数。 */
        val valueScale: Float = 1f,
        /** 显示小数位（valueScale != 1 时常用）；默认 0。 */
        val valueDecimals: Int = 0
    ) : UiNode()

    data class Switch(
        val id: String = "",
        val label: String = "",
        val desc: String = "",
        val actionId: String = "",
        val controlId: String = "",
        val checked: Boolean = false
    ) : UiNode()

    data class SearchField(
        val id: String = "",
        val hint: String = "",
        val actionId: String = "",
        val controlId: String = ""
    ) : UiNode()

    data class InputField(
        val id: String = "",
        val label: String = "",
        val value: String = "",
        val hint: String = "",
        val actionId: String = "",
        val controlId: String = "",
        val singleLine: Boolean = true
    ) : UiNode()

    data class ChoiceList(
        val id: String = "",
        val label: String = "",
        val items: List<String> = emptyList(),
        val selectedIndex: Int = -1,
        val actionId: String = "",
        val controlId: String = ""
    ) : UiNode()

    data class Condition(
        val id: String = "",
        val actionId: String = "",
        val whenSelected: Boolean = true,
        val children: List<UiNode> = emptyList(),
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Stack(
        val id: String = "",
        val children: List<UiNode> = emptyList(),
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    /** 通用外壳节点：给任意子树加背景/渐变/圆角/边框/阴影/内边距/透明度，不改子树节点类型。 */
    data class Styled(
        val id: String = "",
        val shapeStyle: UiShapeStyle? = null,
        val weight: Float? = null,
        val widthDp: Float? = null,
        val heightDp: Float? = null,
        val xDp: Float? = null,
        val yDp: Float? = null,
        /** 在 Stack/Free 父容器内按比例定位：0=左/上，0.5=居中，1=右/下 */
        val anchorX: Float? = null,
        val anchorY: Float? = null,
        val videoPath: String = "",
        val videoLoop: Boolean = true,
        val videoMuted: Boolean = true,
        val spriteSheet: UiSpriteSheetSpec? = null,
        val lottie: UiLottieSpec? = null,
        val children: List<UiNode> = emptyList(),
        /** 可选稳定控件 id：有值时渲染层打 tag，可按 UiPack.overrides 改外形/隐藏/命中区。 */
        val controlId: String = ""
    ) : UiNode()

    data class Free(
        val id: String = "",
        val children: List<UiNode> = emptyList(),
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class ActionRef(
        val id: String = "",
        val label: String = "",
        val desc: String = "",
        val actionId: String = "",
        val controlId: String = "",
        val style: String = "entry", // entry / button / primary / danger
        val enabled: Boolean = true,
        val textStyle: UiTextStyle? = null
    ) : UiNode()

    data class ControlRef(
        val id: String = "",
        val controlId: String = "",
        val label: String = ""
    ) : UiNode()

    /** 复杂原生区域（LookBar/编辑器等）作为可移动的槽，不让 PageSpec 重写这些内部逻辑。 */
    data class NativeSlot(
        val id: String = "",
        val slotId: String = "",
        val kind: String = ""
    ) : UiNode()

    /** 重复模板：首页卡片/列表项等动态内容用。 */
    data class Repeat(
        val id: String = "",
        val templateId: String = "",
        val count: Int = 0,
        val children: List<UiNode> = emptyList(),
        val controlId: String = "",
        val hidden: Boolean = false
    ) : UiNode()

    data class Spacer(val heightDp: Float = 8f) : UiNode()
    data class Divider(val id: String = "") : UiNode()

    /** 未知节点：保留类型名用于校验告警，渲染层显示占位，不再静默变成空容器。 */
    data class Unknown(val id: String = "", val type: String = "") : UiNode()
}

data class UiPageSpec(
    val pageId: String,
    val title: String = "",
    val version: Int = 1,
    val root: UiNode = UiNode.Column(),
    val meta: Map<String, String> = emptyMap(),
    val enterMotion: UiMotionSpec? = null,
    val transition: UiTransitionSpec? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pageId", pageId)
        put("title", title)
        put("version", version)
        put("root", UiPageCodec.nodeToJson(root))
        put("meta", JSONObject().apply { for ((k, v) in meta) put(k, v) })
        enterMotion?.let { put("enterMotion", it.toJson()) }
        transition?.let { put("transition", it.toJson()) }
    }

    companion object {
        fun fromJson(o: JSONObject): UiPageSpec {
            val meta = LinkedHashMap<String, String>()
            o.optJSONObject("meta")?.let { m -> for (k in m.keys()) metadataPut(meta, k, m.optString(k, "")) }
            return UiPageSpec(
                pageId = o.optString("pageId", ""),
                title = o.optString("title", ""),
                version = o.optInt("version", 1),
                root = UiPageCodec.nodeFromJson(o.optJSONObject("root")),
                meta = meta,
                enterMotion = o.optJSONObject("enterMotion")?.let { UiMotionSpec.fromJson(it) },
                transition = o.optJSONObject("transition")?.let { UiTransitionSpec.fromJson(it) }
            )
        }

        private fun metadataPut(map: MutableMap<String, String>, k: String, v: String) { map[k] = v }
    }
}

object UiPageCodec {
    fun nodeToJson(n: UiNode): JSONObject = JSONObject().apply {
        when (n) {
            is UiNode.Column -> {
                put("type", "Column"); put("id", n.id); put("spacingDp", n.spacingDp.toDouble()); put("paddingDp", n.paddingDp.toDouble())
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
                put("children", childrenToJson(n.children))
            }
            is UiNode.Row -> {
                put("type", "Row"); put("id", n.id); put("spacingDp", n.spacingDp.toDouble()); put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
            }
            is UiNode.Grid -> {
                put("type", "Grid"); put("id", n.id); put("columns", n.columns); put("spacingDp", n.spacingDp.toDouble())
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
                put("children", childrenToJson(n.children))
            }
            is UiNode.Card -> {
                put("type", "Card"); put("id", n.id); put("title", n.title); put("collapsible", n.collapsible)
                put("paddingDp", n.paddingDp.toDouble()); put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
            }
            is UiNode.Section -> {
                put("type", "Section"); put("id", n.id); put("title", n.title); put("collapsible", n.collapsible)
                put("defaultOpen", n.defaultOpen); put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
            }
            is UiNode.Tabs -> {
                put("type", "Tabs"); put("id", n.id); put("defaultTab", n.defaultTab)
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
                put("tabs", JSONArray().apply {
                    for (t in n.tabs) put(JSONObject().apply {
                        put("id", t.id); put("label", t.label); put("children", childrenToJson(t.children))
                    })
                })
            }
            is UiNode.Text -> {
                put("type", "Text"); put("id", n.id); put("text", n.text); put("style", n.style)
                n.textStyle?.let { put("textStyle", it.toJson()) }
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
            }
            is UiNode.Slider -> {
                put("type", "Slider"); put("id", n.id); put("label", n.label); put("desc", n.desc)
                put("actionId", n.actionId); put("controlId", n.controlId)
                put("min", n.min); put("max", n.max); put("value", n.value); put("unit", n.unit)
                if (n.valueScale.isFinite() && n.valueScale != 1f) put("valueScale", n.valueScale.toDouble())
                if (n.valueDecimals != 0) put("valueDecimals", n.valueDecimals)
            }
            is UiNode.Switch -> {
                put("type", "Switch"); put("id", n.id); put("label", n.label); put("desc", n.desc)
                put("actionId", n.actionId); put("controlId", n.controlId); put("checked", n.checked)
            }
            is UiNode.SearchField -> {
                put("type", "SearchField"); put("id", n.id); put("hint", n.hint)
                put("actionId", n.actionId); put("controlId", n.controlId)
            }
            is UiNode.InputField -> {
                put("type", "InputField"); put("id", n.id); put("label", n.label); put("value", n.value)
                put("hint", n.hint); put("actionId", n.actionId); put("controlId", n.controlId)
                put("singleLine", n.singleLine)
            }
            is UiNode.ChoiceList -> {
                put("type", "ChoiceList"); put("id", n.id); put("label", n.label)
                put("items", JSONArray().apply { for (s in n.items) put(s) })
                put("selectedIndex", n.selectedIndex); put("actionId", n.actionId); put("controlId", n.controlId)
            }
            is UiNode.Condition -> {
                put("type", "Condition"); put("id", n.id); put("actionId", n.actionId)
                put("whenSelected", n.whenSelected); put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
            }
            is UiNode.Stack -> {
                put("type", "Stack"); put("id", n.id); put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
            }
            is UiNode.Styled -> {
                put("type", "Styled"); put("id", n.id)
                n.shapeStyle?.let { put("shapeStyle", it.toJson()) }
                n.weight?.let { put("weight", it.toDouble()) }
                n.widthDp?.let { put("widthDp", it.toDouble()) }
                n.heightDp?.let { put("heightDp", it.toDouble()) }
                n.xDp?.let { put("xDp", it.toDouble()) }
                n.yDp?.let { put("yDp", it.toDouble()) }
                n.anchorX?.let { put("anchorX", it.toDouble()) }
                n.anchorY?.let { put("anchorY", it.toDouble()) }
                if (n.videoPath.isNotBlank()) {
                    put("videoPath", n.videoPath)
                    put("videoLoop", n.videoLoop)
                    put("videoMuted", n.videoMuted)
                }
                n.spriteSheet?.let { put("spriteSheet", it.toJson()) }
                n.lottie?.let { put("lottie", it.toJson()) }
                put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
            }
            is UiNode.Free -> {
                put("type", "Free"); put("id", n.id); put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
            }
            is UiNode.ActionRef -> {
                put("type", "ActionRef"); put("id", n.id); put("label", n.label); put("desc", n.desc)
                put("actionId", n.actionId); put("controlId", n.controlId); put("style", n.style); put("enabled", n.enabled)
                n.textStyle?.let { put("textStyle", it.toJson()) }
            }
            is UiNode.ControlRef -> {
                put("type", "ControlRef"); put("id", n.id); put("controlId", n.controlId); put("label", n.label)
            }
            is UiNode.NativeSlot -> {
                put("type", "NativeSlot"); put("id", n.id); put("slotId", n.slotId); put("kind", n.kind)
            }
            is UiNode.Repeat -> {
                put("type", "Repeat"); put("id", n.id); put("templateId", n.templateId); put("count", n.count)
                put("children", childrenToJson(n.children))
                if (n.controlId.isNotBlank()) put("controlId", n.controlId)
                if (n.hidden) put("hidden", true)
            }
            is UiNode.Spacer -> {
                put("type", "Spacer"); put("heightDp", n.heightDp.toDouble())
            }
            is UiNode.Divider -> {
                put("type", "Divider"); put("id", n.id)
            }
            is UiNode.Unknown -> {
                put("type", n.type.ifBlank { "Unknown" }); put("id", n.id); put("_unknown", true)
            }
        }
    }

    fun nodeFromJson(o: JSONObject?): UiNode {
        if (o == null) return UiNode.Column()
        return when (o.optString("type", "Column")) {
            "Column" -> UiNode.Column(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optDouble("spacingDp", 6.0).toFloat(), o.optDouble("paddingDp", 0.0).toFloat(),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Row" -> UiNode.Row(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optDouble("spacingDp", 6.0).toFloat(),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Grid" -> UiNode.Grid(
                o.optString("id", ""), o.optInt("columns", 4), childrenFromJson(o.optJSONArray("children")),
                o.optDouble("spacingDp", 8.0).toFloat(),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Card" -> UiNode.Card(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optBoolean("collapsible", false), o.optString("title", ""),
                o.optDouble("paddingDp", 12.0).toFloat(),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Section" -> UiNode.Section(
                o.optString("id", ""), o.optString("title", ""), o.optBoolean("collapsible", true),
                o.optBoolean("defaultOpen", true), childrenFromJson(o.optJSONArray("children")),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Tabs" -> {
                val tabs = ArrayList<UiTabSpec>()
                val arr = o.optJSONArray("tabs") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val t = arr.optJSONObject(i) ?: continue
                    tabs.add(UiTabSpec(t.optString("id", ""), t.optString("label", ""), childrenFromJson(t.optJSONArray("children"))))
                }
                UiNode.Tabs(
                    o.optString("id", ""), tabs, o.optInt("defaultTab", 0),
                    o.optString("controlId", ""), o.optBoolean("hidden", false)
                )
            }
            "Text" -> UiNode.Text(
                o.optString("id", ""), o.optString("text", ""), o.optString("style", "body"),
                UiTextStyle.fromJson(o.optJSONObject("textStyle")),
                o.optString("controlId", "")
            )
            "Slider" -> UiNode.Slider(
                o.optString("id", ""), o.optString("label", ""), o.optString("desc", ""),
                o.optString("actionId", ""), o.optString("controlId", ""),
                o.optInt("min", 0), o.optInt("max", 100), o.optInt("value", 0), o.optString("unit", ""),
                o.optDouble("valueScale", 1.0).toFloat(),
                o.optInt("valueDecimals", 0)
            )
            "Switch" -> UiNode.Switch(
                o.optString("id", ""), o.optString("label", ""), o.optString("desc", ""),
                o.optString("actionId", ""), o.optString("controlId", ""), o.optBoolean("checked", false)
            )
            "SearchField" -> UiNode.SearchField(
                o.optString("id", ""), o.optString("hint", ""),
                o.optString("actionId", ""), o.optString("controlId", "")
            )
            "InputField" -> UiNode.InputField(
                o.optString("id", ""), o.optString("label", ""), o.optString("value", ""),
                o.optString("hint", ""), o.optString("actionId", ""), o.optString("controlId", ""),
                o.optBoolean("singleLine", true)
            )
            "ChoiceList" -> {
                val arr = o.optJSONArray("items") ?: JSONArray()
                val items = ArrayList<String>()
                for (i in 0 until arr.length()) items.add(arr.optString(i, ""))
                UiNode.ChoiceList(
                    o.optString("id", ""), o.optString("label", ""), items,
                    o.optInt("selectedIndex", -1), o.optString("actionId", ""), o.optString("controlId", "")
                )
            }
            "Condition" -> UiNode.Condition(
                o.optString("id", ""), o.optString("actionId", ""),
                o.optBoolean("whenSelected", true), childrenFromJson(o.optJSONArray("children")),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Stack" -> UiNode.Stack(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Free" -> UiNode.Free(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Styled" -> UiNode.Styled(
                o.optString("id", ""),
                UiShapeStyle.fromJson(o.optJSONObject("shapeStyle")),
                if (o.has("weight") && !o.isNull("weight")) o.optDouble("weight", 1.0).toFloat() else null,
                if (o.has("widthDp") && !o.isNull("widthDp")) o.optDouble("widthDp", 0.0).toFloat() else null,
                if (o.has("heightDp") && !o.isNull("heightDp")) o.optDouble("heightDp", 0.0).toFloat() else null,
                if (o.has("xDp") && !o.isNull("xDp")) o.optDouble("xDp", 0.0).toFloat() else null,
                if (o.has("yDp") && !o.isNull("yDp")) o.optDouble("yDp", 0.0).toFloat() else null,
                if (o.has("anchorX") && !o.isNull("anchorX")) o.optDouble("anchorX", 0.0).toFloat() else null,
                if (o.has("anchorY") && !o.isNull("anchorY")) o.optDouble("anchorY", 0.0).toFloat() else null,
                o.optString("videoPath", ""),
                o.optBoolean("videoLoop", true),
                o.optBoolean("videoMuted", true),
                UiSpriteSheetSpec.fromJson(o.optJSONObject("spriteSheet")),
                UiLottieSpec.fromJson(o.optJSONObject("lottie")),
                childrenFromJson(o.optJSONArray("children")),
                o.optString("controlId", "")
            )
            "ActionRef" -> UiNode.ActionRef(
                o.optString("id", ""), o.optString("label", ""), o.optString("desc", ""),
                o.optString("actionId", ""), o.optString("controlId", ""), o.optString("style", "entry"),
                o.optBoolean("enabled", true),
                UiTextStyle.fromJson(o.optJSONObject("textStyle"))
            )
            "ControlRef" -> UiNode.ControlRef(o.optString("id", ""), o.optString("controlId", ""), o.optString("label", ""))
            "NativeSlot" -> UiNode.NativeSlot(o.optString("id", ""), o.optString("slotId", ""), o.optString("kind", ""))
            "Repeat" -> UiNode.Repeat(
                o.optString("id", ""), o.optString("templateId", ""), o.optInt("count", 0),
                childrenFromJson(o.optJSONArray("children")),
                o.optString("controlId", ""), o.optBoolean("hidden", false)
            )
            "Spacer" -> UiNode.Spacer(o.optDouble("heightDp", 8.0).toFloat())
            "Divider" -> UiNode.Divider(o.optString("id", ""))
            else -> UiNode.Unknown(o.optString("id", ""), o.optString("type", "Unknown"))
        }
    }

    private fun childrenToJson(list: List<UiNode>): JSONArray =
        JSONArray().apply { for (n in list) put(nodeToJson(n)) }

    private fun childrenFromJson(arr: JSONArray?): List<UiNode> {
        if (arr == null) return emptyList()
        val out = ArrayList<UiNode>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(nodeFromJson(o))
        }
        return out
    }
}
