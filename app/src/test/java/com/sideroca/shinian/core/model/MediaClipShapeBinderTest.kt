package com.sideroca.shinian.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** MediaClipShapeOps → 统一 MediaFootprint 写入/渲染命中链（纯 JVM）。 */
class MediaClipShapeBinderTest {

    private fun rectUnit() = listOf(
        MediaPoint(0f, 0f), MediaPoint(1f, 0f), MediaPoint(1f, 1f), MediaPoint(0f, 1f)
    )

    private fun ringOf(vararg pts: MediaPoint) = MediaRing(pts.toList())

    @Test fun pageStrokeWritesFootprintAndSameContourDrivesPageFootprintAndHit() {
        val pl = MediaPlacement(0, 100f, 50f, 200f, 200f)
        val box = MediaGeometry.displayBox(pl)
        val stroke = listOf(
            MediaPoint(200f, 60f), MediaPoint(280f, 230f), MediaPoint(120f, 230f)
        )
        val updated = MediaClipShapeBinder.applyPageStroke(pl, stroke)
        assertNotNull(updated)
        val fp = updated!!.footprint
        assertNotNull(fp)
        assertTrue(updated.x == pl.x && updated.y == pl.y && updated.width == pl.width && updated.height == pl.height)
        for (ring in fp!!.rings) for (p in ring.points) {
            assertTrue(p.x in 0f..1f && p.y in 0f..1f)
        }
        // 同一轮廓既驱动 pageFootprint，也驱动真实轮廓命中。
        val page = MediaGeometry.pageFootprint(updated)
        assertTrue(page.contains(200f, 180f))
        assertFalse("三角左上角框内但不是媒体", page.contains(120f, 70f))
        assertFalse("媒体外不命中", page.contains(310f, 150f))
        assertTrue(MediaGeometry.footprintContains(updated, 200f, 180f))
        assertFalse(MediaGeometry.footprintContains(updated, 120f, 70f))
        // 归一化轮廓映射回页面与手绘点一致。
        val back = MediaClipShapeOps.toPageRings(fp, box).first().points
        assertEquals(stroke.size, back.size)
        for (i in stroke.indices) {
            assertEquals(stroke[i].x, back[i].x, 0.5f)
            assertEquals(stroke[i].y, back[i].y, 0.5f)
        }
    }

    @Test fun strokeOutsideBoxIsClippedBackToOccupancyBox() {
        val pl = MediaPlacement(0, 0f, 0f, 100f, 100f)
        val huge = listOf(
            MediaPoint(-50f, -50f), MediaPoint(150f, -50f),
            MediaPoint(150f, 150f), MediaPoint(-50f, 150f)
        )
        val updated = MediaClipShapeBinder.applyPageStroke(pl, huge)!!
        for (p in updated.footprint!!.rings.first().points) {
            assertTrue(p.x in 0f..1f && p.y in 0f..1f)
        }
        assertEquals(1f, MediaClipShapeOps.normalizedArea(updated.footprint!!), 0.01f)
        val page = MediaGeometry.pageFootprint(updated)
        assertEquals(0f, page.bounds.left, 0.5f)
        assertEquals(100f, page.bounds.right, 0.5f)
        assertTrue(page.contains(50f, 50f))
        assertFalse(page.contains(-1f, 50f))
        assertFalse(page.contains(50f, 101f))
    }

    @Test fun legacyDisplayLargerThanOccupancyStillClipsVisibleToOccupancy() {
        // 显示框 200x200 居中于占位框 100x100（0..100 x 0..100）→ 显示框 -50..150
        val pl = MediaPlacement(
            0, 0f, 0f, 200f, 200f,
            placeholderWidth = 100f, placeholderHeight = 100f
        )
        val huge = listOf(
            MediaPoint(-100f, -100f), MediaPoint(200f, -100f),
            MediaPoint(200f, 200f), MediaPoint(-100f, 200f)
        )
        val updated = MediaClipShapeBinder.applyPageStroke(pl, huge)!!
        // footprint 归一化相对显示框，占位框对应中间 0.25..0.75。
        for (p in updated.footprint!!.rings.first().points) {
            assertTrue(p.x in 0.24f..0.76f && p.y in 0.24f..0.76f)
        }
        val page = MediaGeometry.pageFootprint(updated)
        assertEquals(0f, page.bounds.left, 0.5f)
        assertEquals(100f, page.bounds.right, 0.5f)
        assertEquals(0f, page.bounds.top, 0.5f)
        assertEquals(100f, page.bounds.bottom, 0.5f)
        assertTrue(MediaGeometry.footprintContains(updated, 50f, 50f))
        assertFalse(MediaGeometry.footprintContains(updated, 110f, 50f))
        assertEquals(100f, updated.occupancyWidth, 0.01f)
        assertEquals(200f, updated.width, 0.01f)
    }

