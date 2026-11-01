package com.sideroca.shinian

import android.os.Build
import android.view.View

/**
 * 黑洞周围的「引力透镜」——纯视觉层，不改任何文字/数据。
 *
 * 灵感来自乌克兰开发者 s0xDk 的 Ghostty Blackhole：
 * 那是终端里的一层 shader，黑洞只是把**背后的文字**弯折、放大、拉出爱因斯坦环，
 * 并不会真的删掉代码。这里用 Android 的 RuntimeShader + RenderEffect 做同样的
 * 屏幕空间近似：只在洞周围一定半径内对内容取样做径向偏折 + 轻微旋涡。
 *
 * 只有 Android 13（API 33）以上才支持 RuntimeShader；旧系统自动降级为「只有洞、不弯字」。
 * 为避免旧系统在类加载阶段碰到不存在的 RuntimeShader，API 33 实现放在单独的嵌套类里，
 * 只有 SDK ≥ 33 才会实例化。
 */
class GravityLens {

    private interface Impl {
        fun attach(v: View)
        fun update(cx: Float, cy: Float, radius: Float, strength: Float, swirl: Float)
        fun detach()
    }

    private val impl: Impl? = if (Build.VERSION.SDK_INT >= 33) {
        try {
            Impl33()
        } catch (t: Throwable) {
            Logs.e("GravityLens", t, "引力透镜初始化失败（降级为不弯字）")
            null
        }
    } else null

    fun attach(v: View) {
        impl?.attach(v)
    }

    fun update(cx: Float, cy: Float, radius: Float, strength: Float = 0.55f, swirl: Float = 0.16f) {
        impl?.update(cx, cy, radius, strength, swirl)
    }

    fun detach() {
        impl?.detach()
    }

    // ───────────────────────── API 33+ 实现 ─────────────────────────

    private class Impl33 : Impl {
        private var target: View? = null
        private var shader: android.graphics.RuntimeShader? = null
        private var effect: android.graphics.RenderEffect? = null
        private var failed = false

        override fun attach(v: View) {
            if (failed) return
            target = v
            ensure()
            try {
                effect?.let { v.setRenderEffect(it) }
            } catch (t: Throwable) {
                failed = true
                Logs.e("GravityLens", t, "挂载引力透镜失败")
            }
        }

        private fun ensure() {
            if (shader != null || failed) return
            try {
                val s = android.graphics.RuntimeShader(SRC)
                shader = s
                effect = android.graphics.RenderEffect.createRuntimeShaderEffect(s, "content")
            } catch (t: Throwable) {
                failed = true
                Logs.e("GravityLens", t, "编译引力透镜 shader 失败（降级为不弯字）")
            }
        }

        override fun update(cx: Float, cy: Float, radius: Float, strength: Float, swirl: Float) {
            if (failed) return
            val s = shader ?: return
            if (radius <= 1f) return
            try {
                s.setFloatUniform("center", cx, cy)
                s.setFloatUniform("radius", radius)
                s.setFloatUniform("strength", strength)
                s.setFloatUniform("swirl", swirl)
                target?.invalidate()
            } catch (t: Throwable) {
                failed = true
                Logs.e("GravityLens", t, "更新引力透镜失败")
            }
        }

        override fun detach() {
            try {
                target?.setRenderEffect(null)
                target?.invalidate()
            } catch (t: Throwable) {
            }
            target = null
        }

        private companion object {
            /**
             * 径向偏折 + 轻微旋涡：
             *  - r > R 的地方原样返回；
             *  - 靠近洞的像素从更外圈取样（rr = r + defl），看起来像背景被洞口往里拽；
             *  - swirl 让近处再转一点，避免只像“放大镜”。
             */
            const val SRC = """
                uniform shader content;
                uniform float2 center;
                uniform float radius;
                uniform float strength;
                uniform float swirl;

                half4 main(float2 p) {
                    float2 d = p - center;
                    float r = length(d);
                    float R = max(radius, 1.0);
                    if (r > R) return content.eval(p);

                    float q = clamp(r / R, 0.0, 1.0);
                    float fall = 1.0 - q;
                    float rs = R * 0.34;
                    float defl = strength * (rs * rs) / max(r, rs * 0.30);
                    float rr = clamp(r + defl, 0.0, R * 1.25);
                    float ang = atan(d.y, d.x) + swirl * fall * fall;
                    float2 uv = center + float2(cos(ang), sin(ang)) * rr;
                    return content.eval(uv);
                }
            """
        }
    }
}
