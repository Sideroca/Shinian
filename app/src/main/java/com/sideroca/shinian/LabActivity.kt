package com.sideroca.shinian

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiRenderEnvironment
import com.sideroca.shinian.ui.LabPageSpec
import com.sideroca.shinian.ui.UiAndroidPageBackend
import com.sideroca.shinian.ui.UiControlRuntime
import com.sideroca.shinian.ui.shinianUiThemeTokens

/** 实验室总入口：PageSpec 驱动（默认 LabPageSpec，可被 UiPack.pages["lab"] 覆盖）。 */
class LabActivity : AppCompatActivity() {
    private var loadedSpecJson: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val actions = UiActionRegistry()
        val classes = listOf(
            LayoutPreviewActivity::class.java,
            GlowLabActivity::class.java,
            ReadabilityLabActivity::class.java,
            ExperimentActivity::class.java,
            com.sideroca.shinian.infinity.InfinityProtoActivity::class.java,
            HoleVideoProtoActivity::class.java,
            com.sideroca.shinian.labs.ProtoV3LabActivity::class.java
        )
        LabPageSpec.actionIds.forEachIndexed { i, id ->
            actions.register(id) {
                startActivity(Intent(this, classes[i]))
                true
            }
        }
        val spec = UiControlRuntime.loadPageSpec(this, "lab", LabPageSpec.default())
        loadedSpecJson = spec.toJson().toString()
        val scroll = ScrollView(this)
        val content = UiAndroidPageBackend(
            this, shinianUiThemeTokens(),
            controlTag = { v, id -> com.sideroca.shinian.ui.UiControlTags.tag(v, id) },
            controlDiscovered = { id, label ->
                UiControlRuntime.discoverControl(
                    this, "lab",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(controlId = id, displayName = label, page = "lab")
                )
            }
        ).render(spec, UiRenderEnvironment(actions))
        scroll.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        scroll.setBackgroundColor(Themes.color(this, R.attr.cBg))
        setContentView(scroll)
        try {
            UiControlRuntime.applyPage(this, content, "lab")
            com.sideroca.shinian.ui.UiHitOverlay.install(scroll, "lab", actions)
            scroll.post { try { UiControlRuntime.applyPage(this, content, "lab") } catch (_: Throwable) {} }
        } catch (_: Throwable) {}
    }

    override fun onResume() {
        super.onResume()
        try {
            val latest = UiControlRuntime.loadPageSpec(this, "lab", LabPageSpec.default()).toJson().toString()
            if (loadedSpecJson != null && latest != loadedSpecJson) {
                recreate()
            }
        } catch (_: Throwable) {}
    }
}
