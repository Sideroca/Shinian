package com.sideroca.shinian.infinity

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * P2 隔离原型：142 槽 × archive-cassette（按材质分批 Instanced）。
 * 假数据来自 /workspace/∞盒子阵列/infinity_slots.json（142 槽）、archive-cassette.glb 转的 cassette.bin。
 * 不接 MainActivity，不做 PBR：只有简单方向光，用来测帧率 / 触摸 / instanced 批次。
 */
class InfinityRenderer(context: Context) : GLSurfaceView.Renderer {

    val slots: List<InfinitySlot> = InfinitySlotStore.load(context)
    private val mesh: InfinityMesh = InfinityMesh.load(context)

    /** LOD_LOW = 只画 6 个主材质件（约 2.9k 面/盒）；LOD_FULL = 17 件全量（86k 面/盒） */
    @Volatile var lod: Int = LOD_LOW
    @Volatile var spinning: Boolean = true

    var fps: Double = 0.0
    var frameMs: Double = 0.0

    private var program = 0
    private var uVP = -1
    private var uColor = -1
    private var uLightDir = -1
    private var uAmbient = -1
    private var uLightCol = -1

    private var instanceVbo = 0
    private val instanceFloats = FloatArray(slots.size * 16)
    private val instanceFloatBuf = ByteBuffer.allocateDirect(slots.size * 16 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private class PartBuffers(val part: InfinityMesh.Part, val posVbo: Int, val nrmVbo: Int, val idxVbo: Int)

    private var allParts: List<PartBuffers> = emptyList()
    private var lowParts: List<PartBuffers> = emptyList()

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)

    private var aspect = 1f
    private var yaw = 0f
    private var pitch = 0f
    private var dist = 6470f

    private var startNs = 0L
    private var frames = 0
    private var windowNs = 0L

    private val activeParts: List<PartBuffers>
        get() = if (lod == LOD_FULL) allParts else lowParts

    val partCount: Int get() = activeParts.size
    val activeTris: Int get() = activeParts.sumOf { it.part.tris } * slots.size

    fun toggleLod(): Int {
        lod = if (lod == LOD_LOW) LOD_FULL else LOD_LOW
        return lod
    }

    fun toggleSpin(): Boolean {
        spinning = !spinning
        return spinning
    }

    fun orbit(dx: Float, dy: Float) {
        yaw -= dx * 0.004f          // 跟手：手指向左滑 → 模型向左转（原为 +=，方向反了）
        pitch = (pitch + dy * 0.004f).coerceIn(-1.2f, 1.2f)
    }

    fun zoom(factor: Float) {
        dist = (dist / factor).coerceIn(900f, 20000f)
    }

    fun resetView() {
        yaw = 0f; pitch = 0f; dist = 6470f
    }

