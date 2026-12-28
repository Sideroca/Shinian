package com.sideroca.shinian.editor

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.sideroca.shinian.core.data.LegacyRichTextMigration
import com.sideroca.shinian.core.model.MediaKind
import java.io.File

/** 迁移旧笔记时给旧媒体补出像素高度（旧 JSON 只有宽度/行数，没有统一高度）。 */
class AndroidLegacyMediaSizeProvider(private val context: Context) :
    LegacyRichTextMigration.MediaSizeProvider {

    override fun size(kind: MediaKind, source: String, widthPx: Int, legacyLines: Float): Pair<Float, Float>? {
        if (widthPx <= 0) return null
        if (kind == MediaKind.VIDEO) {
            var mmr: MediaMetadataRetriever? = null
            try {
                mmr = MediaMetadataRetriever()
                mmr.setDataSource(source)
                val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
                val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
                if (w <= 0 || h <= 0) return null
                val rot = try { com.sideroca.shinian.VideoNormalizer.probeRotation(source) } catch (_: Throwable) { 0 }
                val swap = rot == 90 || rot == 270
                val sw = if (swap) h else w
                val sh = if (swap) w else h
                return widthPx.toFloat() to (sh.toFloat() * widthPx / sw)
            } catch (_: Throwable) {
                return null
            } finally {
                try { mmr?.release() } catch (_: Throwable) {}
            }
        }
        if (!File(source).exists()) return null
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source, opts)
            val w = opts.outWidth
            val h = opts.outHeight
            if (w <= 0 || h <= 0) null else widthPx.toFloat() to (h.toFloat() * widthPx / w)
        } catch (_: Throwable) {
            null
        }
    }
}
