package com.sideroca.shinian.editor

import android.content.Context
import com.sideroca.shinian.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SelectionHandleStyleTest {

    @Test
    fun defaultHandleStyleIsSimpleBarAndOtherOptionsRemain() {
        val app = RuntimeEnvironment.getApplication()
        Settings.init(app)
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE)
            .edit().remove("selection_handle_style").commit()
        assertEquals("默认选区手柄应为简洁竖条", "bar", Settings.selectionHandleStyle())

        for (style in listOf("bar", "circle", "teardrop", "image")) {
            Settings.setSelectionHandleStyle(style)
            assertEquals(style, Settings.selectionHandleStyle())
        }
    }
}
