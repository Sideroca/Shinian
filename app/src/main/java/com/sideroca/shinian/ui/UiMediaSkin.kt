package com.sideroca.shinian.ui

import android.graphics.BitmapFactory
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import java.io.File

/** 控件皮肤媒体解码：静态图用 BitmapFactory；GIF/动态 WebP/APNG 走 ImageDecoder 动画路径。 */
object UiMediaSkin {
    fun isAnimatedCandidate(file: File): Boolean {
        val e = file.extension.lowercase()
        return e == "gif" || e == "webp" || e == "apng" || e == "png"
    }

    fun isVideo(file: File): Boolean {
        val e = file.extension.lowercase()
        return e == "mp4" || e == "webm" || e == "mkv" || e == "m4v"
    }

    /** 解码为 Drawable；动态图返回可播放的 AnimatedImageDrawable（API28+），失败退回首帧 BitmapDrawable。 */
    fun decode(file: File, view: View): Drawable? {
        if (!file.exists() || file.length() <= 0L) return null
        val ext = file.extension.lowercase()
        if (Build.VERSION.SDK_INT >= 28 && (ext == "gif" || ext == "webp" || ext == "apng")) {
            try {
                val src = android.graphics.ImageDecoder.createSource(file)
                val d = android.graphics.ImageDecoder.decodeDrawable(src) { decoder, _, _ ->
                    decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                }
                if (d is AnimatedImageDrawable) {
                    try {
                        d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        d.start()
                    } catch (_: Throwable) {}
                }
                return d
            } catch (_: Throwable) {
            }
        }
        val bmp = try { BitmapFactory.decodeFile(file.absolutePath) } catch (_: Throwable) { null } ?: return null
        return BitmapDrawable(view.resources, bmp)
    }

    fun stop(drawable: Drawable?) {
        if (drawable is AnimatedImageDrawable) {
            try { drawable.stop() } catch (_: Throwable) {}
        }
    }
}