    @Test fun rotatedPlacementPageStrokeIsInverseTransformedBackToFootprint() {
        val pl = MediaPlacement(0, 0f, 0f, 100f, 100f, rotationDeg = 90f)
        val stroke = listOf(
            MediaPoint(10f, 10f), MediaPoint(60f, 10f),
            MediaPoint(60f, 90f), MediaPoint(10f, 90f)
        )
        val updated = MediaClipShapeBinder.applyPageStroke(pl, stroke)!!
        // pageFootprint 会按 placement 再旋转 90°：反算后的 footprint 应回到用户画的同一块区域。
        assertTrue(MediaGeometry.footprintContains(updated, 35f, 50f))
        assertTrue(MediaGeometry.footprintContains(updated, 35f, 20f))
        assertFalse(MediaGeometry.footprintContains(updated, 80f, 50f))
        assertFalse(MediaGeometry.footprintContains(updated, 35f, 95f))
    }

    @Test fun presetsHitInsideMissOutsideAndDoNotChangeOccupancyOrArea() {
        val base = MediaPlacement(0, 10f, 20f, 100f, 100f)
        for (preset in listOf(
            MediaClipPreset.RECT, MediaClipPreset.TRIANGLE, MediaClipPreset.CIRCLE, MediaClipPreset.ELLIPSE
        )) {
            val updated = MediaClipShapeBinder.applyPreset(base, preset)
            assertNotNull("preset=$preset", updated)
            val u = updated!!
            assertNotNull(u.footprint)
            assertEquals(base.x, u.x, 0f)
            assertEquals(base.y, u.y, 0f)
            assertEquals(base.width, u.width, 0f)
            assertEquals(base.height, u.height, 0f)
            assertEquals(base.occupancyWidth, u.occupancyWidth, 0f)
            assertEquals(base.occupancyHeight, u.occupancyHeight, 0f)
            assertEquals(MediaGeometry.occupancyBox(base), MediaGeometry.occupancyBox(u))
            assertEquals(MediaGeometry.displayBox(base), MediaGeometry.displayBox(u))
            assertTrue("preset=$preset center", MediaGeometry.footprintContains(u, 60f, 70f))
            if (preset != MediaClipPreset.RECT) {
                assertFalse("preset=$preset top-left corner", MediaGeometry.footprintContains(u, 15f, 25f))
            } else {
                assertTrue(MediaGeometry.footprintContains(u, 15f, 25f))
            }
        }
        // 三角底部左侧在三角内；中心命中。
        val tri = MediaClipShapeBinder.applyPreset(base, MediaClipPreset.TRIANGLE)!!
        assertTrue(MediaGeometry.footprintContains(tri, 15f, 115f))
        // 非正方形框的椭圆：中心命中、四角不命中。
        val wide = MediaPlacement(0, 0f, 0f, 200f, 100f)
        val ellipse = MediaClipShapeBinder.applyPreset(wide, MediaClipPreset.ELLIPSE)!!
        assertTrue(MediaGeometry.footprintContains(ellipse, 100f, 50f))
        assertFalse(MediaGeometry.footprintContains(ellipse, 5f, 5f))
        assertFalse(MediaGeometry.footprintContains(ellipse, 195f, 95f))
        assertNull(MediaClipShapeBinder.applyPreset(base, MediaClipPreset.POLYGON))
    }

    @Test fun holesUseEvenOddAndPolygonPointsEntryWorks() {
        val base = MediaPlacement(0, 0f, 0f, 100f, 100f)
        val hole = ringOf(
            MediaPoint(0.25f, 0.25f), MediaPoint(0.75f, 0.25f),
            MediaPoint(0.75f, 0.75f), MediaPoint(0.25f, 0.75f)
        )
        val withHole = MediaClipShapeBinder.applyNormalizedShape(base, rectUnit(), listOf(hole))
        assertNotNull(withHole)
        assertFalse(MediaGeometry.footprintContains(withHole!!, 50f, 50f))
        assertTrue(MediaGeometry.footprintContains(withHole, 10f, 10f))
        assertEquals(0.75f, MediaClipShapeOps.normalizedArea(withHole.footprint!!), 0.01f)
        // 页面坐标外环 + 页面洞同样走同一入口。
        val pageOuter = listOf(
            MediaPoint(0f, 0f), MediaPoint(100f, 0f), MediaPoint(100f, 100f), MediaPoint(0f, 100f)
        )
        val pageHole = listOf(
            MediaPoint(25f, 25f), MediaPoint(75f, 25f), MediaPoint(75f, 75f), MediaPoint(25f, 75f)
        )
        val fromPageHole = MediaClipShapeBinder.applyPageStroke(base, pageOuter, listOf(pageHole))
        assertNotNull(fromPageHole)
        assertEquals(2, fromPageHole!!.footprint!!.rings.size)
        assertFalse(MediaGeometry.footprintContains(fromPageHole, 50f, 50f))
        assertTrue(MediaGeometry.footprintContains(fromPageHole, 10f, 10f))

        val triPts = listOf(
            MediaPolygonPoint(0.5f, 0f), MediaPolygonPoint(1f, 1f), MediaPolygonPoint(0f, 1f)
        )
        val fromPts = MediaClipShapeBinder.applyPolygonPoints(base, triPts)
        assertNotNull(fromPts)
        assertTrue(MediaGeometry.footprintContains(fromPts!!, 50f, 50f))
        assertFalse(MediaGeometry.footprintContains(fromPts, 5f, 5f))
        assertEquals(3, MediaClipShapeBinder.outerPolygonPoints(fromPts).size)
        assertNull(MediaClipShapeBinder.applyPolygonPoints(base, triPts.take(2)))
    }

