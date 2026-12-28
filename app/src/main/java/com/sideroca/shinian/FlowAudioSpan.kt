package com.sideroca.shinian

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.text.style.ReplacementSpan
import java.io.File

/** 正文里可点击播放/暂停的音频条（语音录音 / wav / mp3 / m4a / ogg 等）。 */
class FlowAudioSpan(
    val path: String,
    var title: String,
    var durationMs: Long,
    private val density: Float
) : ReplacementSpan() {

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val pathTri = Path()

    private fun pillHeight(fs: Float): Float = fs * 1.82f

    fun displayTitle(): String = title.replace('\n', ' ').trim().ifEmpty { File(path).nameWithoutExtension }

    private fun fitted(paint: Paint, fs: Float, maxW: Float): String {
        var s = displayTitle()
        if (s.isEmpty()) s = "语音"
        tp.typeface = paint.typeface
        tp.textSize = fs * 0.84f
        if (tp.measureText(s) <= maxW) return s
        var cut = s.length
        while (cut > 1) {
            cut--
            val cand = s.substring(0, cut).trimEnd() + "…"
            if (tp.measureText(cand) <= maxW) return cand
        }
        return "…"
    }

    override fun getSize(
        paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?
    ): Int {
        val fs = paint.textSize.coerceAtLeast(1f)
        val h = pillHeight(fs)
        if (fm != null) {
            val centerRel = -fs * 0.34f
            val topRel = (centerRel - h / 2f - density * 3f).toInt()
            val bottomRel = (centerRel + h / 2f + density * 3f).toInt()
            fm.ascent = minOf(fm.ascent, topRel)
            fm.top = minOf(fm.top, fm.ascent)
            fm.descent = maxOf(fm.descent, bottomRel)
            fm.bottom = maxOf(fm.bottom, fm.descent)
        }
        val padL = fs * 0.72f
        val iconW = fs * 0.66f
        val gap1 = fs * 0.42f
        val gap2 = fs * 0.55f
        val timeW = fs * 2.5f
        val padR = fs * 0.72f
        val titleStr = fitted(paint, fs, fs * 9.5f)
        val tw = tp.measureText(titleStr)
        return (padL + iconW + gap1 + tw + gap2 + timeW + padR)
            .toInt().coerceAtLeast((fs * 6.5f).toInt())
    }

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val fs = paint.textSize.coerceAtLeast(1f)
        val w = getSize(paint, text, start, end, null).toFloat()
        val h = pillHeight(fs)
        val cy = y - fs * 0.34f
        val left = x
        val right = x + w
        val rad = h / 2f
        rect.set(left, cy - h / 2f, right, cy + h / 2f)
        val cardC = Settings.themeColor("card", 0xFFF7F4EC.toInt())
        val inkC = Settings.themeColor("ink", 0xFF23201A.toInt())
        val accentC = Settings.themeColor("accent", 0xFF2B6FD6.toInt())
        val lineC = Settings.themeColor("line", 0xFFD8D2C4.toInt())
        p.style = Paint.Style.FILL
        p.color = (cardC and 0x00FFFFFF) or (0xE6 shl 24)
        canvas.drawRoundRect(rect, rad, rad, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = density.coerceAtLeast(1f)
        p.color = (lineC and 0x00FFFFFF) or (0x88 shl 24)
        canvas.drawRoundRect(rect, rad, rad, p)

        val playing = AudioNotePlayer.isPlaying(path)
        val ix = left + fs * 0.72f
        val icx = ix + fs * 0.33f
        p.style = Paint.Style.FILL
        p.color = accentC
        if (playing) {
            val bw = fs * 0.13f
            val bh = fs * 0.46f
            canvas.drawRoundRect(RectF(icx - fs * 0.19f, cy - bh / 2f, icx - fs * 0.19f + bw, cy + bh / 2f), bw / 2f, bw / 2f, p)
            canvas.drawRoundRect(RectF(icx + fs * 0.06f, cy - bh / 2f, icx + fs * 0.06f + bw, cy + bh / 2f), bw / 2f, bw / 2f, p)
        } else {
            pathTri.reset()
            pathTri.moveTo(icx - fs * 0.16f, cy - fs * 0.27f)
            pathTri.lineTo(icx + fs * 0.26f, cy)
            pathTri.lineTo(icx - fs * 0.16f, cy + fs * 0.27f)
            pathTri.close()
            canvas.drawPath(pathTri, p)
        }

        val titleStr = fitted(paint, fs, fs * 9.5f)
        val tx = ix + fs * 0.66f + fs * 0.42f
        tp.typeface = paint.typeface
        tp.textSize = fs * 0.84f
        tp.color = inkC
        tp.isAntiAlias = true
        val baseline = cy - (tp.descent() + tp.ascent()) / 2f
        canvas.drawText(titleStr, tx, baseline, tp)

        val dur = if (durationMs > 0) durationMs else try {
            val r = MediaMetadataRetriever()
            try { r.setDataSource(path); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }
            finally { r.release() }
        } catch (_: Throwable) { 0L }
        val totalSec = (dur / 1000L).coerceAtLeast(0L)
        val timeStr = String.format(java.util.Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
        val timeW = tp.measureText("0:00")
        tp.color = (inkC and 0x00FFFFFF) or (0xB0 shl 24)
        canvas.drawText(timeStr, right - fs * 0.72f - timeW, baseline, tp)
    }
}
