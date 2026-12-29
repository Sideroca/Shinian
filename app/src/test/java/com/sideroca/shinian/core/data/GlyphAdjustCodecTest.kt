package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GlyphAdjustCodecTest {
    @Test
    fun glyphAdjustRoundTripsInV2() {
        val b = BlockId("t0")
        val adj = GlyphAdjust(0.25f, 0.5f, -0.1f, 0.3f, pitchDeg = 20f, rotationDeg = -35f)
        val a = Article(
            id = "a",
            blocks = mapOf(b to TextBlock(b, "ab", spans = listOf(TextSpan(0, 1, TextStyle(
                underline = true, underlineColor = 0xFFCC2222.toInt(),
                underlineOffsetEm = 0.2f, underlineWidthEm = 0.08f,
                glyphAdjust = adj, fontFamily = "wenkai"
            ))))),
            logicalOrder = listOf(b),
            streams = listOf(TextStream(StreamId("main"), 0, StreamAnchor(0f, 0f), listOf(b))),
            mediaPlacements = emptyMap()
        )
        val json = ArticleCodec.encode(a)
        val decoded = ArticleCodec.decode(json)
        assertNotNull(decoded)
        val block = decoded!!.blocks[b] as TextBlock
        assertEquals(adj, block.spans.single().style.glyphAdjust)
        assertEquals("wenkai", block.spans.single().style.fontFamily)
        val st = block.spans.single().style
        assertEquals(0xFFCC2222.toInt(), st.underlineColor)
        assertEquals(0.2f, st.underlineOffsetEm!!, 0.001f)
        assertEquals(0.08f, st.underlineWidthEm!!, 0.001f)
    }
}
