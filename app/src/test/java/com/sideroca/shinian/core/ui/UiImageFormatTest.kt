package com.sideroca.shinian.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UiImageFormatTest {

    private fun withTemp(name: String, bytes: ByteArray, block: (File) -> Unit) {
        val f = File.createTempFile("shinian_fmt_", "_$name")
        try {
            f.writeBytes(bytes)
            block(f)
        } finally {
            f.delete()
        }
    }

    @Test
    fun gifAndApngAndAnimatedWebpAreAnimated() {
        withTemp("a.gif", "GIF89a".toByteArray() + ByteArray(16)) { assertTrue(UiImageFormat.isAnimated(it)) }

        val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        withTemp("a.png", pngSig + "acTL....IDAT".toByteArray()) { assertTrue(UiImageFormat.isAnimated(it)) }

        val webpAnim = "RIFF".toByteArray() + ByteArray(4) + "WEBPVP8X".toByteArray() + ByteArray(8) + "ANIM".toByteArray() + ByteArray(8)
        withTemp("a.webp", webpAnim) { assertTrue(UiImageFormat.isAnimated(it)) }
    }

    @Test
    fun staticPngAndWebpAreNotAnimated() {
        val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        withTemp("s.png", pngSig + "IDAT".toByteArray()) { assertFalse(UiImageFormat.isAnimated(it)) }

        val webpStatic = "RIFF".toByteArray() + ByteArray(4) + "WEBPVP8 ".toByteArray() + ByteArray(16)
        withTemp("s.webp", webpStatic) { assertFalse(UiImageFormat.isAnimated(it)) }
    }
}
