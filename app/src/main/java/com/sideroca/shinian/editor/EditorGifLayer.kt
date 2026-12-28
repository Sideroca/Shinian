package com.sideroca.shinian.editor

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import com.sideroca.shinian.DynamicWall
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaShape
import java.io.File

/** 笔记内 GIF / 动态图实时覆盖层：与文字/视频同一坐标链，用 AnimatedImageDrawable 播放。 */
class EditorGifLayer(
    private val host: FrameLayout,
    private val editor: ShinianEditorView
) {
    private inner class Holder(
        val blockId: BlockId,
        val path: String,
        val container: FrameLayout,
        val view: ImageView,
        val drawable: Drawable?
    ) {
        private var appliedShape: MediaShape? = null
        private var appliedRadius = -1f
        fun apply(spec: MediaOverlaySpec) {
            val pl = spec.placement
            val oldLp = container.layoutParams as? FrameLayout.LayoutParams
            val w = spec.rect.width().toInt().coerceAtLeast(1)
            val h = spec.rect.height().toInt().coerceAtLeast(1)
            val lm = spec.rect.left.toInt(); val tm = spec.rect.top.toInt()
            if (oldLp == null || oldLp.width != w || oldLp.height != h || oldLp.leftMargin != lm || oldLp.topMargin != tm) {
                container.layoutParams = FrameLayout.LayoutParams(w, h).apply {
                    leftMargin = lm; topMargin = tm; gravity = Gravity.TOP or Gravity.START
                }
            }
            if (container.rotation != pl.rotationDeg) container.rotation = pl.rotationDeg
            if (appliedShape != pl.shape || appliedRadius != pl.cornerRadius) {
                appliedShape = pl.shape; appliedRadius = pl.cornerRadius
                val gd = GradientDrawable()
                when (pl.shape) {
                    MediaShape.CIRCLE -> gd.shape = GradientDrawable.OVAL
                    MediaShape.ROUND -> { gd.shape = GradientDrawable.RECTANGLE; gd.cornerRadius = pl.cornerRadius.coerceAtLeast(0f) }
                    MediaShape.RECT -> gd.shape = GradientDrawable.RECTANGLE
                }
                container.background = null
                val shape = pl.shape
                val radius = pl.cornerRadius.coerceAtLeast(0f)
                container.clipToOutline = shape != MediaShape.RECT
                container.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        when (shape) {
                            MediaShape.CIRCLE -> outline.setOval(0, 0, view.width, view.height)
                            MediaShape.ROUND -> outline.setRoundRect(0, 0, view.width, view.height, radius)
                            MediaShape.RECT -> outline.setRect(0, 0, view.width, view.height)
                        }
                    }
                }
            }
        }
        fun start() { (drawable as? AnimatedImageDrawable)?.let { try { if (!it.isRunning) it.start() } catch (_: Throwable) {} } }
        fun stop() { (drawable as? AnimatedImageDrawable)?.let { try { it.stop() } catch (_: Throwable) {} } }
        fun release() {
            stop()
            try { host.removeView(container) } catch (_: Throwable) {}
        }
    }

    private val holders = LinkedHashMap<BlockId, Holder>()
    private var resumed = true

    fun sync() {
        if (host.isInLayout) { host.post { sync() }; return }
        val specs = editor.mediaOverlaySpecs().filter { it.block.kind == MediaKind.GIF && File(it.block.source).exists() }
        val wanted = specs.associateBy { it.blockId }
        for (id in holders.keys.toList()) {
            val h = holders[id] ?: continue
            val spec = wanted[id]
            if (spec == null || spec.block.source != h.path) {
                h.release(); holders.remove(id)
            }
        }
        for (spec in specs) {
            val existing = holders[spec.blockId]
            if (existing != null) { existing.apply(spec); continue }
            val container = FrameLayout(host.context).apply { isClickable = false; isFocusable = false }
            val iv = ImageView(host.context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                isClickable = false; isFocusable = false
            }
            val dr = try { DynamicWall.decodeDrawable(File(spec.block.source)) } catch (_: Throwable) { null }
            if (dr != null) iv.setImageDrawable(dr)
            container.addView(iv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val holder = Holder(spec.blockId, spec.block.source, container, iv, dr)
            holders[spec.blockId] = holder
            host.addView(container, FrameLayout.LayoutParams(1, 1).apply { gravity = Gravity.TOP or Gravity.START })
            holder.apply(spec)
            if (resumed) holder.start() else holder.stop()
        }
    }

    fun onPause() { resumed = false; holders.values.forEach { it.stop() } }
    fun onResume() { resumed = true; holders.values.forEach { it.start() }; sync() }
    fun release() { holders.values.toList().forEach { it.release() }; holders.clear() }
}
