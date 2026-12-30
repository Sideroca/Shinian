package com.sideroca.shinian.core.action

import com.sideroca.shinian.core.edit.EditorSession
import com.sideroca.shinian.core.model.TextStyle
import kotlin.math.max
import kotlin.math.min

/**
 * 编辑器动作层：面板按钮、AI、快捷键都调用同一份动作，不各自复制逻辑。
 * arg 用于长按参数卡/脚本传入数值（例如字色 ARGB、透明度、纸底颜色）。
 */
interface EditorAction {
    val id: String
    val label: String
    val longPressDescription: String? get() = null
    fun isEnabled(session: EditorSession): Boolean = true
    fun isSelected(session: EditorSession): Boolean = false
    fun execute(session: EditorSession, arg: String? = null): Boolean
}

data class EditorActionState(
    val enabled: Boolean,
    val selected: Boolean
)

class EditorActionRegistry(actions: List<EditorAction>) {
    private val byId = LinkedHashMap<String, EditorAction>().apply {
        for (a in actions) {
            require(!containsKey(a.id)) { "重复的动作 id：${a.id}" }
            put(a.id, a)
        }
    }
    val all: List<EditorAction> get() = byId.values.toList()
    fun get(id: String): EditorAction? = byId[id]
    fun state(id: String, session: EditorSession): EditorActionState? {
        val a = byId[id] ?: return null
        return EditorActionState(a.isEnabled(session), a.isSelected(session))
    }
    fun execute(id: String, session: EditorSession, arg: String? = null): Boolean {
        val a = byId[id] ?: return false
        if (!a.isEnabled(session)) return false
        return a.execute(session, arg)
    }
}

object EditorActionIds {
    const val BOLD = "bold"
    const val ITALIC = "italic"
    const val UNDERLINE = "underline"
    const val STRIKE = "strike"
    const val SHADOW = "shadow"
    const val COLOR = "color"
    const val CLEAR_COLOR = "clear_color"
    const val ALPHA = "alpha"
    const val SIZE_DOWN = "size_down"
    const val SIZE_UP = "size_up"
    const val FONT_SIZE = "font_size"
    const val QUOTE = "quote"
    const val PARA_GAP = "para_gap"
    const val PAPER = "paper"
    const val CLEAR_PAPER = "clear_paper"
    const val CLEAR_FORMAT = "clear_format"
    const val UNDO = "undo"
    const val REDO = "redo"
}

private fun styleAction(
    session: EditorSession,
    transform: (TextStyle) -> TextStyle
): Boolean = session.applyOrStoreStyle(transform)

private fun hasTextSelection(session: EditorSession): Boolean = session.selectedTextRanges().isNotEmpty()