    @Test fun selfIntersectingDegenerateAndHoleOutsideOuterAreRejected() {
        val base = MediaPlacement(0, 0f, 0f, 100f, 100f)
        // 自交蝴蝶结
        val bowtie = listOf(
            MediaPoint(0f, 0f), MediaPoint(1f, 1f), MediaPoint(1f, 0f), MediaPoint(0f, 1f)
        )
        assertNull(MediaClipShapeBinder.applyNormalizedShape(base, bowtie))
        // 退化共线
        val collinear = listOf(MediaPoint(0f, 0f), MediaPoint(0.5f, 0.5f), MediaPoint(1f, 1f))
        assertNull(MediaClipShapeBinder.applyNormalizedShape(base, collinear))
        // 洞在外环外
        val smallOuter = listOf(
            MediaPoint(0f, 0f), MediaPoint(0.5f, 0f), MediaPoint(0.5f, 0.5f), MediaPoint(0f, 0.5f)
        )
        val outsideHole = ringOf(
            MediaPoint(0.6f, 0.6f), MediaPoint(0.9f, 0.6f),
            MediaPoint(0.9f, 0.9f), MediaPoint(0.6f, 0.9f)
        )
        assertNull(MediaClipShapeBinder.applyNormalizedShape(base, smallOuter, listOf(outsideHole)))
        // 页面点全部在媒体框外 → 裁后为空拒绝
        assertNull(
            MediaClipShapeBinder.applyPageStroke(
                base,
                listOf(MediaPoint(200f, 200f), MediaPoint(300f, 200f), MediaPoint(300f, 300f))
            )
        )
    }

    @Test fun cropIsPreservedLegacyFieldsKeptAndExplicitFootprintWinsOnRead() {
        val crop = MediaCropRect(0.1f, 0.2f, 0.9f, 0.8f)
        val legacyU = "0,0;0.35,0;0.35,0.65;0.65,0.65;0.65,0;1,0;1,1;0,1"
        val initialFp = MediaClipShapeOps.preset(MediaClipPreset.RECT, crop)!!
        val pl = MediaPlacement(
            0, 0f, 0f, 100f, 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = legacyU,
            footprint = initialFp
        )
        val tri = MediaClipShapeBinder.applyPreset(pl, MediaClipPreset.TRIANGLE)
        assertNotNull(tri)
        assertEquals(crop, tri!!.footprint!!.crop)
        assertEquals(MediaShape.CUSTOM, tri.shape)
        assertEquals(legacyU, tri.customPolygonPoints)
        val stroke = listOf(
            MediaPoint(50f, 5f), MediaPoint(95f, 95f), MediaPoint(5f, 95f)
        )
        val strokePl = MediaClipShapeBinder.applyPageStroke(pl, stroke)!!
        assertEquals(crop, strokePl.footprint!!.crop)
        // 显式传 crop 才重置。
        val reset = MediaClipShapeBinder.applyPreset(pl, MediaClipPreset.TRIANGLE, MediaCropRect())!!
        assertEquals(MediaCropRect(), reset.footprint!!.crop)
        // 直接替换 footprint 也默认保留旧 crop。
        val replaced = MediaClipShapeBinder.replaceFootprint(
            pl, MediaClipShapeOps.preset(MediaClipPreset.TRIANGLE)!!
        )!!
        assertEquals(crop, replaced.footprint!!.crop)
        // 清掉显式 footprint 后旧 shape 兼容读取仍生效；显式 footprint 优先覆盖旧 U 形凹口。
        val legacy = MediaPlacement(
            0, 0f, 0f, 100f, 100f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = legacyU
        )
        assertFalse(MediaGeometry.footprintContains(legacy, 50f, 30f))
        assertTrue(MediaGeometry.footprintContains(legacy, 50f, 90f))
        val triOnLegacy = MediaClipShapeBinder.applyPreset(legacy, MediaClipPreset.TRIANGLE)!!
        assertTrue(MediaGeometry.footprintContains(triOnLegacy, 50f, 30f))
        assertFalse(MediaGeometry.footprintContains(triOnLegacy, 5f, 5f))
        val cleared = MediaClipShapeBinder.clearFootprint(triOnLegacy)
        assertNull(cleared.footprint)
        assertFalse(MediaGeometry.footprintContains(cleared, 50f, 30f))
    }
}
