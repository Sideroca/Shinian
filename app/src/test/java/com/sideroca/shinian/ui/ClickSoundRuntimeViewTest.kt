package com.sideroca.shinian.ui

import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.SeekBar
import com.sideroca.shinian.LogActivity
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiClickSoundRole
import com.sideroca.shinian.core.ui.UiControlOverride
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.editor.ShinianEditorView
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.io.File

/**
 * 全局点击音 View 级测试（Robolectric）：
 * Activity Window.Callback / Dialog 窗口 / Popup 根容器 / 编辑器光标 / 首页空白与设置页 /
 * 旧原生按钮 tag-actionId-page fallback / 手势矩阵。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClickSoundRuntimeViewTest {

    private lateinit var app: Context
    private val captured = ArrayList<ClickSoundTapInfo>()
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        resetSettings(app)
        tempDir = File(app.filesDir, "click_runtime_test_tmp").apply {
            deleteRecursively()
            mkdirs()
        }
        ClickSoundRuntime.resetForTest()
        UiClickSound.reset()
        Settings.setClickSoundEnabled(true)
        ClickSoundRuntime.testSink = { captured.add(it) }
        captured.clear()
        UiControlRuntime.savePack(app, UiPack())
        ClickSoundRuntime.resetForTest()
    }

    @After
    fun tearDown() {
        ClickSoundRuntime.testSink = null
        ClickSoundRuntime.resetForTest()
        UiClickSound.reset()
        tempDir.deleteRecursively()
        resetSettings(app)
    }

    private fun resetSettings(context: Context) {
        try {
            val f = Settings::class.java.getDeclaredField("sp")
            f.isAccessible = true
            f.set(Settings, null)
        } catch (_: Throwable) {
        }
        try {
            context.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        } catch (_: Throwable) {
        }
        Settings.init(context as android.app.Application)
    }

    private fun tempSound(name: String, content: String = "audio-$name"): File {
        val f = File(tempDir, name).apply { writeText(content) }
        return f
    }

    private fun motion(action: Int, x: Float, y: Float, downTime: Long, eventTime: Long): MotionEvent =
        MotionEvent.obtain(downTime, eventTime, action, x, y, 0)

    private fun multiTouch(
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        eventTime: Long,
        pointerCount: Int,
        actionIndex: Int = 0
    ): MotionEvent {
        val props = Array(pointerCount) { i ->
            MotionEvent.PointerProperties().apply {
                id = i
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(pointerCount) { i ->
            MotionEvent.PointerCoords().apply {
                this.x = x + i * 2f
                this.y = y
                pressure = 1f
                size = 1f
            }
        }
        val masked = action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        return MotionEvent.obtain(
            downTime, eventTime, masked, pointerCount, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
    }

    private fun dispatchDrag(root: View, x0: Float, y0: Float, x1: Float, y1: Float, t0: Long, duration: Long = 80L) {
        val down = motion(MotionEvent.ACTION_DOWN, x0, y0, t0, t0)
        val move = motion(MotionEvent.ACTION_MOVE, x1, y1, t0, t0 + duration / 2)
        val up = motion(MotionEvent.ACTION_UP, x1, y1, t0, t0 + duration)
        try {
            root.dispatchTouchEvent(down)
            root.dispatchTouchEvent(move)
            root.dispatchTouchEvent(up)
        } finally {
            down.recycle(); move.recycle(); up.recycle()
        }
    }

    private fun dispatchTap(root: View, x: Float, y: Float, t0: Long, duration: Long = 70L) {
        val down = motion(MotionEvent.ACTION_DOWN, x, y, t0, t0)
        val up = motion(MotionEvent.ACTION_UP, x, y, t0, t0 + duration)
        try {
            root.dispatchTouchEvent(down)
            root.dispatchTouchEvent(up)
        } finally {
            down.recycle(); up.recycle()
        }
    }

    private fun contentRoot(activity: LogActivity): ViewGroup =
        activity.findViewById<ViewGroup>(android.R.id.content)

    private fun layoutRoot(root: ViewGroup, w: Int = 800, h: Int = 800) {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, w, h)
    }

    private fun screenCenter(v: View): Pair<Float, Float> {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return (loc[0] + v.width / 2f) to (loc[1] + v.height / 2f)
    }

    @Test
    fun activityWindowCallbackFiresOnceAndButtonClickStillWorks() {
        val controlFile = tempSound("home_search.ogg")
        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "home.search" to UiControlOverride("home.search", clickSound = controlFile.absolutePath)
                )
            )
        )
        ClickSoundRuntime.resetForTest()
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        ClickSoundRuntime.installActivity(activity)
        ClickSoundRuntime.installActivity(activity) // 幂等：App onActivityCreated+onResumed 会重复调
        val root = contentRoot(activity)
        root.tag = "ui_page_spec:home@test"
        var clicks = 0
        val btn = Button(activity).apply {
            text = "搜索"
            UiControlTags.tag(this, "home.search")
            setOnClickListener { clicks++ }
        }
        root.addView(btn, FrameLayout.LayoutParams(120, 80))
        layoutRoot(root)
        btn.layout(0, 0, 120, 80)

        val cb = activity.window.callback
        assertTrue("Activity window callback should be wrapped", cb is ClickSoundRuntime.ClickSoundWindowCallback)
        val (cx, cy) = screenCenter(btn)
        val t0 = SystemClock.uptimeMillis()
        val down = motion(MotionEvent.ACTION_DOWN, cx, cy, t0, t0)
        val up = motion(MotionEvent.ACTION_UP, cx, cy, t0, t0 + 60)
        try {
            cb.dispatchTouchEvent(down)
            cb.dispatchTouchEvent(up)
        } finally {
            down.recycle(); up.recycle()
        }
        ShadowLooper.idleMainLooper()

        assertEquals("一次真实点击只响一次", 1, captured.size)
        assertEquals("home.search", captured[0].controlId)
        assertEquals(UiClickSoundRole.CONTROL, captured[0].role)
        assertEquals(controlFile.absolutePath, captured[0].resolution.path)
        assertEquals("override", captured[0].resolution.source)
        assertEquals("包一层 Window.Callback 不能影响原按钮点击", 1, clicks)
    }

    @Test
    fun dialogWindowCallbackResolvesControlInsideDialogWindow() {
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        val dialogFile = tempSound("dialog_ok.ogg")
        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "dialog.ok" to UiControlOverride("dialog.ok", clickSound = dialogFile.absolutePath)
                )
            )
        )
        ClickSoundRuntime.resetForTest()
        var clicks = 0
        val dialog = Dialog(activity)
        val content = FrameLayout(activity)
        val btn = Button(activity).apply {
            text = "确定"
            UiControlTags.tag(this, "dialog.ok")
            setOnClickListener { clicks++ }
        }
        content.addView(btn, FrameLayout.LayoutParams(120, 80))
        dialog.setContentView(content)
        dialog.show()
        UiDialogControls.attach(activity, dialog, page = "dialog.test")
        val decor = dialog.window!!.decorView as ViewGroup
        layoutRoot(decor)
        content.measure(
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        )
        content.layout(0, 0, 800, 800)
        btn.layout(0, 0, 120, 80)
        ShadowLooper.idleMainLooper()

        val cb = dialog.window!!.callback
        assertTrue("Dialog window callback should be wrapped", cb is ClickSoundRuntime.ClickSoundWindowCallback)
        val (cx, cy) = screenCenter(btn)
        val t0 = SystemClock.uptimeMillis()
        val down = motion(MotionEvent.ACTION_DOWN, cx, cy, t0, t0)
        val up = motion(MotionEvent.ACTION_UP, cx, cy, t0, t0 + 70)
        try {
            cb.dispatchTouchEvent(down)
            cb.dispatchTouchEvent(up)
        } finally {
            down.recycle(); up.recycle()
        }
        ShadowLooper.idleMainLooper()
        dialog.dismiss()

        assertEquals(1, captured.size)
        assertEquals("dialog.ok", captured[0].controlId)
        assertEquals("dialog.test", captured[0].page)
        assertEquals(UiClickSoundRole.CONTROL, captured[0].role)
        assertEquals(dialogFile.absolutePath, captured[0].resolution.path)
        assertEquals("弹窗内按钮点击本身仍要生效", 1, clicks)
    }

    @Test
    fun clickSoundFrameLayoutHandlesTapAndSliderDragWithoutBlocking() {
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        val controlFile = tempSound("frame_btn.ogg")
        UiControlRuntime.savePack(
            app,
            UiPack(
                overrides = mapOf(
                    "home.search" to UiControlOverride("home.search", clickSound = controlFile.absolutePath)
                )
            )
        )
        ClickSoundRuntime.resetForTest()
        val frame = ClickSoundFrameLayout(activity).apply { clickSoundPageHint = "home" }
        frame.tag = "ui_page_spec:home@test"
        var clicks = 0
        val btn = Button(activity).apply {
            text = "搜索"
            UiControlTags.tag(this, "home.search")
            setOnClickListener { clicks++ }
        }
        val seek = SeekBar(activity).apply { max = 100; progress = 0 }
        frame.addView(btn, FrameLayout.LayoutParams(120, 80))
        frame.addView(seek, FrameLayout.LayoutParams(240, 80).apply { topMargin = 160 })
        val host = contentRoot(activity)
        host.tag = "ui_page_spec:home@test"
        host.addView(frame, FrameLayout.LayoutParams(600, 400))
        layoutRoot(host)
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY)
        )
        frame.layout(0, 0, 600, 400)
        btn.layout(0, 0, 120, 80)
        seek.layout(0, 160, 240, 240)
        ShadowLooper.idleMainLooper()

        val t0 = SystemClock.uptimeMillis()
        dispatchTap(frame, 30f, 30f, t0)
        ShadowLooper.idleMainLooper()
        assertEquals(1, captured.size)
        assertEquals("home.search", captured[0].controlId)
        assertEquals(controlFile.absolutePath, captured[0].resolution.path)
        assertEquals("ClickSoundFrameLayout 不能吞掉子按钮点击", 1, clicks)

        // 滑条拖动：位移超过 slop → 不响，且 SeekBar 本身仍能拖动改变进度
        captured.clear()
        val before = seek.progress
        dispatchDrag(frame, 20f, 200f, 200f, 200f, t0 + 1000, 120)
        ShadowLooper.idleMainLooper()
        assertEquals("滑条拖动不应触发点击音", 0, captured.size)
        assertTrue("滑条拖动应仍能改变进度（不能挡住控件触摸）", seek.progress > before)

        // 滑条轻点（未移动）：算一次真实点击
        dispatchTap(frame, 100f, 200f, t0 + 2000, 50)
        assertEquals(1, captured.size)
        assertEquals("frame clickSoundPageHint 应生效", "home", captured[0].page)
    }

    @Test
    fun editorTouchStillPlacesCaretAndUsesCursorSound() {
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        val cursorFile = tempSound("cursor.ogg")
        Settings.setCursorClickSoundPath(cursorFile.absolutePath)
        val frame = ClickSoundFrameLayout(activity).apply { clickSoundPageHint = "note" }
        val editor = ShinianEditorView(activity)
        val b = com.sideroca.shinian.core.model.BlockId("b")
        val article = com.sideroca.shinian.core.model.Article(
            id = "a",
            blocks = mapOf(b to com.sideroca.shinian.core.model.TextBlock(b, "hello")),
            logicalOrder = listOf(b),
            streams = listOf(
                com.sideroca.shinian.core.model.TextStream(
                    com.sideroca.shinian.core.model.StreamId("main"), 0,
                    com.sideroca.shinian.core.model.StreamAnchor(0f, 0f), listOf(b)
                )
            ),
            mediaPlacements = emptyMap()
        )
        editor.setArticle(article)
        frame.addView(editor, FrameLayout.LayoutParams(300, 240))
        activity.setContentView(frame)
        layoutRoot(frame)
        editor.layout(0, 0, 300, 240)
        editor.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
        )
        editor.layout(0, 0, 300, 240)

        val t0 = SystemClock.uptimeMillis()
        dispatchTap(frame, 60f, 40f, t0, 60)
        ShadowLooper.idleMainLooper()

        assertEquals(1, captured.size)
        assertEquals(UiClickSoundRole.CURSOR, captured[0].role)
        assertEquals(cursorFile.absolutePath, captured[0].resolution.path)
        assertEquals("settings.cursor", captured[0].resolution.source)
        assertNotNull("点编辑器本体仍要落光标（点击音不能吞触摸）", editor.session?.caret)
        // 输入法桥仍能正常提交文本（点击音系统不能影响 IME 输入）
        val ic = editor.onCreateInputConnection(android.view.inputmethod.EditorInfo())
        assertNotNull(ic)
        ic!!.commitText("Z", 1)
        val text = editor.currentArticle()!!.blocks.values
            .filterIsInstance<com.sideroca.shinian.core.model.TextBlock>()
            .joinToString("") { it.text }
        assertTrue("IME 提交仍应写入正文：$text", text.contains("Z"))
    }

    @Test
    fun legacyButtonsWithoutControlIdFallBackToActionTagPlainTagAndPageDefault() {
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        val actionFile = tempSound("action.ogg")
        val plainFile = tempSound("plain.ogg")
        val pageFile = tempSound("page_look.ogg")
        UiControlRuntime.savePack(
            app,
            UiPack(
                audio = mapOf(
                    "click.action.look.theme" to actionFile.absolutePath,
                    "click.action.look.open" to plainFile.absolutePath,
                    "click.page.look" to pageFile.absolutePath
                )
            )
        )
        ClickSoundRuntime.resetForTest()
        val frame = ClickSoundFrameLayout(activity).apply { clickSoundPageHint = "look" }
        frame.tag = "ui_page_spec:look@test"

        val actionBtn = Button(activity).apply {
            text = "动作按钮"
            UiControlTags.actionTag(this, "look.theme")
        }
        val plainBtn = Button(activity).apply {
            text = "旧 tag 按钮"
            tag = "look.open"
        }
        frame.addView(actionBtn, FrameLayout.LayoutParams(120, 60).apply { topMargin = 0 })
        frame.addView(plainBtn, FrameLayout.LayoutParams(120, 60).apply { topMargin = 80 })
        activity.setContentView(frame)
        layoutRoot(frame)
        actionBtn.layout(0, 0, 120, 60)
        plainBtn.layout(0, 80, 120, 140)

        val t0 = SystemClock.uptimeMillis()
        dispatchTap(frame, 30f, 30f, t0, 60)
        assertEquals(1, captured.size)
        assertEquals("", captured[0].controlId)
        assertEquals("look.theme", captured[0].actionId)
        assertEquals(UiClickSoundRole.CONTROL, captured[0].role)
        assertEquals(actionFile.absolutePath, captured[0].resolution.path)
        assertEquals("audio.click.action.look.theme", captured[0].resolution.source)

        captured.clear()
        dispatchTap(frame, 30f, 110f, t0 + 500, 60)
        assertEquals(1, captured.size)
        assertEquals("look.open", captured[0].actionId)
        assertEquals(plainFile.absolutePath, captured[0].resolution.path)
        assertEquals("audio.click.action.look.open", captured[0].resolution.source)

        // 页面空白（无控件/无 actionId）：走页面默认音频
        captured.clear()
        dispatchTap(frame, 400f, 400f, t0 + 1000, 60)
        assertEquals(1, captured.size)
        assertEquals("look", captured[0].page)
        assertEquals(UiClickSoundRole.BLANK, captured[0].role)
        assertEquals(pageFile.absolutePath, captured[0].resolution.path)
        assertEquals("audio.click.page.look", captured[0].resolution.source)
    }

    @Test
    fun gestureMatrixHandlesDragLongPressCancelTwoFingerAndRepeatedTaps() {
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        val pageFile = tempSound("page_home.ogg")
        UiControlRuntime.savePack(app, UiPack(audio = mapOf("click.page.home" to pageFile.absolutePath)))
        ClickSoundRuntime.resetForTest()
        val frame = ClickSoundFrameLayout(activity).apply { clickSoundPageHint = "home" }
        frame.tag = "ui_page_spec:home@test"
        activity.setContentView(frame)
        layoutRoot(frame)
        val t0 = SystemClock.uptimeMillis()
        val slop = ViewConfiguration.get(app).scaledTouchSlop.toFloat()

        // 正常单指点击（含 slop 内的轻微抖动）→ 响
        dispatchTap(frame, 100f, 100f, t0, 60)
        assertEquals(1, captured.size)
        captured.clear()
        val d1 = motion(MotionEvent.ACTION_DOWN, 100f, 100f, t0 + 100, t0 + 100)
        val m1 = motion(MotionEvent.ACTION_MOVE, 100f + slop * 0.5f, 100f, t0 + 100, t0 + 130)
        val u1 = motion(MotionEvent.ACTION_UP, 100f + slop * 0.5f, 100f, t0 + 100, t0 + 160)
        frame.dispatchTouchEvent(d1); frame.dispatchTouchEvent(m1); frame.dispatchTouchEvent(u1)
        d1.recycle(); m1.recycle(); u1.recycle()
        assertEquals("slop 内轻微抖动仍算点击", 1, captured.size)
        captured.clear()

        // 拖动超过 slop → 不响
        dispatchDrag(frame, 100f, 100f, 100f + slop + 20f, 100f, t0 + 500, 100)
        assertTrue("拖动不应响", captured.isEmpty())
        // 滚动式多段 MOVE → 不响
        val d2 = motion(MotionEvent.ACTION_DOWN, 100f, 100f, t0 + 800, t0 + 800)
        frame.dispatchTouchEvent(d2); d2.recycle()
        for (i in 1..5) {
            val m = motion(MotionEvent.ACTION_MOVE, 100f, 100f + i * 20f, t0 + 800, t0 + 800 + i * 20L)
            frame.dispatchTouchEvent(m); m.recycle()
        }
        val u2 = motion(MotionEvent.ACTION_UP, 100f, 200f, t0 + 800, t0 + 950)
        frame.dispatchTouchEvent(u2); u2.recycle()
        assertTrue("滚动序列不应响", captured.isEmpty())

        // 长按边界：300ms 算点击，301ms 不算
        dispatchTap(frame, 200f, 200f, t0 + 1200, 300)
        assertEquals(1, captured.size)
        captured.clear()
        dispatchTap(frame, 200f, 200f, t0 + 1800, 301)
        assertTrue("超过 300ms 长按不应响", captured.isEmpty())

        // 双指：第二根手指按下 → 不响
        val md = multiTouch(MotionEvent.ACTION_DOWN, 120f, 120f, t0 + 2500, t0 + 2500, 1)
        val mp = multiTouch(MotionEvent.ACTION_POINTER_DOWN, 140f, 120f, t0 + 2500, t0 + 2530, 2, 1)
        val mu = multiTouch(MotionEvent.ACTION_UP, 120f, 120f, t0 + 2500, t0 + 2580, 1)
        frame.dispatchTouchEvent(md); frame.dispatchTouchEvent(mp); frame.dispatchTouchEvent(mu)
        md.recycle(); mp.recycle(); mu.recycle()
        assertTrue("双指不应响", captured.isEmpty())

        // ACTION_CANCEL 后不响；随后无 DOWN 的 UP 也不响
        val cDown = motion(MotionEvent.ACTION_DOWN, 120f, 120f, t0 + 3000, t0 + 3000)
        val cancel = motion(MotionEvent.ACTION_CANCEL, 120f, 120f, t0 + 3000, t0 + 3050)
        val strayUp = motion(MotionEvent.ACTION_UP, 120f, 120f, t0 + 3000, t0 + 3080)
        frame.dispatchTouchEvent(cDown); frame.dispatchTouchEvent(cancel); frame.dispatchTouchEvent(strayUp)
        cDown.recycle(); cancel.recycle(); strayUp.recycle()
        assertTrue("取消/无 DOWN 的 UP 不应响", captured.isEmpty())

        // 快速连续 5 次点击：每次都应上报一次
        captured.clear()
        for (i in 0..4) {
            dispatchTap(frame, 300f, 300f, t0 + 4000 + i * 90L, 50)
        }
        assertEquals("连续 5 次点击应产生 5 次点击事件", 5, captured.size)
    }

    @Test
    fun masterSwitchOffSuppressesTapAndBackOnRestores() {
        val activity = Robolectric.buildActivity(LogActivity::class.java).setup().get()
        val frame = ClickSoundFrameLayout(activity).apply { clickSoundPageHint = "home" }
        frame.tag = "ui_page_spec:home@test"
        activity.setContentView(frame)
        layoutRoot(frame)
        val t0 = SystemClock.uptimeMillis()

        Settings.setClickSoundEnabled(false)
        dispatchTap(frame, 100f, 100f, t0, 60)
        assertTrue("总开关关闭时不应有任何点击音解析/播放", captured.isEmpty())

        Settings.setClickSoundEnabled(true)
        dispatchTap(frame, 100f, 100f, t0 + 500, 60)
        assertEquals(1, captured.size)
        assertEquals("default", captured[0].resolution.source)
        assertTrue(captured[0].resolution.enabled)
    }
}
