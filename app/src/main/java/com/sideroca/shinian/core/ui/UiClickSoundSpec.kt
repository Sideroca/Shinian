package com.sideroca.shinian.core.ui

/** 点击音效角色：普通控件 / 空白区域 / 编辑器光标（点文字/输入框）。 */
enum class UiClickSoundRole { CONTROL, BLANK, CURSOR }

/** 纯 JVM 点击音播放决策输入（不依赖 Android / 文件系统，exists 由调用方注入）。 */
data class UiClickSoundRequest(
    val page: String = "",
    val controlId: String = "",
    val actionId: String = "",
    val role: UiClickSoundRole = UiClickSoundRole.BLANK,
    /** UiControlOverride.clickSound：空=跟随全局；非空=该控件专属音效路径。 */
    val overrideClickSound: String = "",
    /** UiPack.audio：click / click.tap / click.cursor / click.page.<page> / click.action.<id> / click.control.<id> 等。 */
    val audio: Map<String, String> = emptyMap(),
    /** 设置页的全局点击音文件路径（空=默认内置/系统短音）。 */
    val settingsGlobal: String = "",
    /** 设置页的空白点击音路径（空=跟随全局/默认）。 */
    val settingsBlank: String = "",
    /** 设置页的编辑器光标点击音路径（空=跟随空白/全局/默认）。 */
    val settingsCursor: String = "",
    val enabled: Boolean = true
)

/** 解析结果：path=null 表示使用内置/系统默认短音；enabled=false 表示总开关关闭。 */
data class UiClickSoundResolution(
    val path: String?,
    val source: String,
    val enabled: Boolean = true
)

/**
 * 点击音效优先级（纯函数，可单测）：
 * - 控件点击：override.clickSound > audio["click.control.<controlId>"]
 *   > audio["click.action.<actionId>"] > audio["click.page.<page>"]
 *   > 设置全局 > audio["click"]/["click_sound"] > 默认短音
 * - 空白点击：设置空白音 > audio["click.tap"]/["tap"] > 页面默认 > 全局 > 默认
 * - 光标点击：设置光标音 > audio["click.cursor"]/["cursor"] > 空白/ tap > 页面默认 > 全局 > 默认
 * 任何候选路径不存在时自动继续降级，最终保证有默认声音（除非总开关关闭）。
 */
object UiClickSoundSpec {

    fun resolve(
        request: UiClickSoundRequest,
        exists: (String) -> Boolean = { true }
    ): UiClickSoundResolution {
        if (!request.enabled) return UiClickSoundResolution(null, "disabled", enabled = false)
        fun candidate(source: String, raw: String?): UiClickSoundResolution? {
            val p = raw?.trim().orEmpty()
            if (p.isEmpty()) return null
            if (!exists(p)) return null
            return UiClickSoundResolution(p, source, enabled = true)
        }

        val pages = LinkedHashSet<String>()
        val page = request.page.trim()
        if (page.isNotEmpty()) {
            pages.add(page)
            if (page.contains('.')) pages.add(page.substringBefore('.'))
        }
        val pageChoices = pages.flatMap { p ->
            listOf(
                "audio.click.page.$p" to request.audio["click.page.$p"]
            )
        }
        val globalChoices = listOf(
            "settings.global" to request.settingsGlobal,
            "audio.click" to (request.audio["click"]?.takeIf { it.isNotBlank() }
                ?: request.audio["click_sound"])
        )

        val ordered: List<Pair<String, String?>> = when (request.role) {
            UiClickSoundRole.CONTROL -> {
                val id = request.controlId.trim()
                val aid = request.actionId.trim()
                buildList {
                    add("override" to request.overrideClickSound)
                    if (id.isNotEmpty()) add("audio.click.control.$id" to request.audio["click.control.$id"])
                    if (aid.isNotEmpty()) add("audio.click.action.$aid" to request.audio["click.action.$aid"])
                    addAll(pageChoices)
                    addAll(globalChoices)
                }
            }
            UiClickSoundRole.BLANK -> {
                buildList {
                    add("settings.blank" to request.settingsBlank)
                    add("audio.click.tap" to (request.audio["click.tap"]?.takeIf { it.isNotBlank() }
                        ?: request.audio["tap"]))
                    addAll(pageChoices)
                    addAll(globalChoices)
                }
            }
            UiClickSoundRole.CURSOR -> {
                buildList {
                    add("settings.cursor" to request.settingsCursor)
                    add("audio.click.cursor" to (request.audio["click.cursor"]?.takeIf { it.isNotBlank() }
                        ?: request.audio["cursor"]))
                    add("settings.blank" to request.settingsBlank)
                    add("audio.click.tap" to (request.audio["click.tap"]?.takeIf { it.isNotBlank() }
                        ?: request.audio["tap"]))
                    addAll(pageChoices)
                    addAll(globalChoices)
                }
            }
        }
        for ((source, raw) in ordered) {
            candidate(source, raw)?.let { return it }
        }
        return UiClickSoundResolution(null, "default", enabled = true)
    }
}

/** 点击手势判定（纯 JVM）：单指、位移未超阈值、时长未到长按，才算一次真正点击。 */
object ClickGestureRules {
    /** 与 App 内长按选区/媒体卡片阈值对齐（300ms）。 */
    const val MAX_CLICK_DURATION_MS = 300L

    fun isClick(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long,
        touchSlopPx: Float,
        maxPointerCount: Int = 1
    ): Boolean {
        if (maxPointerCount > 1) return false
        if (durationMs < 0L || durationMs > MAX_CLICK_DURATION_MS) return false
        val dx = endX - startX
        val dy = endY - startY
        val slop = touchSlopPx.coerceAtLeast(0f)
        return dx * dx + dy * dy <= slop * slop
    }
}
