package com.sideroca.shinian

/**
 * 自用色板。
 *
 * **这九种颜色对用户意义重大**，所以它们在这里有一个正式的位置 ——
 * 而不是散落在各个文件里写死。任何"要选颜色"的地方都应该从这里取：
 * 黑洞配色、以后的特效、强调色……
 *
 * ⚠️ 想改颜色？**只改这里**。改一处，全局生效。
 */
object Palette {

    data class Named(val name: String, val color: Int)

    /** 用户点名"意义重大"的九色 */
    val SIGNATURE: List<Named> = listOf(
        Named("樱花粉", 0xFFFFDAE4.toInt()),
        Named("亮蓝", 0xFF66CCFF.toInt()),
        Named("极光绿", 0xFF78C8A0.toInt()),
        Named("天蓝", 0xFF96D2F0.toInt()),
        Named("极光紫", 0xFFA08CDC.toInt()),
        Named("淡丁香紫", 0xFFC8AAE6.toInt()),
        Named("晨光橙", 0xFFFFA064.toInt()),
        Named("雾蓝灰", 0xFF8C9BAF.toInt()),
        Named("银白灰", 0xFFC8C8C8.toInt())
    )

    /**
     * 黑洞的 5 个部件（**语义槽**，不是"颜色"）。
     *
     * 这样做的好处：物理只负责**结构**（内热外冷、多普勒不对称），
     * 颜色由这 5 个槽决定 —— 于是"改成深蓝"不需要调温度，
     * 只需要换槽值。（见《拾念-参考-黑洞/README.md》里 DISK_TEMP 那一段。）
     */
    object Slot {
        const val VOID = "bh_void"        // 视界：中间那个圆
        const val RING = "bh_ring"        // 光子环：最细最亮的一圈
        const val DISK_IN = "bh_disk_in"  // 吸积盘内圈（最热）
        const val DISK_OUT = "bh_disk_out"// 吸积盘外圈（较冷）
        const val GLOW = "bh_glow"        // 外围辉光
    }

    data class SlotDef(val key: String, val label: String, val hint: String)

    val SLOTS: List<SlotDef> = listOf(
        SlotDef(Slot.VOID, "中心黑圆", "洞的最中间；通常保持近黑，不建议调亮"),
        SlotDef(Slot.RING, "亮环", "紧贴黑圆的一圈亮线，最显眼"),
        SlotDef(Slot.DISK_IN, "内圈光", "靠近洞口的那层光"),
        SlotDef(Slot.DISK_OUT, "外圈光", "离洞口远一点的那层光"),
        SlotDef(Slot.GLOW, "最外光晕", "最外面淡淡的一圈")
    )

    /** 一套预设 = 5 个槽各给一个值 */
    data class Preset(val name: String, val colors: Map<String, Int>)

    /**
     * 三套预设。**第一套是物理正确的默认值**（黑体：内蓝白、外橙红）。
     * 第二套直接用用户自己的九色 —— "你的黑洞，默认就是你的颜色"。
     */
    val PRESETS: List<Preset> = listOf(
        // ★ 第一套是**默认**：A 皮肤「冰蓝」——结构求真（亮线紧贴黑圆）、材质求纸。
        //   颜色**全部取自她的九色**（亮蓝 / 天蓝 / 雾蓝灰）。
        //   ★ 为什么蓝的在米黄纸上"看着像发光"？因为它**比纸更暗、但饱和得多**：
        //     亮蓝 #66CCFF 的 L≈187，比纸(245)暗 58 —— 观感是"亮"，测出来是"暗"。
        //     **在纸上做"发光"，靠的是彩度差，不是亮度差。**
        Preset(
            "冰蓝（默认）", mapOf(
                Slot.VOID to 0xFF0A0A12.toInt(),      // 视界：近黑（略带蓝）
                Slot.RING to 0xFFE4F2FF.toInt(),      // 亮线：冰白蓝（紧贴视界那一圈）
                Slot.DISK_IN to 0xFF96D2F0.toInt(),   // 印痕：天蓝
                Slot.DISK_OUT to 0xFF66CCFF.toInt(),  // 晕带：亮蓝
                Slot.GLOW to 0xFF8C9BAF.toInt()       // 长尾：雾蓝灰
            )
        ),
        Preset(
            "纸上的洞（墨）", mapOf(
                Slot.VOID to 0xFF0A0A0C.toInt(),
                Slot.RING to 0xFFFFF1D8.toInt(),
                Slot.DISK_IN to 0xFF6E6350.toInt(),
                Slot.DISK_OUT to 0xFF4A4238.toInt(),
                Slot.GLOW to 0xFF282622.toInt()
            )
        ),
        Preset(
            "物理黑体", mapOf(
                Slot.VOID to 0xFF0A0A0C.toInt(),
                Slot.RING to 0xFFFFF6E4.toInt(),
                Slot.DISK_IN to 0xFFCFE0FF.toInt(),
                Slot.DISK_OUT to 0xFFFF8A3C.toInt(),
                Slot.GLOW to 0xFFFFB070.toInt()
            )
        ),
        Preset(
            "我们的九色", mapOf(
                Slot.VOID to 0xFF101018.toInt(),
                Slot.RING to 0xFF66CCFF.toInt(),        // 亮蓝
                Slot.DISK_IN to 0xFF96D2F0.toInt(),     // 天蓝
                Slot.DISK_OUT to 0xFFA08CDC.toInt(),    // 极光紫
                Slot.GLOW to 0xFFC8AAE6.toInt()         // 淡丁香紫
            )
        ),
        Preset(
            "深蓝", mapOf(
                Slot.VOID to 0xFF070A14.toInt(),
                Slot.RING to 0xFFDCEBFF.toInt(),
                Slot.DISK_IN to 0xFF66CCFF.toInt(),     // 亮蓝
                Slot.DISK_OUT to 0xFF2E4E8F.toInt(),
                Slot.GLOW to 0xFF8C9BAF.toInt()         // 雾蓝灰
            )
        )
    )

    /** 默认（没设过时用）：物理黑体那套 */
    fun defaultOf(key: String): Int =
        PRESETS[0].colors[key] ?: 0xFF0A0A0C.toInt()

    /** 选色盘 = 九色 + 黑洞必须的几个中性/极值（纯黑、纸白） */
    val PICKER: List<Named> = SIGNATURE + listOf(
        Named("近黑", 0xFF0A0A0C.toInt()),
        Named("墨", 0xFF23201A.toInt()),
        Named("纸白", 0xFFFFFDF7.toInt()),
        Named("纯白", 0xFFFFFFFF.toInt())
    )
}
