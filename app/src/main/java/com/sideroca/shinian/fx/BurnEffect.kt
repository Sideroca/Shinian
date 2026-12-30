package com.sideroca.shinian.fx
import com.sideroca.shinian.*

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * 删除燃烧特效的自定义贴图管理（导入/缓存/宽泛格式）。
 *
 * 标准：任何能解码的常见图片（PNG/JPG/WebP/GIF/APNG/BMP/HEIF…）都可以导入，
 * 透明背景 + 正方形效果最好；GIF/动态图当前取第一帧，视频特效后续扩展。
 */
object BurnEffect {
    private const val MAX_IMPORT_BYTES = 32L * 1024 * 1024
    private const val MAX_SIDE = 768

    private var cachePath = ""
    private var cacheMtime = 0L
    private var cacheBmp: Bitmap? = null

    fun customFile(c: Context): File? {
        return try {
            c.filesDir.listFiles()?.firstOrNull {
                it.name.startsWith("burn_effect_custom.") && it.length() > 100
            }
        } catch (_: Throwable) { null }
    }

    private fun sniffExt(f: File): String {
        return try {
            val h = ByteArray(16)
            java.io.FileInputStream(f).use { ins -> if (ins.read(h) < 12) return "img" }
            val b0 = h[0].toInt() and 0xFF
            val b1 = h[1].toInt() and 0xFF
            when {
                b0 == 0x89 && h[1].toInt() == 0x50 && h[2].toInt() == 0x4E && h[3].toInt() == 0x47 -> "png"
                b0 == 0xFF && b1 == 0xD8 -> "jpg"
                String(h, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                    String(h, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
                String(h, 0, 4, Charsets.US_ASCII) == "GIF8" -> "gif"
                String(h, 0, 2, Charsets.US_ASCII) == "BM" -> "bmp"
                String(h, 4, 8, Charsets.US_ASCII).startsWith("ftyp") -> "heif"
                else -> "img"
            }
        } catch (_: Throwable) { "img" }
    }

    private fun decodeScaled(path: String): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    val src = android.graphics.ImageDecoder.createSource(File(path))
                    val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                        val sw = info.size.width.coerceAtLeast(1)
                        val sh = info.size.height.coerceAtLeast(1)
                        val scale = (MAX_SIDE.toFloat() / maxOf(sw, sh)).coerceAtMost(1f)
                        decoder.setTargetSize((sw * scale).toInt().coerceAtLeast(1), (sh * scale).toInt().coerceAtLeast(1))
                        decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    if (bmp != null && bmp.width > 0 && bmp.height > 0) return bmp
                } catch (_: Throwable) {}
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
            var sample = 1
            while (opts.outWidth / sample > MAX_SIDE * 2 || opts.outHeight / sample > MAX_SIDE * 2) sample *= 2
            val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, o2)?.let { b ->
                val maxSide = maxOf(b.width, b.height)
                if (maxSide > MAX_SIDE) {
                    val sc = MAX_SIDE.toFloat() / maxSide
                    val out = Bitmap.createScaledBitmap(b, (b.width * sc).toInt().coerceAtLeast(1), (b.height * sc).toInt().coerceAtLeast(1), true)
                    if (out !== b) b.recycle()
                    out
                } else b
            }
        } catch (_: Throwable) { null }
    }

    /** 导入并保存为自定义燃烧贴图；格式宽泛，解码失败才拒绝。 */
    fun saveImported(c: Context, uri: Uri): Boolean {
        val tmp = File(c.cacheDir, "burn_effect_import.tmp")
        return try {
            var total = 0L
            c.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tmp).use { outs ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_IMPORT_BYTES) throw IllegalStateException("too large")
                        outs.write(buf, 0, n)
                    }
                }
            } ?: return false
            if (tmp.length() < 100) { tmp.delete(); return false }
            // 用实际解码验证，宽泛接受所有系统能解的图片/动图首帧
            val bmp = decodeScaled(tmp.absolutePath)
            if (bmp == null) { tmp.delete(); return false }
            try { bmp.recycle() } catch (_: Throwable) {}
            val ext = sniffExt(tmp)
            c.filesDir.listFiles()?.forEach { f -> if (f.name.startsWith("burn_effect_custom.")) f.delete() }
            val out = File(c.filesDir, "burn_effect_custom.$ext")
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
            cachePath = ""; cacheMtime = 0L
            Settings.setBurnEffectStyle("custom")
            true
        } catch (_: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            false
        }
    }

    fun loadBitmap(c: Context): Bitmap? {
        val f = customFile(c) ?: run {
            cacheBmp = null; cachePath = ""; cacheMtime = 0L
            return null
        }
        val m = f.lastModified()
        if (cachePath == f.absolutePath && cacheMtime == m && cacheBmp?.isRecycled == false) return cacheBmp
        try { cacheBmp?.recycle() } catch (_: Throwable) {}
        cacheBmp = decodeScaled(f.absolutePath)
        cachePath = f.absolutePath
        cacheMtime = m
        return cacheBmp
    }
}
