package com.sideroca.shinian.ui

import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.sideroca.shinian.R
import com.sideroca.shinian.core.ui.UiControlRegistry
import com.sideroca.shinian.core.ui.UiEffectSpec
import com.sideroca.shinian.core.ui.UiVisualSpec
import java.io.File

/**
 * 把 UiControlRegistry 的外观覆盖应用到已按 controlId 标记的现有 View：
 * 拆掉/隐藏、任意图片（不裁剪，fitCenter）、透明度/缩放/旋转/偏移。
 * 命中区覆盖需要根布局触摸路由，后续由 UiHitRouter 接管；这里先把外观层跑通。
 */
object UiControlApplier {
    private data class BaseState(
        val visibility: Int,
        val background: Drawable?,
        val alpha: Float,
        val scaleX: Float,
        val scaleY: Float,
        val rotation: Float,
        val translationX: Float,
        val translationY: Float,
        val textColor: Int?,
        val text: String?,
        val imageDrawable: Drawable?,
        val textSnapshot: UiTextStyleApplier.Snapshot?,
        val childTextSnapshots: List<Pair<TextView, UiTextStyleApplier.Snapshot>>,
        val elevation: Float,
        val translationZ: Float,
        val textShadowColor: Int,
        val textShadowRadius: Float,
        val textShadowDx: Float,
        val textShadowDy: Float
    ) {
        /** 这个 View 上一次是否被自身 override 改过（需要先恢复基线，避免与父容器的 textStyle 互相踩）。 */
        var selfOverride: Boolean = false
    }

    fun apply(root: View, registry: UiControlRegistry, filesDir: File) {
        // 先对整棵树抓基线：父容器 textStyle 会作用到子 TextView，若边应用边抓会把被改过的样式当基线
        captureBase(root)
        // 先恢复上一次自身改过的 View，再按 父→子 顺序应用；父容器样式不会被无 override 的子控件“恢复基线”擦掉
        restoreOverridden(root)
        walk(root, registry, filesDir)
    }

