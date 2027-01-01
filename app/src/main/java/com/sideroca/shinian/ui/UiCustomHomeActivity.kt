package com.sideroca.shinian.ui

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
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
        actions.register("custom.scheme.save") {
            val list = UiPackSchemeBridge.list(this)
            PageSpecDialogs.input(
                this, "dialog.ui_scheme_save", "保存界面方案",
                label = "方案名称（同名会覆盖）",
                value = "方案 ${list.size + 1}",
                hint = "如：竹青极简 / 深色大字",
                confirmLabel = "保存"
            ) { raw ->
                val name = raw.trim().ifBlank { "方案 ${list.size + 1}" }
                val saved = UiPackSchemeBridge.saveCurrent(this, name)
                Toast.makeText(
                    this,
                    if (saved == null) "保存失败" else "已保存方案「${saved.name}」· ${com.sideroca.shinian.core.ui.UiPackSchemeStore.summaryLine(saved)}",
                    Toast.LENGTH_SHORT
                ).show()
            }
            true
        }
        actions.register("custom.scheme.manage") {
            openSchemeManager()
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

    private fun openSchemeManager() {
        val list = UiPackSchemeBridge.list(this)
        if (list.isEmpty()) {
            Toast.makeText(this, "还没有保存过界面方案；先用“保存当前界面为方案…”", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = list.map { s ->
            "${s.name} · ${com.sideroca.shinian.core.ui.UiPackSchemeStore.summaryLine(s)}"
        }
        PageSpecDialogs.choice(
            this, "dialog.ui_scheme_pick", "界面方案（${list.size}）", labels
        ) { idx ->
            val scheme = list.getOrNull(idx) ?: return@choice
            PageSpecDialogs.choice(
                this, "dialog.ui_scheme_action", scheme.name,
                listOf("切换到该方案", "重命名…", "删除…")
            ) { action ->
                when (action) {
                    0 -> {
                        if (UiPackSchemeBridge.apply(this, scheme.id)) {
                            Toast.makeText(this, "已切换到方案「${scheme.name}」", Toast.LENGTH_SHORT).show()
                            recreate()
                        } else {
                            Toast.makeText(this, "方案应用失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                    1 -> PageSpecDialogs.input(
                        this, "dialog.ui_scheme_rename", "重命名方案",
                        value = scheme.name, confirmLabel = "保存"
                    ) { raw ->
                        val name = raw.trim()
                        if (name.isEmpty()) {
                            Toast.makeText(this, "名称不能为空", Toast.LENGTH_SHORT).show()
                        } else if (!UiPackSchemeBridge.rename(this, scheme.id, name)) {
                            Toast.makeText(this, "已有同名方案，换一个名称", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, "已重命名", Toast.LENGTH_SHORT).show()
                        }
                    }
                    2 -> PageSpecDialogs.confirm(
                        this, "dialog.ui_scheme_delete", "删除界面方案？",
                        message = "「${scheme.name}」删除后不可恢复（不影响当前界面）",
                        confirmLabel = "删除", danger = true
                    ) {
                        UiPackSchemeBridge.delete(this, scheme.id)
                        Toast.makeText(this, "已删除方案「${scheme.name}」", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            val latest = UiControlRuntime.loadPageSpec(this, "custom_home", CustomHomePageSpec.default()).toJson().toString()
            if (loadedSpecJson != null && latest != loadedSpecJson) recreate()
        } catch (_: Throwable) {}
    }
}
