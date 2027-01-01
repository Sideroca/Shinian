package com.sideroca.shinian

/** 首页笔记卡片的外形规格（封面取景框与卡片本体共用同一份；每张卡片可独立覆盖形状/圆角）。 */
object HomeCardSpec {
    const val WIDTH_DP = 150f
    const val HEIGHT_DP = 138f
    const val ASPECT = WIDTH_DP / HEIGHT_DP
    const val SHAPE = "roundrect"
    const val RADIUS_DP = 12f

    fun shapeFor(noteId: Long?): String =
        if (noteId != null) try { Settings.noteCardShape(noteId) } catch (_: Throwable) { SHAPE } else SHAPE

    fun radiusDpFor(noteId: Long?): Float =
        if (noteId != null) try { Settings.noteCardRadiusDp(noteId) } catch (_: Throwable) { RADIUS_DP } else RADIUS_DP

    fun aspectFor(noteId: Long?): Float = ASPECT
}
