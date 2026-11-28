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
            val style = Settings.cursorStyle()
            val note = et as? NoteEditText
            if (style == "default" || style == "line") {
                // 系统细线光标：位置由系统 Editor 保证，永远不会“飘”。
                val ink = 0xFF23201A.toInt()
                val line = object : android.graphics.drawable.ColorDrawable(ink) {
                    override fun getIntrinsicWidth(): Int = (1.7f * c.resources.displayMetrics.density).toInt()
                    override fun getIntrinsicHeight(): Int = 1
                }
                et.setTextCursorDrawable(line)
                note?.let {
                    it.drawCaretHere = false
                    it.caretDrawable = null
                }
            } else {
                // 自定义图案：系统光标缩成 0 宽（不是 1px 透明 —— 某些 ROM 会给
                // cursor drawable 强制染色，1px 会变成第二条可见光标）。
                // 真正的位置由 NoteEditText.drawCaret 按 Layout 精确绘制。
                val invisible = object : android.graphics.drawable.ColorDrawable(0x00000000) {
                    override fun getIntrinsicWidth(): Int = 0
                    override fun getIntrinsicHeight(): Int = 0
                }
                invisible.setBounds(0, 0, 0, 0)
                et.setTextCursorDrawable(invisible)
                if (note != null) {
                    note.drawCaretHere = true
                    note.caretDrawable = previewDrawable(c)
                    // 火把的杆在图案中心；导入图按系统惯例左边缘对齐
                    note.caretHotspot = if (style == "torch") 0.5f else 0f
                }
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
