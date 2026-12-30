package com.sideroca.shinian.editor.scene

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.sideroca.shinian.Note
import com.sideroca.shinian.R
import com.sideroca.shinian.Repo
import com.sideroca.shinian.Themes
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.ArticlePlainText
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.scene.SceneArticleBlock
import com.sideroca.shinian.core.scene.SceneState
import com.sideroca.shinian.core.space.CameraState
import com.sideroca.shinian.editor.EditorFormulaCache
import com.sideroca.shinian.editor.EditorMediaCache
import com.sideroca.shinian.editor.FinalEditActivity
import com.sideroca.shinian.editor.NoteArticleLoader
import kotlin.math.max

/**
 * 终局无限画布页面 MVP：加载真实笔记到 SceneCanvasView，多篇文章按块摆放；
 * 相机平移/缩放/旋转；缩得太小只可选块不进入编辑；长按文章块可拖动；
 * 达到可编辑缩放后点击文章块进入终局编辑页。
 */
class FinalSceneActivity : AppCompatActivity() {
    private lateinit var sceneView: SceneCanvasView
    private val articles = HashMap<String, Article>()
    private val d by lazy { resources.displayMetrics.density }
    private var loadedOnce = false
    private var focusNoteId = -1L
    private var pendingDraftNoteId = -1L
    private val memberIds = LinkedHashSet<String>()
    private var cameraSaveRunnable: Runnable? = null
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var mediaCache: EditorMediaCache? = null
    private var formulaCache: EditorFormulaCache? = null
    /** 本页面打开的画布 id（每篇笔记默认自己的 c<noteId>；被连携进同一画布的笔记共享一个 id）。 */
    private var canvasId: String = "default"
    private var deleteArticleBtn: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        Repo.init(this)
        focusNoteId = intent.getLongExtra("focusId", intent.getLongExtra("id", -1L))
        canvasId = if (focusNoteId > 0L) SceneStore.canvasIdFor(this, focusNoteId) else "default"
        val bg = color(R.attr.cBg, 0xFFEDE8DE.toInt())
        val ink = color(R.attr.cInk, 0xFF26231F.toInt())
        val accent = color(R.attr.cAccent, 0xFF9C7A54.toInt())
        val card = color(R.attr.cCard, 0xFFF7F4EC.toInt())

