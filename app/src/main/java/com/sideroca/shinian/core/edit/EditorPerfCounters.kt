package com.sideroca.shinian.core.edit

/**
 * 编辑器轻量性能计数（默认关闭，零日志/零 UI）。
 * 用于确定性回归：layout/draw 次数、测量缓存命中、样式查询次数、requestLayout/整页缓存命中。
 * 只应在主线程/单线程测试里使用；enabled=false 时仅一次 volatile 读，几乎零开销。
 */
object EditorPerfCounters {
    @Volatile
    var enabled: Boolean = false

    var layoutCalls: Long = 0L
    var layoutNanos: Long = 0L
    var drawCalls: Long = 0L
    var drawNanos: Long = 0L
    var styleLookups: Long = 0L
    var measureCalls: Long = 0L
    var measureHits: Long = 0L
    var measureMisses: Long = 0L
    var baseMeasureHits: Long = 0L
    var baseMeasureMisses: Long = 0L
    var requestLayoutCalls: Long = 0L
    var requestLayoutSkipped: Long = 0L
    var pictureCacheHits: Long = 0L
    var pictureCacheMisses: Long = 0L
    var chromeOnlyInvalidates: Long = 0L

    fun reset() {
        layoutCalls = 0L; layoutNanos = 0L
        drawCalls = 0L; drawNanos = 0L
        styleLookups = 0L
        measureCalls = 0L; measureHits = 0L; measureMisses = 0L
        baseMeasureHits = 0L; baseMeasureMisses = 0L
        requestLayoutCalls = 0L; requestLayoutSkipped = 0L
        pictureCacheHits = 0L; pictureCacheMisses = 0L
        chromeOnlyInvalidates = 0L
    }

    data class Snapshot(
        val layoutCalls: Long,
        val layoutNanos: Long,
        val drawCalls: Long,
        val drawNanos: Long,
        val styleLookups: Long,
        val measureCalls: Long,
        val measureHits: Long,
        val measureMisses: Long,
        val baseMeasureHits: Long,
        val baseMeasureMisses: Long,
        val requestLayoutCalls: Long,
        val requestLayoutSkipped: Long,
        val pictureCacheHits: Long,
        val pictureCacheMisses: Long,
        val chromeOnlyInvalidates: Long
    )

    fun snapshot(): Snapshot = Snapshot(
        layoutCalls, layoutNanos, drawCalls, drawNanos, styleLookups,
        measureCalls, measureHits, measureMisses, baseMeasureHits, baseMeasureMisses,
        requestLayoutCalls, requestLayoutSkipped, pictureCacheHits, pictureCacheMisses,
        chromeOnlyInvalidates
    )
}
