package com.sideroca.shinian

/**
 * 正文「字色」色库。
 *
 * 只收**中国传统色里适合落在米白纸上**的颜色：深一点、饱和一点，
 * 避免选完像没变色。名称沿用文件夹色库里已经出现过的叫法，保持同一套语言。
 */
object TextPalette {
    /** 先给 8 个真正分得开的颜色；剩下的传统色放在「更多」里，避免一眼看过去全一样。 */
    val DISTINCT: List<String> = listOf(
        "白", "墨", "朱砂", "赭石", "赤金", "竹青", "天水碧", "石青", "黛"
    )

    /** 常用色专用：白色不属于中国传统色，放在这里供常用行/自定义模式取用 */
    val WHITE: Int = 0xFFFFFFFF.toInt()

    fun colorOf(name: String): Int? =
        if (name == "白") WHITE else COLORS.firstOrNull { it.first == name }?.second

    /** 中国传统色：正好 35 色 = 7 行 × 5 列，不再把白色混进来破坏方阵 */
    val COLORS: List<Pair<String, Int>> = listOf(
        "朱砂" to 0xFF942C00.toInt(),
        "胭脂" to 0xFF944343.toInt(),
        "海棠红" to 0xFF941A2A.toInt(),
        "绯红" to 0xFFC04243.toInt(),
        "绛紫" to 0xFF9675A0.toInt(),
        "藕荷" to 0xFF912340.toInt(),
        "桃红" to 0xFF944356.toInt(),
        "烟霞" to 0xFF944353.toInt(),
        "赭石" to 0xFFD96938.toInt(),
        "琥珀" to 0xFF943D00.toInt(),
        "檀" to 0xFF944335.toInt(),
        "绾" to 0xFF945543.toInt(),
        "柘黄" to 0xFF946503.toInt(),
        "赤金" to 0xFF946700.toInt(),
        "缃色" to 0xFF946F00.toInt(),
        "茶叶末" to 0xFF6E5B3F.toInt(),
        "鳝鱼黄" to 0xFF94723C.toInt(),
        "墨" to 0xFF23201A.toInt(),
        "黛" to 0xFF4A4266.toInt(),
        "黛蓝" to 0xFF425066.toInt(),
        "鸦青" to 0xFF424C50.toInt(),
        "玄青" to 0xFF3D3B4F.toInt(),
        "玄色" to 0xFF2B2B33.toInt(),
        "石青" to 0xFF1C5FD9.toInt(),
        "石绿" to 0xFF219493.toInt(),
        "竹青" to 0xFF789262.toInt(),
        "天水碧" to 0xFF5AA4AE.toInt(),
        "汝窑天青" to 0xFF438894.toInt(),
        "龙泉粉青" to 0xFF439467.toInt(),
        "梅子青" to 0xFF43945E.toInt(),
        "影青" to 0xFF023291.toInt(),
        "霁蓝" to 0xFF2773D9.toInt(),
        "青花钴蓝" to 0xFF2863D9.toInt(),
        "孔雀绿" to 0xFF1F8A70.toInt(),
        "艾绿" to 0xFF589443.toInt()
    )
}
