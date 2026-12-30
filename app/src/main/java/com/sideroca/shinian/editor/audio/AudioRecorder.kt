package com.sideroca.shinian.editor.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** 轻量录音器：按住/再次触发录音，停止后输出 m4a（AAC）。 */
class AudioRecorder(private val context: Context) {

    data class Result(val path: String, val durationMs: Long, val title: String)

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    /** 当前录音已持续的毫秒数（未录音返回 0）。 */
    fun elapsedMs(): Long = if (recorder != null) (System.currentTimeMillis() - startedAt).coerceAtLeast(0L) else 0L

    fun start(): Boolean {
        if (recorder != null) return false
        val dir = File(context.filesDir, "media").apply { mkdirs() }
        val out = File(dir, "rec_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = out
            startedAt = System.currentTimeMillis()
            true
        } catch (_: Throwable) {
            try { r.release() } catch (_: Throwable) {}
            try { out.delete() } catch (_: Throwable) {}
            false
        }
    }

    fun stop(): Result? {
        val r = recorder ?: return null
        val f = file
        recorder = null
        file = null
        var duration = System.currentTimeMillis() - startedAt
        try {
            r.stop()
        } catch (_: Throwable) {
            try { r.reset() } catch (_: Throwable) {}
            duration = 0L
        } finally {
            try { r.release() } catch (_: Throwable) {}
        }
        if (f == null || !f.exists() || f.length() <= 0L) {
            try { f?.delete() } catch (_: Throwable) {}
            return null
        }
        return Result(f.absolutePath, duration.coerceAtLeast(0L), "语音")
    }

    fun cancel() {
        val r = recorder ?: return
        recorder = null
        try { r.stop() } catch (_: Throwable) {}
        try { r.release() } catch (_: Throwable) {}
        try { file?.delete() } catch (_: Throwable) {}
        file = null
    }
}
