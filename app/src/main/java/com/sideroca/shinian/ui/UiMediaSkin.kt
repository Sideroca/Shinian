package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.view.View
import com.sideroca.shinian.core.ui.UiImageFormat
import java.io.File

/**
 * Android 侧的控件皮肤媒体解码适配层：
 * - 格式判定/扩展名规则在纯 JVM 的 UiImageFormat 里（可被其它渲染后端复用）；
 * - 这里只负责 ImageDecoder / BitmapFactory 解码与动画 Drawable 生命周期。
 */
object UiMediaSkin {
    /** 选图后的保存扩展名：优先 MIME，其次原文件名后缀，最后退回 png。 */
    fun guessExtension(ctx: Context, uri: Uri): String {
        val mime = try {
            ctx.contentResolver.getType(uri)?.lowercase()
        } catch (_: Throwable) {
            null
        }
        val name = try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else null
                } else null
            }
        } catch (_: Throwable) {
            null
        }
        return UiImageFormat.preferredExtension(mime, name)
    }

    /** 按文件头判断真实类型（gif/webp/apng/png），不依赖扩展名。 */
    fun detectKind(file: File): String? = UiImageFormat.sniff(file)

    fun isAnimatedCandidate(file: File): Boolean {
        val kind = UiImageFormat.sniff(file)
        return UiImageFormat.isAnimatedKind(kind ?: file.extension.lowercase())
    }

    fun isVideo(file: File): Boolean {
        val e = file.extension.lowercase()
        return e == "mp4" || e == "webm" || e == "mkv" || e == "m4v"
    }

    /**
     * 只返回"真正的动画 Drawable"（AnimatedImageDrawable）。静态图返回 null，
     * 让调用方继续走 UiAssetDrawable，保留 fit/tint/多状态，避免静态 WebP 被动画路径吞掉。
     */
    fun decodeAnimated(file: File, view: View): AnimatedImageDrawable? {
        if (Build.VERSION.SDK_INT < 28) return null
        if (!file.exists() || file.length() <= 0L) return null
        if (!isAnimatedCandidate(file)) return null
        return try {
            val src = android.graphics.ImageDecoder.createSource(file)
            val d = android.graphics.ImageDecoder.decodeDrawable(src) { decoder, _, _ ->
                decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
            if (d is AnimatedImageDrawable) {
                try {
                    d.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    d.start()
                } catch (_: Throwable) {
                }
                d
            } else null
        } catch (_: Throwable) {
            null
        }
    }

    /** 解码为 Drawable；动态图返回可播放的 AnimatedImageDrawable（API28+），失败退回首帧 BitmapDrawable。 */
    fun decode(file: File, view: View): Drawable? {
        if (!file.exists() || file.length() <= 0L) return null
        decodeAnimated(file, view)?.let { return it }
        val bmp = try { BitmapFactory.decodeFile(file.absolutePath) } catch (_: Throwable) { null } ?: return null
        return BitmapDrawable(view.resources, bmp)
    }

    fun stop(drawable: Drawable?) {
        when (drawable) {
            is AnimatedImageDrawable -> try { drawable.stop() } catch (_: Throwable) {}
            is UiAnimatedAssetDrawable -> try { drawable.stop() } catch (_: Throwable) {}
        }
    }
}
