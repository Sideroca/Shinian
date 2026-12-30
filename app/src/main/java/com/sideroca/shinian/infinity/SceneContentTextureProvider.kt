package com.sideroca.shinian.infinity

import android.graphics.Bitmap
import com.sideroca.shinian.core.scene3d.SceneDirtyRect
import com.sideroca.shinian.core.scene3d.SceneTextTextureSpec
import com.sideroca.shinian.ui.TextTextureService

/** GL 后端拿到的一帧纹理快照：key 变 = 全量重传；key 不变 + dirtyRect != null = 只重传脏区。 */
data class SceneContentTextureFrame(
    val textureKey: String,
    val bitmap: Bitmap,
    val dirtyRect: SceneDirtyRect? = null
)

/** GL 后端的 contentKey → 纹理供给（不关心纹理从哪来）。 */
fun interface SceneContentTextureProvider {
    fun frameFor(contentKey: String): SceneContentTextureFrame?
}

/**
 * TextTextureService adapter：contentKey → SceneTextTextureSpec → service.update()。
 * 用 update() 拿到 dirtyRect（key 不变时只重传脏区；新内容/尺寸变 = dirtyRect 整张）。
 */
class TextTextureServiceProvider(
    private val service: TextTextureService,
    private val specResolver: (String) -> SceneTextTextureSpec?
) : SceneContentTextureProvider {
    override fun frameFor(contentKey: String): SceneContentTextureFrame? {
        val spec = specResolver(contentKey) ?: return null
        val e = service.update(spec)
        return SceneContentTextureFrame(e.key, e.bitmap, e.dirtyRect)
    }
}
