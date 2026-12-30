package com.sideroca.shinian.core.media

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaGeometry

/** 退格/向前删除方向：BACKWARD 找光标左侧紧邻媒体，FORWARD 找光标右侧紧邻媒体。 */
enum class MediaDeleteDirection { BACKWARD, FORWARD }

/**
 * 光标删除媒体的纯 JVM 判定（不看媒体是否独占一行、不看媒体高度是否等于行高）：
 * - 只看光标所在高度带内，媒体边与光标之间有没有文字字形/别的媒体；
 * - 光标紧贴媒体右缘时，即使光标更右边还有文字，也允许退格删该媒体；
 * - 媒体右侧横向区域没有文字（虚拟光标/空白区）同样允许；
 * - 媒体与光标之间夹着任何文字或别的对象则不删媒体；
 * - Backspace / Delete 走同一规则，仅方向相反。
 */
object MediaCaretDeletionRule {
    private const val EPS = 0.5f

    fun adjacentMedia(
        page: PageLayoutResult,
        caret: CaretPosition?,
        direction: MediaDeleteDirection
    ): BlockId? {
        if (caret == null || caret.pageIndex != page.pageIndex) return null
        val geo = page.resolveCaret(caret) ?: return null
        val caretX = geo.x
        val bandTop = geo.top
        val bandBottom = geo.bottom
        if (bandBottom <= bandTop) return null

        val candidates = page.media.mapNotNull { pm ->
            val box = MediaGeometry.occupancyBox(pm.placement)
            // 只要求光标所在行带与媒体纵向有交集；不要求媒体只占一行或高度与行高一致。
            if (box.bottom <= bandTop + EPS || box.top >= bandBottom - EPS) return@mapNotNull null
            when (direction) {
                MediaDeleteDirection.BACKWARD -> if (box.right > caretX + EPS) return@mapNotNull null
                MediaDeleteDirection.FORWARD -> if (box.left < caretX - EPS) return@mapNotNull null
            }
            pm.blockId to box
        }.sortedBy { (_, box) ->
            // 选离光标最近的媒体边
            if (direction == MediaDeleteDirection.BACKWARD) -box.right else box.left
        }
        if (candidates.isEmpty()) return null

        for ((id, box) in candidates) {
            val betweenLeft: Float
            val betweenRight: Float
            if (direction == MediaDeleteDirection.BACKWARD) {
                betweenLeft = box.right
                betweenRight = caretX
            } else {
                betweenLeft = caretX
                betweenRight = box.left
            }
            if (betweenRight < betweenLeft - EPS) continue
            if (hasGlyphBetween(page, betweenLeft, betweenRight, bandTop, bandBottom)) continue
            if (hasOtherMediaBetween(page, id, betweenLeft, betweenRight, bandTop, bandBottom)) continue
            return id
        }
        return null
    }

    /** 光标高度带内、水平区间 [left,right] 是否夹着任意文字/行内对象字形。 */
    private fun hasGlyphBetween(
        page: PageLayoutResult,
        left: Float,
        right: Float,
        bandTop: Float,
        bandBottom: Float
    ): Boolean {
        if (right <= left + EPS) return false
        for (st in page.streams) {
            for (line in st.lines) {
                if (line.bottom <= bandTop + EPS || line.y >= bandBottom - EPS) continue
                for (g in line.glyphs) {
                    if (g.width <= 0f) continue
                    val gx0 = g.x
                    val gx1 = g.x + g.width
                    if (gx1 <= left + EPS || gx0 >= right - EPS) continue
                    return true
                }
            }
        }
        return false
    }

    /** 光标高度带内、候选媒体与光标之间是否夹着别的媒体对象。 */
    private fun hasOtherMediaBetween(
        page: PageLayoutResult,
        candidateId: BlockId,
        left: Float,
        right: Float,
        bandTop: Float,
        bandBottom: Float
    ): Boolean {
        if (right <= left + EPS) return false
        for (pm in page.media) {
            if (pm.blockId == candidateId) continue
            val b = MediaGeometry.occupancyBox(pm.placement)
            if (b.bottom <= bandTop + EPS || b.top >= bandBottom - EPS) continue
            if (b.right > left + EPS && b.left < right - EPS) return true
        }
        return false
    }
}
