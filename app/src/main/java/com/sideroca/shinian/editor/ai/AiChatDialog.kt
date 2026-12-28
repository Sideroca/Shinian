package com.sideroca.shinian.editor.ai

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.sideroca.shinian.core.ai.AiHttpClient
import com.sideroca.shinian.core.ai.AiMessage
import com.sideroca.shinian.core.ai.AiProviderConfig

/**
 * 笔记内轻量 AI 输入框：
 * - 当前笔记标题/正文 + 最近对话作为上下文；
 * - 多厂商配置走 AiProviderSettingsDialog；
 * - 流式回复显示在面板内，可一键把回复插入光标处；
 * - 不依赖 RikkaHub；网络请求在后台线程，UI 回调切回主线程。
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
    private lateinit var output: TextView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button

    fun show() {
        if (!AiSettingsStore.isConfigured(config)) {
            AiProviderSettingsDialog.show(activity, config) { newCfg ->
                config = newCfg
                show()
            }
            return
        }
        val d = activity.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            setBackgroundColor(0xFFFBF8F0.toInt())
        }
        val top = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(activity).apply {
            text = "拾念 AI"
            textSize = 16f
            setTextColor(0xFF26231F.toInt())
        }
        val settingsBtn = Button(activity).apply {
            text = "厂商设置"
            textSize = 12f
            setOnClickListener {
                AiProviderSettingsDialog.show(activity, config) { newCfg ->
                    config = newCfg
                    output.append("\n（已切换模型：${newCfg.model}）\n")
                }
            }
        }
        val insertBtn = Button(activity).apply {
            text = "插入回复"
            textSize = 12f
            setOnClickListener {
                if (lastAssistant.isNotBlank()) {
                    onInsertReply(lastAssistant.trim())
                    dialog?.dismiss()
                }
            }
        }
        top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(settingsBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        top.addView(insertBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(top)
        output = TextView(activity).apply {
            textSize = 14f
            setTextColor(0xFF26231F.toInt())
            setTextIsSelectable(true)
            setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            text = "模型：${config.model}\n"
        }
        val scroll = ScrollView(activity).apply {
            addView(output)
            setPadding(0, dp(4f), 0, dp(4f))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(activity).apply {
            hint = "给 AI 发指令…"
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
        }
        sendBtn = Button(activity).apply {
            text = "发送"
            setOnClickListener { sendOrStop() }
        }
        bottom.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(sendBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bottom)

        val dlg = Dialog(activity)
        dlg.setContentView(root)
        dlg.setCanceledOnTouchOutside(true)
        dlg.setOnDismissListener {
            handle?.cancel()
            handle = null
            sending = false
        }
        dlg.window?.let { w ->
            w.setLayout((activity.resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (activity.resources.displayMetrics.heightPixels * 0.72f).toInt())
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog = dlg
        dlg.show()
    }

    private fun scrollOutputToBottom() {
        (output.parent?.parent as? ScrollView)?.post { (output.parent?.parent as? ScrollView)?.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun sendOrStop() {
        if (sending) {
            handle?.cancel()
            handle = null
            sending = false
            sendBtn.text = "发送"
            return
        }
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        input.setText("")
        output.append("\n你：$text\nAI：")
        history.add(AiMessage("user", text))
        assistantBuffer = StringBuilder()
        sending = true
        sendBtn.text = "停止"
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
                    output.append(delta)
                    scrollOutputToBottom()
                }
            },
            onDone = { err ->
                main.post {
                    sending = false
                    handle = null
                    sendBtn.text = "发送"
                    if (err != null) {
                        output.append("\n[错误] ${err.message ?: "请求失败"}\n")
                    } else {
                        val reply = assistantBuffer.toString()
                        lastAssistant = reply
                        if (reply.isBlank()) output.append("（空回复）")
                        history.add(AiMessage("assistant", reply))
                        output.append("\n")
                    }
                    scrollOutputToBottom()
                }
            }
        )
    }
}
