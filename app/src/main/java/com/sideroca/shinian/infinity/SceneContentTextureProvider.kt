package com.sideroca.shinian.infinity

import android.graphics.Bitmap
import com.sideroca.shinian.core.scene3d.SceneTextTextureSpec
import com.sideroca.shinian.ui.TextTextureService

/** GL 后端的 contentKey → 纹理供给（不关心纹理从哪来）。 */
fun interface SceneContentTextureProvider {
    fun textureFor(contentKey: String): Bitmap?
}

/** TextTextureService adapter：contentKey → SceneTextTextureSpec → 缓存的 Bitmap。 */
class TextTextureServiceProvider(
    private val service: TextTextureService,
    private val specResolver: (String) -> SceneTextTextureSpec?
) : SceneContentTextureProvider {
    override fun textureFor(contentKey: String): Bitmap? {
        val spec = specResolver(contentKey) ?: return null
        return service.getOrRender(spec).bitmap
    }
}
