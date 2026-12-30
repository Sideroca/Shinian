package com.sideroca.shinian.ui

import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.SeekBar
import android.widget.TextView

/** 按 controlId 查找 PageSpec 渲染出的 View，并做少量状态同步（Switch/Slider/Action 文案）。 */
object UiPageSpecViewQuery {

    fun find(root: View?, controlId: String): View? {
        if (root == null || controlId.isBlank()) return null
        if (UiControlTags.idOf(root) == controlId) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                find(root.getChildAt(i), controlId)?.let { return it }
            }
        }
        return null
    }

    fun setText(root: View?, controlId: String, text: String): Boolean {
        val v = find(root, controlId) as? TextView ?: return false
        if (v.text?.toString() != text) v.text = text
        return true
    }

    fun setSwitchChecked(root: View?, controlId: String, checked: Boolean): Boolean {
        val v = find(root, controlId) as? CompoundButton ?: return false
        if (v.isChecked != checked) v.isChecked = checked
        return true
    }

    /** Slider 节点把 controlId 打在整行容器上，这里找到其中的 SeekBar 并设进度（会同步刷新标题标签）。 */
    fun setSliderProgress(root: View?, controlId: String, min: Int, max: Int, value: Int): Boolean {
        val host = find(root, controlId) ?: return false
        val seek = findSeekBar(host) ?: return false
        val progress = UiPageNodeMath.sliderProgress(value, min, max)
        if (seek.progress != progress) seek.progress = progress
        return true
    }

    /** ActionRef 节点的第一段文字是主标签。 */
    fun setActionLabel(root: View?, controlId: String, label: String): Boolean {
        val host = find(root, controlId) ?: return false
        val tv = firstTextView(host) ?: return false
        if (tv.text?.toString() != label) tv.text = label
        return true
    }

    private fun findSeekBar(group: View): SeekBar? {
        if (group is SeekBar) return group
        if (group is ViewGroup) {
            for (i in 0 until group.childCount) {
                findSeekBar(group.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun firstTextView(group: View): TextView? {
        if (group is TextView) return group
        if (group is ViewGroup) {
            for (i in 0 until group.childCount) {
                firstTextView(group.getChildAt(i))?.let { return it }
            }
        }
        return null
    }
}
