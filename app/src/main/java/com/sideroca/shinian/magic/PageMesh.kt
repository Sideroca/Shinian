package com.sideroca.shinian.magic

import kotlin.math.max
import kotlin.math.pow

/** 三角形列表顶点缓冲：每顶点 8 float = 位置(3) + 明暗(1) + 纹理 uv(2) + 页坐标 px(2)。 */
class VertexSink(initialVerts: Int = 512) {
    var data: FloatArray = FloatArray(initialVerts * PageMesh.STRIDE)
        private set
    var floats: Int = 0
        private set

    val vertexCount: Int get() = floats / PageMesh.STRIDE

    fun reset() {
        floats = 0
    }

    fun add(x: Float, y: Float, z: Float, shade: Float, u: Float, v: Float, px: Float, py: Float) {
        if (floats + PageMesh.STRIDE > data.size) {
            data = data.copyOf(data.size * 2)
        }
        val d = data
        var i = floats
        d[i++] = x; d[i++] = y; d[i++] = z
        d[i++] = shade
        d[i++] = u; d[i++] = v
        d[i++] = px; d[i++] = py
        floats = i
    }
}

/** 一张纸的 4 个区域网格（按绘制顺序：平面前 → 圆筒前 → 圆筒背 → 翻折背）。 */
class SheetMesh {
    val regions = Array(4) { VertexSink(2048) }
    fun reset() {
        for (r in regions) r.reset()
    }
}

object PageMesh {
    const val STRIDE = 8
    const val OFF_POS = 0
    const val OFF_SHADE = 3
    const val OFF_UV = 4
    const val OFF_PAGE = 6

    private val LX: Float
    private val LY: Float
    private val LZ: Float
    private val HX: Float
    private val HY: Float
    private val HZ: Float

    init {
        val lx = -0.30f; val ly = -0.45f; val lz = 0.84f
        val ll = kotlin.math.sqrt(lx * lx + ly * ly + lz * lz)
        LX = lx / ll; LY = ly / ll; LZ = lz / ll
        val hx = LX; val hy = LY; val hz = LZ + 1f
        val hl = kotlin.math.sqrt(hx * hx + hy * hy + hz * hz)
        HX = hx / hl; HY = hy / hl; HZ = hz / hl
    }

    private val tmp = FloatArray(6)

    /**
     * 写入一个卷页后的顶点：位置/法线来自 PageCurl.map；明暗在 CPU 按顶点算好
     * （环境+漫反射+圆筒高光+折线接触阴影+纸边高光），片元只做纹理×明暗×纸纹。
     */
    fun vertex(
        curl: PageCurl, x: Float, y: Float, foldX: Float, lift: Float,
        u: Float, v: Float, sink: VertexSink
    ) {
        curl.map(x, y, foldX, tmp)
        val nx = tmp[3]
        val ny = tmp[4]
        val nz = tmp[5]
        val shade = shadeOnly(nx, ny, nz, x - foldX, curl.radius, lift)
        sink.add(tmp[0], tmp[1], tmp[2], shade, u, v, x, y)
    }

    /** 顶点明暗（不依赖具体 y）：环境+漫反射+圆筒高光+接触阴影+纸边高光。 */
    fun shadeOnly(nx: Float, ny: Float, nz: Float, d: Float, r: Float, lift: Float): Float {
        val theta = d / r
        val diff = max(0f, nx * LX + ny * LY + nz * LZ)
        var spec = 0f
        if (d > 0f && d < PageCurl.PI_F * r) {
            val hdot = max(0f, nx * HX + ny * HY + nz * HZ)
            spec = hdot.pow(36) * 0.30f
        }
        var shade = 0.64f + 0.36f * diff + spec
        if (d <= 0f) {
            // 折线左侧的平面：靠近卷起处的接触阴影
            val k = max(0f, 1f - (-d) / (2.6f * r))
            shade *= 1f - 0.26f * k * lift
        } else if (d < PageCurl.PI_F * r) {
            if (theta < PageCurl.HALF_PI) {
                // 纸边高光：θ→π/2 的窄带（纸侧立处显出一条亮边，暗示纸张厚度）
                val k = max(0f, (theta - (PageCurl.HALF_PI - 0.30f)) / 0.30f)
                shade += 0.22f * k.pow(1.6f)
            } else {
                // 圆筒背段：从分界到顶逐渐压暗
                shade *= 1f - 0.12f * ((theta - PageCurl.HALF_PI) / PageCurl.HALF_PI)
            }
        }
        return shade
    }
}

