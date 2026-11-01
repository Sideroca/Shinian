package com.sideroca.shinian

import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 旧系统没有 RuntimeShader：GravityLens 必须安静降级，不能因类加载而崩。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GravityLensLegacyTest {

    @Test
    fun oldApiWithoutRuntimeShaderDoesNotCrash() {
        val ctx = RuntimeEnvironment.getApplication()
        val v = View(ctx)
        val lens = GravityLens()
        lens.attach(v)
        lens.update(100f, 100f, 80f)
        lens.detach()
    }
}
