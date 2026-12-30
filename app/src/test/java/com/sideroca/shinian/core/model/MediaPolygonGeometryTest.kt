package com.sideroca.shinian.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自定义多边形点编辑器纯 JVM 几何/点操作测试。 */
class MediaPolygonGeometryTest {

    @Test
    fun defaultRectIsFourNormalizedCorners() {
        val p = MediaPolygonGeometry.defaultRect()
        assertEquals(4, p.size)
        assertEquals(MediaPolygonPoint(0f, 0f), p[0])
        assertEquals(MediaPolygonPoint(1f, 0f), p[1])
        assertEquals(MediaPolygonPoint(1f, 1f), p[2])
        assertEquals(MediaPolygonPoint(0f, 1f), p[3])
        assertEquals("0,0;1,0;1,1;0,1", MediaPolygonGeometry.serialize(p))
        assertTrue(MediaPolygonGeometry.isValid(p))
    }

    @Test
    fun normalizedParseSerializeRoundTripAndConcaveSupported() {
        // 顶部中间凹进去的五边形（凹多边形）
        val pts = listOf(
            MediaPolygonPoint(0f, 0f),
            MediaPolygonPoint(0.5f, 0.35f),
            MediaPolygonPoint(1f, 0f),
            MediaPolygonPoint(1f, 1f),
            MediaPolygonPoint(0f, 1f)
        )
        val raw = MediaPolygonGeometry.serialize(pts)
        val back = MediaPolygonGeometry.parse(raw)
        assertEquals(pts.size, back.size)
        for (i in pts.indices) {
            assertEquals(pts[i].x, back[i].x, 0.001f)
            assertEquals(pts[i].y, back[i].y, 0.001f)
        }
        // 凹多边形有向面积仍正确（矩形 1 减去顶部三角形 0.5*1*0.35 = 0.825，按当前屏幕坐标方向取负/正均可）
        assertEquals(0.825f, Math.abs(MediaPolygonGeometry.signedArea(back)), 0.002f)
    }

    @Test
    fun pixelPolygonNormalizesUsingDisplayBox() {
        val raw = "10,20;90,20;90,80;10,80"
        val pts = MediaPolygonGeometry.parse(raw, 100f, 100f)
        assertEquals(4, pts.size)
        assertEquals(0.1f, pts[0].x, 0.001f)
        assertEquals(0.2f, pts[0].y, 0.001f)
        assertEquals(0.9f, pts[2].x, 0.001f)
        assertEquals(0.8f, pts[2].y, 0.001f)
        // 没有显示框尺寸时无法把像素换算成归一化 → parse 为空，parseOrDefault 回退四点矩形
        assertTrue(MediaPolygonGeometry.parse(raw).isEmpty())
        assertEquals(MediaPolygonGeometry.defaultRect(), MediaPolygonGeometry.parseOrDefault(raw))
        // 归一化结果写回不应再丢精度
        val norm = MediaPolygonGeometry.parse(MediaPolygonGeometry.serialize(pts), 100f, 100f)
        assertEquals(pts.size, norm.size)
    }

    @Test
    fun insertPointOnEdgeKeepsOrderAndAllowsManyPoints() {
        var pts = MediaPolygonGeometry.defaultRect()
        pts = MediaPolygonGeometry.insertPointOnEdge(pts, 0, 0.5f) // 上边中点
        assertEquals(5, pts.size)
        assertEquals(MediaPolygonPoint(0.5f, 0f), pts[1])
        assertEquals(MediaPolygonPoint(1f, 0f), pts[2])
        // 最后一条边（左下 -> 左上）插入
        pts = MediaPolygonGeometry.insertPointOnEdge(pts, 4, 0.25f)
        assertEquals(6, pts.size)
        assertEquals(0f, pts[5].x, 0.001f)
        assertEquals(0.75f, pts[5].y, 0.001f)
        // 继续插到 8 点也允许（无固定上限，至少 3 点）
        pts = MediaPolygonGeometry.insertPointOnEdge(pts, 0, 0.25f)
        pts = MediaPolygonGeometry.insertPointOnEdge(pts, 0, 0.75f)
        assertEquals(8, pts.size)
        assertTrue(MediaPolygonGeometry.isValid(pts))
    }

