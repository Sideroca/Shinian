package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.View
import com.sideroca.shinian.core.ui.UiShapeStyle
import com.sideroca.shinian.core.ui.UiSpriteSheetSpec

/** PageSpec 媒体/外形后端适配：视频、SpriteSheet、shapeStyle 绑定；纯数据来自 core。 */
object UiPageSpecMediaBinder {

    fun applySpriteSheetBackground(ctx: Context, view: View, spec: UiSpriteSheetSpec?) {
        if (spec == null || spec.image.isBlank()) return
        try {
            val f = java.io.File(spec.image).let { if (it.isAbsolute) it else java.io.File(ctx.filesDir, spec.image) }
            if (!f.exists() || f.length() <= 0L) return
            val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath) ?: return
            view.background = UiSpriteSheetDrawable(bmp, spec)
        } catch (_: Throwable) {}
    }

    fun attachVideo(ctx: Context, texture: TextureView, rawPath: String, loop: Boolean, muted: Boolean) {
        val file = java.io.File(rawPath).let { if (it.isAbsolute) it else java.io.File(ctx.filesDir, rawPath) }
        if (!file.exists() || file.length() <= 0L) return
        var player: MediaPlayer? = null
        var surface: Surface? = null
        fun release() {
            try { player?.stop() } catch (_: Throwable) {}
            try { player?.release() } catch (_: Throwable) {}
            player = null
            try { surface?.release() } catch (_: Throwable) {}
            surface = null
        }
        fun start(st: SurfaceTexture) {
            release()
            try {
                val s = Surface(st)
                surface = s
                val mp = MediaPlayer()
                player = mp
                mp.setDataSource(file.absolutePath)
                mp.isLooping = loop
                if (muted) mp.setVolume(0f, 0f)
                mp.setSurface(s)
                mp.setOnPreparedListener { p -> try { p.start() } catch (_: Throwable) {} }
                mp.setOnErrorListener { _, _, _ -> true }
                mp.prepareAsync()
            } catch (_: Throwable) {
                release()
            }
        }
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { start(st) }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        texture.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { release() }
        })
    }

    fun applyShapeStyle(view: View, style: UiShapeStyle?) {
        UiShapeStyleApplier.apply(view, style)
    }

    fun gradientOrientation(deg: Float): GradientDrawable.Orientation {
        val a = ((deg % 360f) + 360f) % 360f
        return when {
            a < 22.5f || a >= 337.5f -> GradientDrawable.Orientation.TOP_BOTTOM
            a < 67.5f -> GradientDrawable.Orientation.TL_BR
            a < 112.5f -> GradientDrawable.Orientation.LEFT_RIGHT
            a < 157.5f -> GradientDrawable.Orientation.BL_TR
            a < 202.5f -> GradientDrawable.Orientation.BOTTOM_TOP
            a < 247.5f -> GradientDrawable.Orientation.BR_TL
            a < 292.5f -> GradientDrawable.Orientation.RIGHT_LEFT
            else -> GradientDrawable.Orientation.TR_BL
        }
    }
}
