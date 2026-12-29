package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.sideroca.shinian.Settings
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiWallpaperSpec
import java.io.File
import java.io.FileOutputStream

/** 把主题包里的壁纸按 fit/crop 预处理后应用到拾念的 Settings 壁纸系统（用户导入时勾选后才调用）。 */
object UiThemeWallpapers {
    fun apply(ctx: Context, pack: UiPack): List<String> {
        val applied = ArrayList<String>()
        for ((rawKey, spec) in pack.wallpapers) {
            if (spec.path.isBlank()) continue
            val src = File(spec.path).let { if (it.isAbsolute) it else File(ctx.filesDir, spec.path) }
            if (!src.exists() || src.length() <= 0L) continue
            try {
                val key = rawKey.lowercase()
                val prepared = prepare(ctx, key, spec, src) ?: continue
                when (key) {
                    "home", "page" -> {
                        if (Settings.applyHomeWallpaperFileToAllPages(ctx, prepared)) applied.add("home")
                    }
                    "settings", "settings_page", "look" -> {
                        prepared.copyTo(Settings.settingsWallFile(ctx), overwrite = true)
                        Settings.setSettingsWallMode("custom")
                        applied.add("settings")
                    }
                    "panel", "note_panel" -> {
                        prepared.copyTo(Settings.panelWallpaperFile(ctx), overwrite = true)
                        applied.add("panel")
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return applied
    }

    private fun targetSize(ctx: Context, key: String): Pair<Int, Int> {
        val dm = ctx.resources.displayMetrics
        val w = dm.widthPixels.coerceAtLeast(1)
        val h = dm.heightPixels.coerceAtLeast(1)
        return if (key.contains("panel")) {
            w to (h * 0.36f).toInt().coerceAtLeast(1)
        } else {
            w to h
        }
    }

    private fun prepare(ctx: Context, key: String, spec: UiWallpaperSpec, src: File): File? {
        val (tw, th) = targetSize(ctx, key)
        // 先读尺寸，按需采样，避免大图占太多内存
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (bounds.outWidth / inSampleSize > 2048 || bounds.outHeight / inSampleSize > 2048) inSampleSize *= 2
        }
        val bmp = BitmapFactory.decodeFile(src.absolutePath, opts) ?: return null
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val bw = bmp.width.coerceAtLeast(1)
        val bh = bmp.height.coerceAtLeast(1)
        val dst = RectF(0f, 0f, tw.toFloat(), th.toFloat())
        val fit = spec.fit.uppercase()
        val crop = spec.crop
        try {
            when {
                crop != null && crop.size == 4 -> {
                    val sr = Rect(
                        (crop[0] * bw).toInt().coerceIn(0, bw - 1),
                        (crop[1] * bh).toInt().coerceIn(0, bh - 1),
                        (crop[2] * bw).toInt().coerceIn(1, bw),
                        (crop[3] * bh).toInt().coerceIn(1, bh)
                    )
                    if (sr.width() > 0 && sr.height() > 0) canvas.drawBitmap(bmp, sr, dst, paint)
                }
                fit == "STRETCH" -> canvas.drawBitmap(bmp, null, dst, paint)
                fit == "TILE" -> {
                    var y = 0
                    while (y < th) {
                        var x = 0
                        while (x < tw) {
                            canvas.drawBitmap(bmp, x.toFloat(), y.toFloat(), paint)
                            x += bw
                        }
                        y += bh
                    }
                }
                fit == "CONTAIN" -> {
                    canvas.drawColor(Color.BLACK)
                    val k = minOf(tw.toFloat() / bw, th.toFloat() / bh)
                    val dw = bw * k
                    val dh = bh * k
                    val l = (tw - dw) / 2f
                    val t = (th - dh) / 2f
                    canvas.drawBitmap(bmp, null, RectF(l, t, l + dw, t + dh), paint)
                }
                else -> { // COVER
                    val ta = tw.toFloat() / th
                    val sa = bw.toFloat() / bh
                    var cw = bw.toFloat(); var ch = bh.toFloat()
                    if (sa > ta) cw = bh * ta else ch = bw / ta
                    val left = (bw - cw) * spec.focalX.coerceIn(0f, 1f)
                    val top = (bh - ch) * spec.focalY.coerceIn(0f, 1f)
                    val sr = Rect(
                        left.toInt().coerceIn(0, bw - 1),
                        top.toInt().coerceIn(0, bh - 1),
                        (left + cw).toInt().coerceIn(1, bw),
                        (top + ch).toInt().coerceIn(1, bh)
                    )
                    if (sr.width() > 0 && sr.height() > 0) canvas.drawBitmap(bmp, sr, dst, paint)
                }
            }
            val outFile = File(ctx.filesDir, "ui_theme_wallpaper_${key.replace(Regex("[^A-Za-z0-9._-]"), "_")}.jpg")
            FileOutputStream(outFile).use { fos -> out.compress(Bitmap.CompressFormat.JPEG, 94, fos) }
            return outFile
        } finally {
            try { bmp.recycle() } catch (_: Throwable) {}
            try { out.recycle() } catch (_: Throwable) {}
        }
    }
}