/** 网格生成器：整页 sheet + 矩形 live 层（裁剪到正面区）+ 平面四边形。全部 CPU 生成，每帧重建。 */
object PageMeshBuilder {
    private const val ARC_SEGS = 12
    private val ARC_THETAS: FloatArray = buildList {
        for (i in 0..ARC_SEGS) add(PageCurl.PI_F * i / ARC_SEGS)
        for (e in floatArrayOf(0.06f, 0.16f)) {
            add(PageCurl.HALF_PI - e); add(PageCurl.HALF_PI + e)
        }
    }.toFloatArray()

    /** 页面的 x 采样：均匀粗网格 + 圆筒区（θ 细分 + 纸边加密 + 折线/圆筒终点精确落线）。 */
    fun sampleX(width: Float, foldX: Float, radius: Float, cols: Int): FloatArray {
        val list = ArrayList<Float>(cols + ARC_SEGS + 16)
        for (i in 0..cols) list.add(width * i / cols)
        val arc0 = foldX
        val arc1 = foldX + PageCurl.PI_F * radius
        if (arc1 > 0f && arc0 < width) {
            for (th in ARC_THETAS) {
                val x = foldX + radius * th
                if (x > 0f && x < width) list.add(x)
            }
            if (arc0 > 0f && arc0 < width) list.add(arc0)
            if (arc1 > 0f && arc1 < width) list.add(arc1)
        }
        list.sort()
        val out = FloatArray(list.size)
        var n = 0
        for (x in list) {
            if (n == 0 || x - out[n - 1] > 0.35f) out[n++] = x
        }
        return out.copyOf(n)
    }

    /** 整页 sheet：按 x 带分区写入 4 个区域的三角形列表。 */
    fun buildSheet(
        curl: PageCurl, foldX: Float, progress: Float, out: SheetMesh,
        cols: Int = 16, rows: Int = 8
    ) {
        out.reset()
        val xs = sampleX(curl.width, foldX, curl.radius, cols)
        val lift = PageCurl.lift(progress)
        val invW = 1f / curl.width
        val invH = 1f / curl.height
        for (b in 0 until xs.size - 1) {
            val xa = xs[b]
            val xb = xs[b + 1]
            val reg = curl.regionAt((xa + xb) * 0.5f, foldX)
            val sink = out.regions[reg]
            for (iy in 0 until rows) {
                val ya = curl.height * iy / rows
                val yb = curl.height * (iy + 1) / rows
                tri(curl, xa, ya, xb, ya, xb, yb, foldX, lift, invW, invH, sink)
                tri(curl, xa, ya, xb, yb, xa, yb, foldX, lift, invW, invH, sink)
            }
        }
    }

    private fun tri(
        curl: PageCurl, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float,
        foldX: Float, lift: Float, invW: Float, invH: Float, sink: VertexSink
    ) {
        PageMesh.vertex(curl, x0, y0, foldX, lift, x0 * invW, y0 * invH, sink)
        PageMesh.vertex(curl, x1, y1, foldX, lift, x1 * invW, y1 * invH, sink)
        PageMesh.vertex(curl, x2, y2, foldX, lift, x2 * invW, y2 * invH, sink)
    }

