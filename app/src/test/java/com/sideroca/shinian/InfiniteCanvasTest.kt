package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 无限画布 MVP 单测：视口变换 / Fit / 命中 / LOD 迟滞 / 坐标持久化 / 手势 / 绘制冒烟。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InfiniteCanvasTest {

    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        Settings.init(ctx)
        ctx.getSharedPreferences(BlockPlacementStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    // ───────────────────────── 视口 ─────────────────────────

    @Test
    fun viewportTransformRoundTripsWithZoomAndRotation() {
        val vp = ViewportState(centerX = 120f, centerY = -40f, scale = 2.5f, rotationDeg = 30f)
        val vw = 1080f
        val vh = 1920f

        val center = vp.worldToScreen(vp.centerX, vp.centerY, vw, vh)
        assertEquals(vw / 2f, center[0], 0.01f)
        assertEquals(vh / 2f, center[1], 0.01f)

        val world = vp.worldToScreen(300f, 220f, vw, vh)
        val back = vp.screenToWorld(world[0], world[1], vw, vh)
        assertEquals(300f, back[0], 0.01f)
        assertEquals(220f, back[1], 0.01f)
    }

    @Test
    fun panMovesContentWithFinger() {
        val vp = ViewportState(centerX = 10f, centerY = 20f, scale = 2f)
        val before = vp.worldToScreen(0f, 0f, 1000f, 1000f)
        vp.panByScreen(100f, -50f)
        val after = vp.worldToScreen(0f, 0f, 1000f, 1000f)
        assertEquals(before[0] + 100f, after[0], 0.01f)
        assertEquals(before[1] - 50f, after[1], 0.01f)
    }

    @Test
    fun zoomAtKeepsPointUnderFingerAndClamps() {
        val vp = ViewportState(centerX = 10f, centerY = 20f, scale = 1f)
        val vw = 800f
        val vh = 1200f
        val fx = 250f
        val fy = 700f
        val before = vp.screenToWorld(fx, fy, vw, vh)
        val newScale = vp.zoomAt(fx, fy, 2f, vw, vh)
        assertEquals(2f, newScale, 0.0001f)
        val after = vp.screenToWorld(fx, fy, vw, vh)
        assertEquals(before[0], after[0], 0.01f)
        assertEquals(before[1], after[1], 0.01f)

        // 下限 / 上限夹取
        val minS = vp.zoomAt(fx, fy, 0.00001f, vw, vh)
        assertEquals(ViewportState.MIN_SCALE, minS, 0.00001f)
        assertEquals(0.02f, vp.scale, 0.00001f)
        val maxS = vp.zoomAt(fx, fy, 1_000_000f, vw, vh)
        assertEquals(ViewportState.MAX_SCALE, maxS, 0.00001f)
        assertEquals(8f, vp.scale, 0.00001f)

        // 夹到边界后，不动点仍应保持（scale 不变 → 世界映射不变）
        val p1 = vp.screenToWorld(fx, fy, vw, vh)
        vp.zoomAt(fx, fy, 2f, vw, vh)
        val p2 = vp.screenToWorld(fx, fy, vw, vh)
        assertEquals(p1[0], p2[0], 0.01f)
        assertEquals(p1[1], p2[1], 0.01f)
    }

    @Test
    fun fitPlacesAllBoundsInsideViewportWithPadding() {
        val vp = ViewportState(centerX = 999f, centerY = -999f, scale = 5f)
        val bounds = CanvasBounds(100f, 50f, 1100f, 650f) // 1000 x 600
        val vw = 1200f
        val vh = 1000f
        val pad = 50f
        assertTrue(vp.fit(bounds, vw, vh, pad))

        val tl = vp.worldToScreen(bounds.left, bounds.top, vw, vh)
        val br = vp.worldToScreen(bounds.right, bounds.bottom, vw, vh)
        assertTrue("left inside padding: ${tl[0]}", tl[0] >= pad - 0.5f)
        assertTrue("top inside padding: ${tl[1]}", tl[1] >= pad - 0.5f)
        assertTrue("right inside padding: ${br[0]}", br[0] <= vw - pad + 0.5f)
        assertTrue("bottom inside padding: ${br[1]}", br[1] <= vh - pad + 0.5f)
        assertEquals(vw / 2f, (tl[0] + br[0]) / 2f, 0.5f)
        assertEquals(vh / 2f, (tl[1] + br[1]) / 2f, 0.5f)

        // 超大包围盒 → 夹到 MIN_SCALE
        vp.fit(CanvasBounds(0f, 0f, 1_000_000f, 1_000_000f), vw, vh, 0f)
        assertEquals(ViewportState.MIN_SCALE, vp.scale, 0.00001f)
    }

    @Test
    fun fitAccountsForViewportRotation() {
        val vp = ViewportState(rotationDeg = 90f)
        val bounds = CanvasBounds(0f, 0f, 2000f, 200f)
        val vw = 1000f
        val vh = 1000f
        assertTrue(vp.fit(bounds, vw, vh, 0f))
        // 旋转 90° 后 2000 宽在屏幕上占纵向 2000 → scale = 0.5
        assertEquals(0.5f, vp.scale, 0.001f)
    }

    // ───────────────────────── 命中 ─────────────────────────

    @Test
    fun hitTestRespectsViewportAndTopmostOrder() {
        val a = BlockRect.of(1L, 0f, 0f, 200f, 100f)
        val b = BlockRect.of(2L, 100f, 20f, 200f, 100f)
        val vp = ViewportState(centerX = 100f, centerY = 60f, scale = 2f)
        val vw = 800f
        val vh = 600f
        val rects = listOf(a, b)

        // b 独占区域
        val s1 = vp.worldToScreen(280f, 100f, vw, vh)
        assertEquals(2L, CanvasHitTest.hitScreen(vp, vw, vh, rects, s1[0], s1[1])?.id)
        // 重叠区域 → 后画的 b 在上
        val s2 = vp.worldToScreen(150f, 50f, vw, vh)
        assertEquals(2L, CanvasHitTest.hitScreen(vp, vw, vh, rects, s2[0], s2[1])?.id)
        // 空白
        val s3 = vp.worldToScreen(900f, 900f, vw, vh)
        assertNull(CanvasHitTest.hitScreen(vp, vw, vh, rects, s3[0], s3[1]))

        // 预留 rotation 的命中
        val rotated = BlockRect.of(3L, 0f, 0f, 200f, 100f, rotation = 90f)
        assertTrue(rotated.contains(100f, 140f))   // 旋转后竖向延伸到 y=150
        assertTrue(!rotated.contains(190f, 50f))   // 原矩形右侧不再是块内
    }

    // ───────────────────────── LOD ─────────────────────────

    @Test
    fun lodNominalThresholdsAndHysteresis() {
        assertEquals(CanvasLod.FAR, CanvasLodPolicy.nominal(0.10f))
        assertEquals(CanvasLod.FAR, CanvasLodPolicy.nominal(0.179f))
        assertEquals(CanvasLod.MID, CanvasLodPolicy.nominal(0.18f))
        assertEquals(CanvasLod.MID, CanvasLodPolicy.nominal(0.549f))
        assertEquals(CanvasLod.NEAR, CanvasLodPolicy.nominal(0.55f))

        // mid → near 需要到 0.58；near 掉到 0.53 还保持
        assertEquals(CanvasLod.MID, CanvasLodPolicy.levelFor(0.56f, CanvasLod.MID))
        assertEquals(CanvasLod.NEAR, CanvasLodPolicy.levelFor(0.58f, CanvasLod.MID))
        assertEquals(CanvasLod.NEAR, CanvasLodPolicy.levelFor(0.53f, CanvasLod.NEAR))
        assertEquals(CanvasLod.MID, CanvasLodPolicy.levelFor(0.51f, CanvasLod.NEAR))

        // far ↔ mid 迟滞：0.19 留在 far，0.20 才进 mid；0.17 留在 mid，0.15 才回 far
        assertEquals(CanvasLod.FAR, CanvasLodPolicy.levelFor(0.19f, CanvasLod.FAR))
        assertEquals(CanvasLod.MID, CanvasLodPolicy.levelFor(0.20f, CanvasLod.FAR))
        assertEquals(CanvasLod.MID, CanvasLodPolicy.levelFor(0.17f, CanvasLod.MID))
        assertEquals(CanvasLod.FAR, CanvasLodPolicy.levelFor(0.15f, CanvasLod.MID))

        // 大跨度跳变直接落到目标档
        assertEquals(CanvasLod.FAR, CanvasLodPolicy.levelFor(0.05f, CanvasLod.NEAR))
        assertEquals(CanvasLod.NEAR, CanvasLodPolicy.levelFor(2.0f, CanvasLod.FAR))
    }

    // ───────────────────────── 持久化 / 默认排布 ─────────────────────────

    @Test
    fun placementCodecRoundTripReservesFieldsAndScalesDensity() {
        val saved = mapOf(
            7L to BlockPlacement(12.5f, -30f, rotation = 45f, chart = "bar", surface = "CYLINDER")
        )
        val json = BlockPlacementCodec.encode(saved, 2f)
        val back = BlockPlacementCodec.decode(json, 2f)
        val p = back[7L]
        assertNotNull(p)
        assertEquals(12.5f, p!!.x, 0.01f)
        assertEquals(-30f, p.y, 0.01f)
        assertEquals(45f, p.rotation, 0.01f)
        assertEquals("bar", p.chart)
        assertEquals("CYLINDER", p.surface)

        // 密度从 2 变 4：坐标按 2 倍换算，保证还是同一 dp 布局
        val hi = BlockPlacementCodec.decode(json, 4f)
        assertEquals(25f, hi[7L]!!.x, 0.01f)
        assertEquals(-60f, hi[7L]!!.y, 0.01f)

        assertTrue(BlockPlacementCodec.decode("not a json", 2f).isEmpty())
        assertTrue(BlockPlacementCodec.decode(null, 2f).isEmpty())
    }

    @Test
    fun placementStorePersistsInOwnPrefsAndLeavesNoteFieldsAlone() {
        val density = ctx.resources.displayMetrics.density
        val note = Note(
            id = 42L, title = "画布测试", folder = "剧情",
            hx = 11f, hy = 22f, isHome = true, fx = 33f, fy = 44f, hasFXY = true
        )

        // 在「shinian」prefs 里放一个哨兵键，确认画布保存不会碰它
        ctx.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit()
            .putString("sentinel", "keep").commit()

        val placements = mutableMapOf(note.id to BlockPlacement(333f, 444f, rotation = 15f))
        assertTrue(BlockPlacementStore.save(ctx, placements, density))
        val loaded = BlockPlacementStore.load(ctx, density)
        assertEquals(333f, loaded[note.id]!!.x, 0.01f)
        assertEquals(444f, loaded[note.id]!!.y, 0.01f)
        assertEquals(15f, loaded[note.id]!!.rotation, 0.01f)

        // 独立 prefs 文件里确实有坐标 JSON
        val canvasPrefs = ctx.getSharedPreferences(BlockPlacementStore.PREFS_NAME, Context.MODE_PRIVATE)
        assertNotNull(canvasPrefs.getString(BlockPlacementStore.KEY_PLACEMENTS, null))
        // 原 shinian prefs 未被改动
        val shinian = ctx.getSharedPreferences("shinian", Context.MODE_PRIVATE)
        assertEquals("keep", shinian.getString("sentinel", null))

        // note 的首页/文件夹坐标仍是原值（对象未被画布逻辑触碰）
        assertEquals(11f, note.hx, 0.001f)
        assertEquals(22f, note.hy, 0.001f)
        assertTrue(note.isHome)
        assertEquals(33f, note.fx, 0.001f)
        assertEquals(44f, note.fy, 0.001f)
        assertTrue(note.hasFXY)
    }

    @Test
    fun autoLayoutUses48dpHorizontalAnd36dpVerticalGaps() {
        val sizes = listOf(
            BlockSize(1L, 260f, 100f),
            BlockSize(2L, 260f, 150f),
            BlockSize(3L, 260f, 80f),
            BlockSize(4L, 260f, 90f)
        )
        val density = 2f
        val grid = BlockAutoLayout.grid(sizes, density)
        // 4 块 → 2 列
        assertEquals(48f * density, grid[2L]!!.x - (grid[1L]!!.x + 260f), 0.001f)
        // 第二行 y = 第一行最高块 + 36dp
        assertEquals(150f + 36f * density, grid[3L]!!.y, 0.001f)
        assertEquals(grid[3L]!!.y, grid[4L]!!.y, 0.001f)
        assertEquals(48f * density, grid[4L]!!.x - (grid[3L]!!.x + 260f), 0.001f)
    }

    // ───────────────────────── View 行为 ─────────────────────────

    private fun testNotes(): List<Note> = listOf(
        Note(
            id = 101L,
            title = "块一",
            content = RichText.fromPlain("第一段正文，用来验证 Flow 块排版。\n第二行文字。"),
            updatedAt = 1000L
        ),
        Note(
            id = 102L,
            title = "块二",
            content = RichText.fromPlain("另一块的内容。"),
            updatedAt = 2000L
        )
    )

    private fun makeView(notes: List<Note> = testNotes()): InfiniteCanvasView {
        val v = InfiniteCanvasView(ctx)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 1080, 1920)
        v.setNotes(notes)
        return v
    }

    private fun singleEvent(action: Int, x: Float, y: Float, downTime: Long, eventTime: Long): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0)

    private fun twoPointerEvent(
        action: Int, x0: Float, y0: Float, x1: Float, y1: Float, downTime: Long, eventTime: Long
    ): MotionEvent {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER },
            MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply { x = x0; y = y0; pressure = 1f; size = 1f },
            MotionEvent.PointerCoords().apply { x = x1; y = y1; pressure = 1f; size = 1f }
        )
        return MotionEvent.obtain(
            downTime, eventTime, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0
        )
    }

    private fun drawOnce(v: InfiniteCanvasView) {
        val bmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        bmp.recycle()
    }

    @Test
    fun viewMeasuresBlocksDrawsAllLodsAndCachesMidBitmaps() {
        val view = makeView()
        assertEquals(2, view.blockCount())
        val b0 = view.allBlocks[0]
        assertEquals(260f * ctx.resources.displayMetrics.density.coerceAtLeast(0.1f), b0.widthPx, 0.5f)
        assertTrue("块高应大于 0", b0.heightPx > 0f)
        assertNotNull("应完成 FlowLayout 排版", b0.layout)

        // 初始自动网格位置已落盘（48/36dp 间距可被后续读取）
        val stored = BlockPlacementStore.load(ctx, ctx.resources.displayMetrics.density)
        assertTrue(stored.containsKey(101L))
        assertTrue(stored.containsKey(102L))

        view.viewport.reset()
        view.viewport.centerX = 300f
        view.viewport.centerY = 100f

        // NEAR
        view.viewport.scale = 1.0f
        drawOnce(view)
        assertEquals(CanvasLod.NEAR, view.lod)

        // MID：懒生成位图
        view.viewport.scale = 0.30f
        drawOnce(view)
        assertEquals(CanvasLod.MID, view.lod)
        assertTrue("mid 应生成块位图缓存", view.midCacheCount() >= 1)

        // 迟滞：0.20 仍留在 MID（未跌破 0.16）
        view.viewport.scale = 0.20f
        drawOnce(view)
        assertEquals(CanvasLod.MID, view.lod)

        // FAR
        view.viewport.scale = 0.10f
        drawOnce(view)
        assertEquals(CanvasLod.FAR, view.lod)

        // 回升：0.19 仍留在 FAR（未到 0.20）
        view.viewport.scale = 0.19f
        drawOnce(view)
        assertEquals(CanvasLod.FAR, view.lod)

        view.viewport.scale = 0.25f
        drawOnce(view)
        assertEquals(CanvasLod.MID, view.lod)

        view.viewport.scale = 0.60f
        drawOnce(view)
        assertEquals(CanvasLod.NEAR, view.lod)
    }

    @Test
    fun blankDragPansViewportWithoutMovingBlocks() {
        val view = makeView()
        view.viewport.reset()
        assertNull(view.hitTestScreen(10f, 10f))

        val placementBefore = view.allBlocks[0].placement.x to view.allBlocks[0].placement.y
        val cx0 = view.viewport.centerX
        val cy0 = view.viewport.centerY

        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 10f, 10f, 0, 0))
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 110f, 60f, 0, 16))
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_UP, 110f, 60f, 0, 32))

        // scale=1：屏幕位移 (100,50) → 视口中心反向移动
        assertEquals(cx0 - 100f, view.viewport.centerX, 0.5f)
        assertEquals(cy0 - 50f, view.viewport.centerY, 0.5f)
        assertEquals(placementBefore.first, view.allBlocks[0].placement.x, 0.001f)
        assertEquals(placementBefore.second, view.allBlocks[0].placement.y, 0.001f)
    }

    @Test
    fun blockDragMovesPlacementAndPersistsToPrefs() {
        val view = makeView()
        val b = view.allBlocks[0]
        val rect = b.toRect()
        view.viewport.reset()
        view.viewport.centerX = rect.centerX
        view.viewport.centerY = rect.centerY

        val cx = 540f
        val cy = 960f
        val hit = view.hitTestScreen(cx, cy)
        assertNotNull(hit)
        assertEquals(b.noteId, hit!!.noteId)

        val x0 = b.placement.x
        val y0 = b.placement.y
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, cx, cy, 0, 0))
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, cx + 120f, cy + 60f, 0, 16))
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_UP, cx + 120f, cy + 60f, 0, 32))

        assertEquals(x0 + 120f, b.placement.x, 0.5f)
        assertEquals(y0 + 60f, b.placement.y, 0.5f)

        val saved = BlockPlacementStore.load(ctx, ctx.resources.displayMetrics.density)[b.noteId]
        assertNotNull("拖完应写入独立 prefs", saved)
        assertEquals(b.placement.x, saved!!.x, 0.01f)
        assertEquals(b.placement.y, saved!!.y, 0.01f)
    }

    @Test
    fun tappingBlockInvokesCallbacks() {
        val view = makeView()
        val b = view.allBlocks[0]
        val rect = b.toRect()
        view.viewport.reset()
        view.viewport.centerX = rect.centerX
        view.viewport.centerY = rect.centerY
        val cx = 540f
        val cy = 960f

        var taps = 0
        var doubles = 0
        view.onBlockTap = { taps++ }
        view.onBlockDoubleTap = { doubles++ }

        // 单击
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, cx, cy, 0, 0))
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_UP, cx, cy, 0, 20))
        assertEquals(1, taps)
        assertEquals(0, doubles)

        // 紧接着第二次点 → 双击
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, cx, cy, 30, 40))
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_UP, cx, cy, 30, 50))
        assertEquals(1, doubles)
    }

    @Test
    fun twoFingerPinchZoomsAroundMidpoint() {
        val view = makeView()
        view.viewport.reset()
        val vw = 1080f
        val vh = 1920f
        val midX = 540f
        val midY = 500f
        val worldBefore = view.viewport.screenToWorld(midX, midY, vw, vh)

        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 440f, 500f, 0, 0))
        view.dispatchTouchEvent(
            twoPointerEvent(
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                440f, 500f, 640f, 500f, 0, 10
            )
        )
        // 双指从间距 200 拉到 400（中点保持 540,500）
        view.dispatchTouchEvent(twoPointerEvent(MotionEvent.ACTION_MOVE, 340f, 500f, 740f, 500f, 0, 20))

        assertEquals(2f, view.viewport.scale, 0.01f)
        val worldAfter = view.viewport.screenToWorld(midX, midY, vw, vh)
        assertEquals(worldBefore[0], worldAfter[0], 0.5f)
        assertEquals(worldBefore[1], worldAfter[1], 0.5f)

        view.dispatchTouchEvent(
            twoPointerEvent(
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                340f, 500f, 740f, 500f, 0, 30
            )
        )
        view.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_UP, 340f, 500f, 0, 40))
    }

    @Test
    fun fitAndResetZoomApisWorkOnMeasuredView() {
        val view = makeView()
        view.fitAll()
        val s = view.viewport.scale
        assertTrue("fit 后 scale 应合理: $s", s > 0.02f && s <= 8f)
        // 所有块都应在视口内
        val vw = 1080f
        val vh = 1920f
        for (b in view.allBlocks) {
            val c = view.viewport.worldToScreen(b.placement.x + b.widthPx / 2f, b.placement.y + b.heightPx / 2f, vw, vh)
            assertTrue(c[0] >= 0f && c[0] <= vw)
            assertTrue(c[1] >= 0f && c[1] <= vh)
        }
        view.resetZoom100()
        assertEquals(1f, view.viewport.scale, 0.0001f)
    }

    @Test
    fun infiniteCanvasActivityOpensWithoutCrash() {
        // 即使 Room 在当前环境不可用（如 aarch64 上 Robolectric LEGACY SQLite 无原生库），
        // Activity 也应优雅地以空画布打开而不是崩溃。
        val controller = Robolectric.buildActivity(InfiniteCanvasActivity::class.java).setup()
        assertNotNull(controller.get())
        controller.pause().stop().destroy()
    }
}