    @Test
    fun deletePointNeverGoesBelowThree() {
        val four = MediaPolygonGeometry.defaultRect()
        val three = MediaPolygonGeometry.deletePoint(four, 1)
        assertEquals(3, three.size)
        assertEquals(MediaPolygonPoint(0f, 0f), three[0])
        assertEquals(MediaPolygonPoint(1f, 1f), three[1])
        // 已 3 点时删除无效
        assertEquals(three, MediaPolygonGeometry.deletePoint(three, 0))
        assertEquals(four, MediaPolygonGeometry.deletePoint(four, -1))
        assertEquals(four, MediaPolygonGeometry.deletePoint(four, 99))
    }

    @Test
    fun movePointClampsAndSupportsConcaveShape() {
        var pts = MediaPolygonGeometry.defaultRect()
        // 在上边加一点再向内拖 → 凹多边形
        pts = MediaPolygonGeometry.insertPointOnEdge(pts, 0, 0.5f)
        val moved = MediaPolygonGeometry.movePoint(pts, 1, MediaPolygonPoint(0.5f, 0.35f), 0.01f)
        assertFalse(moved.merged)
        assertEquals(1, moved.draggedIndex)
        assertEquals(5, moved.points.size)
        assertEquals(0.5f, moved.points[1].x, 0.001f)
        assertEquals(0.35f, moved.points[1].y, 0.001f)
        assertEquals(0.825f, Math.abs(MediaPolygonGeometry.signedArea(moved.points)), 0.002f)

        // 拖出显示框外会被夹回 0..1（snapRadius=0 避免和已有顶点合并）
        val clamped = MediaPolygonGeometry.movePoint(moved.points, 1, MediaPolygonPoint(-2f, 3f), 0f)
        assertFalse(clamped.merged)
        assertEquals(5, clamped.points.size)
        assertEquals(0f, clamped.points[1].x, 0f)
        assertEquals(1f, clamped.points[1].y, 0f)
    }

    @Test
    fun dragPointNearAnotherMergesFourToThreeTriangle() {
        val four = MediaPolygonGeometry.defaultRect()
        // 把右上角 (1,0) 拖到左上角 (0,0) 附近 → 合并成三角形（3 点）
        val res = MediaPolygonGeometry.movePoint(four, 1, MediaPolygonPoint(0.01f, 0.02f), 0.1f)
        assertTrue(res.merged)
        assertEquals(-1, res.draggedIndex)
        assertEquals(3, res.points.size)
        assertEquals(MediaPolygonPoint(0f, 0f), res.points[0])
        assertEquals(MediaPolygonPoint(1f, 1f), res.points[1])
        assertEquals(MediaPolygonPoint(0f, 1f), res.points[2])
        assertEquals(0.5f, Math.abs(MediaPolygonGeometry.signedArea(res.points)), 0.001f)

        // 已经 3 点时拖点靠近另一顶点不再合并（保住至少 3 点）
        val atMin = MediaPolygonGeometry.movePoint(res.points, 1, MediaPolygonPoint(0.01f, 0.01f), 0.1f)
        assertFalse(atMin.merged)
        assertEquals(3, atMin.points.size)
    }

    @Test
    fun findVertexNearestEdgeAndLongestEdgeWork() {
        val rect = MediaPolygonGeometry.defaultRect()
        assertEquals(2, MediaPolygonGeometry.findVertex(rect, MediaPolygonPoint(0.98f, 1.02f), 0.1f))
        assertTrue(MediaPolygonGeometry.findVertex(rect, MediaPolygonPoint(0.5f, 0.5f), 0.1f) == null)

        val edge = MediaPolygonGeometry.nearestEdge(rect, MediaPolygonPoint(0.5f, 0.02f))!!
        assertEquals(0, edge.edgeIndex)
        assertEquals(0.5f, edge.t, 0.001f)
        assertEquals(0.02f, edge.distance, 0.001f)

        // 三角形最长边为斜边（索引 0：左上 -> 右下）
        val triangle = listOf(
            MediaPolygonPoint(0f, 0f),
            MediaPolygonPoint(1f, 1f),
            MediaPolygonPoint(0f, 1f)
        )
        assertEquals(0, MediaPolygonGeometry.longestEdgeIndex(triangle))
        assertEquals(4, MediaPolygonGeometry.restoreRect().size)
        assertEquals(MediaPolygonGeometry.restoreRect(), MediaPolygonGeometry.defaultRect())
    }
}
