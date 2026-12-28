package com.sideroca.shinian.editor

import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.sideroca.shinian.Note
import com.sideroca.shinian.R
import com.sideroca.shinian.Repo
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.LegacyRichTextMigration
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.editor.panel.EditorPanelController
import com.sideroca.shinian.editor.panel.EditorToolPanel
import java.io.File
import java.io.FileOutputStream

/**
 * 终局编辑器页面（新架构入口）。
 * 负责：真实笔记加载（v2 或旧 JSON 一次性迁移）、ShinianEditorView、自动保存 v2。
 * 格式面板/媒体插入/壁纸等模块仍在迁入；旧编辑器冻结等待替换。
 */
class FinalEditActivity : AppCompatActivity() {

    private var noteId = -1L
    private var note: Note? = null
    private lateinit var editor: ShinianEditorView
    private lateinit var titleEdit: EditText
    private var undoBtn: ImageView? = null
    private var redoBtn: ImageView? = null
    private var panelController: EditorPanelController? = null
    private val d by lazy { resources.displayMetrics.density }
    private val saveHandler = Handler(Looper.getMainLooper())
    private var pendingSave: Runnable? = null
    private var dirty = false
    private var legacyBackedUp = false
    private var mediaCache: EditorMediaCache? = null
    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) insertPickedImage(uri)
    }

    private fun dp(v: Float): Int = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
        Repo.init(this)
        noteId = intent.getLongExtra("id", -1L)
        val n = Repo.byId(noteId)
        if (n == null) {
            finish()
            return
        }
        note = n
        buildUi()
        loadArticle(n)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFFBF8F0.toInt())
            fitsSystemWindows = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
        }
        val back = TextView(this).apply {
            text = "返回"
            textSize = 14f
            setTextColor(0xFF5C554A.toInt())
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            setOnClickListener {
                flushSave()
                finish()
            }
        }
        titleEdit = EditText(this).apply {
            hint = "标题"
            textSize = 17f
            setTextColor(0xFF26231F.toInt())
            setHintTextColor(0xFF9C968C.toInt())
            setBackgroundColor(Color.TRANSPARENT)
            isSingleLine = true
            setPadding(dp(4f), 0, dp(4f), 0)
            setText(note?.title ?: "")
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    note?.title = s?.toString() ?: ""
                    scheduleSave()
                }
            })
        }
        top.addView(back, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        top.addView(titleEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        undoBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_undo)
            setColorFilter(0xFF5C554A.toInt())
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            setOnClickListener {
                if (editor.undo()) updateUndoButtons()
            }
        }
        redoBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_redo)
            setColorFilter(0xFF5C554A.toInt())
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            setOnClickListener {
                if (editor.redo()) updateUndoButtons()
            }
        }
        top.addView(undoBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        top.addView(redoBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        mediaCache = EditorMediaCache()
        editor = ShinianEditorView(this).apply {
            mediaBitmapProvider = { block, pl -> mediaCache?.bitmapFor(block, pl) }
            setPadding(dp(20f), dp(10f), dp(20f), dp(160f))
            setOnFocusChangeListener { _, _ -> }
            onArticleChanged = {
                scheduleSave()
                updateUndoButtons()
                panelController?.refresh()
            }
            onCaretChanged = { panelController?.refresh() }
            onSelectionChanged = { panelController?.refresh() }
        }
        scroll.addView(editor, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val panel = EditorToolPanel(this)
        root.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panelController = EditorPanelController(
            panel = panel,
            getSession = { editor.currentSession() },
            onChanged = { editor.notifyDocumentMutated() },
            onCustomTool = { id ->
                if (id == "image") {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } else {
                    android.widget.Toast.makeText(this, "工具迁入中：$id", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        )

        setContentView(root)
        ViewCompat.requestApplyInsets(root)
    }

    private fun insertPickedImage(uri: Uri) {
        try {
            val dir = File(filesDir, "media").apply { mkdirs() }
            val file = File(dir, "img_${System.nanoTime()}.img")
            val input = contentResolver.openInputStream(uri) ?: return
            input.use { inp ->
                FileOutputStream(file).use { out -> inp.copyTo(out) }
            }
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            val bw = opts.outWidth
            val bh = opts.outHeight
            if (bw <= 0 || bh <= 0) {
                android.widget.Toast.makeText(this, "图片读取失败", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            val cw = editor.contentWidthForMedia()
            val width = minOf(cw * 0.55f, 260f * d).coerceAtLeast(60f * d)
            val height = width * bh.toFloat() / bw.toFloat()
            val x = ((cw - width) / 2f).coerceAtLeast(0f)
            val y = editor.insertionY()
            val id = BlockId("m_${System.nanoTime()}")
            val media = MediaBlock(id, MediaKind.IMAGE, file.absolutePath)
            val pl = MediaPlacement(0, x, y, width, height)
            if (editor.insertMediaAtCaret(media, pl)) {
                android.widget.Toast.makeText(this, "已插入图片", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                android.widget.Toast.makeText(this, "插入失败", android.widget.Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            android.widget.Toast.makeText(this, "图片插入失败：${t.message}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadArticle(n: Note) {
        val raw = n.content
        val decoded = if (raw.isNotBlank() && raw.contains("\"formatVersion\"")) ArticleCodec.decode(raw) else null
        val article: Article = decoded ?: LegacyRichTextMigration.migrate(
            noteId = n.id.toString(),
            title = n.title,
            legacyJson = raw,
            opts = LegacyRichTextMigration.Options(
                contentWidth = (resources.displayMetrics.widthPixels - dp(40f)).coerceAtLeast(120).toFloat(),
                baseFontPx = editor.baseFontPx,
                density = d,
                mediaSizeProvider = AndroidLegacyMediaSizeProvider(this)
            )
        )
        editor.setArticle(article)
        updateUndoButtons()
        panelController?.refresh()
    }

    private fun updateUndoButtons() {
        val s = editor.currentSession()
        undoBtn?.alpha = if (s?.canUndo == true) 1f else 0.35f
        redoBtn?.alpha = if (s?.canRedo == true) 1f else 0.35f
        undoBtn?.isEnabled = s?.canUndo == true
        redoBtn?.isEnabled = s?.canRedo == true
    }

    private fun scheduleSave() {
        dirty = true
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        val r = Runnable { flushSave() }
        pendingSave = r
        saveHandler.postDelayed(r, 450L)
    }

    private fun ensureLegacyBackupIfNeeded(raw: String) {
        if (legacyBackedUp) return
        if (raw.isBlank() || raw.contains("\"formatVersion\"")) return
        try {
            val dir = File(filesDir, "legacy_note_backup").apply { mkdirs() }
            val f = File(dir, "note_${noteId}.json")
            if (!f.exists()) f.writeText(raw)
            legacyBackedUp = true
        } catch (_: Throwable) {
        }
    }

    private fun flushSave() {
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        pendingSave = null
        if (!dirty) return
        val n = note ?: return
        val article = editor.currentArticle() ?: return
        ensureLegacyBackupIfNeeded(n.content)
        try {
            n.content = ArticleCodec.encode(article)
            n.updatedAt = System.currentTimeMillis()
            Repo.update(n)
            dirty = false
        } catch (_: Throwable) {
        }
    }

    override fun onPause() {
        flushSave()
        super.onPause()
    }

    override fun onDestroy() {
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        pendingSave = null
        flushSave()
        super.onDestroy()
    }
}
