package com.sideroca.shinian

import android.content.Context
import android.text.StaticLayout
import android.text.Spanned
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * 无限画布 · Flow 块数据模型 + 坐标持久化 + LOD 策略。
 *
 * 设计边界（MVP）：
 *  · 画布坐标是**独立**的一份数据（prefs: `infinite_canvas` / key: `placements_json`），
 *    绝不读写 note.hx/hy/isHome/fx/fy/hasFXY —— 不会破坏首页 / 文件夹画布的位置。
 *  · 世界坐标单位 = scale=1 时的屏幕像素（世界 px）。这样块内直接复用现有
 *    RichText / RichImageSpan / FlowLayout 的像素尺寸，和编辑器里的观感一致。
 *  · 2D 平面先做，但 [BlockPlacement] 预留 rotation / chart / surface 字段。
 */

/** 块在无限画布上的位置与预留元数据。 */
data class BlockPlacement(
    var x: Float = 0f,
    var y: Float = 0f,
    /** 预留：块自身旋转（度）。2D MVP 不启用；视口旋转见 [ViewportState.rotationDeg]。 */
    var rotation: Float = 0f,
    /** 预留：图表/自定义绘制类型（空 = 普通 Flow 文本块）。 */
    var chart: String = "",
    /** 预留：未来曲面映射（对应 Geo.Surface.name，默认 FLAT）。 */
    var surface: String = Geo.Surface.FLAT.name
)

/** 首行定宽接口：现在用固定 260dp；以后可以按首行文字宽度定宽而不改调用方。 */
fun interface BlockWidthPolicy {
    fun widthPx(firstLine: CharSequence?, density: Float): Float
}

/** 默认策略：固定宽度（260dp）。firstLine 预留但不参与计算。 */
class FixedBlockWidthPolicy(private val widthDp: Float = CanvasBlockMetrics.DEFAULT_WIDTH_DP) : BlockWidthPolicy {
    override fun widthPx(firstLine: CharSequence?, density: Float): Float = widthDp * density
}

/** 画布块几何常量（单位 dp；使用时 × density）。 */
object CanvasBlockMetrics {
    const val DEFAULT_WIDTH_DP = 260f
    /** 块间默认间距：横向 48dp、纵向 36dp */
    const val GAP_X_DP = 48f
    const val GAP_Y_DP = 36f
    /** 气泡内边距：左右 16dp、上下 12dp */
    const val PAD_H_DP = 16f
    const val PAD_V_DP = 12f
    const val CORNER_DP = 14f
    const val TITLE_GAP_DP = 8f
    const val TITLE_SIZE_DP = 15f
    const val BODY_SIZE_DP = 14f
    const val PAGE_GAP_DP = 8f
    const val FIT_PADDING_DP = 24f
    /** 远处（far LOD）标题最小绘制字号（世界单位），避免缩放后完全消失 */
    const val FAR_TITLE_MIN_WORLD = 1f
}

/**
 * 一篇未删除笔记对应的一个 Flow 块。
 * 排版结果在 View 层填充（[layout] / [titleLayout] 等）。
 */
class FlowBlockModel(
    val noteId: Long,
    var title: String = "",
    var contentJson: String = "",
    var placement: BlockPlacement = BlockPlacement(),
    var updatedAt: Long = 0L
) {
    /** 块宽 / 块高（世界 px），由 View 测量后写入 */
    var widthPx: Float = 0f
    var heightPx: Float = 0f
    var titleHeightPx: Float = 0f
    var contentHeightPx: Float = 0f
    /** 标题排版（StaticLayout，1 行省略） */
    var titleLayout: StaticLayout? = null
    /** 正文解析结果（RichText.fromJsonOrNull） */
    var spans: Spanned? = null
    /** 正文 FlowLayout 结果（可能多页；在块内纵向堆叠） */
    var layout: FlowLayout.Result? = null
    /** 内容指纹：变化时使 mid 位图缓存失效 */
    var contentVersion: String = ""

    fun toRect(): BlockRect = BlockRect.of(noteId, placement.x, placement.y, widthPx, heightPx, placement.rotation)

    fun contains(worldX: Float, worldY: Float): Boolean = toRect().contains(worldX, worldY)
}

/** 自动排布用的块尺寸。 */
data class BlockSize(val id: Long, val widthPx: Float, val heightPx: Float)

/**
 * 没有持久化坐标的块 → 默认网格位置。
 * 横向间距 48dp、纵向间距 36dp；每行列数 = ceil(sqrt(n))。
 */
object BlockAutoLayout {
    fun grid(sizes: List<BlockSize>, density: Float, originX: Float = 0f, originY: Float = 0f): Map<Long, BlockPlacement> {
        val out = LinkedHashMap<Long, BlockPlacement>()
        if (sizes.isEmpty()) return out
        val cols = ceil(sqrt(sizes.size.toDouble())).toInt().coerceAtLeast(1)
        val gapX = CanvasBlockMetrics.GAP_X_DP * density
        val gapY = CanvasBlockMetrics.GAP_Y_DP * density
        var y = originY
        var i = 0
        while (i < sizes.size) {
            val end = minOf(i + cols, sizes.size)
            val row = sizes.subList(i, end)
            val rowH = row.maxOf { it.heightPx }
            var x = originX
            for (s in row) {
                out[s.id] = BlockPlacement(x = x, y = y)
                x += s.widthPx + gapX
            }
            y += rowH + gapY
            i = end
        }
        return out
    }
}

