package com.sideroca.shinian.core.scene3d

import org.json.JSONObject

/**
 * 原版 archive-cassette 的文字区（模型本地、未居中坐标；x∈[-2.5,2.5], y∈[0,3.7], 正面 z≈0.21）。
 * 来源 /workspace/∞盒子阵列/box_styles/text_zones.json。
 */
data class InfinityTextZone(
    val id: String,
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float
) {
    val width: Float get() = x1 - x0
    val height: Float get() = y1 - y0
}

object InfinityTextZones {
    /** cassette.bin 的顶点已减去的包围盒中心（与 make_proto_assets.py 一致）。 */
    const val CENTER_X = 0.0052f
    const val CENTER_Y = 1.85f
    const val CENTER_Z = 0.0582f
    /** 正面盖板 z 面（原模型坐标）。 */
    const val FRONT_Z = 0.21f

    val MAIN: InfinityTextZone = InfinityTextZone("front_main", -2.0f, 0.72f, 2.0f, 2.72f)

    fun parse(json: String): List<InfinityTextZone> {
        val arr = JSONObject(json).getJSONArray("zones")
        val out = ArrayList<InfinityTextZone>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val r = o.getJSONArray("rect")
            out.add(
                InfinityTextZone(
                    id = o.optString("id", "zone$i"),
                    x0 = r.getDouble(0).toFloat(), y0 = r.getDouble(1).toFloat(),
                    x1 = r.getDouble(2).toFloat(), y1 = r.getDouble(3).toFloat()
                )
            )
        }
        return out
    }

    /** 取主文字区（front_main；没有就第一个）。 */
    fun mainZone(zones: List<InfinityTextZone>): InfinityTextZone? =
        zones.firstOrNull { it.id == "front_main" } ?: zones.firstOrNull()
}
