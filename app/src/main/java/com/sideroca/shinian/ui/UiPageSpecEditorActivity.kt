package com.sideroca.shinian.ui

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiPageValidator
import com.sideroca.shinian.core.ui.UiTabSpec
import org.json.JSONObject

/** 设置页 PageSpec 结构编辑器：重排顶层分组、折叠开关、顶层分组↔标签页、JSON 导入、校验与布局预览。 */
class UiPageSpecEditorActivity : AppCompatActivity() {
    private var spec: UiPageSpec = SettingsPageSpec.default()
    private var currentPage = "look"
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var treeHost: LinearLayout
    private lateinit var previewHost: LinearLayout
    private var previewVisible = false
    private var previewBuilt = false

    private fun pageName(page: String): String = when (page) {
        "look" -> "设置页"
        "lab" -> "实验室"
        "custom_home" -> "自定义主题"
        "theme_mix" -> "主题混搭"
        else -> page
    }

    private fun defaultSpecFor(page: String): UiPageSpec = when (page) {
        "look" -> SettingsPageSpec.default()
        "lab" -> LabPageSpec.default()
        "custom_home" -> CustomHomePageSpec.default()
        "theme_mix" -> ThemeMixPageSpec.default()
        else -> UiPageSpec(pageId = page)
    }