/**
 * 独立 prefs/json 的坐标编解码。
 * JSON: {"version":1,"density":2.75,"blocks":{"12":{"x":..,"y":..,"rotation":..,"chart":"","surface":"FLAT"}}}
 * 密度变化时按 cur/saved 比例换算，保证跨密度仍是同一"dp 布局"。
 */
object BlockPlacementCodec {
    private const val VERSION = 1

    fun encode(placements: Map<Long, BlockPlacement>, density: Float): String {
        val root = JSONObject()
        root.put("version", VERSION)
        root.put("density", density.toDouble())
        val blocks = JSONObject()
        for ((id, p) in placements) {
            val o = JSONObject()
            o.put("x", p.x.toDouble())
            o.put("y", p.y.toDouble())
            o.put("rotation", p.rotation.toDouble())
            o.put("chart", p.chart)
            o.put("surface", p.surface)
            blocks.put(id.toString(), o)
        }
        root.put("blocks", blocks)
        return root.toString()
    }

    fun decode(json: String?, currentDensity: Float): MutableMap<Long, BlockPlacement> {
        val out = LinkedHashMap<Long, BlockPlacement>()
        if (json.isNullOrBlank()) return out
        try {
            val root = JSONObject(json)
            val savedDensity = root.optDouble("density", currentDensity.toDouble()).toFloat()
            val factor = if (savedDensity > 0.0001f && currentDensity > 0.0001f) {
                currentDensity / savedDensity
            } else 1f
            val blocks = root.optJSONObject("blocks") ?: return out
            val keys = blocks.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val id = k.toLongOrNull() ?: continue
                val o = blocks.optJSONObject(k) ?: continue
                val x = o.optDouble("x", Double.NaN).toFloat()
                val y = o.optDouble("y", Double.NaN).toFloat()
                if (!x.isFinite() || !y.isFinite()) continue
                val rot = o.optDouble("rotation", 0.0).toFloat()
                out[id] = BlockPlacement(
                    x = x * factor,
                    y = y * factor,
                    rotation = if (rot.isFinite()) rot else 0f,
                    chart = o.optString("chart", ""),
                    surface = o.optString("surface", Geo.Surface.FLAT.name)
                )
            }
        } catch (t: Throwable) {
            Logs.e("BlockPlacementCodec", t, "解析画布坐标 JSON 失败，回退空表")
            out.clear()
        }
        return out
    }
}

/** 画布坐标持久化：独立 SharedPreferences，不碰 notes 表与 note.x/y/homepage。 */
object BlockPlacementStore {
    const val PREFS_NAME = "infinite_canvas"
    const val KEY_PLACEMENTS = "placements_json"

    fun load(context: Context, density: Float): MutableMap<Long, BlockPlacement> {
        return try {
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            BlockPlacementCodec.decode(sp.getString(KEY_PLACEMENTS, null), density)
        } catch (t: Throwable) {
            Logs.e("BlockPlacementStore", t, "读取画布坐标失败")
            LinkedHashMap()
        }
    }

    fun save(context: Context, placements: Map<Long, BlockPlacement>, density: Float): Boolean {
        return try {
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            sp.edit().putString(KEY_PLACEMENTS, BlockPlacementCodec.encode(placements, density)).commit()
        } catch (t: Throwable) {
            Logs.e("BlockPlacementStore", t, "保存画布坐标失败")
            false
        }
    }
}

enum class CanvasLod { FAR, MID, NEAR }

/**
 * LOD 分档（名义阈值）：near >= 0.55，mid 0.18~0.55，far < 0.18。
 * 切换时带迟滞，避免在阈值附近抖动：
 *  · NEAR 需 >= 0.58 才进入，< 0.52 才离开
 *  · FAR 需 < 0.16 才进入，>= 0.20 才离开
 */
object CanvasLodPolicy {
    const val NEAR_SCALE = 0.55f
    const val FAR_SCALE = 0.18f
    const val NEAR_HYST = 0.03f
    const val FAR_HYST = 0.02f
    const val NEAR_ENTER = NEAR_SCALE + NEAR_HYST   // 0.58
    const val NEAR_EXIT = NEAR_SCALE - NEAR_HYST    // 0.52
    const val FAR_ENTER = FAR_SCALE + FAR_HYST      // 0.20
    const val FAR_EXIT = FAR_SCALE - FAR_HYST       // 0.16

    /** 无历史状态时的名义分档：near >= 0.55；mid [0.18, 0.55)；far < 0.18 */
    fun nominal(scale: Float): CanvasLod = when {
        scale < FAR_SCALE -> CanvasLod.FAR
        scale < NEAR_SCALE -> CanvasLod.MID
        else -> CanvasLod.NEAR
    }

    fun levelFor(scale: Float, current: CanvasLod?): CanvasLod {
        if (!scale.isFinite()) return current ?: CanvasLod.MID
        if (current == null) return nominal(scale)
        return when (current) {
            CanvasLod.NEAR -> when {
                scale >= NEAR_EXIT -> CanvasLod.NEAR
                scale < FAR_EXIT -> CanvasLod.FAR
                else -> CanvasLod.MID
            }
            CanvasLod.MID -> when {
                scale >= NEAR_ENTER -> CanvasLod.NEAR
                scale < FAR_EXIT -> CanvasLod.FAR
                else -> CanvasLod.MID
            }
            CanvasLod.FAR -> when {
                scale >= NEAR_ENTER -> CanvasLod.NEAR
                scale >= FAR_ENTER -> CanvasLod.MID
                else -> CanvasLod.FAR
            }
        }
    }
}
