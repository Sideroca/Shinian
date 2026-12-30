package com.sideroca.shinian

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import java.util.WeakHashMap

/**
 * 自定义模式（狙击镜）的跨页面宿主：
 *  - 每个 AppCompatActivity 都在页面上挂一颗「自定」悬浮球：点进去使用狙击镜，模式内点它收/展工具条；
 *  - 拖动位置沿用 UiEditBall；长按悬浮球可隐藏入口（外观页可再开启）；
 *  - 进入模式时给当前 Activity 注册 OnBackPressedCallback，返回键先退出模式而不是退出页面；
 *  - 页面 onResume 自动重放 UiEdit.applyAll，离开/销毁时清理悬浮球与覆盖层。
 */
object UiEditHost {
    private class Holder {
        var ball: UiEditBall? = null
        var session: ScopeEditSession? = null
        var backCb: OnBackPressedCallback? = null
    }

    private val holders = WeakHashMap<Activity, Holder>()

    private fun holder(act: Activity): Holder = holders.getOrPut(act) { Holder() }

    private fun supported(act: Activity): Boolean =
        act is AppCompatActivity && act !is CropActivity

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) = onResume(activity)
            override fun onActivityPaused(activity: Activity) = onPause(activity)
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) = onDestroy(activity)
        })
    }

    private fun onResume(act: Activity) {
        if (!supported(act)) return
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        content.post { UiEdit.applyAll(content) }
        val h = holder(act)
        if (h.ball?.parent == null) h.ball = null
        if (h.session == null && !Settings.uiEditEntryBall()) {
            removeBall(act)
            return
        }
        ensureBall(act, content)
    }

    private fun onPause(act: Activity) {
        val h = holders[act] ?: return
        h.session?.finish()
    }

    private fun onDestroy(act: Activity) {
        val h = holders.remove(act) ?: return
        h.session?.finish()
        h.ball?.let { b -> (b.parent as? ViewGroup)?.removeView(b) }
        h.ball = null
        h.backCb?.isEnabled = false
        h.backCb = null
    }

    /** 外观页切换入口球开关后立刻生效 */
    fun syncBall(act: Activity) {
        if (!supported(act)) return
        if (!Settings.uiEditEntryBall()) {
            val h = holders[act]
            if (h?.session == null) removeBall(act)
        } else {
            val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
            ensureBall(act, content)
        }
    }

    fun startScope(act: Activity) {
        if (!supported(act)) return
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        // 进入自定义模式即保持悬浮球入口，返回键/切页都不会把球关掉；删除只通过点击球的卡片
        Settings.setUiEditEntryBall(true)
        val h = holder(act)
        if (h.session != null) return
        ensureBall(act, content)
        enableBack(act, h)
        val s = ScopeEditSession(act, content) {
            h.session = null
            h.backCb?.isEnabled = false
            if (Settings.uiEditEntryBall()) ensureBall(act, content) else removeBall(act)
        }
        h.session = s
        s.start()
        h.ball?.post { h.ball?.restorePosition() }
    }

    fun finishIfEditing(act: Activity): Boolean {
        val h = holders[act] ?: return false
        val s = h.session ?: return false
        s.finish()
        return true
    }

    fun isEditing(act: Activity): Boolean = holders[act]?.session != null

    private fun enableBack(act: Activity, h: Holder) {
        val comp = act as? ComponentActivity ?: return
        var cb = h.backCb
        if (cb == null) {
            cb = object : OnBackPressedCallback(false) {
                override fun handleOnBackPressed() {
                    finishIfEditing(act)
                }
            }
            h.backCb = cb
            comp.onBackPressedDispatcher.addCallback(comp, cb)
        }
        cb.isEnabled = true
    }

    private fun ensureBall(act: Activity, content: ViewGroup) {
        val h = holder(act)
        val old = h.ball
        if (old != null && old.parent != null) return
        val d = act.resources.displayMetrics.density
        val size = (44f * d).toInt().coerceAtLeast(1)
        val ball = UiEditBall(act)
        ball.tag = "ui_edit_ball"
        ball.contentDescription = "自定义模式"
        ball.onTap = {
            // 点击悬浮球：召唤自定义模式卡片（含编辑入口 / 隐藏工具条 / 删除悬浮球）
            showBallCard(act, ball)
        }
        ball.onLongClick = {
            // 长按不再直接删球（避免拖动误触），也打开卡片由用户明确选择
            showBallCard(act, ball)
        }
        content.addView(ball, FrameLayout.LayoutParams(size, size))
        h.ball = ball
        ball.post { ball.restorePosition() }
    }

    private fun showBallCard(act: Activity, ball: UiEditBall) {
        val h = holder(act)
        val box = com.sideroca.shinian.editor.ui.EditorUiKit.box(act)
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.title(act, "自定义模式"))
        var popup: android.widget.PopupWindow? = null
        val d = act.resources.displayMetrics.density
        fun addAction(label: String, run: () -> Unit) {
            box.addView(
                com.sideroca.shinian.editor.ui.EditorUiKit.actionButton(act, label) {
                    popup?.dismiss()
                    run()
                },
                android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (6f * d).toInt() }
            )
        }
        if (h.session != null) {
            addAction("隐藏 / 显示编辑工具条") { h.session?.toggleChrome() }
        } else {
            addAction("开始编辑当前页面") { startScope(act) }
        }
        addAction("删除悬浮球") {
            deleteEntryBall(act)
            Toast.makeText(act, "已删除悬浮球（可长按首页标题重新开启）", Toast.LENGTH_SHORT).show()
        }
        box.addView(com.sideroca.shinian.editor.ui.EditorUiKit.hint(
            act,
            "按住悬浮球可拖动；切换页面也会跟随。返回键不会关闭悬浮球，删除请在卡片里操作。"
        ))
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(act, ball, "card.custom_mode.ball", box)
    }

    /** 通过球卡片明确删除悬浮球：关闭自定义模式并清掉所有页面上的球/会话。 */
    fun deleteEntryBall(act: Activity) {
        Settings.setUiEditEntryBall(false)
        val acts = holders.keys.toList()
        for (a in acts) {
            val hh = holders[a] ?: continue
            hh.session?.finish()
            hh.backCb?.isEnabled = false
            hh.ball?.let { b -> (b.parent as? android.view.ViewGroup)?.removeView(b) }
            hh.ball = null
            hh.session = null
        }
        val content = act.findViewById<android.view.ViewGroup>(android.R.id.content)
        content?.let { stripBalls(it) }
    }

    private fun stripBalls(v: android.view.View) {
        if (v.tag == "ui_edit_ball") {
            (v.parent as? android.view.ViewGroup)?.removeView(v)
            return
        }
        if (v is android.view.ViewGroup) {
            for (i in v.childCount - 1 downTo 0) stripBalls(v.getChildAt(i))
        }
    }

    private fun removeBall(act: Activity) {
        val h = holders[act] ?: return
        h.ball?.let { b -> (b.parent as? ViewGroup)?.removeView(b) }
        h.ball = null
    }
}
