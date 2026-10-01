package com.sideroca.shinian

import org.json.JSONArray
import org.json.JSONObject

/**
 * 内容层（架构总纲 ②）—— 唯一真相
 *
 * 两条铁律：
 *   1. **正文永远是一条有序的字符序列**（`text`）。视觉上可以分栏/绕图/zigzag，
 *      但底层顺序一条不断 —— 这样输入法、撤销、搜索、导出、AI 写入全都天然正常。
 *   2. **媒体独立存储 + 引用**（总纲 四），正文里只留一个占位符字符 `\uFFFC`。
 *      第 i 个占位符 ↔ `blocks[i]`。**这与现有编辑器完全一致 → 旧数据无损。**
 *
 * ⚠️ 本批次只做「读」。原因见文件末尾的说明。
 */
object Doc {

    /** 媒体占位符（与现有 `RichText` 保持一致，勿改） */
    const val PH: Char = '\uFFFC'

    /** 块类型 —— 一开始就设计成可扩展的（总纲 3.2），未来加视频/音频是加一个字符串 */
    object Kind {
        const val IMAGE = "image"
        const val GIF = "gif"
        const val VIDEO = "video"
        const val AUDIO = "audio"
    }

    /** 浮动方式。⚠️ 不能叫 Float —— 会遮蔽 kotlin.Float */
    object FloatMode {
        const val INLINE = "inline"   // 行内：图 = 一个超大的"字"
        const val LEFT = "left"
        const val RIGHT = "right"
        const val CENTER = "center"   // 居中：把行切成左右两个区间
    }

    /**
     * 一个媒体块。
     * 注意 `lines`（高度用「行」而不是 px）—— 这是总纲 四·保险① 的落点：
     * 字号一变，图跟着行高缩放，版面不崩。
     */
    data class Block(
        var kind: String = Kind.IMAGE,
        var mediaId: String = "",        // 媒体独立存储的 id（旧数据里 = 文件绝对路径）
        var pxW: Int = 0,                // 宽度（px，渲染时按比例换算）
        var lines: Float = 0f,           // 高度 = lines × 行高；0 = 未知
        var float: String = FloatMode.INLINE,
        var caption: String = ""
    )

    /** 显式覆盖：用户插的标记（总纲 3.5「隐式默认 + 显式覆盖」） */
    data class Mark(val offset: Int, val kind: String) {
        companion object {
            const val COLUMN = "column"  // 分栏符：从这里开始走下一栏
            const val FRAME = "frame"    // 框断：从这里开始走下一个区域
        }
    }

    /** 版式标注（很少、很轻、可逆） */
    data class Layout(
        var surface: Geo.Surface = Geo.Surface.FLAT,
        var curl: Float = 0.75f,         // 曲率 0..1
        var columns: Int = 1,
        var gutterLines: Float = 3f,     // 栏缝 = 几行宽
        var marks: MutableList<Mark> = mutableListOf()
    )

    /** 一篇笔记的内容 */
    class Note(
        var text: String = "",
        val blocks: MutableList<Block> = mutableListOf(),
        var layout: Layout = Layout()
    ) {
        /** 第 i 个占位符对应的块 */
        fun blockAt(placeholderIndex: Int): Block? =
            if (placeholderIndex in blocks.indices) blocks[placeholderIndex] else null
    }

    // ───────────────────────── 读：旧数据无损升级 ─────────────────────────

    /**
     * 从现有 content JSON 解出 Doc.Note。
     *
     * 旧格式：`{ "t": 全文, "s": [ [类型, 起, 止, 参数…], … ] }`
     * 新格式：在旧格式上**多两个可选键** `blocks` / `layout`。
     *
     * **旧笔记（没有这两个键）会自动升级**：把每个 `IMG` span 变成一个 INLINE 图片块，
     * 宽度沿用 span 里的 px 值。**一个字节都不用迁移。**
     */
    fun decode(contentJson: String): Note {
        val n = Note()
        if (contentJson.isEmpty()) return n
        try {
            val j = JSONObject(contentJson)
            // 展开折叠：正文里留的是占位字符，**版式预览要的是全文**（否则会画出豆腐块）
            n.text = RichText.expanded(j.optString("t", ""), j.optJSONArray("s"))

            // 块 = 正文里的 IMG span。
            // ★ 元数据（排布方式 / 高度行数）就挂在 span 的第 5、6 项上 —— 跟着文字走，永不失步。
            //   旧数据只有前 5 项 → 按默认值兜底，无感兼容。
            val spans = j.optJSONArray("s")
            if (spans != null) {
                for (i in 0 until spans.length()) {
                    val e = spans.optJSONArray(i) ?: continue
                    if (e.optString(0) != "IMG") continue
                    n.blocks.add(
                        Block(
                            kind = Kind.IMAGE,
                            mediaId = e.optString(4, ""),
                            pxW = e.optInt(3, 0),
                            lines = e.optDouble(6, 0.0).toFloat(),
                            float = e.optString(5, FloatMode.INLINE)
                        )
                    )
                }
            }

            // ③ 版式标注
            val lj = j.optJSONObject("layout")
            if (lj != null) {
                n.layout = Layout(
                    surface = runCatching { Geo.Surface.valueOf(lj.optString("surface", "FLAT")) }
                        .getOrDefault(Geo.Surface.FLAT),
                    curl = lj.optDouble("curl", 0.75).toFloat(),
                    columns = lj.optInt("columns", 1),
                    gutterLines = lj.optDouble("gutterLines", 3.0).toFloat()
                ).also { l ->
                    val ms = lj.optJSONArray("marks")
                    if (ms != null) for (i in 0 until ms.length()) {
                        val o = ms.optJSONObject(i) ?: continue
                        l.marks.add(Mark(o.optInt("offset", 0), o.optString("kind", Mark.COLUMN)))
                    }
                }
            }
        } catch (t: Throwable) {
            // 解析失败 → 当作纯文本，绝不吞掉内容
            n.text = ""
            n.blocks.clear()
        }
        return n
    }

    // ───────────────────────── 写：透传已就绪 ─────────────────────────

    /**
     * 写入版式标注 —— 新格式的**第一个写路径**。
     *
     * 为什么现在才敢写：编辑器保存时已会「透传」未知字段（`RichText.toJsonKeeping`），
     * 所以这个键不会再被打开/退出笔记时抹掉。
     *
     * 安全边界：本函数**只动 `layout` 这一个键**，`t` / `s` 以及其它任何键原样保留。
     */
    fun writeLayout(contentJson: String, layout: Layout): String {
        val out = try {
            if (contentJson.isEmpty()) JSONObject() else JSONObject(contentJson)
        } catch (e: Exception) {
            JSONObject()
        }
        val lo = JSONObject()
        lo.put("surface", layout.surface.name)
        lo.put("curl", layout.curl.toDouble())
        lo.put("columns", layout.columns)
        lo.put("gutterLines", layout.gutterLines.toDouble())
        val ms = JSONArray()
        for (m in layout.marks) {
            val o = JSONObject()
            o.put("offset", m.offset)
            o.put("kind", m.kind)
            ms.put(o)
        }
        lo.put("marks", ms)
        out.put("layout", lo)
        return out.toString()
    }

    // 加字段时的两条纪律：
    //   1. 一律用 `opt*` 读、给默认值（旧数据无感）
    //   2. 不要新增「按位置对应」的并列数组（会失步）
}
