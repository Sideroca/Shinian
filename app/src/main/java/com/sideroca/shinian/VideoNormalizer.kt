package com.sideroca.shinian

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * 视频方向“物理去元数据”工具：
 *
 *  把带 rotation metadata 的视频无损重封装（不重新编码）成一个 **容器 rotation=0、像素仍是原始帧**
 *  的 `.rot0.mp4`。之后：
 *   - MediaCodec / MediaPlayer / MediaMetadataRetriever 都不可能再“偷偷按 metadata 转一次”；
 *   - 真正的显示方向由拾念自己的每实例显式 rotation 字段负责（FlowVideoSpan + shader/静态首帧/全屏）；
 *   - 未来无限画布/自由朝向/球面，只需在外层再叠 block/camera 变换，不会和文件 metadata 打架。
 *
 * 失败（WebM/冷门编码/超大文件等）时自动回退原文件与原 metadata 路径，不破坏数据。
 */
object VideoNormalizer {

    data class Result(
        val path: String,
        val rotationDeg: Int,
        val normalized: Boolean
    )

    /**
     * 只在导入/首次加载时读一次 metadata：MediaMetadataRetriever 与 MediaExtractor 交叉校验。
     * 某些系统/文件 MMR 会给 0 而 extractor 的 track format 仍有 KEY_ROTATION，
     * 不能“MMR 非空就提前返回”，否则会把带旋转文件误判成 0。
     */
    fun probeRotation(path: String): Int {
        var mmr: Int? = null
        var ext: Int? = null
        var r: MediaMetadataRetriever? = null
        try {
            r = MediaMetadataRetriever()
            r.setDataSource(path)
            mmr = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()
        } catch (_: Throwable) {
        } finally {
            try { r?.release() } catch (_: Throwable) {}
        }
        var ex: MediaExtractor? = null
        try {
            ex = MediaExtractor()
            ex.setDataSource(path)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/")) continue
                if (f.containsKey(MediaFormat.KEY_ROTATION)) ext = f.getInteger(MediaFormat.KEY_ROTATION)
                break
            }
        } catch (_: Throwable) {
        } finally {
            try { ex?.release() } catch (_: Throwable) {}
        }
        val a = mmr?.let { normalizeDeg(it) }
        val b = ext?.let { normalizeDeg(it) }
        val chosen = when {
            a != null && a != 0 && b != null && b != 0 && a != b -> {
                Logs.w("VideoNormalizer", "rotation 源不一致: mmr=$a extractor=$b path=${File(path).name}，采用 extractor=$b")
                b
            }
            a != null && a != 0 -> a
            b != null && b != 0 -> b
            else -> 0
        }
        return chosen
    }

    private fun normalizeDeg(d: Int): Int = ((d % 360) + 360) % 360

    /**
     * 若源文件带旋转 metadata，尝试无损重封装为 `.rot0.mp4` 并返回该文件 + 原始旋转角。
     * 已经归一化/无旋转/失败则返回原路径（rotationDeg 仍会返回探测到的角度，供显式 transform 使用）。
     */
    fun normalizeIfNeeded(path: String): Result {
        val src = File(path)
        if (!src.exists() || src.length() <= 0L || !src.isFile) return Result(path, 0, false)
        if (src.name.endsWith(".rot0.mp4")) {
            // 已经是归一化文件：容器 rotation 应为 0；显式 rotation 由 RichText/span 的字段保存
            return Result(path, 0, false)
        }
        val rot = probeRotation(path)
        if (rot == 0) return Result(path, 0, false)
        val norm = File(src.parentFile, src.nameWithoutExtension + ".rot0.mp4")
        if (norm.exists() && norm.length() > 200) {
            return Result(norm.absolutePath, rot, true)
        }
        val tmp = File(src.parentFile, norm.name + ".tmp")
        try {
            if (tmp.exists()) tmp.delete()
            if (remuxStripRotation(src, tmp)) {
                if (norm.exists()) norm.delete()
                if (!tmp.renameTo(norm)) {
                    tmp.copyTo(norm, overwrite = true)
                    tmp.delete()
                }
                if (norm.exists() && norm.length() > 200) {
                    Logs.w("VideoNormalizer", "视频方向归一化: ${src.name} rotation=$rot -> ${norm.name}")
                    return Result(norm.absolutePath, rot, true)
                }
            }
        } catch (t: Throwable) {
            Logs.w("VideoNormalizer", "视频方向归一化失败，回退原 metadata 路径: ${src.name}: ${t.message}")
        } finally {
            try { if (tmp.exists()) tmp.delete() } catch (_: Throwable) {}
        }
        return Result(path, rot, false)
    }

    /** MediaExtractor + MediaMuxer 无损拷贝所有音视频轨；输出 orientationHint=0、format rotation=0。 */
    private fun remuxStripRotation(src: File, dst: File): Boolean {
        var ex: MediaExtractor? = null
        var mux: MediaMuxer? = null
        var started = false
        try {
            ex = MediaExtractor()
            ex.setDataSource(src.absolutePath)
            val count = ex.trackCount
            if (count <= 0) return false
            val map = HashMap<Int, Int>()
            var hasVideo = false
            // 先确认容器/轨道；addTrack 不支持的轨道返回 false
            mux = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            for (i in 0 until count) {
                val fmt = ex.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                if (mime.startsWith("video/")) hasVideo = true
                try { fmt.setInteger(MediaFormat.KEY_ROTATION, 0) } catch (_: Throwable) {}
                try {
                    val outTrack = mux.addTrack(fmt)
                    map[i] = outTrack
                } catch (_: Throwable) {
                    // MP4 不支持的编码（如部分 WebM/Opus 组合）直接放弃，回退原文件
                    return false
                }
            }
            if (!hasVideo || map.isEmpty()) return false
            for (i in map.keys) {
                try { ex.selectTrack(i) } catch (_: Throwable) {}
            }
            try { mux.setOrientationHint(0) } catch (_: Throwable) {}
            mux.start()
            started = true

            val cap = 8 * 1024 * 1024
            val buf = ByteBuffer.allocateDirect(cap)
            val info = MediaCodec.BufferInfo()
            var guard = 0L
            while (guard++ < 2_000_000L) {
                val ti = try { ex.sampleTrackIndex } catch (_: Throwable) { -1 }
                if (ti < 0) break
                val mt = map[ti]
                if (mt != null) {
                    buf.clear()
                    val size = try { ex.readSampleData(buf, 0) } catch (_: Throwable) { -1 }
                    if (size > 0) {
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = try { ex.sampleTime } catch (_: Throwable) { 0L }
                        info.flags = try { ex.sampleFlags } catch (_: Throwable) { 0 }
                        try {
                            mux.writeSampleData(mt, buf, info)
                        } catch (_: Throwable) {
                            // 单条样本失败就放弃本次归一化，避免产出坏文件
                            return false
                        }
                    }
                }
                val more = try { ex.advance() } catch (_: Throwable) { false }
                if (!more) break
            }
            try { mux.stop() } catch (_: Throwable) { started = false; return false }
            started = false
            return dst.exists() && dst.length() > 200
        } catch (_: Throwable) {
            return false
        } finally {
            if (started) { try { mux?.stop() } catch (_: Throwable) {} }
            try { mux?.release() } catch (_: Throwable) {}
            try { ex?.release() } catch (_: Throwable) {}
        }
    }
}
