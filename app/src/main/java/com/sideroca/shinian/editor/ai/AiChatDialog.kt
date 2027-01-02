package com.sideroca.shinian.editor.ai

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.sideroca.shinian.R
import com.sideroca.shinian.core.ai.AiHttpClient
import com.sideroca.shinian.core.ai.AiMessage
import com.sideroca.shinian.core.ai.AiProviderConfig
import com.sideroca.shinian.core.ai.AiToolCall
import com.sideroca.shinian.core.ai.ProviderPresets
import com.sideroca.shinian.editor.ui.EditorUiKit

/**
 * 笔记内 AI 聊天卡片：
 * - 当前笔记标题/正文作为上下文，多厂商配置走 AiProviderSettingsDialog；
 * - 气泡式对话、流式回复、可复制；每条完成回复下方有「插入到笔记」按钮，
 *   把整条回复写入正文当前光标位置（不是只插入最后一句）；
 * - 网络请求后台线程，UI 回调切回主线程。
 */
class AiChatDialog(
    private val activity: Activity,
    private val noteContextProvider: () -> String,
    private val onInsertReply: (String) -> Unit,
    /** 当前选中内容（供 AI 观察选区；空串 = 无选区）。 */
    private val selectionContextProvider: () -> String = { "" },
    /** 本地工具执行器（工具名 + JSON 参数 -> JSON 结果字符串）；null 时不向模型暴露工具。 */
    private val onToolCall: ((String, String) -> String)? = null,
    /** 当前画面截图提供器（视觉观察）；null = 不支持截图。 */
    private val screenshotProvider: (() -> Bitmap?)? = null
) {
    private val client = AiHttpClient()
    private val main = Handler(Looper.getMainLooper())
    private var config: AiProviderConfig = AiSettingsStore.load(activity)
    private val history = ArrayList<AiMessage>()
    private var handle: AiHttpClient.RequestHandle? = null
    private var assistantBuffer = StringBuilder()
    private var lastAssistant = ""
    private var sending = false
    private var attachScreenshot = false
    private lateinit var screenshotBtn: TextView
    private var dialog: Dialog? = null

    private lateinit var scrollView: ScrollView
    private lateinit var messagesBox: LinearLayout
    private lateinit var input: EditText
    private lateinit var sendBtn: TextView
    private lateinit var modelChip: TextView
    private var activeBubble: TextView? = null
    private var activeBlock: LinearLayout? = null

    private val density get() = activity.resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun withAlpha(color: Int, pct: Int): Int {
        val a = (Color.alpha(color) * pct.coerceIn(0, 100) / 100f).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (a shl 24)
    }
    private fun roundBg(fill: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(fill)
            if (stroke != null) setStroke((strokeDp * density).toInt().coerceAtLeast(1), stroke)
        }

    private fun ink() = EditorUiKit.ink(activity)
    private fun sub() = EditorUiKit.sub(activity)
    private fun accent() = EditorUiKit.accent(activity)
    private fun cardBg() = EditorUiKit.color(activity, R.attr.cCard, 0xFFF6F7F4.toInt())
    private fun surfaceBg() = EditorUiKit.panel(activity)
    private fun stroke() = EditorUiKit.cardStroke(activity)

    private fun modelSummary(): String {
        val p = ProviderPresets.byId(config.providerId ?: "custom")?.label ?: "自定义"
        val m = config.model.trim().ifEmpty { "未选模型" }
        return "$p · $m"
    }

    fun show() {
        if (!AiSettingsStore.isConfigured(config)) {
            AiProviderSettingsDialog.show(activity, config) { newCfg ->
                config = newCfg
                show()
            }
            return
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(surfaceBg(), 20f, withAlpha(stroke(), 85), 1f)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            elevation = dp(8f).toFloat()
        }

        // ── 顶部：标题 + 当前模型 + 设置 ──
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleBox.addView(TextView(activity).apply {
            text = "拾念 AI"
            textSize = 18f
            typeface = Typeface.create("serif", Typeface.BOLD)
            setTextColor(ink())
            includeFontPadding = false
        })
        modelChip = TextView(activity).apply {
            text = modelSummary()
            textSize = 11.5f
            setTextColor(withAlpha(sub(), 92))
            includeFontPadding = false
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(5f), 0, 0)
        }
        titleBox.addView(modelChip)
        top.addView(titleBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        screenshotBtn = pillButton("📷 画面", false) {
            attachScreenshot = !attachScreenshot
            screenshotBtn.text = if (attachScreenshot) "📷 画面✓" else "📷 画面"
            screenshotBtn.background = if (attachScreenshot) roundBg(accent(), 12f)
            else roundBg(withAlpha(ink(), 7), 12f, withAlpha(stroke(), 80), 1f)
            screenshotBtn.setTextColor(if (attachScreenshot) Color.WHITE else ink())
        }
        top.addView(screenshotBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6f) })
        val settingsBtn = pillButton("⚙ 设置", false) {
            AiProviderSettingsDialog.show(activity, config) { newCfg ->
                config = newCfg
                modelChip.text = modelSummary()
                addSystemHint("已切换模型：${newCfg.model}")
            }
        }
        top.addView(settingsBtn)
        root.addView(top)

        // ── 对话气泡区 ──
        messagesBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2f), dp(4f), dp(2f), dp(8f))
        }
        scrollView = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(messagesBox, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply {
            topMargin = dp(10f)
            bottomMargin = dp(8f)
        })

        addAssistantBubble(
            "你好，我是拾念 AI。\n可以让我改写、提炼、续写或整理当前笔记；回复完成后，点回复下方的「插入到笔记」，会把整条回复写入正文当前光标位置。",
            attachActions = false
        )

        // ── 底部输入区 ──
        val inputRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM or Gravity.CENTER_VERTICAL
            background = roundBg(cardBg(), 18f, withAlpha(stroke(), 90), 1f)
            setPadding(dp(6f), dp(4f), dp(5f), dp(4f))
        }
        input = EditText(activity).apply {
            hint = "给 AI 发指令…"
            textSize = 14f
            setTextColor(ink())
            setHintTextColor(withAlpha(sub(), 70))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            minHeight = dp(40f)
            background = null
            setPadding(dp(8f), dp(8f), dp(6f), dp(8f))
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sendBtn = TextView(activity).apply {
            text = "发送"
            textSize = 13.5f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            background = roundBg(accent(), 14f)
            isClickable = true
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
            setOnClickListener { sendOrStop() }
            com.sideroca.shinian.Touch.press(this, 0.95f)
        }
        inputRow.addView(sendBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)
        ))
        root.addView(inputRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(TextView(activity).apply {
            text = "「插入到笔记」= 把整条 AI 回复写进正文的光标位置，不会覆盖整篇笔记。"
            textSize = 10.5f
            setTextColor(withAlpha(sub(), 75))
            gravity = Gravity.CENTER
            setPadding(dp(2f), dp(7f), dp(2f), 0)
        })

        val dlg = com.sideroca.shinian.ui.PageSpecDialogs.nativeDialog(
            activity, "dialog.ai_chat", root,
            onDismiss = {
                handle?.cancel()
                handle = null
                sending = false
            },
            windowWidth = (activity.resources.displayMetrics.widthPixels * 0.94f).toInt(),
            windowHeight = (activity.resources.displayMetrics.heightPixels * 0.78f).toInt()
        )
        dlg.setCanceledOnTouchOutside(true)
        try {
            dlg.window?.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
            )
            dlg.window?.decorView?.fitsSystemWindows = true
        } catch (_: Throwable) {}
        // 输入法弹起时把底部输入栏滚到可见区（部分 ROM 的 Dialog 不自动滚动）
        input.setOnFocusChangeListener { _, has ->
            if (has) scrollView.postDelayed({ try { scrollView.fullScroll(ScrollView.FOCUS_DOWN) } catch (_: Throwable) {} }, 280L)
        }
        dialog = dlg
    }

    private fun pillButton(label: String, selected: Boolean, onClick: () -> Unit): TextView =
        TextView(activity).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(if (selected) Color.WHITE else ink())
            background = if (selected) roundBg(accent(), 12f)
            else roundBg(withAlpha(ink(), 7), 12f, withAlpha(stroke(), 80), 1f)
            isClickable = true
            setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            setOnClickListener { onClick() }
            com.sideroca.shinian.Touch.press(this, 0.95f)
        }

    private fun addSystemHint(text: String) {
        messagesBox.addView(TextView(activity).apply {
            this.text = text
            textSize = 11.5f
            setTextColor(withAlpha(sub(), 85))
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(8f), dp(8f), dp(2f))
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        scrollToBottom()
    }

    private fun addUserBubble(text: String) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8f), 0, 0)
        }
        val bubble = TextView(activity).apply {
            this.text = text
            textSize = 14f
            setTextColor(ink())
            setLineSpacing(dp(2f).toFloat(), 1f)
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
            background = roundBg(withAlpha(accent(), 18), 16f, withAlpha(accent(), 55), 1f)
            maxWidth = (activity.resources.displayMetrics.widthPixels * 0.76f).toInt()
            setTextIsSelectable(true)
        }
        row.addView(bubble, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        messagesBox.addView(row, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        scrollToBottom()
    }

    private fun addAssistantBubble(text: String, attachActions: Boolean): Pair<LinearLayout, TextView> {
        val block = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, 0)
        }
        val label = TextView(activity).apply {
            this.text = "拾念 AI"
            textSize = 10.5f
            setTextColor(withAlpha(accent(), 90))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            setPadding(dp(4f), 0, 0, dp(4f))
        }
        block.addView(label)
        val bubble = TextView(activity).apply {
            this.text = text
            textSize = 14f
            setTextColor(ink())
            setLineSpacing(dp(2.5f).toFloat(), 1f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = roundBg(withAlpha(cardBg(), 96), 16f, withAlpha(stroke(), 90), 1f)
            maxWidth = (activity.resources.displayMetrics.widthPixels * 0.78f).toInt()
            setTextIsSelectable(true)
        }
        block.addView(bubble, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        messagesBox.addView(block, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        if (attachActions) attachActions(block, bubble)
        scrollToBottom()
        return block to bubble
    }

    /** 完成回复后的操作条：复制 / 插入到笔记。 */
    private fun attachActions(block: LinearLayout, bubble: TextView) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(6f), 0, 0)
        }
        val copy = pillButton("复制", false) {
            try {
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("AI 回复", bubble.text.toString()))
                Toast.makeText(activity, "已复制", Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
            }
        }
        val insert = pillButton("插入到笔记", true) {
            val text = bubble.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                onInsertReply(text)
                dialog?.dismiss()
            }
        }
        row.addView(copy)
        row.addView(insert, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(6f) })
        block.addView(row)
        scrollToBottom()
    }

    private fun scrollToBottom() {
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun setSendingUi(isSending: Boolean) {
        sending = isSending
        sendBtn.text = if (isSending) "停止" else "发送"
        sendBtn.background = roundBg(
            if (isSending) withAlpha(accent(), 55) else accent(), 14f,
            if (isSending) withAlpha(accent(), 80) else null, 1f
        )
        sendBtn.setTextColor(if (isSending) ink() else Color.WHITE)
    }

    private fun bitmapToDataUrl(src: Bitmap): String? {
        return try {
            val maxSide = maxOf(src.width, src.height)
            val scaled = if (maxSide > 1280) {
                val sc = 1280f / maxSide
                Bitmap.createScaledBitmap(src, (src.width * sc).toInt().coerceAtLeast(1), (src.height * sc).toInt().coerceAtLeast(1), true)
            } else src
            val out = java.io.ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            if (scaled !== src) scaled.recycle()
            "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        } catch (_: Throwable) { null }
    }

    private fun toolDefs(): List<Map<String, Any?>>? {
        if (onToolCall == null) return null
        fun fn(name: String, desc: String, props: Map<String, Any?>, required: List<String>) =
            mapOf(
                "type" to "function",
                "function" to mapOf(
                    "name" to name,
                    "description" to desc,
                    "parameters" to mapOf("type" to "object", "properties" to props, "required" to required)
                )
            )
        return listOf(
            fn("insert_text", "在当前笔记光标处插入文字", mapOf("text" to mapOf("type" to "string")), listOf("text")),
            fn("set_title", "修改当前笔记标题", mapOf("text" to mapOf("type" to "string")), listOf("text")),
            fn("invoke_tool", "执行底部面板工具（如 bold/italic/color/cleanup/undo/redo 等）",
                mapOf("tool" to mapOf("type" to "string"), "arg" to mapOf("type" to "string")), listOf("tool")),
            fn("measure_text", "测量一段文字在指定宽度下的行数/高度，便于排魔法报纸版式",
                mapOf(
                    "text" to mapOf("type" to "string"),
                    "width" to mapOf("type" to "number"),
                    "sizeScale" to mapOf("type" to "number"),
                    "bold" to mapOf("type" to "boolean")
                ), listOf("text")),
            fn("newspaper_row", "魔法报纸版式：媒体放左/右侧，标题+正文排另一侧，自动换行/缩字号，下一行换侧即可左右交替",
                mapOf(
                    "side" to mapOf("type" to "string", "enum" to listOf("left", "right")),
                    "media" to mapOf("type" to "string"),
                    "asset" to mapOf("type" to "string"),
                    "widthPct" to mapOf("type" to "number"),
                    "title" to mapOf("type" to "string"),
                    "titleStyle" to mapOf("type" to "object"),
                    "text" to mapOf("type" to "string"),
                    "style" to mapOf("type" to "object"),
                    "maxLines" to mapOf("type" to "integer"),
                    "autoShrink" to mapOf("type" to "boolean")
                ), listOf("media"))
        )
    }

    private fun sendOrStop() {
        if (sending) {
            handle?.cancel()
            handle = null
            setSendingUi(false)
            activeBubble?.let { if (it.text.isBlank()) it.text = "（已停止）" }
            activeBubble = null
            activeBlock = null
            return
        }
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        input.setText("")
        var shotUrl: String? = null
        if (attachScreenshot && screenshotProvider != null) {
            try { screenshotProvider.invoke()?.let { shotUrl = bitmapToDataUrl(it) } } catch (_: Throwable) {}
        }
        addUserBubble(if (shotUrl != null) "$text\n📷 已附当前画面" else text)
        history.add(AiMessage("user", text, images = if (shotUrl != null) listOf(shotUrl!!) else emptyList()))
        setSendingUi(true)
        val ctx = noteContextProvider().take(6000)
        val sys = config.systemPrompt.ifBlank {
            "你是拾念笔记 App 的 AI 助手。根据用户当前笔记内容协助写作、整理与排版建议；回答简洁实用，不编造未提供的内容。需要修改笔记时可调用提供的工具。"
        }
        val messages = ArrayList<AiMessage>()
        messages.add(AiMessage("system", sys))
        if (ctx.isNotBlank()) messages.add(AiMessage("system", "当前笔记内容（供参考）：\n$ctx"))
        val sel = try { selectionContextProvider().trim().take(4000) } catch (_: Throwable) { "" }
        if (sel.isNotEmpty()) messages.add(AiMessage("system", "当前选中内容（用户选区，供参考）：\n$sel"))
        messages.addAll(history.takeLast(12))
        runAssistantRound(messages, 0)
    }

    private fun runAssistantRound(messages: ArrayList<AiMessage>, depth: Int) {
        assistantBuffer = StringBuilder()
        var roundToolCalls: List<AiToolCall> = emptyList()
        val pair = addAssistantBubble(if (depth == 0) "思考中…" else "继续处理…", attachActions = false)
        activeBlock = pair.first
        activeBubble = pair.second
        handle = client.stream(
            config = config,
            messages = messages,
            tools = toolDefs(),
            onToolCalls = { calls -> roundToolCalls = calls },
            onDelta = { delta ->
                assistantBuffer.append(delta)
                main.post {
                    activeBubble?.text = assistantBuffer.toString() + "▍"
                    scrollToBottom()
                }
            },
            onDone = { err ->
                main.post {
                    handle = null
                    val bubble = activeBubble
                    val block = activeBlock
                    val partial = assistantBuffer.toString()
                    if (bubble != null && err != null) {
                        bubble.text = if (partial.isBlank()) "请求失败：${err.message ?: "未知错误"}"
                        else partial + "\n\n[错误] ${err.message ?: "请求失败"}"
                        attachActions(block ?: messagesBox, bubble)
                        setSendingUi(false)
                        activeBubble = null; activeBlock = null
                        scrollToBottom()
                        return@post
                    }
                    if (bubble != null && roundToolCalls.isNotEmpty() && onToolCall != null && depth < 5) {
                        messages.add(AiMessage("assistant", partial, toolCalls = roundToolCalls))
                        val names = ArrayList<String>()
                        for (call in roundToolCalls) {
                            val result = try {
                                onToolCall.invoke(call.name, call.arguments)
                            } catch (t: Throwable) {
                                "{\"ok\":false,\"error\":" + "\"" + (t.message ?: "tool_failed").replace("\"", "'") + "\"}"
                            }
                            names.add(call.name)
                            messages.add(AiMessage("tool", result, toolCallId = call.id, name = call.name))
                        }
                        val shown = if (partial.isNotBlank()) partial + "\n\n" else ""
                        bubble.text = shown + "🔧 已调用工具：" + names.joinToString("、")
                        addSystemHint("工具执行完成，AI 正在继续…")
                        activeBubble = null; activeBlock = null
                        scrollToBottom()
                        runAssistantRound(messages, depth + 1)
                        return@post
                    }
                    setSendingUi(false)
                    if (bubble != null) {
                        val reply = partial
                        lastAssistant = reply
                        bubble.text = reply.ifBlank { "（空回复）" }
                        if (reply.isNotBlank()) {
                            history.add(AiMessage("assistant", reply))
                            attachActions(block ?: messagesBox, bubble)
                        }
                    }
                    activeBubble = null; activeBlock = null
                    scrollToBottom()
                }
            }
        )
    }
}
