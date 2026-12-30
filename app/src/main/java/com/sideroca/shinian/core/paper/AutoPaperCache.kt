package com.sideroca.shinian.core.paper

/**
 * 自动可读性纸底的壁纸亮度采样缓存（纯 JVM，便于测试）：
 * - 同一来源 key（壁纸路径/尺寸/mtime 或 bitmap/drawable/solid 标识）只采样一次；
 * - 来源变化（切换壁纸/纸色/背景图）时 key 不同 → 重新采样；
 * - 采样失败会清空缓存，避免旧壁纸的亮度图被新壁纸误用。
 */
class AutoPaperCache {
    var luma: PaperLumaImage? = null
        private set
    var key: String = ""
        private set

    /** 不触发采样，只取已缓存项。 */
    fun peek(sourceKey: String): PaperLumaImage? =
        if (sourceKey.isNotEmpty() && key == sourceKey) luma else null

    fun put(sourceKey: String, value: PaperLumaImage) {
        key = sourceKey
        luma = value
    }

    fun clear() {
        key = ""
        luma = null
    }

    /** 同步取缓存或调用 [sample]；失败清空并返回 null。 */
    fun obtain(sourceKey: String, sample: () -> PaperLumaImage?): PaperLumaImage? {
        peek(sourceKey)?.let { return it }
        val fresh = sample()
        if (fresh != null) {
            put(sourceKey, fresh)
            return fresh
        }
        clear()
        return null
    }
}
