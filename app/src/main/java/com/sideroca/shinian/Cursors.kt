package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import java.io.File
import java.io.FileOutputStream

/** 编辑器光标样式：系统默认 / 火把（内置）/ 自定义（导入图片） */
object Cursors {

    fun customFile(c: Context): File = File(c.filesDir, "cursor_custom.png")

    fun previewDrawable(c: Context): Drawable? = when (Settings.cursorStyle()) {
        "custom" -> {
            val f = customFile(c)
            if (f.exists()) {
                BitmapFactory.decodeFile(f.absolutePath)?.let { BitmapDrawable(c.resources, it) }
            } else null
        }
        "torch" -> AppCompatResources.getDrawable(c, R.drawable.cursor_torch)
        else -> null
    }

    fun apply(c: Context, et: TextView) {
        if (Build.VERSION.SDK_INT < 29) return
        try {
            et.setTextCursorDrawable(previewDrawable(c))
        } catch (e: Exception) {
        }
    }

    /** 导入图片并保存为自定义光标（等比缩到高 ≤132、宽 ≤72 px） */
    fun saveImported(c: Context, uri: Uri): Boolean {
        return try {
            val src = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return false
            if (src.width <= 0 || src.height <= 0) return false
            val k = minOf(132f / src.height, 72f / src.width, 1f)
            val out = if (k < 1f) {
                Bitmap.createScaledBitmap(
                    src,
                    (src.width * k).toInt().coerceAtLeast(1),
                    (src.height * k).toInt().coerceAtLeast(1),
                    true
                )
            } else src
            FileOutputStream(customFile(c)).use { fos ->
                out.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            Settings.setCursorStyle("custom")
            true
        } catch (e: Exception) {
            false
        }
    }
}
