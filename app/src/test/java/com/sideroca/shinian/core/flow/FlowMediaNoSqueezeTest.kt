package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test

class FlowMediaNoSqueezeTest {
    private val meas = object : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -10f, 3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }
    private val cfg = StreamLayoutConfig(100f, 10f, 1f, 0f, simpleFlow = true)
    private fun region() = FlowRegion("r", 0, listOf(FlowRing(listOf(
        FlowPoint(0f,0f), FlowPoint(100f,0f), FlowPoint(100f,60f), FlowPoint(0f,60f)
    ))), 0, referenceWidth = 100f)

    private fun textSnapshot(s: EditorSession): List<Triple<Float, Float, String>> {
        val page = s.layout(cfg, meas)
        val fp = s.flowPageFor(page)!!
        return fp.stories.flatMap { it.flow.lines }.flatMap { ln ->
            ln.glyphs.map { g ->
                Triple(ln.y, g.x, (s.article.blocks[g.blockId] as TextBlock).text.substring(g.from, g.to))
            }
        }
    }

    @Test fun videoInsertMoveRotateResizeDeleteNeverMoveFlowText() {
        val b = BlockId("b")
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "hello world")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region()),
            flowBlockRegions = mapOf(b to "r"))
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 11))
        val before = textSnapshot(s)
        val m = BlockId("m")
        val video = MediaBlock(m, MediaKind.VIDEO, "/tmp/v.mp4", baseRotationDeg = 0)
        assertTrue(s.insertMedia(video, MediaPlacement(0, 40f, 10f, 40f, 30f), 100f, 7f, 3f))
        assertEquals("视频插入不能移动文字", before, textSnapshot(s))
        assertEquals("flow 模式不得改文字流", article.streams, s.article.streams)
        // 移到文字正上方/区域内部：文字仍不动，只报告冲突
        assertTrue(s.updateMediaPlacement(m) { it.copy(x = 20f, y = 5f) })
        assertEquals(before, textSnapshot(s))
        val fp = s.flowPageFor(s.layout(cfg, meas))!!
        assertTrue("媒体与区域重叠应报告冲突", fp.mediaConflicts.any { it.blockId == m && it.regionId == "r" })
        assertTrue(fp.page.issues.any { it.contains("重叠") })
        // 旋转/缩放/删除均不移动文字
        assertTrue(s.updateMediaPlacement(m) { it.copy(rotationDeg = 30f, width = 30f, height = 20f) })
        assertEquals(before, textSnapshot(s))
        assertTrue(s.deleteMediaBlock(m))
        assertEquals(before, textSnapshot(s))
    }

    @Test fun ghostTypedFlowStreamNotGivenMediaHomeOnVideoInsert() {
        val s = EditorSession(Article("a", blocks = emptyMap(), logicalOrder = emptyList(),
            streams = emptyList(), mediaPlacements = emptyMap(), flowRegions = listOf(region())))
        val page = s.layout(cfg, meas)
        assertTrue(s.placeCaretAt(page, 10f, 5f) is PageHit.Caret)
        assertTrue(s.insertText("hello", page))
        val beforeStreams = s.article.streams
        val before = textSnapshot(s)
        val m = BlockId("m")
        assertTrue(s.insertMedia(MediaBlock(m, MediaKind.VIDEO, "/tmp/v.mp4"), MediaPlacement(0, 60f, 10f, 30f, 20f), 100f, 7f, 3f))
        assertEquals(before, textSnapshot(s))
        assertEquals("flow 模式插入视频不能给合成流写 home/改流", beforeStreams, s.article.streams)
    }

    @Test fun flowMidParagraphVideoStillRejectedWithoutStateChange() {
        val b = BlockId("b")
        val article = Article("a", blocks = mapOf(b to TextBlock(b, "abcdef")), logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap(), flowRegions = listOf(region()),
            flowBlockRegions = mapOf(b to "r"))
        val s = EditorSession(article, CaretPosition(0, StreamId("s"), b, 3))
        val rev = s.revision()
        val snap = s.article
        val m = BlockId("m")
        assertFalse(s.insertMedia(MediaBlock(m, MediaKind.VIDEO, "/tmp/v.mp4"), MediaPlacement(0, 20f, 5f, 30f, 30f), 100f, 7f, 3f))
        assertEquals(snap, s.article)
        assertEquals(rev, s.revision())
    }
}