        val outer = FrameLayout(this).apply { setBackgroundColor(bg) }
        sceneView = SceneCanvasView(this).apply {
            sceneBackgroundColor = bg
            paperColor = card
            textColor = ink
            accentColor = accent
            onRequestEditArticle = { id ->
                val nid = id.toLongOrNull() ?: -1L
                if (nid > 0L) {
                    startActivity(Intent(this@FinalSceneActivity, FinalEditActivity::class.java).putExtra("id", nid))
                }
            }
        }
        sceneView.onEmptyTap = { wx, wy -> createArticleAt(wx, wy) }
        sceneView.onBlockMoved = { _, _ -> saveSceneNow() }
        sceneView.onSelectedArticleChanged = { updateDeleteButton() }
        sceneView.onCameraChanged = { cam ->
            cameraSaveRunnable?.let { uiHandler.removeCallbacks(it) }
            val r = Runnable { SceneStore.save(this, canvasId, sceneView.scene.blocks, cam, memberIds) }
            cameraSaveRunnable = r
            uiHandler.postDelayed(r, 500L)
        }
        mediaCache = EditorMediaCache()
        formulaCache = EditorFormulaCache(this)
        sceneView.mediaBitmapProvider = { block, pl -> mediaCache?.bitmapFor(block, pl) }
        sceneView.inlineObjectBitmapProvider = { obj, c, size ->
            formulaCache?.bitmapFor(obj, c, size) { sceneView.postInvalidateOnAnimation() }
        }
        outer.addView(sceneView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val back = TextView(this).apply {
            text = "返回"
            textSize = 14f
            setTextColor(ink)
            setPadding((10f * d).toInt(), (8f * d).toInt(), (10f * d).toInt(), (8f * d).toInt())
            setBackgroundColor((card and 0x00FFFFFF) or (0xCC shl 24))
            setOnClickListener { finish() }
        }
        outer.addView(back, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        val del = TextView(this).apply {
            text = "删除选中文章"
            textSize = 14f
            setTextColor(ink)
            setPadding((10f * d).toInt(), (8f * d).toInt(), (10f * d).toInt(), (8f * d).toInt())
            setBackgroundColor((card and 0x00FFFFFF) or (0xCC shl 24))
            visibility = View.GONE
            setOnClickListener { confirmDeleteSelectedArticle() }
        }
        deleteArticleBtn = del
        outer.addView(del, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        ViewCompat.setOnApplyWindowInsetsListener(outer) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(outer)
        ViewCompat.requestApplyInsets(outer)
        loadScene(first = true)
    }

    override fun onResume() {
        super.onResume()
        if (loadedOnce) {
            val cam = sceneView.scene.camera
            val selected = sceneView.scene.selectedArticleId
            cleanupEmptyDraftIfNeeded()
            loadScene(first = false)
            sceneView.setCamera(cam)
            updateDeleteButton()
            if (selected != null) {
                // 保留选中；若文章还在就恢复
                if (sceneView.scene.blocks.any { it.articleId == selected }) {
                    sceneView.setContent(sceneView.scene.blocks, articles)
                }
            }
        }
    }

    private fun color(attr: Int, fallback: Int): Int =
        try { Themes.color(this, attr) } catch (_: Throwable) { fallback }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val nid = intent.getLongExtra("focusId", intent.getLongExtra("id", -1L))
        if (nid > 0L) {
            focusNoteId = nid
            canvasId = SceneStore.canvasIdFor(this, nid)
            loadedOnce = false
            loadScene(first = true)
        }
    }

    private fun updateDeleteButton() {
        val sel = if (::sceneView.isInitialized) sceneView.scene.selectedArticleId else null
        deleteArticleBtn?.visibility = if (sel != null) View.VISIBLE else View.GONE
    }

    private fun confirmDeleteSelectedArticle() {
        val id = sceneView.scene.selectedArticleId ?: return
        val note = try { Repo.byId(id.toLongOrNull() ?: -1L) } catch (_: Throwable) { null }
        val name = note?.title?.takeIf { it.isNotBlank() } ?: "未命名"
        com.sideroca.shinian.ui.PageSpecDialogs.confirm(
            this, "dialog.scene.article_delete",
            "从画布移除文章「$name」？",
            message = "只移除画布上的这一块；如果它是空白草稿笔记，会一并删除。长按空白处拖动的文章不会删内容。",
            confirmLabel = "移除", danger = true
        ) { deleteSelectedArticle(id) }
    }

    private fun deleteSelectedArticle(id: String) {
        val remaining = sceneView.scene.blocks.filter { it.articleId != id }
        articles.remove(id)
        memberIds.remove(id)
        sceneView.setContent(remaining, articles)
        sceneView.clearSelection()
        val nid = id.toLongOrNull() ?: -1L
        if (nid > 0L) {
            SceneStore.unbind(this, nid)
            val note = try { Repo.byId(nid) } catch (_: Throwable) { null }
            if (note != null && isBlankDraft(note)) {
                try { Repo.deleteByIds(listOf(nid)) } catch (_: Throwable) {}
            }
            if (pendingDraftNoteId == nid) pendingDraftNoteId = -1L
        }
        saveSceneNow()
        updateDeleteButton()
        android.widget.Toast.makeText(this, "已从画布移除", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun loadScene(first: Boolean) {
        val allNotes = Repo.allNotes().filter { it.deletedAt == 0L }
        val saved = SceneStore.load(this, canvasId)
        val focusId = focusNoteId
        val notes: List<Note>
        if (focusId > 0) {
            memberIds.clear()
            memberIds.add(focusId.toString())
            memberIds.addAll(saved.members)
            notes = allNotes.filter { it.id.toString() in memberIds }
        } else {
            notes = allNotes.take(30)
        }
        articles.clear()
        val localWidth = (resources.displayMetrics.widthPixels - (40f * d).toInt()).coerceAtLeast(240).toFloat()
        val baseFont = com.sideroca.shinian.SpUtil.spToPx(resources.displayMetrics, 15f)
        val blocks = ArrayList<SceneArticleBlock>()
        val cols = 3
        val stepX = localWidth * 1.12f
        val stepY = localWidth * 1.85f
        val idx = notes.indexOfFirst { it.id == focusId }.let { if (it < 0) 0 else it }
        val ordered = if (focusId > 0 && notes.isNotEmpty()) listOf(notes[idx]) + notes.filterIndexed { i, _ -> i != idx } else notes
        val useOrder = if (focusId > 0) ordered else notes
        val allHaveSavedZ = useOrder.isNotEmpty() &&
            useOrder.all { saved.z.containsKey(it.id.toString()) }
        useOrder.forEachIndexed { i, n ->
            val id = n.id.toString()
            val article = NoteArticleLoader.load(this, n, localWidth, baseFont, d)
            articles[id] = article
            val col = i % cols
            val row = i / cols
            val defaultTransform = if (focusId > 0) {
                if (n.id == focusId) com.sideroca.shinian.core.space.ArticleBlockTransform(0f, 0f)
                else com.sideroca.shinian.core.space.ArticleBlockTransform(col * stepX, row * stepY)
            } else {
                com.sideroca.shinian.core.space.ArticleBlockTransform(
                    x = col * stepX,
                    y = row * stepY,
                    scaleX = 1f,
                    scaleY = 1f,
                    rotationDeg = 0f
                )
            }
            blocks.add(
                SceneArticleBlock(
                    articleId = id,
                    transform = saved.transforms[id] ?: defaultTransform,
                    width = localWidth,
                    height = localWidth * 1.4f,
                    zIndex = if (allHaveSavedZ) (saved.z[id] ?: i) else i
                )
            )
        }
        sceneView.setContent(blocks, articles)
        updateDeleteButton()
        if (first) {
            val c = saved.camera ?: if (blocks.isEmpty()) CameraState() else {
                val minX = blocks.minOf { it.transform.x }
                val maxX = blocks.maxOf { it.transform.x + it.width }
                val minY = blocks.minOf { it.transform.y }
                val maxY = blocks.maxOf { it.transform.y + it.height }
                val cx = (minX + maxX) / 2f
                val cy = (minY + maxY) / 2f
                val vw = max(1f, resources.displayMetrics.widthPixels.toFloat())
                val vh = max(1f, resources.displayMetrics.heightPixels.toFloat())
                val fitZoom = minOf(vw / max(1f, maxX - minX), vh / max(1f, maxY - minY)) * 0.7f
                CameraState(centerX = cx, centerY = cy, zoom = fitZoom.coerceIn(0.001f, 2f))
            }
            sceneView.setCamera(c)
        }
        loadedOnce = true
    }

    private fun createArticleAt(wx: Float, wy: Float) {
        val folder = try { Repo.byId(focusNoteId)?.folder } catch (_: Throwable) { null } ?: "剧情"
        val nid = try { Repo.create(folder) } catch (_: Throwable) { -1L }
        if (nid <= 0L) return
        val id = nid.toString()
        memberIds.add(id)
        val n = Repo.byId(nid) ?: return
        val localWidth = (resources.displayMetrics.widthPixels - (40f * d).toInt()).coerceAtLeast(240).toFloat()
        val baseFont = com.sideroca.shinian.SpUtil.spToPx(resources.displayMetrics, 15f)
        val article = NoteArticleLoader.load(this, n, localWidth, baseFont, d)
        articles[id] = article
        val newBlock = SceneArticleBlock(
            articleId = id,
            transform = com.sideroca.shinian.core.space.ArticleBlockTransform(wx, wy),
            width = localWidth,
            height = localWidth * 1.4f,
            zIndex = (sceneView.scene.blocks.maxOfOrNull { it.zIndex } ?: -1) + 1
        )
        val oldBlocks = sceneView.scene.blocks.filter { it.articleId != id } + newBlock
        sceneView.setContent(oldBlocks, articles)
        saveSceneNow()
        pendingDraftNoteId = nid
        startActivity(Intent(this, FinalEditActivity::class.java).putExtra("id", nid))
    }

    /**
     * 画布空白处单击会立即进入新文章书写；如果用户什么也没写就返回，把这篇空草稿删掉并移除画布块，
     * 不在画布上留下白色空文章（对应规则“不写点别处则取消”）。
     */
    private fun cleanupEmptyDraftIfNeeded() {
        val id = pendingDraftNoteId
        if (id <= 0L) return
        pendingDraftNoteId = -1L
        val key = id.toString()
        val note = try { Repo.byId(id) } catch (_: Throwable) { null }
        if (note != null && !isBlankDraft(note)) return // 真的写了内容：保留
        memberIds.remove(key)
        articles.remove(key)
        val remaining = sceneView.scene.blocks.filter { it.articleId != key }
        sceneView.setContent(remaining, articles)
        try { SceneStore.save(this, canvasId, remaining, sceneView.scene.camera, memberIds) } catch (_: Throwable) {}
        if (note != null) {
            try { Repo.deleteByIds(listOf(id)) } catch (_: Throwable) {}
        }
    }

    private fun isBlankDraft(note: Note): Boolean {
        if (note.title.isNotBlank()) return false
        val raw = note.content
        if (raw.isBlank()) return true
        val article = ArticleCodec.decode(raw) ?: return false // 未知/旧格式不删，防丢数据
        return ArticlePlainText.plain(article).isBlank()
    }

    override fun onPause() {
        saveSceneNow()
        super.onPause()
    }

    private fun saveSceneNow() {
        cameraSaveRunnable?.let { uiHandler.removeCallbacks(it) }
        cameraSaveRunnable = null
        try {
            if (::sceneView.isInitialized) SceneStore.save(this, canvasId, sceneView.scene.blocks, sceneView.scene.camera, memberIds)
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        formulaCache?.destroy()
        formulaCache = null
        super.onDestroy()
    }
}
