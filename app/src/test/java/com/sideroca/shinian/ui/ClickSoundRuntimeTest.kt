package com.sideroca.shinian.ui

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.sideroca.shinian.LogActivity
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiClickSoundRole
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiPack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 全局点击分发 Robolectric：真点击响一次；拖动/长按不响；空白走 tap；控件走专属 clickSound。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClickSoundRuntimeTest {

    private lateinit var app: Context
    private val captured = ArrayList<ClickSoundTapInfo>()

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        try {
            app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        } catch (_: Throwable) {}
        Settings.init(app as android.app.Application)
        Settings.setClickSoundEnabled(true)
        ClickSoundRuntime.testSink = { captured.add(it) }
        ClickSoundRuntime.resetForTest()
        captured.clear()
    }

    @After
    fun tearDown() {
        ClickSoundRuntime.testSink = null
        ClickSoundRuntime.resetForTest()
    }

    private fun touch(root: View, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long) {
        val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        try {
            ClickSoundRuntime.onRootTouch(root, null, "home", ev)
        } finally {
            ev.recycle()
        }
    }

    @Test
    fun realTapFiresOnceWithControlOverrideAndBlankUsesTap() {
        val controlFile = File(app.filesDir, "clicks/test_control.ogg").apply {
            parentFile?.mkdirs(); writeBytes(byteArrayOf(1, 2, 3))
        }
        val tapFile = File(app.filesDir, "clicks/test_tap.ogg").apply {
            parentFile?.mkdirs(); writeBytes(byteArrayOf(1, 2, 3))
        }
        Settings.setBlankClickSoundPath(tapFile.absolutePath)
        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "home.search" to UiControlOverride("home.search", clickSound = controlFile.absolutePath)
                )
            )
        )
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        ClickSoundRuntime.installActivity(activity)
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        root.tag = "ui_page_spec:home@test"
        val btn = Button(activity).apply {
            text = "搜索"
            UiControlTags.tag(this, "home.search")
            setOnClickListener { }
        }
        root.addView(btn, ViewGroup.LayoutParams(100, 100))
        root.measure(
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 800, 800)
        btn.layout(0, 0, 100, 100)

        val t0 = SystemClock.uptimeMillis()
        touch(root, MotionEvent.ACTION_DOWN, 20f, 20f, t0, t0)
        touch(root, MotionEvent.ACTION_UP, 22f, 21f, t0, t0 + 80)

        assertEquals("一次点击只应触发一次", 1, captured.size)
        val hit = captured[0]
        assertEquals("home", hit.page)
        assertEquals("home.search", hit.controlId)
        assertEquals(UiClickSoundRole.CONTROL, hit.role)
        assertEquals(controlFile.absolutePath, hit.resolution.path)
        assertEquals("override", hit.resolution.source)

        // 空白区域：走设置里的空白点击音
        captured.clear()
        touch(root, MotionEvent.ACTION_DOWN, 400f, 400f, t0 + 500, t0 + 500)
        touch(root, MotionEvent.ACTION_UP, 401f, 401f, t0 + 500, t0 + 580)
        assertEquals(1, captured.size)
        assertEquals(UiClickSoundRole.BLANK, captured[0].role)
        assertEquals(tapFile.absolutePath, captured[0].resolution.path)
        assertEquals("settings.blank", captured[0].resolution.source)

        // 拖动 / 长按：不响
        captured.clear()
        touch(root, MotionEvent.ACTION_DOWN, 20f, 20f, t0 + 1000, t0 + 1000)
        touch(root, MotionEvent.ACTION_MOVE, 60f, 20f, t0 + 1000, t0 + 1040)
        touch(root, MotionEvent.ACTION_UP, 60f, 20f, t0 + 1000, t0 + 1080)
        assertTrue("拖动不应响", captured.isEmpty())

        touch(root, MotionEvent.ACTION_DOWN, 20f, 20f, t0 + 1500, t0 + 1500)
        touch(root, MotionEvent.ACTION_UP, 20f, 20f, t0 + 1500, t0 + 1900)
        assertTrue("长按不应响", captured.isEmpty())
    }

    @Test
    fun warmUpCreatesBuiltinClickAndDefaultPlayDoesNotCrash() {
        UiClickSound.reset()
        UiClickSound.warmUp(app)
        val builtin = listOf(
            File(app.cacheDir ?: app.filesDir, "shinian_builtin_click_v1.wav"),
            File(app.filesDir, "shinian_builtin_click_v1.wav")
        ).firstOrNull { it.exists() }
            ?: File(app.cacheDir ?: app.filesDir, "shinian_builtin_click_v1.wav")
        assertTrue("应生成内置默认点击音", builtin.exists())
        assertTrue("内置 WAV 应有内容", builtin.length() > 44L)
        UiClickSound.play(app, null)
        UiClickSound.play(app, File(app.filesDir, "no_such_sound.ogg").absolutePath)
        assertFalse("不存在的路径不应变成可播放文件", UiClickSound.resolveFile(app, "/no/such/path.ogg") != null)
    }
}