    /**
     * 上层纸上的 live 媒体层网格（视频/GIF）：
     *   - 几何只覆盖 clip 矩形 ∩ 正面区（x ≤ foldX + πR），因为过了 πR 看到的是纸背；
     *   - UV 用"完整元素矩形"elL/elT/elR/elB 归一化 → 被滚出视口/被卷走一半时，
     *     剩下的可见切片仍然采样到视频的对应部分；
     *   - z 抬 0.5px 贴在静态 sheet 正面上，避免与平面区同深度闪烁。
     * 返回写入的顶点数（0 = 整层已翻到背面或完全卷走，跳过绘制）。
     */
    fun buildFrontLayer(
        curl: PageCurl, foldX: Float, progress: Float,
        cl: Float, ct: Float, cr: Float, cb: Float,
        el: Float, et: Float, er: Float, eb: Float,
        out: VertexSink
    ): Int {
        out.reset()
        val r = curl.radius
        val arcEnd = foldX + PageCurl.PI_F * r
        val rc = minOf(cr, arcEnd)
        if (rc <= cl + 0.05f) return 0
        val l = maxOf(cl, 0f)
        val pts = ArrayList<Float>(24)
        pts.add(l)
        pts.add(rc)
        if (foldX > l && foldX < rc) pts.add(foldX)
        for (th in ARC_THETAS) {
            val x = foldX + r * th
            if (x > l && x < rc) pts.add(x)
        }
        pts.sort()
        val xs = FloatArray(pts.size)
        var n = 0
        for (x in pts) {
            if (n == 0 || x - xs[n - 1] > 0.30f) xs[n++] = x
        }
        val lift = PageCurl.lift(progress)
        val invW = 1f / (er - el)
        val invH = 1f / (eb - et)
        for (b in 0 until n - 1) {
            val xa = xs[b]
            val xb = xs[b + 1]
            val ua = (xa - el) * invW
            val ub = (xb - el) * invW
            val va = (ct - et) * invH
            val vb = (cb - et) * invH
            // 两个三角形（上/下两行各一条边）：几何矩形 = [l, rc] × [ct, cb]
            layerVertex(curl, xa, ct, foldX, lift, ua, va, out)
            layerVertex(curl, xb, ct, foldX, lift, ub, va, out)
            layerVertex(curl, xb, cb, foldX, lift, ub, vb, out)
            layerVertex(curl, xa, ct, foldX, lift, ua, va, out)
            layerVertex(curl, xb, cb, foldX, lift, ub, vb, out)
            layerVertex(curl, xa, cb, foldX, lift, ua, vb, out)
        }
        return out.vertexCount
    }

    private fun layerVertex(
        curl: PageCurl, x: Float, y: Float, foldX: Float, lift: Float,
        u: Float, v: Float, sink: VertexSink
    ) {
        curl.map(x, y, foldX, PageMeshTmp.t)
        // 与 PageMesh.vertex 相同的明暗，但 z 抬 0.5px 贴在正面上
        val nx = PageMeshTmp.t[3]; val ny = PageMeshTmp.t[4]; val nz = PageMeshTmp.t[5]
        val shade = PageMesh.shadeOnly(nx, ny, nz, x - foldX, curl.radius, lift)
        sink.add(PageMeshTmp.t[0], PageMeshTmp.t[1], PageMeshTmp.t[2] + 0.5f, shade, u, v, x, y)
    }

    /** 平面四边形（底层新页、rest 模式 live 层）。z 用参数；uv 直接给归一区间。 */
    fun buildFlatQuad(
        l: Float, t: Float, r: Float, b: Float, z: Float,
        u0: Float, v0: Float, u1: Float, v1: Float, sink: VertexSink
    ) {
        sink.reset()
        sink.add(l, t, z, 1f, u0, v0, l, t)
        sink.add(r, t, z, 1f, u1, v0, r, t)
        sink.add(r, b, z, 1f, u1, v1, r, b)
        sink.add(l, t, z, 1f, u0, v0, l, t)
        sink.add(r, b, z, 1f, u1, v1, r, b)
        sink.add(l, b, z, 1f, u0, v1, l, b)
    }
}

private object PageMeshTmp {
    val t = FloatArray(6)
}
