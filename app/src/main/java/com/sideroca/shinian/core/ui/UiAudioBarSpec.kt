package com.sideroca.shinian.core.ui

import org.json.JSONObject

/** 音频条可配色的 5 个部位。 */
enum class AudioBarSlot(val key: String, val displayName: String, val defaultSource: String) {
    BG("bg", "底色", AudioBarColorResolver.SOURCE_ACCENT),
    BORDER("border", "边框", AudioBarColorResolver.SOURCE_ACCENT),
    PLAY("play", "播放钮", AudioBarColorResolver.SOURCE_ACCENT),
    TEXT("text", "文字", AudioBarColorResolver.SOURCE_TEXT),
    PROGRESS("progress", "进度", AudioBarColorResolver.SOURCE_ACCENT)
}

/**
 * 音频条配色规格（纯 JVM；可被 Settings / 主题 / UiPack.theme.audioBar 共用）。
 *
 * 每个槽位可以是：
 * - `accent`：跟随主题强调色（默认）；
 * - `paper`：跟随页面/纸张主题色；
 * - `text`：跟随正文文字色（文字槽默认）；
 * - `#RRGGBB` / `#AARRGGBB`：显式颜色。
 *
 * 默认值与旧版视觉逐值一致（旧数据没有该字段时零变化）。
 */
data class UiAudioBarSpec(
    val bg: String = AudioBarColorResolver.SOURCE_ACCENT,
    val border: String = AudioBarColorResolver.SOURCE_ACCENT,
    val play: String = AudioBarColorResolver.SOURCE_ACCENT,
    val text: String = AudioBarColorResolver.SOURCE_TEXT,
    val progress: String = AudioBarColorResolver.SOURCE_ACCENT
) {
    fun sourceOf(slot: AudioBarSlot): String = when (slot) {
        AudioBarSlot.BG -> bg
        AudioBarSlot.BORDER -> border
        AudioBarSlot.PLAY -> play
        AudioBarSlot.TEXT -> text
        AudioBarSlot.PROGRESS -> progress
    }

    fun with(slot: AudioBarSlot, source: String): UiAudioBarSpec = when (slot) {
        AudioBarSlot.BG -> copy(bg = source)
        AudioBarSlot.BORDER -> copy(border = source)
        AudioBarSlot.PLAY -> copy(play = source)
        AudioBarSlot.TEXT -> copy(text = source)
        AudioBarSlot.PROGRESS -> copy(progress = source)
    }

    fun normalized(): UiAudioBarSpec = UiAudioBarSpec(
        bg = AudioBarColorResolver.normalizeSource(bg, AudioBarSlot.BG.defaultSource),
        border = AudioBarColorResolver.normalizeSource(border, AudioBarSlot.BORDER.defaultSource),
        play = AudioBarColorResolver.normalizeSource(play, AudioBarSlot.PLAY.defaultSource),
        text = AudioBarColorResolver.normalizeSource(text, AudioBarSlot.TEXT.defaultSource),
        progress = AudioBarColorResolver.normalizeSource(progress, AudioBarSlot.PROGRESS.defaultSource)
    )

    val isDefault: Boolean get() = normalized() == DEFAULT

    fun toJson(): JSONObject = JSONObject().apply {
        val n = normalized()
        for (slot in AudioBarSlot.values()) put(slot.key, n.sourceOf(slot))
    }

    companion object {
        val DEFAULT = UiAudioBarSpec()

        /** 旧 JSON 没有 audioBar 字段 → 返回 null（调用方用 DEFAULT，旧数据零变化）。 */
        fun fromJson(o: JSONObject?): UiAudioBarSpec? {
            if (o == null) return null
            var spec = DEFAULT
            var any = false
            for (slot in AudioBarSlot.values()) {
                if (!o.has(slot.key) || o.isNull(slot.key)) continue
                val raw = o.optString(slot.key, "")
                if (raw.isBlank()) continue
                spec = spec.with(slot, raw)
                any = true
            }
            return if (any) spec.normalized() else null
        }
    }
}

/** 解析后的音频条最终绘制色（含各部位既定透明度，默认与旧实现逐值相同）。 */
data class AudioBarColors(
    val bgIdle: Int,
    val bgPlaying: Int,
    val borderIdle: Int,
    val borderPlaying: Int,
    val playButton: Int,
    val playIcon: Int,
    val title: Int,
    val time: Int,
    val progressTrack: Int,
    val progressFill: Int
) {
    fun representative(slot: AudioBarSlot): Int = when (slot) {
        AudioBarSlot.BG -> bgPlaying
        AudioBarSlot.BORDER -> borderPlaying
        AudioBarSlot.PLAY -> playButton
        AudioBarSlot.TEXT -> title
        AudioBarSlot.PROGRESS -> progressFill
    }

    companion object {
        fun defaultFor(accent: Int, paper: Int, text: Int): AudioBarColors =
            AudioBarColorResolver.resolve(UiAudioBarSpec.DEFAULT, accent, paper, text)
    }
}

/** 音频条颜色解析/默认值（纯 JVM；无 Android 依赖）。 */
object AudioBarColorResolver {
    const val SOURCE_ACCENT = "accent"
    const val SOURCE_PAPER = "paper"
    const val SOURCE_TEXT = "text"

