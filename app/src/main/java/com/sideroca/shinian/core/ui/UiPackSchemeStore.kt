package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject

/** 一套命名的界面方案（完整 UiPack 快照：覆盖/页面/主题/壁纸/音频/批量规则）。 */
data class UiPackScheme(
    val id: String,
    val name: String,
    val updatedAt: Long = 0L,
    val pack: UiPack = UiPack()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("updatedAt", updatedAt)
        put("pack", pack.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): UiPackScheme? {
            if (o == null) return null
            val id = o.optString("id", "").ifBlank { o.optString("name", "") }
            val name = o.optString("name", "")
            if (id.isBlank() && name.isBlank()) return null
            return UiPackScheme(
                id = id,
                name = name.ifBlank { id },
                updatedAt = o.optLong("updatedAt", 0L),
                pack = UiPack.fromJson(o.optJSONObject("pack") ?: JSONObject())
            )
        }
    }
}

/**
 * 多套界面方案的纯数据存储（UiPackStorage 抽象；Android 用 filesDir，测试用内存）。
 * 与 UiPackStore 的历史备份互补：历史是 20 步自动快照，这里是用户命名方案，可切换/重命名/删除。
 */
object UiPackSchemeStore {
    const val FILE = "ui_schemes.json"
    const val LIMIT = 40

    private fun loadList(storage: UiPackStorage): MutableList<UiPackScheme> {
        val raw = try { storage.readText(FILE) } catch (_: Throwable) { null }
        if (raw.isNullOrEmpty()) return ArrayList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<UiPackScheme>()
            for (i in 0 until arr.length()) {
                UiPackScheme.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
            }
            out
        } catch (_: Throwable) {
            ArrayList()
        }
    }

    private fun saveList(storage: UiPackStorage, list: List<UiPackScheme>) {
        val arr = JSONArray()
        for (s in list.take(LIMIT)) arr.put(s.toJson())
        storage.writeText(FILE, arr.toString())
    }

    fun list(storage: UiPackStorage): List<UiPackScheme> = loadList(storage)

    fun find(storage: UiPackStorage, id: String): UiPackScheme? =
        loadList(storage).firstOrNull { it.id == id }

    fun findByName(storage: UiPackStorage, name: String): UiPackScheme? {
        val n = name.trim()
        if (n.isEmpty()) return null
        return loadList(storage).firstOrNull { it.name == n }
    }

    /**
     * 保存/覆盖方案：id 非空且存在 → 更新该方案；否则同名覆盖（保留 id）；否则新建（id = 时间戳/序号+名称）。
     * 返回保存后的方案；名称空返回 null。
     */
    fun save(
        storage: UiPackStorage,
        name: String,
        pack: UiPack,
        nowMs: Long = System.currentTimeMillis(),
        id: String = ""
    ): UiPackScheme? {
        val n = name.trim()
        if (n.isEmpty()) return null
        val list = loadList(storage)
        var index = -1
        if (id.isNotBlank()) index = list.indexOfFirst { it.id == id }
        if (index < 0) index = list.indexOfFirst { it.name == n }
        val targetId = when {
            index >= 0 -> list[index].id
            id.isNotBlank() -> id
            else -> uniqueId(list, n, nowMs)
        }
        val scheme = UiPackScheme(id = targetId, name = n, updatedAt = nowMs, pack = pack)
        if (index >= 0) list[index] = scheme else list.add(0, scheme)
        while (list.size > LIMIT) list.removeAt(list.size - 1)
        saveList(storage, list)
        return scheme
    }

    private fun uniqueId(list: List<UiPackScheme>, name: String, nowMs: Long): String {
        val base = "s_${nowMs}_" + name.hashCode().toUInt().toString(16)
        var id = base
        var n = 1
        while (list.any { it.id == id }) id = "${base}_${n++}"
        return id
    }

    fun rename(storage: UiPackStorage, id: String, newName: String): Boolean {
        val n = newName.trim()
        if (n.isEmpty()) return false
        val list = loadList(storage)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return false
        if (list.any { it.id != id && it.name == n }) return false
        list[idx] = list[idx].copy(name = n)
        saveList(storage, list)
        return true
    }

    fun delete(storage: UiPackStorage, id: String): Boolean {
        val list = loadList(storage)
        val removed = list.removeAll { it.id == id }
        if (removed) saveList(storage, list)
        return removed
    }

    fun clear(storage: UiPackStorage) {
        storage.writeText(FILE, "[]")
    }

    fun summaryLine(s: UiPackScheme): String {
        val parts = ArrayList<String>()
        if (s.pack.overrides.isNotEmpty()) parts.add("控件 ${s.pack.overrides.size}")
        if (s.pack.pages.isNotEmpty()) parts.add("页面 ${s.pack.pages.size}")
        if (s.pack.theme != null) parts.add("主题")
        if (s.pack.wallpapers.isNotEmpty()) parts.add("壁纸 ${s.pack.wallpapers.size}")
        if (s.pack.audio.isNotEmpty()) parts.add("音频 ${s.pack.audio.size}")
        return if (parts.isEmpty()) "空方案" else parts.joinToString(" · ")
    }
}
