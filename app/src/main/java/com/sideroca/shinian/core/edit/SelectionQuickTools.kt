package com.sideroca.shinian.core.edit

/**
 * 长按选区后「第一个面板」的常用三按钮解析（纯 JVM）：
 * - 用户显式配置的偏好优先（按配置顺序，最多 3 个）；
 * - 其余按工具使用频次从高到低补齐（同频次按默认顺序）；
 * - 仍不足 3 个时用合理默认（字距 / 字体 / 清理）补齐；
 * - 只允许编辑器面板里对选区有意义的工具，媒体插入等上下文工具不进入候选。
 */
object SelectionQuickTools {
    const val MAX_COUNT = 3

    /** 合理默认：替换原来固定的「字距/字体/搜索」。 */
    val DEFAULT_IDS: List<String> = listOf("char_spacing", "char_font", "cleanup")

    /** 可进入常用三按钮的候选工具（按面板常见顺序；不含插图/新页/翻页等上下文工具）。 */
    val ELIGIBLE_IDS: List<String> = listOf(
        "bold", "italic", "underline", "strike", "shadow",
        "color", "alpha", "font_size",
        "quote", "para_gap", "paper",
        "formula", "fold", "link", "divider", "indent",
        "cleanup", "char_spacing", "char_font"
    )

    fun eligibleSet(): Set<String> = ELIGIBLE_IDS.toHashSet()

    /**
     * 解析要显示的常用三按钮顺序。
     * @param usage 工具使用次数（toolId → count）
     * @param preferred 用户显式配置（按顺序；空 = 不强制）
     * @param availableIds 当前实际可用的工具 id（防旧配置引用已删除工具）
     */
    fun resolve(
        usage: Map<String, Int>,
        preferred: List<String>,
        availableIds: Set<String> = eligibleSet(),
        defaults: List<String> = DEFAULT_IDS
    ): List<String> {
        val allowed = availableIds.filterTo(LinkedHashSet()) { it in ELIGIBLE_IDS }
        if (allowed.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        fun add(id: String) {
            if (out.size >= MAX_COUNT) return
            if (id !in allowed) return
            if (out.contains(id)) return
            out.add(id)
        }
        for (id in preferred) add(id.trim())
        if (out.size < MAX_COUNT) {
            val ranked = allowed.sortedWith(
                compareByDescending<String> { usage[it] ?: 0 }
                    .thenBy { ELIGIBLE_IDS.indexOf(it).let { i -> if (i < 0) Int.MAX_VALUE else i } }
                    .thenBy { it }
            )
            for (id in ranked) {
                if ((usage[id] ?: 0) <= 0) break
                add(id)
                if (out.size >= MAX_COUNT) break
            }
        }
        for (id in defaults) {
            if (out.size >= MAX_COUNT) break
            add(id)
        }
        if (out.size < MAX_COUNT) {
            for (id in ELIGIBLE_IDS) {
                if (out.size >= MAX_COUNT) break
                add(id)
            }
        }
        return out
    }

    /** 解析持久化的使用次数（"id:count,id:count"，坏项忽略）。 */
    fun parseUsage(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        for (part in raw.split(',')) {
            val idx = part.lastIndexOf(':')
            if (idx <= 0 || idx >= part.length - 1) continue
            val id = part.substring(0, idx).trim()
            val n = part.substring(idx + 1).trim().toIntOrNull() ?: continue
            if (id.isNotEmpty() && n > 0) out[id] = (out[id] ?: 0) + n
        }
        return out
    }

    fun encodeUsage(usage: Map<String, Int>): String =
        usage.entries.filter { it.value > 0 }.joinToString(",") { "${it.key}:${it.value}" }

    /** 解析持久化的偏好顺序（逗号分隔，去重；不校验可用性）。 */
    fun parsePreferred(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    fun encodePreferred(ids: List<String>): String = ids.distinct().joinToString(",")
}
