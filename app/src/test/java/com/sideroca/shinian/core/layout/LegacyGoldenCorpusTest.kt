package com.sideroca.shinian.core.layout

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamHome
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/**
 * LEGACY_RECT golden 兼容语料：
 * - 旧矩形路径逐行、逐字形、逐区域、命中/光标槽坐标固定；
 * - 覆盖多媒同排/满宽/堆叠/旋转/旧有限 home/混排字号/段距/行内对象/标点回挂。
 */
class LegacyGoldenCorpusTest {
    private class M : TextMeasurer {
        override fun base(fontSizePx: Float) = TextMetrics(0f, -fontSizePx, fontSizePx * 0.3f)
        override fun measure(codePoint: Int, fontSizePx: Float, style: TextStyle) =
            TextMetrics(10f, -fontSizePx, fontSizePx * 0.3f)
    }

    private val m = M()
    private val cfg = StreamLayoutConfig(
        contentWidth = 300f, baseFontPx = 10f,
        lineSpacingMultiplier = 1.1f, lineSpacingExtra = 1.5f,
        textMediaGapPx = 5f, minTextWidth = 7f, mediaVerticalPad = 4f
    )

    private fun f(v: Float): String = String.format(Locale.US, "%.4f", v)

    private fun snapshot(article: Article, page: PageLayoutResult): String {
        val sb = StringBuilder()
        sb.append("regions=")
        sb.append(page.regions.joinToString(";") { r ->
            "${f(r.x0)},${f(r.x1)},${f(r.y0)},${f(r.y1)},${r.caretOnly},${r.key}"
        })
        sb.append("\n")
        for (st in page.streams) {
            val reg = st.region
            sb.append("stream ").append(st.streamId.value)
                .append(" region=").append("${f(reg.x0)},${f(reg.x1)},${f(reg.y0)},${f(reg.y1)}")
                .append(" pending=").append(st.pending.joinToString(",") { "${it.blockId.value}:${it.start}-${it.end}" })
                .append(" pendingMinY=").append(st.pendingMinY?.let { f(it) } ?: "-")
                .append("\n")
            for (l in st.lines) {
                sb.append("  line ").append(l.rowIndex)
                    .append(" y=").append(f(l.y)).append(" h=").append(f(l.height))
                    .append(" base=").append(f(l.baseline))
                    .append(" x=").append(f(l.x0)).append("..").append(f(l.x1))
                    .append(" blk=").append(l.blockId.value).append(":").append(l.startOffset)
                    .append("-").append(l.endOffset)
                    .append(" soft=").append(l.softOverflow).append(" ghost=").append(l.isGhost)
                    .append(" rk=").append(l.regionKey)
                    .append(" glyphs=")
                    .append(l.glyphs.joinToString("|") { g ->
                        "${g.from}-${g.to}@${f(g.x)}+${f(g.width)}[${f(g.ascent)},${f(g.descent)}]${if (g.hang) "H" else ""}"
                    })
                    .append("\n")
            }
        }
        sb.append("media=")
        sb.append(page.media.joinToString(";") { pm ->
            val pl = pm.placement
            "${pm.blockId.value}@${f(pl.x)},${f(pl.y)},${f(pl.width)},${f(pl.height)},r${f(pl.rotationDeg)}"
        })
        sb.append("\n")
        val points = listOf(
            1f to 2f, 40f to 8f, 150f to 20f, 250f to 20f,
            20f to 70f, 150f to 110f, 280f to 110f, 10f to 180f
        )
        sb.append("hits=")
        sb.append(points.joinToString(";") { (x, y) ->
            val h = page.hitTest(x, y)
            val desc = when (h) {
                is PageHit.Caret -> {
                    val p = h.position
                    val g = page.resolveCaret(p)
                    "C:${p.streamId.value}:${p.blockId?.value}:${p.offsetInBlock}:${p.affinity}:${p.rowHint}:v${p.virtualY?.let { f(it) } ?: "-"}" +
                        (g?.let { ":g${f(it.x)},${f(it.top)},${f(it.bottom)},r${it.rowIndex}" } ?: ":g-")
                }
                is PageHit.Media -> "M:${h.blockId.value}:${h.before}"
                PageHit.None -> "N"
            }
            "(${f(x)},${f(y)})->$desc"
        })
        sb.append("\nslots=")
        val blockIds = article.streams.flatMap { it.blockIds }.distinct()
        for (bid in blockIds) {
            val b = article.blocks[bid] as? TextBlock ?: continue
            val offs = listOf(0, 1, 2, 5, 10, b.text.length).filter { it in 0..b.text.length }.distinct()
            for (off in offs) {
                val slots = page.caretSlots(StreamId(""), bid, off)
                if (slots.isNotEmpty()) {
                    sb.append("${bid.value}:$off=[")
                    sb.append(slots.joinToString(",") { "r${it.rowIndex}@${f(it.x)},${f(it.top)},${f(it.bottom)}" })
                    sb.append("]")
                }
            }
        }
        sb.append("\nissues=").append(page.issues.joinToString("|"))
        return sb.toString()
    }