    // 旧 EditorPageRenderer.drawAudioBar 的既定透明度（ARGB alpha 0..255）。
    const val ALPHA_BG_IDLE = 20
    const val ALPHA_BG_PLAYING = 34
    const val ALPHA_BORDER_IDLE = 75
    const val ALPHA_BORDER_PLAYING = 150
    const val ALPHA_PLAY_BUTTON = 220
    const val ALPHA_TIME = 150
    const val ALPHA_PROGRESS_TRACK = 45
    const val ALPHA_PROGRESS_FILL = 210

    private val accentAliases = setOf("accent", "theme_accent", "themeaccent", "强调色", "主题强调色")
    private val paperAliases = setOf("paper", "page", "theme_bg", "bg", "纸张", "页面", "纸色")
    private val textAliases = setOf("text", "ink", "文字", "正文", "字色")

    private data class Resolved(val argb: Int, val explicit: Boolean)

    fun isValidSource(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return false
        if (canonicalNamed(t) != null) return true
        return parseColor(t) != null
    }

    /** 把用户/AI 文本归一到 accent / paper / text / #AARRGGBB；无效则回落 defaultSource。 */
    fun normalizeSource(raw: String, defaultSource: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return defaultSource
        canonicalNamed(t)?.let { return it }
        parseColor(t)?.let { return String.format("#%08X", it) }
        return defaultSource
    }

    fun sourceLabel(raw: String): String {
        val t = raw.trim()
        canonicalNamed(t)?.let { named ->
            return when (named) {
                SOURCE_ACCENT -> "跟随主题强调色"
                SOURCE_PAPER -> "跟随页面/纸张"
                SOURCE_TEXT -> "跟随文字色"
                else -> named
            }
        }
        parseColor(t)?.let { return String.format("自定义 #%08X", it) }
        return "无效来源（按默认处理）"
    }

    fun resolve(spec: UiAudioBarSpec, accent: Int, paper: Int, text: Int): AudioBarColors {
        val n = spec.normalized()
        val bg = resolveSource(n.bg, accent, paper, text, accent)
        val border = resolveSource(n.border, accent, paper, text, accent)
        val play = resolveSource(n.play, accent, paper, text, accent)
        val textSrc = resolveSource(n.text, accent, paper, text, text)
        val progress = resolveSource(n.progress, accent, paper, text, accent)

        val bgBase = bg.argb
        val borderBase = border.argb
        val playBase = play.argb
        val progressBase = progress.argb

        return AudioBarColors(
            bgIdle = tint(bg, ALPHA_BG_IDLE),
            bgPlaying = tint(bg, ALPHA_BG_PLAYING),
            borderIdle = tint(border, ALPHA_BORDER_IDLE),
            borderPlaying = tint(border, ALPHA_BORDER_PLAYING),
            playButton = tint(play, ALPHA_PLAY_BUTTON),
            playIcon = contrastOn(playBase),
            title = textSrc.argb,
            time = tint(textSrc, ALPHA_TIME),
            progressTrack = tint(progress, ALPHA_PROGRESS_TRACK),
            progressFill = tint(progress, ALPHA_PROGRESS_FILL)
        )
    }

    private fun resolveSource(
        raw: String,
        accent: Int,
        paper: Int,
        text: Int,
        fallback: Int
    ): Resolved {
        return when (canonicalNamed(raw)) {
            SOURCE_ACCENT -> Resolved(accent, false)
            SOURCE_PAPER -> Resolved(paper, false)
            SOURCE_TEXT -> Resolved(text, false)
            else -> parseColor(raw)?.let { Resolved(it, true) } ?: Resolved(fallback, false)
        }
    }

    private fun canonicalNamed(raw: String): String? {
        val k = raw.trim().lowercase()
        return when {
            k in accentAliases -> SOURCE_ACCENT
            k in paperAliases -> SOURCE_PAPER
            k in textAliases -> SOURCE_TEXT
            else -> null
        }
    }

    /** 解析 #RGB/#RGBA/#RRGGBB/#AARRGGBB 或 6/8 位十六进制；不依赖 Android Color。 */
    fun parseColor(raw: String): Int? {
        var t = raw.trim()
        if (t.isEmpty()) return null
        if (t.startsWith("0x", true)) t = t.substring(2)
        if (t.startsWith("#")) t = t.substring(1)
        return try {
            when (t.length) {
                3 -> {
                    val r = t[0].digitToInt(16) * 17
                    val g = t[1].digitToInt(16) * 17
                    val b = t[2].digitToInt(16) * 17
                    (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                4 -> {
                    val a = t[0].digitToInt(16) * 17
                    val r = t[1].digitToInt(16) * 17
                    val g = t[2].digitToInt(16) * 17
                    val b = t[3].digitToInt(16) * 17
                    (a shl 24) or (r shl 16) or (g shl 8) or b
                }
                6 -> (0xFF000000L or t.toLong(16)).toInt()
                8 -> t.toLong(16).toInt()
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun tint(src: Resolved, factor: Int): Int {
        val base = src.argb
        val alpha = if (src.explicit) {
            val srcA = (base ushr 24) and 0xFF
            (srcA * factor.coerceIn(0, 255)) / 255
        } else {
            factor.coerceIn(0, 255)
        }
        return (base and 0x00FFFFFF) or (alpha shl 24)
    }

    private fun contrastOn(bg: Int): Int {
        val r = (bg shr 16) and 0xFF
        val g = (bg shr 8) and 0xFF
        val b = bg and 0xFF
        val y = (r * 299 + g * 587 + b * 114) / 1000
        return if (y >= 160) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
    }
}
