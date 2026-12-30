package com.sideroca.shinian.core.ui

import java.io.File
import java.io.FileInputStream

/**
 * 图片格式的纯 JVM 判定（不依赖 Android），供任何渲染后端复用：
 * - 按文件头识别 gif / webp / apng / png，不依赖扩展名（旧版把 GIF 存成 .img/.png 也能认出）；
 * - 选图保存时的扩展名选择（MIME / 原文件名 -> 扩展名）。
 */
object UiImageFormat {
    private val KNOWN_EXTS = setOf("gif", "webp", "png", "apng", "jpg", "jpeg")

    /** 按文件头判断真实类型；返回 "gif"/"webp"/"apng"/"png"，认不出返回 null。 */
    fun sniff(file: File): String? {
        if (!file.exists() || file.length() <= 0L) return null
        val buf = ByteArray(64 * 1024)
        val n = try {
            FileInputStream(file).use { it.read(buf) }
        } catch (_: Throwable) {
            return null
        }
        if (n < 6) return null
        val head6 = String(buf, 0, 6, Charsets.ISO_8859_1)
        if (head6.startsWith("GIF87a") || head6.startsWith("GIF89a")) return "gif"
        if (n >= 12 && String(buf, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
            String(buf, 8, 4, Charsets.ISO_8859_1) == "WEBP"
        ) return "webp"
        val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (n >= 8 && (0 until 8).all { buf[it] == pngSig[it] }) {
            // PNG 里的 acTL 块表示 APNG；只在 IDAT 之前找，避免误判压缩数据。
            val acTL = indexOfAscii(buf, n, "acTL")
            val idat = indexOfAscii(buf, n, "IDAT")
            if (acTL >= 0 && (idat < 0 || acTL < idat)) return "apng"
            // 旧 APNG 也可能没有可识别块，但扩展名是 .apng 时仍按 APNG 尝试。
            if (file.extension.equals("apng", ignoreCase = true)) return "apng"
            return "png"
        }
        return null
    }

    fun isAnimatedKind(kind: String?): Boolean =
        kind == "gif" || kind == "webp" || kind == "apng"

    /**
     * 这个文件是否真的是动态图：GIF / APNG 直接算；WebP 要看是否存在 ANIM 块
     * （静态 WebP 应继续当普通图片，不能误标成 MediaKind.GIF）。
     */
    fun isAnimated(file: File): Boolean {
        val kind = sniff(file) ?: return false
        if (kind == "gif" || kind == "apng") return true
        if (kind != "webp") return false
        val buf = ByteArray(64 * 1024)
        val n = try {
            FileInputStream(file).use { it.read(buf) }
        } catch (_: Throwable) {
            return false
        }
        return n >= 4 && indexOfAscii(buf, n, "ANIM") >= 0
    }

    /** 由 MIME / 原文件名推断保存扩展名；认不出返回 png。 */
    fun preferredExtension(mime: String?, fileName: String?): String {
        when (mime?.lowercase()) {
            "image/gif" -> return "gif"
            "image/webp" -> return "webp"
            "image/apng" -> return "apng"
            "image/png" -> return "png"
            "image/jpeg", "image/jpg" -> return "jpg"
        }
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        if (ext in KNOWN_EXTS) return if (ext == "jpeg") "jpg" else ext
        return "png"
    }

    private fun indexOfAscii(buf: ByteArray, len: Int, needle: String): Int {
        val b = needle.toByteArray(Charsets.ISO_8859_1)
        val end = len - b.size
        var i = 0
        while (i <= end) {
            var ok = true
            for (j in b.indices) {
                if (buf[i + j] != b[j]) {
                    ok = false
                    break
                }
            }
            if (ok) return i
            i++
        }
        return -1
    }
}
