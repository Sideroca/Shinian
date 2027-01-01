package com.sideroca.shinian.core.flow

import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.ContentBlock
import com.sideroca.shinian.core.model.TextBlock

/**
 * Article.flowBlockRegions（文字块 → FlowRegion 归属表）与块增删合并/拆分同步维护。
 * 纯 JVM、风格对齐 [FlowBreakMaintenance]；归属只描述“该文字块归哪个 story”，不参与几何。
 */
object FlowBlockRegionMaintenance {

    /** 合并两块（drop 内容拼到 keep 后，drop 消失）：keep 已有归属优先；否则继承 drop 的归属。 */
    fun onMerge(owners: Map<BlockId, String>, keepId: BlockId, dropId: BlockId): Map<BlockId, String> {
        if (keepId == dropId) return owners
        val keepOwner = owners[keepId]
        val dropOwner = owners[dropId]
        val out = LinkedHashMap(owners)
        out.remove(dropId)
        if (keepOwner == null && dropOwner != null) out[keepId] = dropOwner
        return out
    }

    /** 对齐 FlowBreakMaintenance.remapOnMerge 命名。 */
    fun remapOnMerge(owners: Map<BlockId, String>, keepId: BlockId, dropId: BlockId): Map<BlockId, String> =
        onMerge(owners, keepId, dropId)

    /**
     * 跨块选区删除：多个 drop 块并入 keep。keep 已有归属优先；否则按 dropIds 顺序继承第一个有归属的块。
     * 所有 dropIds 的归属 key 都移除。
     */
    fun onCrossBlockDeleteMerge(
        owners: Map<BlockId, String>,
        keepId: BlockId,
        dropIds: Collection<BlockId>
    ): Map<BlockId, String> {
        val out = LinkedHashMap(owners)
        var inherited: String? = out[keepId]
        for (id in dropIds) {
            if (id == keepId) continue
            val owner = out.remove(id)
            if (inherited == null && owner != null) inherited = owner
        }
        if (inherited != null) out[keepId] = inherited
        return out
    }

    /** 删除块集合：移除对应归属 key。 */
    fun afterBlocksRemoved(owners: Map<BlockId, String>, removedIds: Set<BlockId>): Map<BlockId, String> {
        if (owners.isEmpty() || removedIds.isEmpty()) return owners
        val out = LinkedHashMap<BlockId, String>()
        for ((bid, rid) in owners) if (bid !in removedIds) out[bid] = rid
        return out
    }

    /**
     * 同块拆分为原块（sourceId，保留前缀/原内容）+ 新块（newId）。
     * 原块归属始终保留；新块归属由调用方显式指定：
     * - 同页拆分传 inheritOwner=true 跟随原 region/story；
     * - 跨页拆分（如 splitOverflowToNextPage 新页）传 inheritOwner=false，避免把旧页 region 带过去。
     */
    fun onSplit(
        owners: Map<BlockId, String>,
        sourceId: BlockId,
        newId: BlockId,
        inheritOwner: Boolean
    ): Map<BlockId, String> {
        if (sourceId == newId) return owners
        val out = LinkedHashMap(owners)
        out.remove(newId)
        if (inheritOwner) owners[sourceId]?.let { out[newId] = it }
        return out
    }

    /** 复制块：默认新块不带归属（内容复制不是流动身份），显式 inheritOwner 才跟随原归属。 */
    fun onCopy(
        owners: Map<BlockId, String>,
        sourceId: BlockId,
        newIds: Collection<BlockId>,
        inheritOwner: Boolean = false
    ): Map<BlockId, String> {
        if (newIds.isEmpty()) return owners
        val out = LinkedHashMap(owners)
        for (id in newIds) {
            if (id == sourceId) continue
            out.remove(id)
            if (inheritOwner) owners[sourceId]?.let { out[id] = it }
        }
        return out
    }

    fun onCopy(
        owners: Map<BlockId, String>,
        sourceId: BlockId,
        newId: BlockId,
        inheritOwner: Boolean = false
    ): Map<BlockId, String> = onCopy(owners, sourceId, listOf(newId), inheritOwner)

    /** 加载/保存/删除后清洗：只保留同时存在于 blocks（且为文字块）与 regions 的 key，保持插入顺序。 */
    fun sanitize(
        owners: Map<BlockId, String>,
        blocks: Map<BlockId, ContentBlock>,
        regionIds: Set<String>
    ): Map<BlockId, String> {
        if (owners.isEmpty()) return owners
        val out = LinkedHashMap<BlockId, String>()
        for ((bid, rid) in owners) {
            if (blocks[bid] !is TextBlock) continue
            if (rid !in regionIds) continue
            out[bid] = rid
        }
        return out
    }

    fun sanitize(owners: Map<BlockId, String>, article: Article): Map<BlockId, String> =
        sanitize(owners, article.blocks, article.flowRegions.mapTo(HashSet()) { it.id })
}
