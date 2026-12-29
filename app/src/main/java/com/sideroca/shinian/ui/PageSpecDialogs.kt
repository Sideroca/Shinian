package com.sideroca.shinian.ui

import android.app.Activity
import android.app.Dialog
import com.sideroca.shinian.core.ui.UiActionRegistry

/**
 * 常用 PageSpec 弹窗的薄封装：弹窗内容走 DialogPageSpecs（可被 UiPack.pages 覆盖），
 * 按钮动作注册进 UiActionRegistry，关闭/取消/返回键行为与原 AlertDialog 一致。
 */
object PageSpecDialogs {

    fun confirm(
        activity: Activity,
        pageId: String,
        title: String,
        message: String = "",
        confirmLabel: String = "确定",
        cancelLabel: String = "取消",
        danger: Boolean = false,
        onCancel: (() -> Unit)? = null,
        onConfirm: () -> Unit
    ): Dialog {
        var dlg: Dialog? = null
        var done = false
        val actions = UiActionRegistry()
        actions.register("$pageId.confirm") {
            if (!done) {
                done = true
                try { dlg?.dismiss() } catch (_: Throwable) {}
                onConfirm()
            }
            true
        }
        actions.register("$pageId.cancel") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            true
        }
        dlg = UiPageSpecDialog.show(
            activity, pageId,
            DialogPageSpecs.confirm(pageId, title, message, confirmLabel, cancelLabel, danger),
            actions,
            onDismiss = { if (!done) onCancel?.invoke() },
            tagControls = true
        )
        return dlg
    }

    fun choice(
        activity: Activity,
        pageId: String,
        title: String,
        items: List<String>,
        selectedIndex: Int = -1,
        cancelLabel: String? = "取消",
        onPick: (Int) -> Unit
    ): Dialog {
        var dlg: Dialog? = null
        val actions = UiActionRegistry()
        actions.register("$pageId.pick") { args ->
            val idx = args?.optInt("index", -1) ?: -1
            if (idx in items.indices) {
                try { dlg?.dismiss() } catch (_: Throwable) {}
                onPick(idx)
            }
            true
        }
        actions.register("$pageId.cancel") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            true
        }
        dlg = UiPageSpecDialog.show(
            activity, pageId,
            DialogPageSpecs.choice(pageId, title, items, selectedIndex, cancelLabel),
            actions,
            tagControls = true
        )
        return dlg
    }

    fun input(
        activity: Activity,
        pageId: String,
        title: String,
        label: String = "",
        value: String = "",
        hint: String = "",
        confirmLabel: String = "确定",
        cancelLabel: String = "取消",
        message: String = "",
        maxLength: Int? = null,
        singleLine: Boolean = true,
        minLines: Int? = null,
        monospace: Boolean = false,
        onConfirm: (String) -> Unit
    ): Dialog {
        var dlg: Dialog? = null
        val actions = UiActionRegistry()
        actions.register("$pageId.confirm") {
            val text = UiPageSpecDialog.inputText(dlg, "$pageId.input", value)
            try { dlg?.dismiss() } catch (_: Throwable) {}
            onConfirm(text)
            true
        }
        actions.register("$pageId.cancel") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            true
        }
        dlg = UiPageSpecDialog.show(
            activity, pageId,
            DialogPageSpecs.input(
                pageId, title, label, value, hint, confirmLabel, cancelLabel, message, singleLine
            ),
            actions,
            tagControls = true
        )
        try {
            val input = UiPageSpecDialog.inputView(dlg, "$pageId.input")
            if (input != null) {
                if (maxLength != null && maxLength > 0) {
                    input.filters = arrayOf(android.text.InputFilter.LengthFilter(maxLength))
                }
                if (minLines != null && minLines > 0) input.minLines = minLines
                if (monospace) input.typeface = android.graphics.Typeface.MONOSPACE
            }
        } catch (_: Throwable) {}
        return dlg
    }

    data class ShellAction(
        val label: String,
        val actionId: String,
        val style: String = "button",
        val dismissOnClick: Boolean = true,
        val onClick: () -> Unit = {}
    )

    /**
     * PageSpec 外壳 + NativeSlot 注入：原复杂自定义 View 原样放进 slot，外壳标题/按钮/页 id 可被 UiPack.pages 覆盖。
     */
    fun shellDialog(
        activity: Activity,
        pageId: String,
        title: String = "",
        message: String = "",
        slots: List<Pair<String, android.view.View>> = emptyList(),
        actions: List<ShellAction> = emptyList(),
        paddingDp: Float = 16f,
        onDismiss: () -> Unit = {},
        windowWidth: Int? = null,
        windowHeight: Int? = null,
        scrollable: Boolean = true,
        cancelable: Boolean = true
    ): Dialog {
        var dlg: Dialog? = null
        val registry = UiActionRegistry()
        for (a in actions) {
            registry.register(a.actionId) {
                if (a.dismissOnClick) {
                    try { dlg?.dismiss() } catch (_: Throwable) {}
                }
                a.onClick()
                true
            }
        }
        val slotMap = slots.toMap()
        val spec = DialogPageSpecs.shell(
            pageId, title, message,
            slotIds = slots.map { it.first },
            buttons = actions.map { DialogPageSpecs.ShellButton(it.label, it.actionId, it.style) },
            paddingDp = paddingDp
        )
        dlg = UiPageSpecDialog.show(
            activity, pageId, spec, registry,
            onDismiss = onDismiss,
            tagControls = true,
            slotProvider = { id, _ -> slotMap[id] },
            windowWidth = windowWidth,
            windowHeight = windowHeight,
            scrollable = scrollable,
            cancelable = cancelable
        )
        return dlg
    }

    /** 全自绘弹窗：PageSpec 根就是原自定义 View（NativeSlot），保留原窗口尺寸/背景/IME 逻辑。 */
    fun nativeDialog(
        activity: Activity,
        pageId: String,
        body: android.view.View,
        actions: UiActionRegistry = UiActionRegistry(),
        onDismiss: () -> Unit = {},
        windowWidth: Int? = null,
        windowHeight: Int? = null,
        cancelable: Boolean = true
    ): Dialog = UiPageSpecDialog.show(
        activity, pageId, DialogPageSpecs.nativeRoot(pageId), actions,
        onDismiss = onDismiss,
        tagControls = true,
        slotProvider = { _, _ -> body },
        windowWidth = windowWidth,
        windowHeight = windowHeight,
        scrollable = false,
        cancelable = cancelable
    )

    fun slider(
        activity: Activity,
        pageId: String,
        title: String,
        label: String,
        desc: String = "",
        min: Int,
        max: Int,
        value: Int,
        unit: String = "",
        confirmLabel: String = "完成",
        cancelLabel: String = "取消",
        onValue: (Int) -> Unit,
        onConfirm: () -> Unit = {}
    ): Dialog {
        var dlg: Dialog? = null
        val actions = UiActionRegistry()
        actions.register("$pageId.change") { args ->
            val v = args?.optInt("value", value) ?: value
            onValue(v)
            true
        }
        actions.register("$pageId.confirm") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            onConfirm()
            true
        }
        actions.register("$pageId.cancel") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            true
        }
        dlg = UiPageSpecDialog.show(
            activity, pageId,
            DialogPageSpecs.slider(
                pageId, title, label, desc, min, max, value, unit, confirmLabel, cancelLabel
            ),
            actions,
            tagControls = true
        )
        return dlg
    }

    fun confirmWithExtra(
        activity: Activity,
        pageId: String,
        title: String,
        message: String = "",
        confirmLabel: String = "确定",
        extraLabel: String = "",
        cancelLabel: String? = "取消",
        confirmDanger: Boolean = false,
        extraDanger: Boolean = true,
        cancelable: Boolean = true,
        onExtra: (() -> Unit)? = null,
        onCancelAction: (() -> Unit)? = null,
        onConfirm: () -> Unit
    ): Dialog {
        var dlg: Dialog? = null
        val actions = UiActionRegistry()
        actions.register("$pageId.confirm") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            onConfirm()
            true
        }
        actions.register("$pageId.extra") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            onExtra?.invoke()
            true
        }
        actions.register("$pageId.cancel") {
            try { dlg?.dismiss() } catch (_: Throwable) {}
            onCancelAction?.invoke()
            true
        }
        dlg = UiPageSpecDialog.show(
            activity, pageId,
            DialogPageSpecs.confirmWithExtra(
                pageId, title, message, confirmLabel, extraLabel, cancelLabel,
                confirmDanger, extraDanger
            ),
            actions,
            tagControls = true
        )
        if (!cancelable) {
            try { dlg?.setCancelable(false) } catch (_: Throwable) {}
        }
        return dlg
    }
}
