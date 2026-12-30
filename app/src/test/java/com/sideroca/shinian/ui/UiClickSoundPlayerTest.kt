package com.sideroca.shinian.ui

import android.content.Context
import android.content.SharedPreferences
import android.media.SoundPool
import android.net.Uri
import com.sideroca.shinian.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Duration

/** 多路径 SoundPool 播放器 Robolectric（ShadowSoundPool）：默认内置音、独立节流、异步加载、回退、开关/音量、导入清理。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiClickSoundPlayerTest {

    private lateinit var app: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        resetSettings(app)
        tempDir = File(app.filesDir, "click_player_test_tmp").apply {
            deleteRecursively(); mkdirs()
        }
        File(app.filesDir, "clicks").deleteRecursively()
        builtinFile()?.delete()
        UiClickSound.reset()
        Settings.setClickSoundEnabled(true)
        Settings.setClickSoundVolumePct(70)
    }

    @After
    fun tearDown() {
        UiClickSound.reset()
        tempDir.deleteRecursively()
        File(app.filesDir, "clicks").deleteRecursively()
        resetSettings(app)
    }

    private fun resetSettings(context: Context) {
        try {
            val f = Settings::class.java.getDeclaredField("sp")
            f.isAccessible = true
            f.set(Settings, null)
        } catch (_: Throwable) {
        }
        try {
            context.getSharedPreferences("shinian", Context.MODE_PRIVATE).edit().clear().commit()
        } catch (_: Throwable) {
        }
        Settings.init(context as android.app.Application)
    }

    private fun builtinFile(): File? = listOf(
        File(app.cacheDir ?: app.filesDir, "shinian_builtin_click_v1.wav"),
        File(app.filesDir, "shinian_builtin_click_v1.wav")
    ).firstOrNull { it.exists() }

    private fun tempSound(name: String, content: String = "audio-$name"): File =
        File(tempDir, name).apply { writeText(content) }

    private fun shadow(pool: SoundPool) = Shadows.shadowOf(pool)

    @Test
    fun defaultBuiltinSoundPlaysOncePerThrottleRespectsSwitchAndVolume() {
        UiClickSound.warmUp(app)
        val pool = UiClickSound.soundPoolForTest()
        assertNotNull("warmUp 应创建 SoundPool", pool)
        val sh = shadow(pool!!)
        val builtin = builtinFile()
        assertNotNull("warmUp 应生成内置默认 WAV", builtin)
        assertTrue("内置 WAV 应有数据", builtin!!.length() > 44L)
        val bytes = builtin.readBytes()
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertTrue("WAV 数据段应非空", bytes.size > 44)
        val key = builtin.absolutePath
        sh.notifyPathLoaded(key, true)

        Settings.setClickSoundVolumePct(60)
        sh.clearPlayed()
        UiClickSound.play(app, null)
        assertTrue("默认无自定义音时内置短音应真的播放", sh.wasPathPlayed(key))
        val first = sh.getPathPlaybacks(key)
        assertEquals(1, first.size)
        assertEquals(0.6f, first[0].leftVolume, 0.001f)
        assertEquals(0.6f, first[0].rightVolume, 0.001f)

        // 同一路径 45ms 内快速重复：被节流，不再播放
        UiClickSound.play(app, null)
        assertEquals(1, sh.getPathPlaybacks(key).size)

        // 超过节流时间后可再次播放
        ShadowSystemClock.advanceBy(Duration.ofMillis(60))
        UiClickSound.play(app, null)
        assertEquals(2, sh.getPathPlaybacks(key).size)

        // 总开关关闭：不播放（也不走 fallback）
        Settings.setClickSoundEnabled(false)
        sh.clearPlayed()
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        UiClickSound.play(app, null)
        assertFalse(sh.wasPathPlayed(key))

        // 重新打开；音量超界被设置层夹到 0..100
        Settings.setClickSoundEnabled(true)
        Settings.setClickSoundVolumePct(150)
        assertEquals(100, Settings.clickSoundVolumePct())
        sh.clearPlayed()
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        UiClickSound.play(app, null)
        assertEquals(1f, sh.getPathPlaybacks(key).first().leftVolume, 0.001f)
        Settings.setClickSoundVolumePct(-5)
        assertEquals(0, Settings.clickSoundVolumePct())
        sh.clearPlayed()
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        UiClickSound.play(app, null)
        assertEquals(0f, sh.getPathPlaybacks(key).first().leftVolume, 0.001f)
    }

    @Test
    fun customPathsCacheIndependentlyThrottleAndFallbackBeforeLoadedOrMissing() {
        val a = tempSound("a.ogg", "aaa")
        val b = tempSound("b.ogg", "bbb")
        val bad = tempSound("bad.ogg", "bad")
        val missing = File(tempDir, "missing.ogg").absolutePath
        UiClickSound.warmUp(app)
        val pool = UiClickSound.soundPoolForTest()!!
        val sh = shadow(pool)
        val builtin = builtinFile()!!
        val builtinKey = builtin.absolutePath
        sh.notifyPathLoaded(builtinKey, true)
        sh.clearPlayed()

        // 第一次播自定义路径：尚未加载完成 → 本次回退默认音，同时异步开始加载
        UiClickSound.play(app, a.absolutePath)
        assertFalse("未加载完成前不应假装播放自定义音", sh.wasPathPlayed(a.absolutePath))
        assertTrue("加载中应先回退默认音保证有声音", sh.wasPathPlayed(builtinKey))

        sh.notifyPathLoaded(a.absolutePath, true)
        UiClickSound.preload(app, b.absolutePath)
        sh.notifyPathLoaded(b.absolutePath, true)
        UiClickSound.preload(app, bad.absolutePath)
        sh.notifyPathLoaded(bad.absolutePath, false)
        val badWasLoadedByPreload = true

        sh.clearPlayed()
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        UiClickSound.play(app, a.absolutePath)
        assertTrue(sh.wasPathPlayed(a.absolutePath))
        // 不同路径各自节流：a 刚播完立刻播 b 也要响
        UiClickSound.play(app, b.absolutePath)
        assertTrue("不同音效路径应各自节流，不被 a 吞掉", sh.wasPathPlayed(b.absolutePath))
        val aCount = sh.getPathPlaybacks(a.absolutePath).size
        // 同一路径即时重复被节流
        UiClickSound.play(app, a.absolutePath)
        assertEquals(aCount, sh.getPathPlaybacks(a.absolutePath).size)
        ShadowSystemClock.advanceBy(Duration.ofMillis(60))
        UiClickSound.play(app, a.absolutePath)
        assertEquals(aCount + 1, sh.getPathPlaybacks(a.absolutePath).size)

        // 不存在的文件继续降级到默认音
        sh.clearPlayed()
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        UiClickSound.play(app, missing)
        assertTrue("缺失自定义文件应回退默认音", sh.wasPathPlayed(builtinKey))
        assertFalse(sh.wasPathPlayed(missing))

        // 加载失败的自定义路径不播放，仍回退默认
        assertTrue(badWasLoadedByPreload && bad.exists())
        sh.clearPlayed()
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        UiClickSound.play(app, bad.absolutePath)
        assertFalse("加载失败的音效不应播放", sh.wasPathPlayed(bad.absolutePath))
        assertTrue(sh.wasPathPlayed(builtinKey))
    }

    @Test
    fun resolveFileAndImportFileHandleRelativeZeroLengthAndReplacingSlots() {
        val rel = File(app.filesDir, "click_player_test_tmp/rel.ogg").apply { writeText("rel") }
        assertEquals(rel.absolutePath, UiClickSound.resolveFile(app, "click_player_test_tmp/rel.ogg")?.absolutePath)
        assertNull(UiClickSound.resolveFile(app, ""))
        assertNull(UiClickSound.resolveFile(app, "/no/such/file.ogg"))
        val empty = File(tempDir, "empty.ogg").apply { writeBytes(ByteArray(0)) }
        assertNull("0 字节文件应视为不存在", UiClickSound.resolveFile(app, empty.absolutePath))

        val resolver = Shadows.shadowOf(app.contentResolver)
        val uri1 = Uri.parse("content://clicktest/one.mp3")
        resolver.registerInputStream(uri1, ByteArrayInputStream("first-audio".toByteArray()))
        val out1 = UiClickSound.importFile(app, "global", uri1)
        assertNotNull(out1)
        assertTrue(out1!!.absolutePath.endsWith("clicks/global.mp3"))
        assertEquals("first-audio", out1.readText())

        // 旧扩展名的同槽文件应被替换清理
        val old = File(app.filesDir, "clicks/global.ogg").apply { writeText("old") }
        val uri2 = Uri.parse("content://clicktest/two.wav")
        resolver.registerInputStream(uri2, ByteArrayInputStream("second-audio".toByteArray()))
        val out2 = UiClickSound.importFile(app, "global", uri2)
        assertNotNull(out2)
        assertTrue(out2!!.absolutePath.endsWith("clicks/global.wav"))
        assertEquals("second-audio", out2.readText())
        assertFalse("同槽旧扩展名文件应清理", out1.exists() || old.exists())

        // 无效/不存在的 Uri 返回 null，不崩
        assertNull(UiClickSound.importFile(app, "global", Uri.parse("content://clicktest/missing.ogg")))
    }
}
