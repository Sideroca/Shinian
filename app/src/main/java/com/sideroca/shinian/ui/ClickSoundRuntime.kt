package com.sideroca.shinian.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.SearchEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.EditText
import android.widget.FrameLayout
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.ClickGestureRules
import com.sideroca.shinian.core.ui.UiClickSoundRequest
import com.sideroca.shinian.core.ui.UiClickSoundResolution
import com.sideroca.shinian.core.ui.UiClickSoundRole
import com.sideroca.shinian.core.ui.UiClickSoundSpec
import com.sideroca.shinian.core.ui.UiControlKind
import com.sideroca.shinian.core.ui.UiPack
import java.util.WeakHashMap

/** 一次真正点击的解析结果（仅供测试/调试观察）。 */
data class ClickSoundTapInfo(
    val page: String,
    val controlId: String,
    val actionId: String,
    val role: UiClickSoundRole,
    val resolution: UiClickSoundResolution
)

/**
 * 全局点击音分发：
 * - Activity 窗口通过 Window.Callback 包装统一监听真实点击（DOWN→UP，单指、未超 slop、未到长按）；
 * - 弹窗（UiPageSpecDialog / AlertDialog）通过 UiDialogControls.attach 走同一套包装；
 * - 弹窗卡片 PopupWindow 的根 View 用 ClickSoundFrameLayout 拦截；
 * - 根据点击位置找被点控件（UiHitOverlay 命中区 > 控件 controlId tag > actionId tag > 页面默认），
 *   再按 UiClickSoundSpec 的优先级解析音效；一次点击只播放一次。
 */
object ClickSoundRuntime {
    private val trackers = WeakHashMap<View, ClickGestureTracker>()

    /** 测试注入：非空时替代 UiClickSound.play，只记录解析结果。 */
    internal var testSink: ((ClickSoundTapInfo) -> Unit)? = null

    private var cachedPackStamp: String = ""
    private var cachedPack: UiPack = UiPack()
    private val cachedRegistries = HashMap<String, Pair<String, com.sideroca.shinian.core.ui.UiControlRegistry>>()

    /** 测试隔离用：清空根 View 手势状态与 pack/registry 缓存（不改变正式运行行为）。 */
    internal fun resetForTest() {
        trackers.clear()
        cachedPackStamp = ""
        cachedPack = UiPack()
        cachedRegistries.clear()
    }

    fun installActivity(activity: Activity) {
        try {
            val w = activity.window ?: return
            installWindow(activity, w, null)
            try { preloadPackSounds(activity.applicationContext) } catch (_: Throwable) {}
        } catch (_: Throwable) {
        }
    }

    /** 进入页面时异步预加载当前 UiPack 里的点击音效，避免第一次点按钮先落到默认音。 */
    private fun preloadPackSounds(ctx: Context) {
        val pack = loadPackCached(ctx)
        for (ov in pack.overrides.values) {
            if (ov.clickSound.isNotBlank()) UiClickSound.preload(ctx, ov.clickSound)
        }
        for ((key, path) in pack.audio) {
            val k = key.lowercase()
            if (k == "click" || k == "click_sound" || k.startsWith("click.") || k == "tap" || k == "cursor") {
                UiClickSound.preload(ctx, path)
            }
        }
    }

    fun installDialog(activity: Activity?, dialog: Dialog, pageHint: String? = null) {
        try {
            val w = dialog.window ?: return
            installWindow(activity, w, pageHint)
        } catch (_: Throwable) {
        }
    }

    fun installWindow(activity: Activity?, window: Window, pageHint: String?) {
        try {
            val old = window.callback ?: return
            if (old is ClickSoundWindowCallback) return
            window.callback = ClickSoundWindowCallback(old, activity, pageHint, window)
        } catch (_: Throwable) {
        }
    }

