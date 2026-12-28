package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleModelTest {
    @Test
    fun validArticlePassesValidation() {
        val tb = BlockId("t1"); val mb = BlockId("m1")
        val article = Article(
            id = "a",
            blocks = mapOf(tb to TextBlock(tb, "hello"), mb to MediaBlock(mb)),
            logicalOrder = listOf(tb, mb),
            streams = listOf(TextStream(StreamId("s"), 0, StreamAnchor(0f, 0f), listOf(tb))),
            mediaPlacements = mapOf(mb to MediaPlacement(0, 0f, 0f, 10f, 10f))
        )
        assertTrue(article.validate().toString(), article.validate().isEmpty())
    }

    @Test
    fun unassignedTextAndMissingPlacementAreReported() {
        val tb = BlockId("t1"); val mb = BlockId("m1")
        val article = Article(
            id = "a",
            blocks = mapOf(tb to TextBlock(tb, "hello"), mb to MediaBlock(mb)),
            logicalOrder = listOf(tb, mb),
            streams = emptyList(),
            mediaPlacements = emptyMap()
        )
        val errors = article.validate()
        assertTrue(errors.any { it.contains("文字块未分配文字流") })
        assertTrue(errors.any { it.contains("媒体块缺少空间位置") })
    }
}
