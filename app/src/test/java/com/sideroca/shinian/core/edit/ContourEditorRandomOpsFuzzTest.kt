package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.media.MediaInsertionAnchorResolver
import com.sideroca.shinian.core.media.MediaPlacementSolver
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

/** 新轮廓模式随机编辑/选区/撤销/媒体插入删除移动 fuzz；失败打印 seed/step/cmd。 */
class ContourEditorRandomOpsFuzzTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val m = M()
    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f,
        lineSpacingMultiplier = 1.07f, lineSpacingExtra = 0.3f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f,
        layoutMode = LayoutMode.POLYGON_V2
    )

    private fun initial(seed: Int): EditorSession {
        val b = BlockId("b"); val t = BlockId("t")
        val text = "你好abc第一段文字\n第二段内容，继续写一点文字。"
        val article = Article(
            id = "f$seed",
            blocks = mapOf(
                t to TextBlock(t, text),
                b to MediaBlock(b, MediaKind.IMAGE)
            ),
            logicalOrder = listOf(t, b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(t))),
            mediaPlacements = mapOf(
                b to MediaPlacement(
                    0, 90f, 20f, 90f, 80f,
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = "0,0;1,0;0.8,0.4;0.4,1;0,0.7",
                    layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                )
            )
        )
        return EditorSession(article, CaretPosition(0, StreamId("main"), t, 0))
    }

    @Test
    fun randomEditOpsWithMediaInsertDeleteMoveKeepInvariants() {
        val chars = listOf("a", "字", "\n", "（", "。", "😀")
        for (seed in 1..4) {
            val rnd = Random(seed * 2654435761L.toInt())
            val s = initial(seed)
            var mediaSeq = 1
            for (step in 0 until 80) {
                val pageBefore = s.layout(cfg, m)
                val cmd = rnd.nextInt(12)
                val desc = when (cmd) {
                    0 -> { s.insertText(chars[rnd.nextInt(chars.size)], pageBefore); "insertText" }
                    1 -> { s.insertNewline(pageBefore); "newline" }
                    2 -> { s.deleteBackward(1); "backspace" }
                    3 -> { s.deleteForward(1); "deleteForward" }
                    4 -> {
                        val blocks = s.article.blocks.values.filterIsInstance<TextBlock>().filter { it.text.isNotEmpty() }
                        if (blocks.isNotEmpty()) {
                            val b = blocks[rnd.nextInt(blocks.size)]
                            val a = rnd.nextInt(b.text.length + 1)
                            val f = rnd.nextInt(b.text.length + 1)
                            val sid = s.article.streams.firstOrNull { b.id in it.blockIds }?.id ?: StreamId("main")
                            s.setSelection(CaretPosition(0, sid, b.id, a), CaretPosition(0, sid, b.id, f))
                        }
                        "select"
                    }
                    5 -> { s.deleteSelection(); "deleteSelection" }
                    6 -> { s.applyTextStyle { it.copy(fontScale = 0.7f + rnd.nextInt(0, 16) / 10f) }; "style" }
                    7 -> {
                        val ctx = MediaInsertionAnchorResolver.resolve(pageBefore, s.caret, 300f)
                        val solved = MediaPlacementSolver.solve(
                            ctx, 20f + rnd.nextInt(120), 15f + rnd.nextInt(80),
                            300f, 5f, 7f, 1f, allowPush = true
                        )
                        val id = BlockId("nm${mediaSeq++}")
                        val media = MediaBlock(id, if (rnd.nextBoolean()) MediaKind.IMAGE else MediaKind.VIDEO, "/tmp/f.png")
                        val pl = if (solved != null) {
                            MediaPlacement(
                                0, solved.x, solved.y, solved.width, solved.height,
                                shape = MediaShape.CUSTOM,
                                customPolygonPoints = "0,0;1,0;0.6,1",
                                layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                            )
                        } else {
                            MediaPlacement(
                                0, rnd.nextInt(0, 220).toFloat(), rnd.nextInt(0, 250).toFloat(),
                                60f, 40f, shape = MediaShape.CUSTOM,
                                customPolygonPoints = "0,0;1,0;0.5,1",
                                layoutContour = LayoutContourMode.OCCUPANCY_SHAPE
                            )
                        }
                        s.insertMedia(media, pl, 300f, 7f, 5f)
                        "insertMedia"
                    }
                    8 -> {
                        val mids = s.article.blocks.values.filterIsInstance<MediaBlock>()
                        if (mids.isNotEmpty()) {
                            s.deleteMediaBlock(mids[rnd.nextInt(mids.size)].id)
                        }
                        "deleteMedia"
                    }
                    9 -> {
                        val mids = s.article.mediaPlacements.keys.toList()
                        if (mids.isNotEmpty()) {
                            val id = mids[rnd.nextInt(mids.size)]
                            s.updateMediaPlacement(id) { p ->
                                p.copy(
                                    x = (p.x + rnd.nextInt(-20, 21)).coerceIn(0f, 250f),
                                    y = (p.y + rnd.nextInt(-20, 21)).coerceIn(0f, 300f),
                                    rotationDeg = rnd.nextInt(0, 8) * 45f
                                )
                            }
                        }
                        "moveMedia"
                    }
                    10 -> { s.undo(); "undo" }
                    else -> { s.redo(); "redo" }
                }
                val page = s.layout(cfg, m)
                val errs = EditInvariants.check(s.article, page, s.caret, s.selectionAnchor)
                if (errs.isNotEmpty()) {
                    fail(
                        "seed=$seed step=$step cmd=$desc\n" + errs.joinToString("\n") +
                            "\ncaret=${s.caret}\nselection=${s.selectionAnchor}\nissues=${page.issues}"
                    )
                }
                assertTrue(true)
            }
            // 结束后再连续 undo 到底/redo 顶，光标与选区仍可解析
            var guard = 0
            while (s.canUndo && guard++ < 200) {
                s.undo()
                val p = s.layout(cfg, m)
                val errs = EditInvariants.check(s.article, p, s.caret, s.selectionAnchor)
                if (errs.isNotEmpty()) fail("seed=$seed undo#${guard}: ${errs.joinToString(";")}")
            }
            guard = 0
            while (s.canRedo && guard++ < 200) {
                s.redo()
                val p = s.layout(cfg, m)
                val errs = EditInvariants.check(s.article, p, s.caret, s.selectionAnchor)
                if (errs.isNotEmpty()) fail("seed=$seed redo#${guard}: ${errs.joinToString(";")}")
            }
        }
    }
}
