package com.sideroca.shinian.ui

import android.content.Context
import com.sideroca.shinian.core.ui.UiPackScheme
import com.sideroca.shinian.core.ui.UiPackSchemeStore

/** Android 侧界面方案桥：保存/应用/重命名/删除命名 UiPack 方案（含主题/壁纸/音频应用）。 */
object UiPackSchemeBridge {
    private fun storage(ctx: Context) = FileUiPackStore(ctx.filesDir)

    fun list(ctx: Context): List<UiPackScheme> = UiPackSchemeStore.list(storage(ctx))

    fun saveCurrent(ctx: Context, name: String): UiPackScheme? {
        val base = try { UiControlRuntime.loadPack(ctx) } catch (_: Throwable) { null } ?: return null
        val full = try { UiThemePackBridge.withCurrentTheme(ctx, base) } catch (_: Throwable) { base }
        return UiPackSchemeStore.save(storage(ctx), name, full)
    }

    fun apply(ctx: Context, id: String): Boolean {
        val scheme = UiPackSchemeStore.find(storage(ctx), id) ?: return false
        try { UiControlRuntime.backupPack(ctx) } catch (_: Throwable) {}
        UiControlRuntime.savePack(ctx, scheme.pack)
        try { scheme.pack.theme?.let { UiThemePackBridge.applyTheme(ctx, it) } } catch (_: Throwable) {}
        try { if (scheme.pack.wallpapers.isNotEmpty()) UiThemeWallpapers.apply(ctx, scheme.pack) } catch (_: Throwable) {}
        try { if (scheme.pack.audio.isNotEmpty()) UiThemeAudio.apply(ctx, scheme.pack) } catch (_: Throwable) {}
        try { UiClickSound.reset() } catch (_: Throwable) {}
        return true
    }

    fun rename(ctx: Context, id: String, newName: String): Boolean =
        UiPackSchemeStore.rename(storage(ctx), id, newName)

    fun delete(ctx: Context, id: String): Boolean =
        UiPackSchemeStore.delete(storage(ctx), id)
}
