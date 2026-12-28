package com.sideroca.shinian

/** 首页笔记卡片的外形规格（封面取景框与卡片本体共用同一份，避免各写一个数）。 */
object HomeCardSpec {
    const val WIDTH_DP = 150f
    const val HEIGHT_DP = 138f
    const val ASPECT = WIDTH_DP / HEIGHT_DP
    const val SHAPE = "roundrect"
    const val RADIUS_DP = 12f
}
