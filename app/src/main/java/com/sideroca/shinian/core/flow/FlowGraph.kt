package com.sideroca.shinian.core.flow

/** 手画区域排序/连接图：顺序是唯一流动真相；显式 nextIds 优先于 order 串联，必须无环。 */
object FlowGraph {
    data class Resolved(val sequences: List<List<FlowRegion>>, val errors: List<String>)

    fun resolve(regions: List<FlowRegion>): Resolved {
        val errors = ArrayList<String>()
        val byId = LinkedHashMap<String, FlowRegion>()
        for (r in regions) {
            if (byId.containsKey(r.id)) errors.add("重复区域 id: ${r.id}")
            byId[r.id] = r
            FlowRegionGeometry.sanitize(r)?.let { } ?: errors.add("区域几何非法: ${r.id}")
        }
        // 校验链接目标存在 + 环检测
        for (r in regions) {
            for (n in r.nextIds) {
                if (!byId.containsKey(n)) errors.add("区域 ${r.id} 指向不存在的 nextId: $n")
                if (n == r.id) errors.add("区域 ${r.id} 自环")
            }
        }
        val visit = HashMap<String, Int>()
        fun dfs(id: String): Boolean {
            when (visit[id]) {
                1 -> return false
                2 -> return true
            }
            visit[id] = 1
            for (n in byId[id]?.nextIds.orEmpty()) {
                if (byId.containsKey(n) && !dfs(n)) return false
            }
            visit[id] = 2
            return true
        }
        for (r in regions) if (!dfs(r.id)) { errors.add("区域连接存在环: ${r.id}"); break }

        val sequences = ArrayList<List<FlowRegion>>()
        val used = HashSet<String>()
        val ordered = regions.sortedWith(compareBy<FlowRegion>({ it.order }, { it.id }))
        // 先处理显式链接链（起点 = 没有其他区域指向它、且自己/链路是 CHAINED）
        val incoming = HashSet<String>()
        for (r in regions) for (n in r.nextIds) incoming.add(n)
        for (r in ordered) {
            if (r.mode != FlowRegionMode.CHAINED) continue
            if (r.id in used || r.id in incoming) continue
            val seq = ArrayList<FlowRegion>()
            var cur: FlowRegion? = r
            val seen = HashSet<String>()
            while (cur != null && seen.add(cur.id)) {
                seq.add(cur); used.add(cur.id)
                val n = when {
                    cur.nextIds.isNotEmpty() -> cur.nextIds.firstOrNull()
                    else -> ordered.firstOrNull { it.mode == FlowRegionMode.CHAINED && it.id !in used && it.order > cur!!.order }?.id
                }
                cur = n?.let { byId[it] }
            }
            if (seq.isNotEmpty()) sequences.add(seq)
        }
        // 剩余 CHAINED 区域按 order 串成一条（如果存在）
        val remainingChained = ordered.filter { it.mode == FlowRegionMode.CHAINED && it.id !in used }
        if (remainingChained.isNotEmpty()) {
            sequences.add(remainingChained); remainingChained.forEach { used.add(it.id) }
        }
        // 独立区域各自一条序列
        for (r in ordered) {
            if (r.id !in used) {
                sequences.add(listOf(r)); used.add(r.id)
            }
        }
        return Resolved(sequences.sortedBy { it.firstOrNull()?.order ?: Int.MAX_VALUE }, errors)
    }
}
