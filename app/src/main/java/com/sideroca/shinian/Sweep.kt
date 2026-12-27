package com.sideroca.shinian

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 孤儿图片清理（垃圾回收）。
 *
 * 背景：编辑器插入的图片存成 `filesDir/image_*.jpg`，正文里的引用只是一段 JSON（RichText 的 "IMG" span）。
 * 笔记被**彻底删除**后，这些图就成了无主文件，永远不会被引用、也永远不会被删——久而久之白占空间。
 *
 * 策略：
 *  · 只处理 `image_*`（编辑器插图）；`wallnote_*` / `wall_*`（壁纸）不碰——它们的引用关系更复杂，
 *    误删代价高，宁可留着。
 *  · **安全阀**：只要有任意一条笔记的正文解析失败（异常），**整轮放弃**。
 *    宁可少清一次，也绝不误删还在用的图。
 *
 * 调用时机：只在「永久删除」路径上——回收站的彻底删除 / 清空 / 30 天自动清理。
 * 软删除（进回收站）不调用，因为那时笔记还在、还要能还原。
 */
object Sweep {

    private const val IMG_PREFIX = "image_"

    /** 收集所有笔记正文里引用到的图片文件名；任何一条解析失败返回 null（= 放弃本轮） */
    private fun referencedImageNames(): Set<String>? {
        val set = HashSet<String>()
        for (n in Repo.allNotes()) {
            val json = n.content
            if (json.isEmpty()) continue
            try {
                val arr = JSONObject(json).optJSONArray("s") ?: continue
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONArray(i) ?: continue
                    val kind = e.optString(0)
                    if (kind != "IMG" && kind != "GIF" && kind != "VIDEO") continue
                    val p = e.optString(4)
                    if (p.isNotEmpty()) set.add(File(p).name)
                }
            } catch (t: Throwable) {
                return null
            }
        }
        return set
    }

    /** 清理无主插图；返回删除数量，-1 = 因解析失败跳过 */
    fun images(ctx: Context): Int {
        val ref = referencedImageNames() ?: return -1
        var n = 0
        ctx.filesDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith(IMG_PREFIX) && !ref.contains(f.name)) {
                if (f.delete()) n++
            }
        }
        return n
    }
}
