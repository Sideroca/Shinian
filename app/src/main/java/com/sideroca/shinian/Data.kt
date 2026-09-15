package com.sideroca.shinian

/** 演示期的内存数据仓库（正式版会换成 Room 数据库） */
object Data {

    val folderNames = listOf("剧情", "角色", "系统", "素材", "待遴选", "闪译", "杂想")

    data class Note(
        var title: String,
        var body: String,
        var tag: String,
        var content: CharSequence = body,
        var pinned: Boolean = false,
        var isPrivate: Boolean = false
    )

    val notes = mutableListOf(
        Note("主角失忆的第二种处理", "不直接失忆，而是「记忆被替换」——旧照片里的自己，他完全不认识了。", "剧情"),
        Note("开场十分钟", "十分钟内必须发生一次「反常」，让玩家意识到世界不对劲。", "结构"),
        Note("第二章 · 雨夜", "雨夜是信息交换的场景；伞是道具，也是情绪。", "剧情"),
        Note("动机藏三层", "表层 / 里层 / 真层，逐章剥开。", "剧情"),
        Note("对白节奏笔记", "长句之后跟一个短句，节奏会「落地」。", "写作"),
        Note("道具与伞", "伞在第 2 章出现三次：遮雨、指路、告别。", "道具"),
        Note("主题词：雨", "雨 = 记忆的载体。每场雨都要推进一层。", "主题"),
        Note("下章待办", "列出三件：换场景、引入新角色、回收伏笔。", "待办")
    )
}
