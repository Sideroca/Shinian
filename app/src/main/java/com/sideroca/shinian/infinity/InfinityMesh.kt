package com.sideroca.shinian.infinity

import android.content.Context
import org.json.JSONObject

class InfinityMesh(val bin: ByteArray, val parts: List<Part>) {
    data class Part(
        val name: String, val material: String,
        val r: Float, val g: Float, val b: Float,
        val posOff: Int, val vtxCount: Int, val nrmOff: Int,
        val idxOff: Int, val idxCount: Int, val tris: Int
    )

    companion object {
        fun load(ctx: Context): InfinityMesh {
            val json = ctx.assets.open("infinity/cassette.json").use { it.readBytes().toString(Charsets.UTF_8) }
            val bin = ctx.assets.open("infinity/cassette.bin").use { it.readBytes() }
            val arr = JSONObject(json).getJSONArray("parts")
            val parts = ArrayList<Part>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val c = o.getJSONArray("color")
                parts.add(
                    Part(
                        o.getString("name"), o.getString("material"),
                        c.getDouble(0).toFloat(), c.getDouble(1).toFloat(), c.getDouble(2).toFloat(),
                        o.getInt("posOff"), o.getInt("vtxCount"), o.getInt("nrmOff"),
                        o.getInt("idxOff"), o.getInt("idxCount"), o.getInt("tris")
                    )
                )
            }
            return InfinityMesh(bin, parts)
        }
    }
}
