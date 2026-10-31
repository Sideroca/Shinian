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
            // 系统光标会按 drawable 的**固有宽度**画在插入点右侧，宽图（火把 10dp）
            // 会盖住后面的字，看起来像“光标跑到文字中间”。改成透明 1px，
            // 真正的位置由 NoteEditText 自己按 Layout 精确绘制。
            val invisible = object : android.graphics.drawable.ColorDrawable(0x00000000) {
                override fun getIntrinsicWidth(): Int = 1
                override fun getIntrinsicHeight(): Int = 1
            }
            invisible.setBounds(0, 0, 1, 1)
            et.setTextCursorDrawable(invisible)
            if (et is NoteEditText) {
                et.drawCaretHere = true
                et.caretDrawable = previewDrawable(c)
            }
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
