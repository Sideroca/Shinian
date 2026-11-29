package com.sideroca.shinian

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat

/** 正文字体：系统三档 + 内置三款（已裁剪常用字集）。
 *  文楷 = 霞鹜文楷（OFL）· 行书 = 志莽行书（OFL）· 小薇宋 = 站酷小薇（OFL） */
object Fonts {

    fun typeface(c: Context, which: String): Typeface {
        val fallback = Typeface.create("serif", Typeface.NORMAL)
        return when (which) {
            "sans" -> Typeface.create("sans-serif", Typeface.NORMAL)
            "mono" -> Typeface.create("monospace", Typeface.NORMAL)
            "wenkai" -> ResourcesCompat.getFont(c, R.font.wenkai) ?: fallback
            "xingshu" -> ResourcesCompat.getFont(c, R.font.xingshu) ?: fallback
            "xiaowei" -> ResourcesCompat.getFont(c, R.font.xiaowei) ?: fallback
            // 得意黑（Smiley Sans, OFL）：展示/标题向，官方不建议做正文
            "smiley" -> ResourcesCompat.getFont(c, R.font.smiley) ?: fallback
            else -> fallback
        }
    }

    fun label(which: String): String = when (which) {
        "sans" -> "黑体（系统）"
        "mono" -> "等宽"
        "wenkai" -> "文楷"
        "xingshu" -> "行书"
        "xiaowei" -> "小薇宋"
        "smiley" -> "得意黑（展示）"
        else -> "宋体（默认）"
    }
}
