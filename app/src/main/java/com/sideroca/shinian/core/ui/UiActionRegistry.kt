package com.sideroca.shinian.core.ui

import org.json.JSONObject

/** 动作运行状态：给 UI 按钮、命中层、AI 动作表查询。 */
data class UiActionState(
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val visible: Boolean = true,
    val label: String? = null,
    /** Switch 节点的当前勾选状态；null 时回退到 PageSpec 节点里的 checked。 */
    val checked: Boolean? = null,
    /** Slider 节点的当前值；null 时回退到 PageSpec 节点里的 value。 */
    val value: Int? = null
)

/**
 * 页面级动作登记表：按钮、Chrome 命中层、AI 工具都通过 actionId 调同一套动作，
 * 不再把逻辑写死在 View 的匿名点击回调里。以后拆掉按钮/换按钮只需改控件数据。
 */
class UiActionRegistry {
    private data class Entry(
        val handler: (JSONObject?) -> Boolean,
        val stateProvider: () -> UiActionState
    )

    private val entries = LinkedHashMap<String, Entry>()

    fun register(
        actionId: String,
        state: () -> UiActionState = { UiActionState() },
        handler: (JSONObject?) -> Boolean
    ) {
        if (actionId.isBlank()) return
        entries[actionId] = Entry(handler, state)
    }

    fun unregister(actionId: String) {
        entries.remove(actionId)
    }

    fun has(actionId: String): Boolean = entries.containsKey(actionId)

    fun ids(): Set<String> = entries.keys.toSet()

    fun state(actionId: String): UiActionState? =
        entries[actionId]?.let { runCatching { it.stateProvider() }.getOrDefault(UiActionState()) }

    fun execute(actionId: String, args: JSONObject? = null): Boolean {
        val e = entries[actionId] ?: return false
        val st = runCatching { e.stateProvider() }.getOrDefault(UiActionState())
        if (!st.enabled) return false
        return try {
            e.handler(args)
        } catch (_: Throwable) {
            false
        }
    }
}
