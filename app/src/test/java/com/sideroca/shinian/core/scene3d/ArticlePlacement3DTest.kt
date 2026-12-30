package com.sideroca.shinian.core.scene3d

import com.sideroca.shinian.core.space.ArticleBlockTransform
import com.sideroca.shinian.core.scene.SceneArticleBlock
import com.sideroca.shinian.core.ui.UiPageSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticlePlacement3DTest {

    @Test
    fun verticalFlatAndHeightSpacing() {
        val vertical = ArticlePlacements.vertical(
            "a", x = 10f, z = 20f, floorY = 5f, width = 100f, height = 200f, depth = 4f
        )
        assertEquals(10f, vertical.position.x, 1e-4f)
        assertEquals(105f, vertical.position.y, 1e-4f) // floorY + height/2
        assertEquals(20f, vertical.position.z, 1e-4f)
        assertTrue(vertical.isVertical())
        assertFalse(vertical.isLyingFlat())
        assertTrue(ArticlePlacements.validate(vertical).isEmpty())

        val flat = ArticlePlacements.flatOnFloor(
            "b", x = 10f, z = 20f, floorY = 5f, width = 100f, height = 200f, depth = 4f
        )
        assertEquals(7f, flat.position.y, 1e-4f) // floorY + depth/2
        assertTrue(flat.isLyingFlat())
        assertFalse(flat.isVertical())
        assertEquals(1f, flat.normal().y, 1e-4f)
        assertTrue(ArticlePlacements.validate(flat).isEmpty())

        // 同 XZ 不同楼层高度：高度差 = floorSpacing
        val floor2Y = ArticlePlacements.floorY(1, 120f, baseY = 5f)
        val flat2 = ArticlePlacements.flatOnFloor(
            "b2", x = 10f, z = 20f, floorY = floor2Y, width = 100f, height = 200f, depth = 4f
        )
        assertEquals(120f, flat2.position.y - flat.position.y, 1e-3f)
        assertTrue(flat2.isLyingFlat())
        assertTrue(ArticlePlacements.validate(flat2).isEmpty())

        assertEquals(100f, ArticlePlacements.heightOffset(2, 50f), 1e-4f)
        val raised = ArticlePlacements.withHeightLevel(flat2, 2, 50f)
        assertEquals(flat2.position.y + 100f, raised.position.y, 1e-3f)

        val free = ArticlePlacements.free(
            "c", Vec3(1f, 2f, 3f),
            rotationDeg = Vec3(30f, 40f, 50f),
            rotationQuat = Quat.fromEulerDeg(10f, 20f, 30f)
        )
        assertEquals(ArticlePlacementMode.FREE, free.mode)
        assertTrue(ArticlePlacements.validate(free).none { it.isError })
        val transform = free.toTransform3D()
        assertEquals(free.orientation().x, transform.rotationQuat!!.x, 1e-5f)
    }

    @Test
    fun from2DBlockToVerticalAndFloorPose() {
        val block = SceneArticleBlock(
            articleId = "a1",
            transform = ArticleBlockTransform(
                x = 12f, y = -30f, scaleX = 2f, scaleY = 0.5f, rotationDeg = 45f
            ),
            width = 100f, height = 200f, zIndex = 3
        )
        val vertical = ArticlePlacements.from2D(block, mode = ArticlePlacementMode.VERTICAL, depth = 4f, z = 7f)
        assertEquals("a1", vertical.articleId)
        assertEquals(12f, vertical.position.x, 1e-4f)
        assertEquals(-30f, vertical.position.y, 1e-4f)
        assertEquals(7f, vertical.position.z, 1e-4f)
        assertEquals(200f, vertical.width, 1e-3f)
        assertEquals(100f, vertical.height, 1e-3f)
        assertEquals(4f, vertical.depth, 1e-4f)
        assertEquals(3, vertical.layer)
        assertEquals(45f, vertical.rotationDeg.z, 1e-4f)
        assertTrue(vertical.isVertical())
        assertTrue(ArticlePlacements.validate(vertical).none { it.isError })

        val flat = ArticlePlacements.from2D(block, mode = ArticlePlacementMode.FLOOR, depth = 4f, floorY = 10f)
        assertEquals(12f, flat.position.x, 1e-4f)
        assertEquals(12f, flat.position.y, 1e-4f) // floorY + depth/2
        assertEquals(-30f, flat.position.z, 1e-4f) // 2D y -> 世界 Z
        assertEquals(200f, flat.width, 1e-3f)
        assertEquals(100f, flat.height, 1e-3f)
        assertEquals(ArticlePlacements.FLOOR_ROTATION_X_DEG, flat.rotationDeg.x, 1e-4f)
        assertEquals(45f, flat.rotationDeg.y, 1e-4f)
        assertTrue(flat.isLyingFlat())
        assertTrue(ArticlePlacements.validate(flat).none { it.isError })
    }

    @Test
    fun validationCatchesBadPoseAndModeMismatch() {
        val bad = ArticlePlacement3D(
            articleId = "",
            position = Vec3(Float.NaN, 0f, 0f),
            width = 0f, height = -1f,
            rotationQuat = Quat(0f, 0f, 0f, 0f),
            mode = ArticlePlacementMode.FLOOR
        )
        val errors = ArticlePlacements.validate(bad).filter { it.isError }.map { it.path }.toSet()
        assertTrue("articleId" in errors)
        assertTrue("position" in errors)
        assertTrue("width" in errors)
        assertTrue("height" in errors)
        assertTrue("rotationQuat" in errors)
        assertTrue("mode" in errors)

        val verticalFlat = ArticlePlacements.flatOnFloor("x").copy(
            rotationDeg = Vec3(0f, 0f, 0f), mode = ArticlePlacementMode.VERTICAL
        )
        assertTrue(ArticlePlacements.validate(verticalFlat).any { it.isError && it.path == "mode" })

        val floorVertical = ArticlePlacements.vertical("x").copy(mode = ArticlePlacementMode.FLOOR)
        assertTrue(ArticlePlacements.validate(floorVertical).any { it.isError && it.path == "mode" })

        val nonUnit = ArticlePlacements.free("q", Vec3.ZERO, rotationQuat = Quat(0f, 0f, 0f, 2f))
        val issues = ArticlePlacements.validate(nonUnit)
        assertTrue(issues.any { !it.isError && it.path == "rotationQuat" })
        assertTrue(issues.none { it.isError })
    }

    @Test
    fun projectionHitAndPanelReuse() {
        val article = ArticlePlacement3D(
            articleId = "art", position = Vec3.ZERO,
            width = 2f, height = 2f, depth = 0.1f,
            mode = ArticlePlacementMode.VERTICAL
        )
        val cam = Camera3D(
            position = Vec3(0f, 0f, 5f), target = Vec3.ZERO,
            fovYDeg = 60f, near = 0.1f, far = 100f,
            viewport = Viewport3D(200f, 200f)
        )
        val scene = ArticlePlacements.sceneWithArticles("s", listOf(article), camera = cam)
        val projected = ArticlePlacements.project(article, cam)
        assertNotNull(projected)
        assertEquals(article.articleId, projected!!.objectId)
        assertEquals(100f, projected.center.screen.x, 1e-2f)
        assertEquals(100f, projected.center.screen.y, 1e-2f)
        assertEquals(1, ArticlePlacements.projectAll(listOf(article), cam).size)

        val frame = SceneFrameBuilder3D.build(scene, camera = cam)
        assertEquals(1, frame.items.size)
        assertEquals("article", frame.items[0].kind)

        val hit = ArticlePlacements.hitTest(scene, listOf(article), Vec2(100f, 100f))
        assertNotNull(hit)
        assertEquals("art", hit!!.articleId)
        assertEquals(0.5f, hit.u, 1e-2f)
        assertEquals(0.5f, hit.v, 1e-2f)
        assertTrue(hit.distance > 0f)
        assertNull(ArticlePlacements.hitTest(scene, listOf(article), Vec2(1f, 1f)))

        val hidden = article.copy(visible = false)
        assertNull(ArticlePlacements.project(hidden, cam))
        val hiddenScene = ArticlePlacements.sceneWithArticles("s", listOf(hidden), camera = cam)
        assertNull(ArticlePlacements.hitTest(hiddenScene, listOf(hidden), Vec2(100f, 100f)))

        // 可复用 SceneUiPanel3D 承载页面内容
        val panel = article.toSceneUiPanel3D(UiPageSpec(pageId = "note"))
        assertEquals("art", panel.id)
        assertEquals(2f, panel.width, 1e-4f)
        assertEquals(2f, panel.height, 1e-4f)
        assertEquals(0.1f, panel.thickness, 1e-4f)
        assertEquals(article.position, panel.transform.position)
    }
}
