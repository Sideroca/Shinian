package com.sideroca.shinian.editor

import android.app.Activity
import android.app.Dialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.VideoView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sideroca.shinian.DynamicWall
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import java.io.File

/** 全屏媒体查看：纯黑背景、单击关闭、双击 2.5×/复位、双指缩放 1–8×、单指平移、视频循环。 */
object MediaFullscreenDialog {

    fun show(activity: Activity, media: MediaBlock, onDismiss: () -> Unit = {}) {
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(activity).apply { setBackgroundColor(Color.BLACK) }
        val content = FrameLayout(activity).apply { clipChildren = false }
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        var video: VideoView? = null
        var gifDrawable: Drawable? = null

        if (media.kind == MediaKind.VIDEO) {
            val vv = VideoView(activity)
            video = vv
            // 不要先设 INVISIBLE：SurfaceView 不可见时不创建 Surface，MediaPlayer 可能永远不 prepared/黑屏。
            vv.visibility = android.view.View.VISIBLE
            vv.setBackgroundColor(Color.BLACK)
            content.addView(vv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                gravity = android.view.Gravity.CENTER
            })
            vv.setOnPreparedListener { mp: MediaPlayer ->
                mp.isLooping = true
                mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT)
                // 文件已是 rot0 归一化视频：按显式 rotation 旋转整个 View，并按旋转后的显示尺寸居中适配屏幕。
                try {
                    val rw = mp.videoWidth
                    val rh = mp.videoHeight
                    if (rw > 0 && rh > 0) {
                        val rot = VideoMediaNormalizer.totalRotation(media)
                        val swap = rot == 90 || rot == 270
                        val dispW = if (swap) rh else rw
                        val dispH = if (swap) rw else rh
                        val dm = activity.resources.displayMetrics
                        val scale = minOf(dm.widthPixels.toFloat() / dispW, dm.heightPixels.toFloat() / dispH)
                        val nw = (rw * scale).toInt().coerceAtLeast(1)
                        val nh = (rh * scale).toInt().coerceAtLeast(1)
                        vv.layoutParams = FrameLayout.LayoutParams(nw, nh, android.view.Gravity.CENTER)
                        vv.rotation = rot.toFloat()
                        vv.requestLayout()
                    }
                } catch (_: Throwable) {}
                vv.post {
                    vv.visibility = android.view.View.VISIBLE
                    try { vv.start() } catch (_: Throwable) {}
                }
            }
            vv.setOnErrorListener { _, what, extra ->
                try {
                    android.widget.Toast.makeText(activity, "视频播放失败（$what/$extra）", android.widget.Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
                dialog.dismiss()
                true
            }
        } else {
            val iv = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(Color.BLACK)
            }
            try {
                if (media.kind == MediaKind.GIF) {
                    val dr = DynamicWall.decodeDrawable(File(media.source))
                    if (dr != null) {
                        gifDrawable = dr
                        iv.setImageDrawable(dr)
                        if (dr is AnimatedImageDrawable) {
                            dr.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                            dr.start()
                        }
                    }
                } else {
                    val bmp = BitmapFactory.decodeFile(media.source)
                    if (bmp != null) iv.setImageBitmap(bmp)
                }
            } catch (_: Throwable) {
            }
            content.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                gravity = android.view.Gravity.CENTER
            })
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
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            decorView.setBackgroundColor(Color.BLACK)
            decorView.setPadding(0, 0, 0, 0)
            addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            statusBarColor = Color.BLACK
            navigationBarColor = Color.BLACK
            WindowCompat.setDecorFitsSystemWindows(this, false)
            try {
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    attributes = attributes.apply {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            } catch (_: Throwable) {}
            try {
                if (android.os.Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
            } catch (_: Throwable) {}
        }
        val activityWindow = activity.window
        val prevStatusColor = try { activityWindow?.statusBarColor } catch (_: Throwable) { null }
        val prevNavColor = try { activityWindow?.navigationBarColor } catch (_: Throwable) { null }
        dialog.setOnShowListener {
            try {
                val w = dialog.window
                if (w != null) {
                    w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    w.setGravity(Gravity.FILL)
                    w.decorView.setPadding(0, 0, 0, 0)
                    WindowCompat.setDecorFitsSystemWindows(w, false)
                    try { activityWindow?.statusBarColor = Color.BLACK } catch (_: Throwable) {}
                    try { activityWindow?.navigationBarColor = Color.BLACK } catch (_: Throwable) {}
                    fun hideBars() {
                        try {
                            val ctrl = WindowInsetsControllerCompat(w, w.decorView)
                            ctrl.hide(WindowInsetsCompat.Type.systemBars())
                            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        } catch (_: Throwable) {}
                        try {
                            val ac = activityWindow
                            if (ac != null) {
                                val ctrl2 = WindowInsetsControllerCompat(ac, ac.decorView)
                                ctrl2.hide(WindowInsetsCompat.Type.systemBars())
                                ctrl2.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            }
                        } catch (_: Throwable) {}
                        try {
                            @Suppress("DEPRECATION")
                            w.decorView.systemUiVisibility = (
                                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                                    android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                                    android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                )
                        } catch (_: Throwable) {}
                    }
                    hideBars()
                    w.decorView.post { hideBars() }
                    w.decorView.postDelayed({ hideBars() }, 180L)
                    w.decorView.postDelayed({ hideBars() }, 600L)
                    try {
                        w.decorView.setOnSystemUiVisibilityChangeListener { vis ->
                            if ((vis and android.view.View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
                                w.decorView.post { hideBars() }
                            }
                        }
                    } catch (_: Throwable) {}
                }
            } catch (_: Throwable) {}
        }
        dialog.setOnDismissListener {
            try { video?.stopPlayback() } catch (_: Throwable) {}
            try { (gifDrawable as? AnimatedImageDrawable)?.stop() } catch (_: Throwable) {}
            try {
                val ac = activityWindow
                if (ac != null) {
                    val ctrl2 = WindowInsetsControllerCompat(ac, ac.decorView)
                    ctrl2.show(WindowInsetsCompat.Type.systemBars())
                    prevStatusColor?.let { ac.statusBarColor = it }
                    prevNavColor?.let { ac.navigationBarColor = it }
                }
            } catch (_: Throwable) {}
            onDismiss()
        }
        dialog.show()
        if (media.kind == MediaKind.VIDEO) {
            val vv = video
            vv?.post {
                try {
                    vv.setVideoPath(media.source)
                } catch (_: Throwable) {
                    dialog.dismiss()
                }
            }
        }
    }

    private fun ViewGroup.children(): List<android.view.View> = (0 until childCount).map { getChildAt(it) }
}
