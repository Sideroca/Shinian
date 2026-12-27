package com.sideroca.shinian

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowFormatPanelTest {

    private fun panelWith26(): FlowFormatPanel {
        val ctx = RuntimeEnvironment.getApplication()
        val p = FlowFormatPanel(ctx)
        val ids = listOf(
            "bold", "italic", "underline", "strike", "shadow",
            "color", "alpha", "size_down", "size_up", "quote",
            "divider", "para_gap", "indent", "paper", "cleanup",
            "hole_preview", "hole_eat", "image", "fold", "formula",
            "undo", "redo", "new_page", "video", "audio", "link"
        )
        p.setTools(ids.map { id ->
            FlowFormatPanel.Tool(id, id, onClick = { })
        })
        p.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST)
        )
        p.layout(0, 0, 1080, p.measuredHeight.coerceAtLeast(100))
        return p
    }

    @Test
    fun mapsAll26ToolsIntoOld20GridPlusSecondPage() {
        val p = panelWith26()
        assertEquals(26, p.toolCount)
        assertEquals(2, p.pageCount)
        assertEquals(0, p.pageIndexOfTool("bold"))
        assertEquals(0, p.pageIndexOfTool("formula"))
        assertEquals(1, p.pageIndexOfTool("undo"))
        assertEquals(1, p.pageIndexOfTool("link"))
        assertEquals(-1, p.pageIndexOfTool("missing"))
    }

    @Test
    fun openDrawerHidesKeyboardAndBackClosesIt() {
        val p = panelWith26()
        var hideKeyboard = 0
        p.onRequestHideKeyboard = { hideKeyboard++ }
        assertFalse(p.isDrawerOpen)
        p.openDrawer()
        assertTrue(p.isDrawerOpen)
        assertEquals(1, hideKeyboard)
        assertTrue("抽屉打开时返回键应先收起", p.onBackPressed())
        assertFalse(p.isDrawerOpen)
        assertFalse("抽屉已关时返回键不应被消费", p.onBackPressed())
        p.closeDrawer(immediate = true)
    }

    @Test
    fun closeDrawerImmediateRestoresClosedState() {
        val p = panelWith26()
        p.openDrawer()
        assertTrue(p.isDrawerOpen)
        p.closeDrawer(immediate = true)
        assertFalse(p.isDrawerOpen)
    }
}
