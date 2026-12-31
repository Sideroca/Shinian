package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.UiEdit
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import com.sideroca.shinian.editor.ui.SkinStore

/**
 * 「恢复默认全部界面/主题」的唯一入口：
 * - UiPack（overrides / pages / theme / wallpapers / audio / batch）先备份再清空；
 * - SkinStore 色槽/形状/效果/组件覆盖清空；
 * - 64 套主题回到拾念原纸色默认；字体、默认字号、笔画、音频条配色回默认；
 * - 首页/设置页/底部面板壁纸回默认；燃烧音效回默认；
 * - 旧版 UiEdit 自定义与布局方案清空。
 * 不碰笔记内容、笔记内媒体、回收站等用户数据。
 */
object UiFullReset {
    fun resetAll(ctx: Context) {
        try { UiControlRuntime.resetAll(ctx) } catch (_: Throwable) {}
        try { SkinStore.save(ctx, SkinStore.Overrides()) } catch (_: Throwable) {}
        try { Themes.select(ctx, "") } catch (_: Throwable) {}
        try {
            Settings.setEditorFont("sans")
            Settings.setNoteFontSize(15f)
            Settings.setBodyStroke(0)
            Settings.setAudioBarSpec(UiAudioBarSpec.DEFAULT)
            Settings.setBurnSound("default")
            Settings.setClickSoundPath("")
            Settings.setBlankClickSoundPath("")
            Settings.setCursorClickSoundPath("")
            Settings.resetWallpapers(ctx)
            Settings.resetUiLayoutProfiles()
        } catch (_: Throwable) {}
        try { UiEdit.clearAll(ctx) } catch (_: Throwable) {}
        try { UiClickSound.reset() } catch (_: Throwable) {}
    }
}
