package com.sideroca.shinian.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import com.sideroca.shinian.core.ui.UiImageFit
import com.sideroca.shinian.core.ui.UiPack
import com.sideroca.shinian.core.ui.UiPackMutations
import com.sideroca.shinian.core.ui.UiTemplateBuilder
import com.sideroca.shinian.core.ui.UiTemplateSheet
import com.sideroca.shinian.core.ui.UiVisualSpec
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * 路线 A：导出带编号格子的模板 PNG + template.json；用户往内容区贴任意图后导回。
 * 格子只是打包容器（上方留编号条），最终按钮图不裁剪、不强制形状。
 */
object UiTemplateImage {
    data class ExportResult(val png: File, val json: File, val sheet: UiTemplateSheet)

    private fun dir(ctx: Context): File = File(ctx.filesDir, "ui_templates").apply { mkdirs() }

    fun export(ctx: Context, page: String): ExportResult? {
        val descriptors = UiControlRuntime.descriptors(ctx, page)
        val sheet = UiTemplateBuilder.build(page, descriptors)
        if (sheet.width <= 0 || sheet.height <= 0) return null
        val bmp = Bitmap.createBitmap(sheet.width, sheet.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0xAA777777.toInt()
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFEEEEEE.toInt()
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF222222.toInt()
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        for (slot in sheet.slots) {
            val cell = RectF(slot.x.toFloat(), slot.y.toFloat(), (slot.x + slot.width).toFloat(), (slot.y + slot.height).toFloat())
            canvas.drawRoundRect(cell, 12f, 12f, border)
            val h = (slot.contentY - slot.y).coerceAtLeast(1).toFloat()
            canvas.drawRect(slot.x.toFloat() + 1f, slot.y.toFloat() + 1f, (slot.x + slot.width).toFloat() - 1f, slot.y + h, headerPaint)
            val name = UiControlRuntime.descriptors(ctx, sheet.page).firstOrNull { it.controlId == slot.controlId }?.displayName ?: ""
            canvas.drawText("${slot.code}  $name", slot.x + 10f, slot.y + h * 0.68f, text)
            // 内容区留透明；导入只取 contentRect
            val cr = slot.contentRect
            val crRect = RectF(cr[0].toFloat(), cr[1].toFloat(), (cr[0] + cr[2]).toFloat(), (cr[1] + cr[3]).toFloat())
            border.color = 0x55888888
            canvas.drawRoundRect(crRect, 8f, 8f, border)
            border.color = 0xAA777777.toInt()
        }
        val png = File(dir(ctx), "${page}_template.png")
        val json = File(dir(ctx), "${page}_template.json")
        try {
            FileOutputStream(png).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            json.writeText(sheet.toJson().toString())
            bmp.recycle()
            return ExportResult(png, json, sheet)
        } catch (_: Throwable) {
            try { bmp.recycle() } catch (_: Throwable) {}
            return null
        }
    }

    fun loadSheet(ctx: Context, page: String): UiTemplateSheet? {
        val f = File(dir(ctx), "${page}_template.json")
        if (!f.exists() || f.length() <= 0L) return null
        return try { UiTemplateSheet.fromJson(JSONObject(f.readText())) } catch (_: Throwable) { null }
    }

    fun importBitmap(ctx: Context, bitmap: Bitmap, sheet: UiTemplateSheet): UiPack {
        val assets = File(ctx.filesDir, "ui_assets").apply { mkdirs() }
        // 模板只改"填了图的格子"：以当前 UiPack 为底合并，保留其它控件、页面树、批量涂装、主题/壁纸/音频。
        val base = try { UiControlRuntime.loadPack(ctx) } catch (_: Throwable) { UiPack() }
        val visuals = LinkedHashMap<String, UiVisualSpec>()
        for (slot in sheet.slots) {
            val cr = slot.contentRect
            val cx = cr[0]
            val cy = cr[1]
            val cw = cr[2]
            val ch = cr[3]
            if (cx < 0 || cy < 0 || cw <= 0 || ch <= 0 || cx + cw > bitmap.width || cy + ch > bitmap.height) continue
            val cut = try {
                Bitmap.createBitmap(bitmap, cx, cy, cw, ch)
            } catch (_: Throwable) { continue }
            if (!hasVisiblePixel(cut)) {
                cut.recycle()
                continue
            }
            val safe = slot.code.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val out = File(assets, "template_${sheet.page}_${safe}.png")
            try {
                FileOutputStream(out).use { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (_: Throwable) {
                cut.recycle()
                continue
            }
            cut.recycle()
            visuals[slot.controlId] = (base.overrides[slot.controlId]?.visual ?: UiVisualSpec()).copy(
                normalImage = out.absolutePath,
                fit = UiImageFit.FIT_CENTER
            )
        }
        return UiPackMutations.withTemplateVisuals(base, visuals, "template_${sheet.templateId}")
    }

    fun importUri(ctx: Context, uri: Uri, sheet: UiTemplateSheet): UiPack? {
        val bmp = try {
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        } catch (_: Throwable) { null }
        if (bmp == null) return null
        val pack = importBitmap(ctx, bmp, sheet)
        bmp.recycle()
        return pack
    }

    private fun hasVisiblePixel(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return false
        val stepX = (w / 32).coerceAtLeast(1)
        val stepY = (h / 32).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val a = Color.alpha(bmp.getPixel(x, y))
                if (a > 8) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }
}
