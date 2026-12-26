package com.sideroca.shinian

import android.os.Bundle
import android.view.View
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity

/**
 * 试验田：WebView 加载打包在 assets 里的物理试验页（自包含、离线可用）。
 * 入口：主页左上角版本号「长按」（临时入口，后续可再调）。
 */
class ExperimentActivity : AppCompatActivity() {

    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyTheme(this)
        super.onCreate(savedInstanceState)
        val w = WebView(this)
        w.setBackgroundColor(0xFFF6F2E8.toInt())
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.loadUrl("file:///android_asset/exp/01.html")
        setContentView(w)
        web = w
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }
}
