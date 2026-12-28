package com.sideroca.shinian.core.data

import com.sideroca.shinian.core.edit.TextStyleOps
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.TextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyRichTextMigrationTest {

    @Test
    fun migratesPlainRichTextStylesFoldAndPreservesOriginalText() {
        val json = """
            {"t":"ab${'\uE000'}cd","s":[
              ["B",0,4,1.2],
              ["SZ",0,2,1.5],
              ["C",0,4,-16777216],
              ["Q",2,4,0],
              ["FOLD",2,3,"{\"t\":\"hidden text\",\"s\":[]}","折叠标题"]
            ]}
        """.trimIndent()
        val article = LegacyRichTextMigration.migrate("n1", "测试", json)
        assertTrue(article.validate().toString(), article.validate().isEmpty())
        val t = article.blocks[BlockId("t0")] as TextBlock
        assertEquals("ab\uE000cd", t.text)
        val st0 = TextStyleOps.styleAt(t, 0)
        assertEquals(1.2f, st0.bold, 0.01f)
        assertEquals(1.5f, st0.fontScale, 0.01f)
        assertEquals(-16777216, st0.color)
        assertTrue(TextStyleOps.styleAt(t, 3).quoteIndent > 0f)
        val fold = t.objects.single()
        assertEquals("fold", fold.kind)
        assertEquals(2, fold.start); assertEquals(3, fold.end)
        assertEquals("折叠标题", fold.payload["title"])
        assertEquals("{\"t\":\"hidden text\",\"s\":[]}", fold.payload["hidden"])
        // 新格式可无损保存/读回
        val back = ArticleCodec.decode(ArticleCodec.encode(article))
        assertNotNull(back)
        assertEquals(article, back)
    }

    @Test
    fun migratesMediaPlaceholderIntoFixedSpaceAndSeparateStreams() {
        val json = """
            {"t":"hello${'\uFFFC'}world","s":[
              ["B",0,5,1.0],
              ["IMG",5,6,100,"/tmp/pic.png","left",0,100,20,"round",8]
            ]}
        """.trimIndent()
        val article = LegacyRichTextMigration.migrate(
            "n2", "带图", json,
            LegacyRichTextMigration.Options(
                contentWidth = 360f, baseFontPx = 10f, density = 1f,
                mediaSizeProvider = LegacyRichTextMigration.MediaSizeProvider { kind, _, _, _ ->
                    if (kind == MediaKind.IMAGE) 100f to 80f else null
                }
            )
        )
        assertTrue(article.validate().toString(), article.validate().isEmpty())
        assertEquals(listOf(BlockId("t0"), BlockId("m0"), BlockId("t1")), article.logicalOrder)
        assertEquals("hello", (article.blocks[BlockId("t0")] as TextBlock).text)
        assertEquals("world", (article.blocks[BlockId("t1")] as TextBlock).text)
        val pl = article.mediaPlacements[BlockId("m0")]!!
        assertEquals(100f, pl.x, 0.01f); assertEquals(20f, pl.y, 0.01f)
        assertEquals(100f, pl.width, 0.01f); assertEquals(80f, pl.height, 0.01f)
        assertEquals(MediaShape.ROUND, pl.shape); assertEquals(8f, pl.cornerRadius, 0.01f)
        assertEquals(2, article.streams.size)
        assertEquals(BlockId("t0"), article.streams[0].blockIds.single())
        assertEquals(BlockId("t1"), article.streams[1].blockIds.single())
        assertTrue("媒体后文字应分到右侧流", article.streams[1].anchor.x > 300f)
        assertEquals(21f, article.streams[1].anchor.y, 0.01f)
    }

    @Test
    fun malformedLegacyJsonKeepsRawTextAndNeverCrashes() {
        val article = LegacyRichTextMigration.migrate("n3", "坏数据", "{broken json text")
        assertTrue(article.validate().isEmpty())
        val t = article.blocks[BlockId("t0")] as TextBlock
        assertEquals("{broken json text", t.text)
        val back = ArticleCodec.decode(ArticleCodec.encode(article))
        assertEquals(article, back)
    }
}
