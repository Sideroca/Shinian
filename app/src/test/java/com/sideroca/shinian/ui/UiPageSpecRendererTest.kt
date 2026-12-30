package com.sideroca.shinian.ui

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiActionState
import com.sideroca.shinian.core.ui.UiNode
import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiTabSpec
import com.sideroca.shinian.core.ui.UiThemeTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** PageSpec 通用节点渲染/交互契约（Section/Styled/Text/Input/Search/Slider/Switch/ChoiceList/Condition/Repeat/Tabs/NativeSlot/Unknown）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiPageSpecRendererTest {

    private lateinit var app: Context
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        activity = Robolectric.buildActivity(com.sideroca.shinian.LogActivity::class.java).setup().get()
    }

    private fun layout(v: View, w: Int = 720, h: Int = 2000) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST)
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    @Test
    fun allCommonNodesRenderTagAndDispatchActions() {
        val events = ArrayList<String>()
        var condSelected = false
        val actions = UiActionRegistry()
        actions.register("test.slider") { args -> events.add("slider:${args?.optInt("value")}"); true }
        actions.register("test.switch") { args -> events.add("switch:${args?.optBoolean("checked")}"); true }
        actions.register("test.choice") { args -> events.add("choice:${args?.optInt("index")}:${args?.optString("item")}"); true }
        actions.register("test.cond", state = { UiActionState(selected = condSelected) }) { true }
        actions.register("test.search") { args -> events.add("search:${args?.optString("query")}"); true }
        actions.register("test.action", state = { UiActionState(label = "状态标签", enabled = true) }) { true }
        actions.register("test.disabled", state = { UiActionState(enabled = false) }) { true }

        val spec = UiPageSpec(
            pageId = "test",
            root = UiNode.Column(
                id = "test.root",
                children = listOf(
                    UiNode.Section(id = "sec", title = "分组", controlId = "test.section", children = listOf(
                        UiNode.Text(id = "t", text = "标题", style = "title", controlId = "test.text")
                    )),
                    UiNode.Styled(
                        id = "styled", controlId = "test.styled",
                        shapeStyle = com.sideroca.shinian.core.ui.UiShapeStyle(cornerRadiusDp = 8f, fillColor = 0xFFEEEEEE.toInt()),
                        children = listOf(
                            UiNode.InputField(id = "in", label = "名字", value = "初始", hint = "输入", controlId = "test.input"),
                            UiNode.SearchField(id = "sf", hint = "搜索", actionId = "test.search", controlId = "test.search")
                        )
                    ),
                    UiNode.Slider(
                        id = "s", label = "力度", actionId = "test.slider", controlId = "test.slider",
                        min = 0, max = 100, value = 25, unit = "%", valueScale = 0.1f, valueDecimals = 1
                    ),
                    UiNode.Switch(id = "sw", label = "开关", actionId = "test.switch", controlId = "test.switch", checked = false),
                    UiNode.ChoiceList(
                        id = "cl", label = "选项", items = listOf("甲", "乙"),
                        actionId = "test.choice", controlId = "test.choice"
                    ),
                    UiNode.Condition(id = "cond", actionId = "test.cond", whenSelected = true, children = listOf(
                        UiNode.Text(id = "ct", text = "条件内", controlId = "test.condText")
                    )),
                    UiNode.Repeat(id = "rep", templateId = "r", count = 2, children = listOf(
                        UiNode.Text(id = "rt", text = "重复", controlId = "test.repeat")
                    )),
                    UiNode.Tabs(id = "tabs", tabs = listOf(
                        UiTabSpec("a", "页A", listOf(UiNode.Text(id = "ta", text = "A内容", controlId = "test.tabA"))),
                        UiTabSpec("b", "页B", listOf(UiNode.Text(id = "tb", text = "B内容", controlId = "test.tabB")))
                    )),
                    UiNode.ActionRef(id = "a1", label = "原标签", actionId = "test.action", controlId = "test.action", style = "pill"),
                    UiNode.ActionRef(id = "a2", label = "禁用", actionId = "test.disabled", controlId = "test.disabled", style = "pill"),
                    UiNode.NativeSlot(id = "slot", slotId = "test.slot", kind = "view"),
                    UiNode.Unknown(id = "unknown", type = "FutureNode")
                )
            )
        )
        val slotRequests = ArrayList<String>()
        val slotView = TextView(activity).apply { text = "原生槽" }
        val discovered = ArrayList<String>()
        val renderer = UiPageSpecRenderer(
            activity, actions,
            slotProvider = { id, kind ->
                slotRequests.add("$id:$kind")
                if (id == "test.slot") {
                    (slotView.parent as? ViewGroup)?.removeView(slotView)
                    slotView
                } else null
            },
            theme = UiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) },
            controlDiscovered = { id, _ -> discovered.add(id) }
        )
        val root = renderer.render(spec)
        layout(root)

        assertEquals(listOf("test.slot:view"), slotRequests)
        assertNotNull(slotView.parent)
        // 所有节点 tag 与发现回调
        for (id in listOf(
            "test.section", "test.text", "test.styled", "test.input", "test.search", "test.slider",
            "test.switch", "test.choice", "test.repeat", "test.tabA", "test.tabB",
            "test.action", "test.disabled"
        )) assertTrue("discovered 缺少 $id", discovered.contains(id))
        assertNotNull(UiPageSpecViewQuery.find(root, "test.section"))
        assertNotNull(UiPageSpecViewQuery.find(root, "test.styled"))
        assertNotNull(UiPageSpecViewQuery.find(root, "test.text"))
        val unknown = (UiPageSpecViewQuery.find(root, "test.unknown") ?: findTextContaining(root, "未知页面节点"))
        assertNotNull("未知节点应有安全占位", unknown)

        // InputField/SearchField 标签与值
        val input = UiPageSpecViewQuery.find(root, "test.input") as EditText
        assertEquals("初始", input.text.toString())
        assertEquals("输入", input.hint.toString())
        assertEquals("test.input", UiControlTags.idOf(input))
        val search = UiPageSpecViewQuery.find(root, "test.search") as EditText
        search.setText("关键词")
        search.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        assertTrue(events.contains("search:关键词"))

        // Slider 显示缩放/小数位 + 程序化设值刷新标签
        val sliderBox = UiPageSpecViewQuery.find(root, "test.slider")!!
        val sliderLabel = findFirstTextView(sliderBox)!!
        assertEquals("力度：2.5%", sliderLabel.text.toString())
        UiPageSpecViewQuery.setSliderProgress(root, "test.slider", 0, 100, 60)
        assertEquals("力度：6.0%", sliderLabel.text.toString())

        // Switch 初始 false，点击回调
        val sw = UiPageSpecViewQuery.find(root, "test.switch") as Switch
        assertFalse(sw.isChecked)
        sw.performClick()
        assertEquals(listOf("switch:true"), events.filter { it.startsWith("switch:") })

        // ChoiceList 点击第 2 项
        val choice = UiPageSpecViewQuery.find(root, "test.choice")!!
        val itemB = findTextContaining(choice, "乙")!!
        itemB.performClick()
        assertTrue(events.contains("choice:1:乙"))

        // Condition：初始未选中 -> 不渲染子节点
        assertNull(UiPageSpecViewQuery.find(root, "test.condText"))
        condSelected = true
        val root2 = renderer.render(spec)
        layout(root2)
        assertNotNull("Condition 选中后应渲染子节点", UiPageSpecViewQuery.find(root2, "test.condText"))
        assertTrue("Condition 选中后子节点应被登记", discovered.contains("test.condText"))

        // Repeat 渲染 count 次
        assertEquals(2, countText(root, "重复"))

        // Tabs：默认第一页可见，点第二页切换
        val tabB = UiPageSpecViewQuery.find(root, "test.tabB")!!
        assertNotNull(tabB)
        val tabAText = UiPageSpecViewQuery.find(root, "test.tabA")!!
        assertTrue("默认应显示页A", isVisibleUp(tabAText))
        // 找到“页B”chip 点击
        val chipB = findTextContaining(root, "页B")!!
        chipB.performClick()
        val tabBText = UiPageSpecViewQuery.find(root, "test.tabB")!!
        assertTrue("点页B后应显示页B内容", isVisibleUp(tabBText))

        // ActionRef 状态 label 覆盖、disabled 不回调
        val action = UiPageSpecViewQuery.find(root, "test.action")!!
        assertEquals("状态标签", findFirstTextView(action)!!.text.toString())
        val disabled = UiPageSpecViewQuery.find(root, "test.disabled")!!
        assertEquals(0.4f, disabled.alpha, 0.01f)
        assertFalse(disabled.isClickable)
        disabled.performClick()
        assertTrue(events.none { it.startsWith("test.disabled") })
        // 程序化状态同步工具
        UiPageSpecViewQuery.setText(root, "test.text", "新标题")
        assertEquals("新标题", (UiPageSpecViewQuery.find(root, "test.text") as TextView).text.toString())
    }

    private fun findTextContaining(root: View, text: String): TextView? {
        if (root is TextView && root.text?.toString()?.contains(text) == true) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) findTextContaining(root.getChildAt(i), text)?.let { return it }
        return null
    }

    private fun countText(root: View, text: String): Int {
        var n = 0
        if (root is TextView && root.text?.toString()?.contains(text) == true) n++
        if (root is ViewGroup) for (i in 0 until root.childCount) n += countText(root.getChildAt(i), text)
        return n
    }

    private fun isVisibleUp(v: View): Boolean {
        var cur: View? = v
        while (cur != null) {
            if (cur.visibility != View.VISIBLE) return false
            cur = cur.parent as? View
        }
        return true
    }

    private fun findFirstTextView(v: View): TextView? {
        if (v is TextView) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) findFirstTextView(v.getChildAt(i))?.let { return it }
        return null
    }
}
