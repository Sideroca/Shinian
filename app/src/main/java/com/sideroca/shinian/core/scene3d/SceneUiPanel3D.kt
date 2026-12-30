package com.sideroca.shinian.core.scene3d

import com.sideroca.shinian.core.ui.UiPageSpec
import com.sideroca.shinian.core.ui.UiPageSpecCatalog
import com.sideroca.shinian.core.ui.UiPageValidator

/** 3D 面板显示状态：VISIBLE 正常投影；HIDDEN 隐藏；EXTRACTED 被抽出写画（原场景不画、其余对象照常）。 */
enum class SceneUiPanelDisplayState { VISIBLE, HIDDEN, EXTRACTED }

/** 面板内交互热区（归一化 UV，top-left 原点；u∈[0,1] 右，v∈[0,1] 下）。 */
data class SceneUiPanelHitRegion(
    val controlId: String,
    val actionId: String = "",
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
    val label: String = ""
) {
    fun sanitized(): SceneUiPanelHitRegion = SceneUiPanelHitRegion(
        controlId = controlId,
        actionId = actionId,
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f),
        label = label
    )

    fun contains(u: Float, v: Float): Boolean {
        val s = sanitized()
        return u >= s.left && u <= s.right && v >= s.top && v <= s.bottom
    }

    fun isValid(): Boolean =
        left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            left >= 0f && top >= 0f && right <= 1f && bottom <= 1f &&
            right > left && bottom > top
}

/** 3D UI 面板：把 UiPageSpec 绑定到场景中的一个扁平盒（kind="uiPanel"）。 */
data class SceneUiPanel3D(
    val id: String,
    val pageSpec: UiPageSpec,
    val transform: Transform3D = Transform3D(),
    val width: Float = 1f,
    val height: Float = 1f,
    val thickness: Float = 0.04f,
    /** 面板内部纹理分辨率（contentKey 的一部分）。 */
    val pixelWidth: Int = 512,
    val pixelHeight: Int = 512,
    val layer: Int = 0,
    val displayState: SceneUiPanelDisplayState = SceneUiPanelDisplayState.VISIBLE,
    val opacity: Float = 1f,
    val revision: Int = 0,
    val hitRegions: List<SceneUiPanelHitRegion> = emptyList()
) {
    val pageId: String get() = pageSpec.pageId
    val visibleInScene: Boolean get() = displayState == SceneUiPanelDisplayState.VISIBLE
    val size: Size3D
        get() = Size3D(
            width.coerceAtLeast(0.0001f),
            height.coerceAtLeast(0.0001f),
            thickness.coerceAtLeast(0.00001f)
        )
    val contentKey: String get() = SceneUiPanels.contentKey(this)
}

data class SceneUiPanelIssue(val severity: String, val path: String, val message: String) {
    val isError: Boolean get() = severity == "error"
}

data class SceneUiPanelProjection(
    val panelId: String,
    val pageId: String,
    val contentKey: String,
    val projected: ProjectedSceneObject,
    /** 前面板四角屏幕坐标（左上/右上/右下/左下，UV 顺序）；不可见角落省略。 */
    val screenCorners: List<Vec2>
)

data class SceneUiPanelHit(
    val panelId: String,
    val pageId: String,
    val controlId: String?,
    val actionId: String?,
    val region: SceneUiPanelHitRegion?,
    val u: Float,
    val v: Float,
    val localPoint: Vec3,
    val worldPoint: Vec3,
    val distance: Float
)

/**
 * 3D UI 面板纯 JVM 工具：创建/校验/contentKey/SceneObject 投影/SceneFrameBuilder 内容 key/UV 命中草稿。
 * 不依赖 Android/GL，不改 SceneRenderer 签名；面板作为普通 SceneObject3D(kind="uiPanel") 参与投影。
 */
object SceneUiPanels {
    const val KIND = "uiPanel"

    fun create(
        id: String,
        pageSpec: UiPageSpec,
        transform: Transform3D = Transform3D(),
        width: Float = 1f,
        height: Float = 1f,
        thickness: Float = 0.04f,
        pixelWidth: Int = 512,
        pixelHeight: Int = 512,
        layer: Int = 0,
        displayState: SceneUiPanelDisplayState = SceneUiPanelDisplayState.VISIBLE,
        opacity: Float = 1f,
        revision: Int = 0,
        hitRegions: List<SceneUiPanelHitRegion>? = null
    ): SceneUiPanel3D = SceneUiPanel3D(
        id = id,
        pageSpec = pageSpec,
        transform = transform,
        width = width,
        height = height,
        thickness = thickness,
        pixelWidth = pixelWidth,
        pixelHeight = pixelHeight,
        layer = layer,
        displayState = displayState,
        opacity = opacity,
        revision = revision,
        hitRegions = hitRegions ?: draftHitRegions(pageSpec)
    )

