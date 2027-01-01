package com.sideroca.shinian.core.ui

/**
 * 纯 JVM 控件注册表构建：合并静态/发现控件、显式 override、批量涂装规则。
 * Android 宿主只负责提供 descriptors、已发现的控件与持久化 UiPack；规则本身在核心。
 */
object UiControlRegistryBuilder {
    fun mergeDescriptors(
        base: List<UiControlDescriptor>,
        discovered: List<UiControlDescriptor>
    ): List<UiControlDescriptor> {
        if (discovered.isEmpty()) return base
        val seen = base.mapTo(HashSet()) { it.controlId }
        val out = ArrayList<UiControlDescriptor>(base.size + discovered.size)
        out.addAll(base)
        for (d in discovered) {
            if (d.controlId.isNotBlank() && seen.add(d.controlId)) out.add(d)
        }
        return out
    }

    fun build(
        descriptors: List<UiControlDescriptor>,
        overrides: Map<String, UiControlOverride>,
        batch: List<UiBatchRule>,
        page: String
    ): UiControlRegistry {
        val desc = LinkedHashMap<String, UiControlDescriptor>()
        for (d in descriptors) if (d.controlId.isNotBlank()) desc[d.controlId] = d
        val out = LinkedHashMap<String, UiControlOverride>()
        // 显式 override 永远优先；未登记控件也保留（弹窗/动态发现的控件、旧 pack/AI 包在登记前不被丢弃）。
        for ((id, ov) in overrides) {
            if (id.isNotBlank()) out[id] = ov
        }
        // 批量涂装只填充没有显式 override 的控件
        for (d in desc.values) {
            if (out.containsKey(d.controlId)) continue
            val rule = batch.lastOrNull { it.matches(d.controlId, page) } ?: continue
            if (rule.image.isBlank() && rule.fillColor == null) continue
            out[d.controlId] = UiControlOverride(
                controlId = d.controlId,
                visual = UiVisualSpec(
                    normalImage = rule.image,
                    fit = rule.fit,
                    tintColor = rule.tintColor,
                    fillColor = rule.fillColor,
                    alpha = rule.alpha,
                    backgroundOnly = rule.backgroundOnly
                )
            )
        }
        return UiControlRegistry(desc, out)
    }
}
