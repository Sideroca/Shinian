package com.sideroca.shinian

import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** M14 黑洞视频皮肤隔离原型：动态亮度抠黑底，不裁圆；只有中央视界黑核保持黑色。 */
class HoleVideoProtoActivity : AppCompatActivity() {
    private var video: HoleVideoView? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.applyTheme(this)
        val root = FrameLayout(this)
        val bg = TextView(this).apply {
            text = ""
            setBackgroundColor(Settings.paperColor("page"))
        }
        root.addView(bg, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val v = HoleVideoView(this)
        video = v
        root.addView(v, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val label = TextView(this).apply {
            text = "M14 黑洞视频原型 · 动态逐像素抠黑底（非固定圆裁切）\n原视频 1904×1072 / 24fps；返回即退出"
            textSize = 12f
            setTextColor(Themes.color(this@HoleVideoProtoActivity, R.attr.cSub))
            setPadding(24, 32, 24, 12)
            gravity = Gravity.TOP or Gravity.START
            setBackgroundColor(0x88FFFFFF.toInt())
        }
        root.addView(label, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP
        ))
        setContentView(root)
    }
    override fun onPause() { video?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); video?.onResume() }
}
