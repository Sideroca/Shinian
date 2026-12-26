package com.sideroca.shinian

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 笔记卡片封面：默认跟随内部视频；独立封面优先；清除独立封面后恢复内部视频。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoverFollowTest {

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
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
    fun followInternalVideoAndIndependentCoverPriority() {
        val app = RuntimeEnvironment.getApplication()
        val dir = app.filesDir
        val id = 99L
        val noteFile = DynamicWall.noteFile(dir, DynamicWall.PAGE_VIDEO, id)
        val coverFile = DynamicWall.coverFile(dir, DynamicWall.PAGE_VIDEO, id)
        noteFile.writeBytes(byteArrayOf(1, 2, 3))
        coverFile.writeBytes(byteArrayOf(4, 5))
        try {
            // 默认（coverWall 为空）跟随笔记内部视频
            assertEquals(
                noteFile to "video",
                DynamicWall.cardSource(dir, id, DynamicWall.PAGE_VIDEO, "")
            )
            // 设置独立封面视频后优先使用独立封面
            Settings.setNoteCoverWall(id, DynamicWall.PAGE_VIDEO)
            assertEquals(
                coverFile to "video",
                DynamicWall.cardSource(dir, id, DynamicWall.PAGE_VIDEO, Settings.noteCoverWall(id))
            )
            // 清除独立封面（恢复跟随）后重新用内部视频
            Settings.setNoteCoverWall(id, "")
            assertEquals("", Settings.noteCoverWall(id))
            assertEquals(
                noteFile to "video",
                DynamicWall.cardSource(dir, id, DynamicWall.PAGE_VIDEO, Settings.noteCoverWall(id))
            )
        } finally {
            noteFile.delete()
            coverFile.delete()
        }
    }
}
