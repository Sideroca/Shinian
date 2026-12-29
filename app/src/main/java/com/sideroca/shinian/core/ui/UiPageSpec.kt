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
        val paddingDp: Float = 0f
    ) : UiNode()

    data class Row(
        val id: String = "",
        val children: List<UiNode> = emptyList(),
        val spacingDp: Float = 6f
    ) : UiNode()

    data class Grid(
        val id: String = "",
        val columns: Int = 4,
        val children: List<UiNode> = emptyList(),
        val spacingDp: Float = 8f
    ) : UiNode()

    data class Card(
        val id: String = "",
        val children: List<UiNode> = emptyList(),
        val collapsible: Boolean = false,
        val title: String = "",
        val paddingDp: Float = 12f
    ) : UiNode()

    data class Section(
        val id: String = "",
        val title: String = "",
        val collapsible: Boolean = true,
        val defaultOpen: Boolean = true,
        val children: List<UiNode> = emptyList()
    ) : UiNode()

    data class Tabs(
        val id: String = "",
        val tabs: List<UiTabSpec> = emptyList(),
        val defaultTab: Int = 0
    ) : UiNode()

    data class Text(
        val id: String = "",
        val text: String = "",
        val style: String = "body" // title / subtitle / body / hint
    ) : UiNode()

    data class ActionRef(
        val id: String = "",
        val label: String = "",
        val desc: String = "",
        val actionId: String = "",
        val controlId: String = "",
        val style: String = "entry", // entry / button / primary / danger
        val enabled: Boolean = true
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
        val children: List<UiNode> = emptyList()
    ) : UiNode()

    data class Spacer(val heightDp: Float = 8f) : UiNode()
    data class Divider(val id: String = "") : UiNode()
}

data class UiPageSpec(
    val pageId: String,
    val title: String = "",
    val version: Int = 1,
    val root: UiNode = UiNode.Column(),
    val meta: Map<String, String> = emptyMap()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("pageId", pageId)
        put("title", title)
        put("version", version)
        put("root", UiPageCodec.nodeToJson(root))
        put("meta", JSONObject().apply { for ((k, v) in meta) put(k, v) })
    }

    companion object {
        fun fromJson(o: JSONObject): UiPageSpec {
            val meta = LinkedHashMap<String, String>()
            o.optJSONObject("meta")?.let { m -> for (k in m.keys()) meta[k] = m.optString(k, "") }
            return UiPageSpec(
                pageId = o.optString("pageId", ""),
                title = o.optString("title", ""),
                version = o.optInt("version", 1),
                root = UiPageCodec.nodeFromJson(o.optJSONObject("root")),
                meta = meta
            )
        }
    }
}

object UiPageCodec {
    fun nodeToJson(n: UiNode): JSONObject = JSONObject().apply {
        when (n) {
            is UiNode.Column -> {
                put("type", "Column"); put("id", n.id); put("spacingDp", n.spacingDp.toDouble()); put("paddingDp", n.paddingDp.toDouble())
                put("children", childrenToJson(n.children))
            }
            is UiNode.Row -> {
                put("type", "Row"); put("id", n.id); put("spacingDp", n.spacingDp.toDouble()); put("children", childrenToJson(n.children))
            }
            is UiNode.Grid -> {
                put("type", "Grid"); put("id", n.id); put("columns", n.columns); put("spacingDp", n.spacingDp.toDouble())
                put("children", childrenToJson(n.children))
            }
            is UiNode.Card -> {
                put("type", "Card"); put("id", n.id); put("title", n.title); put("collapsible", n.collapsible)
                put("paddingDp", n.paddingDp.toDouble()); put("children", childrenToJson(n.children))
            }
            is UiNode.Section -> {
                put("type", "Section"); put("id", n.id); put("title", n.title); put("collapsible", n.collapsible)
                put("defaultOpen", n.defaultOpen); put("children", childrenToJson(n.children))
            }
            is UiNode.Tabs -> {
                put("type", "Tabs"); put("id", n.id); put("defaultTab", n.defaultTab)
                put("tabs", JSONArray().apply {
                    for (t in n.tabs) put(JSONObject().apply {
                        put("id", t.id); put("label", t.label); put("children", childrenToJson(t.children))
                    })
                })
            }
            is UiNode.Text -> {
                put("type", "Text"); put("id", n.id); put("text", n.text); put("style", n.style)
            }
            is UiNode.ActionRef -> {
                put("type", "ActionRef"); put("id", n.id); put("label", n.label); put("desc", n.desc)
                put("actionId", n.actionId); put("controlId", n.controlId); put("style", n.style); put("enabled", n.enabled)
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
            }
            is UiNode.Spacer -> {
                put("type", "Spacer"); put("heightDp", n.heightDp.toDouble())
            }
            is UiNode.Divider -> {
                put("type", "Divider"); put("id", n.id)
            }
        }
    }

    fun nodeFromJson(o: JSONObject?): UiNode {
        if (o == null) return UiNode.Column()
        return when (o.optString("type", "Column")) {
            "Column" -> UiNode.Column(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optDouble("spacingDp", 6.0).toFloat(), o.optDouble("paddingDp", 0.0).toFloat()
            )
            "Row" -> UiNode.Row(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optDouble("spacingDp", 6.0).toFloat()
            )
            "Grid" -> UiNode.Grid(
                o.optString("id", ""), o.optInt("columns", 4), childrenFromJson(o.optJSONArray("children")),
                o.optDouble("spacingDp", 8.0).toFloat()
            )
            "Card" -> UiNode.Card(
                o.optString("id", ""), childrenFromJson(o.optJSONArray("children")),
                o.optBoolean("collapsible", false), o.optString("title", ""),
                o.optDouble("paddingDp", 12.0).toFloat()
            )
            "Section" -> UiNode.Section(
                o.optString("id", ""), o.optString("title", ""), o.optBoolean("collapsible", true),
                o.optBoolean("defaultOpen", true), childrenFromJson(o.optJSONArray("children"))
            )
            "Tabs" -> {
                val tabs = ArrayList<UiTabSpec>()
                val arr = o.optJSONArray("tabs") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val t = arr.optJSONObject(i) ?: continue
                    tabs.add(UiTabSpec(t.optString("id", ""), t.optString("label", ""), childrenFromJson(t.optJSONArray("children"))))
                }
                UiNode.Tabs(o.optString("id", ""), tabs, o.optInt("defaultTab", 0))
            }
            "Text" -> UiNode.Text(o.optString("id", ""), o.optString("text", ""), o.optString("style", "body"))
            "ActionRef" -> UiNode.ActionRef(
                o.optString("id", ""), o.optString("label", ""), o.optString("desc", ""),
                o.optString("actionId", ""), o.optString("controlId", ""), o.optString("style", "entry"),
                o.optBoolean("enabled", true)
            )
            "ControlRef" -> UiNode.ControlRef(o.optString("id", ""), o.optString("controlId", ""), o.optString("label", ""))
            "NativeSlot" -> UiNode.NativeSlot(o.optString("id", ""), o.optString("slotId", ""), o.optString("kind", ""))
            "Repeat" -> UiNode.Repeat(
                o.optString("id", ""), o.optString("templateId", ""), o.optInt("count", 0),
                childrenFromJson(o.optJSONArray("children"))
            )
            "Spacer" -> UiNode.Spacer(o.optDouble("heightDp", 8.0).toFloat())
            "Divider" -> UiNode.Divider(o.optString("id", ""))
            else -> UiNode.Column() // 未知节点安全降级为空容器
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