    private fun refreshHeader() {
        titleView.text = "页面结构 · ${pageName(currentPage)}"
        subtitleView.text = "这里改的是 PageSpec 页面树（写进 UiPack.pages.${currentPage}）；改坏可恢复默认。"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        spec = UiControlRuntime.loadPageSpec(this, currentPage, defaultSpecFor(currentPage))

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(16f), dp(16f), dp(40f))
            setBackgroundColor(Settings.paperColor("note"))
        }
        scroll.addView(root)
        titleView = TextView(this).apply {
            text = ""
            textSize = 20f
            setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cInk))
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
        }
        root.addView(titleView)
        subtitleView = TextView(this).apply {
            text = ""
            textSize = 12f
            setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cSub))
            setPadding(0, dp(6f), 0, dp(10f))
        }
        root.addView(subtitleView)
        refreshHeader()
        val pageRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("look" to "设置页", "lab" to "实验室", "custom_home" to "自定义主题", "theme_mix" to "主题混搭").forEach { (id, label) ->
            pageRow.addView(btn(label) {
                if (currentPage != id) {
                    currentPage = id
                    spec = UiControlRuntime.loadPageSpec(this, currentPage, defaultSpecFor(currentPage))
                    previewBuilt = false
                    refreshHeader()
                    rebuild()
                }
            }, weight())
        }
        root.addView(pageRow)

        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolbar.addView(btn("保存应用") {
            UiControlRuntime.backupPack(this)
            UiControlRuntime.savePageSpec(this, spec)
            toast("已保存，返回对应页面生效")
            finish()
        }, weight())
        toolbar.addView(btn("恢复默认") {
            UiControlRuntime.backupPack(this)
            UiControlRuntime.resetPageSpec(this, currentPage)
            spec = defaultSpecFor(currentPage)
            previewBuilt = false
            rebuild()
            toast("已恢复默认${pageName(currentPage)}结构")
        }, weight())
        toolbar.addView(btn("编辑 JSON") { editJson() }, weight())
        root.addView(toolbar)

        val toolbar2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolbar2.addView(btn("校验结构") { showValidation() }, weight())
        toolbar2.addView(btn("预览") {
            previewVisible = !previewVisible
            previewBuilt = false
            rebuild()
        }, weight())
        toolbar2.addView(btn("顶层→标签页") { convertRootToTabs() }, weight())
        toolbar2.addView(btn("标签页→单列") { convertTabsToColumn() }, weight())
        root.addView(toolbar2)

        treeHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(treeHost)
        previewHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(previewHost)
        setContentView(scroll)
        rebuild()
    }

    private fun rootChildren(): List<UiNode> = when (val r = spec.root) {
        is UiNode.Column -> r.children
        is UiNode.Tabs -> listOf(r)
        else -> listOf(r)
    }

    private fun setRootChildren(list: List<UiNode>) {
        spec = when (val r = spec.root) {
            is UiNode.Column -> spec.copy(root = r.copy(children = list))
            else -> spec.copy(root = UiNode.Column(children = list))
        }
    }

    private fun rebuild() {
        treeHost.removeAllViews()
        previewHost.removeAllViews()
        val children = rootChildren()
        if (children.isEmpty()) {
            treeHost.addView(hint("页面树为空"))
        } else {
            children.forEachIndexed { i, node -> treeHost.addView(nodeRow(node, i, children.size)) }
        }
        if (previewVisible) {
            treeHost.addView(hint("布局预览（占位，不执行动作）："))
            if (!previewBuilt) {
                previewBuilt = true
                try {
                    val renderer = UiPageSpecRenderer(
                        this, UiActionRegistry(),
                        slotProvider = { slotId, _ ->
                            TextView(this).apply {
                                text = "［${slotId}］"
                                textSize = 11f
                                setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cSub))
                                setPadding(dp(6f), dp(5f), dp(6f), dp(5f))
                            }
                        },
                        theme = shinianUiThemeTokens()
                    )
                    val preview = renderer.render(spec)
                    val pv = ScrollView(this).apply { addView(preview) }
                    previewHost.addView(pv, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(360f)
                    ))
                } catch (t: Throwable) {
                    previewHost.addView(hint("预览失败：${t.message}"))
                }
            }
        }
    }

    private fun nodeRow(node: UiNode, index: Int, total: Int): LinearLayout {
        val title = when (node) {
            is UiNode.Section -> "Section · ${node.title}  (${node.children.size} 项)"
            is UiNode.Tabs -> "Tabs · ${node.tabs.size} 个标签页"
            is UiNode.ActionRef -> "ActionRef · ${node.label}"
            is UiNode.NativeSlot -> "NativeSlot · ${node.slotId}"
            is UiNode.Slider -> "Slider · ${node.label}"
            is UiNode.Switch -> "Switch · ${node.label}"
            is UiNode.Text -> "Text · ${node.text.take(20)}"
            is UiNode.Grid -> "Grid · ${node.columns} 列 / ${node.children.size} 项"
            is UiNode.Row -> "Row · ${node.children.size} 项"
            is UiNode.Card -> "Card · ${node.title}"
            is UiNode.Repeat -> "Repeat · ${node.templateId} × ${node.count}"
            is UiNode.Condition -> "Condition · ${node.actionId.ifBlank { "?" }}"
            is UiNode.SearchField -> "SearchField · ${node.hint}"
            is UiNode.InputField -> "InputField · ${node.label.ifBlank { node.id }}"
            is UiNode.ChoiceList -> "ChoiceList · ${node.label.ifBlank { node.id }}（${node.items.size} 项）"
            is UiNode.Stack -> "Stack · ${node.children.size} 项"
            is UiNode.Free -> "Free · ${node.children.size} 项"
            is UiNode.Styled -> "Styled · ${node.children.size} 项"
            is UiNode.ControlRef -> "ControlRef · ${node.controlId}"
            is UiNode.Column -> "Column · ${node.children.size} 项"
            is UiNode.Spacer -> "Spacer"
            is UiNode.Divider -> "Divider"
            is UiNode.Unknown -> "未知节点 · ${node.type}"
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
        }
        row.addView(TextView(this).apply {
            text = title
            textSize = 13f
            setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cInk))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(small("↑") {
            if (index > 0) {
                val list = rootChildren().toMutableList()
                val t = list[index - 1]; list[index - 1] = list[index]; list[index] = t
                setRootChildren(list)
                rebuild()
            }
        })
        row.addView(small("↓") {
            val list = rootChildren().toMutableList()
            if (index < total - 1) {
                val t = list[index + 1]; list[index + 1] = list[index]; list[index] = t
                setRootChildren(list)
                rebuild()
            }
        })
        if (node is UiNode.Section) {
            row.addView(small(if (node.defaultOpen) "折叠" else "展开") {
                val list = rootChildren().toMutableList()
                list[index] = node.copy(collapsible = true, defaultOpen = !node.defaultOpen)
                setRootChildren(list)
                rebuild()
            })
        }
        return row
    }

    private fun convertRootToTabs() {
        val list = rootChildren()
        if (list.isEmpty()) return
        if (spec.root is UiNode.Tabs) {
            toast("已经是标签页结构")
            return
        }
        val tabs = ArrayList<UiTabSpec>()
        for (n in list) {
            when (n) {
                is UiNode.Section -> tabs.add(UiTabSpec(id = n.id.ifBlank { n.title }, label = n.title.ifBlank { "标签" }, children = n.children))
                else -> tabs.add(UiTabSpec(id = "tab_${tabs.size}", label = "标签 ${tabs.size}", children = listOf(n)))
            }
        }
        spec = spec.copy(root = UiNode.Tabs(id = "look.tabs", tabs = tabs))
        rebuild()
    }

    private fun convertTabsToColumn() {
        val root = spec.root
        if (root !is UiNode.Tabs) {
            toast("当前不是标签页结构")
            return
        }
        val sections = root.tabs.map { t ->
            UiNode.Section(id = t.id, title = t.label, collapsible = true, defaultOpen = true, children = t.children)
        }
        spec = spec.copy(root = UiNode.Column(children = sections))
        rebuild()
    }

    private fun showValidation() {
        val issues = UiPageValidator.validate(spec)
        if (issues.isEmpty()) {
            toast("结构校验通过：没有发现错误或警告")
            return
        }
        val msg = issues.joinToString("\n") { "${it.severity.uppercase()} ${it.path}：${it.message}" }
        AlertDialog.Builder(this)
            .setTitle("结构校验（${issues.size} 条）")
            .setMessage(msg)
            .setPositiveButton("知道了", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@UiPageSpecEditorActivity, it) }
    }

    private fun editJson() {
        val input = EditText(this).apply {
            setText(spec.toJson().toString(2))
            textSize = 11.5f
            typeface = android.graphics.Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cInk))
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        }
        val sv = ScrollView(this).apply { addView(input) }
        AlertDialog.Builder(this)
            .setTitle("PageSpec JSON（pages.look）")
            .setView(sv)
            .setPositiveButton("应用") { _, _ ->
                try {
                    val parsed = UiPageSpec.fromJson(JSONObject(input.text?.toString().orEmpty()))
                    val normalized = if (parsed.pageId.isBlank()) parsed.copy(pageId = "look") else parsed
                    val issues = UiPageValidator.validate(normalized)
                    val errs = issues.filter { it.severity == "error" }
                    if (errs.isNotEmpty()) {
                        toast("有错误，未应用：" + errs.first().message)
                    } else {
                        spec = normalized
                        rebuild()
                        toast("已应用 JSON" + if (issues.isEmpty()) "" else "（${issues.size} 条警告）")
                    }
                } catch (t: Throwable) {
                    toast("JSON 格式错误：${t.message}")
                }
            }
            .setNegativeButton("取消", null)
            .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this@UiPageSpecEditorActivity, it) }
    }

    private fun btn(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 12.5f
        setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cInk))
        setPadding(dp(6f), dp(10f), dp(6f), dp(10f))
        setBackgroundColor(android.graphics.Color.argb(24, 0, 0, 0))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun small(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 11.5f
        gravity = Gravity.CENTER
        setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
        setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cInk))
        setBackgroundColor(android.graphics.Color.argb(20, 0, 0, 0))
        isClickable = true
        setOnClickListener { onClick() }
    }.also {
        it.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4f) }
    }

    private fun hint(msg: String): TextView = TextView(this).apply {
        text = msg
        textSize = 11.5f
        setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cSub))
        setPadding(0, dp(8f), 0, dp(4f))
    }

    private fun weight() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
        marginEnd = dp(4f)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density).toInt()
}
