package com.sideroca.shinian.core.ui

import org.json.JSONArray
import org.json.JSONObject

/**
 * UiPack 持久化的最小存储接口（纯 JVM，不依赖 Android File）。
 * 文件名由 UiPackStore 常量给出，实现方只需按 name 读写文本/长度/复制。
 */
interface UiPackStorage {
    /** 文件不存在或为空时返回 null。 */
    fun readText(name: String): String?

    fun writeText(name: String, text: String)

    /** 文件不存在返回 0。 */
    fun length(name: String): Long

    fun copy(fromName: String, toName: String): Boolean
}

/**
 * UiPack 纯数据存储规则：pack JSON 编解码、20 步历史、backup/restore、reset、PageSpec 页面树存取。
 * 与原 UiControlRuntime 保持磁盘文件名/格式/行为一致；Android 文件实现见 ui/FileUiPackStore。
 */
object UiPackStore {
    const val PACK_FILE = "ui_pack.json"
    const val PACK_BACKUP_FILE = "ui_pack_backup.json"
    const val PACK_HISTORY_FILE = "ui_pack_history.json"
    const val HISTORY_LIMIT = 20

    fun encodePack(pack: UiPack): String = pack.toJson().toString()

    fun parsePack(raw: String?): UiPack {
        if (raw.isNullOrEmpty()) return UiPack()
        return try {
            UiPack.fromJson(JSONObject(raw))
        } catch (_: Throwable) {
            UiPack()
        }
    }

    fun loadPack(storage: UiPackStorage): UiPack {
        return try {
            parsePack(storage.readText(PACK_FILE))
        } catch (_: Throwable) {
            UiPack()
        }
    }

    fun savePack(storage: UiPackStorage, pack: UiPack) {
        try {
            storage.writeText(PACK_FILE, encodePack(pack))
        } catch (_: Throwable) {
        }
    }

    private fun historyJson(entries: List<String>): String = JSONArray().apply {
        for (s in entries) put(s)
    }.toString()

    fun loadHistory(storage: UiPackStorage): List<String> {
        val raw = try {
            storage.readText(PACK_HISTORY_FILE)
        } catch (_: Throwable) {
            null
        }
        if (raw.isNullOrEmpty()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) out.add(arr.optString(i, ""))
            out
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** 修改前备份上一份 pack 文本到历史（最多 20 步，相同文本去重），并刷新 backup 文件。 */
    fun backupPack(storage: UiPackStorage) {
        try {
            val text = storage.readText(PACK_FILE) ?: return
            if (text.isEmpty()) return
            val history = loadHistory(storage)
            if (history.isEmpty() || history.last() != text) {
                val next = (history + text).takeLast(HISTORY_LIMIT)
                storage.writeText(PACK_HISTORY_FILE, historyJson(next))
            }
            storage.copy(PACK_FILE, PACK_BACKUP_FILE)
        } catch (_: Throwable) {
        }
    }

    fun hasBackup(storage: UiPackStorage): Boolean {
        if (loadHistory(storage).isNotEmpty()) return true
        return try {
            storage.length(PACK_BACKUP_FILE) > 0L
        } catch (_: Throwable) {
            false
        }
    }

    fun restoreBackup(storage: UiPackStorage): Boolean {
        return try {
            val history = loadHistory(storage)
            if (history.isNotEmpty()) {
                val last = history.last()
                if (last.isNotBlank()) {
                    storage.writeText(PACK_FILE, last)
                    storage.writeText(PACK_HISTORY_FILE, historyJson(history.dropLast(1)))
                    return true
                }
            }
            if (storage.length(PACK_BACKUP_FILE) <= 0L) return false
            if (!storage.copy(PACK_BACKUP_FILE, PACK_FILE)) return false
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun exportPackJson(storage: UiPackStorage): String =
        try {
            loadPack(storage).toJson().toString(2)
        } catch (_: Throwable) {
            "{}"
        }

    fun importPackJson(storage: UiPackStorage, raw: String): Boolean {
        return try {
            val pack = UiPack.fromJson(JSONObject(raw))
            savePack(storage, pack)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun applyPack(storage: UiPackStorage, pack: UiPack) {
        savePack(storage, pack)
    }

    /** 增量合并导入 plain pack.json（字段级合并 overrides；先备份；无变化不写历史）。 */
    fun mergePackJson(storage: UiPackStorage, raw: String): Boolean {
        return try {
            val patch = UiPack.fromJson(JSONObject(raw))
            val base = loadPack(storage)
            val next = UiPackMutations.mergePack(base, patch)
            if (next == base) return false
            backupPack(storage)
            savePack(storage, next)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 补丁导入：带 patchVersion/remove* 的差分补丁走 UiPackPatch.applyTo（可删除条目/回滚）；
     * 普通 pack.json 走字段级增量合并。应用前备份，可撤销。
     */
    fun applyPatchJson(storage: UiPackStorage, raw: String): Boolean {
        return try {
            val o = JSONObject(raw)
            val base = loadPack(storage)
            val next = if (UiPackPatch.looksLikePatch(o)) {
                UiPackPatch.fromJson(o).applyTo(base)
            } else {
                UiPackMutations.mergePack(base, UiPack.fromJson(o))
            }
            if (next == base) return false
            backupPack(storage)
            savePack(storage, next)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun exportPatchJson(from: UiPack, to: UiPack): String =
        UiPackDiff.diff(from, to).toJson().toString(2)

    fun clearOverrides(storage: UiPackStorage) {
        savePack(storage, UiPack())
    }

    fun resetToDefault(storage: UiPackStorage) {
        try {
            backupPack(storage)
            savePack(storage, UiPack())
        } catch (_: Throwable) {
        }
    }

    fun hasOverrides(storage: UiPackStorage): Boolean = loadPack(storage).overrides.isNotEmpty()

    fun loadPageSpec(storage: UiPackStorage, page: String, default: UiPageSpec): UiPageSpec {
        return try {
            loadPack(storage).pages[page] ?: default
        } catch (_: Throwable) {
            default
        }
    }

    fun savePageSpec(storage: UiPackStorage, spec: UiPageSpec) {
        val pack = loadPack(storage)
        savePack(storage, pack.copy(pages = pack.pages + (spec.pageId to spec)))
    }

    fun resetPageSpec(storage: UiPackStorage, page: String) {
        val pack = loadPack(storage)
        if (!pack.pages.containsKey(page)) return
        savePack(storage, pack.copy(pages = pack.pages - page))
    }

    /** 只清某一页的控件覆盖/页面树；确实有变化才备份并写入，返回是否成功。 */
    fun resetPage(
        storage: UiPackStorage,
        page: String,
        controlIds: Collection<String>,
        prefixes: List<String>
    ): Boolean {
        return try {
            val pack = loadPack(storage)
            val next = UiPackMutations.withoutPage(pack, page, controlIds, prefixes)
            if (next == pack) return false
            backupPack(storage)
            savePack(storage, next)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
