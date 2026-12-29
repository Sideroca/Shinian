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
            DialogPageSpecs.input(pageId, title, label, value, hint, confirmLabel, cancelLabel, message),
            actions,
            tagControls = true
        )
        if (maxLength != null && maxLength > 0) {
            try {
                UiPageSpecDialog.inputView(dlg, "$pageId.input")?.filters =
                    arrayOf(android.text.InputFilter.LengthFilter(maxLength))
            } catch (_: Throwable) {}
        }
        return dlg
    }
}
