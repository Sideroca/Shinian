package com.sideroca.shinian.core.scene3d

import com.sideroca.shinian.core.scene.SceneArticleBlock
import com.sideroca.shinian.core.ui.UiPageSpec
import kotlin.math.abs
import kotlin.math.sqrt

/** 文章在 3D 无限画布上的姿态类别：竖直站立 / 躺平贴地 / 任意自由角度。 */
enum class ArticlePlacementMode { VERTICAL, FLOOR, FREE }

/**
 * 一篇文章在 3D 无限画布上的姿态（纯 JVM）。
 * - 文章内部仍是 2D 本地排版；此处只描述外壳盒在 3D 场景中的世界位姿与尺寸；
 * - 局部盒以中心为原点：x 向右宽、y 向上高（内容平面 XY）、z 为法线/厚度；
 * - rotationQuat 非空时优先于 rotationDeg，约定与 Transform3D/Quat 一致（Ry*Rx*Rz）；
 * - position 为盒中心（与 SceneObject3D/Scene3DMath 命中一致）。
 */
data class ArticlePlacement3D(
    val articleId: String,
    val position: Vec3 = Vec3.ZERO,
    val rotationDeg: Vec3 = Vec3.ZERO,
    val rotationQuat: Quat? = null,
    val width: Float = 360f,
    val height: Float = 800f,
    val depth: Float = 6f,
    val mode: ArticlePlacementMode = ArticlePlacementMode.VERTICAL,
    val layer: Int = 0,
    val visible: Boolean = true
) {
    val size: Size3D
        get() = Size3D(
            width.coerceAtLeast(0.0001f),
            height.coerceAtLeast(0.0001f),
            depth.coerceAtLeast(0.00001f)
        )

    /** 有效朝向（四元数优先；统一归一化保证命中/投影矩阵正确）。 */
    fun orientation(): Quat =
        (rotationQuat ?: Quat.fromEulerDeg(rotationDeg.x, rotationDeg.y, rotationDeg.z)).normalized()

    /** 文章内容平面法线（局部 +Z 的世界方向）。 */
    fun normal(): Vec3 = orientation().rotate(Vec3.UNIT_Z)

    /** 文章内容向上方向（局部 +Y 的世界方向）。 */
    fun contentUp(): Vec3 = orientation().rotate(Vec3.UNIT_Y)

    fun isLyingFlat(eps: Float = 0.01f): Boolean = abs(normal().y) >= 1f - eps

    /** 竖直只要求内容平面法线水平（平面内绕法线旋转 arbitrary rotation 仍算竖直）。 */
    fun isVertical(eps: Float = 0.01f): Boolean = abs(normal().y) <= eps

    fun toTransform3D(): Transform3D = Transform3D(
        position = position,
        rotationDeg = rotationDeg,
        scale = Vec3(1f, 1f, 1f),
        rotationQuat = orientation()
    )

    fun toSceneObject(): SceneObject3D = SceneObject3D(
        id = articleId,
        transform = toTransform3D(),
        size = size,
        layer = layer,
        visible = visible,
        kind = ArticlePlacements.KIND
    )

    /** 若文章已绑定 PageSpec，可复用 SceneUiPanel3D 承载其 3D 面板（kind 仍用 uiPanel）。 */
    fun toSceneUiPanel3D(
        pageSpec: UiPageSpec,
        pixelWidth: Int = 512,
        pixelHeight: Int = 512,
        hitRegions: List<SceneUiPanelHitRegion>? = null
    ): SceneUiPanel3D = SceneUiPanels.create(
        id = articleId,
        pageSpec = pageSpec,
        transform = toTransform3D(),
        width = width,
        height = height,
        thickness = depth,
        pixelWidth = pixelWidth,
        pixelHeight = pixelHeight,
        layer = layer,
        displayState = if (visible) SceneUiPanelDisplayState.VISIBLE else SceneUiPanelDisplayState.HIDDEN,
        hitRegions = hitRegions
    )
}

data class ArticlePlacementIssue(val severity: String, val path: String, val message: String) {
    val isError: Boolean get() = severity == "error"
}

data class ArticlePlacementHit(
    val articleId: String,
    val u: Float,
    val v: Float,
    val localPoint: Vec3,
    val worldPoint: Vec3,
    val distance: Float,
    val layer: Int
)

object ArticlePlacements {
    const val KIND = "article"

    /** 躺平姿态绕 X 的默认角度：局部 +Z 法线转到世界 +Y（内容面朝上）。 */
    const val FLOOR_ROTATION_X_DEG = -90f

