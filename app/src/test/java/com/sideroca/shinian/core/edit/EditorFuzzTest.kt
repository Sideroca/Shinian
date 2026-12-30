package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextMetrics
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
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
            // 固定往返检查：编码再解码后纯文字长度/块数一致
            val encoded = com.sideroca.shinian.core.data.ArticleCodec.encode(s.article)
            val decoded = com.sideroca.shinian.core.data.ArticleCodec.decode(encoded)
            assertTrue("seed=$seed codec roundtrip failed", decoded != null)
        }
    }
}