    /** 从 PageSpec 可登记控件生成纵向均分的热区草稿（真实布局由渲染层回填）。 */
    fun draftHitRegions(pageSpec: UiPageSpec): List<SceneUiPanelHitRegion> {
        val descriptors = UiPageSpecCatalog.descriptors(pageSpec.pageId, pageSpec)
        if (descriptors.isEmpty()) return emptyList()
        val h = 1f / descriptors.size
        return descriptors.mapIndexed { i, d ->
            SceneUiPanelHitRegion(
                controlId = d.controlId,
                actionId = d.actionId,
                left = 0f,
                top = i * h,
                right = 1f,
                bottom = (i + 1) * h,
                label = d.displayName
            )
        }
    }

    fun validate(panel: SceneUiPanel3D): List<SceneUiPanelIssue> {
        val out = ArrayList<SceneUiPanelIssue>()
        if (panel.id.isBlank()) out.add(SceneUiPanelIssue("error", "id", "面板 id 不能为空"))
        if (panel.pageSpec.pageId.isBlank()) out.add(SceneUiPanelIssue("error", "pageSpec.pageId", "PageSpec pageId 不能为空"))
        fun finitePositive(v: Float): Boolean = v.isFinite() && v > 0f
        if (!finitePositive(panel.width)) out.add(SceneUiPanelIssue("error", "width", "width 必须 > 0 且有限"))
        if (!finitePositive(panel.height)) out.add(SceneUiPanelIssue("error", "height", "height 必须 > 0 且有限"))
        if (!finitePositive(panel.thickness)) out.add(SceneUiPanelIssue("error", "thickness", "thickness 必须 > 0 且有限"))
        if (panel.pixelWidth <= 0) out.add(SceneUiPanelIssue("error", "pixelWidth", "pixelWidth 必须 > 0"))
        if (panel.pixelHeight <= 0) out.add(SceneUiPanelIssue("error", "pixelHeight", "pixelHeight 必须 > 0"))
        if (!panel.opacity.isFinite() || panel.opacity < 0f || panel.opacity > 1f) {
            out.add(SceneUiPanelIssue("warning", "opacity", "opacity 建议在 0..1"))
        }
        panel.hitRegions.forEachIndexed { i, r ->
            if (!r.isValid()) out.add(SceneUiPanelIssue("error", "hitRegions[$i]", "热区需在 0..1 且 right>left,bottom>top"))
            if (r.controlId.isBlank()) out.add(SceneUiPanelIssue("warning", "hitRegions[$i].controlId", "controlId 为空"))
        }
        for (issue in UiPageValidator.validate(panel.pageSpec)) {
            out.add(SceneUiPanelIssue(
                severity = if (issue.severity == "error") "error" else "warning",
                path = "pageSpec.${issue.path}",
                message = issue.message
            ))
        }
        return out
    }

    fun contentKey(panel: SceneUiPanel3D): String {
        val specHash = Integer.toHexString(panel.pageSpec.hashCode())
        return "uiPanel|${panel.id}|${panel.pageSpec.pageId}|v${panel.pageSpec.version}|" +
            "${panel.pixelWidth}x${panel.pixelHeight}|$specHash|r${panel.revision}"
    }

    fun toSceneObject(panel: SceneUiPanel3D): SceneObject3D = SceneObject3D(
        id = panel.id,
        transform = panel.transform,
        size = panel.size,
        layer = panel.layer,
        visible = panel.visibleInScene,
        kind = KIND
    )

    fun sceneWithPanels(
        sceneId: String = "ui",
        panels: List<SceneUiPanel3D>,
        extraObjects: List<SceneObject3D> = emptyList(),
        camera: Camera3D = Camera3D()
    ): Scene3D = Scene3D(
        id = sceneId,
        objects = panels.map { toSceneObject(it) } + extraObjects,
        camera = camera
    )