    // ---------------------------------------------------------------- GL

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.918f, 0.898f, 0.882f, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LESS)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        buildProgram()
        buildBuffers()

        startNs = System.nanoTime()
        windowNs = startNs
        frames = 0
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        aspect = width.toFloat() / height.toFloat().coerceAtLeast(1f)
        val hHalfTan = 480f / 6470f                  // 1920 宽 gate 的一半再多一点余量
        val fovY = (2.0 * Math.atan((hHalfTan / aspect).toDouble()) * 180.0 / Math.PI).toFloat().coerceAtLeast(4f)
        Matrix.perspectiveM(proj, 0, fovY, aspect, 100f, 20000f)
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val ns = System.nanoTime()
        if (startNs == 0L) startNs = ns
        val t = ((ns - startNs) / 1_000_000_000.0).toFloat()

        updateView()
        updateMatrices(t)

        instanceFloatBuf.position(0)
        instanceFloatBuf.put(instanceFloats)
        instanceFloatBuf.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, slots.size * 16 * 4, instanceFloatBuf)

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uVP, 1, false, vp, 0)
        GLES30.glUniform3f(uLightDir, -0.35f, 0.75f, 0.55f)
        GLES30.glUniform3f(uAmbient, 0.34f, 0.34f, 0.34f)
        GLES30.glUniform3f(uLightCol, 0.92f, 0.88f, 0.80f)

        // 每个实例 4 列矩阵（location 2..5，divisor 1）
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
                GLES30.GL_TRIANGLES, pb.part.idxCount, GLES30.GL_UNSIGNED_INT, 0, slots.size
            )
        }

        frames++
        val dt = ns - windowNs
        if (dt >= 500_000_000L) {
            fps = frames * 1_000_000_000.0 / dt
            frameMs = dt / 1_000_000.0 / frames
            frames = 0
            windowNs = ns
        }
    }

    private fun updateView() {
        val cp = cos(pitch)
        val cx = dist * sin(yaw) * cp
        val cy = dist * sin(pitch)
        val cz = dist * cos(yaw) * cp
        Matrix.setLookAtM(view, 0, cx, cy, cz, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
    }

    private fun updateMatrices(t: Float) {
        val arr = instanceFloats
        for (i in slots.indices) {
            val s = slots[i]
            var x = s.qx; var y = s.qy; var z = s.qz; var w = s.qw
            if (spinning) {
                val ang = Math.toRadians((s.phase + s.spinDegPerSec * t).toDouble()) * 0.5
                val sz = sin(ang).toFloat()
                val cz = cos(ang).toFloat()
                // q * (0,0,sz,cz)
                val nx = x * cz + y * sz
                val ny = y * cz - x * sz
                val nz = w * sz + z * cz
                val nw = w * cz - z * sz
                x = nx; y = ny; z = nz; w = nw
            }
            val x2 = x + x; val y2 = y + y; val z2 = z + z
            val xx = x * x2; val xy = x * y2; val xz = x * z2
            val yy = y * y2; val yz = y * z2; val zz = z * z2
            val wx = w * x2; val wy = w * y2; val wz = w * z2

            val o = i * 16
            val sx = s.sx; val sy = s.sy; val sz2 = s.sx
            arr[o + 0] = (1f - (yy + zz)) * sx
            arr[o + 1] = (xy + wz) * sx
            arr[o + 2] = (xz - wy) * sx
            arr[o + 3] = 0f

            arr[o + 4] = (xy - wz) * sy
            arr[o + 5] = (1f - (xx + zz)) * sy
            arr[o + 6] = (yz + wx) * sy
            arr[o + 7] = 0f

            arr[o + 8] = (xz + wy) * sz2
            arr[o + 9] = (yz - wx) * sz2
            arr[o + 10] = (1f - (xx + yy)) * sz2
            arr[o + 11] = 0f

            arr[o + 12] = s.px
            arr[o + 13] = s.py
            arr[o + 14] = s.pz
            arr[o + 15] = 1f
        }
    }

    // ------------------------------------------------------------ buffers

    private fun buildBuffers() {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        instanceVbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, slots.size * 16 * 4, null, GLES30.GL_DYNAMIC_DRAW)

        allParts = mesh.parts.map { p ->
            val pos = makeVbo(mesh.bin, p.posOff, p.vtxCount * 3 * 4)
            val nrm = makeVbo(mesh.bin, p.nrmOff, p.vtxCount * 3 * 4)
            val idx = makeVbo(mesh.bin, p.idxOff, p.idxCount * 4)
            PartBuffers(p, pos, nrm, idx)
        }
        lowParts = allParts.filter {
            val base = it.part.material.substringBefore('.')
            base in LOW_MATERIALS
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun makeVbo(bytes: ByteArray, off: Int, len: Int): Int {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        val bb = ByteBuffer.allocateDirect(len).order(ByteOrder.nativeOrder())
        bb.put(bytes, off, len)
        bb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, len, bb, GLES30.GL_STATIC_DRAW)
        return ids[0]
    }

    // ------------------------------------------------------------- shader

    private fun buildProgram() {
        val vs = compile(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            throw IllegalStateException("link failed: " + GLES30.glGetProgramInfoLog(program))
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        uVP = GLES30.glGetUniformLocation(program, "uVP")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uLightDir = GLES30.glGetUniformLocation(program, "uLightDir")
        uAmbient = GLES30.glGetUniformLocation(program, "uAmbient")
        uLightCol = GLES30.glGetUniformLocation(program, "uLightCol")
    }

    private fun compile(type: Int, src: String): Int {
        val sh = GLES30.glCreateShader(type)
        GLES30.glShaderSource(sh, src)
        GLES30.glCompileShader(sh)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            throw IllegalStateException("compile failed: " + GLES30.glGetShaderInfoLog(sh))
        }
        return sh
    }

    companion object {
        const val LOD_LOW = 0
        const val LOD_FULL = 1
        private val LOW_MATERIALS = setOf(
            "Frosted_Polymer", "Ivory_Edges", "Optical_Diffuser",
            "Printed_Label", "Index_Inlay", "Champagne_Index"
        )

        private const val VERTEX_SHADER = """#version 300 es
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

        private const val FRAGMENT_SHADER = """#version 300 es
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
    }
}
