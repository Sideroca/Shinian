package com.sideroca.shinian.paper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.sideroca.shinian.DynamicWall
import com.sideroca.shinian.WallDrawable
import com.sideroca.shinian.core.paper.PaperLumaImage
import com.sideroca.shinian.core.paper.PaperReadability
import java.io.File
import kotlin.math.max

/** 自动纸底的背景来源（静态图/动态图首帧/预览 override；只在壁纸或主题变化时采样一次）。 */
sealed class AutoPaperSource {
    abstract val key: String

    data class ImageFile(val file: File, val kind: String) : AutoPaperSource() {
        override val key: String
            get() = "$kind|${file.absolutePath}|${file.length()}|${file.lastModified()}"
    }

    data class BitmapRef(val id: String, val bitmap: Bitmap) : AutoPaperSource() {
        override val key: String = id
    }

    data class DrawableRef(val id: String, val drawable: Drawable) : AutoPaperSource() {
        override val key: String = id
    }

    data class SolidColor(val color: Int) : AutoPaperSource() {
        override val key: String = "solid|$color"
    }
}

/** Android 侧采样适配：Bitmap/Drawable/文件/动态首帧 → 下采样亮度图（纯算法在 core/paper/PaperReadability）。 */
object AutoPaperSampler {
    fun sample(source: AutoPaperSource, maxSide: Int = 64): PaperLumaImage? = try {
        when (source) {
            is AutoPaperSource.ImageFile -> lumaFromFile(source.file, source.kind, maxSide)
            is AutoPaperSource.BitmapRef -> lumaFromBitmap(source.bitmap, maxSide)
            is AutoPaperSource.DrawableRef -> lumaFromDrawable(source.drawable, maxSide)
            is AutoPaperSource.SolidColor ->
                PaperReadability.lumaImageFromPixels(1, 1, intArrayOf(source.color))
        }
    } catch (_: Throwable) {
        null
    }

    fun lumaFromFile(file: File, kind: String, maxSide: Int = 64): PaperLumaImage? {
        if (!file.exists() || file.length() <= 0L) return null
        val target = maxSide.coerceAtLeast(1)
        if (kind == "video" || kind == "gif") {
            val bmp = try {
                DynamicWall.firstFrameScaled(file, kind, target * 2)
            } catch (_: Throwable) {
                null
            } ?: return null
            return try {
                lumaFromBitmap(bmp, target)
            } finally {
                try { bmp.recycle() } catch (_: Throwable) {}
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val longSide = max(bounds.outWidth, bounds.outHeight)
        if (longSide <= 0) return null
        var sample = 1
        while (sample < 64 && longSide / (sample * 2) >= target * 2) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            lumaFromBitmap(bmp, maxSide)
        } finally {
            try { bmp.recycle() } catch (_: Throwable) {}
        }
    }

    fun lumaFromBitmap(bmp: Bitmap, maxSide: Int = 64): PaperLumaImage? {
        if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) return null
        val target = maxSide.coerceAtLeast(1)
        val longSide = max(bmp.width, bmp.height)
        val scale = if (longSide > target) target.toFloat() / longSide else 1f
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        val scaled = if (w == bmp.width && h == bmp.height) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
        return try {
            val px = IntArray(w * h)
            scaled.getPixels(px, 0, w, 0, 0, w, h)
            PaperReadability.lumaImageFromPixels(w, h, px)
        } finally {
            if (scaled !== bmp) {
                try { scaled.recycle() } catch (_: Throwable) {}
            }
        }
    }

    fun lumaFromDrawable(drawable: Drawable, maxSide: Int = 64): PaperLumaImage? {
        val target = maxSide.coerceAtLeast(1)
        if (drawable is WallDrawable) return lumaFromBitmap(drawable.bmp, target)
        if (drawable is BitmapDrawable) return drawable.bitmap?.let { lumaFromBitmap(it, target) }
        val d = try { drawable.constantState?.newDrawable() ?: drawable } catch (_: Throwable) { drawable }
        val iw = d.intrinsicWidth.takeIf { it > 0 } ?: target
        val ih = d.intrinsicHeight.takeIf { it > 0 } ?: target
        val aspect = iw.toFloat() / ih.coerceAtLeast(1)
        val w = if (aspect >= 1f) target else (target * aspect).toInt().coerceIn(1, target)
        val h = if (aspect >= 1f) (target / aspect).toInt().coerceIn(1, target) else target
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return try {
            val c = Canvas(bmp)
            d.setBounds(0, 0, w, h)
            d.draw(c)
            lumaFromBitmap(bmp, target)
        } finally {
            try { bmp.recycle() } catch (_: Throwable) {}
        }
    }
}
