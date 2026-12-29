package com.sideroca.shinian.ui

import android.view.View
import com.sideroca.shinian.R

/** 给现有 View 挂上稳定 controlId；后续 UI 运行时按 id 取覆盖，不再靠视图树路径。 */
object UiControlTags {
    fun tag(v: View, controlId: String) {
        if (controlId.isNotBlank()) v.setTag(R.id.ui_control_id, controlId)
    }

    fun idOf(v: View): String? = v.getTag(R.id.ui_control_id) as? String
}
