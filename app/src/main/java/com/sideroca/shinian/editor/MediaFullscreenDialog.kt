package com.sideroca.shinian.editor

import android.app.Activity
import android.app.Dialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaPlayer
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sideroca.shinian.DynamicWall
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import java.io.File

/** 全屏媒体查看：纯黑背景、单击关闭、双击 2.5×/复位、双指缩放 1–8×、单指平移、视频循环。 */
object MediaFullscreenDialog {

    fun show(
        activity: Activity,
        media: MediaBlock,
        placement: MediaPlacement? = null,
        onDismiss: () -> Unit = {}
    ) {
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(activity).apply { setBackgroundColor(Color.BLACK) }
        // 注意：TextureView 在 Android N+ 上 setBackgroundColor/setBackgroundDrawable 会直接抛
        // UnsupportedOperationException（"TextureView doesn't support displaying a background drawable"）。
        // 黑底统一放在父容器上，绝不给 TextureView 设 background。
        val content = FrameLayout(activity).apply {
            clipChildren = false
            setBackgroundColor(Color.BLACK)
        }
        root.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        var releaseVideo: (() -> Unit)? = null
        var gifDrawable: Drawable? = null

        // 传入 placement 时用与页内视频/GIF 相同的 MediaMaskedFrameLayout 按统一 footprint 裁切形状；
        // 容器尺寸按媒体真实显示比例居中（contain），未传 placement 时保持旧的全屏行为不变。
        val maskFrame: MediaMaskedFrameLayout? = placement?.let { pl ->
            MediaMaskedFrameLayout(activity).apply {
                setMaskPlacement(pl)
            }.also { m ->
                content.addView(m, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                ))
            }
        }
        val mediaParent: FrameLayout = maskFrame ?: content
        var mediaAspect: Float? = null
        fun updateMaskSize() {
            val m = maskFrame ?: return
            val aspect = mediaAspect ?: return
            val cw = content.width
            val ch = content.height
            if (cw <= 0 || ch <= 0 || aspect <= 0f) return
            var w = cw
            var h = (w / aspect).toInt().coerceAtLeast(1)
            if (h > ch) {
                h = ch
                w = (h * aspect).toInt().coerceAtLeast(1)
            }
            val lp = m.layoutParams as? FrameLayout.LayoutParams ?: return
            if (lp.width != w || lp.height != h) {
                lp.width = w
                lp.height = h
                lp.gravity = Gravity.CENTER
                m.layoutParams = lp
            }
        }
        content.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) updateMaskSize()
        }

        if (media.kind == MediaKind.VIDEO) {
            // 全屏也用 TextureView + MediaPlayer + 显式旋转矩阵（与页内视频层同一套数学）：
            // 不用 VideoView/SurfaceView.setRotation，避免旋转 SurfaceView 在部分 ROM 上变成黑屏只剩声音。
            val tv = TextureView(activity)
            mediaParent.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                gravity = Gravity.CENTER
            })
            val rot = VideoMediaNormalizer.totalRotation(media)
            var rawW = 0
            var rawH = 0
            fun updateVideoAspect() {
                if (rawW <= 0 || rawH <= 0) return
                val swapped = ((rot % 180) + 180) % 180 != 0
                val rw = if (swapped) rawH else rawW
                val rh = if (swapped) rawW else rawH
                mediaAspect = rw.toFloat() / rh.toFloat()
                updateMaskSize()
            }
            var player: MediaPlayer? = null
            var surface: Surface? = null
            fun applyMatrix() {
                val vw = tv.width
                val vh = tv.height
                if (vw <= 0 || vh <= 0 || rawW <= 0 || rawH <= 0) return
                try {
                    tv.setTransform(DynamicWall.videoMatrixRotatedContain(vw, vh, rawW, rawH, rot))
                } catch (_: Throwable) {}
            }
            fun releasePlayer() {
                try { player?.setSurface(null) } catch (_: Throwable) {}
                try { player?.stop() } catch (_: Throwable) {}
                try { player?.release() } catch (_: Throwable) {}
                player = null
                try { surface?.release() } catch (_: Throwable) {}
                surface = null
            }
            releaseVideo = { releasePlayer() }
            tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                    releasePlayer()
                    try {
                        val s = Surface(st)
                        surface = s
                        val mp = MediaPlayer()
                        player = mp
                        mp.isLooping = true
                        mp.setVolume(1f, 1f)
                        mp.setDataSource(media.source)
                        mp.setSurface(s)
                        mp.setOnVideoSizeChangedListener { _, w, h ->
                            if (w > 0 && h > 0) {
                                rawW = w
                                rawH = h
                            }
                            updateVideoAspect()
                            applyMatrix()
                        }
                        mp.setOnPreparedListener { p ->
                            if (rawW <= 0 || rawH <= 0) {
                                rawW = p.videoWidth
                                rawH = p.videoHeight
                            }
                            updateVideoAspect()
                            applyMatrix()
                            tv.post { try { p.start() } catch (_: Throwable) {} }
                        }
                        mp.setOnErrorListener { _, what, extra ->
                            try {
                                android.widget.Toast.makeText(activity, "视频播放失败（$what/$extra）", android.widget.Toast.LENGTH_SHORT).show()
                            } catch (_: Throwable) {}
                            dialog.dismiss()
                            true
                        }
                        mp.prepareAsync()
                        tv.post { applyMatrix() }
                    } catch (_: Throwable) {
                        dialog.dismiss()
                    }
                }

                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                    applyMatrix()
                }

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    releasePlayer()
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
            tv.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) applyMatrix()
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
                        val iw = dr.intrinsicWidth
                        val ih = dr.intrinsicHeight
                        if (iw > 0 && ih > 0) {
                            mediaAspect = iw.toFloat() / ih.toFloat()
                            updateMaskSize()
                        }
                    }
                } else {
                    val bmp = BitmapFactory.decodeFile(media.source)
                    if (bmp != null) {
                        iv.setImageBitmap(bmp)
                        if (bmp.width > 0 && bmp.height > 0) {
                            mediaAspect = bmp.width.toFloat() / bmp.height.toFloat()
                            updateMaskSize()
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            mediaParent.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                gravity = Gravity.CENTER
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
        fun bindTouch(view: android.view.View) {
            view.setOnTouchListener(touchListener)
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) bindTouch(view.getChildAt(i))
            }
        }
        root.setOnTouchListener(touchListener)
        bindTouch(content)

        // 右下角全屏横/竖屏切换按钮：低透明度、可自定义图片/透明度（设置项）。
        var landscape = false
        val density = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * density).toInt()
        val rotateBtn = FrameLayout(activity).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "切换横屏/竖屏"
            alpha = try { com.sideroca.shinian.Settings.fullscreenRotateAlpha() } catch (_: Throwable) { 0.35f }
        }
        val customIconPath = try { com.sideroca.shinian.Settings.fullscreenRotateIconPath() } catch (_: Throwable) { "" }
        val customIcon = if (customIconPath.isNotBlank()) File(customIconPath).takeIf { it.exists() && it.length() > 0 } else null
        if (customIcon != null) {
            val bmp = try { BitmapFactory.decodeFile(customIcon.absolutePath) } catch (_: Throwable) { null }
            if (bmp != null) {
                rotateBtn.addView(ImageView(activity).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageBitmap(bmp)
                }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        if (rotateBtn.childCount == 0) {
            rotateBtn.addView(android.widget.TextView(activity).apply {
                text = "⟳"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0x66000000)
                    setStroke((1f * density).toInt().coerceAtLeast(1), 0x55FFFFFF)
                }
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        rotateBtn.setOnClickListener {
            try {
                val rw = if (root.width > 0) root.width else activity.resources.displayMetrics.widthPixels
                val rh = if (root.height > 0) root.height else activity.resources.displayMetrics.heightPixels
                landscape = !landscape
                zoom = 1f; tx = 0f; ty = 0f
                applyTransform()
                if (landscape) {
                    // 把 content 交换成横屏逻辑尺寸再整体转 90°：视频/图片按横屏视角重新铺满。
                    content.layoutParams = FrameLayout.LayoutParams(rh, rw, Gravity.CENTER)
                    content.rotation = 90f
                } else {
                    content.layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
                    )
                    content.rotation = 0f
                }
                content.requestLayout()
                content.post { applyTransform() }
            } catch (_: Throwable) {}
        }
        root.addView(rotateBtn, FrameLayout.LayoutParams(dp(46f), dp(46f), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(14f)
            bottomMargin = dp(18f)
        })
        root.post { try { rotateBtn.bringToFront() } catch (_: Throwable) {} }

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
            try { releaseVideo?.invoke() } catch (_: Throwable) {}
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
    }

    private fun ViewGroup.children(): List<android.view.View> = (0 until childCount).map { getChildAt(it) }
}
