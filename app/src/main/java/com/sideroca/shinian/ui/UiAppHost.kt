package com.sideroca.shinian.ui

import android.app.Activity
import android.content.Context
import android.view.View
import com.sideroca.shinian.core.ui.UiControlDescriptor

/** 宿主点击音设置快照：UI 引擎只读这个结构，不直接依赖 app 的 Settings。 */
data class UiClickSoundHostSettings(
    val enabled: Boolean = false,
    val clickPath: String = "",
    val blankPath: String = "",
    val cursorPath: String = ""
)

/**
 * 通用 UI 引擎 → 应用宿主的注入点（单向：应用层注册，引擎只回调）。
 * 应用层（如 appui/UiAppHostAdapter）负责填编辑器工具目录、Activity→页面映射、
 * 文本输入 View 判定、点击音设置、完整 UI 重置扩展；未注册时引擎保持中性默认。
 */
object UiAppHost {
    /** 页面额外控件目录（如 editor.tool.*）；引擎内置目录不再 import editor。 */
    @Volatile var extraDescriptors: ((String) -> List<UiControlDescriptor>)? = null

    /** Activity 类名 → 页面 id 的宿主表。 */
    @Volatile var pageForActivity: ((Activity?) -> String)? = null

    /** 判断 View 是否编辑器文本/画布点击目标（原 ClickSoundRuntime 内写死 ShinianEditorView 类名）。 */
    @Volatile var isTextInputView: ((View) -> Boolean)? = null

    /** 全局点击音配置读取器。 */
    @Volatile var clickSoundSettings: (() -> UiClickSoundHostSettings)? = null

    /** 应用层完整 UI 重置扩展（主题/字体/皮肤/壁纸/旧 UiEdit 等，非通用引擎数据）。 */
    @Volatile var appReset: ((Context) -> Unit)? = null
}
