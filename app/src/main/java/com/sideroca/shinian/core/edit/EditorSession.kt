package com.sideroca.shinian.core.edit

import com.sideroca.shinian.core.flow.FlowBlockRegionMaintenance
import com.sideroca.shinian.core.flow.FlowPageAdapter
import com.sideroca.shinian.core.flow.FlowPageLayout
import com.sideroca.shinian.core.flow.FlowRegionLineGrid
import com.sideroca.shinian.core.layout.ArticleLayout
import com.sideroca.shinian.core.layout.CaretAffinity
import com.sideroca.shinian.core.layout.CaretPosition
import com.sideroca.shinian.core.layout.LayoutMode
import com.sideroca.shinian.core.layout.LineBox
import com.sideroca.shinian.core.media.MediaCaretDeletionRule
import com.sideroca.shinian.core.media.MediaCollisionSolver
import com.sideroca.shinian.core.media.MediaDeleteDirection
import com.sideroca.shinian.core.media.MediaFit
import com.sideroca.shinian.core.media.MediaInsertionRule
import com.sideroca.shinian.core.layout.PageHit
import com.sideroca.shinian.core.layout.PageLayoutResult
import com.sideroca.shinian.core.layout.StreamLayoutConfig
import com.sideroca.shinian.core.layout.TextMeasurer
import com.sideroca.shinian.core.layout.TextRegions
import com.sideroca.shinian.core.layout.XSpan
import com.sideroca.shinian.core.layout.MediaRect
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.StreamAnchor
import com.sideroca.shinian.core.model.StreamId
import com.sideroca.shinian.core.model.TextBlock
import com.sideroca.shinian.core.model.TextSpan
import com.sideroca.shinian.core.model.TextStream
import com.sideroca.shinian.core.model.TextStyle

/** 显式数据体检结果：清掉无效 FlowBreak / 归属引用的条数。 */
data class FlowSanitizeResult(
    val removedBreaks: Int,
    val removedOwners: Int,
    val changed: Boolean
)

/**
 * 终局编辑会话（纯模型，不依赖 Android）：
 * - 唯一文档是 Article；
 * - 光标是完整 CaretPosition；
 * - 所有修改都进撤销栈；
 * - 空区域点击得到虚拟写作位置；第一次输入才在对应文字流里生成真正的文字块/空行。
 */
