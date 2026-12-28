package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullWidthMediaTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    @Test
    fun fullWidthMediaIsForcedToXZeroAndLeavesNoSideTextRegion() {
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.VIDEO)),
            logicalOrder = listOf(m),
            streams = emptyList(),
            mediaPlacements = mapOf(m to MediaPlacement(0, 40f, 0f, 300f, 100f))
        )
        val page = ArticleLayout.layout(article, 0, StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f), M())
        assertEquals(0f, page.media.single().placement.x, 0.01f)
        // 媒体带内不应留下左/右文字区域
        assertTrue(page.regions.none { it.y0 < 100f && it.y1 <= 100.1f && it.width > 0.1f })
    }
}
