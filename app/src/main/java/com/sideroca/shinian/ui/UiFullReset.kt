package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.ui.UiAppHost

/**
 * 「恢复默认全部界面/主题」的通用引擎入口：
 * - UiPack（overrides / pages / theme / wallpapers / audio / batch）先备份再清空；
 * - 应用层主题/SkinStore/Settings/壁纸/旧 UiEdit 等通过 UiAppHost.appReset 注入（由 appui/UiAppHostAdapter 提供）；
 * - 点击音效运行态缓存重置。
 * 不碰笔记内容、笔记内媒体、回收站等用户数据。
 */
object UiFullReset {
    fun resetAll(ctx: Context) {
        try { UiControlRuntime.resetAll(ctx) } catch (_: Throwable) {}
        try { UiAppHost.appReset?.invoke(ctx) } catch (_: Throwable) {}
        try { UiClickSound.reset() } catch (_: Throwable) {}
    }
}