    internal fun onRootTouch(root: View, activity: Activity?, pageHint: String?, event: MotionEvent) {
        try {
            val tracker = trackers.getOrPut(root) {
                val slop = ViewConfiguration.get(root.context).scaledTouchSlop.toFloat()
                ClickGestureTracker(slop)
            }
            if (tracker.onTouch(event)) {
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    handleTap(root, activity, pageHint, event.rawX, event.rawY)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private class ClickGestureTracker(private val touchSlop: Float) {
        private var active = false
        private var maxPointers = 1
        private var startX = 0f
        private var startY = 0f
        private var downTime = 0L

        /** 返回 true 表示 ACTION_UP 是一次合法点击。 */
        fun onTouch(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    active = true
                    maxPointers = event.pointerCount
                    startX = event.rawX
                    startY = event.rawY
                    downTime = event.eventTime
                    return false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    maxPointers = maxOf(maxPointers, event.pointerCount)
                    return false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > maxPointers) maxPointers = event.pointerCount
                    return false
                }
                MotionEvent.ACTION_UP -> {
                    if (!active) return false
                    active = false
                    if (event.pointerCount > maxPointers) maxPointers = event.pointerCount
                    return ClickGestureRules.isClick(
                        startX = startX,
                        startY = startY,
                        endX = event.rawX,
                        endY = event.rawY,
                        durationMs = event.eventTime - downTime,
                        touchSlopPx = touchSlop,
                        maxPointerCount = maxPointers
                    )
                }
                MotionEvent.ACTION_CANCEL -> {
                    active = false
                    return false
                }
            }
            return false
        }
    }

    private fun handleTap(root: View, activity: Activity?, pageHint: String?, rawX: Float, rawY: Float) {
        if (!Settings.clickSoundEnabled()) return
        val ctx: Context = root.context
        val overlayHit = findOverlayHit(root, rawX, rawY)
        val target = overlayHit?.let { findViewByControlId(root, it.first) }
            ?: findClickTarget(root, rawX, rawY)
        val chain = ArrayList<View>()
        var v: View? = target
        while (v != null) {
            chain.add(v)
            val parent = v.parent
            v = parent as? View
        }
        val controlFromTag = chain.firstNotNullOfOrNull { UiControlTags.idOf(it) }
        val actionFromTag = chain.firstNotNullOfOrNull { UiControlTags.actionOf(it) }
            ?: chain.mapNotNull { (it.tag as? String)?.takeIf { s -> s.isNotBlank() && !s.startsWith("ui_page_spec:") } }.firstOrNull()
        val pageFromTag = chain.firstNotNullOfOrNull { parsePageTag(it) }
        val page = overlayHit?.second?.takeIf { it.isNotBlank() }
            ?: pageFromTag
            ?: chain.firstNotNullOfOrNull { UiControlTags.pageOf(it) }
            ?: pageHint
            ?: pageForActivity(activity)
        val pack = loadPackCached(ctx)
        val registry = registryCached(ctx, page)
        val rawControl = overlayHit?.first ?: controlFromTag
        val desc = rawControl?.let { registry?.descriptor(it) }
        val isSurface = desc?.kind == UiControlKind.SURFACE
        val isEditorView = chain.any { it.javaClass.simpleName.contains("ShinianEditorView") }
        val isCursorTap = (!isSurface && chain.any { it is EditText }) || isEditorView
        val hasControl = !rawControl.isNullOrBlank() && !isSurface
        val role = when {
            hasControl || !actionFromTag.isNullOrBlank() -> UiClickSoundRole.CONTROL
            isCursorTap -> UiClickSoundRole.CURSOR
            else -> UiClickSoundRole.BLANK
        }
        val controlId = if (role == UiClickSoundRole.CONTROL && hasControl) rawControl.orEmpty() else ""
        val actionId = when {
            role != UiClickSoundRole.CONTROL -> actionFromTag.orEmpty()
            !actionFromTag.isNullOrBlank() -> actionFromTag
            controlId.isNotBlank() -> registry?.actionId(controlId) ?: desc?.actionId.orEmpty()
            else -> ""
        }
        val overrideClick = if (controlId.isNotBlank()) {
            pack.overrides[controlId]?.clickSound.orEmpty()
        } else ""
        val resolution = UiClickSoundSpec.resolve(
            UiClickSoundRequest(
                page = page,
                controlId = controlId,
                actionId = actionId,
                role = role,
                overrideClickSound = overrideClick,
                audio = pack.audio,
                settingsGlobal = Settings.clickSoundPath(),
                settingsBlank = Settings.blankClickSoundPath(),
                settingsCursor = Settings.cursorClickSoundPath(),
                enabled = Settings.clickSoundEnabled()
            ),
            exists = { p -> UiClickSound.resolveFile(ctx, p) != null }
        )
        val sink = testSink
        if (sink != null) {
            sink(ClickSoundTapInfo(page, controlId, actionId, role, resolution))
            return
        }
        if (!resolution.enabled) return
        UiClickSound.play(ctx, resolution.path)
    }

