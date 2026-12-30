package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.LayoutContourMode
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/** 阶段 4：新轮廓模式下连续编辑/选区/删除/撤销的固定种子 fuzz。 */
class ContourEditorFuzzTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val measurer = M()
    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f,
        lineSpacingMultiplier = 1.07f, lineSpacingExtra = 0.3f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        layoutMode = LayoutMode.POLYGON_V2
    )

    private fun newSession(seed: Int): EditorSession {
        val m = BlockId("m"); val b = BlockId("b")
        val media = MediaBlock(m, MediaKind.IMAGE)
        val pl = MediaPlacement(
            0, 90f + seed * 3f, 20f + seed * 2f, 100f, 90f,
            shape = MediaShape.CUSTOM,
            customPolygonPoints = "0,0;1,0;0.85,0.4;0.55,1;0,0.7",
            layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
        )
        val a = Article(
            id = "a$seed",
            blocks = mapOf(m to media, b to TextBlock(b, "你好abc第一段文字\n第二段内容")),
            logicalOrder = listOf(m, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = mapOf(m to pl)
        )
        return EditorSession(a, CaretPosition(0, StreamId("main"), b, 0))
    }

    @Test
    fun randomEditsInContourModeKeepInvariantsAndTextCoverage() {
        val chars = listOf("a", "字", "\n", "（", "。")
        for (seed in 1..5) {
            val rnd = Random(seed * 977)
            val s = newSession(seed)
            for (step in 0 until 100) {
                val cmd = rnd.nextInt(10)
                val desc = when (cmd) {
                    0 -> { s.insertText(chars[rnd.nextInt(chars.size)]); "insertText" }
                    1 -> { s.insertNewline(); "newline" }
                    2 -> { s.deleteBackward(1); "backspace" }
                    3 -> { s.deleteForward(1); "deleteForward" }
                    4 -> {
                        val blocks = s.article.blocks.values.filterIsInstance<TextBlock>().filter { it.text.isNotEmpty() }
                        if (blocks.isNotEmpty()) {
                            val b = blocks[rnd.nextInt(blocks.size)]
                            val x = rnd.nextInt(b.text.length + 1)
                            val y = rnd.nextInt(b.text.length + 1)
                            val sid = s.article.streams.firstOrNull { b.id in it.blockIds }?.id ?: StreamId("main")
                            s.setSelection(CaretPosition(0, sid, b.id, x), CaretPosition(0, sid, b.id, y))
                        }
                        "select"
                    }
                    5 -> { s.deleteSelection(); "deleteSelection" }
                    6 -> { s.applyTextStyle { it.copy(fontScale = 0.8f + rnd.nextInt(0, 15) / 10f) }; "style" }
                    7 -> { s.undo(); "undo" }
                    8 -> { s.redo(); "redo" }
                    else -> {
                        // 媒体偶尔移动位置（不删初始媒体，避免页面退化为无媒体测试）
                        val mids = s.article.mediaPlacements.keys.toList()
                        if (mids.isNotEmpty()) {
                            val id = mids[rnd.nextInt(mids.size)]
                            s.updateMediaPlacement(id) { p ->
                                p.copy(rotationDeg = (rnd.nextInt(0, 8) * 45f), y = 10f + rnd.nextInt(0, 120))
                            }
                        }
                        "moveMedia"
                    }
                }
                val page = s.layout(cfg, measurer)
                val errs = EditInvariants.check(s.article, page, s.caret, s.selectionAnchor)
                if (errs.isNotEmpty()) {
                    fail(
                        "seed=$seed step=$step cmd=$desc\n" + errs.joinToString("\n") +
                            "\ncaret=${s.caret}\nissues=${page.issues}"
                    )
                }
            }
            assertTrue(true)
        }
    }
}
