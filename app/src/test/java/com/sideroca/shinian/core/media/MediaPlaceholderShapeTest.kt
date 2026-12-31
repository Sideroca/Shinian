package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.MediaRect
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.StreamLayoutResult
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.layout.TextRegion
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 占位框 vs 显示框：纯 JVM 几何/排版/命中/避让测试（旧数据默认行为零变化）。 */
class MediaPlaceholderShapeTest {

    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) = TextMetrics(10f, -10f, 3f)
    }

    private fun config() = StreamLayoutConfig(300f, 10f, textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f)

    private fun articleWithMedia(
        pl: MediaPlacement,
        text: String = "abc",
        anchor: StreamAnchor = StreamAnchor(290f, 10f)
    ): Article {
        val m = BlockId("m")
        val t = BlockId("t")
        return Article(
            id = "a",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                t to TextBlock(t, text)
            ),
            logicalOrder = listOf(m, t),
            streams = listOf(TextStream(StreamId("s"), 0, anchor, listOf(t))),
            mediaPlacements = mapOf(m to pl)
        )
    }

    @Test
    fun defaultPlacementGeometryMatchesLegacy() {
        val pl = MediaPlacement(0, 40f, 10f, 300f, 100f, MediaShape.ROUND, 12f, 90f)
        assertEquals(300f, pl.occupancyWidth, 0f)
        assertEquals(100f, pl.occupancyHeight, 0f)
        assertFalse(pl.hasPlaceholderOverride)
        val occ = MediaGeometry.occupancyBox(pl)
        val disp = MediaGeometry.displayBox(pl)
        assertEquals(occ, disp)
        assertEquals(MediaRect(40f, 10f, 340f, 110f), MediaRect(occ.left, occ.top, occ.right, occ.bottom))

        // 旋转不撑大布局占位：布局仍用原占位框；视觉在原框内等比缩放。
        val rb = MediaGeometry.rotatedOccupancyBounds(pl)
        assertEquals(40f, rb.left, 0.01f)
        assertEquals(340f, rb.right, 0.01f)
        assertEquals(10f, rb.top, 0.01f)
        assertEquals(110f, rb.bottom, 0.01f)
        // 300x100 旋转 90° 后视觉包围盒 100x300，适配原 300x100 框需要 1/3 缩放。
        assertEquals(1f / 3f, MediaGeometry.visualRotationScale(pl), 0.01f)
        assertTrue(pl.copy(rotationDeg = 90f).let { MediaGeometry.occupancyContains(it, 41f, 11f) })
    }

    @Test
    fun layoutAndHitUsePlaceholderWhenPlaceholderLargerThanDisplay() {
        // 显示框 80x60，占位框 200x100 → 排版/命中按 200x100
        val pl = MediaGeometry.unifiedArea(MediaPlacement(
            0, 0f, 0f, 80f, 60f,
            placeholderWidth = 200f, placeholderHeight = 100f
        ))
        val article = articleWithMedia(pl)
        val page = ArticleLayout.layout(article, 0, config(), M())
        val right = page.stream(StreamId("s"))!!
        assertEquals(1, right.lines.size)
        assertEquals(205f, right.lines[0].x0, 0.01f) // 200 + gap 5

        // 点 (10,10) 在占位框内、显示框外（显示框居中于 60..140 x 20..80）→ 仍命中媒体
        val hit = page.hitTest(10f, 10f)
        assertTrue("占位框内应命中媒体，实际 $hit", hit is PageHit.Media)

        // 占位框边缘内也命中；占位框外右侧是文字区
        assertTrue(page.hitTest(199f, 99f) is PageHit.Media)
        val outside = page.hitTest(220f, 50f)
        assertTrue("占位框外不应命中媒体：$outside", outside !is PageHit.Media)
    }

    @Test
    fun layoutAndHitUsePlaceholderWhenPlaceholderSmallerThanDisplay() {
        // 显示框 300x200（居中溢出），占位框 100x80 → 排版/命中只看 100x80
        val pl = MediaPlacement(
            0, 0f, 0f, 300f, 200f,
            placeholderWidth = 100f, placeholderHeight = 80f
        )
        val article = articleWithMedia(pl)
        val page = ArticleLayout.layout(article, 0, config(), M())
        val right = page.stream(StreamId("s"))!!
        assertEquals(1, right.lines.size)
        assertEquals(105f, right.lines[0].x0, 0.01f) // 100 + gap 5

        assertTrue(page.hitTest(50f, 40f) is PageHit.Media)
        // (150,40) 在显示框内（显示框 -100..200 x -60..140）但不在占位框内 → 不应命中媒体
        val outsidePlaceholder = page.hitTest(150f, 40f)
        assertTrue("占位框外即使落在显示框内也不应命中媒体：$outsidePlaceholder", outsidePlaceholder !is PageHit.Media)
    }

    @Test
    fun fullWidthIsDecidedByPlaceholderWidthNotDisplayWidth() {
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(m),
            streams = emptyList(),
            mediaPlacements = mapOf(
                m to MediaPlacement(
                    0, 40f, 0f, 80f, 60f,
                    placeholderWidth = 300f, placeholderHeight = 80f
                )
            )
        )
        val page = ArticleLayout.layout(article, 0, config(), M())
        assertEquals(0f, page.media.single().placement.x, 0.01f)
        // 媒体占位带内不应留下左右文字区
        assertTrue(page.regions.none { it.y0 < 80f && it.y1 <= 80.1f && it.width > 0.1f })
    }

    @Test
    fun mediaFitSqueezeUsesPlaceholderBox() {
        val left = BlockId("l")
        val right = BlockId("r")
        // 左媒体显示宽 200，但占位宽只有 100；右媒体 x=110 不应被“显示框变大”挤走
        val placements = mapOf(
            left to MediaPlacement(0, 0f, 0f, 200f, 100f, placeholderWidth = 100f, placeholderHeight = 100f),
            right to MediaPlacement(0, 110f, 0f, 80f, 80f)
        )
        val out = MediaFit.squeezeRightNeighbors(left, placements, contentWidth = 300f, gap = 5f, minWidth = 10f)
        assertTrue("占位框未变时不应挤右邻：$out", out.isEmpty())
    }

    @Test
    fun mediaFitFitScalesPlaceholderAndKeepsRatio() {
        val existing = listOf(MediaPlacement(0, 0f, 0f, 200f, 100f))
        val want = MediaPlacement(
            0, 0f, 0f, 300f, 100f,
            placeholderWidth = 80f, placeholderHeight = 40f
        )
        val fitted = MediaFit.fit(want, existing, contentWidth = 300f, gap = 0f, minWidth = 10f)
        // 占位框 80 放进 200..300 的 100 宽缝隙，不按显示宽 300 处理
        assertEquals(200f, fitted.x, 0.01f)
        assertEquals(80f, fitted.occupancyWidth, 0.01f)
        assertEquals(40f, fitted.occupancyHeight, 0.01f)
    }

    @Test
    fun displayOnlyChangeDoesNotSqueezeNeighborOrAlterLayout() {
        val l = BlockId("l")
        val r = BlockId("r")
        val t = BlockId("t")
        val article = Article(
            id = "a",
            blocks = mapOf(
                l to MediaBlock(l, MediaKind.IMAGE),
                r to MediaBlock(r, MediaKind.IMAGE),
                t to TextBlock(t, "x")
            ),
            logicalOrder = listOf(l, r, t),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(290f, 0f), listOf(t))),
            mediaPlacements = mapOf(
                l to MediaPlacement(0, 0f, 0f, 100f, 100f, placeholderWidth = 100f, placeholderHeight = 100f),
                r to MediaPlacement(0, 110f, 0f, 80f, 80f)
            )
        )
        val s = EditorSession(article)
        s.layout(config(), M())
        assertTrue(s.beginMediaEdit(l))
        // 只改显示形状/显示宽，占位宽未变（placeholderWidth=100 覆盖）→ 不挤右邻
        assertTrue(s.updateMediaPlacementDuringGesture(l) {
            it.copy(shape = MediaShape.ROUND, width = 180f)
        })
        assertEquals(110f, s.article.mediaPlacements[r]!!.x, 0.01f)
        assertEquals(80f, s.article.mediaPlacements[r]!!.width, 0.01f)
        assertTrue(s.endMediaEdit())
        val page = ArticleLayout.layout(s.article, 0, config(), M())
        assertEquals(100f, MediaGeometry.occupancyBox(page.media.first { it.blockId == l }.placement).width, 0.01f)
    }

    @Test
    fun validationRejectsInvalidNewShapeFields() {
        val m = BlockId("m")
        val article = Article(
            id = "a",
            blocks = mapOf(m to MediaBlock(m, MediaKind.IMAGE)),
            logicalOrder = listOf(m),
            streams = emptyList(),
            mediaPlacements = mapOf(
                m to MediaPlacement(
                    0, 0f, 0f, 100f, 80f,
                    placeholderWidth = 0f,
                    placeholderScale = 0f,
                    cornerRadius = -1f,
                    shapeAspectRatio = -0.5f
                )
            )
        )
        val errors = article.validate()
        assertTrue(errors.any { it.contains("占位宽") })
        assertTrue(errors.any { it.contains("占位缩放") })
        assertTrue(errors.any { it.contains("圆角") })
        assertTrue(errors.any { it.contains("宽高比") })
    }

    @Test
    fun legacyDefaultsProduceSameLayoutAndHitAsExplicitLegacyGeometry() {
        val base = MediaPlacement(0, 40f, 10f, 100f, 60f, MediaShape.ROUND, 8f, 90f)
        // 显式写出与旧默认等价的占位覆盖（width/height/scale 相同、无宽高比）→ 几何/排版/命中完全一致
        val explicit = base.copy(
            placeholderWidth = base.width,
            placeholderHeight = base.height,
            placeholderScale = 1f,
            placeholderFixed = false,
            shapeAspectRatio = 0f,
            customShapePath = "",
            customPolygonPoints = ""
        )
        val p1 = ArticleLayout.layout(articleWithMedia(base), 0, config(), M())
        val p2 = ArticleLayout.layout(articleWithMedia(explicit), 0, config(), M())
        assertEquals(p1.regions, p2.regions)
        assertEquals(p1.streams.map { it.streamId to it.lines }, p2.streams.map { it.streamId to it.lines })
        assertEquals(
            MediaGeometry.occupancyBox(p1.media.single().placement),
            MediaGeometry.occupancyBox(p2.media.single().placement)
        )
        for (x in listOf(10f, 50f, 100f, 150f, 210f)) {
            for (y in listOf(5f, 40f, 90f, 130f)) {
                val h1 = p1.hitTest(x, y)
                val h2 = p2.hitTest(x, y)
                assertEquals(h1::class, h2::class)
                if (h1 is PageHit.Media && h2 is PageHit.Media) {
                    assertEquals(h1.blockId, h2.blockId)
                    assertEquals(h1.before, h2.before)
                }
            }
        }
    }

    @Test
    fun fixedPlaceholderDisplayEditKeepsOccupancyAndUndoRestores() {
        val m = BlockId("m")
        val t = BlockId("t")
        val article = Article(
            id = "a",
            blocks = mapOf(
                m to MediaBlock(m, MediaKind.IMAGE),
                t to TextBlock(t, "hello")
            ),
            logicalOrder = listOf(m, t),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(0f, 0f), listOf(t))),
            mediaPlacements = mapOf(
                m to MediaPlacement(0, 10f, 10f, 100f, 80f, placeholderFixed = true)
            )
        )
        val s = EditorSession(article)
        assertTrue(s.beginMediaEdit(m))
        assertTrue(s.updateMediaPlacementDuringGesture(m) {
            it.withDisplayWidth(160f, preservePlaceholder = it.placeholderFixed)
        })
        val afterW = s.article.mediaPlacements[m]!!
        assertEquals(160f, afterW.width, 0.01f)
        assertEquals(100f, afterW.occupancyWidth, 0.01f)
        assertEquals(80f, afterW.occupancyHeight, 0.01f)
        assertTrue(afterW.placeholderFixed)
        assertTrue(s.updateMediaPlacementDuringGesture(m) {
            it.withDisplayHeight(120f, preservePlaceholder = it.placeholderFixed)
        })
        val afterH = s.article.mediaPlacements[m]!!
        assertEquals(120f, afterH.height, 0.01f)
        assertEquals(100f, afterH.occupancyWidth, 0.01f)
        assertEquals(80f, afterH.occupancyHeight, 0.01f)
        assertTrue(afterH.displayExceedsPlaceholder)
        assertTrue(s.endMediaEdit())
        assertTrue(s.undo())
        val undone = s.article.mediaPlacements[m]!!
        assertEquals(100f, undone.width, 0.01f)
        assertEquals(80f, undone.height, 0.01f)
        assertNull(undone.placeholderWidth)
        assertNull(undone.placeholderHeight)
        assertTrue(undone.placeholderFixed)
        assertEquals(100f, undone.occupancyWidth, 0.01f)
        assertEquals(80f, undone.occupancyHeight, 0.01f)
    }

    @Test
    fun resetShapeDefaultsRestoresDisplayAndClearsShapePlaceholderOverrides() {
        val pl = MediaPlacement(
            0, 10f, 20f, 150f, 90f,
            shape = MediaShape.CUSTOM,
            cornerRadius = 14f,
            rotationDeg = 45f,
            placeholderWidth = 200f,
            placeholderHeight = 120f,
            placeholderScale = 1.5f,
            placeholderFixed = true,
            shapeAspectRatio = 2f,
            customShapePath = "M0,0 L10,10",
            customPolygonPoints = "0,0;1,0;1,1"
        )
        val reset = pl.resetShapeDefaults(displayWidth = 150f, displayHeight = 90f)
        assertEquals(150f, reset.width, 0.01f)
        assertEquals(90f, reset.height, 0.01f)
        assertEquals(MediaShape.RECT, reset.shape)
        assertEquals(0f, reset.cornerRadius, 0f)
        assertEquals(0f, reset.shapeAspectRatio, 0f)
        assertNull(reset.placeholderWidth)
        assertNull(reset.placeholderHeight)
        assertEquals(1f, reset.placeholderScale, 0f)
        assertFalse(reset.placeholderFixed)
        assertEquals("", reset.customShapePath)
        assertEquals("", reset.customPolygonPoints)
        assertEquals(10f, reset.x, 0f)
        assertEquals(20f, reset.y, 0f)
        assertEquals(45f, reset.rotationDeg, 0f)
        assertEquals(150f, reset.occupancyWidth, 0.01f)
    }
}
