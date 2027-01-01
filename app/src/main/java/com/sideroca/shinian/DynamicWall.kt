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

    fun pageFile(filesDir: File, wall: String, target: String = "page"): File {
        val k = kind(wall)
        val ext = if (k == "video") "mp4" else "gif"
        if (target == "page") return File(filesDir, "dyn_page.$ext")
        val safe = target.replace(':', '_').replace('/', '_')
        return File(filesDir, "dyn_$safe.$ext")
    }

    fun noteFile(filesDir: File, wall: String, noteId: Long): File {
        val k = kind(wall)
        return File(filesDir, if (k == "video") "dynnote_$noteId.mp4" else "dynnote_$noteId.gif")
    }

    fun coverFile(filesDir: File, wall: String, noteId: Long): File {
        val k = kind(wall)
        return File(filesDir, if (k == "video") "covernote_$noteId.mp4" else "covernote_$noteId.gif")
    }

    /**
     * 笔记卡片缩略图实际使用的动态媒体：
     * 1) 有独立封面视频且文件存在 → 用独立封面；
     * 2) 否则笔记内部是动态壁纸且文件存在 → 跟内部视频（默认继承）；
     * 3) 否则 null（走静态图片/纸色卡）。
     */
    fun cardSource(filesDir: File, noteId: Long, noteWall: String, coverWall: String): Pair<File, String>? {
        val ck = kind(coverWall)
        if (ck.isNotEmpty()) {
            val cf = coverFile(filesDir, coverWall, noteId)
            if (cf.exists() && cf.length() > 0) return cf to ck
        }
        val nk = kind(noteWall)
        if (nk.isNotEmpty()) {
            val nf = noteFile(filesDir, noteWall, noteId)
            if (nf.exists() && nf.length() > 0) return nf to nk
        }
        return null
    }

    fun copyUri(activity: Activity, uri: Uri, dest: File): Boolean {
        val tmp = File(dest.absolutePath + ".tmp")
        return try {
            val ok = activity.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { out -> input.copyTo(out) }
                true
            } ?: false
            if (!ok) return false
            // 先写临时文件再原子替换：旧 MediaPlayer 仍在读旧文件时不会被直接截断写坏
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            dest.setLastModified(System.currentTimeMillis())
            true
        } catch (t: Throwable) {
            Logs.e("DynamicWall", t, "复制动态壁纸失败")
            try {
                tmp.delete()
            } catch (_: Throwable) {
            }
            false
        }
    }

    /** 视频源版本指纹：同一个路径被替换成新文件时用来重建会话（path 相同但 mtime/size 变了） */
    fun sourceKey(file: File): String = file.absolutePath + "|" + file.length() + "|" + file.lastModified()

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

    /** 缩略首帧：给首页卡片做占位，避免全尺寸解码慢/占内存。 */
    fun firstFrameScaled(file: File, kind: String, maxDim: Int = 512): android.graphics.Bitmap? {
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            if (kind == "video") {
                val mmr = android.media.MediaMetadataRetriever()
                try {
                    mmr.setDataSource(file.absolutePath)
                    if (android.os.Build.VERSION.SDK_INT >= 27) {
                        mmr.getScaledFrameAtTime(
                            0,
                            android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxDim, maxDim
                        )
                    } else {
                        val raw = mmr.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (raw != null && maxOf(raw.width, raw.height) > maxDim) {
                            val sc = maxDim.toFloat() / maxOf(raw.width, raw.height)
                            val bw = (raw.width * sc).toInt().coerceAtLeast(1)
                            val bh = (raw.height * sc).toInt().coerceAtLeast(1)
                            android.graphics.Bitmap.createScaledBitmap(raw, bw, bh, true).also {
                                if (it !== raw) raw.recycle()
                            }
                        } else raw
                    }
                } finally {
                    try { mmr.release() } catch (_: Throwable) {}
                }
            } else {
                val raw = BitmapFactory.decodeFile(file.absolutePath)
                if (raw != null && maxOf(raw.width, raw.height) > maxDim) {
                    val sc = maxDim.toFloat() / maxOf(raw.width, raw.height)
                    val bw = (raw.width * sc).toInt().coerceAtLeast(1)
                    val bh = (raw.height * sc).toInt().coerceAtLeast(1)
                    android.graphics.Bitmap.createScaledBitmap(raw, bw, bh, true).also {
                        if (it !== raw) raw.recycle()
                    }
                } else raw
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 全屏壁纸取景比例：包含状态栏和导航栏的整块物理屏幕（我们的壁纸层是 edge-to-edge 铺满的）。
     * 不能用扣除系统栏后的“可用窗口高度”，否则选出来的画面会比实际多裁/少裁一截。
     */
    fun windowAspect(activity: Activity): Float {
        return try {
            if (Build.VERSION.SDK_INT >= 30) {
                val b = activity.windowManager.maximumWindowMetrics.bounds
                if (b.width() > 0 && b.height() > 0) {
                    return b.width().toFloat() / b.height()
                }
            }
            val dm = activity.resources.displayMetrics
            dm.widthPixels.toFloat() / dm.heightPixels.coerceAtLeast(1)
        } catch (_: Throwable) {
            val dm = activity.resources.displayMetrics
            dm.widthPixels.toFloat() / dm.heightPixels.coerceAtLeast(1)
        }
    }

    /**
     * 计算视频在 TextureView 里的取景矩阵（任意视频/视图尺寸都适用）。
     *
     * ⚠️ TextureView 默认已经把视频缓冲**拉伸铺满整个 View**（FILL），
     * setTransform 的矩阵是在这个“铺满视图”的基础上相对 View 做变换，
     * 不是直接按视频像素坐标缩放（旧实现用 viewW/videoW 的绝对缩放，
     * 导致视频变小/缩在左上、右下露灰底，且取景完全对不上）。
     *
     * 正确做法：只按宽高比给一个轴放大来保持比例并铺满（centerCrop），
     * 再乘用户 zoom，最后按 focusX/focusY 在可移动余量里平移。
     */
    fun videoMatrix(
        viewW: Int, viewH: Int, videoW: Int, videoH: Int,
        zoom: Float, focusX: Float, focusY: Float
    ): android.graphics.Matrix {
        val m = android.graphics.Matrix()
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return m
        val fit = VideoMatrixMath.fit(
            viewW.toFloat(), viewH.toFloat(), videoW.toFloat(), videoH.toFloat(),
            zoom, focusX, focusY
        )
        // 先以视图中心缩放，再把焦点对齐到选中的位置
        m.setScale(fit.sx, fit.sy, viewW / 2f, viewH / 2f)
        m.postTranslate(fit.tx, fit.ty)
        return m
    }

    /**
     * ImageView(bitmap/GIF/AnimatedImageDrawable) 专用 centerCrop 取景矩阵。
     * ImageView.imageMatrix 作用在源图像素坐标上，不能直接套 TextureView 的归一化矩阵
     * （否则 scale=1 会按原图像素画，只露出左上角）。语义与 VideoCropActivity 预览完全一致：
     * base=max(vw/sw, vh/sh); s=base*zoom; translate=(-extraX*focusX, -extraY*focusY)。
     */
    fun imageViewCropMatrix(
        viewW: Int, viewH: Int, srcW: Int, srcH: Int,
        zoom: Float, focusX: Float, focusY: Float
    ): android.graphics.Matrix {
        val m = android.graphics.Matrix()
        if (viewW <= 0 || viewH <= 0 || srcW <= 0 || srcH <= 0) return m
        val base = maxOf(viewW.toFloat() / srcW, viewH.toFloat() / srcH)
        val s = base * zoom.coerceIn(1f, 3.5f)
        val sw = srcW * s
        val sh = srcH * s
        val dx = (sw - viewW).coerceAtLeast(0f)
        val dy = (sh - viewH).coerceAtLeast(0f)
        m.setScale(s, s)
        m.postTranslate(-dx * focusX.coerceIn(0f, 1f), -dy * focusY.coerceIn(0f, 1f))
        return m
    }

    /** 已归一化 rot0 视频的 centerCrop + 显式 0/90/180/270 旋转矩阵（页内视频）。 */
    fun videoMatrixRotated(
        viewW: Int, viewH: Int, rawW: Int, rawH: Int,
        rotationDeg: Int, zoom: Float = 1f, focusX: Float = 0.5f, focusY: Float = 0.5f
    ): android.graphics.Matrix {
        val f = VideoMatrixMath.fitRotated(
            viewW.toFloat(), viewH.toFloat(), rawW.toFloat(), rawH.toFloat(),
            rotationDeg, zoom, focusX, focusY
        )
        return android.graphics.Matrix().apply {
            setValues(floatArrayOf(f.m00, f.m01, f.tx, f.m10, f.m11, f.ty, 0f, 0f, 1f))
        }
    }

    /** 全屏播放用：已归一化 rot0 视频的 contain（完整显示）+ 显式旋转矩阵。 */
    fun videoMatrixRotatedContain(
        viewW: Int, viewH: Int, rawW: Int, rawH: Int,
        rotationDeg: Int, zoom: Float = 1f, focusX: Float = 0.5f, focusY: Float = 0.5f
    ): android.graphics.Matrix {
        val f = VideoMatrixMath.fitRotatedContain(
            viewW.toFloat(), viewH.toFloat(), rawW.toFloat(), rawH.toFloat(),
            rotationDeg, zoom, focusX, focusY
        )
        return android.graphics.Matrix().apply {
            setValues(floatArrayOf(f.m00, f.m01, f.tx, f.m10, f.m11, f.ty, 0f, 0f, 1f))
        }
    }

    /** 横屏壁纸展示更多原画面：contain（整段完整显示，不裁切）。 */
    fun videoContainMatrix(viewW: Int, viewH: Int, videoW: Int, videoH: Int): android.graphics.Matrix {
        val m = android.graphics.Matrix()
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return m
        val fit = VideoMatrixMath.contain(
            viewW.toFloat(), viewH.toFloat(), videoW.toFloat(), videoH.toFloat()
        )
        m.setScale(fit.sx, fit.sy, viewW / 2f, viewH / 2f)
        m.postTranslate(fit.tx, fit.ty)
        return m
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
