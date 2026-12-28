package com.sideroca.shinian.editor

import android.app.Activity
import android.app.Dialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaPlayer
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.VideoView
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import kotlin.math.max

/** 全屏媒体查看：纯黑背景、单击关闭、双击 2.5×/复位、双指缩放 1–8×、单指平移、视频循环。 */
object MediaFullscreenDialog {

    fun show(activity: Activity, media: MediaBlock, onDismiss: () -> Unit = {}) {
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(activity).apply { setBackgroundColor(Color.BLACK) }
        val content = FrameLayout(activity)
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        var video: VideoView? = null

        if (media.kind == MediaKind.VIDEO) {
            val vv = VideoView(activity)
            video = vv
            content.addView(vv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            vv.setOnPreparedListener { mp: MediaPlayer ->
                mp.isLooping = true
                mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                vv.start()
            }
            vv.setOnErrorListener { _, _, _ ->
                dialog.dismiss()
                true
            }
            try { vv.setVideoPath(media.source) } catch (_: Throwable) { dialog.dismiss(); return }
        } else {
            val iv = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.BLACK)
            }
            try {
                val bmp = BitmapFactory.decodeFile(media.source)
                if (bmp != null) iv.setImageBitmap(bmp)
            } catch (_: Throwable) {
            }
            content.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        var zoom = 1f
        var tx = 0f
        var ty = 0f
        fun applyTransform() {
            content.scaleX = zoom
            content.scaleY = zoom
            content.translationX = tx
            content.translationY = ty
        }
        val maxZoom = 8f
        val scaleDetector = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1f, maxZoom)
                if (zoom <= 1.001f) { zoom = 1f; tx = 0f; ty = 0f }
                applyTransform()
                return true
            }
        })
        val gestureDetector = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                dialog.dismiss()
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (zoom > 1.1f) {
                    zoom = 1f; tx = 0f; ty = 0f
                } else {
                    zoom = 2.5f
                }
                applyTransform()
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (zoom > 1.01f) {
                    val maxTx = root.width * (zoom - 1f) / 2f
                    val maxTy = root.height * (zoom - 1f) / 2f
                    tx = (tx - distanceX).coerceIn(-maxTx, maxTx)
                    ty = (ty - distanceY).coerceIn(-maxTy, maxTy)
                    applyTransform()
                    return true
                }
                return false
            }
        })
        val touchListener = android.view.View.OnTouchListener { _, e ->
            scaleDetector.onTouchEvent(e)
            if (!scaleDetector.isInProgress) gestureDetector.onTouchEvent(e)
            true
        }
        root.setOnTouchListener(touchListener)
        content.setOnTouchListener(touchListener)
        content.children().forEach { it.setOnTouchListener(touchListener) }

        dialog.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.setOnShowListener {
            try { dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) } catch (_: Throwable) {}
        }
        dialog.setOnDismissListener {
            try { video?.stopPlayback() } catch (_: Throwable) {}
            onDismiss()
        }
        dialog.show()
    }

    private fun ViewGroup.children(): List<android.view.View> = (0 until childCount).map { getChildAt(it) }
}
