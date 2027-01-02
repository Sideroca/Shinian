package com.sideroca.shinian

import android.widget.SeekBar
import com.sideroca.shinian.ui.UiSeekRatchet

/**
 * 拾念主题适配的滑条棘轮卡位：实际逻辑在 UI 引擎通用 `ui/UiSeekRatchet`，
 * 这里只负责取当前主题文字色作为 thumb 颜色，兼容旧调用点。
 */
object Ratchet {
    fun defaultStep(range: Int): Int = UiSeekRatchet.defaultStep(range)

    fun attach(
        sb: SeekBar,
        step: Int,
        onChanged: () -> Unit,
        onFinished: () -> Unit = {},
        onStartTracking: (() -> Unit)? = null,
        onUserChanged: (() -> Unit)? = null
    ) {
        val ink = try { Themes.color(sb.context, R.attr.cInk) } catch (_: Throwable) { 0xFF3B4634.toInt() }
        UiSeekRatchet.attach(
            sb = sb,
            step = step,
            inkColor = ink,
            onChanged = onChanged,
            onFinished = onFinished,
            onStartTracking = onStartTracking,
            onUserChanged = onUserChanged
        )
    }
}
