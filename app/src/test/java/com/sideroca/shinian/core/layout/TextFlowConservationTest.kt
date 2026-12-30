package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamHome
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 文字流第二刀：无限 y / 旧 home 兼容 / 任何文字都不能悬空不画（内容守恒）。 */
class TextFlowConservationTest {

    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )
    private val measurer = M()

    private fun assertAllTextCovered(article: Article, page: PageLayoutResult) {
        for ((id, b) in article.blocks) {
            if (b !is TextBlock) continue
            val len = b.text.length
            if (len == 0) continue
            val intervals = page.streams.asSequence().flatMap { it.lines.asSequence() }
                .filter { it.blockId == id && it.endOffset > it.startOffset }
                .map { it.startOffset.coerceIn(0, len) to it.endOffset.coerceIn(0, len) }
                .toList()
            for (i in 0 until len) {
                val ch = b.text[i]
                if (ch == '\n' || ch == '\r') continue // 换行不是可见字形
                val covered = intervals.any { i >= it.first && i < it.second }
                assertTrue("块 ${id.value} 的第 $i 个字符没有被排版（会被静默不画）", covered)
            }
        }
    }

    @Test
    fun legacyFiniteHomeDoesNotTruncateTextAnymore() {
        // 旧数据：右侧窄列的 home 只有 0..80 高；文字很长。旧代码只排得下几行，剩下 pending 不画。
        val b = BlockId("b")
        val text = "a".repeat(120)
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text)),
            logicalOrder = listOf(b),
            streams = listOf(
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(b),
                    StreamHome(205f, 300f, 0f, 80f))
            ),
            mediaPlacements = emptyMap()
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        assertAllTextCovered(article, page)
        val lines = page.streams.flatMap { it.lines }.filter { it.blockId == b }
        assertTrue(lines.size > 6)
        assertTrue("应排到旧 home.y1=80 以下", lines.last().bottom > 80f)
        assertTrue(page.issues.toString(), page.issues.none { it.contains("放不下") })
    }

    @Test
    fun deletingMediaDoesNotHideTextPinnedInLegacyHomeBox() {
        val b = BlockId("b"); val m = BlockId("m")
        val text = "a".repeat(200)
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, text), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(b, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 150f, 0f, 100f, 80f))
        )
        val s = EditorSession(article, CaretPosition(0, StreamId("main"), b, 0))
        s.layout(cfg, measurer)
        // 建立 home 后删除唯一媒体：旧实现会把流钉在左侧窄列（只到 y=80）→ 大半文字消失
        assertTrue(s.deleteMediaBlock(m))
        val page = s.layout(cfg, measurer)
        assertAllTextCovered(s.article, page)
        assertTrue(page.issues.toString(), page.issues.none { it.contains("放不下") })
    }

    @Test
    fun longTextAroundMediaIsFullyCovered() {
        // 中间媒体 + 左侧长文：文字应继续排到媒体下方整行区，任何一个字都不能丢
        val b = BlockId("b"); val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "a".repeat(200)), m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(b, m),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))
            ),
            mediaPlacements = mapOf(m to MediaPlacement(0, 100f, 0f, 100f, 80f))
        )
        val page = ArticleLayout.layout(article, 0, cfg, measurer)
        assertAllTextCovered(article, page)
    }
}
