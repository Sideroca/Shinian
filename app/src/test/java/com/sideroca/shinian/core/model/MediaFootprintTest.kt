package com.sideroca.shinian.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFootprintTest {
    @Test
    fun uShapeNotchIsOutsideFootprintAndBaseIsInside() {
        val pl = MediaPlacement(
            pageIndex = 0, x = 100f, y = 50f, width = 100f, height = 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;0.35,0;0.35,0.65;0.65,0.65;0.65,0;1,0;1,1;0,1"
        )
        val fp = MediaGeometry.pageFootprint(pl)
        // 凹口内 (x=150,y=80) 非媒体
        assertFalse(MediaGeometry.footprintContains(pl, 150f, 80f))
        // 底部实体 (150,130) 是媒体
        assertTrue(MediaGeometry.footprintContains(pl, 150f, 130f))
        // 左臂内
        assertTrue(MediaGeometry.footprintContains(pl, 110f, 80f))
        assertTrue(fp.rings.isNotEmpty())
    }

    @Test
    fun rotatedFootprintStaysInsideOccupancyBoxAndEmptyCornersAreNotMedia() {
        val pl = MediaPlacement(
            pageIndex = 0, x = 20f, y = 30f, width = 100f, height = 60f,
            shape = MediaShape.RECT, rotationDeg = 45f
        )
        val occ = MediaGeometry.occupancyBox(pl)
        val fp = MediaGeometry.pageFootprint(pl)
        assertTrue(fp.bounds.left >= occ.left - 0.01f && fp.bounds.right <= occ.right + 0.01f)
        assertTrue(fp.bounds.top >= occ.top - 0.01f && fp.bounds.bottom <= occ.bottom + 0.01f)
        // 中心在媒体内，占位框左上角空角不在媒体轮廓内
        assertTrue(MediaGeometry.footprintContains(pl, occ.centerX, occ.centerY))
        assertFalse(MediaGeometry.footprintContains(pl, occ.left + 1f, occ.top + 1f))
    }

    @Test
    fun selfIntersectingRingAndHoleOutsideOuterAreRejected() {
        val bowtie = listOf(
            MediaPoint(0f, 0f), MediaPoint(1f, 1f), MediaPoint(1f, 0f), MediaPoint(0f, 1f)
        )
        assertTrue(MediaFootprint(listOf(MediaRing(bowtie))).sanitized() == null)
        val outer = listOf(
            MediaPoint(0f, 0f), MediaPoint(0.5f, 0f), MediaPoint(0.5f, 0.5f), MediaPoint(0f, 0.5f)
        )
        val outsideHole = listOf(
            MediaPoint(0.6f, 0.6f), MediaPoint(0.9f, 0.6f), MediaPoint(0.9f, 0.9f), MediaPoint(0.6f, 0.9f)
        )
        assertTrue(MediaFootprint(listOf(MediaRing(outer), MediaRing(outsideHole))).sanitized() == null)
    }

    @Test
    fun legacyCircleInNonSquareBoxIsCenteredCircleNotEllipse() {
        val pl = MediaPlacement(
            pageIndex = 0, x = 0f, y = 0f, width = 200f, height = 100f,
            shape = MediaShape.CIRCLE
        )
        val fp = MediaGeometry.pageFootprint(pl)
        // 居中正圆：x 50..150，y 0..100；椭圆则会是 x 0..200
        assertEquals(50f, fp.bounds.left, 0.5f)
        assertEquals(150f, fp.bounds.right, 0.5f)
        assertEquals(0f, fp.bounds.top, 0.5f)
        assertEquals(100f, fp.bounds.bottom, 0.5f)
        assertFalse("圆外左上角（框内）不应命中媒体", MediaGeometry.footprintContains(pl, 5f, 5f))
        assertTrue(MediaGeometry.footprintContains(pl, 100f, 50f))
    }

    @Test
    fun explicitFootprintWinsOverLegacyShapeFields() {
        val u = MediaFootprint(listOf(MediaRing(listOf(
            MediaPoint(0f, 0f), MediaPoint(0.35f, 0f), MediaPoint(0.35f, 0.65f),
            MediaPoint(0.65f, 0.65f), MediaPoint(0.65f, 0f), MediaPoint(1f, 0f),
            MediaPoint(1f, 1f), MediaPoint(0f, 1f)
        ))))
        val pl = MediaPlacement(
            pageIndex = 0, x = 0f, y = 0f, width = 100f, height = 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;1,1;0,1", // 旧字段是整矩形，与 footprint 不一致
            footprint = u
        )
        assertFalse("读时 footprint 优先", MediaGeometry.footprintContains(pl, 50f, 30f))
        assertTrue(MediaGeometry.footprintContains(pl, 50f, 90f))
    }

    @Test
    fun geometryNormalizerUnifiesLegacyDualBoxBeforeFootprint() {
        val legacy = MediaPlacement(
            0, 0f, 0f, 300f, 200f,
            placeholderWidth = 100f, placeholderHeight = 80f
        )
        val article = Article(
            id = "dual", blocks = emptyMap(), logicalOrder = emptyList(), streams = emptyList(),
            mediaPlacements = mapOf(BlockId("m") to legacy)
        )
        val normalized = ArticleGeometryNormalizer.normalize(article).mediaPlacements[BlockId("m")]!!
        assertEquals(100f, normalized.occupancyWidth, 0.01f)
        assertEquals(80f, normalized.occupancyHeight, 0.01f)
        assertTrue(MediaGeometry.footprintContains(normalized, 50f, 40f))
        assertFalse(MediaGeometry.footprintContains(normalized, 150f, 40f))
    }

    @Test
    fun explicitHoleRingUsesEvenOddRule() {
        val outer = MediaRing(listOf(
            MediaPoint(0f, 0f), MediaPoint(1f, 0f), MediaPoint(1f, 1f), MediaPoint(0f, 1f)
        ))
        val hole = MediaRing(listOf(
            MediaPoint(0.3f, 0.3f), MediaPoint(0.7f, 0.3f), MediaPoint(0.7f, 0.7f), MediaPoint(0.3f, 0.7f)
        ))
        val pl = MediaPlacement(
            pageIndex = 0, x = 0f, y = 0f, width = 100f, height = 100f,
            footprint = MediaFootprint(listOf(outer, hole))
        )
        assertTrue(MediaGeometry.footprintContains(pl, 10f, 10f))
        assertFalse(MediaGeometry.footprintContains(pl, 50f, 50f))
    }
}
