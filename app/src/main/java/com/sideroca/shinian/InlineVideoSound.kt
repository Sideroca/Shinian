package com.sideroca.shinian

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import kotlin.math.max

/**
 * 笔记正文内视频的独立音频播放（点击视频右下角声音按钮时启动）。
 * 画面仍由 LiveMedia 管；这里只解码音轨用 AudioTrack 播放并循环，停止/暂停由声音按钮和生命周期控制。
 */
object InlineVideoSound {
    private val workers = HashMap<String, Worker>()
    @Volatile private var globallyPaused = false

    fun isPlaying(path: String): Boolean = synchronized(workers) { workers.containsKey(path) }

    fun setEnabled(path: String, on: Boolean) {
        synchronized(workers) {
            if (on) {
                if (workers.containsKey(path)) return
                val w = Worker(path)
                workers[path] = w
                w.start()
            } else {
                val w = workers.remove(path) ?: return
                w.stopLoop()
            }
        }
    }

    fun setPaused(paused: Boolean) {
        globallyPaused = paused
    }

    fun stopAll() {
        val list: List<Worker>
        synchronized(workers) {
            list = workers.values.toList()
            workers.clear()
        }
        for (w in list) w.stopLoop()
    }

    private class Worker(private val path: String) : Thread("InlineAudio-${path.hashCode()}") {
        @Volatile private var active = true
        @Volatile private var paused = false
        fun stopLoop() { active = false; paused = false; interrupt() }
        fun setPaused(p: Boolean) { paused = p }

        override fun run() {
            var extractor: MediaExtractor? = null
            var codec: MediaCodec? = null
            try {
                while (active) {
                    while (active && paused) {
                        try { Thread.sleep(20) } catch (_: InterruptedException) { return }
                    }
                    if (!active) break
                    extractor?.release(); extractor = null
                    codec?.let { try { it.stop() } catch (_: Throwable) {}; try { it.release() } catch (_: Throwable) {} }; codec = null
                    val ex = MediaExtractor(); extractor = ex
                    ex.setDataSource(path)
                    var track = -1
                    var format: MediaFormat? = null
                    for (i in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(i)
                        val m = f.getString(MediaFormat.KEY_MIME) ?: continue
                        if (m.startsWith("audio/")) { track = i; format = f; break }
                    }
                    if (track < 0 || format == null) return
                    ex.selectTrack(track)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: return
                    val dec = MediaCodec.createDecoderByType(mime); codec = dec
                    dec.configure(format, null, null, 0)
                    dec.start()
                    var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                    var encoding = if (Build.VERSION.SDK_INT >= 31 && format.containsKey(MediaFormat.KEY_PCM_ENCODING))
                        format.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                    var trackOut: AudioTrack? = null
                    fun ensureTrack() {
                        if (trackOut != null || !active) return
                        val minBuf = try {
                            AudioTrack.getMinBufferSize(sampleRate, if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO, encoding)
                        } catch (_: Throwable) { -1 }
                        val bufSize = max(4096, if (minBuf > 0) minBuf * 2 else sampleRate * channels * 2 / 4)
                        val t = AudioTrack.Builder()
                            .setAudioAttributes(AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                            .setAudioFormat(AudioFormat.Builder()
                                .setEncoding(encoding)
                                .setSampleRate(sampleRate)
                                .setChannelMask(if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO)
                                .build())
                            .setBufferSizeInBytes(bufSize)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .build()
                        trackOut = t
                        try { t.play() } catch (_: Throwable) {}
                    }
                    val info = MediaCodec.BufferInfo()
                    var inputDone = false
                    var outputDone = false
                    while (active && !outputDone) {
                        if (paused || globallyPaused) {
                            try { trackOut?.pause() } catch (_: Throwable) {}
                            try { Thread.sleep(15) } catch (_: InterruptedException) { return }
                            continue
                        } else {
                            try { trackOut?.play() } catch (_: Throwable) {}
                        }
                        var progressed = false
                        if (!inputDone) {
                            val inIdx = try { dec.dequeueInputBuffer(8_000) } catch (_: Throwable) { -1 }
                            if (inIdx >= 0) {
                                val buf = dec.getInputBuffer(inIdx)
                                val sz = if (buf != null) try { ex.readSampleData(buf, 0) } catch (_: Throwable) { -1 } else -1
                                if (sz < 0) {
                                    try { dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) } catch (_: Throwable) {}
                                    inputDone = true
                                } else {
                                    val pts = ex.sampleTime
                                    try { dec.queueInputBuffer(inIdx, 0, sz, pts, 0); ex.advance() } catch (_: Throwable) { return }
                                    progressed = true
                                }
                            }
                        }
                        val outIdx = try { dec.dequeueOutputBuffer(info, if (inputDone) 8_000 else 0) } catch (_: Throwable) { -1 }
                        when {
                            outIdx >= 0 -> {
                                if (info.size > 0 && active && !paused && !globallyPaused) {
                                    ensureTrack()
                                    val ob = try { dec.getOutputBuffer(outIdx) } catch (_: Throwable) { null }
                                    val t = trackOut
                                    if (ob != null && t != null) {
                                        ob.position(info.offset)
                                        ob.limit(info.offset + info.size)
                                        try { t.write(ob, info.size, AudioTrack.WRITE_BLOCKING) } catch (_: Throwable) {}
                                    }
                                }
                                try { dec.releaseOutputBuffer(outIdx, false) } catch (_: Throwable) {}
                                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                                progressed = true
                            }
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                try {
                                    val of = dec.outputFormat
                                    sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                                    if (Build.VERSION.SDK_INT >= 31 && of.containsKey(MediaFormat.KEY_PCM_ENCODING))
                                        encoding = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                    try { trackOut?.release() } catch (_: Throwable) {}
                                    trackOut = null
                                } catch (_: Throwable) {}
                            }
                        }
                        if (!progressed) {
                            try { Thread.sleep(1) } catch (_: InterruptedException) { return }
                        }
                    }
                    try { trackOut?.stop() } catch (_: Throwable) {}
                    try { trackOut?.release() } catch (_: Throwable) {}
                    trackOut = null
                    if (!active) break
                    // loop audio
                }
            } catch (_: InterruptedException) {
            } catch (t: Throwable) {
                Logs.w("InlineVideoSound", "正文视频声音解码失败 path=$path: ${t.message}")
            } finally {
                try { codec?.stop() } catch (_: Throwable) {}
                try { codec?.release() } catch (_: Throwable) {}
                try { extractor?.release() } catch (_: Throwable) {}
            }
        }
    }
}
