package com.sideroca.shinian.editor.ai

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
    private val onInsertReply: (String) -> Unit
) {
    private val client = AiHttpClient()
    private val main = Handler(Looper.getMainLooper())
    private var config: AiProviderConfig = AiSettingsStore.load(activity)
    private val history = ArrayList<AiMessage>()
    private var handle: AiHttpClient.RequestHandle? = null
    private var assistantBuffer = StringBuilder()
    private var lastAssistant = ""
    private var sending = false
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
    private fun cardBg() = EditorUiKit.color(activity, R.attr.cCard, 0xFFF7F4EC.toInt())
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

        val dlg = Dialog(activity)
        dlg.setContentView(root)
        dlg.setCanceledOnTouchOutside(true)
        dlg.setOnDismissListener {
            handle?.cancel()
            handle = null
            sending = false
        }
        dlg.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setLayout(
                (activity.resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (activity.resources.displayMetrics.heightPixels * 0.78f).toInt()
            )
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog = dlg
        dlg.show()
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
        addUserBubble(text)
        history.add(AiMessage("user", text))
        assistantBuffer = StringBuilder()
        val pair = addAssistantBubble("思考中…", attachActions = false)
        activeBlock = pair.first
        activeBubble = pair.second
        setSendingUi(true)
        val ctx = noteContextProvider().take(6000)
        val sys = config.systemPrompt.ifBlank {
            "你是拾念笔记 App 的 AI 助手。根据用户当前笔记内容协助写作、整理与排版建议；回答简洁实用，不编造未提供的内容。"
        }
        val messages = ArrayList<AiMessage>()
        messages.add(AiMessage("system", sys))
        if (ctx.isNotBlank()) messages.add(AiMessage("system", "当前笔记内容（供参考）：\n$ctx"))
        messages.addAll(history.takeLast(12))
        handle = client.stream(
            config = config,
            messages = messages,
            onDelta = { delta ->
                assistantBuffer.append(delta)
                main.post {
                    activeBubble?.text = assistantBuffer.toString() + "▍"
                    scrollToBottom()
                }
            },
            onDone = { err ->
                main.post {
                    setSendingUi(false)
                    handle = null
                    val bubble = activeBubble
                    val block = activeBlock
                    if (bubble != null && err != null) {
                        val partial = assistantBuffer.toString()
                        bubble.text = if (partial.isBlank()) "请求失败：${err.message ?: "未知错误"}"
                        else partial + "\n\n[错误] ${err.message ?: "请求失败"}"
                        attachActions(block ?: messagesBox, bubble)
                    } else if (bubble != null) {
                        val reply = assistantBuffer.toString()
                        lastAssistant = reply
                        bubble.text = reply.ifBlank { "（空回复）" }
                        if (reply.isNotBlank()) {
                            history.add(AiMessage("assistant", reply))
                            attachActions(block ?: messagesBox, bubble)
                        }
                    }
                    activeBubble = null
                    activeBlock = null
                    scrollToBottom()
                }
            }
        )
    }
}
