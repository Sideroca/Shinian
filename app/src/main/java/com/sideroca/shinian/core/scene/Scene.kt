package com.sideroca.shinian.core.scene

import com.sideroca.shinian.core.space.ArticleBlockTransform
import com.sideroca.shinian.core.space.CameraState
import com.sideroca.shinian.core.space.SpaceChain
import com.sideroca.shinian.core.space.Vec2
import com.sideroca.shinian.core.space.Viewport
import kotlin.math.abs
import kotlin.math.sqrt

/** 无限画布上的一篇文章块：文章内部排版不变，外层只有块摆放变换。 */
data class SceneArticleBlock(
    val articleId: String,
    val transform: ArticleBlockTransform = ArticleBlockTransform(),
    val width: Float = 360f,
    val height: Float = 800f,
    val zIndex: Int = 0
)

/** 无限缩放阶段：缩得太小时不允许出现光标/输入文字，只能看、选块、移动镜头。 */
data class ZoomEditPolicy(
    /** 文章在屏幕上的有效缩放低于此值就退出文字编辑（阈值后续可调/进设置）。 */
    val minEditableEffectiveScale: Float = 0.55f
) {
    fun canEdit(effectiveScale: Float): Boolean = effectiveScale >= minEditableEffectiveScale
}

data class SceneState(
    val blocks: List<SceneArticleBlock> = emptyList(),
    val camera: CameraState = CameraState(),
    val selectedArticleId: String? = null
)

object SceneMath {

    /** 文章在屏幕上的有效缩放（相机缩放 × 文章块缩放，按面积几何平均避免非等比拉伸误判）。 */
    fun effectiveScale(block: SceneArticleBlock, camera: CameraState): Float {
        val sx = abs(block.transform.scaleX)
        val sy = abs(block.transform.scaleY)
        return camera.zoom.coerceAtLeast(0.0001f) * sqrt((sx * sy).coerceAtLeast(0.0001f))
    }

    fun canEditText(block: SceneArticleBlock, camera: CameraState, policy: ZoomEditPolicy = ZoomEditPolicy()): Boolean =
        policy.canEdit(effectiveScale(block, camera))

    fun articleToScreen(block: SceneArticleBlock, camera: CameraState, viewport: Viewport) =
        SpaceChain.articleToScreen(block.transform, camera, viewport)

    /**
     * 屏幕坐标命中哪篇文章块（从高层级往下找）。
     * 先用屏幕→文章本地逆变换，再判断是否在文章块矩形 [0,width]×[0,height] 内。
     */
    fun hitArticle(
        blocks: List<SceneArticleBlock>,
        camera: CameraState,
        viewport: Viewport,
        screenPoint: Vec2
    ): SceneArticleBlock? {
        val ordered = blocks.sortedWith(compareByDescending<SceneArticleBlock> { it.zIndex }.thenBy { it.transform.x })
        for (b in ordered) {
            val inverse = SpaceChain.screenToArticle(b.transform, camera, viewport) ?: continue
            val local = inverse.map(screenPoint)
            if (local.x >= 0f && local.x <= b.width && local.y >= 0f && local.y <= b.height) return b
        }
        return null
    }
}