    private fun packStamp(ctx: Context): String {
        return try {
            val f = UiControlRuntime.packFile(ctx)
            "${f.lastModified()}:${f.length()}:${ctx.filesDir.hashCode()}"
        } catch (_: Throwable) {
            "0"
        }
    }

    private fun loadPackCached(ctx: Context): UiPack {
        val stamp = packStamp(ctx)
        if (stamp != cachedPackStamp) {
            cachedPack = try { UiControlRuntime.loadPack(ctx) } catch (_: Throwable) { UiPack() }
            cachedPackStamp = stamp
            cachedRegistries.clear()
        }
        return cachedPack
    }

    private fun registryCached(ctx: Context, page: String): com.sideroca.shinian.core.ui.UiControlRegistry? {
        val stamp = packStamp(ctx)
        loadPackCached(ctx)
        val cached = cachedRegistries[page]
        if (cached != null && cached.first == stamp) return cached.second
        val reg = try { UiControlRuntime.registry(ctx, page) } catch (_: Throwable) { null }
        if (reg != null) cachedRegistries[page] = stamp to reg
        return reg
    }

    private fun findOverlayHit(root: View, rawX: Float, rawY: Float): Pair<String, String>? {
        if (root is UiHitOverlay) {
            return try { root.hitAt(rawX, rawY) } catch (_: Throwable) { null }
        }
        if (root is ViewGroup) {
            for (i in root.childCount - 1 downTo 0) {
                val hit = findOverlayHit(root.getChildAt(i), rawX, rawY)
                if (hit != null) return hit
            }
        }
        return null
    }

    private fun findViewByControlId(root: View, controlId: String): View? {
        if (root !is UiHitOverlay && UiControlTags.idOf(root) == controlId) return root
        if (root is ViewGroup) {
            for (i in root.childCount - 1 downTo 0) {
                val child = root.getChildAt(i)
                if (child is UiHitOverlay) continue
                findViewByControlId(child, controlId)?.let { return it }
            }
        }
        return null
    }

    private fun findClickTarget(root: View, rawX: Float, rawY: Float): View? {
        if (root is UiHitOverlay) return null
        if (!root.isShown) return null
        if (root is ViewGroup) {
            for (i in root.childCount - 1 downTo 0) {
                val child = root.getChildAt(i)
                if (child is UiHitOverlay) continue
                if (!child.isShown) continue
                val deeper = findClickTarget(child, rawX, rawY)
                if (deeper != null) return deeper
            }
        }
        return if (pointInView(root, rawX, rawY)) root else null
    }

    private fun pointInView(v: View, rawX: Float, rawY: Float): Boolean {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        var lx = rawX - loc[0]
        var ly = rawY - loc[1]
        try {
            val vals = FloatArray(9)
            v.matrix.getValues(vals)
            val a = vals[android.graphics.Matrix.MSCALE_X]
            val b = vals[android.graphics.Matrix.MSKEW_X]
            val c = vals[android.graphics.Matrix.MSKEW_Y]
            val d = vals[android.graphics.Matrix.MSCALE_Y]
            val det = a * d - b * c
            if (kotlin.math.abs(det) > 1e-5f) {
                val tx = lx; val ty = ly
                lx = (d * tx - b * ty) / det
                ly = (-c * tx + a * ty) / det
            }
        } catch (_: Throwable) {
        }
        return lx >= 0f && ly >= 0f && lx <= v.width.toFloat() && ly <= v.height.toFloat()
    }

    private fun parsePageTag(v: View): String? {
        val tag = v.tag as? String ?: return null
        if (!tag.startsWith("ui_page_spec:")) return null
        return tag.substringAfter(':').substringBefore('@').takeIf { it.isNotBlank() }
    }

