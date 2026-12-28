package com.sideroca.shinian.core.space

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceMathTest {

    @Test
    fun blockTransformScaleRotateTranslateOrder() {
        val block = ArticleBlockTransform(x = 100f, y = 50f, scaleX = 2f, scaleY = 2f, rotationDeg = 90f)
        val p = block.localToWorld().map(10f, 20f)
        // 缩放 (20,40) → 旋转 90 (-40,20) → 平移 (60,70)
        assertEquals(60f, p.x, 0.01f)
        assertEquals(70f, p.y, 0.01f)
    }

    @Test
    fun cameraCenterZoomRotationMapsWorldToViewportCenter() {
        val camera = CameraState(centerX = 60f, centerY = 70f, zoom = 2f, rotationDeg = 90f)
        val vp = Viewport(400f, 800f)
        val c = SpaceChain.worldToView(camera, vp).map(60f, 70f)
        assertEquals(200f, c.x, 0.01f)
        assertEquals(400f, c.y, 0.01f)
        // 世界向右 5：缩放 2 → (10,0)，相机旋转 90 的逆旋转 -90 → (0,-10)
        val right = SpaceChain.worldToView(camera, vp).map(65f, 70f)
        assertEquals(200f, right.x, 0.01f)
        assertEquals(390f, right.y, 0.01f)
    }

    @Test
    fun screenToArticleIsExactInverseAcrossBlockAndCamera() {
        val block = ArticleBlockTransform(x = 321f, y = -48f, scaleX = 1.7f, scaleY = 0.8f, rotationDeg = 33f)
        val camera = CameraState(centerX = 120f, centerY = 80f, zoom = 2.3f, rotationDeg = -17f)
        val vp = Viewport(1080f, 2400f)
        val toScreen = SpaceChain.articleToScreen(block, camera, vp)
        val back = SpaceChain.screenToArticle(block, camera, vp)
        assertNotNull(back)
        val local = Vec2(-12f, 55f)
        val screen = toScreen.map(local)
        val round = back!!.map(screen)
        assertEquals(local.x, round.x, 0.05f)
        assertEquals(local.y, round.y, 0.05f)
    }

    @Test
    fun degenerateTransformHasNoInverse() {
        val block = ArticleBlockTransform(scaleX = 0f, scaleY = 1f)
        assertNull(SpaceChain.screenToArticle(block, CameraState(), Viewport(100f, 100f)))
    }
}
