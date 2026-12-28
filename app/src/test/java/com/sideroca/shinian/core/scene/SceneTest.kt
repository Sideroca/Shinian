package com.sideroca.shinian.core.scene

import com.sideroca.shinian.core.space.ArticleBlockTransform
import com.sideroca.shinian.core.space.CameraState
import com.sideroca.shinian.core.space.Vec2
import com.sideroca.shinian.core.space.Viewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {

    @Test
    fun zoomingOutDisablesCaretAndTextEditingBelowThreshold() {
        val block = SceneArticleBlock("a", ArticleBlockTransform(scaleX = 1f, scaleY = 1f))
        val policy = ZoomEditPolicy(minEditableEffectiveScale = 0.55f)
        assertTrue(SceneMath.canEditText(block, CameraState(zoom = 1f), policy))
        assertTrue(SceneMath.canEditText(block, CameraState(zoom = 0.55f), policy))
        assertFalse(SceneMath.canEditText(block, CameraState(zoom = 0.54f), policy))
        // 块自身缩放也会影响有效缩放
        val shrunk = block.copy(transform = block.transform.copy(scaleX = 0.5f, scaleY = 0.5f))
        assertFalse(SceneMath.canEditText(shrunk, CameraState(zoom = 1f), policy))
    }

    @Test
    fun hitArticleUsesInverseCameraAndBlockTransform() {
        val block = SceneArticleBlock(
            "note-1",
            ArticleBlockTransform(x = 300f, y = 200f, scaleX = 0.8f, scaleY = 0.8f, rotationDeg = 25f),
            width = 400f, height = 1000f, zIndex = 1
        )
        val camera = CameraState(centerX = 500f, centerY = 500f, zoom = 1.4f, rotationDeg = -10f)
        val vp = Viewport(1080f, 2400f)
        val toScreen = SceneMath.articleToScreen(block, camera, vp)
        val insideLocal = Vec2(50f, 100f)
        val screen = toScreen.map(insideLocal)
        val hit = SceneMath.hitArticle(listOf(block), camera, vp, screen)
        assertNotNull(hit)
        assertEquals("note-1", hit!!.articleId)

        val farScreen = toScreen.map(Vec2(900f, 100f))
        assertNull(SceneMath.hitArticle(listOf(block), camera, vp, farScreen))
    }
}