    private fun multiMediaArticle(): Article {
        val l = BlockId("l"); val c = BlockId("c"); val r = BlockId("r")
        val m1 = BlockId("m1"); val m2 = BlockId("m2")
        return Article(
            id = "multi",
            blocks = mapOf(
                l to TextBlock(l, "L".repeat(18)),
                c to TextBlock(c, "中".repeat(12), spans = listOf(TextSpan(0, 6, TextStyle(fontScale = 1.5f)))),
                r to TextBlock(r, "R".repeat(15)),
                m1 to MediaBlock(m1, MediaKind.IMAGE),
                m2 to MediaBlock(m2, MediaKind.VIDEO)
            ),
            logicalOrder = listOf(l, m1, c, m2, r),
            streams = listOf(
                TextStream(StreamId("left"), 0, StreamAnchor(1f, 1f), listOf(l), StreamHome(0f, 15f, 12f, 82f)),
                TextStream(StreamId("mid"), 0, StreamAnchor(140f, 1f), listOf(c), StreamHome(100f, 180f, 25f, 82f)),
                TextStream(StreamId("right"), 0, StreamAnchor(299f, 1f), listOf(r), StreamHome(285f, 300f, 25f, 110f))
            ),
            mediaPlacements = mapOf(
                m1 to MediaPlacement(0, 20f, 12f, 75f, 70f),
                m2 to MediaPlacement(0, 185f, 25f, 95f, 85f)
            )
        )
    }

    private fun stackedArticle(): Article {
        val b = BlockId("b"); val mw = BlockId("mw"); val ms = BlockId("ms")
        val text = "abc。def\n".repeat(3) + "tail\uE004end"
        val block = TextBlock(
            id = b,
            text = text,
            spans = listOf(
                TextSpan(0, 4, TextStyle(fontScale = 1.8f, quoteIndent = 14f, paragraphGapPx = 7f)),
                TextSpan(5, 9, TextStyle(fontScale = 0.8f))
            ),
            objects = listOf(
                InlineObject(BlockId("o1"), text.indexOf('\uE004'), text.indexOf('\uE004') + 1,
                    width = 34f, ascent = -18f, descent = 4f, kind = "fold", payload = mapOf("title" to "折"))
            )
        )
        return Article(
            id = "stacked",
            blocks = mapOf(b to block, mw to MediaBlock(mw, MediaKind.IMAGE), ms to MediaBlock(ms, MediaKind.IMAGE)),
            logicalOrder = listOf(b, mw, ms),
            streams = listOf(
                TextStream(StreamId("main"), 0, StreamAnchor(1f, 1f), listOf(b), StreamHome(0f, 300f, 0f, 40f))
            ),
            mediaPlacements = mapOf(
                mw to MediaPlacement(0, 0f, 35f, 300f, 30f),
                ms to MediaPlacement(0, 60f, 100f, 70f, 55f)
            )
        )
    }