object BuiltInActions {
    val all: List<EditorAction> = listOf(
        object : EditorAction {
            override val id = EditorActionIds.BOLD
            override val label = "B"
            override val longPressDescription = "加粗力度 0.1–1.6"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().bold > 0f
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val current = session.styleAtSelectionStart()
                val w = arg?.toFloatOrNull()?.coerceIn(0.1f, 1.6f)
                return styleAction(session) { st ->
                    // 若传了参数则设力度；否则按当前是否存在切换厚薄（默认 1.0）。
                    val useArg = arg != null && w != null
                    if (useArg) st.copy(bold = w!!)
                    else if (current.bold > 0f) st.copy(bold = 0f) else st.copy(bold = 1f)
                }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.ITALIC
            override val label = "I"
            override val longPressDescription = "倾斜程度 0.05–0.8"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().italicSkew > 0f
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val current = session.styleAtSelectionStart()
                val skew = arg?.toFloatOrNull()?.coerceIn(0.05f, 0.8f)
                return styleAction(session) { st ->
                    if (skew != null) st.copy(italicSkew = skew)
                    else if (current.italicSkew > 0f) st.copy(italicSkew = 0f) else st.copy(italicSkew = 0.28f)
                }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.UNDERLINE
            override val label = "U"
            override val longPressDescription = "下划线颜色 / 间距"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().underline
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val cur = session.styleAtSelectionStart().underline
                return styleAction(session) { it.copy(underline = !cur) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.STRIKE
            override val label = "S"
            override val longPressDescription = "删除线粗细 / 上下位置 / 颜色"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().strike
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val cur = session.styleAtSelectionStart().strike
                return styleAction(session) { it.copy(strike = !cur) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.SHADOW
            override val label = "阴影"
            override val longPressDescription = "阴影模糊半径 / 偏移 / 颜色 / 浓度"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().shadow
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val cur = session.styleAtSelectionStart().shadow
                return styleAction(session) { it.copy(shadow = !cur) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.COLOR
            override val label = "字色"
            override val longPressDescription = "ARGB 颜色整数"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().color != null
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val color = arg?.toLongOrNull()?.toInt() ?: return false
                return styleAction(session) { it.copy(color = color) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.CLEAR_COLOR
            override val label = "默认字色"
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean =
                styleAction(session) { it.copy(color = null) }
        },
        object : EditorAction {
            override val id = EditorActionIds.ALPHA
            override val label = "透明"
            override val longPressDescription = "透明度 0–255"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().alpha != 255
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val a = arg?.toIntOrNull()?.coerceIn(0, 255) ?: 128
                return styleAction(session) { it.copy(alpha = a) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.SIZE_DOWN
            override val label = "A-"
            override val longPressDescription = "缩小比例（默认 0.9）"
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val f = arg?.toFloatOrNull()?.coerceIn(0.5f, 0.99f) ?: 0.9f
                return styleAction(session) { it.copy(fontScale = (it.fontScale * f).coerceIn(0.5f, 3f)) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.SIZE_UP
            override val label = "A+"
            override val longPressDescription = "放大比例（默认 1.12）"
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val f = arg?.toFloatOrNull()?.coerceIn(1.01f, 2f) ?: 1.12f
                return styleAction(session) { it.copy(fontScale = (it.fontScale * f).coerceIn(0.5f, 3f)) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.FONT_SIZE
            override val label = "字号"
            override val longPressDescription = "字号比例 0.5–3.0（绝对比例，不是乘倍率）"
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val scale = arg?.toFloatOrNull()?.coerceIn(0.5f, 3f) ?: return false
                return styleAction(session) { it.copy(fontScale = scale) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.QUOTE
            override val label = "引用"
            override val longPressDescription = "引用缩进像素（默认 16）"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().quoteIndent > 0f
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val cur = session.styleAtSelectionStart().quoteIndent
                val indent = arg?.toFloatOrNull()?.coerceIn(4f, 200f) ?: 16f
                return styleAction(session) { it.copy(quoteIndent = if (cur > 0f) 0f else indent) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.PARA_GAP
            override val label = "段距"
            override val longPressDescription = "段距额外像素（可为负）"
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val gap = arg?.toFloatOrNull() ?: return false
                return styleAction(session) { it.copy(paragraphGapPx = gap) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.PAPER
            override val label = "纸底"
            override val longPressDescription = "颜色ARGB,高度百分比"
            override fun isSelected(session: EditorSession) = session.styleAtSelectionStart().paperColor != null
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean {
                val parts = arg?.split(',')?.map { it.trim() } ?: return false
                val color = parts.getOrNull(0)?.toLongOrNull()?.toInt() ?: return false
                val pct = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100) ?: 35
                return styleAction(session) { it.copy(paperColor = color, paperHeightPct = pct) }
            }
        },
        object : EditorAction {
            override val id = EditorActionIds.CLEAR_PAPER
            override val label = "去纸底"
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean =
                styleAction(session) { it.copy(paperColor = null) }
        },
        object : EditorAction {
            override val id = EditorActionIds.CLEAR_FORMAT
            override val label = "清格式"
            override fun isEnabled(session: EditorSession) = true
            override fun execute(session: EditorSession, arg: String?): Boolean =
                styleAction(session) { TextStyle() }
        },
        object : EditorAction {
            override val id = EditorActionIds.UNDO
            override val label = "↶"
            override fun isEnabled(session: EditorSession) = session.canUndo
            override fun execute(session: EditorSession, arg: String?): Boolean = session.undo()
        },
        object : EditorAction {
            override val id = EditorActionIds.REDO
            override val label = "↷"
            override fun isEnabled(session: EditorSession) = session.canRedo
            override fun execute(session: EditorSession, arg: String?): Boolean = session.redo()
        }
    )

    val registry: EditorActionRegistry by lazy { EditorActionRegistry(all) }
}
