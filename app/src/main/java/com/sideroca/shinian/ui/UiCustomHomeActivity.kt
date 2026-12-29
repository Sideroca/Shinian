package com.sideroca.shinian.ui

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiRenderEnvironment

/** 「自定义主题」总入口：PageSpec 驱动（可被 UiPack.pages["custom_home"] 覆盖）。 */
class UiCustomHomeActivity : AppCompatActivity() {
    private var loadedSpecJson: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val actions = UiActionRegistry()
        fun openMode(id: String, mode: String) {
            actions.register(id) {
                startActivity(Intent(this, UiEditorActivity::class.java).putExtra("mode", mode))
                true
            }
        }
        openMode("custom.edit", "edit")
        openMode("custom.template", "template")
        openMode("custom.pack", "pack")
        openMode("custom.ai", "ai")
        actions.register("custom.page_spec") {
            startActivity(Intent(this, UiPageSpecEditorActivity::class.java))
            true
        }
        actions.register("custom.reset") {
            UiResetDialog.show(this)
            true
        }
        val spec = UiControlRuntime.loadPageSpec(this, "custom_home", CustomHomePageSpec.default())
        loadedSpecJson = spec.toJson().toString()
        val scroll = ScrollView(this)
        val content = UiAndroidPageBackend(
            this, shinianUiThemeTokens(),
            controlTag = { v, id -> UiControlTags.tag(v, id) },
            controlDiscovered = { id, label ->
                UiControlRuntime.discoverControl(
                    this, "custom_home",
                    com.sideroca.shinian.core.ui.UiControlDescriptor(controlId = id, displayName = label, page = "custom_home")
                )
            }
        ).render(spec, UiRenderEnvironment(actions))
        scroll.addView(content, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        scroll.setBackgroundColor(Settings.paperColor("note"))
        setContentView(scroll)
        try {
            UiControlRuntime.applyPage(this, content, "custom_home")
            UiHitOverlay.install(scroll, "custom_home", actions)
            scroll.post { try { UiControlRuntime.applyPage(this, content, "custom_home") } catch (_: Throwable) {} }
        } catch (_: Throwable) {}
    }

    override fun onResume() {
        super.onResume()
        try {
            val latest = UiControlRuntime.loadPageSpec(this, "custom_home", CustomHomePageSpec.default()).toJson().toString()
            if (loadedSpecJson != null && latest != loadedSpecJson) recreate()
        } catch (_: Throwable) {}
    }
}
