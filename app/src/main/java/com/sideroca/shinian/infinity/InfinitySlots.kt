package com.sideroca.shinian.infinity

import android.content.Context
import org.json.JSONObject

data class InfinitySlot(
    val px: Float, val py: Float, val pz: Float,
    val qx: Float, val qy: Float, val qz: Float, val qw: Float,
    val sx: Float, val sy: Float,
    val phase: Float,
    val spinDegPerSec: Float
)

object InfinitySlotStore {
    fun load(ctx: Context): List<InfinitySlot> {
        val txt = ctx.assets.open("infinity/slots.json").use { it.readBytes().toString(Charsets.UTF_8) }
        val arr = JSONObject(txt).getJSONArray("slots")
        val out = ArrayList<InfinitySlot>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val pos = o.getJSONArray("pos")
            val quat = o.getJSONArray("quat")
            val size = o.getJSONArray("size_px")
            out.add(
                InfinitySlot(
                    pos.getDouble(0).toFloat(), pos.getDouble(1).toFloat(), pos.getDouble(2).toFloat(),
                    quat.getDouble(0).toFloat(), quat.getDouble(1).toFloat(),
                    quat.getDouble(2).toFloat(), quat.getDouble(3).toFloat(),
                    (size.getDouble(0) / 5.01).toFloat(), (size.getDouble(1) / 3.70).toFloat(),
                    o.optDouble("phase", 0.0).toFloat(),
                    o.optDouble("spin_deg_per_s", -36.0).toFloat()
                )
            )
        }
        return out
    }
}
