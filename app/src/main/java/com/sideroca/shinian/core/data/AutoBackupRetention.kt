package com.sideroca.shinian.core.data

/** 自动备份保留策略（纯 JVM）：用户定稿“备份留一个就行”——最新一份永远保留，其余删除。 */
object AutoBackupRetention {
    const val KEEP_COUNT = 1
    const val MAX_TOTAL_BYTES = 64L * 1024L * 1024L

    /** sizesNewestFirst 按新→旧排列；返回需要保留的下标（升序）。 */
    fun keepIndexes(sizesNewestFirst: List<Long>): List<Int> {
        if (sizesNewestFirst.isEmpty()) return emptyList()
        val out = ArrayList<Int>()
        var total = 0L
        for (i in sizesNewestFirst.indices) {
            val size = sizesNewestFirst[i].coerceAtLeast(0L)
            val keep = i == 0 || (i < KEEP_COUNT && total + size <= MAX_TOTAL_BYTES)
            if (keep) {
                out.add(i)
                total += size
            }
        }
        return out
    }
}
