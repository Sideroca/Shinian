package com.sideroca.shinian

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * 视频取景页：暂停在第一帧，拖动 / 双指缩放选择显示哪个部分。
 * 返回 focusX/focusY（0..1）与 zoom（1..3.5），播放时用矩阵套用；
 * 首页/笔记动态壁纸和笔记封面视频共用。
 */
class VideoCropActivity : AppCompatActivity() {

    private var frame: FrameLayout? = null
    private var image: ImageView? = null
    private var bmp: Bitmap? = null
    private var targetAspect = 1440f / 3200f
    private var targetShape = "roundrect"
    private var targetRadiusPx = 0f
    private var targetRadiusDp = 0f
    private var zoom = 1f
    private var focusX = 0.5f
    private var focusY = 0.5f
    private var lastX = 0f
    private var lastY = 0f
    private var scaling = false
    private lateinit var scaleDetector: ScaleGestureDetector
    private var density = 1f

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        density = resources.displayMetrics.density
        fun dp(v: Float) = (v * density).toInt()

        val path = intent.getStringExtra("video") ?: ""
        targetAspect = intent.getFloatExtra("aspect", 1440f / 3200f).coerceIn(0.3f, 2.5f)
        targetShape = intent.getStringExtra("shape") ?: "roundrect"
        targetRadiusDp = intent.getFloatExtra("radiusDp", 12f).coerceAtLeast(0f)
        targetRadiusPx = targetRadiusDp * density
        zoom = intent.getFloatExtra("zoom", 1f).coerceIn(1f, 3.5f)
        focusX = intent.getFloatExtra("focusX", 0.5f).coerceIn(0f, 1f)
        focusY = intent.getFloatExtra("focusY", 0.5f).coerceIn(0f, 1f)
        if (path.isEmpty()) {
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF111214.toInt())
            fitsSystemWindows = true
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(14f), dp(14f), dp(10f))
        }
        bar.addView(TextView(this).apply {
            text = "拖动 / 双指缩放选择视频显示的部分"
            textSize = 14f
            setTextColor(0xFFF2F2F2.toInt())
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(TextView(this).apply {
            text = "取消"
            textSize = 14f
            setTextColor(0xFFBFC4CC.toInt())
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            isClickable = true
            setOnClickListener { finish() }
        })
        bar.addView(TextView(this).apply {
            text = "完成"
            textSize = 14f
            setTextColor(0xFFF2F2F2.toInt())
            setPadding(dp(14f), dp(8f), dp(10f), dp(8f))
            isClickable = true
            setOnClickListener { confirm() }
        })
        root.addView(bar)

        val host = FrameLayout(this)
        root.addView(host, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        val preview = ShapePreviewLayout(this).apply {
            shape = targetShape
            radiusPx = targetRadiusPx
            clipChildren = true
            clipToPadding = true
        }
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.MATRIX
        }
        preview.addView(img, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        host.addView(preview, FrameLayout.LayoutParams(dp(100f), dp(100f)))
        frame = preview
        image = img
        // 预览框尺寸会从初始 100×100 变成卡片实际比例；尺寸一变必须重算矩阵，
        // 否则 image.post 可能跑在布局前，取景画面按旧 100×100 算完就再也不更新。
        preview.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) image?.post { applyMatrix() }
        }
        img.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) applyMatrix()
        }

        // 必须等 host 真正完成布局再算取景框尺寸：setContentView 之前直接 host.post
        // 会在 attach 时、measure/layout 之前执行，host.width/height 还是 0，导致取景框
        // 一直停在初始的 100×100 正方形，完全不按卡片真实比例/形状来取。
        var decoded = false
        var lastAvailW = -1
        var lastAvailH = -1
        host.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val availW = (r - l) - dp(16f)
            val availH = (b - t) - dp(16f)
            if (availW <= 0 || availH <= 0) return@addOnLayoutChangeListener
            if (availW == lastAvailW && availH == lastAvailH) return@addOnLayoutChangeListener
            lastAvailW = availW
            lastAvailH = availH
            var w = availW
            var h = (w / targetAspect).toInt()
            if (h > availH) {
                h = availH
                w = (h * targetAspect).toInt()
            }
            val lp = preview.layoutParams as FrameLayout.LayoutParams
            lp.width = w.coerceAtLeast(1)
            lp.height = h.coerceAtLeast(1)
            lp.gravity = Gravity.CENTER
            preview.layoutParams = lp
            // 预览框通常比真实卡片大：圆角必须按“卡片实际宽 150dp 上的 12dp”等比放大，
            // 否则预览看起来接近直角，和首页真实圆角卡片形状不一致。
            if (targetRadiusDp > 0f && targetShape == "roundrect") {
                val baseW = (HomeCardSpec.WIDTH_DP * density).coerceAtLeast(1f)
                preview.radiusPx = targetRadiusDp * density * (w.coerceAtLeast(1).toFloat() / baseW)
            } else {
                preview.radiusPx = targetRadiusPx
            }
            if (!decoded) {
                decoded = true
                decodeFirstFrame(path)
            } else {
                image?.post { applyMatrix() }
            }
        }

        val hint = TextView(this).apply {
            text = "当前缩放 " + String.format(java.util.Locale.US, "%.2f", zoom) + "× · 抖音/知乎视频也可以这样框选"
            textSize = 11.5f
            gravity = Gravity.CENTER
            setTextColor(0xFF9AA1AB.toInt())
            setPadding(dp(12f), dp(10f), dp(12f), dp(18f))
        }
        root.addView(hint)

        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                scaling = true
                return true
            }
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1f, 3.5f)
                applyMatrix()
                hint.text = "当前缩放 " + String.format(java.util.Locale.US, "%.2f", zoom) + "×"
                return true
            }
            override fun onScaleEnd(detector: ScaleGestureDetector) {
                scaling = false
            }
        })

        img.setOnTouchListener { _, e ->
            scaleDetector.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.rawX
                    lastY = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaling && e.pointerCount == 1) {
                        val dx = e.rawX - lastX
                        val dy = e.rawY - lastY
                        lastX = e.rawX
                        lastY = e.rawY
                        panBy(dx, dy)
                    }
                }
            }
            true
        }
        setContentView(root)
    }

    private fun decodeFirstFrame(path: String) {
        var rawW = 0
        var rawH = 0
        var mmrRot = 0
        var videoFrame = false
        var b: Bitmap? = try {
            val mmr = android.media.MediaMetadataRetriever()
            try {
                mmr.setDataSource(path)
                rawW = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                rawH = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                mmrRot = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                mmr.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } finally {
                try {
                    mmr.release()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
            null
        }
        if (b != null) videoFrame = true
        // GIF / 动态 WebP / APNG：没有视频轨道，取第一帧做取景预览（保存时只存 focus/zoom，原动画保留）
        if (b == null) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    val src = android.graphics.ImageDecoder.createSource(java.io.File(path))
                    b = android.graphics.ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                        decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                        val longSide = maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                        if (longSide > 2048) {
                            val sc = 2048f / longSide
                            decoder.setTargetSize(
                                (info.size.width * sc).toInt().coerceAtLeast(1),
                                (info.size.height * sc).toInt().coerceAtLeast(1)
                            )
                        }
                    }
                } else {
                    b = android.graphics.BitmapFactory.decodeFile(path)
                }
            } catch (_: Throwable) {
                b = null
            }
        }
        if (b == null) {
            Toast.makeText(this, "无法读取画面", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // 视频 rotation metadata 归一：MMR 取帧有的机型已旋转、有的返回原始像素；
        // 用 metadata 宽高与 bitmap 方向对比，确认未旋转时物理转正，保证预览与卡片播放同一朝向。
        if (videoFrame) {
            val rot = try {
                val pr = com.sideroca.shinian.VideoNormalizer.probeRotation(path)
                if (pr != 0) pr else ((mmrRot % 360) + 360) % 360
            } catch (_: Throwable) { ((mmrRot % 360) + 360) % 360 }
            if ((rot == 90 || rot == 270) && rawW > 0 && rawH > 0) {
                val bmpLandscape = b.width > b.height
                val rawLandscape = rawW > rawH
                if (bmpLandscape == rawLandscape) {
                    try {
                        val rotated = Bitmap.createBitmap(b, 0, 0, b.width, b.height,
                            Matrix().apply { postRotate(rot.toFloat()) }, true)
                        if (rotated !== b) {
                            b.recycle()
                            b = rotated
                        }
                    } catch (_: Throwable) {}
                }
            }
        }
        bmp = b
        image?.setImageBitmap(b)
        image?.post { applyMatrix() }
    }

    private fun applyMatrix() {
        val v = image ?: return
        val b = bmp ?: return
        val vw = v.width
        val vh = v.height
        if (vw <= 0 || vh <= 0 || b.width <= 0 || b.height <= 0) return
        val base = maxOf(vw.toFloat() / b.width, vh.toFloat() / b.height)
        val s = base * zoom
        val sw = b.width * s
        val sh = b.height * s
        val dx = (sw - vw).coerceAtLeast(0f)
        val dy = (sh - vh).coerceAtLeast(0f)
        val m = Matrix()
        m.setScale(s, s)
        m.postTranslate(-dx * focusX, -dy * focusY)
        v.imageMatrix = m
    }

    private fun panBy(dx: Float, dy: Float) {
        val v = image ?: return
        val b = bmp ?: return
        val vw = v.width
        val vh = v.height
        if (vw <= 0 || vh <= 0) return
        val base = maxOf(vw.toFloat() / b.width, vh.toFloat() / b.height)
        val s = base * zoom
        val maxDx = b.width * s - vw
        val maxDy = b.height * s - vh
        if (maxDx > 1f) focusX = (focusX - dx / maxDx).coerceIn(0f, 1f)
        if (maxDy > 1f) focusY = (focusY - dy / maxDy).coerceIn(0f, 1f)
        applyMatrix()
    }

    private fun confirm() {
        setResult(RESULT_OK, Intent()
            .putExtra("focusX", focusX)
            .putExtra("focusY", focusY)
            .putExtra("zoom", zoom))
        finish()
    }
}
