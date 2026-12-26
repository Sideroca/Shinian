package com.sideroca.shinian

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import java.io.File

/**
 * 首页动态壁纸：GIF / 动态 WebP / APNG（ImageDecoder）与 MP4/WebM（MediaPlayer + TextureView）。
 * 离线本地文件，静音循环；页面临时不可见时暂停，离开页面释放解码器。
 */
object DynamicWall {
    const val PAGE_GIF = "dyn:gif"
    const val PAGE_VIDEO = "dyn:video"

    fun kind(wall: String): String = when {
        wall.startsWith("dyn:video") -> "video"
        wall.startsWith("dyn:gif") -> "gif"
        else -> ""
    }

    fun wallValue(kind: String): String = if (kind == "video") PAGE_VIDEO else PAGE_GIF

    fun pageFile(filesDir: File, wall: String): File {
        val k = kind(wall)
        return File(filesDir, if (k == "video") "dyn_page.mp4" else "dyn_page.gif")
    }

    fun noteFile(filesDir: File, wall: String, noteId: Long): File {
        val k = kind(wall)
        return File(filesDir, if (k == "video") "dynnote_$noteId.mp4" else "dynnote_$noteId.gif")
    }

    fun copyUri(activity: Activity, uri: Uri, dest: File): Boolean {
        return try {
            activity.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
                true
            } ?: false
        } catch (t: Throwable) {
            Logs.e("DynamicWall", t, "复制动态壁纸失败")
            false
        }
    }

    @Suppress("DEPRECATION")
    fun decodeDrawable(file: File): Drawable? {
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                val src = android.graphics.ImageDecoder.createSource(file)
                android.graphics.ImageDecoder.decodeDrawable(src) { decoder, _, _ ->
                    decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val b = BitmapFactory.decodeFile(file.absolutePath) ?: return null
                BitmapDrawable(android.content.res.Resources.getSystem(), b)
            }
        } catch (t: Throwable) {
            Logs.e("DynamicWall", t, "动态图解码失败")
            null
        }
    }

    /** 取动态壁纸的一帧（视频用 MediaMetadataRetriever，GIF/动态图用第一帧），供自动纸底做可读性采样 */
    fun firstFrame(file: File, kind: String): android.graphics.Bitmap? {
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            if (kind == "video") {
                val mmr = android.media.MediaMetadataRetriever()
                try {
                    mmr.setDataSource(file.absolutePath)
                    val b = mmr.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (b != null) return b
                } finally {
                    try {
                        mmr.release()
                    } catch (_: Throwable) {
                    }
                }
                null
            } else {
                BitmapFactory.decodeFile(file.absolutePath)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun stopAnimated(d: Drawable?) {
        if (d is AnimatedImageDrawable) {
            try {
                d.stop()
            } catch (_: Throwable) {
            }
        }
    }

    fun startAnimated(d: Drawable?) {
        if (d is AnimatedImageDrawable) {
            try {
                d.start()
            } catch (_: Throwable) {
            }
        }
    }
}
