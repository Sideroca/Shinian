package com.sideroca.shinian.core.media

/**
 * 插入媒体时的纯规则：
 * - 长按/拖选选中了文字（hasSelection）时，不允许插入媒体（图片/视频/音频），且必须保留选区；
 * - 折叠不是媒体，不受选区限制（仍可插入/折叠选中文字）。
 */
object MediaInsertionRule {
    const val BLOCKED_BY_SELECTION_MESSAGE = "已选中文字，不能插入媒体；请先取消选区"

    /** 音频是行内对象，但属于媒体，同样受选区禁令约束。 */
    fun isMediaInlineKind(kind: String): Boolean = kind == "audio"

    fun allowsInsert(hasSelection: Boolean, isMedia: Boolean): Boolean = !(hasSelection && isMedia)

    fun allowsMediaInsert(hasSelection: Boolean): Boolean = allowsInsert(hasSelection, isMedia = true)

    fun allowsInlineInsert(hasSelection: Boolean, kind: String): Boolean =
        allowsInsert(hasSelection, isMedia = isMediaInlineKind(kind))
}
