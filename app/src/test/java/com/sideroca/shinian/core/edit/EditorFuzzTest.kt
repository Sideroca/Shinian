package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.media.MediaInsertionAnchorResolver
import com.sideroca.shinian.core.media.MediaPlacementSolver
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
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

/****
 * 固定种子随机序列 fuzz：连续编辑后每一步都检查不变量（validate / 文字覆盖 / 光标可解析 / 选区合法）。
 * 目的不是证明没 bug，而是让回归在 CI 里稳定可复现（失败会打印 seed/step/command）。
 */
class EditorFuzzTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -10f, 3f)
    }

    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f, lineSpacingMultiplier = 1f, lineSpacingExtra = 0f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 0f
    )
    private val measurer = M()

    private fun newSession(): EditorSession {
        val b = BlockId("b0")
        val article = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "")),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        return EditorSession(article, CaretPosition(0, StreamId("main"), b, 0))
    }

    @Test
    fun randomEditSequenceKeepsInvariants() {
        val chars = listOf("a", "字", "（", "《", "“", "\n", " ")
        var mediaSeq = 0
        for (seed in 1..8) {
            val rnd = Random(seed * 7919)
            val s = newSession()
            for (step in 0 until 250) {
                val cmd = rnd.nextInt(14)
                val desc: String
                when (cmd) {
                    0 -> { desc = "insertText"; s.insertText(chars[rnd.nextInt(chars.size)], null) }
                    1 -> { desc = "insertAutoPaired"; s.insertAutoPairedText(chars[rnd.nextInt(chars.size)], null) }
                    2 -> { desc = "newline"; s.insertNewline(null) }
                    3 -> { desc = "backspace"; s.deleteBackward(1) }
                    4 -> { desc = "deleteForward"; s.deleteForward(1) }
                    5 -> {
                        desc = "selectAll"; s.selectAllText()
                    }
                    6 -> {
                        val blocks = s.article.blocks.values.filterIsInstance<TextBlock>().filter { it.text.isNotEmpty() }
                        if (blocks.isNotEmpty()) {
                            val b = blocks[rnd.nextInt(blocks.size)]
                            val a = rnd.nextInt(b.text.length + 1)
                            val f = rnd.nextInt(b.text.length + 1)
                            val sid = s.article.streams.firstOrNull { b.id in it.blockIds }?.id ?: StreamId("main")
                            s.setSelection(
                                CaretPosition(0, sid, b.id, a),
                                CaretPosition(0, sid, b.id, f)
                            )
                        }
                        desc = "setSelection"
                    }
                    7 -> { desc = "deleteSelection"; s.deleteSelection() }
                    8 -> {
                        val id = BlockId("m${mediaSeq++}")
                        val media = MediaBlock(id, MediaKind.IMAGE, "/tmp/f.png")
                        val pl = MediaPlacement(
                            0,
                            rnd.nextInt(0, 220).toFloat(),
                            rnd.nextInt(0, 300).toFloat(),
                            rnd.nextInt(20, 120).toFloat(),
                            rnd.nextInt(15, 90).toFloat()
                        )
                        desc = "insertMedia"
                        s.insertMedia(media, pl, 300f, 7f, 5f)
                    }
                    9 -> {
                        val media = s.article.blocks.values.filterIsInstance<MediaBlock>()
                        if (media.isNotEmpty()) {
                            desc = "deleteMedia"
                            s.deleteMediaBlock(media[rnd.nextInt(media.size)].id)
                        } else desc = "deleteMedia(noop)"
                    }
                    10 -> { desc = "undo"; s.undo() }
                    11 -> { desc = "redo"; s.redo() }
                    12 -> {
                        desc = "style"
                        s.applyTextStyle { it.copy(fontScale = 0.5f + rnd.nextInt(0, 20) / 10f) }
                    }
                    else -> {
                        desc = "applyOrStoreStyle"
                        s.applyOrStoreStyle { it.copy(fontScale = 1f + rnd.nextInt(0, 10) / 10f) }
                    }
                }
                val page = s.layout(cfg, measurer)
                val errs = EditInvariants.check(s.article, page, s.caret, s.selectionAnchor)
                if (errs.isNotEmpty()) {
                    val blocksDump = s.article.blocks.entries.joinToString("; ") { (id, b) ->
                        when (b) {
                            is TextBlock -> "${id.value}=Text(${b.text.take(12).replace("\n", "\\n")},len=${b.text.length})"
                            is MediaBlock -> "${id.value}=Media"
                            else -> "${id.value}=${b::class.simpleName}"
                        }
                    }
                    val streamsDump = s.article.streams.joinToString(" | ") { st ->
                        "${st.id.value}[${st.blockIds.joinToString(",") { it.value }}]"
                    }
                    val mediaDump = s.article.mediaPlacements.entries.joinToString("; ") { (id, p) ->
                        "${id.value}=(${p.x},${p.y},${p.width}x${p.height})"
                    }
                    val pageDump = page.streams.joinToString(" | ") { st ->
                        val reg = st.region
                        "${st.streamId.value}@(${reg.x0}..${reg.x1},${reg.y0}..${reg.y1}) lines=" +
                            st.lines.joinToString(",") { l -> "${l.blockId.value}:${l.startOffset}-${l.endOffset}@y${l.y}" }
                    }
                    fail(
                        "seed=$seed step=$step cmd=$desc\n" + errs.joinToString("\n") +
                            "\ncaret=${s.caret}" +
                            "\nblocks=$blocksDump" +
                            "\nstreams=$streamsDump" +
                            "\nmedia=$mediaDump" +
                            "\npage=$pageDump" +
                            "\nissues=${page.issues}"
                    )
                }
                assertTrue(true)
            }
            // 编码往返放到 Robolectric/Android 测试里做（纯 JVM 环境没有 org.json 实现）。
        }
    }

    @Test
    fun mediaInsertDeleteBackspaceLongSequenceKeepsInvariants() {
        for (seed in 1..6) {
            val rnd = Random(seed * 31337)
            val s = newSession()
            s.insertText("你好abc第一段文字\n第二段内容", null)
            var mediaSeq = 0
            for (step in 0 until 220) {
                val pageBefore = s.layout(cfg, measurer)
                val cmd = rnd.nextInt(10)
                val desc: String
                when (cmd) {
                    0 -> { desc = "insertText"; s.insertText(listOf("a", "字", "\n", " ")[rnd.nextInt(4)], pageBefore) }
                    1 -> {
                        desc = "insertMedia(solver)"
                        val ctx = MediaInsertionAnchorResolver.resolve(pageBefore, s.caret, 300f)
                        val solved = MediaPlacementSolver.solve(
                            ctx, 20f + rnd.nextInt(140), 15f + rnd.nextInt(100),
                            300f, 5f, 7f, 1f, allowPush = true
                        )
                        val id = BlockId("fm${mediaSeq++}")
                        val media = MediaBlock(id, if (rnd.nextBoolean()) MediaKind.IMAGE else MediaKind.VIDEO, "/tmp/f.png")
                        val pl = if (solved != null) {
                            MediaPlacement(0, solved.x, solved.y, solved.width, solved.height)
                        } else {
                            MediaPlacement(0, rnd.nextInt(0, 220).toFloat(), rnd.nextInt(0, 300).toFloat(), 60f, 40f)
                        }
                        s.insertMedia(media, pl, 300f, 7f, 5f)
                    }
                    2 -> { desc = "backspace"; s.deleteBackward(1) }
                    3 -> { desc = "deleteForward"; s.deleteForward(1) }
                    4 -> {
                        desc = "deleteMediaBlock"
                        val media = s.article.blocks.values.filterIsInstance<MediaBlock>()
                        if (media.isNotEmpty()) s.deleteMediaBlock(media[rnd.nextInt(media.size)].id)
                    }
                    5 -> {
                        desc = "selectPart"
                        val blocks = s.article.blocks.values.filterIsInstance<TextBlock>().filter { it.text.length >= 2 }
                        if (blocks.isNotEmpty()) {
                            val b = blocks[rnd.nextInt(blocks.size)]
                            val a = rnd.nextInt(b.text.length + 1)
                            val f = rnd.nextInt(b.text.length + 1)
                            val sid = s.article.streams.firstOrNull { b.id in it.blockIds }?.id ?: StreamId("main")
                            s.setSelection(CaretPosition(0, sid, b.id, a), CaretPosition(0, sid, b.id, f))
                        }
                    }
                    6 -> {
                        desc = "insertMediaWhileSelected(blocked)"
                        val id = BlockId("fs${mediaSeq++}")
                        val media = MediaBlock(id, MediaKind.IMAGE, "/tmp/f.png")
                        s.insertMedia(media, MediaPlacement(0, 20f, 20f, 60f, 40f), 300f, 7f, 5f)
                    }
                    7 -> { desc = "deleteSelection"; s.deleteSelection() }
                    8 -> { desc = "undo"; s.undo() }
                    else -> { desc = "redo"; s.redo() }
                }
                val page = s.layout(cfg, measurer)
                val errs = EditInvariants.check(s.article, page, s.caret, s.selectionAnchor)
                if (errs.isNotEmpty()) {
                    fail(
                        "seed=$seed step=$step cmd=$desc\n" + errs.joinToString("\n") +
                            "\ncaret=${s.caret}" +
                            "\nstreams=" + s.article.streams.joinToString(" | ") { st ->
                                "${st.id.value}[${st.blockIds.joinToString(",") { it.value }}]"
                            } +
                            "\nmedia=" + s.article.mediaPlacements.entries.joinToString("; ") { (id, p) ->
                                "${id.value}=(${p.x},${p.y},${p.width}x${p.height})"
                            } +
                            "\nissues=${page.issues}"
                    )
                }
                assertTrue(true)
            }
        }
    }

    @Test
    fun randomMediaShapePlaceholderSequenceKeepsInvariantsAndTextCoverage() {
        for (seed in 1..10) {
            val rnd = Random(seed * 104729)
            val t = BlockId("t")
            val m = BlockId("m")
            val text = "你好abc，第一段文字。\n第二段：拾念媒体形状与占位框随机测试。\n第三段结尾。"
            val article = Article(
                id = "a",
                blocks = mapOf(
                    t to TextBlock(t, text),
                    m to MediaBlock(m, MediaKind.IMAGE, "/tmp/f.png")
                ),
                logicalOrder = listOf(t, m),
                streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(t))),
                mediaPlacements = mapOf(m to MediaPlacement(0, 20f, 20f, 80f, 60f))
            )
            val s = EditorSession(article, CaretPosition(0, StreamId("main"), t, 0))
            for (step in 0 until 150) {
                val cmd = rnd.nextInt(10)
                val desc: String
                when (cmd) {
                    in 0..6 -> {
                        val shapes = MediaShape.values()
                        val shape = shapes[rnd.nextInt(shapes.size)]
                        val corner = rnd.nextInt(0, 37).toFloat()
                        val pw = if (rnd.nextBoolean()) null else rnd.nextInt(20, 280).toFloat()
                        val ph = if (rnd.nextBoolean()) null else rnd.nextInt(20, 220).toFloat()
                        val scale = 0.4f + rnd.nextInt(0, 20) / 10f
                        val fixed = rnd.nextBoolean()
                        val aspect = if (rnd.nextInt(4) == 0) 0f else 0.5f + rnd.nextInt(0, 20) / 10f
                        val rot = rnd.nextInt(0, 8) * 45f
                        val x = rnd.nextInt(0, 220).toFloat()
                        val y = rnd.nextInt(0, 250).toFloat()
                        val dispW = rnd.nextInt(20, 150).toFloat()
                        val dispH = rnd.nextInt(15, 120).toFloat()
                        val path = if (shape == MediaShape.CUSTOM && rnd.nextBoolean()) "M0,0 L50,0 L50,50 Z" else ""
                        val poly = if (shape == MediaShape.CUSTOM && rnd.nextBoolean()) "0,0;1,0;0.5,1" else ""
                        desc = "updateMedia(shape=$shape,pw=$pw,ph=$ph,scale=$scale,rot=$rot)"
                        s.updateMediaPlacement(m) { pl ->
                            pl.copy(
                                x = x, y = y,
                                width = dispW, height = dispH,
                                shape = shape,
                                cornerRadius = corner,
                                rotationDeg = rot,
                                placeholderWidth = pw,
                                placeholderHeight = ph,
                                placeholderScale = scale,
                                placeholderFixed = fixed,
                                shapeAspectRatio = aspect,
                                customShapePath = path,
                                customPolygonPoints = poly
                            )
                        }
                    }
                    7 -> {
                        desc = "gestureDisplayWidth"
                        if (s.beginMediaEdit(m)) {
                            s.updateMediaPlacementDuringGesture(m) {
                                it.withDisplayWidth(rnd.nextInt(20, 150).toFloat(), preservePlaceholder = it.placeholderFixed)
                            }
                            if (rnd.nextBoolean()) s.endMediaEdit() else s.cancelMediaEdit()
                        }
                    }
                    8 -> { desc = "undo"; s.undo() }
                    else -> { desc = "redo"; s.redo() }
                }
                val page = s.layout(cfg, measurer)
                val errs = EditInvariants.check(s.article, page, s.caret, s.selectionAnchor)
                if (errs.isNotEmpty()) {
                    fail(
                        "seed=$seed step=$step cmd=$desc\n" + errs.joinToString("\n") +
                            "\nmedia=" + s.article.mediaPlacements +
                            "\nissues=" + page.issues
                    )
                }
                assertTrue(true)
            }
        }
    }
}