    @Test
    fun defaultLayoutModeIsLegacyAndMatchesExplicitLegacy() {
        val a = multiMediaArticle()
        val pDefault = ArticleLayout.layout(a, 0, cfg, m)
        val pExplicit = ArticleLayout.layout(a, 0, cfg.copy(layoutMode = LayoutMode.LEGACY_RECT), m)
        assertEquals(snapshot(a, pDefault), snapshot(a, pExplicit))
    }

    @Test
    fun legacyGoldenSnapshotMatches() {
        val a1 = multiMediaArticle()
        val p1 = ArticleLayout.layout(a1, 0, cfg, m)
        val a2 = stackedArticle()
        val p2 = ArticleLayout.layout(a2, 0, cfg, m)
        val out = ("=== multi ===\n" + snapshot(a1, p1) + "\n=== stacked ===\n" + snapshot(a2, p2)).trim()
        assertEquals(EXPECTED_LEGACY_GOLDEN.trim(), out)
    }
}

private val EXPECTED_LEGACY_GOLDEN = """=== multi ===
regions=0.0000,300.0000,0.0000,12.0000,false,null;0.0000,15.0000,12.0000,25.0000,false,null;100.0000,300.0000,12.0000,25.0000,false,null;0.0000,15.0000,25.0000,82.0000,false,null;100.0000,180.0000,25.0000,82.0000,false,null;285.0000,300.0000,25.0000,82.0000,false,null;0.0000,180.0000,82.0000,110.0000,false,null;285.0000,300.0000,82.0000,110.0000,false,null;0.0000,300.0000,114.0000,340282346638528860000000000000000000000.0000,false,null
stream left region=0.0000,15.0000,12.0000,25.0000 pending= pendingMinY=-
  line 0 y=12.0000 h=15.8000 base=22.0000 x=0.0000..15.0000 blk=l:0-1 soft=true ghost=false rk=null glyphs=0-1@0.0000+10.0000[-10.0000,3.0000]
  line 1 y=27.8000 h=15.8000 base=37.8000 x=0.0000..15.0000 blk=l:1-2 soft=false ghost=false rk=null glyphs=1-2@0.0000+10.0000[-10.0000,3.0000]
  line 2 y=43.6000 h=15.8000 base=53.6000 x=0.0000..15.0000 blk=l:2-3 soft=false ghost=false rk=null glyphs=2-3@0.0000+10.0000[-10.0000,3.0000]
  line 3 y=59.4000 h=15.8000 base=69.4000 x=0.0000..15.0000 blk=l:3-4 soft=false ghost=false rk=null glyphs=3-4@0.0000+10.0000[-10.0000,3.0000]
  line 4 y=75.2000 h=15.8000 base=85.2000 x=0.0000..15.0000 blk=l:4-5 soft=true ghost=false rk=null glyphs=4-5@0.0000+10.0000[-10.0000,3.0000]
  line 5 y=91.0000 h=15.8000 base=101.0000 x=0.0000..180.0000 blk=l:5-18 soft=false ghost=false rk=null glyphs=5-6@0.0000+10.0000[-10.0000,3.0000]|6-7@10.0000+10.0000[-10.0000,3.0000]|7-8@20.0000+10.0000[-10.0000,3.0000]|8-9@30.0000+10.0000[-10.0000,3.0000]|9-10@40.0000+10.0000[-10.0000,3.0000]|10-11@50.0000+10.0000[-10.0000,3.0000]|11-12@60.0000+10.0000[-10.0000,3.0000]|12-13@70.0000+10.0000[-10.0000,3.0000]|13-14@80.0000+10.0000[-10.0000,3.0000]|14-15@90.0000+10.0000[-10.0000,3.0000]|15-16@100.0000+10.0000[-10.0000,3.0000]|16-17@110.0000+10.0000[-10.0000,3.0000]|17-18@120.0000+10.0000[-10.0000,3.0000]
stream mid region=100.0000,180.0000,25.0000,82.0000 pending= pendingMinY=-
  line 0 y=25.0000 h=22.9500 base=40.0000 x=100.0000..180.0000 blk=c:0-8 soft=false ghost=false rk=null glyphs=0-1@100.0000+10.0000[-15.0000,4.5000]|1-2@110.0000+10.0000[-15.0000,4.5000]|2-3@120.0000+10.0000[-15.0000,4.5000]|3-4@130.0000+10.0000[-15.0000,4.5000]|4-5@140.0000+10.0000[-15.0000,4.5000]|5-6@150.0000+10.0000[-15.0000,4.5000]|6-7@160.0000+10.0000[-10.0000,3.0000]|7-8@170.0000+10.0000[-10.0000,3.0000]
  line 1 y=47.9500 h=15.8000 base=57.9500 x=100.0000..180.0000 blk=c:8-12 soft=false ghost=false rk=null glyphs=8-9@100.0000+10.0000[-10.0000,3.0000]|9-10@110.0000+10.0000[-10.0000,3.0000]|10-11@120.0000+10.0000[-10.0000,3.0000]|11-12@130.0000+10.0000[-10.0000,3.0000]
stream right region=285.0000,300.0000,25.0000,82.0000 pending= pendingMinY=-
  line 0 y=25.0000 h=15.8000 base=35.0000 x=285.0000..300.0000 blk=r:0-1 soft=false ghost=false rk=null glyphs=0-1@285.0000+10.0000[-10.0000,3.0000]
  line 1 y=40.8000 h=15.8000 base=50.8000 x=285.0000..300.0000 blk=r:1-2 soft=false ghost=false rk=null glyphs=1-2@285.0000+10.0000[-10.0000,3.0000]
  line 2 y=56.6000 h=15.8000 base=66.6000 x=285.0000..300.0000 blk=r:2-3 soft=false ghost=false rk=null glyphs=2-3@285.0000+10.0000[-10.0000,3.0000]
  line 3 y=72.4000 h=15.8000 base=82.4000 x=285.0000..300.0000 blk=r:3-4 soft=true ghost=false rk=null glyphs=3-4@285.0000+10.0000[-10.0000,3.0000]
  line 4 y=88.2000 h=15.8000 base=98.2000 x=285.0000..300.0000 blk=r:4-5 soft=false ghost=false rk=null glyphs=4-5@285.0000+10.0000[-10.0000,3.0000]
  line 5 y=104.0000 h=15.8000 base=114.0000 x=285.0000..300.0000 blk=r:5-6 soft=true ghost=false rk=null glyphs=5-6@285.0000+10.0000[-10.0000,3.0000]
  line 6 y=119.8000 h=15.8000 base=129.8000 x=0.0000..300.0000 blk=r:6-15 soft=false ghost=false rk=null glyphs=6-7@0.0000+10.0000[-10.0000,3.0000]|7-8@10.0000+10.0000[-10.0000,3.0000]|8-9@20.0000+10.0000[-10.0000,3.0000]|9-10@30.0000+10.0000[-10.0000,3.0000]|10-11@40.0000+10.0000[-10.0000,3.0000]|11-12@50.0000+10.0000[-10.0000,3.0000]|12-13@60.0000+10.0000[-10.0000,3.0000]|13-14@70.0000+10.0000[-10.0000,3.0000]|14-15@80.0000+10.0000[-10.0000,3.0000]
stream __empty_0_0_43960000_0_41400000 region=0.0000,300.0000,0.0000,12.0000 pending= pendingMinY=-
stream __empty_0_42c80000_43960000_41400000_41c80000 region=100.0000,300.0000,12.0000,25.0000 pending= pendingMinY=-
stream __empty_0_0_41700000_41c80000_42a40000 region=0.0000,15.0000,25.0000,82.0000 pending= pendingMinY=-
stream __empty_0_0_43340000_42a40000_42dc0000 region=0.0000,180.0000,82.0000,110.0000 pending= pendingMinY=-
stream __empty_0_438e8000_43960000_42a40000_42dc0000 region=285.0000,300.0000,82.0000,110.0000 pending= pendingMinY=-
stream __empty_0_0_43960000_42e40000_7f7fffff region=0.0000,300.0000,114.0000,340282346638528860000000000000000000000.0000 pending= pendingMinY=-
media=m1@20.0000,12.0000,75.0000,70.0000,r0.0000;m2@185.0000,25.0000,95.0000,85.0000,r0.0000
hits=(1.0000,2.0000)->C:__empty_0_0_43960000_0_41400000:null:0:DOWNSTREAM:-1:v0.0000:g0.0000,0.0000,15.8000,r0;(40.0000,8.0000)->C:__empty_0_0_43960000_0_41400000:null:0:DOWNSTREAM:-1:v0.0000:g0.0000,0.0000,15.8000,r0;(150.0000,20.0000)->C:__empty_0_42c80000_43960000_41400000_41c80000:null:0:DOWNSTREAM:-1:v12.0000:g100.0000,12.0000,27.8000,r0;(250.0000,20.0000)->C:__empty_0_42c80000_43960000_41400000_41c80000:null:0:DOWNSTREAM:-1:v12.0000:g100.0000,12.0000,27.8000,r0;(20.0000,70.0000)->M:m1:true;(150.0000,110.0000)->C:right:r:5:UPSTREAM:5:v-:g285.0000,104.0000,117.0000,r5;(280.0000,110.0000)->M:m2:false;(10.0000,180.0000)->C:right:null:0:DOWNSTREAM:-1:v167.2000:g285.0000,167.2000,183.0000,r9
slots=l:0=[r0@0.0000,12.0000,25.0000]l:1=[r0@10.0000,12.0000,25.0000,r1@0.0000,27.8000,40.8000]l:2=[r1@10.0000,27.8000,40.8000,r2@0.0000,43.6000,56.6000]l:5=[r4@10.0000,75.2000,88.2000,r5@0.0000,91.0000,104.0000]l:10=[r5@50.0000,91.0000,104.0000]l:18=[r5@130.0000,91.0000,104.0000]c:0=[r0@100.0000,25.0000,44.5000]c:1=[r0@110.0000,25.0000,44.5000]c:2=[r0@120.0000,25.0000,44.5000]c:5=[r0@150.0000,25.0000,44.5000]c:10=[r1@120.0000,47.9500,60.9500]c:12=[r1@140.0000,47.9500,60.9500]r:0=[r0@285.0000,25.0000,38.0000]r:1=[r0@295.0000,25.0000,38.0000,r1@285.0000,40.8000,53.8000]r:2=[r1@295.0000,40.8000,53.8000,r2@285.0000,56.6000,69.6000]r:5=[r4@295.0000,88.2000,101.2000,r5@285.0000,104.0000,117.0000]r:10=[r6@40.0000,119.8000,132.8000]r:15=[r6@90.0000,119.8000,132.8000]
issues=
=== stacked ===
regions=0.0000,300.0000,0.0000,35.0000,false,null;0.0000,300.0000,69.0000,100.0000,false,null;0.0000,55.0000,100.0000,155.0000,false,null;135.0000,300.0000,100.0000,155.0000,false,null;0.0000,300.0000,159.0000,340282346638528860000000000000000000000.0000,false,null
stream main region=0.0000,300.0000,0.0000,35.0000 pending= pendingMinY=110.5000
  line 0 y=0.0000 h=27.2400 base=18.0000 x=14.0000..300.0000 blk=b:0-7 soft=false ghost=false rk=null glyphs=0-1@14.0000+10.0000[-18.0000,5.4000]|1-2@24.0000+10.0000[-18.0000,5.4000]|2-3@34.0000+10.0000[-18.0000,5.4000]|3-4@44.0000+10.0000[-18.0000,5.4000]|4-5@54.0000+10.0000[-10.0000,3.0000]|5-6@64.0000+10.0000[-8.0000,2.4000]|6-7@74.0000+10.0000[-8.0000,2.4000]
  line 1 y=27.2400 h=15.8000 base=37.2400 x=0.0000..300.0000 blk=b:8-15 soft=true ghost=false rk=null glyphs=8-9@0.0000+10.0000[-8.0000,2.4000]|9-10@10.0000+10.0000[-10.0000,3.0000]|10-11@20.0000+10.0000[-10.0000,3.0000]|11-12@30.0000+10.0000[-10.0000,3.0000]|12-13@40.0000+10.0000[-10.0000,3.0000]|13-14@50.0000+10.0000[-10.0000,3.0000]|14-15@60.0000+10.0000[-10.0000,3.0000]
  line 2 y=69.0000 h=15.8000 base=79.0000 x=0.0000..300.0000 blk=b:16-23 soft=false ghost=false rk=null glyphs=16-17@0.0000+10.0000[-10.0000,3.0000]|17-18@10.0000+10.0000[-10.0000,3.0000]|18-19@20.0000+10.0000[-10.0000,3.0000]|19-20@30.0000+10.0000[-10.0000,3.0000]|20-21@40.0000+10.0000[-10.0000,3.0000]|21-22@50.0000+10.0000[-10.0000,3.0000]|22-23@60.0000+10.0000[-10.0000,3.0000]
  line 3 y=84.8000 h=25.7000 base=102.8000 x=0.0000..300.0000 blk=b:24-32 soft=true ghost=false rk=null glyphs=24-25@0.0000+10.0000[-10.0000,3.0000]|25-26@10.0000+10.0000[-10.0000,3.0000]|26-27@20.0000+10.0000[-10.0000,3.0000]|27-28@30.0000+10.0000[-10.0000,3.0000]|28-29@40.0000+34.0000[-18.0000,4.0000]|29-30@74.0000+10.0000[-10.0000,3.0000]|30-31@84.0000+10.0000[-10.0000,3.0000]|31-32@94.0000+10.0000[-10.0000,3.0000]
stream __empty_0_0_43960000_428a0000_42c80000 region=0.0000,300.0000,69.0000,100.0000 pending= pendingMinY=-
stream __empty_0_0_425c0000_42c80000_431b0000 region=0.0000,55.0000,100.0000,155.0000 pending= pendingMinY=-
stream __empty_0_43070000_43960000_42c80000_431b0000 region=135.0000,300.0000,100.0000,155.0000 pending= pendingMinY=-
stream __empty_0_0_43960000_431f0000_7f7fffff region=0.0000,300.0000,159.0000,340282346638528860000000000000000000000.0000 pending= pendingMinY=-
media=mw@0.0000,35.0000,300.0000,30.0000,r0.0000;ms@60.0000,100.0000,70.0000,55.0000,r0.0000
hits=(1.0000,2.0000)->C:main:b:0:UPSTREAM:0:v-:g14.0000,0.0000,23.4000,r0;(40.0000,8.0000)->C:main:b:3:DOWNSTREAM:0:v-:g44.0000,0.0000,23.4000,r0;(150.0000,20.0000)->C:main:b:7:DOWNSTREAM:0:v-:g84.0000,10.0000,20.4000,r0;(250.0000,20.0000)->C:main:b:7:DOWNSTREAM:0:v-:g84.0000,10.0000,20.4000,r0;(20.0000,70.0000)->C:main:b:18:DOWNSTREAM:2:v-:g20.0000,69.0000,82.0000,r2;(150.0000,110.0000)->C:__empty_0_43070000_43960000_42c80000_431b0000:null:0:DOWNSTREAM:-1:v100.0000:g135.0000,100.0000,115.8000,r0;(280.0000,110.0000)->C:__empty_0_43070000_43960000_42c80000_431b0000:null:0:DOWNSTREAM:-1:v100.0000:g135.0000,100.0000,115.8000,r0;(10.0000,180.0000)->C:__empty_0_0_43960000_431f0000_7f7fffff:null:0:DOWNSTREAM:-1:v159.0000:g0.0000,159.0000,174.8000,r0
slots=b:0=[r0@14.0000,0.0000,23.4000]b:1=[r0@24.0000,0.0000,23.4000]b:2=[r0@34.0000,0.0000,23.4000]b:5=[r0@64.0000,8.0000,21.0000]b:10=[r1@20.0000,27.2400,40.2400]b:32=[r3@104.0000,92.8000,105.8000]
issues="""