    private fun restoreOverridden(v: View) {
        if (UiControlTags.idOf(v) != null) {
            val base = v.getTag(R.id.ui_control_base) as? BaseState
            if (base?.selfOverride == true) {
                restoreBase(v, base)
                base.selfOverride = false
            }
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) restoreOverridden(v.getChildAt(i))
        }
    }

    private fun restoreBase(v: View, base: BaseState) {
        v.visibility = base.visibility
        UiMediaSkin.stop(v.background)
        v.background = base.background
        v.alpha = base.alpha
        v.scaleX = base.scaleX
        v.scaleY = base.scaleY
        v.rotation = base.rotation
        v.translationX = base.translationX
        v.translationY = base.translationY
        v.elevation = base.elevation
        v.translationZ = base.translationZ
        (v as? TextView)?.let { t ->
            base.textSnapshot?.let { UiTextStyleApplier.restore(t, it) }
            if (base.textColor != null) t.setTextColor(base.textColor)
            if (base.text != null && t.text?.toString() != base.text) t.text = base.text
            if (base.textShadowRadius > 0f) {
                t.setShadowLayer(base.textShadowRadius, base.textShadowDx, base.textShadowDy, base.textShadowColor)
            } else {
                t.setShadowLayer(0f, 0f, 0f, 0)
            }
        }
        for ((tv, snap) in base.childTextSnapshots) UiTextStyleApplier.restore(tv, snap)
        (v as? ImageView)?.setImageDrawable(base.imageDrawable)
    }

    private fun captureBase(v: View) {
        if (UiControlTags.idOf(v) != null) baseStateFor(v)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) captureBase(v.getChildAt(i))
        }
    }

    private fun baseStateFor(v: View): BaseState {
        val existing = v.getTag(R.id.ui_control_base) as? BaseState
        if (existing != null) return existing
        val base = BaseState(
            visibility = v.visibility,
            background = v.background,
            alpha = v.alpha,
            scaleX = v.scaleX,
            scaleY = v.scaleY,
            rotation = v.rotation,
            translationX = v.translationX,
            translationY = v.translationY,
            textColor = (v as? TextView)?.currentTextColor,
            text = (v as? TextView)?.text?.toString(),
            imageDrawable = (v as? ImageView)?.drawable,
            textSnapshot = (v as? TextView)?.let { UiTextStyleApplier.snapshot(it) },
            childTextSnapshots = if (v is ViewGroup) collectChildTextViews(v).map { it to UiTextStyleApplier.snapshot(it) } else emptyList(),
            elevation = v.elevation,
            translationZ = v.translationZ,
            textShadowColor = (v as? TextView)?.shadowColor ?: 0,
            textShadowRadius = (v as? TextView)?.shadowRadius ?: 0f,
            textShadowDx = (v as? TextView)?.shadowDx ?: 0f,
            textShadowDy = (v as? TextView)?.shadowDy ?: 0f
        )
        v.setTag(R.id.ui_control_base, base)
        return base
    }

    private fun walk(v: View, registry: UiControlRegistry, filesDir: File) {
        val id = UiControlTags.idOf(v)
        if (id != null) applyOne(v, id, registry, filesDir)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i), registry, filesDir)
        }
    }

    private fun applyOne(v: View, controlId: String, registry: UiControlRegistry, filesDir: File) {
        val base = baseStateFor(v)
        val ov = registry.overrides[controlId]
        if (ov?.removed == true) {
            base.selfOverride = true
            v.visibility = View.GONE
            return
        }
        if (ov?.hidden == true) {
            base.selfOverride = true
            v.visibility = View.INVISIBLE
            return
        }
        // 合并默认基线 + 增量覆盖；只设点击音/动作的覆盖不再把默认外观清空
        val visual: UiVisualSpec = registry.visual(controlId) ?: return
        // 无 override 且描述默认外观为空：不改这个 View，保留父容器 textStyle 等已应用的效果
        if (ov == null && visual == UiVisualSpec()) return
        if (ov != null || visual != UiVisualSpec()) base.selfOverride = true
        if (!visual.visible) {
            v.visibility = View.GONE
            return
        }
        var spriteApplied = false
        visual.lottie?.let { spec ->
            if (UiLottieSkin.apply(v, spec)) {
                spriteApplied = true
                if (!visual.backgroundOnly) {
                    (v as? TextView)?.setTextColor(android.graphics.Color.TRANSPARENT)
                    (v as? ImageView)?.setImageDrawable(null)
                }
            }
        }
        if (!spriteApplied) visual.spriteSheet?.let { ss ->
            if (ss.image.isNotBlank()) {
                val sf = resolveFile(filesDir, ss.image)
                if (sf != null && sf.exists() && sf.length() > 0) {
                    try {
                        val bmp = BitmapFactory.decodeFile(sf.absolutePath)
                        if (bmp != null) {
                            UiMediaSkin.stop(v.background)
                            v.background = UiSpriteSheetDrawable(bmp, ss, visual.fit)
                            spriteApplied = true
                            if (!visual.backgroundOnly) {
                                (v as? TextView)?.setTextColor(android.graphics.Color.TRANSPARENT)
                                (v as? ImageView)?.setImageDrawable(null)
                            }
                        }
                    } catch (_: Throwable) {}
                }
            }
        }
        if (!spriteApplied) {
        if (visual.normalImage.isNotBlank()) {
            val f = resolveFile(filesDir, visual.normalImage)
            if (f != null && f.exists() && f.length() > 0) {
                try {
                    fun stateBitmap(path: String): android.graphics.Bitmap? {
                        if (path.isBlank()) return null
                        val sf = resolveFile(filesDir, path) ?: return null
                        if (!sf.exists() || sf.length() <= 0) return null
                        return try { BitmapFactory.decodeFile(sf.absolutePath) } catch (_: Throwable) { null }
                    }
                    var appliedImage = false
                    // 只有真正的 AnimatedImageDrawable 才走动画皮肤；静态 .webp 等仍走 UiAssetDrawable，
                    // 这样 fit / tintColor / 四状态图对静态图和动图一致生效。
                    val animated = UiMediaSkin.decodeAnimated(f, v)
                    if (animated != null) {
                        UiMediaSkin.stop(v.background)
                        v.background = UiAnimatedAssetDrawable(
                            animated = animated,
                            fit = visual.fit,
                            tint = visual.tintColor,
                            pressed = stateBitmap(visual.pressedImage),
                            selected = stateBitmap(visual.selectedImage),
                            disabled = stateBitmap(visual.disabledImage)
                        )
                        appliedImage = true
                    } else {
                        val bmp = BitmapFactory.decodeFile(f.absolutePath)
                        if (bmp != null) {
                            v.background = UiAssetDrawable(
                                normal = bmp,
                                fit = visual.fit,
                                tint = visual.tintColor,
                                pressed = stateBitmap(visual.pressedImage),
                                selected = stateBitmap(visual.selectedImage),
                                disabled = stateBitmap(visual.disabledImage)
                            )
                            appliedImage = true
                        }
                    }
                    if (appliedImage && !visual.backgroundOnly) {
                        (v as? TextView)?.setTextColor(android.graphics.Color.TRANSPARENT)
                        // 图标型按钮换图后隐藏原图标，避免旧图标叠在新图片上
                        (v as? ImageView)?.setImageDrawable(null)
                    }
                } catch (_: Throwable) {
                }
            }
        } else {
            applyTextStyle(v, base, visual)
            val shapeBg = UiShapeStyleApplier.buildBackground(
                visual.shapeStyle, v.resources.displayMetrics.density, visual.fillColor
            )
            if (shapeBg != null) {
                v.background = shapeBg
            } else if (visual.fillColor != null) {
                v.background = android.graphics.drawable.ColorDrawable(visual.fillColor)
            }
            visual.shapeStyle?.let { st ->
                st.visible?.let { if (!it) { v.visibility = View.GONE; return } }
                st.elevationDp?.let { v.elevation = it * v.resources.displayMetrics.density }
            }
        }
        }
        val effect = UiEffectSpec.parse(visual.effectJson)
        effect?.let { eff ->
            eff.elevationDp?.let { v.elevation = it * v.resources.displayMetrics.density }
            if (visual.normalImage.isBlank() && visual.spriteSheet == null && visual.lottie == null) {
                eff.textColor?.let { c -> (v as? TextView)?.setTextColor(c) }
            }
            (v as? TextView)?.let { t ->
                val density = t.resources.displayMetrics.density
                val useShadow = eff.textShadowColor != null || eff.glowColor != null
                if (useShadow) {
                    val color = eff.textShadowColor ?: eff.glowColor!!
                    val radiusDp = if (eff.textShadowColor != null) (eff.textShadowRadiusDp ?: 4f) else (eff.glowRadiusDp ?: 6f)
                    val dxDp = if (eff.textShadowColor != null) (eff.textShadowDx ?: 0f) else 0f
                    val dyDp = if (eff.textShadowColor != null) (eff.textShadowDy ?: 0f) else 0f
                    t.setShadowLayer(
                        (radiusDp * density).coerceAtLeast(0f),
                        dxDp * density, dyDp * density, color
                    )
                }
            }
        }
        val effectAlpha = effect?.alpha ?: 1f
        val shapeAlpha = visual.shapeStyle?.alpha ?: 1f
        v.alpha = (base.alpha * visual.alpha * shapeAlpha * effectAlpha).coerceIn(0f, 1f)
        v.scaleX = base.scaleX * visual.scaleX
        v.scaleY = base.scaleY * visual.scaleY
        v.rotation = base.rotation + visual.rotationDeg
        v.translationX = base.translationX + visual.offsetX
        v.translationY = base.translationY + visual.offsetY
        // #24 删除文字：只把文字颜色变透明，布局/命中/占位保持不变（可随时恢复）
        if (visual.hideText) {
            (v as? TextView)?.setTextColor(android.graphics.Color.TRANSPARENT)
            if (v is ViewGroup) for ((tv, _) in base.childTextSnapshots) tv.setTextColor(android.graphics.Color.TRANSPARENT)
        }
        // zIndex 真正参与绘制层叠（Android View Z 顺序，不改布局位置；elevation 会加到 z 上，因此用 translationZ 叠加）
        val z = (ov?.zIndex ?: 0).toFloat()
        v.translationZ = base.translationZ + z
    }

    /** visual.textStyle 既作用于 TextView 自身，也作用于 ActionRef/容器控件里的文字子视图。 */
    private fun applyTextStyle(v: View, base: BaseState, visual: UiVisualSpec) {
        if (visual.textStyle == null) return
        (v as? TextView)?.let { UiTextStyleApplier.apply(it, visual.textStyle) }
        for ((tv, _) in base.childTextSnapshots) UiTextStyleApplier.apply(tv, visual.textStyle)
    }

    private fun collectChildTextViews(group: ViewGroup): List<TextView> {
        val out = ArrayList<TextView>()
        fun walk(node: View) {
            if (node is TextView) out.add(node)
            if (node is ViewGroup) {
                for (i in 0 until node.childCount) walk(node.getChildAt(i))
            }
        }
        for (i in 0 until group.childCount) walk(group.getChildAt(i))
        return out
    }

    private fun resolveFile(filesDir: File, path: String): File? {
        val f = File(path)
        return if (f.isAbsolute) f else File(filesDir, path)
    }
}