    fun validate(placement: ArticlePlacement3D): List<ArticlePlacementIssue> {
        val out = ArrayList<ArticlePlacementIssue>()
        if (placement.articleId.isBlank()) out.add(ArticlePlacementIssue("error", "articleId", "articleId 不能为空"))
        if (!placement.position.x.isFinite() || !placement.position.y.isFinite() || !placement.position.z.isFinite()) {
            out.add(ArticlePlacementIssue("error", "position", "position 必须为有限数值"))
        }
        fun positive(v: Float): Boolean = v.isFinite() && v > 0f
        if (!positive(placement.width)) out.add(ArticlePlacementIssue("error", "width", "width 必须 > 0"))
        if (!positive(placement.height)) out.add(ArticlePlacementIssue("error", "height", "height 必须 > 0"))
        if (!positive(placement.depth)) out.add(ArticlePlacementIssue("error", "depth", "depth 必须 > 0"))
        placement.rotationQuat?.let { q ->
            val len = sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w)
            if (!len.isFinite() || len < 1e-6f) {
                out.add(ArticlePlacementIssue("error", "rotationQuat", "四元数长度非法"))
            } else if (abs(len - 1f) > 1e-3f) {
                out.add(ArticlePlacementIssue("warning", "rotationQuat", "四元数未归一化（使用时会归一化）"))
            }
        }
        when (placement.mode) {
            ArticlePlacementMode.FLOOR ->
                if (!placement.isLyingFlat()) out.add(ArticlePlacementIssue("error", "mode", "FLOOR 模式必须躺平（法线朝上下）"))
            ArticlePlacementMode.VERTICAL ->
                if (!placement.isVertical()) out.add(ArticlePlacementIssue("error", "mode", "VERTICAL 模式必须竖直（法线水平且内容朝上/下）"))
            ArticlePlacementMode.FREE -> {}
        }
        return out
    }

    /** 多楼层高度：floorY(base) + floorIndex * floorSpacing。 */
    fun floorY(floorIndex: Int, floorSpacing: Float, baseY: Float = 0f): Float =
        baseY + floorIndex * floorSpacing

    fun heightOffset(level: Int, spacing: Float): Float = level * spacing

    fun withHeightLevel(placement: ArticlePlacement3D, level: Int, spacing: Float): ArticlePlacement3D =
        placement.copy(position = placement.position + Vec3(0f, heightOffset(level, spacing), 0f))

    fun withHeightOffset(placement: ArticlePlacement3D, deltaY: Float): ArticlePlacement3D =
        placement.copy(position = placement.position + Vec3(0f, deltaY, 0f))

    /** 竖直站立：底边落在 floorY（再抬 elevation）；yaw 绕世界 Y，width/height 保持 2D 平面。 */
    fun vertical(
        articleId: String,
        x: Float = 0f,
        z: Float = 0f,
        floorY: Float = 0f,
        yawDeg: Float = 0f,
        width: Float = 360f,
        height: Float = 800f,
        depth: Float = 6f,
        elevation: Float = 0f,
        layer: Int = 0,
        visible: Boolean = true
    ): ArticlePlacement3D = ArticlePlacement3D(
        articleId = articleId,
        position = Vec3(x, floorY + height * 0.5f + elevation, z),
        rotationDeg = Vec3(0f, yawDeg, 0f),
        width = width, height = height, depth = depth,
        mode = ArticlePlacementMode.VERTICAL, layer = layer, visible = visible
    )

    /** 躺平贴地（内容面朝上）：底厚落在 floorY；yaw 绕世界 Y 在平面内旋转。 */
    fun flatOnFloor(
        articleId: String,
        x: Float = 0f,
        z: Float = 0f,
        floorY: Float = 0f,
        yawDeg: Float = 0f,
        width: Float = 360f,
        height: Float = 800f,
        depth: Float = 6f,
        elevation: Float = 0f,
        layer: Int = 0,
        visible: Boolean = true
    ): ArticlePlacement3D = ArticlePlacement3D(
        articleId = articleId,
        position = Vec3(x, floorY + depth * 0.5f + elevation, z),
        rotationDeg = Vec3(FLOOR_ROTATION_X_DEG, yawDeg, 0f),
        width = width, height = height, depth = depth,
        mode = ArticlePlacementMode.FLOOR, layer = layer, visible = visible
    )

    /** 任意角度自由摆位（显式给位置与欧拉或四元数）。 */
    fun free(
        articleId: String,
        position: Vec3,
        rotationDeg: Vec3 = Vec3.ZERO,
        rotationQuat: Quat? = null,
        width: Float = 360f,
        height: Float = 800f,
        depth: Float = 6f,
        layer: Int = 0,
        visible: Boolean = true
    ): ArticlePlacement3D = ArticlePlacement3D(
        articleId = articleId,
        position = position,
        rotationDeg = rotationDeg,
        rotationQuat = rotationQuat,
        width = width, height = height, depth = depth,
        mode = ArticlePlacementMode.FREE, layer = layer, visible = visible
    )

    /**
     * 2D SceneArticleBlock(x,y,rotationDeg,scale) → 初始 3D pose。
     * - VERTICAL：位置 (x,y,zBase)，绕 Z 保留 2D rotationDeg（再叠加 yawDeg 绕世界 Y）；
     * - FLOOR：位置 (x, floorY+depth/2, y)（2D y→世界 Z），rotationDeg 变为平面内 yaw；
     * - width/height 乘 |scaleX|/|scaleY|，layer 取 block.zIndex。
     */
    fun from2D(
        block: SceneArticleBlock,
        mode: ArticlePlacementMode = ArticlePlacementMode.VERTICAL,
        depth: Float = 6f,
        z: Float = 0f,
        floorY: Float = 0f,
        yawDeg: Float = 0f,
        layerOverride: Int? = null
    ): ArticlePlacement3D {
        val t = block.transform
        val w = block.width * abs(t.scaleX)
        val h = block.height * abs(t.scaleY)
        val layer = layerOverride ?: block.zIndex
        return when (mode) {
            ArticlePlacementMode.VERTICAL -> ArticlePlacement3D(
                articleId = block.articleId,
                position = Vec3(t.x, t.y, z),
                rotationDeg = Vec3(0f, yawDeg, t.rotationDeg),
                width = w, height = h, depth = depth,
                mode = ArticlePlacementMode.VERTICAL, layer = layer
            )
            ArticlePlacementMode.FLOOR -> ArticlePlacement3D(
                articleId = block.articleId,
                position = Vec3(t.x, floorY + depth * 0.5f, t.y),
                rotationDeg = Vec3(FLOOR_ROTATION_X_DEG, yawDeg + t.rotationDeg, 0f),
                width = w, height = h, depth = depth,
                mode = ArticlePlacementMode.FLOOR, layer = layer
            )
            ArticlePlacementMode.FREE -> ArticlePlacement3D(
                articleId = block.articleId,
                position = Vec3(t.x, t.y, z),
                rotationDeg = Vec3(0f, yawDeg, t.rotationDeg),
                width = w, height = h, depth = depth,
                mode = ArticlePlacementMode.FREE, layer = layer
            )
        }
    }

    fun sceneWithArticles(
        sceneId: String = "articles",
        articles: List<ArticlePlacement3D>,
        extraObjects: List<SceneObject3D> = emptyList(),
        camera: Camera3D = Camera3D()
    ): Scene3D = Scene3D(
        id = sceneId,
        objects = articles.map { it.toSceneObject() } + extraObjects,
        camera = camera
    )

    fun project(placement: ArticlePlacement3D, camera: Camera3D): ProjectedSceneObject? {
        if (!placement.visible) return null
        return Scene3DProjector.projectObject(placement.toSceneObject(), camera)
    }

    fun projectAll(
        articles: List<ArticlePlacement3D>,
        camera: Camera3D,
        cull: Boolean = true
    ): List<ProjectedSceneObject> =
        Scene3DProjector.projectObjects(
            articles.filter { it.visible }.map { it.toSceneObject() },
            camera,
            cull = cull
        )

    /** 文章局部坐标 → 内容面 UV（top-left 原点，夹 0..1）。 */
    fun localToUv(placement: ArticlePlacement3D, local: Vec3): Pair<Float, Float> {
        val size = placement.size
        val u = (local.x / size.width + 0.5f).coerceIn(0f, 1f)
        val v = (0.5f - local.y / size.height).coerceIn(0f, 1f)
        return u to v
    }

    /** 屏幕点 → 最近命中；最近对象不是文章时返回 null。 */
    fun hitTest(
        scene: Scene3D,
        articles: List<ArticlePlacement3D>,
        screenPoint: Vec2
    ): ArticlePlacementHit? {
        val hit = Scene3DMath.hitTestScreen(scene, screenPoint) ?: return null
        val obj = scene.objects.firstOrNull { it.id == hit.objectId } ?: return null
        if (obj.kind != KIND) return null
        val article = articles.firstOrNull { it.articleId == hit.objectId } ?: return null
        if (!article.visible) return null
        val (u, v) = localToUv(article, hit.localPoint)
        return ArticlePlacementHit(
            articleId = article.articleId,
            u = u, v = v,
            localPoint = hit.localPoint,
            worldPoint = hit.worldPoint,
            distance = hit.distance,
            layer = hit.layer
        )
    }

    fun hitTest(
        articles: List<ArticlePlacement3D>,
        camera: Camera3D,
        screenPoint: Vec2
    ): ArticlePlacementHit? =
        hitTest(sceneWithArticles("articles", articles, camera = camera), articles, screenPoint)
}
