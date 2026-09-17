package com.sideroca.shinian

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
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

class CropActivity : AppCompatActivity() {

    private lateinit var img: ImageView
    private lateinit var overlay: CropOverlayView
    private var bmp: Bitmap? = null
    private var target = "page"
    private var srcPath = ""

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
        srcPath = intent.getStringExtra("src") ?: ""
        img = findViewById(R.id.cropImg)
        overlay = findViewById(R.id.cropOverlay)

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
        while ((o.outWidth / smp > 2560 || o.outHeight / smp > 2560) && smp < 32) smp *= 2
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
        fh = H * 0.78f
        fw = fh * (W / H)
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
        val ix = ((fx - tx) / s).toInt().coerceIn(0, b.width - 1)
        val iy = ((fy - ty) / s).toInt().coerceIn(0, b.height - 1)
        val iw = (fw / s).toInt().coerceIn(1, b.width - ix)
        val ih = (fh / s).toInt().coerceIn(1, b.height - iy)
        val cropped = Bitmap.createBitmap(b, ix, iy, iw, ih)
        val outW = 1080
        val outH = max(1, (outW * (fh / fw)).toInt())
        val scaled = Bitmap.createScaledBitmap(cropped, outW, outH, true)
        try {
            val outFile = intent.getStringExtra("outPath")?.let { File(it) } ?: Settings.customFile(this, target)
            outFile.outputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            File(srcPath).delete()
            setResult(RESULT_OK)
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "保存失败", Toast.LENGTH_SHORT).show()
        }
    }
}

class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var frame: RectF? = null

    private val dim = Paint().apply { color = 0x99000000.toInt() }
    private val border = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        color = 0xE6FFFFFF.toInt()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val f = frame ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, f.top, dim)
        canvas.drawRect(0f, f.bottom, w, h, dim)
        canvas.drawRect(0f, f.top, f.left, f.bottom, dim)
        canvas.drawRect(f.right, f.top, w, f.bottom, dim)
        canvas.drawRect(f, border)
    }
}
