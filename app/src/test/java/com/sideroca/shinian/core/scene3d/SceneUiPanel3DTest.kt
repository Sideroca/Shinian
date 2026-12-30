package com.sideroca.shinian.core.scene3d

import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneUiPanel3DTest {

    private fun sampleSpec(): UiPageSpec = UiPageSpec(
        pageId = "look",
        title = "外观",
        version = 1,
        root = UiNode.Column(
            id = "root",
            children = listOf(
                UiNode.ActionRef(id = "a", label = "主题", actionId = "look.theme", controlId = "look.theme"),
                UiNode.ActionRef(id = "b", label = "字体", actionId = "look.font", controlId = "look.font")
            )
        )
    )

    private fun samplePanel(): SceneUiPanel3D = SceneUiPanels.create(
        id = "panel1",
        pageSpec = sampleSpec(),
        transform = Transform3D(position = Vec3.ZERO),
        width = 2f, height = 2f, thickness = 0.1f,
        pixelWidth = 512, pixelHeight = 256
    )

    private fun camera(): Camera3D = Camera3D(
        position = Vec3(0f, 0f, 5f), target = Vec3.ZERO,
        fovYDeg = 60f, near = 0.1f, far = 100f,
        viewport = Viewport3D(200f, 200f)
    )

    @Test
    fun createDraftHitRegionsAndValidate() {
        val panel = samplePanel()
        assertEquals("look", panel.pageId)
        assertEquals(2, panel.hitRegions.size)
        assertEquals("look.theme", panel.hitRegions[0].controlId)
        assertEquals("look.theme", panel.hitRegions[0].actionId)
        assertEquals(0f, panel.hitRegions[0].top, 1e-6f)
        assertEquals(0.5f, panel.hitRegions[0].bottom, 1e-6f)
        assertEquals(0.5f, panel.hitRegions[1].top, 1e-6f)
        assertEquals(1f, panel.hitRegions[1].bottom, 1e-6f)
        assertEquals(2f, panel.size.width, 1e-6f)
        assertEquals(2f, panel.size.height, 1e-6f)
        assertEquals(0.1f, panel.size.depth, 1e-6f)
        assertTrue(SceneUiPanels.validate(panel).isEmpty())

        val bad = panel.copy(
            id = "",
            width = 0f,
            height = Float.NaN,
            pixelWidth = 0,
            hitRegions = listOf(SceneUiPanelHitRegion("x", left = 0.8f, right = 0.2f))
        )
        val issues = SceneUiPanels.validate(bad)
        val errorPaths = issues.filter { it.isError }.map { it.path }.toSet()
        assertTrue("id" in errorPaths)
        assertTrue("width" in errorPaths)
        assertTrue("height" in errorPaths)
        assertTrue("pixelWidth" in errorPaths)
        assertTrue("hitRegions[0]" in errorPaths)

        val custom = SceneUiPanels.create(
            "p2", sampleSpec(),
            hitRegions = listOf(SceneUiPanelHitRegion("custom", actionId = "act", left = 0f, top = 0f, right = 1f, bottom = 1f))
        )
        assertEquals(1, custom.hitRegions.size)
        assertEquals("custom", custom.hitRegions[0].controlId)
    }

    @Test
    fun contentKeyAndSceneObjectBinding() {
        val panel = samplePanel()
        assertEquals(SceneUiPanels.contentKey(panel), panel.contentKey)
        assertTrue(panel.contentKey.startsWith("uiPanel|panel1|look|"))
        assertNotEquals(panel.contentKey, panel.copy(revision = 1).contentKey)
        assertNotEquals(panel.contentKey, panel.copy(pixelWidth = 1024).contentKey)
        assertNotEquals(
            panel.contentKey,
            panel.copy(pageSpec = panel.pageSpec.copy(root = UiNode.Text(id = "t", text = "changed"))).contentKey
        )

        val obj = SceneUiPanels.toSceneObject(panel)
        assertEquals(SceneUiPanels.KIND, obj.kind)
        assertEquals("uiPanel", obj.kind)
        assertEquals(panel.id, obj.id)
        assertTrue(obj.visible)
        assertEquals(panel.size, obj.size)

        val hidden = panel.copy(displayState = SceneUiPanelDisplayState.HIDDEN)
        assertFalse(SceneUiPanels.toSceneObject(hidden).visible)
        val extracted = panel.copy(displayState = SceneUiPanelDisplayState.EXTRACTED)
        assertFalse(extracted.visibleInScene)
        assertFalse(SceneUiPanels.toSceneObject(extracted).visible)
    }

    @Test
    fun projectionAndSceneFrameBuilderUseUiPanelKind() {
        val panel = samplePanel()
        val cam = camera()
        val scene = SceneUiPanels.sceneWithPanels("ui", listOf(panel), camera = cam)
        val frame = SceneFrameBuilder3D.build(
            scene, camera = cam,
            contentKeyProvider = SceneUiPanels.contentKeyProvider(listOf(panel))
        )
        assertEquals(1, frame.items.size)
        val item = frame.items[0]
        assertEquals("uiPanel", item.kind)
        assertEquals(panel.id, item.objectId)
        assertEquals(panel.contentKey, item.contentKey)
        assertNotNull(item.projected)
        assertEquals(100f, item.projected!!.center.screen.x, 1e-2f)
        assertEquals(100f, item.projected!!.center.screen.y, 1e-2f)

        val projection = SceneUiPanels.projectPanel(panel, cam)
        assertNotNull(projection)
        assertEquals(panel.id, projection!!.panelId)
        assertEquals("look", projection.pageId)
        assertEquals(panel.contentKey, projection.contentKey)
        assertEquals(4, projection.screenCorners.size)
        assertTrue(projection.projected.viewDepth > 0f)

        val hidden = panel.copy(displayState = SceneUiPanelDisplayState.HIDDEN)
        assertNull(SceneUiPanels.projectPanel(hidden, cam))
        assertEquals(1, SceneUiPanels.projectAll(listOf(panel, hidden), cam).size)
        val hiddenFrame = SceneFrameBuilder3D.build(
            SceneUiPanels.sceneWithPanels("ui", listOf(hidden), camera = cam), camera = cam
        )
        assertTrue(hiddenFrame.items.isEmpty())
    }

    @Test
    fun uvMappingAndScreenHitTest() {
        val panel = samplePanel()
        val cam = camera()
        val local = SceneUiPanels.uvToLocal(panel, 0.25f, 0.25f)
        assertEquals(-0.5f, local.x, 1e-4f)
        assertEquals(0.5f, local.y, 1e-4f)
        assertEquals(0.05f, local.z, 1e-4f)
        val uv = SceneUiPanels.localToUv(panel, local)
        assertEquals(0.25f, uv.first, 1e-4f)
        assertEquals(0.25f, uv.second, 1e-4f)

        val projected = SceneUiPanels.projectUv(panel, cam, 0.25f, 0.25f)
        assertNotNull(projected)
        val scene = SceneUiPanels.sceneWithPanels("ui", listOf(panel), camera = cam)
        val hit = SceneUiPanels.hitTest(scene, listOf(panel), projected!!.screen)
        assertNotNull(hit)
        assertEquals(panel.id, hit!!.panelId)
        assertEquals("look.theme", hit.controlId)
        assertEquals("look.theme", hit.actionId)
        assertEquals(0.25f, hit.u, 1e-2f)
        assertEquals(0.25f, hit.v, 1e-2f)
        assertTrue(hit.distance > 0f)

        assertNull(SceneUiPanels.hitTest(scene, listOf(panel), Vec2(1f, 1f)))
        val hiddenScene = SceneUiPanels.sceneWithPanels(
            "ui", listOf(panel.copy(displayState = SceneUiPanelDisplayState.HIDDEN)), camera = cam
        )
        assertNull(SceneUiPanels.hitTest(hiddenScene, listOf(panel), projected.screen))
    }
}
