package com.sideroca.shinian.ui

import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.R
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiImageFit
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiPageSpecTree
import com.sideroca.shinian.core.ui.UiPageValidator
import com.sideroca.shinian.core.ui.UiShapeStyle
import com.sideroca.shinian.core.ui.UiTabSpec
import org.json.JSONObject
import java.io.File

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
    private val collapsedPaths = mutableSetOf<String>()

    private val pickCardBgImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) applyCardBgMedia(uri, video = false)
    }
    private val pickCardBgVideo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) applyCardBgMedia(uri, video = true)
    }

    private fun pageName(page: String): String = when (page) {
        "look" -> "设置页"
        "lab" -> "实验室"
        "custom_home" -> "自定义主题"
        "theme_mix" -> "主题混搭"
        "card.paper" -> "纸底卡"
        "card.font_size" -> "字号卡"
        "card.bold" -> "加粗卡"
        "card.italic" -> "斜体卡"
        "card.alpha" -> "透明卡"
        "card.quote" -> "引用卡"
        "card.para_gap" -> "段距卡"
        "card.strike" -> "删除线卡"
        "card.shadow" -> "阴影卡"
        "card.underline" -> "下划线卡"
        "card.size_down" -> "缩小卡"
        "card.size_up" -> "放大卡"
        "card.divider" -> "分割线卡"
        "card.indent" -> "缩进卡"
        "card.note.font" -> "字体卡"
        "card.char_spacing" -> "字距卡"
        "card.glyph_defaults" -> "字符默认卡"
        "card.media.resize" -> "媒体面积卡"
        "card.media" -> "媒体操作卡"
        "card.fold_style" -> "折叠样式卡"
        "card.cleanup" -> "清理卡"
        "card.note.appearance" -> "笔记外观卡"
        "card.note.cover_video" -> "封面视频卡"
        "card.note.ambient" -> "氛围音乐卡"
        "card.region_hint" -> "区域框卡"
        "card.note.form" -> "表单卡"
        "card.home.cover" -> "首页封面卡"
        "card.home.card_menu" -> "首页卡片菜单"
        "card.custom_mode.ball" -> "悬浮球卡"
        "card.note.audio" -> "音频卡"
        else -> page
    }

    private fun defaultSpecFor(page: String): UiPageSpec = when (page) {
        "look" -> SettingsPageSpec.default()
        "lab" -> LabPageSpec.default()
        "custom_home" -> CustomHomePageSpec.default()
        "theme_mix" -> ThemeMixPageSpec.default()
        "card.paper" -> com.sideroca.shinian.core.ui.UiCardSpecs.paper(35, 35)
        "card.font_size" -> com.sideroca.shinian.core.ui.UiCardSpecs.fontSize(100, 100, 0)
        "card.bold" -> com.sideroca.shinian.core.ui.UiCardSpecs.bold()
        "card.italic" -> com.sideroca.shinian.core.ui.UiCardSpecs.italic()
        "card.alpha" -> com.sideroca.shinian.core.ui.UiCardSpecs.alpha()
        "card.quote" -> com.sideroca.shinian.core.ui.UiCardSpecs.quote()
        "card.para_gap" -> com.sideroca.shinian.core.ui.UiCardSpecs.paraGap()
        "card.strike" -> com.sideroca.shinian.core.ui.UiCardSpecs.strike()
        "card.shadow" -> com.sideroca.shinian.core.ui.UiCardSpecs.shadow()
        "card.underline" -> com.sideroca.shinian.core.ui.UiCardSpecs.underline()
        "card.size_down" -> com.sideroca.shinian.core.ui.UiCardSpecs.sizeDown()
        "card.size_up" -> com.sideroca.shinian.core.ui.UiCardSpecs.sizeUp()
        "card.divider" -> com.sideroca.shinian.core.ui.UiCardSpecs.divider()
        "card.indent" -> com.sideroca.shinian.core.ui.UiCardSpecs.indent()
        "card.note.font" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.note.font")
        "card.char_spacing" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.char_spacing")
        "card.glyph_defaults" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.glyph_defaults")
        "card.media.resize" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.media.resize")
        "card.media" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.media")
        "card.fold_style" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.fold_style")
        "card.cleanup" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.cleanup")
        "card.note.appearance" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.note.appearance")
        "card.note.cover_video" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.note.cover_video")
        "card.note.ambient" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.note.ambient")
        "card.region_hint" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.region_hint")
        "card.note.form" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.note.form")
        "card.home.cover" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.home.cover")
        "card.home.card_menu" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.home.card_menu")
        "card.custom_mode.ball" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.custom_mode.ball")
        "card.note.audio" -> com.sideroca.shinian.core.ui.UiCardSpecs.nativeShell("card.note.audio")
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
        val cardPages = listOf(
            "card.paper" to "纸底", "card.font_size" to "字号", "card.bold" to "加粗",
            "card.italic" to "斜体", "card.alpha" to "透明", "card.quote" to "引用",
            "card.para_gap" to "段距", "card.strike" to "删除线", "card.shadow" to "阴影",
            "card.underline" to "下划线", "card.size_down" to "缩小", "card.size_up" to "放大",
            "card.divider" to "分割线", "card.indent" to "缩进",
            "card.note.font" to "字体", "card.char_spacing" to "字距", "card.glyph_defaults" to "字符默认",
            "card.media.resize" to "媒体面积", "card.media" to "媒体两页",
            "card.fold_style" to "折叠样式", "card.cleanup" to "清理",
            "card.note.appearance" to "笔记外观", "card.note.cover_video" to "封面视频",
            "card.note.ambient" to "氛围音乐", "card.region_hint" to "区域框",
            "card.note.form" to "表单", "card.home.cover" to "首页封面",
            "card.home.card_menu" to "首页卡片菜单", "card.custom_mode.ball" to "悬浮球",
            "card.note.audio" to "音频"
        )
        for (chunk in cardPages.chunked(4)) {
            val cardPageRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((id, label) in chunk) {
                cardPageRow.addView(btn(label) {
                    if (currentPage != id) {
                        currentPage = id
                        spec = UiControlRuntime.loadPageSpec(this, currentPage, defaultSpecFor(currentPage))
                        previewBuilt = false
                        refreshHeader()
                        rebuild()
                    }
                }, weight())
            }
            root.addView(cardPageRow)
        }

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

        val toolbar3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolbar3.addView(btn("卡片背景媒体…") { showCardBgDialog() }, weight())
        toolbar3.addView(btn("清除卡片背景媒体") { clearCardBgMedia() }, weight())
        root.addView(toolbar3)

        treeHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(treeHost)
        previewHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(previewHost)
        setContentView(scroll)
        rebuild()
    }

    private fun showCardBgDialog() {
        if (!currentPage.startsWith("card.")) {
            toast("请先选择一个卡片页面（card.*）")
            return
        }
        if (currentPage == "card.media") {
            toast("媒体两页卡暂不支持背景媒体（使用专用两页卡）")
            return
        }
        PageSpecDialogs.choice(
            this, "dialog.card.bg_media", "卡片背景媒体 · ${pageName(currentPage)}",
            listOf("选择图片 / 动态图…", "选择视频…", "清除卡片背景媒体")
        ) { which ->
            when (which) {
                0 -> pickCardBgImage.launch("image/*")
                1 -> pickCardBgVideo.launch("video/*")
                2 -> clearCardBgMedia()
            }
        }
    }

    private fun applyCardBgMedia(uri: Uri, video: Boolean) {
        try {
            val mime = contentResolver.getType(uri).orEmpty().lowercase()
            val name = uri.lastPathSegment.orEmpty()
            val ext = when {
                video && mime.contains("webm") -> "webm"
                video -> "mp4"
                mime.contains("gif") -> "gif"
                mime.contains("webp") -> "webp"
                mime.contains("apng") -> "apng"
                mime.contains("png") -> "png"
                mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
                else -> name.substringAfterLast('.', "").lowercase().takeIf {
                    it in setOf("png", "jpg", "jpeg", "webp", "gif", "apng", "mp4", "webm")
                } ?: if (video) "mp4" else "png"
            }
            val dir = File(filesDir, "card_bg").apply { mkdirs() }
            val safe = currentPage.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dest = File(dir, "${safe}_${System.currentTimeMillis()}.$ext")
            contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out -> input.copyTo(out) }
            } ?: run {
                toast("读取媒体失败")
                return
            }
            val rel = "card_bg/${dest.name}"
            val oldRoot = spec.root
            val styled = oldRoot as? UiNode.Styled
            val next = if (styled != null) {
                styled.copy(
                    videoPath = if (video) rel else "",
                    shapeStyle = if (video) {
                        styled.shapeStyle?.copy(imagePath = "")
                    } else {
                        (styled.shapeStyle ?: UiShapeStyle()).copy(imagePath = rel, imageFit = UiImageFit.FIT_CENTER)
                    }
                )
            } else {
                UiNode.Styled(
                    id = "$currentPage.bg",
                    controlId = "$currentPage.bg",
                    videoPath = if (video) rel else "",
                    shapeStyle = if (video) null else UiShapeStyle(imagePath = rel, imageFit = UiImageFit.FIT_CENTER),
                    children = listOf(oldRoot)
                )
            }
            spec = spec.copy(root = next)
            previewBuilt = false
            rebuild()
            toast("已设置卡片背景" + (if (video) "视频" else "图片/动态图") + "，点「保存应用」生效")
        } catch (t: Throwable) {
            toast("设置卡片背景失败：${t.message}")
        }
    }

    private fun clearCardBgMedia() {
        val styled = spec.root as? UiNode.Styled
        if (styled == null) {
            toast("当前卡片没有背景媒体")
            return
        }
        spec = spec.copy(
            root = styled.copy(
                videoPath = "",
                shapeStyle = styled.shapeStyle?.copy(imagePath = "")
            )
        )
        previewBuilt = false
        rebuild()
        toast("已清除卡片背景媒体，点「保存应用」生效")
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
            treeHost.addView(hint("点节点前箭头展开子节点；↑↓重排；删可删除该节点（会先确认）。"))
            renderLevel(children, emptyList(), 0)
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

    private fun renderLevel(list: List<UiNode>, parentPath: List<Int>, depth: Int) {
        list.forEachIndexed { i, node ->
            renderNode(node, parentPath + i, depth)
        }
    }

    private fun renderNode(node: UiNode, path: List<Int>, depth: Int) {
        val children = UiPageSpecTree.children(node)
        val key = path.joinToString(".")
        val expanded = children != null && children.isNotEmpty() && key !in collapsedPaths
        val siblings = siblingCount(path)
        val index = path.lastOrNull() ?: -1
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f + depth * 12f), dp(5f), dp(4f), dp(5f))
        }
        row.addView(TextView(this).apply {
            text = nodeTitle(node)
            textSize = if (depth == 0) 13f else 12f
            setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cInk))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val editableText: String? = when (node) {
            is UiNode.Text -> node.text
            is UiNode.ActionRef -> node.label
            is UiNode.Slider -> node.label
            is UiNode.Switch -> node.label
            is UiNode.InputField -> node.label
            is UiNode.ChoiceList -> node.label
            is UiNode.Card -> node.title
            is UiNode.Section -> node.title
            else -> null
        }
        if (editableText != null) {
            row.addView(small("改字") {
                PageSpecDialogs.input(
                    this, "dialog.pagespec.text_edit", "修改文字",
                    label = "界面显示文字（写进 PageSpec，保存后生效）",
                    value = editableText, confirmLabel = "保存"
                ) { raw ->
                    val text = raw.trim()
                    if (text.isEmpty()) {
                        toast("文字不能为空")
                    } else if (updatePath(path) { n -> when (n) {
                            is UiNode.Text -> n.copy(text = text)
                            is UiNode.ActionRef -> n.copy(label = text)
                            is UiNode.Slider -> n.copy(label = text)
                            is UiNode.Switch -> n.copy(label = text)
                            is UiNode.InputField -> n.copy(label = text)
                            is UiNode.ChoiceList -> n.copy(label = text)
                            is UiNode.Card -> n.copy(title = text)
                            is UiNode.Section -> n.copy(title = text)
                            else -> n
                        } }) {
                        rebuild()
                    }
                }
            })
        }
        if (children != null && children.isNotEmpty()) {
            row.addView(small(if (expanded) "▾" else "▸") {
                if (expanded) collapsedPaths.add(key) else collapsedPaths.remove(key)
                rebuild()
            })
        }
        row.addView(small("↑") {
            if (index > 0) {
                if (movePath(path, -1)) rebuild()
            }
        })
        row.addView(small("↓") {
            if (index in 0 until siblings - 1) {
                if (movePath(path, 1)) rebuild()
            }
        })
        if (node is UiNode.Section) {
            row.addView(small(if (node.defaultOpen) "折叠" else "展开") {
                if (updatePath(path) { n -> (n as UiNode.Section).copy(collapsible = true, defaultOpen = !node.defaultOpen) }) {
                    rebuild()
                }
            })
        }
        row.addView(small("删") {
            PageSpecDialogs.confirm(
                this, "dialog.pagespec.node_delete", "删除节点？",
                message = nodeTitle(node), confirmLabel = "删除", danger = true
            ) {
                if (deletePath(path)) rebuild()
            }
        })
        treeHost.addView(row)
        if (node is UiNode.Tabs) {
            renderTabsChildren(node, path, depth)
            return
        }
        if (children != null && expanded) {
            renderLevel(children, path, depth + 1)
        }
    }

    /** 展开/收起 Tabs 下每个标签页，并把标签页内 children 按 [0, tabIndex, childPath...] 渲染。 */
    private fun renderTabsChildren(tabsNode: UiNode.Tabs, tabsPath: List<Int>, depth: Int) {
        fun clearTabCollapseStates() {
            val prefix = tabsPath.joinToString(".") + ":tab"
            collapsedPaths.removeAll(collapsedPaths.filter { it.startsWith(prefix) }.toSet())
        }
        tabsNode.tabs.forEachIndexed { tabIndex, tab ->
            val tabKey = tabsPath.joinToString(".") + ":tab" + tabIndex
            val tabExpanded = tabKey !in collapsedPaths
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4f + (depth + 1) * 12f), dp(4f), dp(4f), dp(4f))
            }
            row.addView(TextView(this).apply {
                text = "标签页 · ${tab.label.ifBlank { tab.id }}（${tab.children.size} 项）"
                textSize = 12f
                setTextColor(Themes.color(this@UiPageSpecEditorActivity, R.attr.cAccent))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(small(if (tabExpanded) "▾" else "▸") {
                if (tabExpanded) collapsedPaths.add(tabKey) else collapsedPaths.remove(tabKey)
                rebuild()
            })
            row.addView(small("改名") {
                PageSpecDialogs.input(
                    this, "dialog.pagespec.tab_rename", "重命名标签页",
                    value = tab.label, confirmLabel = "保存"
                ) { raw ->
                    val label = raw.trim()
                    if (label.isBlank()) {
                        toast("标签页名称不能为空")
                    } else if (updateTabsAt(tabsPath) { UiPageSpecTree.renameTab(it, tabIndex, label) }) {
                        rebuild()
                    }
                }
            })
            row.addView(small("↑") {
                if (tabIndex > 0 && updateTabsAt(tabsPath) { UiPageSpecTree.moveTab(it, tabIndex, -1) }) {
                    clearTabCollapseStates()
                    rebuild()
                }
            })
            row.addView(small("↓") {
                if (tabIndex in 0 until tabsNode.tabs.size - 1 &&
                    updateTabsAt(tabsPath) { UiPageSpecTree.moveTab(it, tabIndex, 1) }
                ) {
                    clearTabCollapseStates()
                    rebuild()
                }
            })
            row.addView(small("删") {
                if (tabsNode.tabs.size <= 1) {
                    toast("至少保留 1 个标签页")
                } else {
                    PageSpecDialogs.confirm(
                        this, "dialog.pagespec.tab_delete", "删除标签页？",
                        message = "标签页「${tab.label.ifBlank { tab.id }}」含 ${tab.children.size} 项",
                        confirmLabel = "删除", danger = true
                    ) {
                        if (updateTabsAt(tabsPath) { UiPageSpecTree.deleteTab(it, tabIndex) }) {
                            clearTabCollapseStates()
                            rebuild()
                        } else {
                            toast("至少保留 1 个标签页")
                        }
                    }
                }
            })
            treeHost.addView(row)
            if (tabExpanded && tab.children.isNotEmpty()) {
                renderLevel(tab.children, tabsPath + (-(tabIndex + 1)), depth + 2)
            }
        }
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4f + (depth + 1) * 12f), dp(3f), dp(4f), dp(4f))
        }
        addRow.addView(small("＋ 新建标签页") {
            val tab = nextNewTab(tabsNode)
            if (updateTabsAt(tabsPath) { UiPageSpecTree.addTab(it, tab) }) {
                clearTabCollapseStates()
                rebuild()
            }
        })
        treeHost.addView(addRow)
    }

    private fun toTreePath(path: List<Int>): List<Int> =
        if (spec.root is UiNode.Tabs && path.isNotEmpty() && path[0] == 0) path.drop(1) else path

    private fun updateTabsAt(tabsPath: List<Int>, transform: (UiNode.Tabs) -> UiNode.Tabs?): Boolean {
        val tp = toTreePath(tabsPath)
        val tabs = UiPageSpecTree.nodeAtPath(spec.root, tp) as? UiNode.Tabs ?: return false
        val next = transform(tabs) ?: return false
        val nextRoot = UiPageSpecTree.updateAtPath(spec.root, tp) { next } ?: return false
        spec = spec.copy(root = nextRoot)
        return true
    }

    private fun nextNewTab(tabs: UiNode.Tabs): UiTabSpec {
        var n = tabs.tabs.size
        var id = "tab_$n"
        while (tabs.tabs.any { it.id == id }) {
            n++
            id = "tab_$n"
        }
        var k = n + 1
        var label = "标签 $k"
        while (tabs.tabs.any { it.label == label }) {
            k++
            label = "标签 $k"
        }
        return UiTabSpec(id = id, label = label, children = emptyList())
    }

    private fun nodeTitle(node: UiNode): String = when (node) {
        is UiNode.Section -> "Section · ${node.title} (${node.children.size} 项)"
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

    private fun nodeAtPath(path: List<Int>): UiNode? {
        if (path.isEmpty()) return spec.root
        return UiPageSpecTree.nodeAtPath(spec.root, toTreePath(path))
    }

    private fun siblingCount(path: List<Int>): Int {
        if (path.size <= 1) return rootChildren().size
        val parentPath = toTreePath(path.dropLast(1))
        return UiPageSpecTree.childrenAt(spec.root, parentPath)?.size ?: 0
    }

    private fun updatePath(path: List<Int>, transform: (UiNode) -> UiNode): Boolean {
        if (path.isEmpty()) return false
        val tp = toTreePath(path)
        if (tp.isEmpty()) {
            val next = transform(spec.root)
            spec = spec.copy(root = next)
            return true
        }
        val next = UiPageSpecTree.updateAtPath(spec.root, tp, transform) ?: return false
        spec = spec.copy(root = next)
        return true
    }

    private fun movePath(path: List<Int>, delta: Int): Boolean {
        if (path.isEmpty()) return false
        val tp = toTreePath(path)
        if (tp.isEmpty()) return false
        val next = UiPageSpecTree.moveAtPath(spec.root, tp, delta) ?: return false
        spec = spec.copy(root = next)
        return true
    }

    private fun deletePath(path: List<Int>): Boolean {
        if (path.isEmpty()) return false
        val tp = toTreePath(path)
        if (tp.isEmpty()) {
            // 根 Tabs 节点（伪路径 [0]）删除：保留旧行为，落成空 Column
            spec = spec.copy(root = UiNode.Column(children = emptyList()))
            return true
        }
        val next = UiPageSpecTree.removeAtPath(spec.root, tp) ?: return false
        spec = spec.copy(root = next)
        return true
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
        PageSpecDialogs.confirm(
            this, "dialog.ui_pagespec_validation", "结构校验（${issues.size} 条）",
            message = msg, confirmLabel = "知道了", cancelLabel = ""
        ) {}
    }

    private fun editJson() {
        PageSpecDialogs.input(
            this, "dialog.ui_pagespec_json", "PageSpec JSON（pages.look）",
            value = spec.toJson().toString(2),
            confirmLabel = "应用",
            singleLine = false, minLines = 10, monospace = true
        ) { raw ->
            try {
                val parsed = UiPageSpec.fromJson(JSONObject(raw))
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
