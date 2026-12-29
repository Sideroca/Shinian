package com.sideroca.shinian.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import com.sideroca.shinian.core.ui.UiControlDescriptor

/** 自动发现页面里未登记的 clickable 文本/图标/滑条/开关，按稳定规则生成自动 id。 */
object UiControlAutoDiscovery {
    fun discover(
        ctx: Context,
        page: String,
        root: View,
        onFound: (UiControlDescriptor) -> Unit
    ) {
        discoverAt(ctx, page, root, "0", onFound)
    }

    private fun discoverAt(
        ctx: Context, page: String, root: View, path: String,
        onFound: (UiControlDescriptor) -> Unit
    ) {
        try {
            if (UiControlTags.idOf(root) == null) {
                val v = root
                val interesting = (v.isClickable && (v is TextView || v is ImageView)) ||
                    v is SeekBar || v is CompoundButton
                if (interesting) {
                    var id: String? = null
                    var name: String? = null
                    if (v.id != View.NO_ID) {
                        val rid = try { ctx.resources.getResourceEntryName(v.id) } catch (_: Throwable) { "" }
                        if (rid.isNotBlank()) {
                            id = "$page.auto.id.$rid"
                            name = (v as? TextView)?.text?.toString()?.take(24)?.ifBlank { rid } ?: rid
                        }
                    }
                    if (id == null && v is TextView) {
                        val label = v.text?.toString()?.trim().orEmpty()
                        if (label.isNotEmpty() && label.length <= 24) {
                            val slug = label.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff]"), "").take(28)
                            if (slug.isNotBlank()) {
                                id = "$page.auto.txt.$slug"
                                name = label
                            }
                        }
                    }
                    if (id == null) {
                        val desc = v.contentDescription?.toString()?.trim().orEmpty()
                        if (desc.isNotEmpty() && desc.length <= 24) {
                            val slug = desc.replace(Regex("[^A-Za-z0-9\\u4e00-\\u9fff]"), "").take(28)
                            if (slug.isNotBlank()) {
                                id = "$page.auto.desc.$slug"
                                name = desc
                            }
                        }
                    }
                    if (id == null) {
                        id = "$page.auto.pos.${path.replace('/', '_')}"
                        name = "未命名控件 $path"
                    }
                    if (id != null) {
                        UiControlTags.tag(v, id)
                        onFound(UiControlDescriptor(controlId = id, displayName = name ?: "", page = page))
                    }
                }
            }
            if (root is ViewGroup) {
                for (i in 0 until root.childCount) discoverAt(ctx, page, root.getChildAt(i), "$path.$i", onFound)
            }
        } catch (_: Throwable) {
        }
    }
}
