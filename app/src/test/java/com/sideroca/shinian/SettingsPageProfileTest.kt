package com.sideroca.shinian

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 首页每页独立皮肤：旧全局数据迁移、每页视频取景互不影响。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsPageProfileTest {

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        // 清掉同一个 Robolectric 沙箱里其它测试可能留下的设置
        try {
            val f = Settings::class.java.getDeclaredField("sp")
            f.isAccessible = true
            (f.get(Settings) as? SharedPreferences)?.edit()?.clear()?.commit()
        } catch (_: Throwable) {
        }
        app.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        Settings.init(app)
    }

    @Test
    fun legacyPageProfileAndDynamicVideoMigratePerPage() {
        val app = RuntimeEnvironment.getApplication()
        Settings.setWall("page", DynamicWall.PAGE_VIDEO)
        Settings.setScrim("page", 33)
        Settings.setCardOpacity("page", 61)
        Settings.setWallPanPos(0.3f, "page")
        Settings.setDynPageCrop(0.2f, 0.7f, 2.2f)
        val legacyFile = DynamicWall.pageFile(app.filesDir, DynamicWall.PAGE_VIDEO, "page")
        legacyFile.writeBytes(byteArrayOf(1, 2, 3))
        try {
            Settings.ensurePageProfile(app, 7)
            val t7 = Settings.pageTarget(7)
            assertEquals("page:7", t7)
            assertEquals(DynamicWall.PAGE_VIDEO, Settings.wall(t7))
            assertEquals(33, Settings.scrim(t7))
            assertEquals(61, Settings.cardOpacity(t7))
            assertEquals(0.3f, Settings.wallPanPos(t7), 0.001f)
            assertEquals(0.2f, Settings.dynPageCropX(t7), 0.001f)
            assertEquals(0.7f, Settings.dynPageCropY(t7), 0.001f)
            assertEquals(2.2f, Settings.dynPageCropZ(t7), 0.001f)
            val targetFile = DynamicWall.pageFile(app.filesDir, DynamicWall.PAGE_VIDEO, t7)
            assertTrue("旧全局动态视频应迁移到 page:7", targetFile.exists())
            assertEquals(3L, targetFile.length())

            // 改第 7 页取景不影响旧全局和第 8 页
            Settings.setDynPageCrop(0.9f, 0.1f, 1.5f, t7)
            assertEquals(0.9f, Settings.dynPageCropX(t7), 0.001f)
            assertEquals(0.2f, Settings.dynPageCropX("page"), 0.001f)
            Settings.ensurePageProfile(app, 8)
            assertEquals(0.2f, Settings.dynPageCropX(Settings.pageTarget(8)), 0.001f)
        } finally {
            legacyFile.delete()
            for (id in listOf(7L, 8L)) {
                val t = Settings.pageTarget(id)
                DynamicWall.pageFile(app.filesDir, DynamicWall.PAGE_VIDEO, t).delete()
            }
        }
    }

    @Test
    fun wallPanInheritedByNewPageUntilUserPansIt() {
        val app = RuntimeEnvironment.getApplication()
        Settings.setWallPanPos(0.5f, "page", explicit = true)
        Settings.ensurePageProfile(app, 11)
        val t = Settings.pageTarget(11)
        assertEquals(false, Settings.wallPanExplicit(t))
        Settings.setWallPanPos(0.3f, t)
        assertEquals(true, Settings.wallPanExplicit(t))
        assertEquals(0.3f, Settings.wallPanPos(t), 0.001f)
    }

    @Test
    fun existingProfileGetsMissingCropMigrationWithoutOverwritingItsOwn() {
        val app = RuntimeEnvironment.getApplication()
        Settings.setDynPageCrop(0.25f, 0.75f, 2f)
        val t = Settings.pageTarget(3)
        // 模拟 v1.13.2 已经建过 wall_page:3，但没有每页取景 key
        Settings.setWall(t, "5")
        Settings.setDynPageCrop(0.8f, 0.4f, 1.2f, t)
        Settings.ensurePageProfile(app, 3)
        assertEquals("已有页面自己的取景不能被旧全局覆盖", 0.8f, Settings.dynPageCropX(t), 0.001f)
        assertEquals(0.25f, Settings.dynPageCropX("page"), 0.001f)
    }
}