    /** 供 SceneFrameBuilder3D.contentKeyProvider 使用：按 objectId 返回面板 contentKey。 */
    fun contentKeyProvider(panels: List<SceneUiPanel3D>): (SceneObject3D) -> String {
        val byId = panels.associateBy { it.id }
        return { obj ->
            if (obj.kind == KIND) byId[obj.id]?.contentKey ?: "" else ""
        }
    }

    fun projectPanel(panel: SceneUiPanel3D, camera: Camera3D): SceneUiPanelProjection? {
        if (!panel.visibleInScene) return null
        val obj = toSceneObject(panel)
        val projected = Scene3DProjector.projectObject(obj, camera) ?: return null
        val corners = ArrayList<Vec2>(4)
        val c = panelCornersUv
        for ((u, v) in c) {
            projectUv(panel, camera, u, v)?.let { corners.add(it.screen) }
        }
        return SceneUiPanelProjection(
            panelId = panel.id,
            pageId = panel.pageId,
            contentKey = panel.contentKey,
            projected = projected,
            screenCorners = corners
        )
    }

    /** 批量投影面板（可见的，远→近）。 */
    fun projectAll(
        panels: List<SceneUiPanel3D>,
        camera: Camera3D,
        cull: Boolean = true
    ): List<SceneUiPanelProjection> {
        return panels.filter { it.visibleInScene && (!cull || Scene3DProjector.isInFrustum(toSceneObject(it), camera)) }
            .mapNotNull { projectPanel(it, camera) }
            .sortedWith(compareByDescending<SceneUiPanelProjection> { it.projected.viewDepth }
                .thenBy { it.projected.layer }
                .thenBy { it.panelId })
    }

    private val panelCornersUv = listOf(
        0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f
    )

    /** 面板 UV（top-left 原点）→ 局部坐标（前面板 z=thickness/2；y 向上与场景盒一致）。 */
    fun uvToLocal(panel: SceneUiPanel3D, u: Float, v: Float): Vec3 {
        val size = panel.size
        return Vec3(
            (u.coerceIn(0f, 1f) - 0.5f) * size.width,
            (0.5f - v.coerceIn(0f, 1f)) * size.height,
            size.depth * 0.5f
        )
    }

    fun uvToWorld(panel: SceneUiPanel3D, u: Float, v: Float): Vec3 =
        panel.transform.localToWorld().mapPoint(uvToLocal(panel, u, v))

    fun projectUv(panel: SceneUiPanel3D, camera: Camera3D, u: Float, v: Float): ProjectedPoint? =
        camera.project(uvToWorld(panel, u, v))

    /** 局部坐标 → UV（top-left 原点）；结果夹在 0..1。 */
    fun localToUv(panel: SceneUiPanel3D, local: Vec3): Pair<Float, Float> {
        val size = panel.size
        val u = (local.x / size.width + 0.5f).coerceIn(0f, 1f)
        val v = (0.5f - local.y / size.height).coerceIn(0f, 1f)
        return u to v
    }

    fun hitRegionAt(panel: SceneUiPanel3D, u: Float, v: Float): SceneUiPanelHitRegion? =
        panel.hitRegions.firstOrNull { it.contains(u, v) }

    /** 屏幕点 → 场景命中 → UI 面板 UV/热区草稿。最近命中的不是 uiPanel 时返回 null。 */
    fun hitTest(
        scene: Scene3D,
        panels: List<SceneUiPanel3D>,
        screenPoint: Vec2
    ): SceneUiPanelHit? {
        val hit = Scene3DMath.hitTestScreen(scene, screenPoint) ?: return null
        val obj = scene.objects.firstOrNull { it.id == hit.objectId } ?: return null
        if (obj.kind != KIND) return null
        val panel = panels.firstOrNull { it.id == hit.objectId } ?: return null
        if (!panel.visibleInScene) return null
        val (u, v) = localToUv(panel, hit.localPoint)
        val region = hitRegionAt(panel, u, v)
        return SceneUiPanelHit(
            panelId = panel.id,
            pageId = panel.pageId,
            controlId = region?.controlId,
            actionId = region?.actionId,
            region = region,
            u = u,
            v = v,
            localPoint = hit.localPoint,
            worldPoint = hit.worldPoint,
            distance = hit.distance
        )
    }

    fun hitTest(panels: List<SceneUiPanel3D>, camera: Camera3D, screenPoint: Vec2): SceneUiPanelHit? =
        hitTest(sceneWithPanels("ui", panels, camera = camera), panels, screenPoint)
}
