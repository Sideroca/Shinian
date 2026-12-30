package com.sideroca.shinian.ui

import android.view.View
import com.sideroca.shinian.R

/** 给现有 View 挂上稳定 controlId；后续 UI 运行时按 id 取覆盖，不再靠视图树路径。 */
object UiControlTags {
    fun tag(v: View, controlId: String) {
        if (controlId.isNotBlank()) v.setTag(R.id.ui_control_id, controlId)
    }

    fun idOf(v: View): String? = v.getTag(R.id.ui_control_id) as? String

    /** 给旧原生按钮补一个稳定 actionId，供点击音效/动作映射使用。 */
    fun actionTag(v: View, actionId: String) {
        if (actionId.isNotBlank()) v.setTag(R.id.ui_action_id, actionId)
    }

    fun actionOf(v: View): String? = (v.getTag(R.id.ui_action_id) as? String)?.takeIf { it.isNotBlank() }

    /** 页面 id（如 home / look / note / dialog.xxx），供点击音效页面默认解析。 */
    fun pageTag(v: View, page: String) {
        if (page.isNotBlank()) v.setTag(R.id.ui_page_id, page)
    }

    fun pageOf(v: View): String? = (v.getTag(R.id.ui_page_id) as? String)?.takeIf { it.isNotBlank() }
}
