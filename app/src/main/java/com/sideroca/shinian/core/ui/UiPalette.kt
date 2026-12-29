package com.sideroca.shinian.core.ui

import org.json.JSONObject

/**
 * 夕汀 64 套配色的纯 JVM 模型：11 个语义槽 + 形状/质感 + 派生色。
 * 数值唯一来源是 assets/palettes.json；所有使用这套规范的软件共用同一份资产。
 */
data class UiPalette(
    val id: String,
    val name: String,
    val section: String = "",
    val sectionLabel: String = "",
    val isDark: Boolean = false,
    val group: String = "",
    val colors: Map<String, Int> = emptyMap(),
    val shape: Map<String, Float> = emptyMap(),
    val effects: Map<String, Boolean> = emptyMap(),
    val derived: Map<String, Int> = emptyMap(),
    val alphaClean: Boolean = false
) {
    fun color(slot: String, fallback: Int = 0xFF000000.toInt()): Int = colors[slot] ?: fallback
    fun shape(key: String, fallback: Float): Float = shape[key] ?: fallback
    fun effect(key: String, fallback: Boolean = false): Boolean = effects[key] ?: fallback
    fun derivedColor(key: String, fallback: Int? = null): Int? = derived[key] ?: fallback
}

object UiPaletteCodec {
    fun parse(jsonText: String): List<UiPalette> {
        val out = ArrayList<UiPalette>()
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("palettes") ?: return out
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val colors = HashMap<String, Int>()
            o.optJSONObject("colors")?.let { co ->
                for (k in co.keys()) parseColor(co.optString(k))?.let { colors[k] = it }
            }
            val shape = HashMap<String, Float>()
            o.optJSONObject("shape")?.let { sh ->
                for (k in sh.keys()) shape[k] = sh.optDouble(k, 0.0).toFloat()
            }
            val effects = HashMap<String, Boolean>()
            o.optJSONObject("effects")?.let { ef ->
                for (k in ef.keys()) effects[k] = ef.optBoolean(k, false)
            }
            val derived = HashMap<String, Int>()
            o.optJSONObject("derived")?.let { de ->
                for (k in de.keys()) parseColor(de.optString(k))?.let { derived[k] = it }
            }
            out.add(
                UiPalette(
                    id = o.optString("id", ""),
                    name = o.optString("name", ""),
                    section = o.optString("section", ""),
                    sectionLabel = o.optString("sectionLabel", ""),
                    isDark = o.optBoolean("isDark", false),
                    group = o.optString("group", ""),
                    colors = colors,
                    shape = shape,
                    effects = effects,
                    derived = derived,
                    alphaClean = o.optBoolean("alphaClean", false)
                )
            )
        }
        return out
    }

    fun parseColor(raw: String): Int? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        return try {
            when {
                t.startsWith("#") -> {
                    val h = t.substring(1)
                    when (h.length) {
                        6 -> (0xFF000000L or h.toLong(16)).toInt()
                        8 -> h.toLong(16).toInt()
                        else -> null
                    }
                }
                else -> t.toLongOrNull(16)?.toInt()
            }
        } catch (_: Throwable) {
            null
        }
    }
}
