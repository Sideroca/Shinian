package com.sideroca.shinian.infinity

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import com.sideroca.shinian.core.scene3d.InfinityTextZone
import com.sideroca.shinian.core.scene3d.InfinityTextZones
import com.sideroca.shinian.core.scene3d.SceneDrawItem3D
import com.sideroca.shinian.core.scene3d.SceneFrame3D
import com.sideroca.shinian.core.scene3d.SceneRenderer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Android/GLES3 后端：实现 core/scene3d/SceneRenderer。
 * 只消费 SceneFrame3D：items 已经过核心裁剪/投影/远→近排序；本类不做命中/层级/运动。
 * - ∞ 盒子：按材质分批 InstancedMesh（沿用 cassette.json/bin 的 17/6 个 part）；
 * - contentKey：可选用 SceneContentTextureProvider 取 Bitmap，贴在盒子正面的一个 UV 四边形上
 *   （TextTextureServiceProvider 是 ui/TextTextureService 的 adapter）。
 */
class InfinitySceneRenderer(
    context: Context,
    private val contentTextures: SceneContentTextureProvider? = null
) : SceneRenderer {

    private val appContext = context.applicationContext
    private val mesh: InfinityMesh = InfinityMesh.load(appContext)

    @Volatile var lod: Int = LOD_LOW

    private var initialized = false

    // box program
    private var boxProgram = 0
    private var uVP = -1
    private var uColor = -1
    private var uLightDir = -1
    private var uAmbient = -1
    private var uLightCol = -1

    // texture program
    private var texProgram = 0
    private var uTexVP = -1
    private var uTexModel = -1
    private var uTex = -1

    private var instanceVbo = 0
    private var instanceCap = 0
    private var instanceFloats = FloatArray(0)
    private var instanceBuf: FloatBuffer? = null

    private var quadVbo = 0
    private var panelQuadVbo = 0

    private class PartBuffers(
        val part: InfinityMesh.Part,
        val posVbo: Int,
        val nrmVbo: Int,
        val idxVbo: Int
    )

    private var allParts: List<PartBuffers> = emptyList()
    private var lowParts: List<PartBuffers> = emptyList()

    private val activeParts: List<PartBuffers>
        get() = if (lod == LOD_FULL) allParts else lowParts

    val partCount: Int get() = activeParts.size
    val trisPerBox: Int get() = activeParts.sumOf { it.part.tris }

    private class GpuTexture(var key: String, val texId: Int, var width: Int, var height: Int)
    private val gpuTextures = HashMap<String, GpuTexture>()

    /** text_zones（assets/infinity/text_zones.json；没有就回退占位 quad）。 */
    private val mainZone: InfinityTextZone? = runCatching {
        val txt = appContext.assets.open("infinity/text_zones.json").use { it.readBytes().toString(Charsets.UTF_8) }
        InfinityTextZones.mainZone(InfinityTextZones.parse(txt))
    }.getOrNull()

    // ------------------------------------------------------------- SceneRenderer

    override fun render(frame: SceneFrame3D) {
        ensureInitialized()

        GLES30.glViewport(0, 0, frame.viewport.width.toInt().coerceAtLeast(1), frame.viewport.height.toInt().coerceAtLeast(1))
        GLES30.glClearColor(0.918f, 0.898f, 0.882f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        val boxes = frame.items.filter { it.kind == "infinityBox" }
        val panels = frame.items.filter { it.kind == "uiPanel" }
        if (boxes.isEmpty() && panels.isEmpty()) return

        val vp = toColumnMajor((frame.camera.projectionMatrix() * frame.camera.viewMatrix()).toFloatArray())

        if (boxes.isNotEmpty()) {
            // 142 boxes 的实例矩阵（列主序）
            ensureInstanceCapacity(boxes.size)
            val arr = instanceFloats
            for (i in boxes.indices) {
                val m = boxes[i].localToWorld.toFloatArray()   // row-major
                val o = i * 16
                for (c in 0 until 4) for (r in 0 until 4) arr[o + c * 4 + r] = m[r * 4 + c]
            }
            val fb = instanceBuf!!
            fb.position(0); fb.put(instanceFloats, 0, boxes.size * 16); fb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, boxes.size * 16 * 4, fb)

            GLES30.glUseProgram(boxProgram)
            GLES30.glUniformMatrix4fv(uVP, 1, false, vp, 0)
            GLES30.glUniform3f(uLightDir, -0.35f, 0.75f, 0.55f)
            GLES30.glUniform3f(uAmbient, 0.34f, 0.34f, 0.34f)
            GLES30.glUniform3f(uLightCol, 0.92f, 0.88f, 0.80f)

            for (k in 0..3) {
                GLES30.glEnableVertexAttribArray(2 + k)
                GLES30.glVertexAttribPointer(2 + k, 4, GLES30.GL_FLOAT, false, 64, k * 16)
                GLES30.glVertexAttribDivisor(2 + k, 1)
            }

            for (pb in activeParts) {
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, pb.posVbo)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, pb.nrmVbo)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 0, 0)
                GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, pb.idxVbo)
                GLES30.glUniform3f(uColor, pb.part.r, pb.part.g, pb.part.b)
                GLES30.glDrawElementsInstanced(
                    GLES30.GL_TRIANGLES, pb.part.idxCount, GLES30.GL_UNSIGNED_INT, 0, boxes.size
                )
            }

            // 可选：contentKey 文字纹理（贴在盒子正面）
            if (contentTextures != null) drawContentTextures(boxes, vp)

            // 清理 INSTANCED 状态，避免污染之后的绘制
            for (k in 0..3) GLES30.glVertexAttribDivisor(2 + k, 0)
        }

        // 通用 3D 面板（SceneUiPanel3D → kind=uiPanel）：按 localToWorld × size 铺 contentKey 的纹理
        if (panels.isNotEmpty()) drawUiPanels(panels, vp)
    }

    override fun release() {
        if (!initialized) return
        GLES30.glDeleteProgram(boxProgram)
        GLES30.glDeleteProgram(texProgram)
        for (p in allParts) {
            GLES30.glDeleteBuffers(1, intArrayOf(p.posVbo), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(p.nrmVbo), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(p.idxVbo), 0)
        }
        GLES30.glDeleteBuffers(1, intArrayOf(instanceVbo), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(panelQuadVbo), 0)
        for (t in gpuTextures.values) GLES30.glDeleteTextures(1, intArrayOf(t.texId), 0)
        gpuTextures.clear()
        allParts = emptyList(); lowParts = emptyList()
        initialized = false
    }

    // ------------------------------------------------------------- content textures

    private fun drawContentTextures(items: List<SceneDrawItem3D>, vp: FloatArray) {
        val provider = contentTextures ?: return

        // 每帧对每个 contentKey 只取一次（TextTextureService.update 会消费 dirtyRect）
        val updates = HashMap<String, SceneContentTextureFrame>()
        for (it in items) {
            val k = it.contentKey
            if (k.isEmpty() || updates.containsKey(k)) continue
            provider.frameFor(k)?.let { f -> updates[k] = f }
        }
        if (updates.isEmpty()) return
        for ((k, f) in updates) updateGpuTexture(k, f)

        val drawn = items.filter { it.contentKey.isNotEmpty() && gpuTextures.containsKey(it.contentKey) }
        if (drawn.isEmpty()) return

        GLES30.glUseProgram(texProgram)
        GLES30.glUniformMatrix4fv(uTexVP, 1, false, vp, 0)
        GLES30.glUniform1i(uTex, 0)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisableVertexAttribArray(2); GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(4); GLES30.glDisableVertexAttribArray(5)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 5 * 4, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 5 * 4, 3 * 4)

        for (it in drawn) {
            val g = gpuTextures[it.contentKey] ?: continue
            val model = toColumnMajor(it.localToWorld.toFloatArray())
            GLES30.glUniformMatrix4fv(uTexModel, 1, false, model, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, g.texId)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    private fun texParams() {
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    /** key 变 → 全量重传；key 不变 + dirtyRect → 只重传脏区（Bitmap 子区 + texSubImage2D）。 */
    private fun updateGpuTexture(key: String, frame: SceneContentTextureFrame) {
        val old = gpuTextures[key]
        if (old == null) {
            val ids = IntArray(1); GLES30.glGenTextures(1, ids, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
            texParams()
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, frame.bitmap, 0)
            gpuTextures[key] = GpuTexture(frame.textureKey, ids[0], frame.bitmap.width, frame.bitmap.height)
            return
        }
        if (old.key != frame.textureKey) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, old.texId)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, frame.bitmap, 0)
            old.key = frame.textureKey
            old.width = frame.bitmap.width
            old.height = frame.bitmap.height
            return
        }
        val d = frame.dirtyRect?.clamp(frame.bitmap.width, frame.bitmap.height) ?: return
        if (d.isEmpty) return
        val sub = Bitmap.createBitmap(frame.bitmap, d.left, d.top, d.width, d.height)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, old.texId)
        GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, d.left, d.top, sub)
        sub.recycle()
    }

    // ------------------------------------------------------------- init

    private fun ensureInitialized() {
        if (initialized) return
        buildBoxProgram()
        buildTexProgram()
        buildBuffers()
        buildQuad()
        buildPanelQuad()
        initialized = true
    }

    private fun ensureInstanceCapacity(n: Int) {
        if (n <= instanceCap) return
        val cap = maxOf(n, 160)
        instanceCap = cap
        instanceFloats = FloatArray(cap * 16)
        instanceBuf = ByteBuffer.allocateDirect(cap * 16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        if (instanceVbo == 0) {
            val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); instanceVbo = ids[0]
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, cap * 16 * 4, null, GLES30.GL_DYNAMIC_DRAW)
    }

    private fun buildBuffers() {
        allParts = mesh.parts.map { p ->
            PartBuffers(
                p,
                makeVbo(mesh.bin, p.posOff, p.vtxCount * 3 * 4),
                makeVbo(mesh.bin, p.nrmOff, p.vtxCount * 3 * 4),
                makeVbo(mesh.bin, p.idxOff, p.idxCount * 4)
            )
        }
        lowParts = allParts.filter { it.part.material.substringBefore('.') in LOW_MATERIALS }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun makeVbo(bytes: ByteArray, off: Int, len: Int): Int {
        val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0)
        val bb = ByteBuffer.allocateDirect(len).order(ByteOrder.nativeOrder())
        bb.put(bytes, off, len); bb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, len, bb, GLES30.GL_STATIC_DRAW)
        return ids[0]
    }

    /** 内容贴图四边形：按 text_zones 的 front_main（模型本地 → 居中网格坐标）；没有就占位。 */
    private fun buildQuad() {
        val z0 = mainZone
        val x0: Float; val x1: Float; val y0: Float; val y1: Float; val z: Float
        if (z0 != null) {
            x0 = z0.x0 - InfinityTextZones.CENTER_X
            x1 = z0.x1 - InfinityTextZones.CENTER_X
            y0 = z0.y0 - InfinityTextZones.CENTER_Y
            y1 = z0.y1 - InfinityTextZones.CENTER_Y
            z = InfinityTextZones.FRONT_Z - InfinityTextZones.CENTER_Z + 0.008f
        } else {
            x0 = -1.55f; x1 = 1.55f; y0 = -0.9f; y1 = 0.9f; z = 0.19f
        }
        // x,y,z,u,v；两三角（顶边 UV v=0 对应 Bitmap 顶行）
        val v = floatArrayOf(
            x0, y0, z, 0f, 1f,
            x1, y0, z, 1f, 1f,
            x1, y1, z, 1f, 0f,
            x0, y0, z, 0f, 1f,
            x1, y1, z, 1f, 0f,
            x0, y1, z, 0f, 0f
        )
        val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); quadVbo = ids[0]
        val bb = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder())
        bb.asFloatBuffer().put(v); bb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, v.size * 4, bb, GLES30.GL_STATIC_DRAW)
    }

    /** uiPanel：用 localToWorld × (size.width,height,depth) 把单位 quad 缩成面板大小，再贴 contentKey 纹理。 */
    private fun drawUiPanels(panels: List<SceneDrawItem3D>, vp: FloatArray) {
        val provider = contentTextures
        if (provider != null) {
            val updates = HashMap<String, SceneContentTextureFrame>()
            for (p in panels) {
                val k = p.contentKey
                if (k.isEmpty() || updates.containsKey(k)) continue
                provider.frameFor(k)?.let { f -> updates[k] = f }
            }
            for ((k, f) in updates) updateGpuTexture(k, f)
        }

        val ready = panels.filter { it.contentKey.isNotEmpty() && gpuTextures.containsKey(it.contentKey) }
        if (ready.isEmpty()) return

        GLES30.glUseProgram(texProgram)
        GLES30.glUniformMatrix4fv(uTexVP, 1, false, vp, 0)
        GLES30.glUniform1i(uTex, 0)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisableVertexAttribArray(2); GLES30.glDisableVertexAttribArray(3)
        GLES30.glDisableVertexAttribArray(4); GLES30.glDisableVertexAttribArray(5)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, panelQuadVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 5 * 4, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 5 * 4, 3 * 4)

        for (p in ready) {
            val g = gpuTextures[p.contentKey] ?: continue
            val base = p.localToWorld.toFloatArray()   // row-major
            val scaled = FloatArray(16)
            for (r in 0 until 4) {
                scaled[r * 4 + 0] = base[r * 4 + 0] * p.size.width
                scaled[r * 4 + 1] = base[r * 4 + 1] * p.size.height
                scaled[r * 4 + 2] = base[r * 4 + 2] * p.size.depth
                scaled[r * 4 + 3] = base[r * 4 + 3]
            }
            val model = toColumnMajor(scaled)
            GLES30.glUniformMatrix4fv(uTexModel, 1, false, model, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, g.texId)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    /** 单位面板 quad：local [-0.5,0.5]²，前面 z=+0.5，UV 左上=(0,0)。 */
    private fun buildPanelQuad() {
        val v = floatArrayOf(
            -0.5f, -0.5f, 0.5f, 0f, 1f,
             0.5f, -0.5f, 0.5f, 1f, 1f,
             0.5f,  0.5f, 0.5f, 1f, 0f,
            -0.5f, -0.5f, 0.5f, 0f, 1f,
             0.5f,  0.5f, 0.5f, 1f, 0f,
            -0.5f,  0.5f, 0.5f, 0f, 0f
        )
        val ids = IntArray(1); GLES30.glGenBuffers(1, ids, 0); panelQuadVbo = ids[0]
        val bb = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder())
        bb.asFloatBuffer().put(v); bb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, panelQuadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, v.size * 4, bb, GLES30.GL_STATIC_DRAW)
    }

    private fun buildBoxProgram() {
        val vs = compile(GLES30.GL_VERTEX_SHADER, BOX_VS)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, BOX_FS)
        boxProgram = GLES30.glCreateProgram()
        GLES30.glAttachShader(boxProgram, vs); GLES30.glAttachShader(boxProgram, fs)
        GLES30.glLinkProgram(boxProgram)
        val ok = IntArray(1); GLES30.glGetProgramiv(boxProgram, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw IllegalStateException("box link failed: " + GLES30.glGetProgramInfoLog(boxProgram))
        GLES30.glDeleteShader(vs); GLES30.glDeleteShader(fs)
        uVP = GLES30.glGetUniformLocation(boxProgram, "uVP")
        uColor = GLES30.glGetUniformLocation(boxProgram, "uColor")
        uLightDir = GLES30.glGetUniformLocation(boxProgram, "uLightDir")
        uAmbient = GLES30.glGetUniformLocation(boxProgram, "uAmbient")
        uLightCol = GLES30.glGetUniformLocation(boxProgram, "uLightCol")
    }

    private fun buildTexProgram() {
        val vs = compile(GLES30.GL_VERTEX_SHADER, TEX_VS)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, TEX_FS)
        texProgram = GLES30.glCreateProgram()
        GLES30.glAttachShader(texProgram, vs); GLES30.glAttachShader(texProgram, fs)
        GLES30.glLinkProgram(texProgram)
        val ok = IntArray(1); GLES30.glGetProgramiv(texProgram, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) throw IllegalStateException("tex link failed: " + GLES30.glGetProgramInfoLog(texProgram))
        GLES30.glDeleteShader(vs); GLES30.glDeleteShader(fs)
        uTexVP = GLES30.glGetUniformLocation(texProgram, "uVP")
        uTexModel = GLES30.glGetUniformLocation(texProgram, "uModel")
        uTex = GLES30.glGetUniformLocation(texProgram, "uTex")
    }

    private fun compile(type: Int, src: String): Int {
        val sh = GLES30.glCreateShader(type)
        GLES30.glShaderSource(sh, src); GLES30.glCompileShader(sh)
        val ok = IntArray(1); GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) throw IllegalStateException("compile failed: " + GLES30.glGetShaderInfoLog(sh))
        return sh
    }

    private fun toColumnMajor(row: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (r in 0 until 4) for (c in 0 until 4) out[c * 4 + r] = row[r * 4 + c]
        return out
    }

    companion object {
        const val LOD_LOW = 0
        const val LOD_FULL = 1
        private val LOW_MATERIALS = setOf(
            "Frosted_Polymer", "Ivory_Edges", "Optical_Diffuser",
            "Printed_Label", "Index_Inlay", "Champagne_Index"
        )

        private const val BOX_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aM0;
layout(location = 3) in vec4 aM1;
layout(location = 4) in vec4 aM2;
layout(location = 5) in vec4 aM3;
uniform mat4 uVP;
out vec3 vN;
void main() {
    mat4 M = mat4(aM0, aM1, aM2, aM3);
    vN = normalize(mat3(M) * aNormal);
    gl_Position = uVP * (M * vec4(aPos, 1.0));
}
"""

        private const val BOX_FS = """#version 300 es
precision mediump float;
in vec3 vN;
uniform vec3 uColor;
uniform vec3 uLightDir;
uniform vec3 uAmbient;
uniform vec3 uLightCol;
out vec4 oColor;
void main() {
    vec3 n = normalize(vN);
    if (!gl_FrontFacing) n = -n;
    float ndl = max(dot(n, normalize(uLightDir)), 0.0);
    vec3 c = uColor * (uAmbient + uLightCol * ndl);
    oColor = vec4(c, 1.0);
}
"""

        private const val TEX_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUV;
uniform mat4 uVP;
uniform mat4 uModel;
out vec2 vUV;
void main() {
    vUV = aUV;
    gl_Position = uVP * (uModel * vec4(aPos, 1.0));
}
"""

        private const val TEX_FS = """#version 300 es
precision mediump float;
in vec2 vUV;
uniform sampler2D uTex;
out vec4 oColor;
void main() {
    vec4 c = texture(uTex, vUV);
    if (c.a < 0.01) discard;
    oColor = c;
}
"""
    }
}