class EditorSession(
    initialArticle: Article,
    initialCaret: CaretPosition? = null,
    initialPageIndex: Int = 0
) {
    var pageIndex: Int = initialPageIndex
        private set
    /** 单调递增文档版本号：任何 Article 实际变化（含 undo/redo 恢复）都递增，不回退。 */
    private var documentRevision: Long = 0L
    var article: Article = initialArticle
        private set(value) {
            if (field != value) {
                field = value
                documentRevision++
            }
        }
    var caret: CaretPosition? = initialCaret
        private set
    var selectedMedia: BlockId? = null
        private set
    /** 选区另一端；caret 始终是焦点端。null 表示没有选区。 */
    var selectionAnchor: CaretPosition? = null
        private set
    /** 无选区时点击格式按钮（B/I/U/字色等）暂存给下一次输入使用的样式。 */
    var pendingStyle: TextStyle? = null
        private set
    /** 新输入文字的持久化默认（字号/透明度…）；null 字段不覆盖继承样式。 */
    var textDefaults: com.sideroca.shinian.core.model.TextDefaults? = null

    private data class Snapshot(
        val article: Article,
        val caret: CaretPosition?,
        val selectionAnchor: CaretPosition?,
        val selectedMedia: BlockId?,
        val pageIndex: Int = 0
    )

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var restoring = false
    private var idCounter = 0
    private var mediaGestureSnapshot: Snapshot? = null
    private var mediaGestureBlock: BlockId? = null
    private var lastLayoutConfig: StreamLayoutConfig? = null
    private var lastMeasurer: TextMeasurer? = null
    private var measurerCacheSource: TextMeasurer? = null
    private var measurerCacheWrapped: TextMeasurer? = null

    /** 同一 measurer 源对象跨编辑复用测量缓存（长文本连续删字/输入避免每次全量重测）。 */
    private fun cachedMeasurer(measurer: TextMeasurer): TextMeasurer {
        if (measurerCacheSource === measurer && measurerCacheWrapped != null) {
            return measurerCacheWrapped!!
        }
        val wrapped = com.sideroca.shinian.core.layout.MemoizingTextMeasurer(measurer)
        measurerCacheSource = measurer
        measurerCacheWrapped = wrapped
        return wrapped
    }
    private var lastFallback: Map<StreamId, StreamId> = emptyMap()
    private var lastPage: PageLayoutResult? = null
    private var lastPageArticle: Article? = null
    private var lastFlowPage: FlowPageLayout? = null
    private var glyphPreviewSnapshot: Snapshot? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size
    val redoDepth: Int get() = redoStack.size

    /** 当前文档单调 revision（AI 命令 expectedRevision/state 用）。 */
    fun revision(): Long = documentRevision

    fun pageCount(): Int {
        val fromStreams = article.streams.maxOfOrNull { it.pageIndex + 1 } ?: 0
        return fromStreams.coerceAtLeast(1)
    }

    /** 切换当前编辑页；光标放到该页第一条文字流开头，没有文字流时留空。 */
    fun goToPage(index: Int): Boolean {
        if (index < 0 || index >= pageCount()) return false
        pageIndex = index
        selectionAnchor = null
        selectedMedia = null
        val stream = article.streams.firstOrNull { it.pageIndex == index }
        caret = if (stream != null) {
            val firstBlock = stream.blockIds.firstOrNull()
            if (firstBlock != null && article.blocks[firstBlock] is TextBlock) {
                CaretPosition(pageIndex, stream.id, firstBlock, 0, CaretAffinity.UPSTREAM)
            } else {
                CaretPosition(pageIndex, stream.id, null, 0, CaretAffinity.DOWNSTREAM, virtualY = stream.anchor.y, virtualRowIndex = 0)
            }
        } else null
        return true
    }

    /**
     * 新建一页：在当前最大页之后追加分页块、新的空文字流与空文字块，并切到新页。
     * 返回新页号；失败返回 null。进撤销栈。
     */
    fun newPage(): Int? {
        val newPage = pageCount()
        val newBlockId = nextBlockId("t")
        val newPageBreakId = nextBlockId("pb")
        val streamId = nextStreamId()
        pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[newPageBreakId] = com.sideroca.shinian.core.model.PageBreakBlock(newPageBreakId)
        newBlocks[newBlockId] = TextBlock(newBlockId, "")
        val newOrder = article.logicalOrder + newPageBreakId + newBlockId
        val newStream = TextStream(
            id = streamId,
            pageIndex = newPage,
            anchor = com.sideroca.shinian.core.model.StreamAnchor(1f, 1f),
            blockIds = listOf(newBlockId)
        )
        article = article.copy(
            blocks = newBlocks,
            logicalOrder = newOrder,
            streams = article.streams + newStream
        )
        pageIndex = newPage
        caret = CaretPosition(newPage, streamId, newBlockId, 0, CaretAffinity.DOWNSTREAM)
        selectionAnchor = null
        selectedMedia = null
        return newPage
    }

    /**
     * 删除整页：移除该页所有文字流/文字块/媒体/分页标记，后续页号前移一位；切到相邻页。
     * 进撤销栈；至少保留一页（调用方/这里都保护）。
     */
    fun deletePage(index: Int): Boolean {
        if (index < 0 || index >= pageCount()) return false
        if (article.streams.none { it.pageIndex != index }) return false
        val pageStreams = article.streams.filter { it.pageIndex == index }
        val mediaIds = article.mediaPlacements.filterValues { it.pageIndex == index }.keys
        val removeIds = (pageStreams.flatMap { it.blockIds } + mediaIds).toSet()
        pushUndo()
        val order = article.logicalOrder
        var pbId: BlockId? = null
        val firstIdx = removeIds.mapNotNull { order.indexOf(it).takeIf { i -> i >= 0 } }.minOrNull()
        if (firstIdx != null) {
            for (i in firstIdx - 1 downTo 0) {
                val candidate = order[i]
                if (article.blocks[candidate] is com.sideroca.shinian.core.model.PageBreakBlock) {
                    pbId = candidate
                    break
                }
            }
        }
        val newBlocks = LinkedHashMap(article.blocks)
        for (id in removeIds) newBlocks.remove(id)
        if (pbId != null) newBlocks.remove(pbId)
        val newStreams = article.streams.filter { it.pageIndex != index }.map { st ->
            if (st.pageIndex > index) st.copy(pageIndex = st.pageIndex - 1) else st
        }
        val newPlacements = LinkedHashMap<BlockId, MediaPlacement>()
        for ((id, pl) in article.mediaPlacements) {
            if (id in removeIds) continue
            newPlacements[id] = if (pl.pageIndex > index) pl.copy(pageIndex = pl.pageIndex - 1) else pl
        }
        var newOrder = article.logicalOrder.filter { it !in removeIds && it != pbId }
        if (index == 0 && newOrder.firstOrNull()?.let { article.blocks[it] is com.sideroca.shinian.core.model.PageBreakBlock } == true) {
            newOrder = newOrder.drop(1)
        }
        val newRegions = article.flowRegions
            .filter { it.pageIndex != index }
            .map { if (it.pageIndex > index) it.copy(pageIndex = it.pageIndex - 1) else it }
        val cleanedOwners = FlowBlockRegionMaintenance.sanitize(
            article.flowBlockRegions, newBlocks, newRegions.mapTo(HashSet()) { it.id }
        )
        val cleanedBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(
            article.flowBreaks.filterNot { it.blockId in removeIds }, newBlocks
        )
        article = article.copy(
            blocks = newBlocks,
            logicalOrder = newOrder,
            streams = newStreams,
            mediaPlacements = newPlacements,
            flowRegions = newRegions,
            flowBreaks = cleanedBreaks,
            flowBlockRegions = cleanedOwners
        )
        val pages = pageCount()
        val oldCurrent = pageIndex
        val targetPage = when {
            oldCurrent > index -> oldCurrent - 1
            oldCurrent < index -> oldCurrent
            else -> index
        }
        pageIndex = targetPage.coerceIn(0, (pages - 1).coerceAtLeast(0))
        val stream = newStreams.firstOrNull { it.pageIndex == pageIndex }
        caret = if (stream != null) {
            val first = stream.blockIds.firstOrNull()
            if (first != null && newBlocks[first] is TextBlock) {
                CaretPosition(pageIndex, stream.id, first, 0, CaretAffinity.UPSTREAM)
            } else {
                CaretPosition(pageIndex, stream.id, null, 0, CaretAffinity.DOWNSTREAM, virtualY = stream.anchor.y, virtualRowIndex = 0)
            }
        } else null
        selectionAnchor = null
        selectedMedia = null
        pendingStyle = null
        return true
    }

    private inline fun <T> countedLayout(block: () -> T): T {
        val perf = EditorPerfCounters.enabled
        if (perf) EditorPerfCounters.layoutCalls++
        val t0 = if (perf) System.nanoTime() else 0L
        try {
            return block()
        } finally {
            if (perf) EditorPerfCounters.layoutNanos += System.nanoTime() - t0
        }
    }

    fun layout(
        config: StreamLayoutConfig,
        measurer: TextMeasurer,
        fallback: Map<StreamId, StreamId> = emptyMap()
    ): PageLayoutResult {
        val layoutMeasurer = cachedMeasurer(measurer)
        lastLayoutConfig = config
        lastMeasurer = layoutMeasurer
        lastFallback = fallback
        if (flowModeActive()) {
            val fp = countedLayout { FlowPageAdapter.layout(article, pageIndex, config, layoutMeasurer) }
            if (fp != null) {
                lastFlowPage = fp
                lastPage = fp.page
                lastPageArticle = article
                caret = FlowPageAdapter.withCaretHints(fp, caret)
                return fp.page
            }
        }
        lastFlowPage = null
        val page = countedLayout { ArticleLayout.layout(article, pageIndex, config, layoutMeasurer, fallback) }
        // 首次排版时记下每条文字流的原区域 home（只补 null，不改已有 home）。
        // 新语义：home 只存列偏好 x0/x1 + 起始 y0；y1 仅兼容旧数据保存，布局不再用它截断。
        var homeChanged = false
        val newStreams = article.streams.map { st ->
            // simpleFlow：排版不再回写 home（避免媒体铺满/区域塌缩时把临时区域记成永久原区域）
            if (!config.simpleFlow && st.pageIndex == pageIndex && st.home == null && !st.id.value.startsWith("__empty")) {
                val res = page.stream(st.id)
                val r = res?.region
                if (r != null) {
                    val span = if (config.layoutMode == LayoutMode.LEGACY_RECT) null
                    else r.geometry.spansAt(r.y0.coerceAtLeast(0f)).firstOrNull()
                        ?: r.geometry.spansAt(r.y0.coerceAtLeast(0f) + 0.5f).firstOrNull()
                    val hx0 = span?.x0 ?: r.x0
                    val hx1 = span?.x1 ?: r.x1
                    if (hx1 > hx0 + 0.5f) {
                        homeChanged = true
                        val y1 = if (r.y1 > 1e7f) 1e7f else r.y1
                        st.copy(home = com.sideroca.shinian.core.model.StreamHome(hx0, hx1, r.y0.coerceAtLeast(0f), y1))
                    } else st
                } else st
            } else st
        }
        if (homeChanged) article = article.copy(streams = newStreams)
        lastPage = page
        lastPageArticle = article
        return page
    }

    /**
     * 取当前文档的排版结果：
     * - 缓存与当前 article 对得上才复用；
     * - 编辑/删除媒体后旧缓存一律失效，用上次布局配置与测量器按当前文档重算，
     *   绝不把旧布局的行/媒体/光标槽拿去决定下一次删除（避免 stale page 双删/闪烁）。
     */
    private fun simpleFlowNow(): Boolean = lastLayoutConfig?.simpleFlow == true

    private fun currentPageOrNull(): PageLayoutResult? {
        val cached = lastPage
        if (cached != null && lastPageArticle === article) return cached
        val cfg = lastLayoutConfig ?: return null
        val measurer = lastMeasurer ?: return null
        if (flowModeActive()) {
            val fp = countedLayout { FlowPageAdapter.layout(article, pageIndex, cfg, measurer) }
            if (fp != null) {
                lastFlowPage = fp
                lastPage = fp.page
                lastPageArticle = article
                caret = FlowPageAdapter.withCaretHints(fp, caret)
                return fp.page
            }
        }
        lastFlowPage = null
        val fresh = countedLayout { ArticleLayout.layout(article, pageIndex, cfg, measurer, lastFallback) }
        lastPage = fresh
        lastPageArticle = article
        return fresh
    }

    private fun invalidateLayoutCache() {
        lastPage = null
        lastPageArticle = null
        lastFlowPage = null
    }

    /** 画图 UI/AI 添加手画区域（同一套几何 sanitize/撤销/缓存失效）。 */
    fun addFlowRegion(region: com.sideroca.shinian.core.flow.FlowRegion): Boolean {
        val clean = com.sideroca.shinian.core.flow.FlowRegionGeometry.sanitize(region) ?: return false
        if (article.flowRegions.any { it.id == clean.id }) return false
        pushUndo()
        val newRegions = article.flowRegions + clean
        val cleanedOwners = FlowBlockRegionMaintenance.sanitize(
            article.flowBlockRegions, article.blocks, newRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(flowRegions = newRegions, flowBlockRegions = cleanedOwners)
        invalidateLayoutCache()
        return true
    }

    fun currentFlowPage(): FlowPageLayout? = lastFlowPage
    fun currentRenderedPage(): PageLayoutResult? = lastPage
    fun layoutContentWidth(): Float = lastLayoutConfig?.contentWidth ?: 300f

    /**
     * 单一锚点行网格来源（UI/AI/plan 共用）：
     * 1) 有布局配置/测量器时，优先用真实 FlowPageAdapter 排版结果里的 region 网格（不静默改 Article）；
     * 2) 没有现成布局结果时，用 FlowLayoutEngine 同一 estimator 规则估算；
     * 3) 完全没有布局上下文时按默认行高 13 构造（与 FlowAnchorPlan 默认一致）。
     */
    fun flowRegionGrid(regionId: String): FlowRegionLineGrid? {
        val region = article.flowRegions.firstOrNull { it.id == regionId } ?: return null
        val cfg = lastLayoutConfig
        val measurer = lastMeasurer
        if (cfg != null && measurer != null) {
            val cachedFp = if (region.pageIndex == pageIndex && lastPageArticle === article) lastFlowPage else null
            val fp = cachedFp?.takeIf { it.gridFor(regionId) != null }
                ?: if (flowModeActive(region.pageIndex)) FlowPageAdapter.layout(article, region.pageIndex, cfg, measurer) else null
            fp?.gridFor(regionId)?.let { return it }
            return estimateFlowRegionGrid(region, cfg, measurer)
        }
        return com.sideroca.shinian.core.flow.FlowAnchorPlan.gridFor(region, 13f)
    }

    /** 新建区域（尚未写入 Article）的锚点行网格：与现有 region 用完全相同的 estimator 规则。 */
    fun flowRegionGridForCandidate(region: com.sideroca.shinian.core.flow.FlowRegion): FlowRegionLineGrid {
        val existing = article.flowRegions.firstOrNull { it.id == region.id }
        if (existing != null && existing.rings == region.rings && existing.referenceWidth == region.referenceWidth) {
            flowRegionGrid(existing.id)?.let { return it }
        }
        val cfg = lastLayoutConfig
        val measurer = lastMeasurer
        if (cfg != null && measurer != null) return estimateFlowRegionGrid(region, cfg, measurer)
        return com.sideroca.shinian.core.flow.FlowAnchorPlan.gridFor(region, 13f)
    }

    private fun estimateFlowRegionGrid(
        region: com.sideroca.shinian.core.flow.FlowRegion,
        cfg: StreamLayoutConfig,
        measurer: TextMeasurer
    ): FlowRegionLineGrid {
        // 估算兜底：与排版同源 Estimator（只用该页/该归属相关文字块，取不到归属时退回全文文字块）
        val ids = LinkedHashSet<BlockId>()
        for (st in article.streams) if (st.pageIndex == region.pageIndex) ids.addAll(st.blockIds)
        for ((bid, rid) in article.flowBlockRegions) if (rid == region.id) ids.add(bid)
        if (ids.isEmpty()) {
            for (id in article.logicalOrder) if (article.blocks[id] is TextBlock) ids.add(id)
        }
        val fragments = article.logicalOrder.filter { it in ids && article.blocks[it] is TextBlock }.map { id ->
            id to (0 until ((article.blocks[id] as? TextBlock)?.text?.length ?: 0))
        }
        val base = measurer.base(cfg.baseFontPx)
        val defaultLh = ((base.descent - base.ascent) * cfg.lineSpacingMultiplier + cfg.lineSpacingExtra)
            .coerceAtLeast(1f)
        val options = com.sideroca.shinian.core.flow.FlowLayoutEngine.Options(
            contentWidth = cfg.contentWidth,
            baseFontPx = cfg.baseFontPx,
            lineSpacingMultiplier = cfg.lineSpacingMultiplier,
            lineSpacingExtra = cfg.lineSpacingExtra,
            defaultLineHeight = defaultLh
        )
        return com.sideroca.shinian.core.flow.FlowLayoutEngine.estimateRegionGrid(region, article, fragments, options, measurer)
    }
    fun setCaretPosition(pos: CaretPosition) {
        caret = pos
        selectionAnchor = null
        selectedMedia = null
    }

    /** 整条替换区域（画图/AI 更新 rings/anchors/order）：结构校验非法拒绝，合法则一步撤销。 */
    fun replaceFlowRegion(region: com.sideroca.shinian.core.flow.FlowRegion): Boolean {
        val old = article.flowRegions.firstOrNull { it.id == region.id } ?: return false
        val clean = com.sideroca.shinian.core.flow.FlowRegionGeometry.sanitize(region) ?: return false
        if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(clean).isNotEmpty()) return false
        if (clean.pageIndex != old.pageIndex) return false
        // 无实际变化（例如点选顶点/拖动未移动/重复应用同一纠正档）不塞空撤销步，避免撤销看起来“不生效”。
        if (clean == old) return true
        pushUndo()
        val newRegions = article.flowRegions.map { if (it.id == region.id) clean else it }
        val cleanedOwners = FlowBlockRegionMaintenance.sanitize(
            article.flowBlockRegions, article.blocks, newRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(flowRegions = newRegions, flowBlockRegions = cleanedOwners)
        invalidateLayoutCache()
        return true
    }

    /**
     * 批量修改若干 FlowRegion 的 order：先全部校验，任何失败不修改 Article、不入撤销；
     * 全部合法则只 pushUndo 一次并一次性替换，返回空列表=成功（错误列表=失败原因）。
     */
    fun setFlowRegionOrders(updates: List<Pair<String, Int>>): List<String> {
        if (updates.isEmpty()) return listOf("missing_updates")
        val errors = ArrayList<String>()
        val seen = HashSet<String>()
        val byId = article.flowRegions.associateBy { it.id }
        val changed = LinkedHashMap<String, Int>()
        for ((id, order) in updates) {
            if (!seen.add(id)) {
                errors.add("duplicate_update:$id")
                continue
            }
            val old = byId[id]
            if (old == null) {
                errors.add("region_not_found:$id")
                continue
            }
            val candidate = old.copy(order = order)
            val clean = com.sideroca.shinian.core.flow.FlowRegionGeometry.sanitize(candidate)
            if (clean == null) {
                errors.add("invalid_region_geometry:$id")
                continue
            }
            if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(clean).isNotEmpty()) {
                errors.add("invalid_anchors:$id")
                continue
            }
            if (order != old.order) changed[id] = order
        }
        if (errors.isNotEmpty()) return errors
        if (changed.isEmpty()) return emptyList()
        pushUndo()
        val newRegions = article.flowRegions.map { r -> changed[r.id]?.let { r.copy(order = it) } ?: r }
        article = article.copy(flowRegions = newRegions)
        invalidateLayoutCache()
        return emptyList()
    }

    /** 画图 UI/AI 给区域加流动锚点：结构校验 + 有布局配置时做整行带校验；非法拒绝不入撤销。 */
    fun addFlowAnchor(regionId: String, anchor: com.sideroca.shinian.core.flow.FlowAnchor): Boolean {
        val region = article.flowRegions.firstOrNull { it.id == regionId } ?: return false
        val updated = region.copy(anchors = region.anchors + anchor)
        if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validateStructure(updated).isNotEmpty()) return false
        val cw = lastLayoutConfig?.contentWidth ?: 0f
        val lh = flowRegionGrid(regionId)?.validLineHeight ?: 0f
        if (cw > 0f && lh > 0f) {
            if (com.sideroca.shinian.core.flow.FlowAnchorPlan.validate(updated, cw, lh).isNotEmpty()) return false
        }
        pushUndo()
        article = article.copy(flowRegions = article.flowRegions.map { if (it.id == regionId) updated else it })
        invalidateLayoutCache()
        return true
    }

    /** AI/UI 显式指定某个文字块归属某个 FlowRegion（其所在 story 接管该块）。 */
    fun assignFlowBlockRegion(blockId: BlockId, regionId: String?): Boolean {
        if (article.blocks[blockId] !is TextBlock) return false
        if (regionId != null && article.flowRegions.none { it.id == regionId }) return false
        val current = article.flowBlockRegions[blockId]
        val regionIds = article.flowRegions.mapTo(HashSet()) { it.id }
        if (current == regionId &&
            FlowBlockRegionMaintenance.sanitize(article.flowBlockRegions, article.blocks, regionIds) == article.flowBlockRegions
        ) return true
        pushUndo()
        val m = LinkedHashMap(article.flowBlockRegions)
        if (regionId == null) m.remove(blockId) else m[blockId] = regionId
        val cleaned = FlowBlockRegionMaintenance.sanitize(
            m, article.blocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(flowBlockRegions = cleaned)
        invalidateLayoutCache()
        return true
    }

    fun removeFlowRegion(regionId: String): Boolean {
        val removed = article.flowRegions.firstOrNull { it.id == regionId } ?: return false
        pushUndo()
        val syntheticId = StreamId("__flow_${removed.id}")
        val synthetic = article.streams.firstOrNull { it.id == syntheticId && it.pageIndex == removed.pageIndex }
        val movedBlocks = synthetic?.blockIds.orEmpty()
        var newStreams = article.streams
        if (synthetic != null) {
            newStreams = article.streams.filterNot { it.id == synthetic.id }
            if (movedBlocks.isNotEmpty()) {
                // 把合成流里的文字迁回本页普通流；没有普通流就建一条，保证删区域后文字仍可读可编辑
                val plain = newStreams.firstOrNull {
                    it.pageIndex == removed.pageIndex && !it.id.value.startsWith("__flow_")
                }
                if (plain != null) {
                    newStreams = newStreams.map {
                        if (it.id == plain.id) it.copy(blockIds = (it.blockIds + movedBlocks).distinct()) else it
                    }
                } else {
                    val b = removed.bounds
                    val anchor = StreamAnchor((b?.left ?: 0f) + 1f, (b?.top ?: 0f) + 1f)
                    newStreams = newStreams + TextStream(
                        id = StreamId("__migrated_${removed.id}"),
                        pageIndex = removed.pageIndex,
                        anchor = anchor,
                        blockIds = movedBlocks
                    )
                }
            }
        }
        val remainingRegions = article.flowRegions.filterNot { it.id == regionId }
        val pageStillFlow = remainingRegions.any { it.pageIndex == removed.pageIndex }
        val pageBlockIds = newStreams.filter { it.pageIndex == removed.pageIndex }.flatMap { it.blockIds }.toSet()
        val cleanedBreaks = article.flowBreaks.filterNot { fb ->
            fb.blockId in movedBlocks || (!pageStillFlow && fb.blockId in pageBlockIds)
        }
        val cleanedOwners = FlowBlockRegionMaintenance.sanitize(
            article.flowBlockRegions, article.blocks, remainingRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(
            flowRegions = remainingRegions,
            streams = newStreams,
            flowBreaks = cleanedBreaks,
            flowBlockRegions = cleanedOwners
        )
        invalidateLayoutCache()
        return true
    }

    /** 当前页若走手画区域新内核，返回与 page 对应的唯一 flow 排版结果；旧页返回 null。 */
    fun flowPageFor(page: PageLayoutResult?): FlowPageLayout? {
        val fp = lastFlowPage ?: return null
        if (page == null) return fp.takeIf { it.page.pageIndex == pageIndex }
        if (fp.page === page) return fp
        if (fp.page.pageIndex == page.pageIndex && lastPage === page) return fp
        return null
    }

    private fun pushUndo() {
        if (restoring) return
        undoStack.addLast(Snapshot(article, caret, selectionAnchor, selectedMedia, pageIndex))
        while (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        invalidateLayoutCache()
    }

    fun clearHistory() {
        undoStack.clear(); redoStack.clear()
    }

    fun undo(): Boolean {
        val snap = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(Snapshot(article, caret, selectionAnchor, selectedMedia, pageIndex))
        restoring = true
        article = snap.article
        caret = snap.caret
        selectionAnchor = snap.selectionAnchor
        selectedMedia = snap.selectedMedia
        pageIndex = snap.pageIndex
        invalidateLayoutCache()
        restoring = false
        return true
    }

    fun redo(): Boolean {
        val snap = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(Snapshot(article, caret, selectionAnchor, selectedMedia, pageIndex))
        restoring = true
        article = snap.article
        caret = snap.caret
        selectionAnchor = snap.selectionAnchor
        selectedMedia = snap.selectedMedia
        pageIndex = snap.pageIndex
        invalidateLayoutCache()
        restoring = false
        return true
    }

    /** 点击：设置完整光标或选中媒体；不修改文档，因此不进撤销栈。 */
    fun placeCaretAt(page: PageLayoutResult, x: Float, y: Float): PageHit {
        val fp = flowPageFor(page)
        val hit = if (fp != null) FlowPageAdapter.hit(fp, x, y) else page.hitTest(x, y)
        when (hit) {
            is PageHit.Caret -> {
                val pos = hit.position
                caret = pos
                selectionAnchor = null
                selectedMedia = null
                // 待用样式（样式按钮/默认色设置产生的下一次输入样式）不因移动光标/点已有文字/复制粘贴而丢失。
            }
            is PageHit.Media -> {
                selectedMedia = hit.blockId
                selectionAnchor = null
            }
            PageHit.None -> Unit
        }
        return hit
    }

    fun selectMedia(blockId: BlockId) {
        if (!article.mediaPlacements.containsKey(blockId)) return
        selectedMedia = blockId
        selectionAnchor = null
    }

    fun clearSelection() {
        selectedMedia = null
        selectionAnchor = null
    }

    fun hasSelection(): Boolean = SelectionMath.hasSelection(article, selectionAnchor, caret)

    /** 设置选区（anchor 为固定端，focus 为焦点端，可跨文字块/媒体/文字流）。 */
    fun setSelection(anchor: CaretPosition, focus: CaretPosition) {
        val a = normalizeCaretForEdit(anchor)
        val f = normalizeCaretForEdit(focus)
        selectionAnchor = if (a != null && f != null && SelectionMath.hasSelection(article, a, f)) a else null
        caret = f ?: focus
        selectedMedia = null
    }

    /**
     * 统一清理光标/选区端点：
     * - 文字块存在时把 offset 夹/blocks 所属流/页号纠正（旧流被合并/删除后不残留）；
     * - 虚拟光标流不存在时改指同页第一条流；
     * - 块不存在返回 null（调用方据此不建立无效选区）。
     */
    private fun normalizeCaretForEdit(pos: CaretPosition?): CaretPosition? {
        if (pos == null) return null
        val bid = pos.blockId
        if (bid == null) {
            val target = article.streams.firstOrNull { it.id == pos.streamId }
                ?: article.streams.firstOrNull { it.pageIndex == pos.pageIndex }
            if (target != null && target.id != pos.streamId) return pos.copy(streamId = target.id)
            return pos
        }
        val block = article.blocks[bid] as? TextBlock ?: return null
        val stream = article.streams.firstOrNull { bid in it.blockIds }
        return pos.copy(
            pageIndex = stream?.pageIndex ?: pos.pageIndex,
            streamId = stream?.id ?: pos.streamId,
            offsetInBlock = pos.offsetInBlock.coerceIn(0, block.text.length)
        )
    }

    /** 全选逻辑顺序中的全部文字（跨流可继续用格式动作）。 */
    fun selectAllText(): Boolean {
        val ids = article.logicalOrder.filter { article.blocks[it] is TextBlock }
        if (ids.isEmpty()) return false
        val firstId = ids.first()
        val lastId = ids.last()
        val firstBlock = article.blocks[firstId] as TextBlock
        val lastBlock = article.blocks[lastId] as TextBlock
        val firstStream = article.streams.firstOrNull { firstId in it.blockIds } ?: return false
        val lastStream = article.streams.firstOrNull { lastId in it.blockIds } ?: return false
        val a = CaretPosition(
            pageIndex = firstStream.pageIndex,
            streamId = firstStream.id,
            blockId = firstId,
            offsetInBlock = 0,
            affinity = CaretAffinity.UPSTREAM
        )
        val b = CaretPosition(
            pageIndex = lastStream.pageIndex,
            streamId = lastStream.id,
            blockId = lastId,
            offsetInBlock = lastBlock.text.length,
            affinity = CaretAffinity.DOWNSTREAM
        )
        if (firstId == lastId && firstBlock.text.isEmpty()) return false
        selectionAnchor = a
        caret = b
        selectedMedia = null
        return true
    }

    fun selectedTextRanges(): List<com.sideroca.shinian.core.edit.TextSelectionRange> {
        val a = selectionAnchor ?: return emptyList()
        val f = caret ?: return emptyList()
        return SelectionMath.textRanges(article, a, f)
    }

    fun selectedMediaIds(): List<BlockId> {
        val a = selectionAnchor ?: return emptyList()
        val f = caret ?: return emptyList()
        return SelectionMath.mediaIds(article, a, f)
    }

    /** 复制选区纯文本（按逻辑顺序拼接各文字块片段；媒体不进入纯文本）。 */
    fun selectedTextForCopy(): String {
        val ranges = selectedTextRanges()
        if (ranges.isEmpty()) return ""
        val sb = StringBuilder()
        for (r in ranges) {
            val b = article.blocks[r.blockId] as? TextBlock ?: continue
            val s = r.start.coerceIn(0, b.text.length)
            val e = r.end.coerceIn(s, b.text.length)
            sb.append(b.text, s, e)
        }
        return sb.toString()
    }

    /** 选区扩选：词→自然段→整块（单文字块内）；返回是否有扩大。 */
    fun expandSelection(segmenter: WordSegmenter? = null): Boolean {
        val ranges = selectedTextRanges()
        if (ranges.isEmpty()) return false
        if (ranges.size > 1) {
            // 跨块/跨页选区：扩选焦点所在块的那一部分（词→自然段→整块）
            val f = caret ?: return false
            val fb = f.blockId ?: return false
            val block = article.blocks[fb] as? TextBlock ?: return false
            val r = ranges.firstOrNull { it.blockId == fb } ?: return false
            val next = SmartSelection.expand(block.text, r.start, r.end, segmenter) ?: return false
            val ordered = SelectionMath.ordered(article, selectionAnchor ?: return false, f) ?: return false
            val focusIsEnd = ordered.second.blockId == fb
            val stream = article.streams.firstOrNull { fb in it.blockIds } ?: return false
            caret = f.copy(
                streamId = stream.id,
                offsetInBlock = if (focusIsEnd) next.second else next.first,
                affinity = if (focusIsEnd) CaretAffinity.DOWNSTREAM else CaretAffinity.UPSTREAM,
                rowHint = -1
            )
            selectedMedia = null
            return true
        }
        val r = ranges.single()
        val block = article.blocks[r.blockId] as? TextBlock ?: return false
        val next = SmartSelection.expand(block.text, r.start, r.end, segmenter) ?: return false
        if (next.first == r.start && next.second == r.end) return false
        val stream = article.streams.firstOrNull { r.blockId in it.blockIds } ?: return false
        selectionAnchor = CaretPosition(
            pageIndex = stream.pageIndex,
            streamId = stream.id,
            blockId = r.blockId,
            offsetInBlock = next.first,
            affinity = CaretAffinity.UPSTREAM
        )
        caret = CaretPosition(
            pageIndex = stream.pageIndex,
            streamId = stream.id,
            blockId = r.blockId,
            offsetInBlock = next.second,
            affinity = CaretAffinity.DOWNSTREAM
        )
        selectedMedia = null
        return true
    }

    /** 选区起点处合并后的样式（供面板/动作判断是否选中）。 */
    fun styleAtSelectionStart(): TextStyle {
        val a = selectionAnchor
        val f = caret
        if (a != null && f != null && hasSelection()) {
            val pos = SelectionMath.ordered(article, a, f)?.first ?: a
            val bid = pos.blockId
            if (bid != null) {
                val block = article.blocks[bid] as? TextBlock
                if (block != null && block.text.isNotEmpty()) {
                    val off = pos.offsetInBlock.coerceIn(0, block.text.length - 1)
                    return TextStyleOps.styleAt(block, off)
                }
            }
        }
        pendingStyle?.let { return it }
        // 无选区时“新输入样式”只由设置默认状态机决定，不再被光标左侧旧字符的颜色/样式污染。
        return inputStyleDefaults()
    }

    /** 新输入文字的统一默认样式基底（Settings → textDefaults），不读左邻字。 */
    private fun inputStyleDefaults(): TextStyle =
        textDefaults?.takeIf { it.isActive }?.applyTo(TextStyle()) ?: TextStyle()

    /** 对当前选区应用样式变换（加粗、字号、颜色、引用、纸底等共用入口）。 */
    fun applyTextStyle(transform: (TextStyle) -> TextStyle): Boolean =
        applyTextStyleRanges(transform, push = true)

    private fun applyTextStyleRanges(transform: (TextStyle) -> TextStyle, push: Boolean): Boolean {
        val ranges = selectedTextRanges()
        if (ranges.isEmpty()) return false
        if (push) pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        var changed = false
        for (r in ranges) {
            val block = newBlocks[r.blockId] as? TextBlock ?: continue
            val next = TextStyleOps.applyStyleRange(block, r.start, r.end, transform)
            if (next != block) {
                newBlocks[r.blockId] = next
                changed = true
            }
        }
        if (changed) article = article.copy(blocks = newBlocks)
        return changed
    }

    /** 对当前选区批量设置字符/标点的字形微调（每个字都套同一份；null=清除）。进撤销。 */
    fun applyGlyphAdjust(adjust: GlyphAdjust?): Boolean =
        applyTextStyle { it.copy(glyphAdjust = adjust?.normalized()) }

    /** 滑条实时预览：先记一份快照，预览修改不进撤销/不触发保存。 */
    fun beginGlyphAdjustPreview() {
        if (glyphPreviewSnapshot == null) {
            glyphPreviewSnapshot = Snapshot(article, caret, selectionAnchor, selectedMedia, pageIndex)
        }
    }

    fun previewGlyphAdjust(adjust: GlyphAdjust?): Boolean {
        beginGlyphAdjustPreview()
        return applyTextStyleRanges({ it.copy(glyphAdjust = adjust?.normalized()) }, push = false)
    }

    /** 应用预览：把开始预览前的快照压入撤销栈（一次修改只记一步）。 */
    fun commitGlyphAdjustPreview(): Boolean {
        val snap = glyphPreviewSnapshot ?: return false
        glyphPreviewSnapshot = null
        if (snap.article == article) return false
        undoStack.addLast(snap)
        while (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        return true
    }

    /** 取消预览：还原到开始预览前，不进撤销。 */
    fun cancelGlyphAdjustPreview() {
        val snap = glyphPreviewSnapshot ?: return
        glyphPreviewSnapshot = null
        restoring = true
        article = snap.article
        caret = snap.caret
        selectionAnchor = snap.selectionAnchor
        selectedMedia = snap.selectedMedia
        pageIndex = snap.pageIndex
        restoring = false
    }

    /** 给指定文字范围设置“手动回上一行”状态（用于行首标点按退格时回挂）。 */
    fun setHangToPrevLine(blockId: BlockId, start: Int, end: Int, enabled: Boolean = true): Boolean {
        val block = article.blocks[blockId] as? TextBlock ?: return false
        val s0 = start.coerceIn(0, block.text.length)
        val e0 = end.coerceIn(s0, block.text.length)
        if (e0 <= s0) return false
        pushUndo()
        val next = TextStyleOps.applyStyleRange(block, s0, e0) { st ->
            val old = st.glyphAdjust ?: GlyphAdjust()
            st.copy(glyphAdjust = old.copy(hangToPrevLine = enabled).normalized())
        }
        if (next == block) {
            undoStack.removeLastOrNull()
            return false
        }
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[blockId] = next
        article = article.copy(blocks = newBlocks)
        return true
    }

    /**
     * 持久化默认样式刚变化时调用：
     * 不再直接丢弃待用样式（否则阴影/字色等按钮状态会互相抹掉），
     * 而是把最新 textDefaults 显式字段覆盖进 pendingStyle，其它待用字段保留。
     */
    fun clearPendingStyle() {
        val ps = pendingStyle ?: return
        val td = textDefaults?.takeIf { it.isActive }
        pendingStyle = if (td != null) td.applyTo(ps) else ps
    }

    /** 有选区就改选区样式；无选区则以“默认输入样式/上一待用样式”为基底，暂存为下一次输入的完整快照。 */
    fun applyOrStoreStyle(transform: (TextStyle) -> TextStyle): Boolean {
        if (selectedTextRanges().isNotEmpty()) return applyTextStyle(transform)
        // 以设置默认/已有待用样式为基底，不读取光标左邻字符样式（左红字不应污染新输入颜色）。
        val base = pendingStyle ?: inputStyleDefaults()
        pendingStyle = transform(base)
        return true
    }

    /** 删除当前选区（文字与中间媒体）；可跨文字流/跨媒体，撤销一次恢复。 */
    fun deleteSelection(): Boolean {
        if (!hasSelection()) return false
        // 选区恰好只选中一个折叠占位符：还原隐藏内容而不是删掉折叠（一次撤销）。
        val selectedRanges = selectedTextRanges()
        if (selectedRanges.size == 1) {
            val r = selectedRanges.single()
            val b = article.blocks[r.blockId] as? TextBlock
            val fold = b?.objects?.firstOrNull { it.kind == "fold" && it.start == r.start && it.end == r.end }
            if (fold != null) {
                val ok = expandFold(r.blockId, fold.id)
                if (ok) {
                    selectionAnchor = null
                    return true
                }
            }
        }
        pushUndo()
        val ok = deleteSelectionInternal()
        if (!ok) {
            undoStack.removeLastOrNull()
            return false
        }
        return true
    }

    /**
     * IME/键盘输入单字符时的惯用行为（纯 JVM 可测）：
     * - 左括号/左引号 → 自动补右半边，光标留在中间（有选区时先替换选区再补对）；
     * - 输入法自己已提交完整成对文本（如“（）”“()”““””）→ 不再重复补，只把光标放中间；
     * - 光标正好在相同右半边前面时，再输入右半边只跳过，不重复；
     * - newCursorPosition 按 Android InputConnection 语义（>0 相对提交文本末尾，<=0 相对提交文本开头）；
     * - 其它文本按普通插入。
     */
    fun insertAutoPairedText(
        text: String,
        page: PageLayoutResult? = null,
        newCursorPosition: Int = 1
    ): Boolean {
        if (text.isEmpty()) return false
        if (text.length == 1) {
            val ch = text[0]
            val close = AutoPairRules.closingFor(ch)
            if (close != null) {
                val ok = insertText(ch.toString() + close.toString(), page)
                if (ok) moveCaretInBlock(-1)
                return ok
            }
            if (AutoPairRules.isClosing(ch)) {
                if (!hasSelection()) {
                    val pos = caret
                    val bid = pos?.blockId
                    if (pos != null && bid != null) {
                        val block = article.blocks[bid] as? TextBlock
                        val at = pos.offsetInBlock
                        if (block != null && at in block.text.indices && block.text[at] == ch) {
                            caret = pos.copy(offsetInBlock = at + 1, affinity = CaretAffinity.DOWNSTREAM, rowHint = -1)
                            return true
                        }
                    }
                }
                val ok = insertText(text, page)
                if (ok) applyImeCursorPosition(text.length, newCursorPosition)
                return ok
            }
            val ok = insertText(text, page)
            if (ok) applyImeCursorPosition(text.length, newCursorPosition)
            return ok
        }
        val completePair = text.length == 2 && AutoPairRules.isPair(text[0], text[1])
        val ok = insertText(text, page)
        if (!ok) return false
        if (completePair && newCursorPosition in 0..1) {
            moveCaretInBlock(-1)
        } else {
            applyImeCursorPosition(text.length, newCursorPosition)
        }
        return true
    }

    /**
     * 按 Android InputConnection.newCursorPosition 语义移动光标：
     * >0 相对提交文本末尾（1=紧跟文本之后）；<=0 相对提交文本开头（0=文本前，-1=再前一个字符）。
     */
    private fun applyImeCursorPosition(insertedLength: Int, newCursorPosition: Int): Boolean {
        if (insertedLength <= 0) return false
        val pos = caret ?: return false
        val bid = pos.blockId ?: return false
        val block = article.blocks[bid] as? TextBlock ?: return false
        val end = pos.offsetInBlock.coerceIn(0, block.text.length)
        val start = (end - insertedLength).coerceAtLeast(0)
        val target = if (newCursorPosition > 0) end + (newCursorPosition - 1) else start + newCursorPosition
        val clamped = target.coerceIn(0, block.text.length)
        if (clamped == end) return true
        return moveCaretInBlock(clamped - end)
    }

    /** 给 IME 的选区/光标偏移（UTF-16，相对当前文字块开头）；无真实光标返回 null。 */
    fun imeCursorOffsets(): Pair<Int, Int>? {
        val pos = caret ?: return null
        val bid = pos.blockId ?: return null
        val block = article.blocks[bid] as? TextBlock ?: return null
        val c = pos.offsetInBlock.coerceIn(0, block.text.length)
        val a = selectionAnchor
        if (a != null && a.blockId == bid && hasSelection()) {
            val ao = a.offsetInBlock.coerceIn(0, block.text.length)
            return minOf(ao, c) to maxOf(ao, c)
        }
        return c to c
    }

    /** 供 InputConnection.setSelection 使用：只接受当前块内的合法偏移，越界/虚拟光标时忽略。 */
    fun applyImeSelection(start: Int, end: Int): Boolean {
        val pos = caret ?: return false
        val bid = pos.blockId ?: return false
        val block = article.blocks[bid] as? TextBlock ?: return false
        val len = block.text.length
        if (start !in 0..len || end !in 0..len) return false
        val s = minOf(start, end)
        val e = maxOf(start, end)
        if (s == e) {
            caret = pos.copy(offsetInBlock = s, affinity = CaretAffinity.DOWNSTREAM, rowHint = -1)
            selectionAnchor = null
        } else {
            selectionAnchor = pos.copy(offsetInBlock = s, affinity = CaretAffinity.UPSTREAM, rowHint = -1)
            caret = pos.copy(offsetInBlock = e, affinity = CaretAffinity.DOWNSTREAM, rowHint = -1)
        }
        selectedMedia = null
        return true
    }

    /** 在同一文字块内移动光标（自动配对补完右半边后回到中间等用），不产生撤销步骤。 */
    fun moveCaretInBlock(delta: Int): Boolean {
        val pos = caret ?: return false
        val bid = pos.blockId ?: return false
        val block = article.blocks[bid] as? TextBlock ?: return false
        val to = (pos.offsetInBlock + delta).coerceIn(0, block.text.length)
        if (to == pos.offsetInBlock) return false
        caret = pos.copy(
            offsetInBlock = to,
            affinity = if (delta < 0) CaretAffinity.UPSTREAM else CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        return true
    }

    /** 输入文字（含换行符）。空区域/虚拟行会先物化对应文字流里的块和前导空行。 */
    fun insertText(text: String, page: PageLayoutResult? = null): Boolean {
        if (text.isEmpty()) return false
        if (hasSelection()) {
            pushUndo()
            if (!deleteSelectionInternal()) {
                undoStack.removeLastOrNull()
                return false
            }
            val ok = insertTextInternal(text, page, push = false)
            if (!ok) rollbackLastUndo()
            return ok
        }
        return insertTextInternal(text, page, push = true)
    }

    /** flow 空区域/ghost 首次输入：建 TextBlock + 绑定区域合成 TextStream（同一次 undo 快照），归入本页文字序列。 */
    private fun insertTextIntoFlowGhost(text: String, pos: CaretPosition, push: Boolean): Boolean {
        // 点在已有文字下方空白：按点击行补前导换行，让新文字落在点击那一行附近（不是吸回第一行/末尾同排）
        var leading = ""
        val fp = lastFlowPage
        val ownerRegionId = fp?.streamRegionIds?.get(pos.streamId)
        if (fp != null && pos.virtualY != null) {
            val rid = ownerRegionId
            val region = rid?.let { id -> fp.regions.firstOrNull { it.id == id } }
            val story = rid?.let { id -> fp.stories.firstOrNull { st -> st.regions.any { it.id == id } } }
            if (region != null && story != null) {
                val lines = story.flow.lines.filter { it.regionId == region.id && it.glyphs.isNotEmpty() }
                val last = lines.maxByOrNull { it.y + it.height }
                val top = region.bounds?.top ?: 0f
                val lh = (last?.height
                    ?: story.flow.lines.firstOrNull { it.regionId == region.id }?.height
                    ?: fp.page.baseLineHeight).coerceAtLeast(1f)
                val newlines = if (last != null) {
                    // 已有文字：按最后一行实际 y 到点击 y 的行差补换行；同排不补
                    if (pos.virtualY > last.y + lh * 0.5f)
                        kotlin.math.round((pos.virtualY - last.y) / lh).toInt().coerceIn(1, 256)
                    else 0
                } else {
                    // 空区域：也尊重点击 y，首行落在点击所在行而非强行回到区域顶
                    val targetRow = kotlin.math.round((pos.virtualY - top) / lh).toInt().coerceAtLeast(0)
                    targetRow.coerceIn(0, 256)
                }
                if (newlines > 0) leading = "\n".repeat(newlines)
            }
        }
        val blockText = leading + text
        val newId = nextBlockId("t")
        var block = TextBlock(newId, blockText)
        textDefaults?.takeIf { it.isActive }?.let { d ->
            block = TextStyleOps.applyStyleRange(block, leading.length, block.text.length) { d.applyTo(it) }
        }
        pendingStyle?.let { ps ->
            block = TextStyleOps.applyStyleRange(block, leading.length, block.text.length) { ps }
        }
        if (push) pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[newId] = block
        val existing = article.streams.firstOrNull { it.id == pos.streamId && it.pageIndex == pageIndex }
        val newStreams = ArrayList<TextStream>()
        if (existing != null) {
            for (st in article.streams) {
                if (st.id == existing.id) newStreams.add(st.copy(blockIds = st.blockIds + newId)) else newStreams.add(st)
            }
        } else {
            newStreams.addAll(article.streams)
            newStreams.add(
                TextStream(
                    id = pos.streamId,
                    pageIndex = pageIndex,
                    anchor = StreamAnchor((pos.virtualX ?: 0f) + 1f, (pos.virtualY ?: 0f) + 1f),
                    blockIds = listOf(newId)
                )
            )
        }
        val newOrder = article.logicalOrder.toMutableList()
        if (newId !in newOrder) {
            val lastInStream = existing?.blockIds?.lastOrNull()
            val at = if (lastInStream != null) {
                val idx = newOrder.indexOf(lastInStream)
                if (idx >= 0) idx + 1 else newOrder.size
            } else newOrder.size
            newOrder.add(at.coerceIn(0, newOrder.size), newId)
        }
        val newOwnersRaw = LinkedHashMap(article.flowBlockRegions)
        if (ownerRegionId != null) newOwnersRaw[newId] = ownerRegionId
        val newOwners = FlowBlockRegionMaintenance.sanitize(
            newOwnersRaw, newBlocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(blocks = newBlocks, streams = newStreams, logicalOrder = newOrder, flowBlockRegions = newOwners)
        caret = pos.copy(
            streamId = pos.streamId,
            blockId = newId,
            offsetInBlock = blockText.length,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1,
            virtualY = null,
            virtualRowIndex = -1,
            virtualX = null,
            flowLineIndex = -1,
            flowRunIndex = -1,
            flowRunStartOffset = -1
        )
        selectionAnchor = null
        selectedMedia = null
        return true
    }

    private fun insertTextInternal(text: String, page: PageLayoutResult?, push: Boolean): Boolean {
        if (text.isEmpty()) return false
        if (caret == null) {
            val first = article.streams.firstOrNull { it.pageIndex == pageIndex } ?: return false
            caret = CaretPosition(
                pageIndex = pageIndex,
                streamId = first.id,
                blockId = null,
                offsetInBlock = 0,
                affinity = CaretAffinity.DOWNSTREAM,
                virtualY = first.anchor.y,
                virtualRowIndex = 0
            )
        }
        val pos0 = caret!!
        if (pos0.pageIndex != pageIndex) return false
        val flowPage = flowPageFor(page ?: lastPage)
        if (pos0.blockId == null && flowPage != null) {
            return insertTextIntoFlowGhost(text, pos0, push)
        }
        // 极窄/零宽右光标槽（caretOnly）只用于落光标，不直接建 1px 永久窄列：
        // 输入时回退到紧邻媒体的原插入点（有 anchor 时）或最近已有文字行末尾。
        if (pos0.blockId == null && page != null) {
            val slotRegion = page.stream(pos0.streamId)?.region
            if (slotRegion?.caretOnly == true) {
                val fallback = narrowSlotFallbackCaret(page, pos0) ?: return false
                caret = fallback
                return insertTextInternal(text, page, push)
            }
        }
        var pos = pos0
        var stream = article.streams.firstOrNull { it.id == pos.streamId }
            ?: pos.blockId?.let { bid -> article.streams.firstOrNull { bid in it.blockIds } }
        var alreadyPushed = false
        var createdNewStream = false
        // simpleFlow 虚拟光标：同一行右侧空白/已有文字纵向范围内一律按该行行尾或原 stream 内新段落处理，
        // 绝不新建窄列切开旧文字；只有点击严格位于已有内容底部之下（或合成空区）才允许建新的固定列。
        if (pos.blockId == null && pos.virtualY != null && stream != null && page != null && simpleFlowNow()) {
            val streamLines = page.stream(pos.streamId)?.lines ?: emptyList()
            val lineAtY = streamLines.firstOrNull { ln ->
                ln.blockId != null && ln.glyphs.isNotEmpty() &&
                    kotlin.math.abs(ln.y - pos.virtualY!!) <= 0.6f
            }
            if (lineAtY != null) {
                val ownerStream = article.streams.firstOrNull { lineAtY.blockId!! in it.blockIds }
                stream = ownerStream
                pos = pos.copy(
                    streamId = ownerStream?.id ?: pos.streamId,
                    blockId = lineAtY.blockId,
                    offsetInBlock = lineAtY.endOffset,
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = lineAtY.rowIndex,
                    virtualY = null,
                    virtualRowIndex = -1,
                    virtualX = null
                )
            }
        }
        // simpleFlow 空白点击带 virtualX：从点击 x 建立固定横向区域（home.x0=点击x，向右到可用 span 右缘）。
        if (pos.blockId == null && page != null && simpleFlowNow()) {
            val region = page.stream(pos.streamId)?.region
            if (region != null) {
                val topY = pos.virtualY?.coerceAtLeast(region.y0) ?: region.y0
                val minW = (lastLayoutConfig?.minTextWidth ?: page.config.minTextWidth).coerceAtLeast(0.01f)
                val minColW = maxOf(minW, page.config.baseFontPx).coerceAtLeast(0.01f)
                val rawSpans = region.geometry.spansForBand(topY, topY + page.baseLineHeight.coerceAtLeast(1f))
                    .filter { it.width > 0.01f }
                    .ifEmpty { region.geometry.spansAt(topY).filter { it.width > 0.01f } }
                val span = if (pos.virtualX != null) {
                    val vx = pos.virtualX
                    rawSpans.firstOrNull { vx >= it.x0 - 0.5f && vx <= it.x1 + 0.5f }
                        ?: rawSpans.minByOrNull { s ->
                            when {
                                vx < s.x0 -> s.x0 - vx
                                vx > s.x1 -> vx - s.x1
                                else -> 0f
                            }
                        }
                } else rawSpans.firstOrNull()
                if (span != null) {
                    // 新横向区域至少保证一个实际字宽（baseFontPx），避免“半个字宽”怪列。
                    val maxStart = (span.x1 - minColW).coerceAtLeast(span.x0)
                    val desiredX = if (pos.virtualX != null) pos.virtualX.coerceIn(span.x0, maxStart) else span.x0
                    val farFromSpanLeft = pos.virtualX != null && desiredX > span.x0 + minColW * 0.5f
                    val existingHomeX0 = stream?.home?.x0 ?: region.x0
                    val farFromExistingColumn = kotlin.math.abs(desiredX - existingHomeX0) > minColW * 0.5f
                    val canWriteNewColumn = span.width >= minColW - 0.01f
                    val streamLines = page.stream(pos.streamId)?.lines ?: emptyList()
                    val existingBottom = streamLines.maxOfOrNull { it.y + it.height } ?: region.y0
                    val clickBelowContent = pos.virtualY != null && pos.virtualY >= existingBottom - 0.5f
                    val allowNewColumn = stream == null ||
                        (clickBelowContent && farFromSpanLeft && farFromExistingColumn)
                    if (allowNewColumn && canWriteNewColumn) {
                        if (push && !alreadyPushed) {
                            pushUndo()
                            alreadyPushed = true
                        }
                        val newId = if (stream == null) pos.streamId else nextStreamId()
                        val startY = topY
                        val newStream = TextStream(
                            id = newId,
                            pageIndex = pageIndex,
                            anchor = StreamAnchor(desiredX + 1f, startY + 1f),
                            blockIds = emptyList(),
                            home = com.sideroca.shinian.core.model.StreamHome(
                                desiredX, span.x1, startY,
                                if (region.y1 > 1e7f) 1e7f else region.y1
                            )
                        )
                        article = article.copy(streams = article.streams + newStream)
                        stream = newStream
                        createdNewStream = true
                        pos = pos.copy(streamId = newId, virtualY = startY, virtualX = desiredX)
                    } else {
                        pos = pos.copy(virtualX = desiredX)
                    }
                }
            }
        }
        if (stream == null) {
            // 该光标来自空区域合成流：先按该区域锚点建真正文字流，再物化内容块。
            if (pos.blockId != null) return false
            val region = page?.stream(pos.streamId)?.region ?: return false
            if (push) {
                pushUndo()
                alreadyPushed = true
            }
            val virtualSimple = simpleFlowNow()
            val topY = pos.virtualY?.coerceAtLeast(region.y0) ?: region.y0
            val spansAtY = if (page.config.layoutMode == LayoutMode.LEGACY_RECT && !virtualSimple) emptyList()
                else region.geometry.spansAt(topY).ifEmpty { region.geometry.spansAt(region.y0) }
            val span = if (pos.virtualX != null) {
                val vx = pos.virtualX
                spansAtY.firstOrNull { vx >= it.x0 - 0.5f && vx <= it.x1 + 0.5f }
                    ?: spansAtY.minByOrNull { s ->
                        when {
                            vx < s.x0 -> s.x0 - vx
                            vx > s.x1 -> vx - s.x1
                            else -> 0f
                        }
                    }
            } else spansAtY.firstOrNull()
            val minW = (lastLayoutConfig?.minTextWidth ?: page.config.minTextWidth).coerceAtLeast(0.01f)
            val minColW = maxOf(minW, page.config.baseFontPx).coerceAtLeast(0.01f)
            val hx0 = if (span != null && pos.virtualX != null) {
                val maxStart = (span.x1 - minColW).coerceAtLeast(span.x0)
                pos.virtualX.coerceIn(span.x0, maxStart)
            } else (span?.x0 ?: region.x0)
            val hx1 = span?.x1 ?: region.x1
            val startY = if (virtualSimple) topY else region.y0.coerceAtLeast(0f)
            stream = TextStream(
                id = pos.streamId,
                pageIndex = pageIndex,
                anchor = com.sideroca.shinian.core.model.StreamAnchor(hx0 + 1f, startY + 1f),
                blockIds = emptyList(),
                home = com.sideroca.shinian.core.model.StreamHome(
                    hx0, hx1, startY,
                    if (region.y1 > 1e7f) 1e7f else region.y1
                )
            )
            article = article.copy(streams = article.streams + stream)
            createdNewStream = true
        }

        if (pos.blockId == null) {
            // 空区域写作位置：按虚拟行生成前导空段落，再写字。
            val existingLines = page?.stream(pos.streamId)?.lines?.size ?: 0
            val virtualRow = if (pos.virtualRowIndex >= 0) pos.virtualRowIndex else existingLines
            // simpleFlow：新建固定列时由 home.y0 定位；复用已有 stream 的空白落点则用前导空行把新段放到点击行附近
            // （不能把输入/粘贴都塞到 stream 顶部/末尾，也不能销毁旧行）。
            val leading = if (simpleFlowNow()) {
                if (createdNewStream) 0 else {
                    val targetY = pos.virtualY
                    if (targetY == null) 0 else {
                        val sLines = page?.stream(stream.id)?.lines ?: emptyList()
                        val bottom = sLines.maxOfOrNull { it.y + it.height }
                            ?: page?.stream(stream.id)?.region?.y0 ?: targetY
                        if (targetY > bottom + 0.5f) {
                            val lh = (sLines.lastOrNull()?.height
                                ?: page?.baseLineHeight ?: 13f).coerceAtLeast(1f)
                            kotlin.math.round((targetY - bottom) / lh).toInt().coerceIn(1, 256)
                        } else 0
                    }
                }
            } else (virtualRow - existingLines).coerceAtLeast(0)
            val newId = nextBlockId("t")
            val leadingText = "\n".repeat(leading)
            val blockText = leadingText + text
            var block = TextBlock(newId, blockText)
            textDefaults?.takeIf { it.isActive }?.let { d ->
                block = TextStyleOps.applyStyleRange(block, leadingText.length, block.text.length) { d.applyTo(it) }
            }
            pendingStyle?.let { ps ->
                block = TextStyleOps.applyStyleRange(block, leadingText.length, block.text.length) { ps }
            }
            if (push && !alreadyPushed) pushUndo()
            val newBlocks = LinkedHashMap(article.blocks)
            newBlocks[newId] = block
            val newStreams = article.streams.map {
                if (it.id == stream.id) it.copy(blockIds = it.blockIds + newId) else it
            }
            val newOrder = insertInLogicalOrder(newId, stream.blockIds.toSet())
            article = article.copy(blocks = newBlocks, streams = newStreams, logicalOrder = newOrder)
            caret = CaretPosition(
                pageIndex = pageIndex,
                streamId = stream.id,
                blockId = newId,
                offsetInBlock = leadingText.length + text.length,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = -1
            )
            selectedMedia = null
            selectionAnchor = null
            return true
        }

        val block = article.blocks[pos.blockId] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        val newText = block.text.substring(0, at) + text + block.text.substring(at)
        var newBlock = block.copy(
            text = newText,
            spans = shiftSpansInsert(block.spans, at, text.length),
            objects = shiftObjectsInsert(block.objects, at, text.length)
        )
        textDefaults?.takeIf { it.isActive }?.let { d ->
            // 默认状态机：只覆盖它明确设过的字段（字号/透明度），其余字段仍继承光标处（如粗体/字色）。
            // 新插入的文字若被原 span 覆盖会带着旧样式进来，这里在它基础上套默认值。
            newBlock = TextStyleOps.applyStyleRange(newBlock, at, at + text.length) { d.applyTo(it) }
        }
        pendingStyle?.let { ps ->
            // 待用样式是完整快照（含清除过的字段），直接套给新输入，不再只能叠加不能清除
            newBlock = TextStyleOps.applyStyleRange(newBlock, at, at + text.length) { ps }
        }
        val editRow = rowHintForEdit(pos, page)
        val addBreak = flowModeActive() && pos.flowRunIndex > 0 && pos.flowRunStartOffset == at
        if (push) pushUndo()
        replaceBlock(newBlock)
        adjustMediaAnchorsForBlockEdit(block.id, at, at, text.length, keepFlowBreakAtStart = addBreak)
        if (addBreak) {
            val added = com.sideroca.shinian.core.flow.FlowBreakMaintenance.addBreak(article.flowBreaks, block.id, at)
            article = article.copy(flowBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(added, article.blocks))
        }
        caret = pos.copy(
            offsetInBlock = at + text.length,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = editRow,
            virtualY = null,
            virtualRowIndex = -1,
            flowLineIndex = -1,
            flowRunIndex = -1,
            flowRunStartOffset = -1
        )
        selectedMedia = null
        selectionAnchor = null
        return true
    }

    /** 回滚最近一次 pushUndo（用于“先删选区再插入”失败时恢复原状，不产生 redo）。 */
    private fun rollbackLastUndo() {
        val snap = undoStack.removeLastOrNull() ?: return
        restoring = true
        article = snap.article
        caret = snap.caret
        selectionAnchor = snap.selectionAnchor
        selectedMedia = snap.selectedMedia
        pageIndex = snap.pageIndex
        invalidateLayoutCache()
        restoring = false
    }

    /**
     * 空白区域/虚拟光标上的退格（安全版）：
     * 1) 同列上方有真实文字行 → 光标移到最近一行末尾（只移动，不删字；绝不跳到流最后一块去删）；
     * 2) 前面没有文字 → 按纯规则删光标左侧紧邻媒体（不要求媒体独占一行/媒体右侧无文字即可）；
     * 3) 空页面/纯空白虚拟行 → 只向上移动一格虚拟行，不删任何文字。
     * 页面永远取当前文档的新布局（不使用 stale lastPage）。
     */
    private fun deleteAtVirtualCaret(pos: CaretPosition, count: Int): Boolean {
        val page = currentPageOrNull()
        val region = page?.stream(pos.streamId)?.region
        val vy = pos.virtualY ?: region?.y0 ?: 0f
        var stepLineH = (lastLayoutConfig?.baseFontPx ?: 13f).coerceAtLeast(1f)
        if (page != null && region != null) {
            stepLineH = if (page.config.layoutMode != LayoutMode.LEGACY_RECT) {
                page.resolveCaret(pos)?.let { (it.bottom - it.top).coerceAtLeast(1f) } ?: page.baseLineHeight
            } else {
                (page.baseLineHeight ?: lastLayoutConfig?.baseFontPx ?: 1f).coerceAtLeast(1f)
            }
            val spansAtVy = if (page.config.layoutMode == LayoutMode.LEGACY_RECT) null
                else region.geometry.spansAt(vy).ifEmpty { region.geometry.spansAt(region.y0) }
            val above = page.streams.asSequence().flatMap { it.lines.asSequence() }
                .filter {
                    it.glyphs.isNotEmpty() &&
                        it.y + it.height <= vy + 0.5f &&
                        if (spansAtVy == null) {
                            it.x1 > region.x0 + 0.5f && it.x0 < region.x1 - 0.5f
                        } else {
                            spansAtVy.any { sp -> it.x1 > sp.x0 + 0.5f && it.x0 < sp.x1 - 0.5f }
                        }
                }
                .maxByOrNull { it.y + it.height }
            if (above != null) {
                // simpleFlow：只对紧邻上一行（<=1.5 行高）跳到行尾；隔着大片空白时先“往前一格”，不跨屏跳远。
                val gap = vy - (above.y + above.height)
                if (!simpleFlowNow() || gap <= stepLineH * 1.5f) {
                    val blockLen = (article.blocks[above.blockId] as? TextBlock)?.text?.length ?: above.endOffset
                    caret = CaretPosition(
                        pageIndex = pageIndex,
                        streamId = above.streamId,
                        blockId = above.blockId,
                        offsetInBlock = above.endOffset.coerceIn(0, blockLen),
                        affinity = CaretAffinity.DOWNSTREAM,
                        rowHint = above.rowIndex
                    )
                    return true
                }
            }
        }
        // 光标紧邻媒体（左侧；不看媒体高度/是否独占一行）：简单流程下不再由光标退格删块媒体。
        if (!simpleFlowNow()) {
            if (page != null) {
                val adjacent = MediaCaretDeletionRule.adjacentMedia(page, pos, MediaDeleteDirection.BACKWARD)
                if (adjacent != null) return deleteMediaBlock(adjacent)
            } else {
                // 没有布局上下文时的兼容兜底：流第一块前的逻辑媒体。
                val stream = article.streams.firstOrNull { it.id == pos.streamId }
                if (stream != null) {
                    val firstId = stream.blockIds.firstOrNull()
                    if (firstId != null) {
                        val idx = article.logicalOrder.indexOf(firstId)
                        if (idx > 0) {
                            val prev = article.blocks[article.logicalOrder[idx - 1]]
                            if (prev is com.sideroca.shinian.core.model.MediaBlock) {
                                return deleteMediaBlock(prev.id)
                            }
                        }
                    }
                }
            }
        }
        // 空页面/纯空白虚拟行：只向上移动虚拟行，绝不删远处的文字
        if (region != null) {
            val minY = region.y0.coerceAtLeast(0f)
            val lineH = stepLineH
            if (vy > minY + 0.5f) {
                caret = pos.copy(
                    blockId = null,
                    offsetInBlock = 0,
                    virtualY = (vy - lineH).coerceAtLeast(minY),
                    virtualRowIndex = (pos.virtualRowIndex - 1).coerceAtLeast(0)
                )
                return true
            }
        }
        return false
    }

    /**
     * 光标在一条视觉行的最左边时，退格先做纯导航（不删字/不删媒体）：
     * 1) 若上一视觉行末尾是右侧媒体，把光标移到媒体右侧光标槽（含 caretOnly 窄缝/零宽槽）；
     * 2) 否则移到上一条视觉行末尾（跨流/跨块场景，避免退格无反应）。
     */
    private fun moveCaretToPreviousVisualLine(page: PageLayoutResult, pos: CaretPosition): Boolean {
        val geo = page.resolveCaret(pos) ?: return false
        val curTop = geo.top
        val allLines = page.streams.flatMap { it.lines }

        // 1) 上一行右侧媒体：媒体底边紧贴当前行上方，且中间没有隔着别的文字行。
        val maxGap = page.config.mediaVerticalPad +
            page.config.textMediaGapPx + page.baseLineHeight * 2f + 1f
        var best: Triple<com.sideroca.shinian.core.model.BlockId, com.sideroca.shinian.core.layout.TextRegion, Float>? = null
        for (pm in page.media) {
            val box = MediaGeometry.occupancyBox(pm.placement)
            if (box.bottom > curTop + 0.5f) continue
            val gap = curTop - box.bottom
            if (gap > maxGap) continue
            val hasLineBetween = allLines.any { l ->
                l.glyphs.isNotEmpty() && l.y >= box.bottom - 0.5f && l.bottom <= curTop + 0.5f
            }
            if (hasLineBetween) continue
            val rightRegion = page.regions.asSequence()
                .filter { r ->
                    r.x0 >= box.right - 0.5f &&
                        r.y0 < box.bottom - 0.5f &&
                        r.y1 > box.top + 0.5f
                }
                .minByOrNull { it.x0 } ?: continue
            if (best == null || gap < best!!.third) best = Triple(pm.blockId, rightRegion, gap)
        }
        val bestMedia = best
        if (bestMedia != null) {
            val (blockId, region, _) = bestMedia
            val box = MediaGeometry.occupancyBox(article.mediaPlacements[blockId] ?: return false)
            val x = maxOf(region.x0, box.right) + 0.5f
            val y = maxOf(region.y0, box.top) + 1f
            val hit = page.hitTest(x, y)
            if (hit is PageHit.Caret) {
                caret = hit.position
                selectionAnchor = null
                selectedMedia = null
                return true
            }
        }

        // 2) 上一条视觉行末尾（按纵向最近、同一高度取更靠右的行）。
        val curLine = page.stream(pos.streamId)?.lines?.firstOrNull { l ->
            l.blockId == pos.blockId &&
                pos.offsetInBlock >= l.startOffset && pos.offsetInBlock <= l.endOffset &&
                (pos.rowHint < 0 || l.rowIndex == pos.rowHint)
        }
        val curLineTop = curLine?.y ?: curTop
        val prevLine = allLines.asSequence()
            .filter { it.blockId != pos.blockId || (curLine != null && it.rowIndex < curLine.rowIndex) }
            .filter { it.bottom <= curLineTop + 0.5f }
            .maxWithOrNull(compareBy<LineBox>({ it.bottom }, { it.x1 }))
        if (prevLine != null) {
            val blockLen = (article.blocks[prevLine.blockId] as? TextBlock)?.text?.length ?: prevLine.endOffset
            caret = CaretPosition(
                pageIndex = pageIndex,
                streamId = prevLine.streamId,
                blockId = prevLine.blockId,
                offsetInBlock = prevLine.endOffset.coerceIn(0, blockLen),
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = prevLine.rowIndex
            )
            selectionAnchor = null
            selectedMedia = null
            return true
        }
        return false
    }

    /** IME `deleteSurroundingText` 给的是 UTF-16 码元长度；换算成码点数再删，避免 emoji 被多删。 */
    fun deleteBackwardUtf16(units: Int): Boolean {
        if (units <= 0) return false
        val pos = caret ?: return false
        val bid = pos.blockId ?: return deleteBackward(units)
        val block = article.blocks[bid] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        var start = (at - units).coerceAtLeast(0)
        // 起点正好落在代理对的后半个：把整个代理对算进来，不把 emoji 切一半。
        if (start > 0 && start < block.text.length &&
            Character.isLowSurrogate(block.text[start]) &&
            Character.isHighSurrogate(block.text[start - 1])
        ) start--
        var cp = 0
        var i = start
        while (i < at) {
            i = block.text.offsetByCodePoints(i, 1)
            cp++
        }
        // 块首没有可删字符：仍交给 deleteBackward 走“紧邻媒体/合并上一块”规则（Backspace 与界面键同规则）。
        if (cp == 0) return at == 0 && deleteBackward(1)
        return deleteBackward(cp)
    }

    fun deleteForwardUtf16(units: Int): Boolean {
        if (units <= 0) return false
        val pos = caret ?: return false
        val bid = pos.blockId ?: return deleteForward(units)
        val block = article.blocks[bid] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        var end = (at + units).coerceAtMost(block.text.length)
        if (end in 1 until block.text.length &&
            Character.isHighSurrogate(block.text[end - 1]) &&
            Character.isLowSurrogate(block.text[end])
        ) end++
        var cp = 0
        var i = at
        while (i < end) {
            i = block.text.offsetByCodePoints(i, 1)
            cp++
        }
        // 块尾没有可删字符：仍交给 deleteForward 走“紧邻媒体/合并下一块”规则。
        if (cp == 0) return at == block.text.length && deleteForward(1)
        return deleteForward(cp)
    }

    /** 退格：删除光标前字符；在文字块开头则与同一文字流的上一个文字块合并。保留光标删媒体的规则，媒体删除由后续命令层处理。 */
    fun deleteBackward(count: Int = 1): Boolean {
        if (hasSelection()) return deleteSelection()
        val pos = caret ?: return false
        if (pos.blockId == null) return deleteAtVirtualCaret(pos, count)
        val bid = pos.blockId ?: return false
        val block = article.blocks[bid] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)

        if (at > 0) {
            // 光标在一对空括号/空引号中间按退格：整对删掉（常见编辑器惯例）。
            if (at < block.text.length && AutoPairRules.isPair(block.text[at - 1], block.text[at])) {
                val start = at - 1
                val end = at + 1
                val newText = block.text.removeRange(start, end)
                val newBlock = block.copy(
                    text = newText,
                    spans = shiftSpansDelete(block.spans, start, end),
                    objects = shiftObjectsDelete(block.objects, start, end)
                )
                val editRow = rowHintForEdit(pos)
                pushUndo()
                replaceBlock(newBlock)
                adjustMediaAnchorsForBlockEdit(bid, start, end, 0)
                caret = pos.copy(
                    offsetInBlock = start,
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = editRow,
                    virtualY = null,
                    virtualRowIndex = -1
                )
                return true
            }
            val start = moveBackCodePoints(block.text, at, count.coerceAtLeast(1))
            if (start == at) return false
            // 折叠占位符退格：按“删除占位符还原隐藏内容”展开折叠，绝不丢弃隐藏文字（一次撤销）。
            block.objects.firstOrNull { it.kind == "fold" && it.start == start && it.end == at }?.let { fold ->
                return expandFold(bid, fold.id)
            }
            val removed = at - start
            val newText = block.text.removeRange(start, at)
            val newBlock = block.copy(
                text = newText,
                spans = shiftSpansDelete(block.spans, start, at),
                objects = shiftObjectsDelete(block.objects, start, at)
            )
            val editRow = rowHintForEdit(pos)
            pushUndo()
            replaceBlock(newBlock)
            adjustMediaAnchorsForBlockEdit(bid, start, at, 0)
            caret = pos.copy(
                offsetInBlock = start,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = editRow,
                virtualY = null,
                virtualRowIndex = -1
            )
            return true
        }

        // 块首：纯 JVM 规则判断光标是否直接贴着左侧媒体（光标与媒体之间没有文字/别的对象），
        // 不看媒体高度/是否独占一行；不满足规则就不删远处媒体。
        val page = currentPageOrNull()
        if (!simpleFlowNow()) {
            if (page != null) {
                val adjacent = MediaCaretDeletionRule.adjacentMedia(page, pos, MediaDeleteDirection.BACKWARD)
                if (adjacent != null) return deleteMediaBlock(adjacent)
            } else {
                // 没有布局上下文（老调用/未 layout）的兼容兜底：逻辑顺序前一个是媒体。
                val orderIdx = article.logicalOrder.indexOf(bid)
                if (orderIdx > 0) {
                    val prevLogical = article.blocks[article.logicalOrder[orderIdx - 1]]
                    if (prevLogical is com.sideroca.shinian.core.model.MediaBlock) {
                        return deleteMediaBlock(prevLogical.id)
                    }
                }
            }
        }

        // 块首：合并同流上一个文字块（按块真正所属的流，避免 caret 暂时落在回退流）
        val stream = article.streams.firstOrNull { bid in it.blockIds } ?: return false
        val idx = stream.blockIds.indexOf(bid)
        if (idx <= 0) {
            // 跨视觉行/跨流退格导航：下一行最左按退格先移到上一行末尾；
            // 如果上一行末尾是右侧媒体，则落到媒体右侧光标槽（不直接删媒体，下一次退格才删）。
            if (page != null && moveCaretToPreviousVisualLine(page, pos)) return true
            return false
        }
        val prevId = stream.blockIds[idx - 1]
        val prev = article.blocks[prevId] as? TextBlock ?: return false
        val prevLen = prev.text.length
        val merged = prev.copy(
            text = prev.text + block.text,
            spans = prev.spans + block.spans.map {
                it.copy(start = it.start + prevLen, end = it.end + prevLen)
            },
            objects = prev.objects + block.objects.map {
                it.copy(start = it.start + prevLen, end = it.end + prevLen)
            }
        )
        pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[prevId] = merged
        newBlocks.remove(bid)
        val newStreams = article.streams.map {
            if (it.id == stream.id) it.copy(blockIds = it.blockIds.filter { x -> x != bid }) else it
        }
        val newOrder = article.logicalOrder.filter { it != bid }
        val newOwners = FlowBlockRegionMaintenance.sanitize(
            FlowBlockRegionMaintenance.remapOnMerge(article.flowBlockRegions, prevId, bid),
            newBlocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(
            blocks = newBlocks, streams = newStreams, logicalOrder = newOrder,
            flowBlockRegions = newOwners
        )
        remapMediaAnchorsOnMerge(prevId, bid, prevLen, block.text.length, merged.text.length)
        caret = CaretPosition(
            pageIndex = pageIndex,
            streamId = stream.id,
            blockId = prevId,
            offsetInBlock = prevLen,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        selectedMedia = null
        selectionAnchor = null
        return true
    }

    /** 向前删除（Delete 键）：删光标后字符；块尾则删紧邻媒体或吞并同一文字流下一个文字块（与退格同规则）。 */
    fun deleteForward(count: Int = 1): Boolean {
        if (hasSelection()) return deleteSelection()
        val pos = caret ?: return false
        if (pos.blockId == null) {
            if (simpleFlowNow()) return false
            val page = currentPageOrNull() ?: return false
            val adjacent = MediaCaretDeletionRule.adjacentMedia(page, pos, MediaDeleteDirection.FORWARD)
            return adjacent != null && deleteMediaBlock(adjacent)
        }
        val bid = pos.blockId ?: return false
        val block = article.blocks[bid] as? TextBlock ?: return false
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        if (at < block.text.length) {
            val end = moveForwardCodePoints(block.text, at, count.coerceAtLeast(1))
            block.objects.firstOrNull { it.kind == "fold" && it.start == at && it.end == end }?.let { fold ->
                return expandFold(bid, fold.id)
            }
            val newText = block.text.removeRange(at, end)
            val newBlock = block.copy(
                text = newText,
                spans = shiftSpansDelete(block.spans, at, end),
                objects = shiftObjectsDelete(block.objects, at, end)
            )
            val editRow = rowHintForEdit(pos)
            pushUndo()
            replaceBlock(newBlock)
            adjustMediaAnchorsForBlockEdit(bid, at, end, 0)
            caret = pos.copy(
                offsetInBlock = at,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = editRow
            )
            return true
        }
        // 块尾：与退格同一纯 JVM 规则（方向向前）判断是否删光标右侧紧邻媒体；简单流程不删块媒体。
        val page = currentPageOrNull()
        if (!simpleFlowNow()) {
            if (page != null) {
                val adjacent = MediaCaretDeletionRule.adjacentMedia(page, pos, MediaDeleteDirection.FORWARD)
                if (adjacent != null) return deleteMediaBlock(adjacent)
            } else {
                val orderIdx = article.logicalOrder.indexOf(bid)
                if (orderIdx >= 0 && orderIdx + 1 < article.logicalOrder.size) {
                    val nextLogical = article.blocks[article.logicalOrder[orderIdx + 1]]
                    if (nextLogical is com.sideroca.shinian.core.model.MediaBlock) {
                        return deleteMediaBlock(nextLogical.id)
                    }
                }
            }
        }
        val stream = article.streams.firstOrNull { bid in it.blockIds } ?: return false
        val idx = stream.blockIds.indexOf(bid)
        if (idx < 0 || idx + 1 >= stream.blockIds.size) return false
        val nextId = stream.blockIds[idx + 1]
        val next = article.blocks[nextId] as? TextBlock ?: return false
        val merged = block.copy(
            text = block.text + next.text,
            spans = block.spans + next.spans.map {
                it.copy(start = it.start + block.text.length, end = it.end + block.text.length)
            },
            objects = block.objects + next.objects.map {
                it.copy(start = it.start + block.text.length, end = it.end + block.text.length)
            }
        )
        pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[bid] = merged
        newBlocks.remove(nextId)
        val newStreams = article.streams.map {
            if (it.id == stream.id) it.copy(blockIds = it.blockIds.filter { x -> x != nextId }) else it
        }
        val newOrder = article.logicalOrder.filter { it != nextId }
        val newOwners = FlowBlockRegionMaintenance.sanitize(
            FlowBlockRegionMaintenance.remapOnMerge(article.flowBlockRegions, bid, nextId),
            newBlocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(
            blocks = newBlocks, streams = newStreams, logicalOrder = newOrder,
            flowBlockRegions = newOwners
        )
        remapMediaAnchorsOnMerge(bid, nextId, block.text.length, next.text.length, merged.text.length)
        caret = pos.copy(
            streamId = stream.id,
            blockId = bid,
            offsetInBlock = block.text.length,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1,
            virtualY = null,
            virtualRowIndex = -1
        )
        selectedMedia = null
        selectionAnchor = null
        return true
    }

    /**
     * 在光标处插入固定媒体：把当前文字块按光标切成前后两段，
     * 前段留在当前流，后段按媒体几何放进右侧或媒体下方的新文字流；
     * 光标若在空区域虚拟位置，则媒体直接加入文章（不凭空造文字）。
     */
    /** 新模型：该页有手画 FlowRegion 时启用新规则（媒体不挤压文字、段中不插媒体）。 */
    fun flowModeActive(pageIndex: Int = this.pageIndex): Boolean =
        article.flowRegions.any { it.pageIndex == pageIndex }

    /** 光标是否夹在同一自然段的两个字之间（不含换行/段落边界/空块）。 */
    fun isCaretBetweenCharsInParagraph(block: TextBlock?, offset: Int): Boolean {
        if (block == null) return false
        val at = offset.coerceIn(0, block.text.length)
        if (at <= 0 || at >= block.text.length) return false
        val prev = block.text[at - 1]
        val next = block.text[at]
        return prev != '\n' && next != '\n'
    }

    fun insertMedia(
        media: com.sideroca.shinian.core.model.MediaBlock,
        placement: com.sideroca.shinian.core.model.MediaPlacement,
        contentWidth: Float,
        minTextWidth: Float,
        mediaGap: Float
    ): Boolean {
        // 选中文字时禁止插入媒体；必须在任何状态变更（pushUndo/选区删除）之前拒绝，选区原样保留。
        val flowMode = flowModeActive()
        val pos0 = caret
        val block0 = pos0?.blockId?.let { article.blocks[it] as? TextBlock }
        val midParagraph = flowMode && block0 != null && pos0.blockId != null &&
            isCaretBetweenCharsInParagraph(block0, pos0.offsetInBlock)
        if (!MediaInsertionRule.allowsMediaInsertInFlow(hasSelection(), midParagraph)) return false
        if (article.blocks.containsKey(media.id)) return false
        if (placement.width <= 0f || placement.height <= 0f) return false
        if (placement.occupancyWidth <= 0f || placement.occupancyHeight <= 0f) return false
        pushUndo()
        val pos = pos0
        val bid = pos?.blockId
        val block = block0
        if (flowMode) {
            // 手画区域 flow 页：插入媒体只新增媒体块+位置，不剪开 TextBlock、不新建/改文字流、
            // 不写 StreamHome、不移动文字/光标（媒体不挤压文字；重叠只由 FlowMediaConflict 报告）。
            val newBlocks = LinkedHashMap(article.blocks)
            newBlocks[media.id] = media
            val newPlacements = LinkedHashMap(article.mediaPlacements)
            newPlacements[media.id] = placement
            val order = article.logicalOrder.toMutableList()
            if (block != null && pos != null) {
                val ai = order.indexOf(block.id)
                if (ai < 0) {
                    undoStack.removeLastOrNull()
                    return false
                }
                order.add(ai + 1, media.id)
            } else {
                order.add(media.id)
            }
            article = article.copy(blocks = newBlocks, mediaPlacements = newPlacements, logicalOrder = order)
            selectionAnchor = null
            selectedMedia = media.id
            invalidateLayoutCache()
            return true
        }
        if (simpleFlowNow() && pos != null && block != null) {
            // 收敛模式：插入媒体只新增媒体块+位置，不剪开 TextBlock、不新建 TextStream。
            // 文字绕到右侧/下方由 simpleFlow 排版按媒体障碍几何计算；删除媒体时正文不再需要合并。
            // 先把所属流当前横向区域宽高记成 home（列偏好），否则插媒体后旧流会被重新认成左侧窄列。
            val owner = article.streams.firstOrNull { block.id in it.blockIds }
            var newStreams = article.streams
            if (owner != null && owner.home == null) {
                val curRegion = currentPageOrNull()?.stream(owner.id)?.region
                if (curRegion != null) {
                    val home = com.sideroca.shinian.core.model.StreamHome(
                        curRegion.x0, curRegion.x1, curRegion.y0.coerceAtLeast(0f),
                        if (curRegion.y1 > 1e7f) 1e7f else curRegion.y1
                    )
                    newStreams = newStreams.map { if (it.id == owner.id) it.copy(home = home) else it }
                }
            }
            val newBlocks = LinkedHashMap(article.blocks)
            newBlocks[media.id] = media
            val newPlacements = LinkedHashMap(article.mediaPlacements)
            val anchored = if (placement.anchorBlockId == null) {
                placement.copy(
                    anchorBlockId = block.id,
                    anchorOffset = pos.offsetInBlock.coerceIn(0, block.text.length)
                )
            } else placement
            newPlacements[media.id] = anchored
            val order = article.logicalOrder.toMutableList()
            val ai = order.indexOf(block.id)
            if (ai < 0) {
                undoStack.removeLastOrNull()
                return false
            }
            order.add(ai + 1, media.id)
            article = article.copy(
                blocks = newBlocks,
                mediaPlacements = newPlacements,
                logicalOrder = order,
                streams = newStreams
            )
            selectionAnchor = null
            selectedMedia = null
            invalidateLayoutCache()
            // 插入后光标槽由 core 计算：优先落到新布局媒体右侧区域（含尾部窄缝/零宽槽）；
            // 满宽媒体等没有右侧区域时回退到插入前的原光标。
            val afterPage = if (lastLayoutConfig != null && lastMeasurer != null) currentPageOrNull() else null
            val rightSlot = afterPage?.let {
                com.sideroca.shinian.core.media.SimpleMediaAreaSolver.caretAfterMedia(it, media.id)
            }
            caret = rightSlot ?: pos
            return true
        }
        if (pos == null || block == null) {
            val newBlocks = LinkedHashMap(article.blocks)
            newBlocks[media.id] = media
            val newPlacements = LinkedHashMap(article.mediaPlacements)
            newPlacements[media.id] = placement
            val newOrder = article.logicalOrder + media.id
            article = article.copy(
                blocks = newBlocks,
                mediaPlacements = newPlacements,
                logicalOrder = newOrder
            )
            selectedMedia = media.id
            selectionAnchor = null
            return true
        }

        // 以“块真正所属的流”为准；caret.streamId 可能是合并/撤销后残留的旧流 id（存在但已不含这个块）。
        val stream = article.streams.firstOrNull { bid in it.blockIds }
            ?: article.streams.firstOrNull { it.id == pos.streamId } ?: run {
                undoStack.removeLastOrNull()
                return false
            }
        val at = pos.offsetInBlock.coerceIn(0, block.text.length)
        val prefix = TextStyleOps.clipPrefix(block, at)
        var suffix = TextStyleOps.clipSuffix(block, at)
        // 在行尾/空行插入块媒体时，suffix 若以换行开头，新文字流会先排出一个空行，
        // 看起来就是媒体下方“多了一个空行”。媒体本身占据这个断点，吃掉这个前导换行。
        if (suffix.text.startsWith("\n")) {
            suffix = suffix.copy(
                text = suffix.text.substring(1),
                spans = shiftSpansDelete(suffix.spans, 0, 1),
                objects = shiftObjectsDelete(suffix.objects, 0, 1)
            )
        }
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[block.id] = prefix
        newBlocks[media.id] = media
        val newPlacements = LinkedHashMap(article.mediaPlacements)
        newPlacements[media.id] = placement
        val order = article.logicalOrder.toMutableList()
        val ai = order.indexOf(block.id)
        if (ai < 0) {
            undoStack.removeLastOrNull()
            return false
        }

        val newStreams = ArrayList(article.streams)
        var suffixId: BlockId? = null
        if (suffix.text.isNotEmpty()) {
            val sid = nextBlockId("t")
            suffixId = sid
            // clipSuffix 保留的是原 block.id；放进新 key 时必须把块自身的 id 也改成 sid，
            // 否则 prefix/suffix 两个块都叫 t_0，排版行/光标按 blockId 会撞在一起。
            newBlocks[sid] = suffix.copy(id = sid)
            order.add(ai + 1, media.id)
            order.add(ai + 2, sid)
            val rightStart = placement.x + placement.occupancyWidth + mediaGap
            val rightWidth = contentWidth - rightStart
            val anchor = if (rightWidth >= minTextWidth) {
                com.sideroca.shinian.core.model.StreamAnchor(
                    contentWidth - 1f,
                    maxOf(1f, placement.y + 1f)
                )
            } else {
                com.sideroca.shinian.core.model.StreamAnchor(
                    1f,
                    placement.y + placement.occupancyHeight + mediaGap + 1f
                )
            }
            val newStreamId = nextStreamId()
            newStreams.add(
                TextStream(
                    id = newStreamId,
                    pageIndex = stream.pageIndex,
                    anchor = anchor,
                    blockIds = listOf(sid)
                )
            )
        } else {
            order.add(ai + 1, media.id)
        }

        val ownerPage = article.flowBlockRegions[block.id]?.let { rid ->
            article.flowRegions.firstOrNull { it.id == rid }?.pageIndex
        }
        val splitOwners = if (suffixId != null) {
            FlowBlockRegionMaintenance.onSplit(
                article.flowBlockRegions, block.id, suffixId!!,
                inheritOwner = ownerPage != null && ownerPage == stream.pageIndex
            )
        } else article.flowBlockRegions
        val newOwners = FlowBlockRegionMaintenance.sanitize(
            splitOwners, newBlocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(
            blocks = newBlocks,
            logicalOrder = order,
            streams = newStreams,
            mediaPlacements = newPlacements,
            flowBlockRegions = newOwners
        )
        selectionAnchor = null
        selectedMedia = null
        caret = if (suffixId != null) {
            CaretPosition(
                pageIndex = pageIndex,
                streamId = newStreams.last().id,
                blockId = suffixId,
                offsetInBlock = 0,
                affinity = CaretAffinity.UPSTREAM,
                rowHint = -1
            )
        } else {
            pos.copy(
                streamId = stream.id,
                offsetInBlock = prefix.text.length,
                rowHint = -1,
                affinity = CaretAffinity.DOWNSTREAM
            )
        }
        return true
    }

    private fun nextStreamId(): StreamId {
        while (true) {
            val id = StreamId("s_${idCounter++}")
            if (article.streams.none { it.id == id }) return id
        }
    }

    /** 内部删除选区（不自己入栈，由公开入口统一 pushUndo）。 */
    private fun deleteSelectionInternal(): Boolean {
        val anchor = selectionAnchor ?: return false
        val focus = caret ?: return false
        if (!SelectionMath.hasSelection(article, anchor, focus)) return false
        // 选区范围只认 SelectionMath 的同一套结果：同一文字流按流内顺序，不按全局 logicalOrder 扫别的流。
        val ranges = SelectionMath.textRanges(article, anchor, focus)
        if (ranges.isEmpty()) return false
        val mediaIds = SelectionMath.mediaIds(article, anchor, focus)

        val firstRange = ranges.first()
        val lastRange = ranges.last()
        val firstBlock = article.blocks[firstRange.blockId] as? TextBlock ?: return false

        if (firstRange.blockId == lastRange.blockId) {
            val startOff = firstRange.start.coerceIn(0, firstBlock.text.length)
            val endOff = firstRange.end.coerceIn(startOff, firstBlock.text.length)
            if (endOff <= startOff) return false
            val newText = firstBlock.text.removeRange(startOff, endOff)
            val newBlock = firstBlock.copy(
                text = newText,
                spans = shiftSpansDelete(firstBlock.spans, startOff, endOff),
                objects = shiftObjectsDelete(firstBlock.objects, startOff, endOff)
            )
            replaceBlock(newBlock)
            adjustMediaAnchorsForBlockEdit(firstBlock.id, startOff, endOff, 0)
            val finalStream = article.streams.firstOrNull { firstBlock.id in it.blockIds }
            caret = CaretPosition(
                pageIndex = pageIndex,
                streamId = finalStream?.id ?: firstRangeBlockStreamId(firstBlock.id, anchor),
                blockId = firstBlock.id,
                offsetInBlock = startOff,
                affinity = CaretAffinity.DOWNSTREAM,
                rowHint = -1
            )
            selectionAnchor = null
            selectedMedia = null
            return true
        }

        val lastBlock = article.blocks[lastRange.blockId] as? TextBlock ?: return false
        val firstStart = firstRange.start.coerceIn(0, firstBlock.text.length)
        val lastEnd = lastRange.end.coerceIn(0, lastBlock.text.length)
        val prefix = TextStyleOps.clipPrefix(firstBlock, firstStart)
        val suffix = TextStyleOps.clipSuffix(lastBlock, lastEnd)
        val merged = TextStyleOps.concatWithShift(prefix, suffix)

        val removeIds = LinkedHashSet<BlockId>()
        for (r in ranges) if (r.blockId != firstBlock.id) removeIds.add(r.blockId)
        val removed = LinkedHashSet<BlockId>(removeIds)
        removed.addAll(mediaIds)

        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[firstBlock.id] = merged
        for (id in removed) newBlocks.remove(id)
        val newPlacements = LinkedHashMap(article.mediaPlacements)
        for (id in removed) newPlacements.remove(id)
        // 选区跨块删除：指向首块/末块/被删中间块的媒体锚点映射到合并后的首块偏移。
        for ((mid, pl) in newPlacements.entries.toList()) {
            val ab = pl.anchorBlockId ?: continue
            if (pl.anchorOffset < 0) continue
            val mapped = when {
                ab == firstBlock.id -> {
                    val no = if (pl.anchorOffset <= firstStart) pl.anchorOffset else firstStart
                    firstBlock.id to no
                }
                ab == lastBlock.id -> {
                    val no = if (pl.anchorOffset >= lastEnd) prefix.text.length + (pl.anchorOffset - lastEnd)
                    else prefix.text.length
                    firstBlock.id to no
                }
                ab in removeIds -> firstBlock.id to prefix.text.length
                else -> null
            }
            if (mapped != null) {
                newPlacements[mid] = pl.copy(
                    anchorBlockId = mapped.first,
                    anchorOffset = mapped.second.coerceIn(0, merged.text.length)
                )
            }
        }
        val newOrder = article.logicalOrder.filter { it !in removed }
        val newStreams = article.streams.map { st ->
            st.copy(blockIds = st.blockIds.filter { id -> id !in removed })
        }
        // 跨块选区删除：首块保留 <=firstStart 断点；末块 >=lastEnd 断点映射到合并块；中间/媒体块断点丢弃。
        val newFlowBreaks = ArrayList<com.sideroca.shinian.core.flow.FlowBreak>()
        for (br in article.flowBreaks) {
            when {
                br.blockId == firstBlock.id -> {
                    if (br.offset <= firstStart) newFlowBreaks.add(br)
                }
                br.blockId == lastBlock.id -> {
                    if (br.offset >= lastEnd) {
                        newFlowBreaks.add(com.sideroca.shinian.core.flow.FlowBreak(
                            firstBlock.id,
                            (prefix.text.length + (br.offset - lastEnd)).coerceIn(0, merged.text.length)
                        ))
                    }
                }
                br.blockId in removed -> {}
                else -> newFlowBreaks.add(br)
            }
        }
        val sanitizedBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(newFlowBreaks, newBlocks)
        val newOwners = FlowBlockRegionMaintenance.sanitize(
            FlowBlockRegionMaintenance.onCrossBlockDeleteMerge(article.flowBlockRegions, firstBlock.id, removeIds),
            newBlocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        article = article.copy(
            blocks = newBlocks,
            logicalOrder = newOrder,
            streams = newStreams,
            mediaPlacements = newPlacements,
            flowBreaks = sanitizedBreaks,
            flowBlockRegions = newOwners
        )
        article = normalizeAfterMediaRemoved(article)
        val finalStream = article.streams.firstOrNull { firstBlock.id in it.blockIds }
            ?: article.streams.firstOrNull { it.pageIndex == pageIndex }
        caret = CaretPosition(
            pageIndex = pageIndex,
            streamId = finalStream?.id ?: firstRangeBlockStreamId(firstBlock.id, anchor),
            blockId = firstBlock.id,
            offsetInBlock = prefix.text.length,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        selectionAnchor = null
        selectedMedia = null
        return true
    }

    private fun firstRangeBlockStreamId(blockId: BlockId, fallback: CaretPosition): StreamId =
        article.streams.firstOrNull { blockId in it.blockIds }?.id ?: fallback.streamId

    /**
     * 在光标/选区处插入行内原子对象（公式/折叠/跳转/音频等）：
     * 占一个占位字符，排版引擎按对象尺寸画盒子；原文和隐藏内容保存在对象 payload 里。
     */
    fun insertInlineObject(
        kind: String,
        payload: Map<String, String>,
        width: Float,
        ascent: Float,
        descent: Float,
        placeholder: Char,
        page: PageLayoutResult? = null
    ): Boolean {
        if (width <= 0f) return false
        // 音频是媒体：选中文字时拒绝且保留选区；折叠（kind=fold）不是媒体，放行。
        if (!MediaInsertionRule.allowsInlineInsert(hasSelection(), kind)) return false
        pushUndo()
        if (hasSelection()) {
            if (!deleteSelectionInternal()) {
                undoStack.removeLastOrNull()
                return false
            }
        }
        val inserted = insertTextInternal(placeholder.toString(), page, push = false)
        if (!inserted) {
            undoStack.removeLastOrNull()
            return false
        }
        val pos = caret
        if (pos == null || pos.blockId == null) {
            undoStack.removeLastOrNull()
            return false
        }
        val block = article.blocks[pos.blockId] as? TextBlock
        if (block == null) {
            undoStack.removeLastOrNull()
            return false
        }
        val objStart = (pos.offsetInBlock - 1).coerceAtLeast(0)
        val objEnd = objStart + 1
        if (objEnd > block.text.length) {
            undoStack.removeLastOrNull()
            return false
        }
        val obj = InlineObject(
            id = nextBlockId("o"),
            start = objStart,
            end = objEnd,
            width = width,
            ascent = ascent,
            descent = descent,
            kind = kind,
            payload = payload
        )
        val newObjects = (block.objects.filter { it.end <= objStart || it.start >= objEnd } + obj).sortedBy { it.start }
        val newBlock = block.copy(objects = newObjects)
        replaceBlock(newBlock)
        // 行内对象（音频/折叠/公式）插入后，光标明确落在对象右侧的块内偏移；不依赖旧 rowHint/虚拟行。
        val ownerStream = article.streams.firstOrNull { pos.blockId in it.blockIds }?.id ?: pos.streamId
        caret = CaretPosition(
            pageIndex = pageIndex,
            streamId = ownerStream,
            blockId = pos.blockId,
            offsetInBlock = objEnd,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1,
            virtualY = null,
            virtualRowIndex = -1
        )
        selectionAnchor = null
        return true
    }

    /**
     * 自动跨页：当前页排版内容超过 pageHeight 时，把第一条越界视觉行之后的文字拆到下一页
     * （同一段落从越界行处切开，保留样式/行内对象；在 logicalOrder 插入 PageBreakBlock）。
     * 返回新页号；没有越界返回 null。
     */
    fun splitOverflowToNextPage(
        pageHeight: Float,
        config: StreamLayoutConfig,
        measurer: TextMeasurer
    ): Int? {
        if (pageHeight <= 1f) return null
        val page = layout(config, measurer)
        var bestLine: LineBox? = null
        var bestStream: TextStream? = null
        // flow 页的 LineBox 挂在 __flow_ 合成流上；按 blockId 找回 Article 里真正持有该块的流。
        for (res in page.streams) {
            for (line in res.lines) {
                if (line.bottom > pageHeight + 0.5f && line.y + 0.5f >= pageHeight - line.height) {
                    if (bestLine == null || line.y < bestLine.y) {
                        val ownerStream = article.streams.firstOrNull {
                            it.pageIndex == pageIndex && line.blockId in it.blockIds
                        } ?: article.streams.firstOrNull { it.id == res.streamId }
                        if (ownerStream != null) {
                            bestLine = line
                            bestStream = ownerStream
                        }
                    }
                }
            }
        }
        val line = bestLine ?: return null
        val stream = bestStream ?: return null
        val block = article.blocks[line.blockId] as? TextBlock ?: return null
        if (block.text.isEmpty()) return null
        val at = line.startOffset.coerceIn(0, block.text.length)
        val newPage = pageCount()
        val newStreamId = nextStreamId()
        val newBlocks = LinkedHashMap(article.blocks)
        val newStreams = ArrayList(article.streams)
        val newOrder = article.logicalOrder.toMutableList()
        pushUndo()
        var splitNewId: BlockId? = null
        if (at > 0 && at < block.text.length) {
            val prefix = TextStyleOps.clipPrefix(block, at)
            val suffix = TextStyleOps.clipSuffix(block, at)
            newBlocks[block.id] = prefix
            val sid = nextBlockId("t")
            splitNewId = sid
            newBlocks[sid] = suffix.copy(id = sid)
            val ns = TextStream(
                id = newStreamId,
                pageIndex = newPage,
                anchor = stream.anchor,
                blockIds = listOf(sid)
            )
            newStreams.add(ns)
            val idx = newOrder.indexOf(block.id)
            val pb = nextBlockId("pb")
            newBlocks[pb] = com.sideroca.shinian.core.model.PageBreakBlock(pb)
            val insertAt = if (idx >= 0) idx + 1 else newOrder.size
            newOrder.add(insertAt.coerceIn(0, newOrder.size), pb)
            newOrder.add((insertAt + 1).coerceIn(0, newOrder.size), sid)
            val c = caret
            if (c?.blockId == block.id && c.offsetInBlock >= at) {
                pageIndex = newPage
                caret = c.copy(
                    pageIndex = newPage,
                    streamId = newStreamId,
                    blockId = sid,
                    offsetInBlock = c.offsetInBlock - at,
                    rowHint = -1
                )
            }
            val a = selectionAnchor
            if (a?.blockId == block.id && a.offsetInBlock >= at) {
                selectionAnchor = a.copy(
                    pageIndex = newPage,
                    streamId = newStreamId,
                    blockId = sid,
                    offsetInBlock = a.offsetInBlock - at,
                    rowHint = -1
                )
            }
        } else if (at == 0) {
            // 整块移动到下一页
            val idxStream = newStreams.indexOfFirst { it.id == stream.id }
            if (idxStream >= 0) {
                newStreams[idxStream] = stream.copy(blockIds = stream.blockIds.filter { it != block.id })
            }
            newStreams.add(
                TextStream(
                    id = newStreamId,
                    pageIndex = newPage,
                    anchor = stream.anchor,
                    blockIds = listOf(block.id)
                )
            )
            val idx = newOrder.indexOf(block.id)
            val pb = nextBlockId("pb")
            newBlocks[pb] = com.sideroca.shinian.core.model.PageBreakBlock(pb)
            if (idx >= 0) newOrder.add(idx, pb) else newOrder.add(pb)
            val c = caret
            if (c?.blockId == block.id) {
                pageIndex = newPage
                caret = c.copy(pageIndex = newPage, streamId = newStreamId, rowHint = -1)
            }
            val a = selectionAnchor
            if (a?.blockId == block.id) {
                selectionAnchor = a.copy(pageIndex = newPage, streamId = newStreamId, rowHint = -1)
            }
        } else {
            undoStack.removeLastOrNull()
            return null
        }
        val ownerRid = article.flowBlockRegions[block.id]
        val ownerPage = ownerRid?.let { rid -> article.flowRegions.firstOrNull { it.id == rid }?.pageIndex }
        var ownersRaw = when {
            splitNewId != null && ownerPage == newPage ->
                FlowBlockRegionMaintenance.onSplit(article.flowBlockRegions, block.id, splitNewId!!, inheritOwner = true)
            splitNewId != null ->
                FlowBlockRegionMaintenance.onSplit(article.flowBlockRegions, block.id, splitNewId!!, inheritOwner = false)
            at == 0 && ownerPage != null && ownerPage != newPage ->
                FlowBlockRegionMaintenance.afterBlocksRemoved(article.flowBlockRegions, setOf(block.id))
            else -> article.flowBlockRegions
        }
        val newOwners = FlowBlockRegionMaintenance.sanitize(
            ownersRaw, newBlocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        val splitIdForBreaks = splitNewId
        val newBreaks = if (splitIdForBreaks != null) {
            com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(
                com.sideroca.shinian.core.flow.FlowBreakMaintenance.remapOnSplit(
                    article.flowBreaks, block.id, splitIdForBreaks, at
                ),
                newBlocks
            )
        } else article.flowBreaks
        article = article.copy(
            blocks = newBlocks, logicalOrder = newOrder, streams = newStreams,
            flowBlockRegions = newOwners,
            flowBreaks = newBreaks
        )
        if (at > 0 && at < block.text.length && article.mediaPlacements.isNotEmpty()) {
            val placements = LinkedHashMap(article.mediaPlacements)
            val blockIdx = newOrder.indexOf(block.id)
            val splitId = if (blockIdx >= 0) newOrder.getOrNull(blockIdx + 2) else null
            val splitBlock = splitId?.let { newBlocks[it] as? TextBlock }
            if (splitId != null && splitBlock != null) {
                var changed = false
                for ((mid, pl) in article.mediaPlacements) {
                    if (pl.anchorBlockId == block.id && pl.anchorOffset >= at) {
                        placements[mid] = pl.copy(
                            anchorBlockId = splitId,
                            anchorOffset = (pl.anchorOffset - at).coerceIn(0, splitBlock.text.length)
                        )
                        changed = true
                    }
                }
                if (changed) article = article.copy(mediaPlacements = placements)
            }
        }
        return newPage
    }

    /** 在当前页新增一条独立文字流 + 文字块（AI 魔法报纸 newspaper_row 用）。 */
    fun addTextStreamBlock(
        pageIndex: Int,
        anchor: com.sideroca.shinian.core.model.StreamAnchor,
        text: String,
        spans: List<TextSpan> = emptyList()
    ): BlockId? {
        if (text.isEmpty()) return null
        pushUndo()
        val bid = nextBlockId("t")
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[bid] = TextBlock(bid, text, spans)
        val sid = nextStreamId()
        val newStreams = article.streams + TextStream(
            id = sid,
            pageIndex = pageIndex,
            anchor = anchor,
            blockIds = listOf(bid)
        )
        article = article.copy(
            blocks = newBlocks,
            logicalOrder = article.logicalOrder + bid,
            streams = newStreams
        )
        caret = CaretPosition(
            pageIndex = pageIndex,
            streamId = sid,
            blockId = bid,
            offsetInBlock = 0,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        selectedMedia = null
        selectionAnchor = null
        return bid
    }

    /** 把当前同一文字块选区折叠成一个折叠对象；隐藏内容原样存入 payload。 */
    fun foldSelection(title: String, width: Float, ascent: Float, descent: Float, page: PageLayoutResult? = null): Boolean {
        val ranges = selectedTextRanges()
        if (ranges.size != 1) return false
        val r = ranges.single()
        val block = article.blocks[r.blockId] as? TextBlock ?: return false
        val s0 = r.start.coerceIn(0, block.text.length)
        val e0 = r.end.coerceIn(s0, block.text.length)
        if (e0 <= s0) return false
        // 任何与选区相交的折叠都拒绝（以前只拦"完全在选区内"，半覆盖会把折叠内容切坏）。
        if (block.objects.any { it.kind == "fold" && it.start < e0 && it.end > s0 }) return false
        val hidden = block.text.substring(s0, e0)
        val hiddenSpans = block.spans.mapNotNull { sp ->
            val st = maxOf(sp.start, s0)
            val en = minOf(sp.end, e0)
            if (en > st) sp.copy(start = st - s0, end = en - s0) else null
        }
        val hiddenObjects = block.objects.mapNotNull { o ->
            val st = maxOf(o.start, s0)
            val en = minOf(o.end, e0)
            if (en > st) o.copy(start = st - s0, end = en - s0) else null
        }
        val miniBlock = TextBlock(BlockId("fold_content"), hidden, hiddenSpans, hiddenObjects)
        val miniArticle = Article(
            id = "fold_" + block.id.value + "_" + s0,
            title = "",
            blocks = mapOf(miniBlock.id to miniBlock),
            logicalOrder = listOf(miniBlock.id),
            streams = listOf(TextStream(StreamId("main"), pageIndex, StreamAnchor(1f, 1f), listOf(miniBlock.id))),
            mediaPlacements = emptyMap()
        )
        val hiddenArticleJson = try { com.sideroca.shinian.core.data.ArticleCodec.encode(miniArticle) } catch (_: Throwable) { "" }
        val payload = HashMap<String, String>()
        payload["title"] = title
        payload["hidden"] = hidden
        if (hiddenArticleJson.isNotEmpty()) payload["hiddenArticle"] = hiddenArticleJson
        return insertInlineObject("fold", payload, width, ascent, descent, '\uE000', page)
    }

    /** 文本清理：有选区就清理选区内，无选区清理所有文字块；样式/对象跟着平移。 */
    fun applyTextCleanup(mode: TextCleanupMode): Boolean {
        val selected = selectedTextRanges()
        val targets: List<Pair<BlockId, IntRange>> = if (selected.isNotEmpty()) {
            selected.map { it.blockId to (it.start until it.end) }
        } else {
            article.logicalOrder.mapNotNull { id ->
                val b = article.blocks[id] as? TextBlock ?: return@mapNotNull null
                if (b.text.isEmpty()) null else id to (0 until b.text.length)
            }
        }
        if (targets.isEmpty()) return false
        val newBlocks = LinkedHashMap(article.blocks)
        val anchorEdits = ArrayList<Pair<BlockId, Pair<List<IntRange>, Int>>>()
        var changed = false
        for ((id, range) in targets) {
            val b = newBlocks[id] as? TextBlock ?: continue
            val del = TextCleanup.rangesForBlock(b, range.first, range.last + 1, mode)
            if (del.isEmpty()) continue
            val nb = TextStyleOps.deleteRanges(b, del)
            newBlocks[id] = nb
            anchorEdits.add(id to (del to nb.text.length))
            changed = true
        }
        if (!changed) return false
        pushUndo()
        article = article.copy(blocks = newBlocks)
        for ((id, pair) in anchorEdits) adjustMediaAnchorsForDeletedRanges(id, pair.first, pair.second)
        selectionAnchor = null
        if (caret?.blockId != null) {
            val cb = newBlocks[caret!!.blockId] as? TextBlock
            if (cb != null) {
                caret = caret!!.copy(
                    offsetInBlock = caret!!.offsetInBlock.coerceIn(0, cb.text.length),
                    rowHint = -1
                )
            }
        }
        return true
    }

    /** 段首缩进：在非空段落开头插入全角空格（已有缩进的跳过），作用域为选区或全文。 */
    fun indentParagraphs(indentText: String = "\u3000\u3000"): Boolean {
        if (indentText.isEmpty()) return false
        val selected = selectedTextRanges()
        val targetIds: Set<BlockId> = if (selected.isNotEmpty()) selected.map { it.blockId }.toSet()
        else article.logicalOrder.filter { article.blocks[it] is TextBlock }.toSet()
        if (targetIds.isEmpty()) return false
        val newBlocks = LinkedHashMap(article.blocks)
        val insertEdits = ArrayList<Pair<BlockId, List<Int>>>()
        var changed = false
        for (id in targetIds) {
            val b = newBlocks[id] as? TextBlock ?: continue
            if (b.text.isEmpty()) continue
            val lines = b.text.split('\n')
            // 用偏移定位每段起点；按段从后往前插入，避免偏移失效
            val starts = ArrayList<Int>()
            var pos = 0
            for (i in lines.indices) {
                starts.add(pos)
                pos += lines[i].length + 1
            }
            val insertAt = ArrayList<Int>()
            for (i in lines.indices) {
                val line = lines[i]
                if (line.isEmpty()) continue
                val st = starts[i]
                if (st < b.text.length && (b.text[st] == '\u3000' || b.text[st] == ' ')) continue
                // 选区过滤：只缩进与选区相交的段
                if (selected.isNotEmpty()) {
                    val selRanges = selected.filter { it.blockId == id }
                    val lineEnd = st + line.length
                    if (selRanges.none { it.start < lineEnd && it.end > st }) continue
                }
                if (line.all { it.isWhitespace() }) continue
                insertAt.add(st)
            }
            if (insertAt.isEmpty()) continue
            var text = b.text
            var spans = b.spans
            var objs = b.objects
            for (st in insertAt.sortedDescending()) {
                val len = indentText.length
                spans = spans.map { sp ->
                    when {
                        sp.end <= st -> sp
                        sp.start >= st -> sp.copy(start = sp.start + len, end = sp.end + len)
                        else -> sp.copy(end = sp.end + len)
                    }
                }
                objs = objs.map { o ->
                    when {
                        o.end <= st -> o
                        o.start >= st -> o.copy(start = o.start + len, end = o.end + len)
                        else -> o.copy(end = o.end + len)
                    }
                }
                text = text.substring(0, st) + indentText + text.substring(st)
            }
            newBlocks[id] = b.copy(text = text, spans = spans, objects = objs)
            insertEdits.add(id to insertAt)
            changed = true
        }
        if (!changed) return false
        pushUndo()
        article = article.copy(blocks = newBlocks)
        for ((id, positions) in insertEdits) {
            val newLen = (newBlocks[id] as? TextBlock)?.text?.length ?: 0
            adjustMediaAnchorsForInsertions(id, positions, indentText.length, newLen)
        }
        selectionAnchor = null
        if (caret?.blockId != null) {
            val cb = newBlocks[caret!!.blockId] as? TextBlock
            if (cb != null) {
                caret = caret!!.copy(
                    offsetInBlock = caret!!.offsetInBlock.coerceIn(0, cb.text.length),
                    rowHint = -1
                )
            }
        }
        return true
    }

    /** 修改行内对象（公式 LaTeX/折叠标题/跳转文字等）；保留占位与位置，撤销可恢复。 */
    fun updateInlineObject(
        blockId: BlockId,
        objectId: BlockId,
        transform: (InlineObject) -> InlineObject
    ): Boolean {
        val block = article.blocks[blockId] as? TextBlock ?: return false
        val idx = block.objects.indexOfFirst { it.id == objectId }
        if (idx < 0) return false
        val old = block.objects[idx]
        val next = transform(old)
        if (next.width <= 0f || next.start < 0 || next.end > block.text.length || next.end <= next.start) return false
        if (next == old) return false
        pushUndo()
        val objects = block.objects.toMutableList()
        objects[idx] = next
        replaceBlock(block.copy(objects = objects.sortedBy { it.start }))
        return true
    }

    /** 公式真实位图尺寸回写：只校正对象尺寸/基线，不额外入撤销栈（随插入一起撤销）。 */
    fun resizeInlineObject(
        blockId: BlockId,
        objectId: BlockId,
        width: Float,
        ascent: Float,
        descent: Float
    ): Boolean {
        val block = article.blocks[blockId] as? TextBlock ?: return false
        val idx = block.objects.indexOfFirst { it.id == objectId }
        if (idx < 0) return false
        val old = block.objects[idx]
        if (old.width <= 0f || width <= 0f) return false
        val next = old.copy(
            width = width.coerceAtLeast(1f),
            ascent = ascent,
            descent = descent.coerceAtLeast(1f)
        )
        if (kotlin.math.abs(next.width - old.width) < 0.5f &&
            kotlin.math.abs(next.ascent - old.ascent) < 0.5f &&
            kotlin.math.abs(next.descent - old.descent) < 0.5f) return false
        val objects = block.objects.toMutableList()
        objects[idx] = next
        replaceBlock(block.copy(objects = objects))
        return true
    }

    /** 展开折叠对象：恢复富文本样式/行内对象；支持新折叠快照、旧 RichText JSON、纯文本。 */
    fun expandFold(blockId: BlockId, objectId: BlockId): Boolean {
        val block = article.blocks[blockId] as? TextBlock ?: return false
        val obj = block.objects.firstOrNull { it.id == objectId && it.kind == "fold" } ?: return false
        val s = obj.start.coerceIn(0, block.text.length)
        val e = obj.end.coerceIn(s, block.text.length)
        if (e <= s) return false

        var hidden = obj.payload["hidden"].orEmpty()
        var hiddenSpans: List<TextSpan> = emptyList()
        var hiddenObjects: List<InlineObject> = emptyList()
        val snapshot = obj.payload["hiddenArticle"]
        if (!snapshot.isNullOrBlank()) {
            try {
                val mini = com.sideroca.shinian.core.data.ArticleCodec.decode(snapshot)
                val tb = mini?.blocks?.values?.firstOrNull { it is TextBlock } as? TextBlock
                if (tb != null) {
                    hidden = tb.text
                    hiddenSpans = tb.spans
                    hiddenObjects = tb.objects
                }
            } catch (_: Throwable) {}
        }
        if (hiddenSpans.isEmpty() && hiddenObjects.isEmpty() && hidden.trimStart().startsWith("{")) {
            try {
                val tmp = com.sideroca.shinian.core.data.LegacyRichTextMigration.migrate(
                    "fold_" + obj.id.value, "", hidden,
                    com.sideroca.shinian.core.data.LegacyRichTextMigration.Options(
                        contentWidth = lastLayoutConfig?.contentWidth ?: 360f,
                        baseFontPx = lastLayoutConfig?.baseFontPx ?: 15f,
                        density = 1f,
                        quoteGapPx = 16f
                    )
                )
                val sb = StringBuilder()
                val spOut = ArrayList<TextSpan>()
                val obOut = ArrayList<InlineObject>()
                for (id in tmp.logicalOrder) {
                    when (val b = tmp.blocks[id]) {
                        is TextBlock -> {
                            val off = sb.length
                            sb.append(b.text)
                            b.spans.forEach { spOut.add(it.copy(start = it.start + off, end = it.end + off)) }
                            b.objects.forEach { obOut.add(it.copy(start = it.start + off, end = it.end + off)) }
                        }
                        is com.sideroca.shinian.core.model.MediaBlock -> {
                            val off = sb.length
                            sb.append("▣")
                            obOut.add(
                                com.sideroca.shinian.core.model.InlineObject(
                                    id = BlockId("fo_" + obj.id.value + "_" + off),
                                    start = off, end = off + 1,
                                    width = 24f, ascent = -18f, descent = 6f,
                                    kind = "media_fold",
                                    payload = mapOf("path" to b.source, "kind" to b.kind.name)
                                )
                            )
                        }
                        else -> {}
                    }
                }
                hidden = sb.toString()
                hiddenSpans = spOut
                hiddenObjects = obOut
            } catch (_: Throwable) {
                hidden = try {
                    org.json.JSONObject(hidden).optString("t", hidden)
                } catch (_: Throwable) {
                    hidden
                }
            }
        }
        val delta = hidden.length - (e - s)
        val newText = block.text.substring(0, s) + hidden + block.text.substring(e)
        val newSpans = ArrayList<TextSpan>()
        val newObjects = ArrayList<InlineObject>()
        for (sp in block.spans) {
            if (sp.start >= e) newSpans.add(sp.copy(start = sp.start + delta, end = sp.end + delta))
            else if (sp.end <= s) newSpans.add(sp)
            else {
                val ns = sp.start.coerceAtMost(s)
                val ne = (if (sp.end >= e) sp.end + delta else s).coerceAtLeast(ns)
                if (ne > ns) newSpans.add(sp.copy(start = ns, end = ne))
            }
        }
        for (o in block.objects) {
            if (o.id == obj.id) continue
            if (o.start >= e) newObjects.add(o.copy(start = o.start + delta, end = o.end + delta))
            else if (o.end <= s) newObjects.add(o)
            else {
                val ns = o.start.coerceAtMost(s)
                val ne = (if (o.end >= e) o.end + delta else s).coerceAtLeast(ns)
                if (ne > ns) newObjects.add(o.copy(start = ns, end = ne))
            }
        }
        hiddenSpans.forEach { newSpans.add(it.copy(start = it.start + s, end = it.end + s)) }
        hiddenObjects.forEach { newObjects.add(it.copy(start = it.start + s, end = it.end + s)) }
        pushUndo()
        replaceBlock(block.copy(text = newText, spans = newSpans, objects = newObjects.sortedBy { it.start }))
        adjustMediaAnchorsForBlockEdit(blockId, s, e, hidden.length)
        caret = CaretPosition(
            pageIndex = pageIndex,
            streamId = caret?.streamId ?: article.streams.firstOrNull { blockId in it.blockIds }?.id ?: caret?.streamId ?: StreamId("main"),
            blockId = blockId,
            offsetInBlock = s + hidden.length,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        selectionAnchor = if (caret?.streamId != null) null else selectionAnchor
        return true
    }

    /**
     * 只读读取折叠对象里的隐藏内容（供「展开内容」预览卡/搜索使用）：
     * 不修改 Article、不移动光标、不进撤销；不是 fold 对象返回 null。
     */
    fun foldPreviewText(blockId: BlockId, objectId: BlockId): String? {
        val block = article.blocks[blockId] as? TextBlock ?: return null
        val obj = block.objects.firstOrNull { it.id == objectId && it.kind == "fold" } ?: return null
        val snapshot = obj.payload["hiddenArticle"]
        if (!snapshot.isNullOrBlank()) {
            try {
                val mini = com.sideroca.shinian.core.data.ArticleCodec.decode(snapshot)
                if (mini != null) {
                    val tb = mini.blocks.values.firstOrNull { it is TextBlock } as? TextBlock
                    if (tb != null) return tb.text
                }
            } catch (_: Throwable) {
            }
        }
        val raw = obj.payload["hidden"] ?: ""
        if (raw.trimStart().startsWith("{")) {
            return try {
                org.json.JSONObject(raw).optString("t", raw)
            } catch (_: Throwable) {
                raw
            }
        }
        return raw
    }

    /**
     * 明确删除折叠入口：移除折叠占位对象并把隐藏内容还原回正文（一次撤销）。
     * 注意：仅供「删除」按钮/退格删除占位符使用；「展开内容」只调用 [foldPreviewText] 预览，绝不删折叠。
     */
    fun removeFoldRestoringContent(blockId: BlockId, objectId: BlockId): Boolean =
        expandFold(blockId, objectId)

    /** 只读：当前页疑似旧版误点产生的窄列（默认不自动合并，仅供显式恢复工具展示）。 */
    fun narrowColumnCandidates(): List<NarrowColumnCandidate> {
        val cw = lastLayoutConfig?.contentWidth ?: 300f
        return NarrowColumnRecovery.candidates(article, pageIndex, cw)
    }

    /**
     * 显式恢复旧多窄列（默认绝不自动调用）：把指定（或全部候选）窄列流并入同页最宽流，
     * 按 logicalOrder 保持文字顺序、清目标流 home 恢复整行排版；一次 undo，可撤销。
     */
    fun recoverNarrowColumns(streamIds: List<StreamId>? = null): NarrowColumnRecoveryResult {
        val cw = lastLayoutConfig?.contentWidth ?: 300f
        val ids = streamIds ?: narrowColumnCandidates().map { it.streamId }
        if (ids.isEmpty()) return NarrowColumnRecoveryResult(0, 0, false)
        val plan = NarrowColumnRecovery.planMerge(article, pageIndex, ids, cw)
            ?: return NarrowColumnRecoveryResult(0, 0, false)
        val removeSet = plan.mergedStreamIds.toSet()
        val moved = article.streams.filter { it.id in removeSet }.sumOf { it.blockIds.size }
        pushUndo()
        article = NarrowColumnRecovery.apply(article, plan)
        fun remap(pos: CaretPosition?): CaretPosition? {
            if (pos == null) return null
            if (pos.streamId in removeSet) return pos.copy(streamId = plan.targetStreamId, rowHint = -1)
            return pos
        }
        caret = remap(caret)
        selectionAnchor = remap(selectionAnchor)
        invalidateLayoutCache()
        return NarrowColumnRecoveryResult(plan.mergedStreamIds.size, moved, true)
    }

    /**
     * 显式清除 FlowBreak：blockId=null 清全部；否则只清该文字块。进撤销，返回清除条数。
     * 用于 AI `flow.clear_breaks` / 恢复工具，不自动触发。
     */
    fun clearFlowBreaks(blockId: BlockId? = null): Int {
        val before = article.flowBreaks
        val after = if (blockId == null) emptyList() else before.filterNot { it.blockId == blockId }
        if (after == before) return 0
        pushUndo()
        article = article.copy(flowBreaks = after)
        invalidateLayoutCache()
        return before.size - after.size
    }

    /**
     * 显式数据体检（AI `flow.sanitize`）：清洗无效/重复 FlowBreak 与 flowBlockRegions 引用。
     * 有变化才 pushUndo 一步撤销，无变化不改 Article。
     */
    fun sanitizeFlowData(): FlowSanitizeResult {
        val oldBreaks = article.flowBreaks
        val oldOwners = article.flowBlockRegions
        val cleanBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(oldBreaks, article.blocks)
        val regionIds = article.flowRegions.mapTo(HashSet()) { it.id }
        val cleanOwners = FlowBlockRegionMaintenance.sanitize(oldOwners, article.blocks, regionIds)
        val changed = cleanBreaks != oldBreaks || cleanOwners != oldOwners
        if (changed) {
            pushUndo()
            article = article.copy(flowBreaks = cleanBreaks, flowBlockRegions = cleanOwners)
            invalidateLayoutCache()
        }
        return FlowSanitizeResult(
            removedBreaks = (oldBreaks.size - cleanBreaks.size).coerceAtLeast(0),
            removedOwners = (oldOwners.size - cleanOwners.size).coerceAtLeast(0),
            changed = changed
        )
    }

    /** 搜索跳转/选区定位用：选中某个文字块的 [start,end) 并切到它所在页（不产生撤销）。 */
    fun selectTextRange(blockId: BlockId, start: Int, end: Int): Boolean {
        val block = article.blocks[blockId] as? TextBlock ?: return false
        val stream = article.streams.firstOrNull { blockId in it.blockIds } ?: return false
        val len = block.text.length
        val s = start.coerceIn(0, len)
        val e = end.coerceIn(s, len)
        if (e <= s) return false
        if (pageIndex != stream.pageIndex) pageIndex = stream.pageIndex
        selectionAnchor = CaretPosition(
            pageIndex = stream.pageIndex,
            streamId = stream.id,
            blockId = blockId,
            offsetInBlock = s,
            affinity = CaretAffinity.UPSTREAM,
            rowHint = -1
        )
        caret = CaretPosition(
            pageIndex = stream.pageIndex,
            streamId = stream.id,
            blockId = blockId,
            offsetInBlock = e,
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = -1
        )
        selectedMedia = null
        return true
    }

    /** 开始一次媒体拖动事务（只在结束时进一次撤销栈）。 */
    fun beginMediaEdit(blockId: BlockId): Boolean {
        if (!article.mediaPlacements.containsKey(blockId)) return false
        mediaGestureSnapshot = Snapshot(article, caret, selectionAnchor, selectedMedia, pageIndex)
        mediaGestureBlock = blockId
        return true
    }

    /** 拖动过程中的实时更新：不入撤销栈，不改其他数据。移动重叠时拒绝（停在上一合法位置）。 */
    fun updateMediaPlacementDuringGesture(
        blockId: BlockId,
        transform: (com.sideroca.shinian.core.model.MediaPlacement) -> com.sideroca.shinian.core.model.MediaPlacement
    ): Boolean {
        if (mediaGestureBlock != blockId) return false
        val old = article.mediaPlacements[blockId] ?: return false
        val rawNext = transform(old)
        if (rawNext.width <= 0f || rawNext.height <= 0f ||
            rawNext.occupancyWidth <= 0f || rawNext.occupancyHeight <= 0f || rawNext == old) return false
        val guarded = guardMediaPlacementEdit(blockId, old, rawNext) ?: return false
        article = article.copy(mediaPlacements = guarded)
        invalidateLayoutCache()
        return true
    }

    /** 结束媒体拖动事务：有实际变化才入撤销栈并返回 true。 */
    fun endMediaEdit(): Boolean {
        val snap = mediaGestureSnapshot ?: return false
        val changed = snap.article != article
        mediaGestureSnapshot = null
        mediaGestureBlock = null
        if (!changed) return false
        rebalanceStreamsForMedia(lastLayoutConfig)
        undoStack.addLast(snap)
        while (undoStack.size > 100) undoStack.removeFirst()
        redoStack.clear()
        return true
    }

    /** 取消媒体拖动事务：恢复到开始前状态，不入栈。 */
    fun cancelMediaEdit() {
        val snap = mediaGestureSnapshot ?: return
        mediaGestureSnapshot = null
        mediaGestureBlock = null
        restoring = true
        article = snap.article
        caret = snap.caret
        selectionAnchor = snap.selectionAnchor
        selectedMedia = snap.selectedMedia
        pageIndex = snap.pageIndex
        invalidateLayoutCache()
        restoring = false
    }

    /** 修改媒体空间数据（移动/缩放/旋转/形状）；保持编号与逻辑顺序不变，撤销可恢复。 */
    fun updateMediaPlacement(
        blockId: BlockId,
        transform: (com.sideroca.shinian.core.model.MediaPlacement) -> com.sideroca.shinian.core.model.MediaPlacement
    ): Boolean {
        val old = article.mediaPlacements[blockId] ?: return false
        val next = transform(old)
        if (next.width <= 0f || next.height <= 0f ||
            next.occupancyWidth <= 0f || next.occupancyHeight <= 0f) return false
        if (next == old) return false
        val guarded = guardMediaPlacementEdit(blockId, old, next) ?: return false
        pushUndo()
        article = article.copy(mediaPlacements = guarded)
        if (!flowModeActive()) rebalanceStreamsForMedia(lastLayoutConfig)
        return true
    }

    /**
     * 媒体移动/缩放统一碰撞：
     * - 移动：超出内容宽/与已有媒体（footprint+gap）冲突时返回 null（调用方保持上一合法位置）；
     * - 缩放：先沿用“右侧邻居让位”；仍冲突则从旧尺寸向目标尺寸二分，取最大合法占位尺寸；
     * - 只旋转/改形状不改位置尺寸：不拦截（仍在原占位框内）。
     */
    private fun guardMediaPlacementEdit(
        blockId: BlockId,
        old: com.sideroca.shinian.core.model.MediaPlacement,
        next: com.sideroca.shinian.core.model.MediaPlacement
    ): Map<BlockId, com.sideroca.shinian.core.model.MediaPlacement>? {
        val cfg = lastLayoutConfig ?: return LinkedHashMap<BlockId, com.sideroca.shinian.core.model.MediaPlacement>(article.mediaPlacements).also { it[blockId] = next }
        val cw = cfg.contentWidth.coerceAtLeast(1f)
        val gap = cfg.textMediaGapPx.coerceAtLeast(0f)
        val moved = kotlin.math.abs(next.x - old.x) > 0.01f || kotlin.math.abs(next.y - old.y) > 0.01f
        val resized = kotlin.math.abs(next.occupancyWidth - old.occupancyWidth) > 0.01f ||
            kotlin.math.abs(next.occupancyHeight - old.occupancyHeight) > 0.01f
        val others = article.mediaPlacements.filterKeys { it != blockId }.values
        if (moved) {
            val maxX = (cw - next.occupancyWidth).coerceAtLeast(0f)
            val cand = next.copy(
                x = next.x.coerceIn(0f, maxX),
                y = next.y.coerceAtLeast(0f)
            )
            if (MediaCollisionSolver.collides(
                    cand, others.filter { it.pageIndex == cand.pageIndex }, cand.pageIndex, gap
                )
            ) return null
            // 移动不触发缩放/挤压其他媒体，保持位置独立。
            val out = LinkedHashMap(article.mediaPlacements)
            out[blockId] = cand
            return out
        }
        if (resized) {
            val grew = next.occupancyWidth > old.occupancyWidth + 0.01f ||
                next.occupancyHeight > old.occupancyHeight + 0.01f
            val tempMap = LinkedHashMap(article.mediaPlacements)
            tempMap[blockId] = next
            val squeezed = squeezeRightNeighborsAfterGrow(blockId, old, next, tempMap)
            val samePageOthers = squeezed.filterKeys { it != blockId }
                .values.filter { it.pageIndex == next.pageIndex }
            if (!MediaCollisionSolver.collides(next, samePageOthers, next.pageIndex, gap)) {
                return squeezed
            }
            if (!grew) {
                // 缩小/保持尺寸不因旧重叠被拒绝，但也不应引入新碰撞（通常缩小只会更安全）。
                val plainOthers = others.filter { it.pageIndex == next.pageIndex }
                if (MediaCollisionSolver.collides(next, plainOthers, next.pageIndex, gap)) return null
                val out = LinkedHashMap(article.mediaPlacements)
                out[blockId] = next
                return out
            }
            // 目标尺寸冲突（例如上方/下方/左侧媒体）：保持锚点 x/y，从旧尺寸向目标二分。
            val plainOthers = others.filter { it.pageIndex == next.pageIndex }
            var lo = 0f
            var hi = 1f
            var best: com.sideroca.shinian.core.model.MediaPlacement? = null
            repeat(16) {
                val mid = (lo + hi) / 2f
                val tw = (old.occupancyWidth + (next.occupancyWidth - old.occupancyWidth) * mid).coerceAtLeast(0.01f)
                val th = (old.occupancyHeight + (next.occupancyHeight - old.occupancyHeight) * mid).coerceAtLeast(0.01f)
                val test = old.withOccupancy(tw, th).copy(
                    shape = next.shape,
                    cornerRadius = next.cornerRadius,
                    rotationDeg = next.rotationDeg,
                    customShapePath = next.customShapePath,
                    customPolygonPoints = next.customPolygonPoints,
                    footprint = next.footprint,
                    layoutContour = next.layoutContour
                )
                if (!MediaCollisionSolver.collides(test, plainOthers, test.pageIndex, gap)) {
                    best = test
                    lo = mid
                } else {
                    hi = mid
                }
            }
            val accepted = best ?: return null
            val out = LinkedHashMap(article.mediaPlacements)
            out[blockId] = accepted
            return out
        }
        val out = LinkedHashMap(article.mediaPlacements)
        out[blockId] = next
        return out
    }

    /**
     * 手动调大媒体（面积等）时，右侧同排媒体按几何自动右移/等比缩小，避免两个媒体重叠；
     * 移动位置或缩小媒体不触发，保持“改谁只改谁、缩小不拉大别人”的规则。
     */
    private fun squeezeRightNeighborsAfterGrow(
        blockId: BlockId,
        old: MediaPlacement,
        next: MediaPlacement,
        placements: LinkedHashMap<BlockId, MediaPlacement>
    ): Map<BlockId, MediaPlacement> {
        val cfg = lastLayoutConfig ?: return placements
        // 是否“变大”只看占位框（改显示形状/显示框但占位不变不应挤右邻）。
        val grew = next.occupancyWidth > old.occupancyWidth + 0.01f ||
            next.occupancyHeight > old.occupancyHeight + 0.01f
        if (!grew) return placements
        val adjusted = MediaFit.squeezeRightNeighbors(
            changedId = blockId,
            placements = placements,
            contentWidth = cfg.contentWidth,
            gap = cfg.textMediaGapPx,
            minWidth = cfg.minTextWidth
        )
        if (adjusted.isEmpty()) return placements
        val out = LinkedHashMap(placements)
        for ((id, pl) in adjusted) {
            if (id != blockId) out[id] = pl
        }
        return out
    }

    /**
     * 删除媒体块及其空间位置；一次完整事务：
     * 删媒体 → 合并被它切开的前后文字块/流 → 无媒体页面恢复整行 home →
     * 映射/清理旧光标槽（blockId/offset/streamId/rowHint/virtualY）→ 失效旧布局；
     * 可撤销。
     */
    fun deleteMediaBlock(blockId: BlockId): Boolean {
        val block = article.blocks[blockId] as? com.sideroca.shinian.core.model.MediaBlock ?: return false
        val erasedPlacement = article.mediaPlacements[blockId]
        val anchorBlockId = erasedPlacement?.anchorBlockId
        val anchorOffset = erasedPlacement?.anchorOffset ?: -1
        val idx = article.logicalOrder.indexOf(blockId)
        val prevId = if (idx > 0) {
            article.logicalOrder[idx - 1].takeIf { article.blocks[it] is TextBlock }
        } else null
        val nextId = if (idx >= 0 && idx + 1 < article.logicalOrder.size) {
            article.logicalOrder[idx + 1].takeIf { article.blocks[it] is TextBlock }
        } else null
        val prevBlock = prevId?.let { article.blocks[it] as? TextBlock }
        val nextBlock = nextId?.let { article.blocks[it] as? TextBlock }
        // simpleFlow：删媒体暂不自动合并前后文字块（文字不丢，可能多一个段落间隔）
        val merge = !flowModeActive() && !simpleFlowNow() && prevBlock != null && nextBlock != null
        val keepOldLen = prevBlock?.text?.length ?: 0
        val mergedLen = if (merge) keepOldLen + (nextBlock?.text?.length ?: 0) else 0
        // 虚拟光标贴在媒体右侧/左侧槽时删媒体：删后要回到被删媒体原本的文字插入点，
        // 而不是留在被回收流上变成“模型行最左”的虚拟光标。
        val caretBefore = caret
        val virtualCaretAdjacent = caretBefore?.blockId == null && caretBefore != null && run {
            val p = currentPageOrNull()
            p != null && (
                MediaCaretDeletionRule.adjacentMedia(p, caretBefore, MediaDeleteDirection.BACKWARD) == blockId ||
                    MediaCaretDeletionRule.adjacentMedia(p, caretBefore, MediaDeleteDirection.FORWARD) == blockId
            )
        }

        pushUndo()
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks.remove(blockId)
        val newPlacements = LinkedHashMap(article.mediaPlacements)
        newPlacements.remove(blockId)
        val newOrder = article.logicalOrder.filter { it != blockId }
        val cleanedOwners = FlowBlockRegionMaintenance.sanitize(
            FlowBlockRegionMaintenance.afterBlocksRemoved(article.flowBlockRegions, setOf(blockId)),
            newBlocks, article.flowRegions.mapTo(HashSet()) { it.id }
        )
        var nextArticle = article.copy(
            blocks = newBlocks,
            mediaPlacements = newPlacements,
            logicalOrder = newOrder,
            flowBlockRegions = cleanedOwners
        )
        // 插入媒体时把原文字块切成 prefix + media + suffix；删媒体时把紧邻两侧文字块拼回原段落。
        if (merge) nextArticle = mergeTextBlockKeeping(nextArticle, prevId!!, nextId!!)
        nextArticle = normalizeAfterMediaRemoved(nextArticle)
        article = nextArticle
        stabilizeCaretAfterMediaChange(
            mergeKeepId = if (merge) prevId else null,
            mergeDropId = if (merge) nextId else null,
            keepOldLength = keepOldLen,
            mergedLength = mergedLen
        )
        caret = normalizeCaretForEdit(caret)
        selectionAnchor = normalizeCaretForEdit(selectionAnchor)
        if (virtualCaretAdjacent) {
            val anchoredBlock = anchorBlockId?.let { article.blocks[it] as? TextBlock }
            val targetId = when {
                anchorBlockId != null && anchoredBlock != null -> anchorBlockId
                prevBlock != null && prevId != null -> prevId
                nextBlock != null && nextId != null -> nextId
                else -> null
            }
            if (targetId != null) {
                val targetLen = (article.blocks[targetId] as? TextBlock)?.text?.length ?: 0
                val targetOffset = if (anchorBlockId == targetId && anchorOffset >= 0) {
                    anchorOffset.coerceIn(0, targetLen)
                } else if (targetId == prevId) keepOldLen else 0
                val targetStream = article.streams.firstOrNull { targetId in it.blockIds }
                    ?: article.streams.firstOrNull { it.pageIndex == pageIndex }
                caret = CaretPosition(
                    pageIndex = pageIndex,
                    streamId = targetStream?.id ?: caret?.streamId ?: StreamId("main"),
                    blockId = targetId,
                    offsetInBlock = targetOffset.coerceIn(0, targetLen),
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = -1
                )
                selectionAnchor = null
            }
        }
        invalidateLayoutCache()
        rebalanceStreamsForMedia(lastLayoutConfig)
        if (selectedMedia == blockId) selectedMedia = null
        return true
    }

    /** 把 [dropId] 文字块拼到 [keepId] 后面（保留 keepId），并从流里移除 dropId；样式/对象偏移一起平移。 */
    private fun mergeTextBlockKeeping(src: Article, keepId: BlockId, dropId: BlockId): Article {
        val keep = src.blocks[keepId] as? TextBlock ?: return src
        val drop = src.blocks[dropId] as? TextBlock ?: return src
        val merged = TextStyleOps.concatWithShift(keep, drop)
        val newBlocks = LinkedHashMap(src.blocks)
        newBlocks[keepId] = merged
        newBlocks.remove(dropId)
        val newOrder = src.logicalOrder.filter { it != dropId }
        val newStreams = ArrayList<TextStream>()
        for (st in src.streams) {
            val ids = st.blockIds.filter { it != dropId }
            if (ids.isEmpty() && st.blockIds.isNotEmpty()) continue
            newStreams.add(if (ids.size != st.blockIds.size) st.copy(blockIds = ids) else st)
        }
        val newPlacements = LinkedHashMap(src.mediaPlacements)
        for ((mid, pl) in src.mediaPlacements) {
            if (pl.anchorBlockId == dropId && pl.anchorOffset >= 0) {
                newPlacements[mid] = pl.copy(
                    anchorBlockId = keepId,
                    anchorOffset = (keep.text.length + pl.anchorOffset).coerceIn(0, merged.text.length)
                )
            } else if (pl.anchorBlockId == keepId && pl.anchorOffset > merged.text.length) {
                newPlacements[mid] = pl.copy(anchorOffset = merged.text.length)
            }
        }
        val newBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(
            com.sideroca.shinian.core.flow.FlowBreakMaintenance.remapOnMerge(
                src.flowBreaks, keepId, dropId, keep.text.length, merged.text.length
            ), newBlocks
        )
        val newOwners = FlowBlockRegionMaintenance.sanitize(
            FlowBlockRegionMaintenance.remapOnMerge(src.flowBlockRegions, keepId, dropId),
            newBlocks, src.flowRegions.mapTo(HashSet()) { it.id }
        )
        return src.copy(
            blocks = newBlocks, logicalOrder = newOrder, streams = newStreams,
            mediaPlacements = newPlacements, flowBreaks = newBreaks,
            flowBlockRegions = newOwners
        )
    }

    /** 删媒体事务后重映射光标/选区：被合并块偏移映射到保留块，其他块清掉旧行槽；流消失则改指所在流。 */
    private fun stabilizeCaretAfterMediaChange(
        mergeKeepId: BlockId?,
        mergeDropId: BlockId?,
        keepOldLength: Int,
        mergedLength: Int
    ) {
        fun remap(pos: CaretPosition?): CaretPosition? {
            if (pos == null) return null
            var p = pos
            val bid = p.blockId
            if (bid != null) {
                if (mergeKeepId != null && mergeDropId != null && bid == mergeDropId) {
                    val st = article.streams.firstOrNull { mergeKeepId in it.blockIds }
                    p = p.copy(
                        blockId = mergeKeepId,
                        offsetInBlock = (keepOldLength + p.offsetInBlock.coerceAtLeast(0))
                            .coerceIn(0, mergedLength),
                        streamId = st?.id ?: p.streamId,
                        rowHint = -1,
                        virtualY = null,
                        virtualRowIndex = -1
                    )
                } else if (mergeKeepId != null && bid == mergeKeepId) {
                    val st = article.streams.firstOrNull { mergeKeepId in it.blockIds }
                    p = p.copy(
                        offsetInBlock = p.offsetInBlock.coerceIn(0, mergedLength),
                        streamId = st?.id ?: p.streamId,
                        rowHint = -1,
                        virtualY = null,
                        virtualRowIndex = -1
                    )
                }
                val block = article.blocks[p.blockId] as? TextBlock
                if (block != null) {
                    val st = article.streams.firstOrNull { p.blockId in it.blockIds }
                    p = p.copy(
                        offsetInBlock = p.offsetInBlock.coerceIn(0, block.text.length),
                        streamId = st?.id ?: p.streamId,
                        rowHint = -1,
                        virtualY = null,
                        virtualRowIndex = -1
                    )
                }
            } else {
                val target = article.streams.firstOrNull { it.id == p.streamId }
                    ?: article.streams.firstOrNull { it.pageIndex == p.pageIndex }
                if (target != null && target.id != p.streamId) p = p.copy(streamId = target.id)
                p = p.copy(rowHint = -1)
            }
            return p
        }
        caret = remap(caret)
        selectionAnchor = remap(selectionAnchor)
    }

    fun insertNewline(page: PageLayoutResult? = null): Boolean = insertText("\n", page)

    /** 给输入法检查光标前后文用（只读，不暴露可变文本）。 */
    fun textBeforeCursor(maxChars: Int): String {
        val pos = caret ?: return ""
        val bid = pos.blockId ?: return ""
        val b = article.blocks[bid] as? TextBlock ?: return ""
        val at = pos.offsetInBlock.coerceIn(0, b.text.length)
        val from = (at - maxChars.coerceAtLeast(0)).coerceAtLeast(0)
        return b.text.substring(from, at)
    }

    fun textAfterCursor(maxChars: Int): String {
        val pos = caret ?: return ""
        val bid = pos.blockId ?: return ""
        val b = article.blocks[bid] as? TextBlock ?: return ""
        val at = pos.offsetInBlock.coerceIn(0, b.text.length)
        val to = (at + maxChars.coerceAtLeast(0)).coerceAtMost(b.text.length)
        return b.text.substring(at, to)
    }

    private fun replaceBlock(newBlock: TextBlock) {
        val newBlocks = LinkedHashMap(article.blocks)
        newBlocks[newBlock.id] = newBlock
        article = article.copy(blocks = newBlocks)
        invalidateLayoutCache()
    }

    /**
     * 媒体几何变化后重新锚定/合并文字流：
     * - 按当前媒体重新切区域；
     * - 每条流重新选自己所在区域并把锚点贴到区域左上附近；
     * - 多条流落到同一区域时按逻辑顺序合并成一条（避免重叠）；
     * - 光标所在流被合并时自动改指新的主流。
     * 不复制任何文字内容。
     */
    /**
     * 媒体移动/改尺寸后不再改写流锚点，也不强行把落到同一区域的流合并掉：
     * 每条文字流保留自己的原始锚点和块序列；暂时落到同一区域时由 ArticleLayout 按顺序栈式排版，
     * 媒体再移到不遮挡原区域的位置时，文字会自动按原锚点回到原处（“文字有惯性/恢复原位”）。
     */
    private fun rebalanceStreamsForMedia(config: StreamLayoutConfig?) {
        // 保留接口给现有媒体事务调用；不再修改 article.streams / caret.streamId。
    }

    /**
     * 某页已经没有媒体时，把该页的多条文字流合并回一条（按逻辑顺序），并清掉旧 home
     * （旧 home 可能是被媒体挤成的窄列，媒体删掉后必须重新按整行区域算，文字才会回到原位）。
     */
    private fun normalizeStreamsWithoutMedia(src: Article): Article {
        val pagesWithMedia = src.mediaPlacements.values.map { it.pageIndex }.toSet()
        val byPage = src.streams.groupBy { it.pageIndex }
        val resetPages = byPage.filter { (page, list) ->
            page !in pagesWithMedia && (list.size > 1 || list.any { it.home != null })
        }.keys
        if (resetPages.isEmpty()) return src
        val emittedPages = HashSet<Int>()
        val out = ArrayList<TextStream>()
        for (st in src.streams) {
            if (st.pageIndex in pagesWithMedia || st.pageIndex !in resetPages) {
                out.add(st)
                continue
            }
            if (!emittedPages.add(st.pageIndex)) continue
            val list = byPage[st.pageIndex].orEmpty()
            val blockSet = list.flatMap { it.blockIds }.toSet()
            val ordered = src.logicalOrder.filter { it in blockSet }
            val extra = list.flatMap { it.blockIds }.filter { it !in ordered }
            out.add(list.first().copy(blockIds = (ordered + extra).distinct(), home = null))
        }
        return src.copy(streams = out)
    }

    private fun normalizeAfterMediaRemoved(src: Article): Article {
        // 删块/删选区后可能留下 blockIds 为空的文字流；空流没有内容，却会一直占着原区域和 home，
        // 直接回收（至少保留一条流，避免出现零流文章）。
        val nonEmpty = src.streams.filter { it.blockIds.isNotEmpty() }
        val cleaned = if (nonEmpty.isEmpty()) src else src.copy(streams = nonEmpty)
        // simpleFlow：删媒体暂不合并文字流/清 home（第三档降级）；只回收空流。
        if (simpleFlowNow()) return cleaned
        return normalizeStreamsWithoutMedia(cleaned)
    }

    /** caretOnly 窄槽输入回退：媒体插入 anchor > 同页最近有字行的行尾（都不允许建永久窄列）。 */
    private fun narrowSlotFallbackCaret(page: PageLayoutResult, pos: CaretPosition): CaretPosition? {
        val region = page.stream(pos.streamId)?.region ?: return null
        val y = (pos.virtualY ?: region.y0).coerceAtLeast(0f)
        val lineH = page.baseLineHeight.coerceAtLeast(1f)
        val mediaPlacement = page.media.map { it to MediaGeometry.occupancyBox(it.placement) }
            .filter { (_, b) ->
                b.right <= region.x0 + 1.5f &&
                    b.bottom > y - 0.5f && b.top <= y + lineH + 0.5f
            }
            .minByOrNull { kotlin.math.abs(it.second.right - region.x0) }
            ?.first
            ?.placement
        val mediaAnchor = mediaPlacement?.anchorBlockId
        if (mediaAnchor != null) {
            val tb = article.blocks[mediaAnchor] as? TextBlock
            if (tb != null) {
                val st = article.streams.firstOrNull { mediaAnchor in it.blockIds }
                val off = (mediaPlacement.anchorOffset.takeIf { it >= 0 } ?: 0)
                    .coerceIn(0, tb.text.length)
                return CaretPosition(
                    pageIndex = pageIndex,
                    streamId = st?.id ?: pos.streamId,
                    blockId = mediaAnchor,
                    offsetInBlock = off,
                    affinity = CaretAffinity.DOWNSTREAM,
                    rowHint = -1
                )
            }
        }
        val above = page.streams.asSequence().flatMap { it.lines.asSequence() }
            .filter { it.y <= y + 0.5f && (it.glyphs.isNotEmpty() || it.isGhost) }
            .maxByOrNull { it.bottom } ?: return null
        val len = (article.blocks[above.blockId] as? TextBlock)?.text?.length ?: above.endOffset
        val st = article.streams.firstOrNull { above.blockId in it.blockIds }
        return CaretPosition(
            pageIndex = pageIndex,
            streamId = st?.id ?: above.streamId,
            blockId = above.blockId,
            offsetInBlock = above.endOffset.coerceIn(0, len),
            affinity = CaretAffinity.DOWNSTREAM,
            rowHint = above.rowIndex
        )
    }

    private fun rowHintForEdit(pos: CaretPosition, page: PageLayoutResult? = null): Int {
        if (pos.rowHint >= 0) return pos.rowHint
        val p = page ?: currentPageOrNull() ?: return -1
        return p.resolveCaret(pos)?.rowIndex ?: -1
    }

    private fun transformOffsetForEdit(offset: Int, start: Int, end: Int, insertedLen: Int): Int {
        if (offset < 0) return offset
        return when {
            offset < start -> offset
            offset >= end -> offset + insertedLen - (end - start)
            else -> start + (offset - start).coerceAtMost(insertedLen)
        }
    }

    /** 文本块内插入/删除/替换后，同步所有指向该块的媒体 anchorOffset（撤销快照仍保存旧值）。 */
    private fun adjustMediaAnchorsForBlockEdit(blockId: BlockId, start: Int, end: Int, insertedLen: Int, keepFlowBreakAtStart: Boolean = false) {
        if (article.flowBreaks.isNotEmpty()) {
            val shifted = com.sideroca.shinian.core.flow.FlowBreakMaintenance.afterEdit(article.flowBreaks, blockId, start, end, insertedLen, breakAtStartStays = keepFlowBreakAtStart)
            article = article.copy(flowBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(shifted, article.blocks))
        }
        if (article.mediaPlacements.isEmpty()) return
        val nl = (article.blocks[blockId] as? TextBlock)?.text?.length
        var changed = false
        val map = LinkedHashMap(article.mediaPlacements)
        for ((id, pl) in article.mediaPlacements) {
            if (pl.anchorBlockId != blockId || pl.anchorOffset < 0) continue
            var no = transformOffsetForEdit(pl.anchorOffset, start, end, insertedLen)
            if (nl != null) no = no.coerceIn(0, nl)
            if (no != pl.anchorOffset) {
                map[id] = pl.copy(anchorOffset = no)
                changed = true
            }
        }
        if (changed) article = article.copy(mediaPlacements = map)
    }

    private fun adjustMediaAnchorsForInsertions(blockId: BlockId, positions: List<Int>, insertLen: Int, newLen: Int) {
        if (positions.isEmpty() || article.mediaPlacements.isEmpty()) return
        val sorted = positions.sorted()
        var changed = false
        val map = LinkedHashMap(article.mediaPlacements)
        for ((id, pl) in article.mediaPlacements) {
            if (pl.anchorBlockId != blockId || pl.anchorOffset < 0) continue
            var shift = 0
            for (st in sorted) {
                if (pl.anchorOffset >= st) shift += insertLen else break
            }
            val no = (pl.anchorOffset + shift).coerceIn(0, newLen)
            if (no != pl.anchorOffset) {
                map[id] = pl.copy(anchorOffset = no)
                changed = true
            }
        }
        if (changed) article = article.copy(mediaPlacements = map)
    }

    private fun adjustMediaAnchorsForDeletedRanges(blockId: BlockId, ranges: List<IntRange>, newLen: Int) {
        if (ranges.isNotEmpty() && article.flowBreaks.isNotEmpty()) {
            val shifted = com.sideroca.shinian.core.flow.FlowBreakMaintenance.afterDeletedRanges(article.flowBreaks, blockId, ranges, newLen)
            article = article.copy(flowBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(shifted, article.blocks))
        }
        if (ranges.isEmpty() || article.mediaPlacements.isEmpty()) return
        val sorted = ranges.sortedBy { it.first }
        var changed = false
        val map = LinkedHashMap(article.mediaPlacements)
        for ((id, pl) in article.mediaPlacements) {
            if (pl.anchorBlockId != blockId || pl.anchorOffset < 0) continue
            val old = pl.anchorOffset
            var shift = 0
            var insideAt = -1
            for (r in sorted) {
                val st = r.first
                val en = r.last + 1
                if (old <= st) break
                if (old >= en) { shift += (en - st); continue }
                insideAt = st - shift
                break
            }
            val no = (if (insideAt >= 0) insideAt else old - shift).coerceIn(0, newLen)
            if (no != old) {
                map[id] = pl.copy(anchorOffset = no)
                changed = true
            }
        }
        if (changed) article = article.copy(mediaPlacements = map)
    }

    private fun remapMediaAnchorsOnMerge(keepId: BlockId, dropId: BlockId, keepOldLen: Int, dropLen: Int, mergedLen: Int) {
        if (article.flowBreaks.isNotEmpty()) {
            val mapped = com.sideroca.shinian.core.flow.FlowBreakMaintenance.remapOnMerge(article.flowBreaks, keepId, dropId, keepOldLen, mergedLen)
            article = article.copy(flowBreaks = com.sideroca.shinian.core.flow.FlowBreakMaintenance.sanitize(mapped, article.blocks))
        }
        if (article.mediaPlacements.isEmpty()) return
        var changed = false
        val map = LinkedHashMap(article.mediaPlacements)
        for ((id, pl) in article.mediaPlacements) {
            if (pl.anchorBlockId == dropId && pl.anchorOffset >= 0) {
                map[id] = pl.copy(
                    anchorBlockId = keepId,
                    anchorOffset = (keepOldLen + pl.anchorOffset).coerceIn(0, mergedLen)
                )
                changed = true
            } else if (pl.anchorBlockId == keepId && pl.anchorOffset > mergedLen) {
                map[id] = pl.copy(anchorOffset = mergedLen)
                changed = true
            }
        }
        if (changed) article = article.copy(mediaPlacements = map)
    }

    private fun nextBlockId(prefix: String): BlockId {
        while (true) {
            val candidate = BlockId("${prefix}_${idCounter++}")
            if (!article.blocks.containsKey(candidate)) return candidate
        }
    }

    private fun insertInLogicalOrder(newId: BlockId, streamBlocksBefore: Set<BlockId>): List<BlockId> {
        val order = article.logicalOrder.toMutableList()
        var insertAt = order.size
        for (i in order.indices.reversed()) {
            if (order[i] in streamBlocksBefore) {
                insertAt = i + 1
                break
            }
        }
        order.add(insertAt, newId)
        return order
    }

    private fun moveBackCodePoints(s: String, from: Int, count: Int): Int {
        var p = from
        repeat(count) {
            if (p <= 0) return p
            p = s.offsetByCodePoints(p, -1)
        }
        return p
    }

    private fun moveForwardCodePoints(s: String, from: Int, count: Int): Int {
        var p = from
        repeat(count) {
            if (p >= s.length) return p
            p = s.offsetByCodePoints(p, 1)
        }
        return p
    }

    private fun shiftSpansInsert(spans: List<TextSpan>, at: Int, len: Int): List<TextSpan> =
        spans.mapNotNull { sp ->
            val ns = when {
                sp.end <= at -> sp
                sp.start >= at -> sp.copy(start = sp.start + len, end = sp.end + len)
                else -> sp.copy(end = sp.end + len)
            }
            if (ns.end > ns.start) ns else null
        }

    private fun shiftSpansDelete(spans: List<TextSpan>, start: Int, end: Int): List<TextSpan> {
        val len = end - start
        return spans.mapNotNull { sp ->
            if (sp.end <= start) sp
            else if (sp.start >= end) sp.copy(start = sp.start - len, end = sp.end - len)
            else {
                val ns = if (sp.start >= end) sp.start - len else minOf(sp.start, start)
                val ne = if (sp.end >= end) sp.end - len else if (sp.end <= start) sp.end else start
                sp.copy(start = ns.coerceAtLeast(0), end = ne.coerceAtLeast(0))
            }.takeIf { it.end > it.start }
        }
    }

    private fun shiftObjectsInsert(objects: List<InlineObject>, at: Int, len: Int): List<InlineObject> =
        objects.map { o ->
            when {
                o.end <= at -> o
                o.start >= at -> o.copy(start = o.start + len, end = o.end + len)
                else -> o.copy(end = o.end + len)
            }
        }

    private fun shiftObjectsDelete(objects: List<InlineObject>, start: Int, end: Int): List<InlineObject> {
        val len = end - start
        return objects.mapNotNull { o ->
            if (o.end <= start) o
            else if (o.start >= end) o.copy(start = o.start - len, end = o.end - len)
            else {
                val ns = if (o.start >= end) o.start - len else minOf(o.start, start)
                val ne = if (o.end >= end) o.end - len else if (o.end <= start) o.end else start
                if (ne > ns) o.copy(start = ns, end = ne) else null
            }
        }
    }
}
