package com.sideroca.shinian.editor

import android.app.Dialog
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.sideroca.shinian.Repo
import com.sideroca.shinian.core.edit.ArticleSearch
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** 编辑器打磨批次 UI 交互（Robolectric）：选区颜色显示/常用三按钮、折叠卡展开不删折叠/删除一次 undo/返回可退、搜索跳转。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorSelectionFoldSearchUiTest {

    private lateinit var activity: FinalEditActivity
    private lateinit var editorView: ShinianEditorView
    private val red = 0xFFFF0000.toInt()
    private val b = BlockId("b")

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        try { Repo.resetForRecovery() } catch (_: Throwable) {}
        Repo.init(app)
        val id = Repo.create("测试")
        val intent = Intent(app, FinalEditActivity::class.java).putExtra("id", id)
        activity = Robolectric.buildActivity(FinalEditActivity::class.java, intent).setup().get()
        editorView = findView<ShinianEditorView>(activity.window.decorView) { it is ShinianEditorView }
            ?: error("未找到 ShinianEditorView")
        ShadowLooper.idleMainLooper()
    }

    @After
    fun tearDown() {
        try { Repo.resetForRecovery() } catch (_: Throwable) {}
    }

    private fun <T : View> findView(root: View?, pred: (View) -> Boolean): T? {
        if (root == null) return null
        if (pred(root)) {
            @Suppress("UNCHECKED_CAST")
            return root as T
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findView<T>(root.getChildAt(i), pred)?.let { return it }
            }
        }
        return null
    }

    private fun collectViews(root: View?, pred: (View) -> Boolean, out: MutableList<View>) {
        if (root == null) return
        if (pred(root)) out.add(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) collectViews(root.getChildAt(i), pred, out)
        }
    }

    private fun clickText(root: View?, text: String): Boolean {
        val tv = findView<TextView>(root) { it is TextView && it.text?.toString() == text } ?: return false
        var v: View? = tv
        while (v != null && !v.isClickable) v = v.parent as? View
        val target = v ?: return false
        target.performClick()
        ShadowLooper.idleMainLooper()
        return true
    }

    private fun styledArticle(text: String = "ab cd"): Article {
        val block = TextBlock(
            b, text,
            spans = listOf(
                TextSpan(0, 2, TextStyle(color = red)),
                TextSpan(2, 3, TextStyle()) // 默认字色
            )
        )
        return Article(
            id = "a",
            blocks = mapOf(b to block),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
    }

    @Test
    fun selectionBarShowsAllSelectedColorsAndThreeQuickTools() {
        editorView.setArticle(styledArticle())
        val s = editorView.currentSession()!!
        assertTrue(s.selectTextRange(b, 0, 3))
        editorView.onSelectionChanged?.invoke()
        ShadowLooper.idleMainLooper()

        val root = activity.window.decorView
        val swatches = ArrayList<View>()
        collectViews(root, { v ->
            val d = v.contentDescription?.toString()
            d == "默认字色" || (d != null && d.startsWith("#"))
        }, swatches)
        assertTrue("应显示选中文字的颜色色块（多色都要显示）", swatches.size >= 2)
        val descriptions = swatches.map { it.contentDescription.toString() }
        assertTrue(descriptions.any { it == "默认字色" })
        assertTrue(descriptions.any { it.endsWith("FF0000") })

        val quick = ArrayList<View>()
        collectViews(root, { it.contentDescription?.toString()?.startsWith("选区常用:") == true }, quick)
        assertEquals("第一面板应显示 3 个常用按钮", 3, quick.size)
        assertEquals(
            listOf("选区常用:字距", "选区常用:字体", "选区常用:清理"),
            quick.map { it.contentDescription.toString() }
        )
    }

    @Test
    fun foldExpandPreviewKeepsFoldAndHasNoCancelButton() {
        editorView.setArticle(styledArticle("hello world"))
        val s = editorView.currentSession()!!
        assertTrue(s.selectTextRange(b, 6, 11))
        assertTrue(s.foldSelection("目录项", 80f, -12f, 4f))
        val fold = (s.article.blocks[b] as TextBlock).objects.single()
        val articleBefore = s.article
        val undoBefore = s.undoDepth

        activity.showFoldActionCard(b, fold)
        ShadowLooper.idleMainLooper()
        val actionDlg = ShadowDialog.getLatestDialog()
        assertNotNull(actionDlg)
        assertTrue(actionDlg.isShowing)
        assertTrue("折叠卡不应再有「取消」占位按钮", findView<TextView>(actionDlg.window?.decorView) { it is TextView && it.text?.toString() == "取消" } == null)
        assertNotNull("折叠卡应有「展开内容」", findView<TextView>(actionDlg.window?.decorView) { it is TextView && it.text?.toString() == "展开内容" })

        // 点「展开内容」→ 只预览，不删除折叠
        assertTrue(clickText(actionDlg.window?.decorView, "展开内容"))
        val contentDlg = ShadowDialog.getLatestDialog()
        assertNotNull(contentDlg)
        assertTrue(contentDlg.isShowing)
        assertNotNull("预览卡应显示隐藏内容", findView<TextView>(contentDlg.window?.decorView) { it is TextView && it.text?.toString() == "world" })
        assertEquals(articleBefore, s.article)
        assertEquals(undoBefore, s.undoDepth)
        assertTrue((s.article.blocks[b] as TextBlock).objects.any { it.id == fold.id })

        // 返回键只退出卡片，不改文档
        contentDlg.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertFalse(contentDlg.isShowing)
        assertEquals(articleBefore, s.article)
        assertEquals(undoBefore, s.undoDepth)
    }

    @Test
    fun foldDeleteRestoresContentOnceUndoAndBackExitsCard() {
        editorView.setArticle(styledArticle("hello world"))
        val s = editorView.currentSession()!!
        assertTrue(s.selectTextRange(b, 6, 11))
        assertTrue(s.foldSelection("目录项", 80f, -12f, 4f))
        val fold = (s.article.blocks[b] as TextBlock).objects.single()
        val undoBefore = s.undoDepth
        val articleBefore = s.article

        activity.showFoldActionCard(b, fold)
        ShadowLooper.idleMainLooper()
        val dlg = ShadowDialog.getLatestDialog()
        assertTrue(dlg.isShowing)
        // 卡片内“删除”只有一个删除入口
        val deleteViews = ArrayList<View>()
        collectViews(dlg.window?.decorView, { v -> v is TextView && v.text?.toString() == "删除" }, deleteViews)
        assertEquals(1, deleteViews.size)

        // 返回先退出，不删
        dlg.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertFalse(dlg.isShowing)
        assertEquals(articleBefore, s.article)
        assertEquals(undoBefore, s.undoDepth)

        // 再次打开并点删除：隐藏内容还原、折叠消失、只进一格撤销
        activity.showFoldActionCard(b, fold)
        ShadowLooper.idleMainLooper()
        val dlg2 = ShadowDialog.getLatestDialog()
        assertTrue(clickText(dlg2.window?.decorView, "删除"))
        val restored = s.article.blocks[b] as TextBlock
        assertEquals("hello world", restored.text)
        assertTrue(restored.objects.isEmpty())
        assertEquals(undoBefore + 1, s.undoDepth)

        // 一次撤销恢复折叠
        assertTrue(editorView.undo())
        val folded = s.article.blocks[b] as TextBlock
        assertEquals("hello \uE000", folded.text)
        assertTrue(folded.objects.any { it.kind == "fold" && it.payload["title"] == "目录项" })
    }

    @Test
    fun searchMatchJumpSelectsAndHighlightsWithoutCrashingDraw() {
        editorView.setArticle(styledArticle("alpha beta alpha"))
        val s = editorView.currentSession()!!
        val hit = ArticleSearch.findAll(s.article, "beta").single()
        activity.jumpToSearchMatch(hit)
        ShadowLooper.idleMainLooper()
        assertTrue(s.hasSelection())
        assertEquals("beta", s.selectedTextForCopy())
        // 选区条颜色应刷新出来（默认字色）
        assertNotNull(findView<View>(activity.window.decorView) { it.contentDescription == "默认字色" })
        // 触发一次绘制，确认搜索高亮路径不崩
        editorView.measure(
            View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        editorView.layout(0, 0, editorView.measuredWidth, editorView.measuredHeight)
        val bmp = android.graphics.Bitmap.createBitmap(
            editorView.measuredWidth.coerceAtLeast(1),
            editorView.measuredHeight.coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888
        )
        editorView.draw(android.graphics.Canvas(bmp))
        bmp.recycle()
    }
}
