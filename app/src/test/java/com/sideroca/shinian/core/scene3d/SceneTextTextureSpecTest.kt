package com.sideroca.shinian.core.scene3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTextTextureSpecTest {

    @Test
    fun styleAndScaleSanitize() {
        val style = SceneTextStyleSpec(
            fontSizePx = -5f,
            fontWeight = 9999,
            italic = true,
            letterSpacingEm = 9f,
            lineHeightMultiplier = 0f,
            paddingPx = -3,
            maxLines = -2
        ).sanitized()
        assertEquals(1f, style.fontSizePx, 1e-6f)
        assertEquals(900, style.fontWeight)
        assertEquals(1f, style.letterSpacingEm, 1e-6f)
        assertEquals(0.5f, style.lineHeightMultiplier, 1e-6f)
        assertEquals(0, style.paddingPx)
        assertEquals(0, style.maxLines)

        val big = SceneTextTextureSpec(
            blockId = "b", text = "hi", scale = 100f, maxWidthPx = 100, maxHeightPx = 50
        )
        assertEquals(4f, big.effectiveScale, 1e-6f)
        assertEquals(400, big.layoutWidthPx)
        assertEquals(200, big.layoutMaxHeightPx)

        assertEquals(0.25f, SceneTextTextureSpec("b", scale = 0.001f).effectiveScale, 1e-6f)
        assertEquals(1f, SceneTextTextureSpec("b", scale = Float.NaN).effectiveScale, 1e-6f)
        assertNull(SceneTextTextureSpec("b", maxHeightPx = 0).layoutMaxHeightPx)
    }

    @Test
    fun textureKeyStableAndContentSensitive() {
        val base = SceneTextTextureSpec(
            blockId = "block", text = "hello",
            style = SceneTextStyleSpec(fontSizePx = 16f),
            maxWidthPx = 300, scale = 1f, revision = 1
        )
        assertTrue(base.textureKey().startsWith("text|block|"))
        assertEquals(base.textureKey(), base.copy(revision = 99).textureKey())
        assertNotEquals(base.textureKey(), base.copy(text = "hello!").textureKey())
        assertNotEquals(base.textureKey(), base.copy(style = base.style.copy(textColor = 0xFFFF0000.toInt())).textureKey())
        assertNotEquals(base.textureKey(), base.copy(style = base.style.copy(italic = true)).textureKey())
        assertNotEquals(base.textureKey(), base.copy(scale = 2f).textureKey())
        assertNotEquals(base.textureKey(), base.copy(maxWidthPx = 301).textureKey())
        assertNotEquals(base.textureKey(), base.copy(blockId = "other").textureKey())
        assertNotEquals(base.textureKey(), base.copy(maxHeightPx = 100).textureKey())
    }

    @Test
    fun dirtyLineAndRectLogic() {
        val old = listOf("a", "b", "c")
        assertNull(SceneTextDirtyLogic.changedLineRange(old, old))
        assertNull(SceneTextDirtyLogic.dirtyLines(old, old, 20, 120))

        val changed = SceneTextDirtyLogic.dirtyLines(old, listOf("a", "B", "c"), 20, 120)!!
        assertEquals(SceneDirtyRect(0, 20, 120, 40), changed)
        assertEquals(1..1, SceneTextDirtyLogic.changedLineRange(old, listOf("a", "B", "c")))

        val appended = SceneTextDirtyLogic.dirtyLines(old, listOf("a", "b", "c", "d"), 20, 120)!!
        assertEquals(SceneDirtyRect(0, 60, 120, 80), appended)

        val removed = SceneTextDirtyLogic.dirtyLines(old, listOf("a", "b"), 20, 120)!!
        assertEquals(SceneDirtyRect(0, 40, 120, 60), removed)

        val multi = SceneTextDirtyLogic.dirtyLines(
            listOf("a", "b", "c", "d"), listOf("a", "B", "c", "D"), 10, 80
        )!!
        assertEquals(SceneDirtyRect(0, 10, 80, 40), multi)

        assertEquals(SceneDirtyRect(0, 0, 40, 40), SceneDirtyRect(-10, -10, 50, 50).clamp(40, 40))
        assertNull(SceneDirtyRect(50, 50, 60, 60).clamp(40, 40))
        assertEquals(SceneDirtyRect(0, 0, 60, 60), SceneDirtyRect(0, 0, 20, 20).union(SceneDirtyRect(10, 10, 60, 60)))
        assertEquals(20, SceneTextDirtyLogic.lineHeightPx(
            SceneTextTextureSpec("b", style = SceneTextStyleSpec(fontSizePx = 10f, lineHeightMultiplier = 2f))
        ))
    }

    @Test
    fun inkBoundsAndTextureTransformDraft() {
        val stroke = SceneInkStroke(
            id = "s1",
            points = listOf(SceneInkPoint(10f, 10f), SceneInkPoint(30f, 20f)),
            widthPx = 4f
        )
        val b = stroke.bounds()!!
        assertEquals(SceneDirtyRect(8, 8, 32, 22), b)
        assertNull(SceneInkStroke("empty").bounds())

        val overlay = SceneInkOverlaySpec(
            "block",
            listOf(
                stroke,
                SceneInkStroke("s2", listOf(SceneInkPoint(50f, 60f)), widthPx = 2f)
            )
        )
        assertEquals(SceneDirtyRect(8, 8, 51, 61), overlay.bounds() ?: overlay.bounds())

        val sanitized = SceneInkPoint(Float.NaN, 5f, 3f).sanitized()
        assertEquals(0f, sanitized.x, 1e-6f)
        assertEquals(5f, sanitized.y, 1e-6f)
        assertEquals(1f, sanitized.pressure, 1e-6f)

        val identity = SceneTextureTransformSpec()
        val center = identity.mapNormalized(0.5f, 0.5f)
        assertEquals(0.5f, center.first, 1e-5f)
        assertEquals(0.5f, center.second, 1e-5f)
        val edge = identity.mapNormalized(0.25f, 0.75f)
        assertEquals(0.25f, edge.first, 1e-5f)
        assertEquals(0.75f, edge.second, 1e-5f)

        val flipped = SceneTextureTransformSpec(flipX = true).mapNormalized(0.25f, 0.75f)
        assertEquals(0.75f, flipped.first, 1e-5f)
        assertEquals(0.75f, flipped.second, 1e-5f)

        val rotated = SceneTextureTransformSpec(rotationDeg = 90f).mapNormalized(1f, 0.5f)
        assertEquals(0.5f, rotated.first, 1e-5f)
        assertEquals(1f, rotated.second, 1e-5f)

        val scaled = SceneTextureTransformSpec(scaleX = 2f).mapNormalized(1f, 0.5f)
        assertEquals(1.5f, scaled.first, 1e-5f)
        assertEquals(0.5f, scaled.second, 1e-5f)

        val offset = SceneTextureTransformSpec(offsetX = 0.1f, offsetY = 0.2f).mapNormalized(0.5f, 0.5f)
        assertEquals(0.6f, offset.first, 1e-5f)
        assertEquals(0.7f, offset.second, 1e-5f)

        val bad = SceneTextureTransformSpec(scaleX = Float.NaN, scaleY = 0f, offsetX = Float.POSITIVE_INFINITY).sanitized()
        assertNotNull(bad)
        assertEquals(1f, bad.scaleX, 1e-6f)
        assertEquals(0.01f, bad.scaleY, 1e-6f)
        assertEquals(0f, bad.offsetX, 1e-6f)
    }
}
