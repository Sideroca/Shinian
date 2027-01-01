package com.sideroca.shinian

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class CropActivity : AppCompatActivity() {

    private lateinit var img: ImageView
    private lateinit var overlay: CropOverlayView
    private var zoomSeek: android.widget.SeekBar? = null
    private var zoomSyncing = false
    private var bmp: Bitmap? = null
    private var confirming = false
    private var target = "page"
    private var targetAspect = 0f
    private var srcPath = ""
    /** rect = 现有矩形取景；circle = 1:1 + 圆形遮罩（黑洞自定义图片） */
    private var cropShape = "rect"

    private var s = 1f
    private var tx = 0f
    private var ty = 0f
    private var sMin = 1f
    private var sMax = 4f

    private var fx = 0f
    private var fy = 0f
    private var fw = 0f
    private var fh = 0f

    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var multi = false
    private var lastDist = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f

    private val d by lazy { resources.displayMetrics.density }
    private fun dp(v: Float) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_crop)
        target = intent.getStringExtra("target") ?: "page"
        targetAspect = intent.getFloatExtra("aspect", 0f)
        srcPath = intent.getStringExtra("src") ?: ""
        cropShape = intent.getStringExtra("shape") ?: "rect"
        img = findViewById(R.id.cropImg)
        overlay = findViewById(R.id.cropOverlay)
        overlay.circle = cropShape == "circle"
        overlay.shape = intent.getStringExtra("overlayShape") ?: cropShape
        overlay.radiusDp = intent.getFloatExtra("radiusDp", 12f)

        val loaded = if (srcPath.isNotEmpty()) loadUpright(srcPath) else null
        if (loaded == null) {
            Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        bmp = loaded
        img.setImageBitmap(loaded)

        findViewById<TextView>(R.id.tvCancelC).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvDoneC).setOnClickListener { confirm() }
        zoomSeek = findViewById<android.widget.SeekBar?>(R.id.cropZoom)?.apply {
            max = 300
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser || zoomSyncing) return
                    val target = sMin * (1f + progress / 100f).coerceIn(1f, 4f)
                    if (s > 0.0001f) {
                        zoomAt(fx + fw / 2f, fy + fh / 2f, target / s)
                        clamp(); apply()
                    }
                }
                override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
            })
        }
        findViewById<TextView>(R.id.tvResetZoomC)?.setOnClickListener {
            zoomSeek?.let { sb -> zoomSyncing = true; sb.progress = 0; zoomSyncing = false }
            s = sMin
            tx = fx + (fw - (bmp?.width ?: 0) * s) / 2f
            ty = fy + (fh - (bmp?.height ?: 0) * s) / 2f
            clamp(); apply()
        }
        findViewById<View>(R.id.cropRoot).setOnTouchListener { _, ev ->
            handleTouch(ev)
            true
        }
        img.post { initFrame() }
    }

    private fun loadUpright(path: String): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var smp = 1
        val longSide = maxOf(o.outWidth, o.outHeight)
        // 4096 上限：常见手机原图不降采样；超大图才按 2 倍步进，仍保留约 4000px
        while (smp < 64 && longSide / smp > 4096) smp *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = smp }
        val b = BitmapFactory.decodeFile(path, o2) ?: return null
        val ori = try {
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        } catch (e: Exception) {
            1
        }
        val m = Matrix()
        when (ori) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
        }
        return if (m.isIdentity) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    private fun initFrame() {
        val b = bmp ?: return
        if (img.width == 0) {
            img.post { initFrame() }
            return
        }
        val W = img.width.toFloat()
        val H = img.height.toFloat()
        if (cropShape == "circle") {
            // 黑洞图片：1:1 取景，圆形遮罩
            fh = minOf(H * 0.78f, W * 0.78f)
            fw = fh
        } else if (targetAspect > 0.01f) {
            // 目标卡片形状比例：取景框必须按目标实际宽高比，而不是裁剪页 ImageView 的屏幕比例
            val a = targetAspect.coerceIn(0.3f, 2.5f)
            fh = H * 0.78f
            fw = fh * a
            if (fw > W * 0.92f) {
                fw = W * 0.92f
                fh = (fw / a).coerceAtMost(H * 0.92f)
                fw = fh * a
            }
        } else {
            fh = H * 0.78f
            fw = fh * (W / H)
        }
        fx = (W - fw) / 2f
        fy = (H - fh) / 2f + dp(10f)
        sMin = max(fw / b.width, fh / b.height)
        sMax = sMin * 4f
        s = sMin
        tx = fx + (fw - b.width * s) / 2f
        ty = fy + (fh - b.height * s) / 2f
        overlay.frame = RectF(fx, fy, fx + fw, fy + fh)
        overlay.invalidate()
        clamp()
        apply()
    }

    private fun apply() {
        val m = Matrix()
        m.setScale(s, s)
        m.postTranslate(tx, ty)
        img.imageMatrix = m
        try {
            val sb = zoomSeek
            if (sb != null && !zoomSyncing) {
                val p = (((s / sMin.coerceAtLeast(0.0001f)) - 1f) * 100f).toInt().coerceIn(0, 300)
                if (sb.progress != p) { zoomSyncing = true; sb.progress = p; zoomSyncing = false }
            }
        } catch (_: Throwable) {}
    }

    private fun clamp() {
        val b = bmp ?: return
        val iw = b.width * s
        val ih = b.height * s
        tx = if (iw <= fw) fx + (fw - iw) / 2f else tx.coerceIn(fx + fw - iw, fx)
        ty = if (ih <= fh) fy + (fh - ih) / 2f else ty.coerceIn(fy + fh - ih, fy)
    }

    private fun zoomAt(px: Float, py: Float, k: Float) {
        val ns = (s * k).coerceIn(sMin, sMax)
        val ix = (px - tx) / s
        val iy = (py - ty) / s
        s = ns
        tx = px - ix * s
        ty = py - iy * s
    }

    private fun pointerDist(ev: MotionEvent): Float {
        if (ev.pointerCount < 2) return 0f
        return hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1))
    }

    private fun focusX(ev: MotionEvent): Float =
        if (ev.pointerCount >= 2) (ev.getX(0) + ev.getX(1)) / 2f else ev.x

    private fun focusY(ev: MotionEvent): Float =
        if (ev.pointerCount >= 2) (ev.getY(0) + ev.getY(1)) / 2f else ev.y

    private fun handleTouch(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = ev.x
                lastY = ev.y
                dragging = true
                multi = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount >= 2) {
                    multi = true
                    lastDist = pointerDist(ev)
                    lastFocusX = focusX(ev)
                    lastFocusY = focusY(ev)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (ev.pointerCount >= 2) {
                    if (!multi) {
                        multi = true
                        lastDist = pointerDist(ev)
                        lastFocusX = focusX(ev)
                        lastFocusY = focusY(ev)
                    }
                    val dNow = pointerDist(ev)
                    if (lastDist > 1f && dNow > 1f) {
                        zoomAt(focusX(ev), focusY(ev), dNow / lastDist)
                    }
                    tx += focusX(ev) - lastFocusX
                    ty += focusY(ev) - lastFocusY
                    lastDist = dNow
                    lastFocusX = focusX(ev)
                    lastFocusY = focusY(ev)
                    clamp()
                    apply()
                } else if (multi) {
                    multi = false
                    lastX = ev.x
                    lastY = ev.y
                } else if (dragging) {
                    tx += ev.x - lastX
                    ty += ev.y - lastY
                    lastX = ev.x
                    lastY = ev.y
                    clamp()
                    apply()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                lastDist = 0f
                multi = ev.pointerCount - 1 >= 2
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                multi = false
            }
        }
    }

    private fun confirm() {
        val b = bmp ?: return
        if (confirming) return
        confirming = true
        val doneBtn = findViewById<TextView?>(R.id.tvDoneC)
        doneBtn?.isEnabled = false
        Toast.makeText(this, "保存中…", Toast.LENGTH_SHORT).show()

        val localTarget = target
        val localShape = cropShape
        val localSrcPath = srcPath
        val localFx = fx; val localFy = fy; val localFw = fw; val localFh = fh
        val localS = s; val localTx = tx; val localTy = ty
        val outPathExtra = intent.getStringExtra("outPath")
        val deleteSrc = intent.getBooleanExtra("deleteSrc", true)
        val dm = resources.displayMetrics
        val screenLong = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1080)
        val appCtx = applicationContext

        Thread {
            var ok = false
            var err: String? = null
            var outFocusX = 0.5f
            var outFocusY = 0.5f
            try {
                val cropped: Bitmap
                val baked: Bitmap
                if (localTarget == "page" && localShape == "rect") {
                    // 首页壁纸不裁掉图片：保存完整原图（长边最多 4096），只记录取景框在整图上的位置。
                    val dispW = b.width * localS
                    val dispH = b.height * localS
                    outFocusX = if (dispW > localFw + 1f) ((localFx - localTx) / (dispW - localFw)).coerceIn(0f, 1f) else 0.5f
                    outFocusY = if (dispH > localFh + 1f) ((localFy - localTy) / (dispH - localFh)).coerceIn(0f, 1f) else 0.5f
                    val maxLong = 4096
                    val longSide = maxOf(b.width, b.height)
                    baked = if (longSide > maxLong) {
                        val ratio = maxLong.toFloat() / longSide
                        Bitmap.createScaledBitmap(
                            b, max(1, (b.width * ratio).toInt()), max(1, (b.height * ratio).toInt()), true
                        )
                    } else b
                    val outFile = outPathExtra?.let { File(it) } ?: Settings.customFile(appCtx, localTarget)
                    outFile.parentFile?.mkdirs()
                    java.io.FileOutputStream(outFile).use { out ->
                        baked.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    if (deleteSrc) File(localSrcPath).delete()
                    ok = true
                } else {
                    val ix = ((localFx - localTx) / localS).toInt().coerceIn(0, b.width - 1)
                    val iy = ((localFy - localTy) / localS).toInt().coerceIn(0, b.height - 1)
                    val iw = (localFw / localS).toInt().coerceIn(1, b.width - ix)
                    val ih = (localFh / localS).toInt().coerceIn(1, b.height - iy)
                    cropped = Bitmap.createBitmap(b, ix, iy, iw, ih)
                    if (localShape == "circle") {
                        val side = minOf(iw, ih).coerceAtLeast(1)
                        val targetSize = minOf(side, 2048)
                        val scaled = if (targetSize < side) {
                            Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true).also {
                                if (it !== cropped) cropped.recycle()
                            }
                        } else cropped
                        baked = circleMask(scaled)
                        if (baked !== scaled) scaled.recycle()
                    } else {
                        val longSide = maxOf(iw, ih)
                        if (longSide > screenLong) {
                            val ratio = screenLong.toFloat() / longSide
                            val outW = max(1, (iw * ratio).toInt())
                            val outH = max(1, (ih * ratio).toInt())
                            val scaled = Bitmap.createScaledBitmap(cropped, outW, outH, true)
                            if (scaled !== cropped) cropped.recycle()
                            baked = scaled
                        } else {
                            baked = cropped
                        }
                    }
                    val outFile = outPathExtra?.let { File(it) } ?: Settings.customFile(appCtx, localTarget)
                    outFile.parentFile?.mkdirs()
                    java.io.FileOutputStream(outFile).use { out ->
                        baked.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    if (deleteSrc) File(localSrcPath).delete()
                    ok = true
                }
            } catch (e: Exception) {
                err = e.message
            }
            runOnUiThread {
                confirming = false
                doneBtn?.isEnabled = true
                if (ok) {
                    setResult(RESULT_OK, Intent()
                        .putExtra("focusX", outFocusX)
                        .putExtra("focusY", outFocusY))
                    finish()
                } else {
                    Toast.makeText(this, "保存失败" + (if (err != null) "：$err" else ""), Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    /** 圆形遮罩 + 边缘羽化：自定义黑洞不会露出方形底图 */
    private fun circleMask(src: Bitmap): Bitmap {
        val s = minOf(src.width, src.height).coerceAtLeast(1)
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(src, 0f, 0f, null)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        val r = s / 2f
        p.shader = RadialGradient(
            r, r, r,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, 0.93f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(r, r, r, p)
        return out
    }
}
