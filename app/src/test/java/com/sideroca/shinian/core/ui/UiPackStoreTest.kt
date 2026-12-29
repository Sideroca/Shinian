package com.sideroca.shinian.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiPackStoreTest {

    private class MemStorage : UiPackStorage {
        val files = LinkedHashMap<String, String>()
        override fun readText(name: String): String? = files[name]?.takeIf { it.isNotEmpty() }
        override fun writeText(name: String, text: String) { files[name] = text }
        override fun length(name: String): Long = files[name]?.toByteArray(Charsets.UTF_8)?.size?.toLong() ?: 0L
        override fun copy(fromName: String, toName: String): Boolean {
            val t = files[fromName]
            if (t.isNullOrEmpty()) return false
            files[toName] = t
            return true
        }
    }

    @Test
    fun packRoundTripKeepsFileNameFormatAndInvalidFallback() {
        val store = MemStorage()
        assertEquals(UiPack(), UiPackStore.loadPack(store))
        val pack = UiPack(
            name = "主题",
            baseThemeId = "p1",
            overrides = mapOf("home.search" to UiControlOverride(controlId = "home.search"))
        )
        UiPackStore.savePack(store, pack)
        assertTrue(store.files.containsKey("ui_pack.json"))
        assertEquals(UiPackStore.encodePack(pack), store.files["ui_pack.json"])
        assertEquals(pack, UiPackStore.loadPack(store))

        store.files["ui_pack.json"] = "{broken"
        assertEquals(UiPack(), UiPackStore.loadPack(store))
        store.files["ui_pack.json"] = ""
        assertNull(store.readText("ui_pack.json"))
        assertEquals(UiPack(), UiPackStore.loadPack(store))
    }

    @Test
    fun historyDedupesLimitsTo20AndRestoreFallsBackToBackup() {
        val store = MemStorage()
        assertFalse(UiPackStore.hasBackup(store))

        val p0 = UiPack(name = "p0")
        UiPackStore.savePack(store, p0)
        UiPackStore.backupPack(store)
        assertEquals(listOf(UiPackStore.encodePack(p0)), UiPackStore.loadHistory(store))
        UiPackStore.backupPack(store) // 相同文本去重
        assertEquals(1, UiPackStore.loadHistory(store).size)
        assertTrue(UiPackStore.hasBackup(store))

        val p1 = UiPack(name = "p1")
        UiPackStore.savePack(store, p1)
        UiPackStore.backupPack(store)
        assertEquals(2, UiPackStore.loadHistory(store).size)
        assertEquals(UiPackStore.encodePack(p1), store.files["ui_pack_backup.json"])

        assertTrue(UiPackStore.restoreBackup(store))
        assertEquals(p1, UiPackStore.loadPack(store))
        assertEquals(listOf(UiPackStore.encodePack(p0)), UiPackStore.loadHistory(store))
        assertTrue(UiPackStore.restoreBackup(store))
        assertEquals(p0, UiPackStore.loadPack(store))
        assertTrue(UiPackStore.loadHistory(store).isEmpty())
        // 历史用完后回退到 backup 文件（仍是最后一次 backup 的 p1，与原行为一致）
        assertTrue(UiPackStore.restoreBackup(store))
        assertEquals(p1, UiPackStore.loadPack(store))

        val limitStore = MemStorage()
        for (i in 0 until 25) {
            UiPackStore.savePack(limitStore, UiPack(name = "p$i"))
            UiPackStore.backupPack(limitStore)
        }
        val history = UiPackStore.loadHistory(limitStore)
        assertEquals(UiPackStore.HISTORY_LIMIT, history.size)
        assertEquals("p5", UiPackStore.parsePack(history.first()).name)
        assertEquals("p24", UiPackStore.parsePack(history.last()).name)

        val backupOnly = MemStorage()
        backupOnly.files[UiPackStore.PACK_BACKUP_FILE] = UiPackStore.encodePack(UiPack(name = "bk"))
        assertTrue(UiPackStore.hasBackup(backupOnly))
        assertTrue(UiPackStore.restoreBackup(backupOnly))
        assertEquals("bk", UiPackStore.loadPack(backupOnly).name)
    }

    @Test
    fun resetPageResetPageSpecAndImportExportJson() {
        val lookSpec = UiPageSpec(pageId = "look", title = "L", root = UiNode.Text(id = "t", text = "hi"))
        val pack = UiPack(
            name = "base",
            overrides = mapOf(
                "home.search" to UiControlOverride(controlId = "home.search"),
                "home.tidy" to UiControlOverride(controlId = "home.tidy"),
                "note.undo" to UiControlOverride(controlId = "note.undo")
            ),
            pages = mapOf("look" to lookSpec)
        )
        val store = MemStorage()
        UiPackStore.savePack(store, pack)
        assertTrue(UiPackStore.hasOverrides(store))

        assertTrue(UiPackStore.resetPage(store, "home", listOf("home.search"), listOf("home.")))
        val afterReset = UiPackStore.loadPack(store)
        assertEquals(setOf("note.undo"), afterReset.overrides.keys)
        assertTrue(afterReset.pages.containsKey("look"))
        assertEquals(1, UiPackStore.loadHistory(store).size)

        // 没有需要清理的内容时不产生历史
        assertFalse(UiPackStore.resetPage(store, "home", listOf("home.search"), listOf("home.")))
        assertEquals(1, UiPackStore.loadHistory(store).size)

        UiPackStore.resetPageSpec(store, "look")
        assertFalse(UiPackStore.loadPack(store).pages.containsKey("look"))
        UiPackStore.resetPageSpec(store, "look")
        assertEquals(lookSpec, UiPackStore.loadPageSpec(store, "look", lookSpec))
        UiPackStore.savePageSpec(store, lookSpec)
        assertEquals(lookSpec, UiPackStore.loadPageSpec(store, "look", UiPageSpec(pageId = "x")))
        val exported = UiPackStore.exportPackJson(store)
        assertEquals(UiPackStore.loadPack(store), UiPackStore.parsePack(exported))

        val beforeBadImport = UiPackStore.loadPack(store)
        assertFalse(UiPackStore.importPackJson(store, "not-json"))
        assertEquals(beforeBadImport, UiPackStore.loadPack(store))
        assertTrue(UiPackStore.importPackJson(store, UiPack(name = "imported").toJson().toString()))
        assertEquals("imported", UiPackStore.loadPack(store).name)

        UiPackStore.resetToDefault(store)
        assertEquals(UiPack(), UiPackStore.loadPack(store))
        assertTrue(UiPackStore.loadHistory(store).isNotEmpty())
        assertFalse(UiPackStore.hasOverrides(store))
    }
}
