package com.sideroca.shinian.ui

import com.sideroca.shinian.core.ui.UiPackStorage
import java.io.File

/** Android 文件适配：按原 ui_pack.json / ui_pack_backup.json / ui_pack_history.json 读写 filesDir。 */
class FileUiPackStore(private val dir: File) : UiPackStorage {
    fun file(name: String): File = File(dir, name)

    override fun readText(name: String): String? {
        val f = file(name)
        if (!f.exists() || f.length() <= 0L) return null
        return f.readText()
    }

    override fun writeText(name: String, text: String) {
        file(name).writeText(text)
    }

    override fun length(name: String): Long {
        val f = file(name)
        return if (f.exists()) f.length() else 0L
    }

    override fun copy(fromName: String, toName: String): Boolean {
        val from = file(fromName)
        if (!from.exists() || from.length() <= 0L) return false
        from.copyTo(file(toName), overwrite = true)
        return true
    }
}
