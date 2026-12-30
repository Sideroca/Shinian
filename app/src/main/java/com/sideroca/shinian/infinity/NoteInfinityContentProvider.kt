package com.sideroca.shinian.infinity

import com.sideroca.shinian.Note
import com.sideroca.shinian.Repo
import com.sideroca.shinian.RichText
import com.sideroca.shinian.core.scene3d.SceneTextStyleSpec
import com.sideroca.shinian.core.scene3d.SceneTextTextureSpec
import com.sideroca.shinian.ui.TextTextureService

/**
 * ∞ 盒子 contentKey（`infinity:<slot>`）→ 当前页 Note 的标题/正文 → SceneTextTextureSpec。
 * 只读 Note（title / content），不修改笔记、不依赖 editor；槽位顺序 = 传入 notes 的顺序（首页默认 Repo.homeNotes 的 updatedAt DESC）。
 *
 * 缺数据（槽位没有 Note / 文本为空）→ textureSpecFor(contentKey)=null，渲染端就是“没有文字纹理”的回退占位。
 */
class NoteInfinityContentProvider(
    private var notes: List<Note> = emptyList(),
    private val bodyText: (Note) -> String = { RichText.plain(it.content) },
    private val textStyle: SceneTextStyleSpec = DEFAULT_STYLE,
    private val maxWidthPx: Int = 512,
    private val maxHeightPx: Int = 256
) {
    val noteCount: Int get() = notes.size

    /** 用当前页的首页笔记（Repo.homeNotes 按 updatedAt DESC；homeNotes 是只读查询）整批刷新快照。 */
    fun updateNotes(newNotes: List<Note>) {
        notes = newNotes
    }

    fun contentKeyFor(slotIndex: Int): String = PREFIX + slotIndex

    fun slotIndexOf(contentKey: String): Int? {
        if (!contentKey.startsWith(PREFIX)) return null
        return contentKey.substring(PREFIX.length).toIntOrNull()?.takeIf { it >= 0 }
    }

    fun noteFor(contentKey: String): Note? = slotIndexOf(contentKey)?.let { notes.getOrNull(it) }

    fun titleFor(contentKey: String): String = noteFor(contentKey)?.title?.trim().orEmpty()

    fun bodyFor(contentKey: String): String = noteFor(contentKey)?.let(bodyText)?.trim().orEmpty()

    /**
     * 该 contentKey 的完整文本（标题 + 空行 + 正文）。没有 note 或文本为空 → null。
     * 只读快照：same notes → same text；`SceneTextTextureSpec.textureKey()` 由它 hash，可做缓存键。
     */
    fun textFor(contentKey: String): String? {
        val n = noteFor(contentKey) ?: return null
        val t = n.title.trim()
        val b = bodyText(n).trim()
        if (t.isEmpty() && b.isEmpty()) return null
        return buildString {
            if (t.isNotEmpty()) append(t)
            if (t.isNotEmpty() && b.isNotEmpty()) append("\n\n")
            if (b.isNotEmpty()) append(b)
        }
    }

    /** 给 TextTextureSpec：blockId = contentKey，文本从 Note 来；无数据返回 null。 */
    fun textureSpecFor(contentKey: String): SceneTextTextureSpec? {
        val text = textFor(contentKey) ?: return null
        val n = noteFor(contentKey)
        return SceneTextTextureSpec(
            blockId = contentKey,
            text = text,
            style = textStyle,
            maxWidthPx = maxWidthPx,
            maxHeightPx = maxHeightPx,
            revision = (n?.updatedAt ?: 0L).toInt()
        )
    }

    /** 给 TextTextureServiceProvider 的 resolver（contentKey → spec）。 */
    fun specResolver(): (String) -> SceneTextTextureSpec? = { textureSpecFor(it) }

    /** TextTextureService adapter：每个盒子各自 contentKey → 各自文字贴图（见 TextTextureServiceProvider）。 */
    fun toContentTextureProvider(service: TextTextureService): SceneContentTextureProvider =
        TextTextureServiceProvider(service, specResolver())

    companion object {
        const val PREFIX = "infinity:"

        /** 当前页（Settings.currentPage()）的首页笔记 → provider；只读 Repo.homeNotes()。 */
        fun fromRepoPage(pageId: Long): NoteInfinityContentProvider =
            NoteInfinityContentProvider(Repo.homeNotes().filter { it.pageId == pageId })


        private val DEFAULT_STYLE = SceneTextStyleSpec(
            fontSizePx = 30f,
            textColor = 0xFF1A1A17.toInt(),
            lineHeightMultiplier = 1.25f,
            paddingPx = 12,
            align = com.sideroca.shinian.core.scene3d.SceneTextAlign.START
        )
    }
}