    private fun pageForActivity(activity: Activity?): String = when (activity?.javaClass?.simpleName) {
        "MainActivity", "FolderActivity" -> "home"
        "LookActivity" -> "look"
        "FinalEditActivity" -> "note"
        "FinalSceneActivity" -> "canvas"
        "LabActivity" -> "lab"
        "ThemeMixActivity" -> "theme_mix"
        "UiCustomHomeActivity" -> "custom_home"
        "UiEditorActivity" -> "ui_editor"
        else -> ""
    }

    /** 包装整个窗口的触摸分发，先做点击判定/播放，再原样交给原回调。 */
    class ClickSoundWindowCallback(
        private val delegate: Window.Callback,
        private val activity: Activity?,
        private val pageHint: String?,
        private val window: Window? = null
    ) : Window.Callback {
        override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
            val ev = event
            if (ev != null) {
                val root = try { window?.decorView } catch (_: Throwable) { null }
                    ?: try { (delegate as? Activity)?.window?.decorView } catch (_: Throwable) { null }
                    ?: try { activity?.window?.decorView } catch (_: Throwable) { null }
                if (root != null) onRootTouch(root, activity, pageHint, ev)
            }
            return delegate.dispatchTouchEvent(event)
        }

        override fun dispatchKeyEvent(event: KeyEvent?): Boolean = delegate.dispatchKeyEvent(event)
        override fun dispatchKeyShortcutEvent(event: KeyEvent?): Boolean = delegate.dispatchKeyShortcutEvent(event)
        override fun dispatchTrackballEvent(event: MotionEvent?): Boolean = delegate.dispatchTrackballEvent(event)
        override fun dispatchGenericMotionEvent(event: MotionEvent?): Boolean = delegate.dispatchGenericMotionEvent(event)
        override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent?): Boolean = delegate.dispatchPopulateAccessibilityEvent(event)
        override fun onCreatePanelView(featureId: Int): View? = delegate.onCreatePanelView(featureId)
        override fun onCreatePanelMenu(featureId: Int, menu: Menu): Boolean = delegate.onCreatePanelMenu(featureId, menu)
        override fun onPreparePanel(featureId: Int, view: View?, menu: Menu): Boolean = delegate.onPreparePanel(featureId, view, menu)
        override fun onMenuOpened(featureId: Int, menu: Menu): Boolean = delegate.onMenuOpened(featureId, menu)
        override fun onMenuItemSelected(featureId: Int, item: MenuItem): Boolean = delegate.onMenuItemSelected(featureId, item)
        override fun onWindowAttributesChanged(attrs: WindowManager.LayoutParams?) = delegate.onWindowAttributesChanged(attrs)
        override fun onContentChanged() = delegate.onContentChanged()
        override fun onWindowFocusChanged(hasFocus: Boolean) = delegate.onWindowFocusChanged(hasFocus)
        override fun onAttachedToWindow() = delegate.onAttachedToWindow()
        override fun onDetachedFromWindow() = delegate.onDetachedFromWindow()
        override fun onPanelClosed(featureId: Int, menu: Menu) = delegate.onPanelClosed(featureId, menu)
        override fun onSearchRequested(): Boolean = delegate.onSearchRequested()
        override fun onSearchRequested(searchEvent: SearchEvent?): Boolean = delegate.onSearchRequested(searchEvent)
        override fun onWindowStartingActionMode(callback: ActionMode.Callback?): ActionMode? = delegate.onWindowStartingActionMode(callback)
        override fun onWindowStartingActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? = delegate.onWindowStartingActionMode(callback, type)
        override fun onActionModeStarted(mode: ActionMode?) = delegate.onActionModeStarted(mode)
        override fun onActionModeFinished(mode: ActionMode?) = delegate.onActionModeFinished(mode)
    }
}

/** PopupWindow 根容器：在 dispatchTouchEvent 里先走全局点击音判定，再正常分发。 */
class ClickSoundFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {
    var clickSoundPageHint: String? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        ClickSoundRuntime.onRootTouch(this, context as? Activity, clickSoundPageHint, ev)
        return super.dispatchTouchEvent(ev)
    }
}
