package com.sideroca.shinian.core.paper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** 自动纸底壁纸采样缓存：同来源只采一次；切换壁纸/失败会刷新。 */
class AutoPaperCacheTest {
    private fun luma(v: Float) = PaperLumaImage(1, 1, floatArrayOf(v))

    @Test
    fun sameKeyReusesCachedLumaDifferentKeyResamples() {
        val cache = AutoPaperCache()
        var calls = 0
        val first = luma(0.2f)
        val got1 = cache.obtain("wall-a") { calls++; first }
        assertSame(first, got1)
        assertSame(first, cache.peek("wall-a"))
        assertNull(cache.peek("wall-b"))

        val got2 = cache.obtain("wall-a") { calls++; luma(0.9f) }
        assertSame(first, got2)
        assertEquals("同一壁纸来源不应重复采样", 1, calls)

        val second = luma(0.8f)
        val got3 = cache.obtain("wall-b") { calls++; second }
        assertSame(second, got3)
        assertEquals("切换壁纸后应重新采样", 2, calls)
        assertSame(second, cache.peek("wall-b"))
        assertNull(cache.peek("wall-a"))
    }

    @Test
    fun failedSampleClearsCacheAndAllowsRetry() {
        val cache = AutoPaperCache()
        var calls = 0
        val ok = luma(0.4f)
        assertSame(ok, cache.obtain("wall") { calls++; ok })
        assertEquals(1, calls)
        // 采样失败（文件消失/解码失败）→ 清掉旧缓存，不能把旧壁纸亮度沿用到新状态
        assertNull(cache.obtain("wall-x") { calls++; null })
        assertEquals(2, calls)
        assertNull(cache.luma)
        assertEquals("", cache.key)
        val retry = luma(0.6f)
        assertSame(retry, cache.obtain("wall-x") { calls++; retry })
        assertEquals(3, calls)
    }

    @Test
    fun putClearAndEmptyKeyBoundaries() {
        val cache = AutoPaperCache()
        val a = luma(0.1f)
        cache.put("k", a)
        assertSame(a, cache.peek("k"))
        assertNull(cache.peek(""))
        cache.clear()
        assertNull(cache.luma)
        assertEquals("", cache.key)
        // 空 key 不命中缓存，避免无来源时误用
        var calls = 0
        val b = luma(0.5f)
        assertSame(b, cache.obtain("") { calls++; b })
        assertEquals(1, calls)
        assertNull(cache.peek(""))
    }
}
