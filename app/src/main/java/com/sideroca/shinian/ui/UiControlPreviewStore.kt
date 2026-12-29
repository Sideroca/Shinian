package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import java.io.File
import java.io.FileOutputStream

/** 页面实时预览截图存储：filesDir/ui_previews/<page>.png。 */
object UiControlPreviewStore {
    private fun previewDir(ctx: Context): File = File(ctx.filesDir, "ui_previews").apply { mkdirs() }

    fun previewFile(ctx: Context, page: String): File = File(previewDir(ctx), "$page.png")

    fun capture(ctx: Context, page: String, root: View) {
        try {
            val w = root.width
            val h = root.height
            if (w <= 0 || h <= 0) return
            val scale = minOf(1f, 1280f / maxOf(w, h))
            val bw = (w * scale).toInt().coerceAtLeast(1)
            val bh = (h * scale).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.scale(bw.toFloat() / w, bh.toFloat() / h)
            root.draw(canvas)
            try {
                FileOutputStream(previewFile(ctx, page)).use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            } finally {
                bmp.recycle()
            }
        } catch (_: Throwable) {
        }
    }
}
