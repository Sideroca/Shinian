package com.sideroca.shinian.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.sideroca.shinian.core.scene3d.SceneDirtyRect
import com.sideroca.shinian.core.scene3d.SceneTextAlign
import com.sideroca.shinian.core.scene3d.SceneTextDirtyLogic
import com.sideroca.shinian.core.scene3d.SceneTextTextureSpec
import kotlin.math.roundToInt

/**
 * Android 文字贴图服务（Canvas/StaticLayout/TextPaint 栅格化；不依赖 GL）：
 * - 按 SceneTextTextureSpec.textureKey() 缓存 bitmap；
 * - getOrRender 命中复用，update 可在同尺寸同布局参数下只重绘/上传脏区；
 * - LRU 按条数/字节上限淘汰并回收 bitmap，release 一次性释放。
 * GL/2D 后端只消费 TextureEntry.bitmap + dirtyRect。
 */
class TextTextureService(
    private val maxCacheEntries: Int = 32,
    private val maxCacheBytes: Long = 16L * 1024 * 1024
) {
    class TextureEntry internal constructor(
        val key: String,
        val spec: SceneTextTextureSpec,
        val bitmap: Bitmap,
        val widthPx: Int,
        val heightPx: Int,
        val lines: List<String>,
        internal var lastUsedNanos: Long
    ) {
        /** 本次调用/更新需要上传/重绘的区域；null=无变化，full=整张。 */
        var dirtyRect: SceneDirtyRect? = null
            internal set
    }

    private data class RenderedLayout(
        val layout: StaticLayout,
        val padding: Int,
        val widthPx: Int,
        val heightPx: Int,
        val lines: List<String>
    )

    private val entriesLimit = maxCacheEntries.coerceAtLeast(1)
    private val bytesLimit = maxCacheBytes.coerceAtLeast(1L)
    private val cache = LinkedHashMap<String, TextureEntry>()
    private val byBlock = HashMap<String, String>()
    private var totalBytes = 0L

    @Synchronized
    fun getOrRender(spec: SceneTextTextureSpec): TextureEntry {
        val norm = spec.normalized()
        val key = norm.textureKey()
        val existing = cache[key]
        if (existing != null) {
            touch(existing)
            existing.dirtyRect = null
            return existing
        }
        val rendered = buildLayout(norm)
        val bmp = Bitmap.createBitmap(rendered.widthPx, rendered.heightPx, Bitmap.Config.ARGB_8888)
        drawLayout(bmp, rendered)
        val entry = TextureEntry(
            key = key, spec = norm, bitmap = bmp,
            widthPx = rendered.widthPx, heightPx = rendered.heightPx,
            lines = rendered.lines, lastUsedNanos = System.nanoTime()
        )
        entry.dirtyRect = SceneDirtyRect.full(rendered.widthPx, rendered.heightPx)
        putEntry(entry)
        return entry
    }

    /**
     * 更新某 blockId 的贴图：内容/尺寸/布局参数变化时可局部重绘 dirtyRect；
     * 尺寸/样式/缩放变化或高度变化则整张重渲染。返回 entry.dirtyRect=null 表示无变化。
     */
    @Synchronized
    fun update(spec: SceneTextTextureSpec): TextureEntry {
        val norm = spec.normalized()
        val oldKey = byBlock[norm.blockId]
        val old = oldKey?.let { cache[it] } ?: return getOrRender(norm)
        val newKey = norm.textureKey()
        if (newKey == old.key) {
            touch(old)
            old.dirtyRect = null
            return old
        }
        if (!sameLayoutParams(old.spec, norm)) return getOrRender(norm)

        val rendered = buildLayout(norm)
        if (rendered.widthPx != old.widthPx || rendered.heightPx != old.heightPx) {
            return getOrRender(norm)
        }
        val lh = SceneTextDirtyLogic.lineHeightPx(norm)
        val dirty = SceneTextDirtyLogic.dirtyLines(old.lines, rendered.lines, lh, old.widthPx)
            ?.clamp(old.widthPx, old.heightPx)
        if (dirty == null) {
            val reused = TextureEntry(
                key = newKey, spec = norm, bitmap = old.bitmap,
                widthPx = old.widthPx, heightPx = old.heightPx,
                lines = rendered.lines, lastUsedNanos = System.nanoTime()
            )
            reused.dirtyRect = null
            replaceEntry(old, reused)
            return reused
        }
        val canvas = Canvas(old.bitmap)
        canvas.save()
        canvas.clipRect(dirty.left, dirty.top, dirty.right, dirty.bottom)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.translate(rendered.padding.toFloat(), rendered.padding.toFloat())
        rendered.layout.draw(canvas)
        canvas.restore()
        val updated = TextureEntry(
            key = newKey, spec = norm, bitmap = old.bitmap,
            widthPx = old.widthPx, heightPx = old.heightPx,
            lines = rendered.lines, lastUsedNanos = System.nanoTime()
        )
        updated.dirtyRect = dirty
        replaceEntry(old, updated)
        return updated
    }

    @Synchronized
    fun cached(blockId: String): TextureEntry? {
        val key = byBlock[blockId] ?: return null
        val e = cache[key] ?: return null
        touch(e)
        return e
    }

    @Synchronized
    fun invalidateKey(key: String) {
        val e = cache.remove(key) ?: return
        totalBytes -= e.bitmap.byteCount.toLong()
        if (byBlock[e.spec.blockId] == key) byBlock.remove(e.spec.blockId)
        recycle(e.bitmap)
    }

    @Synchronized
    fun invalidateBlock(blockId: String) {
        val key = byBlock.remove(blockId) ?: return
        val e = cache.remove(key) ?: return
        totalBytes -= e.bitmap.byteCount.toLong()
        recycle(e.bitmap)
    }

    @Synchronized
    fun clear() {
        for (e in cache.values) recycle(e.bitmap)
        cache.clear()
        byBlock.clear()
        totalBytes = 0L
    }

    /** 释放所有纹理 bitmap。 */
    @Synchronized
    fun release() {
        clear()
    }

    @Synchronized
    fun cacheSize(): Int = cache.size

    @Synchronized
    fun cacheBytes(): Long = totalBytes

    private fun sameLayoutParams(a: SceneTextTextureSpec, b: SceneTextTextureSpec): Boolean {
        val sa = a.normalized()
        val sb = b.normalized()
        return sa.style == sb.style &&
            sa.layoutWidthPx == sb.layoutWidthPx &&
            sa.layoutMaxHeightPx == sb.layoutMaxHeightPx &&
            sa.effectiveScale == sb.effectiveScale
    }

    private fun buildLayout(spec: SceneTextTextureSpec): RenderedLayout {
        val s = spec.normalized()
        val scale = s.effectiveScale
        val style = s.style
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = style.fontSizePx * scale
            color = style.textColor
            typeface = buildTypeface(style)
            try { letterSpacing = style.letterSpacingEm } catch (_: Throwable) {}
        }
        val width = s.layoutWidthPx
        val padding = (style.paddingPx * scale).roundToInt().coerceAtLeast(0)
        val contentWidth = (width - padding * 2).coerceAtLeast(1)
        val alignment = when (style.align) {
            SceneTextAlign.START -> Layout.Alignment.ALIGN_NORMAL
            SceneTextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
            SceneTextAlign.END -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val builder = StaticLayout.Builder
            .obtain(s.text, 0, s.text.length, paint, contentWidth)
            .setAlignment(alignment)
            .setIncludePad(false)
            .setLineSpacing(0f, style.lineHeightMultiplier)
        if (style.maxLines > 0) builder.setMaxLines(style.maxLines)
        val layout = builder.build()
        val naturalHeight = (layout.height + padding * 2).coerceAtLeast(1)
        val height = s.layoutMaxHeightPx?.let { minOf(naturalHeight, it.coerceAtLeast(1)) } ?: naturalHeight
        val lines = ArrayList<String>(layout.lineCount)
        for (i in 0 until layout.lineCount) {
            val start = layout.getLineStart(i).coerceIn(0, s.text.length)
            val end = layout.getLineEnd(i).coerceIn(start, s.text.length)
            lines.add(s.text.substring(start, end))
        }
        return RenderedLayout(layout, padding, width, height, lines)
    }

    private fun buildTypeface(style: com.sideroca.shinian.core.scene3d.SceneTextStyleSpec): Typeface {
        val weight = style.fontWeight
        val want = when {
            style.italic && weight >= 600 -> Typeface.BOLD_ITALIC
            style.italic -> Typeface.ITALIC
            weight >= 600 -> Typeface.BOLD
            else -> Typeface.NORMAL
        }
        return if (style.fontFamily.isNotBlank()) {
            try { Typeface.create(style.fontFamily, want) } catch (_: Throwable) { Typeface.create(Typeface.DEFAULT, want) }
        } else Typeface.create(Typeface.DEFAULT, want)
    }

    private fun drawLayout(bitmap: Bitmap, rendered: RenderedLayout) {
        val canvas = Canvas(bitmap)
        canvas.save()
        canvas.translate(rendered.padding.toFloat(), rendered.padding.toFloat())
        rendered.layout.draw(canvas)
        canvas.restore()
    }

    private fun touch(entry: TextureEntry) {
        cache.remove(entry.key)
        entry.lastUsedNanos = System.nanoTime()
        cache[entry.key] = entry
    }

    private fun putEntry(entry: TextureEntry) {
        // 同一 blockId 旧 key 的贴图作废并回收
        val iterator = cache.entries.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next()
            if (e.value.spec.blockId == entry.spec.blockId && e.value.key != entry.key) {
                iterator.remove()
                totalBytes -= e.value.bitmap.byteCount.toLong()
                if (byBlock[e.value.spec.blockId] == e.value.key) byBlock.remove(e.value.spec.blockId)
                recycle(e.value.bitmap)
            }
        }
        cache[entry.key] = entry
        byBlock[entry.spec.blockId] = entry.key
        totalBytes += entry.bitmap.byteCount.toLong()
        trim()
    }

    private fun replaceEntry(old: TextureEntry, new: TextureEntry) {
        if (old.key != new.key) cache.remove(old.key)
        totalBytes -= old.bitmap.byteCount.toLong()
        cache[new.key] = new
        byBlock[new.spec.blockId] = new.key
        totalBytes += new.bitmap.byteCount.toLong()
        trim()
    }

    private fun trim() {
        while (cache.size > entriesLimit || totalBytes > bytesLimit) {
            if (cache.size <= 1) break
            val first = cache.entries.iterator().next()
            cache.remove(first.key)
            totalBytes -= first.value.bitmap.byteCount.toLong()
            if (byBlock[first.value.spec.blockId] == first.key) byBlock.remove(first.value.spec.blockId)
            recycle(first.value.bitmap)
        }
    }

    private fun recycle(bitmap: Bitmap) {
        try { if (!bitmap.isRecycled) bitmap.recycle() } catch (_: Throwable) {}
    }
}
