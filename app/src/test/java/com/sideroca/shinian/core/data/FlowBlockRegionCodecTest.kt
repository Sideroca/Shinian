package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.flow.FlowPoint
import com.sideroca.shinian.core.flow.FlowRegion
import com.sideroca.shinian.core.flow.FlowRing
import com.sideroca.shinian.core.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FlowBlockRegionCodecTest {
    private val r1 = FlowRegion("r1", 0, listOf(FlowRing(listOf(
        FlowPoint(0f, 0f), FlowPoint(100f, 0f), FlowPoint(100f, 60f), FlowPoint(0f, 60f)
    ))), 0, referenceWidth = 100f)

    @Test fun decodeSanitizesGhostBlockAndMissingRegionOwners() {
        val b1 = BlockId("b1")
        val b2 = BlockId("b2")
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "a"), b2 to TextBlock(b2, "b")),
            logicalOrder = listOf(b1, b2),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1, b2))),
            mediaPlacements = emptyMap(),
            flowRegions = listOf(r1),
            flowBlockRegions = mapOf(
                b1 to "r1",
                b2 to "missing_region",
                BlockId("ghost") to "r1"
            )
        )
        val json = ArticleCodec.encode(article)
        val decoded = ArticleCodec.decode(json)!!
        assertEquals(mapOf(b1 to "r1"), decoded.flowBlockRegions)
        assertEquals(1, decoded.flowRegions.size)
    }

    @Test fun validBlockRegionsRoundTrip() {
        val b1 = BlockId("b1")
        val article = Article(
            "a",
            blocks = mapOf(b1 to TextBlock(b1, "abc")),
            logicalOrder = listOf(b1),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(1f, 1f), listOf(b1))),
            mediaPlacements = emptyMap(),
            flowRegions = listOf(r1),
            flowBlockRegions = mapOf(b1 to "r1")
        )
        val decoded = ArticleCodec.decode(ArticleCodec.encode(article))!!
        assertEquals(mapOf(b1 to "r1"), decoded.flowBlockRegions)
        assertEquals("r1", decoded.flowRegions.single().id)
    }
}
