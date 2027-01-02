package com.sideroca.shinian.editor

import com.sideroca.shinian.Logs
import com.sideroca.shinian.fx.BurnOverlayView

import android.content.ClipData
import android.content.ClipboardManager
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.HorizontalScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.sideroca.shinian.AiApiBridge
import com.sideroca.shinian.BackNoteStore
import com.sideroca.shinian.AiEditorHost
import com.sideroca.shinian.AudioNotePlayer
import com.sideroca.shinian.Note
import com.sideroca.shinian.R
import com.sideroca.shinian.DynamicWall
import com.sideroca.shinian.Repo
import com.sideroca.shinian.Settings
import com.sideroca.shinian.Themes
import com.sideroca.shinian.VideoNormalizer
import com.sideroca.shinian.WallDrawable
import com.sideroca.shinian.core.data.ArticleCodec
import com.sideroca.shinian.core.data.ArticlePlainText
import com.sideroca.shinian.core.data.LegacyRichTextMigration
import com.sideroca.shinian.core.edit.ArticleSearch
import com.sideroca.shinian.core.edit.ArticleSearchMatch
import com.sideroca.shinian.core.edit.SelectionMath
import com.sideroca.shinian.core.edit.SelectionQuickTools
import com.sideroca.shinian.core.edit.TextCleanupMode
import com.sideroca.shinian.core.model.Article
import com.sideroca.shinian.core.model.BlockId
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.GlyphCategory
import com.sideroca.shinian.core.model.GlyphDefaults
import com.sideroca.shinian.core.model.MediaBlock
import com.sideroca.shinian.core.model.MediaClipPreset
import com.sideroca.shinian.core.model.MediaClipShapeBinder
import com.sideroca.shinian.core.model.MediaGeometry
import com.sideroca.shinian.core.model.MediaKind
import com.sideroca.shinian.core.model.MediaPlacement
import com.sideroca.shinian.core.model.MediaPolygonGeometry
import com.sideroca.shinian.core.model.MediaShape
import com.sideroca.shinian.core.model.InlineObject
import com.sideroca.shinian.core.flow.FlowFramePreset
import com.sideroca.shinian.core.flow.FlowFrameSpec
import com.sideroca.shinian.core.flow.FlowPoint
import com.sideroca.shinian.core.paper.AutoPaperCache
import com.sideroca.shinian.core.paper.PaperAutoContext
import com.sideroca.shinian.core.paper.PaperReadability
import com.sideroca.shinian.paper.AutoPaperSampler
import com.sideroca.shinian.paper.AutoPaperSource
import com.sideroca.shinian.editor.ai.AiChatDialog
import com.sideroca.shinian.editor.audio.AmbientAudioController
import com.sideroca.shinian.editor.audio.AmbientConfig
import com.sideroca.shinian.editor.audio.AmbientAudioStore
import com.sideroca.shinian.editor.audio.AudioRecorder
import com.sideroca.shinian.editor.panel.EditorPanelController
import com.sideroca.shinian.editor.panel.EditorPanelSpecs
import com.sideroca.shinian.editor.scene.FinalSceneActivity
import com.sideroca.shinian.editor.ui.EditorUiKit
import com.sideroca.shinian.editor.panel.EditorToolPanel
import com.sideroca.shinian.ui.PageSpecDialogs
import com.sideroca.shinian.ui.UiControlRuntime
import com.sideroca.shinian.ui.UiControlTags
import com.sideroca.shinian.ui.UiHitOverlay
import com.sideroca.shinian.core.ui.UiActionRegistry
import com.sideroca.shinian.core.ui.UiImageFormat
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 终局编辑器页面（新架构入口）。
 * 负责：真实笔记加载（v2 或旧 JSON 一次性迁移）、ShinianEditorView、自动保存 v2。
 * 格式面板/媒体插入/壁纸等模块仍在迁入；旧编辑器冻结等待替换。
 */
class FinalEditActivity : AppCompatActivity(), AiEditorHost {

    private var noteId = -1L
    private var backMode = false
    private var backTitleText = ""
    private var note: Note? = null
    private lateinit var editor: ShinianEditorView
    private lateinit var titleEdit: EditText
    private var undoBtn: ImageView? = null
    private var redoBtn: ImageView? = null
    private var pageIndicator: TextView? = null
    private var wordCountView: TextView? = null
    private var flowConfirmBar: View? = null
    private var wordCountArticle: Article? = null
    private var wordCountPage: Int = -1
    private var bookPageBadge: TextView? = null
    private var panelController: EditorPanelController? = null
    private val uiPageActions = com.sideroca.shinian.core.ui.UiActionRegistry()
    private var selectionBar: View? = null
    private var selectionLinkChip: TextView? = null
    private var selectionColorRow: LinearLayout? = null
    private var selectionQuickRow: LinearLayout? = null
    private var selectionBarWasVisible = false
    private var activeSearchMatch: ArticleSearchMatch? = null
    private var activeSearchHighlightColor: Int = 0x66FFD54F.toInt()
    private var selectionQuickPopup: android.widget.PopupWindow? = null
    private var panelView: EditorToolPanel? = null
    private var lastImeBottomInset = 0
    private var lastImeOpen = false
    private var outerRoot: FrameLayout? = null
    private var pageTurnBusy = false
    private var pageTurnOverlay: com.sideroca.shinian.PageTurnOverlayView? = null
    private var magicPaperView: com.sideroca.shinian.magic.MagicPaperView? = null
    private var lastBarsBottomInset = 0
    private var videoLayer: EditorVideoLayer? = null
    private var themeBg: Int = 0xFFEFF3EA.toInt()
    internal var themeInk: Int = 0xFF3B4634.toInt()
    private var themeSub: Int = 0xFF9E8368.toInt()
    private var themeAccent: Int = 0xFF789262.toInt()
    private var themeCard: Int = 0xFFF6F7F4.toInt()
    private var themePanel: Int = 0xFFF6F7F4.toInt()
    private var themePanelText: Int = 0xFF3B4634.toInt()
    private var themePanelSub: Int = 0xFF9E8368.toInt()
    private var themeBarBg: Int = 0xFFF0C239.toInt()
    private var themeBarText: Int = 0xFF3B4634.toInt()
    private var bgImageView: ImageView? = null
    private var aiChatDialog: AiChatDialog? = null
    private var audioRecorder: AudioRecorder? = null
    private var audioCardRefresh: (() -> Unit)? = null
    private var gifLayer: EditorGifLayer? = null
    private var chromeLayer: EditorChromeView? = null
    private var ambientConfig: AmbientConfig = AmbientConfig()
    private var bgScrimView: View? = null
    private var bgVideoView: TextureView? = null
    private var bgVideoSurface: Surface? = null
    private var bgVideoPlayer: MediaPlayer? = null
    private var bgVideoW = 0
    private var bgVideoH = 0
    private var bgVideoPath: String? = null
    private var bgVideoPrepared = false
    private var bgAnimatedDrawable: AnimatedImageDrawable? = null
    private val d by lazy { resources.displayMetrics.density }
    private val saveHandler = Handler(Looper.getMainLooper())
    private var pendingSave: Runnable? = null
    private var dirty = false
    private var legacyBackedUp = false
    private var mediaCache: EditorMediaCache? = null
    private var formulaCache: EditorFormulaCache? = null
    // 自动可读性纸底：壁纸/背景图亮度只在来源变化时采样一次并缓存（不每帧重算）
    private var autoPaperToken = 0
    private var autoPaperWallpaperSource: AutoPaperSource? = null
    private var autoPaperSurfaceSource: AutoPaperSource? = null
    private val autoPaperCache = AutoPaperCache()
    private val audioTickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var audioTickRunnable: Runnable? = null
    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) insertPickedImage(uri)
    }
    private var regionHintImageCallback: ((String) -> Unit)? = null

    private val regionHintImagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val out = File(filesDir, "region_grow_image.img")
                contentResolver.openInputStream(uri)?.use { ins -> out.outputStream().use { ins.copyTo(it) } }
                    ?: throw java.io.IOException("read failed")
                val cb = regionHintImageCallback
                regionHintImageCallback = null
                if (cb != null) {
                    cb(out.absolutePath)
                } else {
                    val cur = Settings.regionGrowStyle()
                    Settings.setRegionGrowStyle(cur.copy(imagePath = out.absolutePath))
                }
                android.widget.Toast.makeText(this, "已导入区域框图片（作为线纹理，不裁剪）", android.widget.Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                android.widget.Toast.makeText(this, "图片导入失败：${t.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val videoPicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) insertPickedVideo(uri)
    }
    private val audioPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) insertPickedAudio(uri)
    }
    private val recordAudioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            beginRecording()
            audioCardRefresh?.invoke()
        } else {
            android.widget.Toast.makeText(this, "需要录音权限", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private val wallpaperPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) setWallpaperFromUri(uri)
    }
    private val dynamicGifPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) setDynamicWallpaperFromUri(uri, "gif")
    }
    private val dynamicVideoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) setDynamicWallpaperFromUri(uri, "video")
    }
    private val ambientAudioPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val cfg = AmbientAudioStore.importAudio(this, noteId, uri)
            if (cfg != null) {
                ambientConfig = cfg
                startAmbient()
                android.widget.Toast.makeText(this, "氛围音乐已设置", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                android.widget.Toast.makeText(this, "音频读取失败", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    private val wallpaperCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            note?.wall = "custom"
            scheduleSave()
            applyNoteWallpaper()
            android.widget.Toast.makeText(this, "外观背景已设置", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private val coverVideoPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) setCoverVideo(uri)
    }
    private val noteVideoCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteDynCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            applyNoteWallpaper()
            android.widget.Toast.makeText(this, "已更新笔记视频取景", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private val coverVideoCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteCoverCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            Settings.setNoteCoverWall(noteId, DynamicWall.PAGE_VIDEO)
            android.widget.Toast.makeText(this, "已设置独立封面视频（含取景）", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private val cardVideoCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteCardVideoCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            android.widget.Toast.makeText(this, "已更新封面取景", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private val noteGifCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteGifCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            applyNoteWallpaper()
            android.widget.Toast.makeText(this, "已更新动态图背景取景", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private val cardGifCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            val i = res.data
            Settings.setNoteCardGifCrop(
                noteId,
                i?.getFloatExtra("focusX", 0.5f) ?: 0.5f,
                i?.getFloatExtra("focusY", 0.5f) ?: 0.5f,
                i?.getFloatExtra("zoom", 1f) ?: 1f
            )
            android.widget.Toast.makeText(this, "已更新动态图封面取景", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // ── 折叠按钮自定义：选图 → CropActivity 取景 → 存 fold_style 图片 ──
    private var foldStyleBlockId: BlockId? = null
    private var foldStyleObjectId: BlockId? = null
    private var foldStyleSourceTmp: File? = null
    private var foldStyleOutFile: File? = null
    private val foldFillCache = HashMap<String, android.graphics.Bitmap?>()
    private val foldImagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) startFoldImageCrop(uri)
    }
    private val foldCropResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val bid = foldStyleBlockId
        val oid = foldStyleObjectId
        if (res.resultCode == RESULT_OK && bid != null && oid != null) {
            val path = foldStyleOutFile?.absolutePath.orEmpty()
            val s = editor.currentSession()
            if (s != null && path.isNotEmpty()) {
                foldFillCache.remove(path)
                if (s.updateInlineObject(bid, oid) { it.copy(payload = it.payload + ("fill" to path)) }) {
                    editor.notifyDocumentMutated()
                    android.widget.Toast.makeText(this, "已设置折叠按钮图片", android.widget.Toast.LENGTH_SHORT).show()
                    val nb = s.article.blocks[bid] as? com.sideroca.shinian.core.model.TextBlock
                    val no = nb?.objects?.firstOrNull { it.id == oid }
                    if (no != null) showFoldStyleCard(bid, no)
                }
            }
        }
        foldStyleSourceTmp?.delete()
        foldStyleSourceTmp = null
        foldStyleBlockId = null
        foldStyleObjectId = null
    }

    private fun foldFillBitmap(obj: InlineObject): android.graphics.Bitmap? {
        val path = obj.payload["fill"].orEmpty()
        if (path.isEmpty()) return null
        if (foldFillCache.containsKey(path)) return foldFillCache[path]
        val bmp = try { BitmapFactory.decodeFile(path) } catch (_: Throwable) { null }
        foldFillCache[path] = bmp
        return bmp
    }

    private fun startFoldImageCrop(uri: Uri) {
        try {
            val tmp = File(cacheDir, "fold_style_src.jpg")
            contentResolver.openInputStream(uri)?.use { inp ->
                tmp.outputStream().use { out -> inp.copyTo(out) }
            } ?: return
            val dir = File(filesDir, "fold_style").apply { mkdirs() }
            val out = File(dir, "fold_${noteId}_${foldStyleObjectId?.value ?: System.nanoTime()}.png")
            foldStyleSourceTmp = tmp
            foldStyleOutFile = out
            foldCropResult.launch(
                Intent(this, com.sideroca.shinian.CropActivity::class.java)
                    .putExtra("src", tmp.absolutePath)
                    .putExtra("target", "fold")
                    .putExtra("shape", "rect")
                    .putExtra("outPath", out.absolutePath)
                    .putExtra("deleteSrc", true)
            )
        } catch (_: Throwable) {
            android.widget.Toast.makeText(this, "图片读取失败", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(v: Float): Int = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
        Repo.init(this)
        noteId = intent.getLongExtra("id", -1L)
        backMode = intent.getBooleanExtra("back", false)
        val n = Repo.byId(noteId)
        if (n == null) {
            finish()
            return
        }
        note = n
        if (backMode) backTitleText = BackNoteStore.load(this, noteId)?.title.orEmpty()
        loadThemeColors()
        buildUi()
        loadArticle(n)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (::editor.isInitialized && editor.hasPendingFlowRegion) {
                    editor.cancelPendingFlowRegion()
                    return
                }
                val s = editor.currentSession()
                if (s != null && (s.hasSelection() || s.selectedMedia != null)) {
                    editor.clearSelectionNow()
                    editor.cancelMediaMoveMode()
                    panelController?.refresh()
                    refreshSelectionBar()
                } else if (panelView?.isDrawerOpen == true) {
                    panelView?.setDrawerOpen(false)
                } else {
                    flushSave()
                    finish()
                }
            }
        })
    }

    private fun withAlphaPct(color: Int, pct: Int): Int {
        val a = (Color.alpha(color) * pct.coerceIn(0, 100) / 100f).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    private fun loadThemeColors() {
        fun c(attr: Int, fallback: Int): Int = try { Themes.color(this, attr) } catch (_: Throwable) { fallback }
        themeBg = c(R.attr.cBg, 0xFFEFF3EA.toInt())
        themeInk = c(R.attr.cInk, 0xFF3B4634.toInt())
        themeSub = c(R.attr.cSub, 0xFF9E8368.toInt())
        themeAccent = c(R.attr.cAccent, 0xFF789262.toInt())
        themeCard = c(R.attr.cCard, 0xFFF6F7F4.toInt())
        themePanel = c(R.attr.cPanel, 0xFFF6F7F4.toInt())
        themePanelText = c(R.attr.cPanelText, themeInk)
        themePanelSub = c(R.attr.cPanelSub, themeSub)
        themeBarBg = c(R.attr.cBarBg, themeAccent)
        themeBarText = c(R.attr.cBarText, themeInk)
    }

    /** 默认主题（未选 64 套）下，笔记纸张/正文保持旧默认，不跟随竹青 UI 主题改动。 */
    private fun notePaperColor(): Int =
        if (try { Settings.themeId().isEmpty() } catch (_: Throwable) { true }) 0xFFF6F2E8.toInt() else themeBg

    private fun noteInkColor(): Int =
        if (try { Settings.themeId().isEmpty() } catch (_: Throwable) { true }) 0xFF23201A.toInt() else themeInk

    /** 媒体矩形换算到 outerRoot 坐标（用于燃烧/黑洞吞噬局部动画）。 */
    private fun mediaRectInOuter(blockId: BlockId): android.graphics.RectF? {
        val outer = outerRoot ?: return null
        val sp = editor.mediaOverlaySpecs().firstOrNull { it.blockId == blockId } ?: return null
        val le = IntArray(2); val lo = IntArray(2)
        editor.getLocationOnScreen(le); outer.getLocationOnScreen(lo)
        val dx = (le[0] - lo[0]).toFloat()
        val dy = (le[1] - lo[1]).toFloat()
        return android.graphics.RectF(
            dx + sp.rect.left, dy + sp.rect.top, dx + sp.rect.right, dy + sp.rect.bottom
        )
    }

    /** 删除媒体：先捕获局部旧画面，再删除；用旧 BurnFx 播放燃烧删除（支持自定义导入贴图）。 */
    private fun deleteMediaWithBurn(blockId: BlockId) {
        val s = editor.currentSession() ?: return
        val rect = mediaRectInOuter(blockId)
        val shot = captureOuterBitmap()
        // 视频在 TextureView 里，软件截屏截不到实时帧：把媒体缓存里的当前帧（首帧）盖到燃烧矩形上，
        // 这样烧出来的残页是媒体自己的画面，而不是下面透出来的文字/布局。
        try {
            val mb = s.article.blocks[blockId] as? MediaBlock
            val pl = s.article.mediaPlacements[blockId]
            val bmp = if (mb != null && pl != null) mediaCache?.bitmapFor(mb, pl) else null
            if (shot != null && rect != null && bmp != null && !bmp.isRecycled && pl != null) {
                val cv = Canvas(shot)
                val scale = maxOf(rect.width() / bmp.width.coerceAtLeast(1), rect.height() / bmp.height.coerceAtLeast(1))
                val dw = bmp.width * scale
                val dh = bmp.height * scale
                val dst = android.graphics.RectF(
                    rect.centerX() - dw / 2f, rect.centerY() - dh / 2f,
                    rect.centerX() + dw / 2f, rect.centerY() + dh / 2f
                )
                val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                cv.save()
                // 燃烧局部画面沿用同一视觉形状（圆角/圆形/椭圆/胶囊/自定义）与旋转，不把矩形视频帧漏到形状外。
                cv.rotate(pl.rotationDeg, rect.centerX(), rect.centerY())
                MediaShapeRender.clip(cv, pl, rect)
                cv.drawBitmap(bmp, null, dst, paint)
                cv.restore()
            }
        } catch (_: Throwable) {
        }
        if (!s.deleteMediaBlock(blockId)) {
            try { shot?.recycle() } catch (_: Throwable) {}
            return
        }
        try { com.sideroca.shinian.fx.BurnSound.play(this) } catch (_: Throwable) {}
        editor.notifyDocumentMutated()
        val root = outerRoot
        if (root != null && shot != null && rect != null) {
            val ov = BurnOverlayView(this)
            root.addView(ov, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            ov.onFinished = { try { root.removeView(ov) } catch (_: Throwable) {} }
            ov.start(shot, rect.left, rect.top, rect.right, rect.bottom)
        } else {
            try { shot?.recycle() } catch (_: Throwable) {}
        }
    }

    /** 删除媒体：黑洞吞噬动画（HoleEatView 复用 HoleFx，支持自定义黑洞贴图）。 */
    private fun deleteMediaWithHole(blockId: BlockId) {
        val s = editor.currentSession() ?: return
        val rect = mediaRectInOuter(blockId)
        val shot = captureOuterBitmap()
        if (!s.deleteMediaBlock(blockId)) {
            try { shot?.recycle() } catch (_: Throwable) {}
            return
        }
        editor.notifyDocumentMutated()
        val root = outerRoot
        if (root != null && shot != null && rect != null) {
            val d = resources.displayMetrics.density
            val r = (minOf(rect.width(), rect.height()) * 0.36f).coerceAtLeast(18f * d)
            val view = com.sideroca.shinian.HoleEatView(this)
            root.addView(view, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            view.onFinished = { try { root.removeView(view) } catch (_: Throwable) {} }
            view.start(shot, rect, rect.centerX(), rect.centerY(), r)
        } else {
            try { shot?.recycle() } catch (_: Throwable) {}
        }
    }

    private fun viewRectInOuter(local: android.graphics.RectF): android.graphics.RectF? {
        val outer = outerRoot ?: return null
        val le = IntArray(2); val lo = IntArray(2)
        editor.getLocationOnScreen(le); outer.getLocationOnScreen(lo)
        val dx = (le[0] - lo[0]).toFloat()
        val dy = (le[1] - lo[1]).toFloat()
        return android.graphics.RectF(local.left + dx, local.top + dy, local.right + dx, local.bottom + dy)
    }

    private fun deleteSelectionWithBurn() {
        val local = editor.selectionRectInView()
        val rect = local?.let { viewRectInOuter(it) }
        val shot = captureOuterBitmap()
        if (!editor.deleteSelectionNow()) {
            try { shot?.recycle() } catch (_: Throwable) {}
            return
        }
        try { com.sideroca.shinian.fx.BurnSound.play(this) } catch (_: Throwable) {}
        val root = outerRoot
        if (root != null && shot != null && rect != null) {
            val ov = BurnOverlayView(this)
            root.addView(ov, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            ov.onFinished = { try { root.removeView(ov) } catch (_: Throwable) {} }
            ov.start(shot, rect.left, rect.top, rect.right, rect.bottom)
        } else {
            try { shot?.recycle() } catch (_: Throwable) {}
        }
    }

    private fun deleteSelectionWithHole() {
        val local = editor.selectionRectInView()
        val rect = local?.let { viewRectInOuter(it) }
        val shot = captureOuterBitmap()
        if (!editor.deleteSelectionNow()) {
            try { shot?.recycle() } catch (_: Throwable) {}
            return
        }
        val root = outerRoot
        if (root != null && shot != null && rect != null) {
            val d = resources.displayMetrics.density
            val r = (minOf(rect.width(), rect.height()) * 0.42f).coerceAtLeast(16f * d)
            val view = com.sideroca.shinian.HoleEatView(this)
            root.addView(view, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            ))
            view.onFinished = { try { root.removeView(view) } catch (_: Throwable) {} }
            view.start(shot, rect, rect.centerX(), rect.centerY(), r)
        } else {
            try { shot?.recycle() } catch (_: Throwable) {}
        }
    }

    private fun captureOuterBitmap(): Bitmap? {
        val v = outerRoot ?: return null
        if (v.width <= 0 || v.height <= 0) return null
        return try {
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            v.draw(c)
            bmp
        } catch (_: Throwable) { null }
    }

    /**
     * 操作栏显示条件：光标所在编辑区获得焦点 + 键盘已出现 + 当前没有文字选区。
     * 平时（未点击/键盘未出现/只有光标没键盘）底部操作按钮完全隐藏。
     */
    /** 收集当前页视频/GIF 在 outerRoot 视口坐标下的实时媒体规格，供魔法报纸 GL 卷页网格使用。 */
    private fun buildMagicLiveSpecs(): List<com.sideroca.shinian.magic.LiveMediaSpec> {
        val outer = outerRoot ?: return emptyList()
        if (outer.width <= 0 || outer.height <= 0) return emptyList()
        val locE = IntArray(2)
        val locO = IntArray(2)
        editor.getLocationOnScreen(locE)
        outer.getLocationOnScreen(locO)
        val dx = (locE[0] - locO[0]).toFloat()
        val dy = (locE[1] - locO[1]).toFloat()
        val vw = outer.width.toFloat()
        val vh = outer.height.toFloat()
        val out = ArrayList<com.sideroca.shinian.magic.LiveMediaSpec>()
        for (sp in editor.mediaOverlaySpecs()) {
            val blk = sp.block
            val isVideo = blk.kind == MediaKind.VIDEO
            val isGif = blk.kind == MediaKind.GIF
            if (!isVideo && !isGif) continue
            val elL = dx + sp.rect.left
            val elT = dy + sp.rect.top
            val elR = dx + sp.rect.right
            val elB = dy + sp.rect.bottom
            val clL = elL.coerceAtLeast(0f)
            val clT = elT.coerceAtLeast(0f)
            val clR = elR.coerceAtMost(vw)
            val clB = elB.coerceAtMost(vh)
            if (clR <= clL + 0.5f || clB <= clT + 0.5f) continue
            val disp = MediaGeometry.displayBox(sp.placement)
            val mw = disp.width.toInt().coerceAtLeast(1)
            val mh = disp.height.toInt().coerceAtLeast(1)
            val shape = when (sp.placement.shape) {
                MediaShape.ROUND, MediaShape.CAPSULE -> 1
                MediaShape.CIRCLE, MediaShape.OVAL -> 2
                else -> 0
            }
            val cornerPx = when (sp.placement.shape) {
                MediaShape.CAPSULE -> minOf(disp.width, disp.height) / 2f
                MediaShape.ROUND -> MediaGeometry.effectiveCornerRadius(sp.placement, disp)
                else -> sp.placement.cornerRadius
            }
            val rot = ((if (blk.baseRotationDeg >= 0) blk.baseRotationDeg else 0) + blk.rotationOffsetDeg).let { ((it % 360) + 360) % 360 }
            out.add(
                com.sideroca.shinian.magic.LiveMediaSpec(
                    kind = if (isVideo) com.sideroca.shinian.magic.LIVE_KIND_VIDEO else com.sideroca.shinian.magic.LIVE_KIND_GIF,
                    path = blk.source,
                    elL = elL, elT = elT, elR = elR, elB = elB,
                    clL = clL, clT = clT, clR = clR, clB = clB,
                    mediaW = mw, mediaH = mh,
                    loop = true,
                    volume = 0f,
                    rotation = rot,
                    shape = shape,
                    cornerPx = cornerPx
                )
            )
        }
        return out
    }

    private fun updateEditingChrome(imeOpen: Boolean = lastImeOpen) {
        try {
            val session = if (::editor.isInitialized) editor.currentSession() else null
            val editorActive = ::editor.isInitialized && editor.isFocused && session?.caret != null
            // 有选区时也要保留底部操作面板（A+/A-/字色/阴影等才能作用到选区）；选区操作条在它上方另占一条。
            // 长按选字后键盘常常不在：有选区也必须显示操作按钮。
            val showPanel = editorActive && (imeOpen || session?.hasSelection() == true)
            panelView?.setInputActive(showPanel)
        } catch (_: Throwable) {}
    }

    /** 键盘弹出时底部操作栏 bottomMargin=0 紧贴键盘；键盘收起时才使用设置里的离底边距离。 */
    private fun applyPanelBottomMargin() {
        val panel = panelView ?: return
        val lp = panel.layoutParams as? LinearLayout.LayoutParams ?: return
        val imeOpen = lastImeBottomInset > lastBarsBottomInset + 1
        val bm = if (imeOpen) 0 else try { dp(Settings.flowPanelBottomMarginDp().toFloat()) } catch (_: Throwable) { dp(50f) }
        if (lp.bottomMargin != bm) {
            lp.bottomMargin = bm
            panel.layoutParams = lp
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            fitsSystemWindows = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            lastBarsBottomInset = bars.bottom
            lastImeBottomInset = ime.bottom
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            // 键盘弹出时操作栏必须紧贴键盘上沿，不能保留底栏离底边的空隙
            applyPanelBottomMargin()
            updatePageIndicator()
            val imeOpen = ime.bottom > bars.bottom + 1
            if (imeOpen != lastImeOpen) {
                lastImeOpen = imeOpen
                updateEditingChrome(imeOpen)
            }
            insets
        }

        // 顶部：第一排为页码 + 外观/画布/撤销重做（撤销重做只留图标，不要圆角气泡框），
        // 第二排单独放标题并下移，参考小米笔记的轻顶部布局；不保留“返回”文字按钮。
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        UiControlTags.tag(top, "note.surface.topbar")
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(8f), dp(10f), 0)
        }
        pageIndicator = TextView(this).apply {
            text = "1/1"
            textSize = 12f
            setTextColor(themeSub)
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
        }
        topRow.addView(pageIndicator, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        wordCountView = TextView(this).apply {
            text = "· 全篇 0 字"
            textSize = 10.5f
            setTextColor(withAlphaPct(themeSub, 175))
            setPadding(dp(1f), dp(8f), dp(4f), dp(8f))
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
        }
        topRow.addView(wordCountView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        topRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val wallBtn = TextView(this).apply {
            text = "外观"
            textSize = 13f
            setTextColor(themeSub)
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            setOnClickListener { showWallpaperMenu(this) }
        }
        topRow.addView(wallBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val canvasBtn = TextView(this).apply {
            text = "画布"
            textSize = 13f
            setTextColor(themeSub)
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            setOnClickListener {
                flushSave()
                startActivity(
                    Intent(this@FinalEditActivity, FinalSceneActivity::class.java)
                        .putExtra("focusId", noteId)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
        }
        topRow.addView(canvasBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        undoBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_undo)
            setColorFilter(themeInk)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = null
            setPadding(dp(9f), dp(9f), dp(9f), dp(9f))
            setOnClickListener {
                performUndo()
            }
        }
        redoBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_redo)
            setColorFilter(themeInk)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = null
            setPadding(dp(9f), dp(9f), dp(9f), dp(9f))
            setOnClickListener {
                performRedo()
            }
        }
        topRow.addView(undoBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        topRow.addView(redoBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        UiControlTags.tag(wallBtn, "note.appearance")
        UiControlTags.tag(canvasBtn, "note.canvas")
        undoBtn?.let { UiControlTags.tag(it, "note.undo") }
        redoBtn?.let { UiControlTags.tag(it, "note.redo") }
        top.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        titleEdit = EditText(this).apply {
            hint = "标题"
            textSize = 20f
            setTextColor(themeInk)
            setHintTextColor(themeSub)
            setBackgroundColor(Color.TRANSPARENT)
            isSingleLine = true
            setPadding(dp(14f), dp(6f), dp(14f), dp(2f))
            setText(if (backMode) backTitleText else (note?.title ?: ""))
            hint = if (backMode) "背面标题" else "标题"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, before: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (backMode) backTitleText = s?.toString() ?: "" else note?.title = s?.toString() ?: ""
                    scheduleSave()
                }
            })
        }
        try {
            val tc = Settings.noteTitleColor(noteId)
            if (tc != 0) titleEdit.setTextColor(tc)
        } catch (_: Throwable) {}
        top.addView(titleEdit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // 画区确认条：画完矩形/多边形先进入待确认预览，点 ✔ 才写入 Article（一次撤销），✘ 丢弃。
        // 放在屏幕顶部标题下，键盘弹出也不遮挡；隐藏时 GONE 不占布局。
        val confirmBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(14f), dp(2f), dp(14f), dp(8f))
        }
        fun confirmButton(text: String, filled: Boolean, onClick: () -> Unit): TextView =
            TextView(this).apply {
                this.text = text
                textSize = 15f
                gravity = Gravity.CENTER
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                includeFontPadding = false
                minHeight = dp(44f)
                minWidth = dp(96f)
                setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
                isClickable = true
                isFocusable = true
                setTextColor(if (filled) themeBg else themeInk)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 22f * d
                    if (filled) {
                        setColor(themeAccent)
                    } else {
                        setColor(withAlphaPct(themeCard, 96))
                        setStroke(dp(1f).coerceAtLeast(1), withAlphaPct(themeSub, 70))
                    }
                }
                setOnClickListener { onClick() }
                com.sideroca.shinian.Touch.press(this, 0.96f)
            }
        val confirmUse = confirmButton("✔ 使用", filled = true) {
            if (!editor.confirmPendingFlowRegion()) {
                android.widget.Toast.makeText(this, "没有待确认的手画区域", android.widget.Toast.LENGTH_SHORT).show()
            }
            updateUndoButtons()
            updatePageIndicator()
        }
        val confirmCancel = confirmButton("✘ 取消", filled = false) {
            editor.cancelPendingFlowRegion()
        }
        UiControlTags.tag(confirmUse, "note.flow.confirm")
        UiControlTags.tag(confirmCancel, "note.flow.cancel")
        confirmBar.addView(confirmUse, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44f)))
        confirmBar.addView(confirmCancel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44f)).apply { marginStart = dp(10f) })
        flowConfirmBar = confirmBar
        root.addView(confirmBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        mediaCache = EditorMediaCache()
        formulaCache = EditorFormulaCache(this)
        editor = ShinianEditorView(this).apply {
            baseTypeface = try {
                com.sideroca.shinian.Fonts.typeface(this@FinalEditActivity, Settings.editorFont())
            } catch (_: Throwable) { android.graphics.Typeface.DEFAULT }
            val baseSp = try {
                Settings.noteFontBase(noteId).takeIf { it > 0f } ?: Settings.noteFontSize()
            } catch (_: Throwable) { 15f }
            baseFontPx = com.sideroca.shinian.SpUtil.spToPx(resources.displayMetrics, baseSp.coerceIn(8f, 48f))
            lineSpacingExtraPx = try { Settings.flowLineSpacingExtraDp().toFloat() * d } catch (_: Throwable) { 6f * d }
            paperColor = notePaperColor()
            val textPct = try { Settings.noteTextAlpha(noteId).coerceIn(0, 100) } catch (_: Throwable) { 100 }
            textColor = withAlphaPct(noteInkColor(), textPct)
            accentColor = themeAccent
            caretColor = themeAccent
            mediaPlaceholderColor = themeCard
            mediaBitmapProvider = { block, pl -> mediaCache?.bitmapFor(block, pl) }
            inlineObjectFillProvider = { obj -> foldFillBitmap(obj) }
            bookModeEnabled = Settings.bookPageMode()
            inlineObjectBitmapProvider = { obj, color, size ->
                formulaCache?.bitmapFor(obj, color, size) {
                    // 公式真实位图渲染完成后，把实际宽高/基线回写到 InlineObject（不再用字宽估算）
                    try {
                        if (obj.kind == "math") {
                            val bmp = formulaCache?.peek(obj, color, size)
                            val session = editor.currentSession()
                            if (bmp != null && session != null) {
                                val rawW = bmp.width / com.sideroca.shinian.MathSpan.RENDER_SCALE
                                val rawH = bmp.height / com.sideroca.shinian.MathSpan.RENDER_SCALE
                                if (rawW > 0f && rawH > 0f) {
                                    val display = obj.payload["display"] == "1"
                                    val maxW = editor.contentWidthForMedia() * if (display) 1f else 0.92f
                                    val sc = if (rawW > maxW && maxW > 0f) maxW / rawW else 1f
                                    val w = rawW * sc
                                    val h = rawH * sc
                                    val asc = -h * 0.78f
                                    val desc = h * 0.22f
                                    var target: BlockId? = null
                                    for ((bid, b) in session.article.blocks) {
                                        if (b is com.sideroca.shinian.core.model.TextBlock &&
                                            b.objects.any { it.id == obj.id }) { target = bid; break }
                                    }
                                    if (target != null && session.resizeInlineObject(target, obj.id, w, asc, desc)) {
                                        editor.notifyDocumentMutated()
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {}
                    editor.postInvalidateOnAnimation()
                }
            }
            setPadding(dp(20f), dp(10f), dp(20f), dp(160f))
            setOnFocusChangeListener { _, _ -> updateEditingChrome(lastImeOpen) }
            onFlowPendingConfirmationChanged = { pending ->
                flowConfirmBar?.visibility = if (pending) View.VISIBLE else View.GONE
            }
            onArticleChanged = {
                if (activeSearchMatch != null) {
                    activeSearchMatch = null
                    editor.clearSearchHighlight()
                }
                ensureAudioStillReferenced()
                scheduleSave()
                updateUndoButtons()
                panelController?.refresh()
                refreshSelectionBar()
                updatePageIndicator()
            }
            onCaretChanged = { panelController?.refresh(); updatePageIndicator(); updateEditingChrome(lastImeOpen) }
            onPageTurn = { next ->
                if (Settings.bookPageMode() && !pageTurnBusy) {
                    val target = editor.currentPage() + (if (next) 1 else -1)
                    val oldBmp = captureOuterBitmap()
                    val oldLive = buildMagicLiveSpecs()
                    val switched = if (next && target >= editor.pageCount()) {
                        // 已经是最后一页：往左滑自动新建一页空白页并翻过去
                        editor.newPageAndSwitch() != null
                    } else {
                        editor.goToPage(target)
                    }
                    if (oldBmp == null) {
                        if (switched) updatePageIndicator()
                    } else if (!switched) {
                        try { oldBmp.recycle() } catch (_: Throwable) {}
                    } else {
                        pageTurnBusy = true
                        updatePageIndicator()
                        outerRoot?.post {
                            outerRoot?.post {
                                val newBmp = captureOuterBitmap()
                                val newLive = buildMagicLiveSpecs()
                                val root = outerRoot
                                if (root != null && newBmp != null) {
                                    try {
                                        val magic = com.sideroca.shinian.magic.MagicPaperView(this@FinalEditActivity)
                                        root.addView(magic, FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT
                                        ))
                                        magicPaperView = magic
                                        magic.listener = object : com.sideroca.shinian.magic.MagicPaperView.Listener {
                                            override fun onTurnFinished() {
                                                try { root.removeView(magic) } catch (_: Throwable) {}
                                                try { magic.shutdown() } catch (_: Throwable) {}
                                                if (magicPaperView === magic) magicPaperView = null
                                                pageTurnBusy = false
                                            }
                                            override fun onTurnCancelled() {
                                                try { root.removeView(magic) } catch (_: Throwable) {}
                                                try { magic.shutdown() } catch (_: Throwable) {}
                                                if (magicPaperView === magic) magicPaperView = null
                                                pageTurnBusy = false
                                            }
                                        }
                                        magic.beginTurn(
                                            com.sideroca.shinian.magic.TurnSpec(
                                                oldPage = oldBmp,
                                                newPage = newBmp,
                                                forward = next,
                                                oldLive = oldLive,
                                                newLive = newLive,
                                                durationMs = if (next) 420L else 380L,
                                                paperColor = notePaperColor()
                                            )
                                        )
                                    } catch (_: Throwable) {
                                        // 魔法报纸 GL 失败时退回静态卷页覆盖层
                                        try { oldBmp.recycle() } catch (_: Throwable) {}
                                        try { newBmp.recycle() } catch (_: Throwable) {}
                                        pageTurnBusy = false
                                    }
                                } else {
                                    try { oldBmp.recycle() } catch (_: Throwable) {}
                                    try { newBmp?.recycle() } catch (_: Throwable) {}
                                    pageTurnBusy = false
                                }
                            }
                        }
                    }
                }
            }
            onSelectionChanged = {
                panelController?.refresh()
                refreshSelectionBar()
            }
            onMediaTap = { id, _ -> showMediaFullscreen(id) }
            onVideoSoundTap = { id ->
                val audible = videoLayer?.isAudible(id) == true
                videoLayer?.setMuted(id, audible)
                val msg = if (audible) "已静音" else "声音已开启"
                android.widget.Toast.makeText(this@FinalEditActivity, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
            onMediaLongPress = { id, _ -> showMediaCard(id) }
            onInlineObjectTap = { bid, obj -> handleInlineObjectTap(bid, obj) }
            onInlineObjectLongPress = { bid, obj ->
                if (obj.kind == "fold") showFoldStyleCard(bid, obj) else handleInlineObjectTap(bid, obj)
            }
            onTextDeleteFx = { snippet, items ->
                val root = outerRoot
                if (root != null && snippet.isNotEmpty() && items.isNotEmpty()) {
                    try { com.sideroca.shinian.fx.BurnSound.play(this@FinalEditActivity) } catch (_: Throwable) {}
                    val le = IntArray(2)
                    val lo = IntArray(2)
                    editor.getLocationOnScreen(le)
                    root.getLocationOnScreen(lo)
                    val dx = (le[0] - lo[0]).toFloat()
                    val dy = (le[1] - lo[1]).toFloat()
                    val shifted = items.map { com.sideroca.shinian.fx.BurnFx.GlyphPos(it.x + dx, it.y + dy, it.size) }
                    val ov = BurnOverlayView(this@FinalEditActivity)
                    root.addView(ov, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                    ov.onFinished = { try { root.removeView(ov) } catch (_: Throwable) {} }
                    ov.startTextBurn(snippet, shifted)
                }
            }
            onOutsidePanelTap = {
                val pv = panelView
                if (pv != null && pv.isDrawerOpen) {
                    pv.setDrawerOpen(false)
                    // 面板本身没显示时（键盘已收）只是把残留抽屉状态收掉，不吞这次点空白
                    pv.visibility == View.VISIBLE
                } else false
            }
        }
        val editorHost = FrameLayout(this)
        scroll.addView(editorHost, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        editorHost.addView(editor, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val vLayer = EditorVideoLayer(editorHost, editor)
        videoLayer = vLayer
        val gLayer = EditorGifLayer(editorHost, editor)
        gifLayer = gLayer
        val chromeView = EditorChromeView(this, editor)
        chromeLayer = chromeView
        editorHost.addView(chromeView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        editor.attachChromeOverlay(chromeView)
        editor.onLayoutChanged = { syncMediaLayers() }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val selRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
            setBackgroundColor(themeCard)
        }
        fun selButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 14.5f
            gravity = Gravity.CENTER
            minHeight = dp(46f)
            setTextColor(themeInk)
            background = ContextCompat.getDrawable(this@FinalEditActivity, R.drawable.bg_btn_line)
            setPadding(dp(4f), dp(11f), dp(4f), dp(11f))
            isClickable = true
            setOnClickListener { onClick() }
            com.sideroca.shinian.Touch.press(this, 0.96f)
        }
        listOf<Pair<String, () -> Unit>>(
            "扩选" to { editor.expandSelectionNow() },
            "全选" to { editor.selectAllNow() },
            "复制" to { copySelection() },
            "剪切" to { copySelection(); editor.deleteSelectionNow() },
            "粘贴" to { pasteFromClipboard() },
            "删除" to { editor.deleteSelectionNow() },
            "吞噬" to { deleteSelectionWithHole() },
            "分享" to { shareSelection() }
        ).forEachIndexed { i, (label, action) ->
            val b = selButton(label, action)
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.marginStart = dp(6f)
            selRow.addView(b, lp)
        }
        // 选中文字颜色显示（单色/多色都显示，默认色与显式字色分开）。
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(5f), dp(12f), dp(1f))
            setBackgroundColor(themeCard)
            visibility = View.GONE
        }
        selectionColorRow = colorRow
        // 第一面板常用三按钮（按使用频次/可配置偏好显示 3 个，不再是固定的字距/字体/搜索）。
        val selExtra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(2f), dp(8f), 0)
            setBackgroundColor(themeCard)
        }
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        selectionQuickRow = quickRow
        selExtra.addView(quickRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val linkChip = EditorUiKit.chip(this, "打开链接", selected = true) { openSelectedLink() }
        selExtra.addView(linkChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        linkChip.visibility = View.GONE
        selectionLinkChip = linkChip
        val quickSettings = EditorUiKit.chip(this, "常用设置") { showSelectionQuickToolsConfig() }
        selExtra.addView(quickSettings, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        val selHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themePanel)
            addView(colorRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(selExtra, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(selRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        selectionBar = selHost
        UiControlTags.tag(selHost, "note.surface.selectionbar")
        root.addView(selectionBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val panel = EditorToolPanel(this)
        panelView = panel
        com.sideroca.shinian.ui.UiControlTags.tag(panel, "note.surface.panel")
        val cardPct = try { Settings.cardOpacity("note").coerceIn(0, 100) } catch (_: Throwable) { 100 }
        panel.applyTheme(
            withAlphaPct(themePanel, cardPct), themePanelText, themeAccent,
            panelSub = themePanelSub, barBg = themeBarBg, barText = themeBarText
        )
        try {
            if (Settings.hasPanelWallpaper(this)) {
                Settings.decode(Settings.panelWallpaperFile(this).absolutePath, 1600)?.let { panel.setPanelWallpaper(it) }
            }
        } catch (_: Throwable) {}
        val panelLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = if (lastImeBottomInset > lastBarsBottomInset + 1) 0
            else try { dp(Settings.flowPanelBottomMarginDp().toFloat()) } catch (_: Throwable) { dp(50f) }
        }
        root.addView(panel, panelLp)
        panelController = EditorPanelController(
            panel = panel,
            getSession = { editor.currentSession() },
            onChanged = { editor.notifyDocumentMutated() },
            onCustomTool = { id -> handleCustomTool(id) },
            onCustomLongTool = { id -> handleCustomLongTool(id) },
            onDefaultsChanged = { editor.refreshTextDefaults() },
            getNoteId = { noteId },
            onPaperAutoChanged = { refreshAutoPaper() }
        )

        selectionBar?.visibility = View.GONE
        updateEditingChrome(lastImeOpen)

        val outer = FrameLayout(this).apply { setBackgroundColor(themeBg) }
        outerRoot = outer
        val bgVideo = TextureView(this).apply {
            visibility = View.GONE
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    if (!bgVideoPath.isNullOrBlank()) prepareBgVideo()
                }
                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    applyBgVideoMatrix()
                }
                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                    releaseBgVideoPlayer()
                    return true
                }
                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
            }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyBgVideoMatrix() }
        }
        bgVideoView = bgVideo
        outer.addView(bgVideo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val bgImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        bgImageView = bgImage
        bgImage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (DynamicWall.kind(note?.wall ?: "") == "gif") applyNoteGifMatrix()
        }
        outer.addView(bgImage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val scrim = View(this).apply { visibility = View.GONE }
        bgScrimView = scrim
        outer.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outer.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // 书页模式：右下角浮动小页码（不参与触摸/布局，不与正文内容互相影响）
        val badge = TextView(this).apply {
            textSize = 11f
            setTextColor(withAlphaPct(themeSub, 150))
            includeFontPadding = false
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
        }
        bookPageBadge = badge
        outer.addView(
            badge,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                rightMargin = dp(12f)
                bottomMargin = dp(12f)
            }
        )
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (::editor.isInitialized && scroll.height > 0 && editor.minimumHeight != scroll.height) {
                editor.minimumHeight = scroll.height
                editor.requestLayout()
            }
        }
        applyNoteWallpaper()
        setContentView(outer)
        try {
            UiControlRuntime.migrateLegacySkinIfNeeded(this)
            uiPageActions.register("note.appearance") { showWallpaperMenu(findViewById(android.R.id.content)); true }
            uiPageActions.register("note.canvas") {
                flushSave()
                startActivity(
                    Intent(this@FinalEditActivity, com.sideroca.shinian.editor.scene.FinalSceneActivity::class.java)
                        .putExtra("focusId", noteId)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                true
            }
            uiPageActions.register("note.undo") {
                performUndo()
                true
            }
            uiPageActions.register("note.redo") {
                performRedo()
                true
            }
            // 底部工具面板动作也登记到动作表：命中层/改绑动作时可执行（直接点击仍走原面板逻辑）
            try {
                for (spec in com.sideroca.shinian.editor.panel.EditorPanelSpecs.defaultTools()) {
                    val actionId = "editor.tool.${spec.id}"
                    if (!uiPageActions.has(actionId)) {
                        uiPageActions.register(actionId) {
                            panelController?.invokeTool(spec.id) == true
                        }
                    }
                }
            } catch (_: Throwable) {}
            UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.NOTE_PAGE)
            UiHitOverlay.install(findViewById(android.R.id.content), UiControlRuntime.NOTE_PAGE, uiPageActions)
            applyNotePaperSurfaceFromRuntime()
        } catch (_: Throwable) {}
        try {
            outer.post {
                try {
                    UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.NOTE_PAGE)
                    applyNotePaperSurfaceFromRuntime()
                } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {}
        ViewCompat.requestApplyInsets(root)
    }

    private fun applyNotePaperSurfaceFromRuntime() {
        if (!::editor.isInitialized) return
        val pack = try { UiControlRuntime.loadPack(this) } catch (_: Throwable) {
            com.sideroca.shinian.core.ui.UiPack()
        }
        val desc = UiControlRuntime.descriptors(this, UiControlRuntime.NOTE_PAGE)
            .firstOrNull { it.controlId == "note.surface.paper" }
        // 统一 Surface 解析：显式 override → 默认基线 → UiPack.wallpapers["note"] → 无
        val spec = com.sideroca.shinian.core.ui.UiSurfaceResolver.resolve(
            pack = pack,
            controlId = "note.surface.paper",
            descriptor = desc,
            wallpaperKey = "note"
        )
        if (!spec.hasContent) {
            editor.applyPaperSurface(null, null)
            autoPaperSurfaceSource = null
            refreshAutoPaper()
            return
        }
        var bmp: android.graphics.Bitmap? = null
        var sourceFile: File? = null
        if (spec.imagePath.isNotBlank()) {
            try {
                val f = File(spec.imagePath).let { if (it.isAbsolute) it else File(filesDir, spec.imagePath) }
                sourceFile = f
                if (f.exists() && f.length() > 0) bmp = BitmapFactory.decodeFile(f.absolutePath)
            } catch (_: Throwable) {}
        }
        editor.applyPaperSurface(bmp, spec.fillColor)
        autoPaperSurfaceSource = when {
            bmp != null -> AutoPaperSource.BitmapRef(
                "ui_paper|${sourceFile?.absolutePath.orEmpty()}|${sourceFile?.length() ?: 0}|${sourceFile?.lastModified() ?: 0}|${bmp.width}x${bmp.height}",
                bmp
            )
            spec.fillColor != null -> AutoPaperSource.SolidColor(spec.fillColor)
            else -> null
        }
        refreshAutoPaper()
    }

    private fun applyNoteGifMatrix() {
        val bg = bgImageView ?: return
        val n = note ?: return
        if (DynamicWall.kind(n.wall) != "gif") return
        val dr = bg.drawable ?: return
        val w = dr.intrinsicWidth
        val h = dr.intrinsicHeight
        if (bg.width <= 0 || bg.height <= 0 || w <= 0 || h <= 0) return
        bg.scaleType = ImageView.ScaleType.MATRIX
        bg.imageMatrix = DynamicWall.imageViewCropMatrix(
            bg.width, bg.height, w, h,
            Settings.noteGifCropZ(noteId),
            Settings.noteGifCropX(noteId),
            Settings.noteGifCropY(noteId)
        )
    }

    private fun applyNoteWallpaper() {
        val bgImage = bgImageView ?: return
        val scrim = bgScrimView ?: return
        val n = note
        if (n == null || !::editor.isInitialized) return
        val wall = n.wall
        val kind = DynamicWall.kind(wall)
        bgAnimatedDrawable = null
        releaseBgVideoPlayer()
        bgVideoPath = null
        bgVideoView?.visibility = View.GONE
        bgImage.visibility = View.GONE
        bgImage.setImageDrawable(null)
        bgImage.scaleType = ImageView.ScaleType.CENTER_CROP
        bgImage.imageMatrix = null
        autoPaperWallpaperSource = null

        fun showScrim() {
            val pct = try { Settings.noteScrim(noteId).coerceIn(0, 100) } catch (_: Throwable) { 0 }
            val a = (pct * 255 / 100).coerceIn(0, 255)
            scrim.setBackgroundColor(Color.argb(a, Color.red(themeBg), Color.green(themeBg), Color.blue(themeBg)))
            scrim.visibility = if (a > 0) View.VISIBLE else View.GONE
        }

        if (kind == "video" && bgVideoView != null) {
            val f = DynamicWall.noteFile(filesDir, wall, noteId)
            if (!f.exists() || f.length() <= 0) {
                scrim.visibility = View.GONE
                editor.drawPaperBackground = true
                editor.paperColor = notePaperColor()
                refreshAutoPaper()
                return
            }
            bgVideoPath = f.absolutePath
            bgVideoW = 0
            bgVideoH = 0
            val tv = bgVideoView
            tv?.visibility = View.VISIBLE
            if (tv != null && tv.isAvailable) prepareBgVideo()
            showScrim()
            editor.drawPaperBackground = false
            autoPaperWallpaperSource = AutoPaperSource.ImageFile(f, "video")
            refreshAutoPaper()
            return
        }
        if (kind == "gif") {
            val f = DynamicWall.noteFile(filesDir, wall, noteId)
            val dr = if (f.exists() && f.length() > 0) DynamicWall.decodeDrawable(f) else null
            if (dr != null) {
                bgImage.scaleType = ImageView.ScaleType.MATRIX
                bgImage.setImageDrawable(dr)
                bgImage.visibility = View.VISIBLE
                if (dr is AnimatedImageDrawable) {
                    bgAnimatedDrawable = dr
                    try {
                        dr.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        dr.start()
                    } catch (_: Throwable) {}
                }
                bgImage.post { applyNoteGifMatrix() }
                showScrim()
                editor.drawPaperBackground = false
                autoPaperWallpaperSource = AutoPaperSource.ImageFile(f, "gif")
                refreshAutoPaper()
                return
            }
        }
        var drawable: android.graphics.drawable.Drawable? = null
        try {
            if (wall.isNotBlank() && wall != "none" && kind.isEmpty()) {
                val custom = File(filesDir, "wallnote_${noteId}.jpg")
                drawable = Settings.drawableFor(this, wall, custom, "note")
            }
        } catch (_: Throwable) {
            drawable = null
        }
        if (drawable == null) {
            scrim.visibility = View.GONE
            editor.drawPaperBackground = true
            editor.paperColor = notePaperColor()
            refreshAutoPaper()
            return
        }
        val d = drawable
        bgImage.setImageDrawable(d)
        bgImage.visibility = View.VISIBLE
        showScrim()
        editor.drawPaperBackground = false
        autoPaperWallpaperSource = when {
            d is WallDrawable -> {
                val custom = File(filesDir, "wallnote_${noteId}.jpg")
                val key = "wall_bmp|$wall|$noteId|${custom.length()}|${custom.lastModified()}|${Settings.paperColor("note")}"
                AutoPaperSource.BitmapRef(key, d.bmp)
            }
            d is android.graphics.drawable.BitmapDrawable -> {
                val bmp = d.bitmap
                if (bmp != null) AutoPaperSource.BitmapRef("wall_bmp|$wall|$noteId|${bmp.width}x${bmp.height}", bmp) else null
            }
            else -> AutoPaperSource.DrawableRef("wall_drawable|$wall|$noteId|${Settings.paperColor("note")}", d)
        }
        refreshAutoPaper()
    }

    /**
     * 自动可读性纸底刷新：壁纸/背景图来源、主题变化或设置改动时调用。
     * 亮度图只在来源 key 变化时后台采样一次并缓存；其它变化只重算 profile/直接清空。
     */
    private fun refreshAutoPaper() {
        if (!::editor.isInitialized) return
        val enabled = try { Settings.notePaperBackdrop(noteId) } catch (_: Throwable) { false }
        val source = autoPaperWallpaperSource ?: autoPaperSurfaceSource
        if (!enabled || source == null) {
            autoPaperToken++
            editor.applyAutoPaper(null)
            return
        }
        val token = ++autoPaperToken
        val basePaper = try { Settings.paperColor("note") } catch (_: Throwable) { themeBg }
        val customColor = try { Settings.paperVeilColor() } catch (_: Throwable) { 0 }
        val height = try { Settings.paperVeilHeight() } catch (_: Throwable) { 35 }
        val strength = try { Settings.notePaperAutoStrength(noteId) } catch (_: Throwable) { 70 }
        val threshold = try { Settings.paperVeilThresholdX10() / 10f } catch (_: Throwable) { 4.5f }
        val scrimPct = try { Settings.noteScrim(noteId) } catch (_: Throwable) { 0 }
        val scrimColor = themeBg
        val textColor = editor.textColor
        val cached = autoPaperCache.peek(source.key)
        if (cached != null) {
            val profile = PaperReadability.analyze(
                wallpaper = cached, basePaperColor = basePaper, textColor = textColor,
                customVeilColor = customColor, veilHeightPct = height, strengthPct = strength,
                threshold = threshold, scrimPct = scrimPct, scrimColor = scrimColor, userEnabled = true
            )
            editor.applyAutoPaper(if (profile.enabled) PaperAutoContext(cached, profile, scrimPct, scrimColor) else null)
            return
        }
        editor.applyAutoPaper(null)
        val sourceKey = source.key
        Thread {
            val luma = AutoPaperSampler.sample(source, maxSide = 64)
            val profile = if (luma != null) {
                PaperReadability.analyze(
                    wallpaper = luma, basePaperColor = basePaper, textColor = textColor,
                    customVeilColor = customColor, veilHeightPct = height, strengthPct = strength,
                    threshold = threshold, scrimPct = scrimPct, scrimColor = scrimColor, userEnabled = true
                )
            } else null
            runOnUiThread {
                if (token != autoPaperToken || isFinishing || isDestroyed || !::editor.isInitialized) return@runOnUiThread
                if (luma != null && profile != null) {
                    autoPaperCache.put(sourceKey, luma)
                    editor.applyAutoPaper(if (profile.enabled) PaperAutoContext(luma, profile, scrimPct, scrimColor) else null)
                } else {
                    autoPaperCache.clear()
                    editor.applyAutoPaper(null)
                }
            }
        }.start()
    }

    private fun prepareBgVideo() {
        val tv = bgVideoView ?: return
        val st = tv.surfaceTexture ?: return
        val path = bgVideoPath ?: return
        if (path.isBlank() || !File(path).exists()) return
        releaseBgVideoPlayer()
        try {
            val sf = Surface(st)
            bgVideoSurface = sf
            val mp = MediaPlayer()
            bgVideoPlayer = mp
            mp.setDataSource(path)
            mp.isLooping = true
            mp.setVolume(1f, 1f)
            mp.setSurface(sf)
            mp.setOnVideoSizeChangedListener { _, w, h ->
                bgVideoW = w
                bgVideoH = h
                applyBgVideoMatrix()
            }
            mp.setOnPreparedListener { p ->
                bgVideoPrepared = true
                if (p.videoWidth > 0 && p.videoHeight > 0) {
                    bgVideoW = p.videoWidth
                    bgVideoH = p.videoHeight
                }
                applyBgVideoMatrix()
                try {
                    if (!isFinishing && !isDestroyed) p.start()
                } catch (_: Throwable) {}
            }
            mp.setOnErrorListener { _, _, _ ->
                bgVideoView?.visibility = View.GONE
                if (::editor.isInitialized) {
                    editor.drawPaperBackground = true
                    editor.paperColor = notePaperColor()
                }
                true
            }
            mp.prepareAsync()
        } catch (_: Throwable) {
            bgVideoView?.visibility = View.GONE
            releaseBgVideoPlayer()
        }
    }

    private fun applyBgVideoMatrix() {
        val tv = bgVideoView ?: return
        val vw = tv.width
        val vh = tv.height
        if (vw <= 0 || vh <= 0 || bgVideoW <= 0 || bgVideoH <= 0) return
        val m = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            // 横屏展示更多原画面：contain 完整显示，不沿用竖屏的紧裁切。
            DynamicWall.videoContainMatrix(vw, vh, bgVideoW, bgVideoH)
        } else {
            // 竖屏：centerCrop 铺满整个屏幕（含状态栏/导航栏区域）；默认中心，保留取景设置。
            DynamicWall.videoMatrix(
                vw, vh, bgVideoW, bgVideoH,
                Settings.noteDynCropZ(noteId),
                Settings.noteDynCropX(noteId),
                Settings.noteDynCropY(noteId)
            )
        }
        tv.setTransform(m)
    }

    private fun releaseBgVideoPlayer() {
        bgVideoPrepared = false
        val p = bgVideoPlayer
        bgVideoPlayer = null
        try { if (p?.isPlaying == true) p.stop() } catch (_: Throwable) {}
        try { p?.setSurface(null) } catch (_: Throwable) {}
        try { p?.release() } catch (_: Throwable) {}
        try { bgVideoSurface?.release() } catch (_: Throwable) {}
        bgVideoSurface = null
    }

    private fun showWallpaperMenu(anchor: View) {
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "笔记外观"))
        box.addView(EditorUiKit.hint(this, "给这篇笔记换一张纸，或者配一段背景声。"))

        val wall = note?.wall ?: ""
        val wallKind = DynamicWall.kind(wall)
        val current = when {
            wallKind == "video" -> "video"
            wallKind == "gif" -> "gif"
            wall.isNotBlank() && wall != "none" -> "image"
            else -> "default"
        }

        fun smallSection(text: String): TextView = TextView(this).apply {
            this.text = text
            textSize = 11.5f
            letterSpacing = 0.08f
            setTextColor(withAlphaPct(themeSub, 78))
            setPadding(dp(2f), dp(8f), 0, dp(5f))
        }

        var popup: android.widget.PopupWindow? = null

        fun iconCircle(glyph: String, active: Boolean): TextView = TextView(this).apply {
            text = glyph
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(if (active) themeAccent else themeSub)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(withAlphaPct(if (active) themeAccent else themeInk, if (active) 28 else 14))
            }
        }

        fun tile(glyph: String, title: String, desc: String, selected: Boolean, onClick: () -> Unit): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@FinalEditActivity, if (selected) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                isClickable = true
                setPadding(dp(11f), dp(9f), dp(10f), dp(9f))
                setOnClickListener { popup?.dismiss(); onClick() }
                com.sideroca.shinian.Touch.press(this, 0.96f)
                val topRow = LinearLayout(this@FinalEditActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                topRow.addView(iconCircle(glyph, selected), LinearLayout.LayoutParams(dp(30f), dp(30f)))
                topRow.addView(TextView(this@FinalEditActivity).apply {
                    text = title
                    textSize = 13.5f
                    setTextColor(if (selected) themeAccent else themeInk)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f) })
                addView(topRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(TextView(this@FinalEditActivity).apply {
                    text = desc
                    textSize = 10.5f
                    setTextColor(withAlphaPct(themeSub, 85))
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(5f), 0, 0)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }

        fun row(vararg children: View): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for ((i, v) in children.withIndex()) {
                addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(6f)
                })
            }
        }

        box.addView(smallSection("背景"))
        box.addView(row(
            tile("▧", "图片背景", "相册选择 · 手动取景", current == "image") { wallpaperPicker.launch("image/*") },
            tile("◈", "动态图背景", "GIF / 动态 WebP / APNG", current == "gif") { dynamicGifPicker.launch("image/*") }
        ))
        box.addView(row(
            tile("▶", "视频背景", "静音循环 · 铺满屏幕", current == "video") { dynamicVideoPicker.launch("video/*") },
            tile("↺", "恢复默认", "回到笔记纸色背景", current == "default") {
                note?.wall = ""
                scheduleSave()
                applyNoteWallpaper()
            }
        ), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6f)
        })
        fun navRow(glyph: String, title: String, desc: String, active: Boolean, spinIcon: Boolean = false, onClick: () -> Unit): LinearLayout =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@FinalEditActivity, if (active) R.drawable.bg_chip_on else R.drawable.bg_btn_line)
                isClickable = true
                setPadding(dp(11f), dp(9f), dp(11f), dp(9f))
                setOnClickListener { popup?.dismiss(); onClick() }
                com.sideroca.shinian.Touch.press(this, 0.96f)
                val icon = iconCircle(glyph, active)
                addView(icon, LinearLayout.LayoutParams(dp(30f), dp(30f)))
                if (spinIcon) startDiscSpin(icon)
                val texts = LinearLayout(this@FinalEditActivity).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(TextView(this@FinalEditActivity).apply {
                    text = title
                    textSize = 13.5f
                    setTextColor(if (active) themeAccent else themeInk)
                    typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                    includeFontPadding = false
                })
                texts.addView(TextView(this@FinalEditActivity).apply {
                    text = desc
                    textSize = 10.5f
                    setTextColor(withAlphaPct(themeSub, 85))
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(5f), 0, 0)
                })
                addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f) })
                addView(TextView(this@FinalEditActivity).apply {
                    text = "›"
                    textSize = 22f
                    setTextColor(withAlphaPct(themeSub, 70))
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(4f)
                })
            }

        if (wallKind == "video") {
            box.addView(navRow("▣", "背景视频取景", noteBgCropSummaryText(), false) { launchNoteBgVideoCrop() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        } else if (wallKind == "gif") {
            box.addView(navRow("▣", "背景动态图取景", noteBgGifCropSummaryText(), false) { launchNoteBgGifCrop() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        }

        box.addView(smallSection("排版"))
        val contourCheck = CheckBox(this).apply {
            text = "统一轮廓绕排（已默认启用）"
            textSize = 13f
            setTextColor(themeInk)
            isChecked = true
            isEnabled = false
            setPadding(0, dp(4f), 0, dp(2f))
        }
        box.addView(contourCheck)
        box.addView(EditorUiKit.hint(this, "文字每行按媒体真实轮廓（旋转/凹口/洞/多边形/圆形）逐行绕排；旧“按形状绕排”开关已并入统一轮廓，不再提供关闭回退。"))
        val keepColor = try { Settings.keepTextColorOnReopen() } catch (_: Throwable) { true }
        val keepColorCheck = CheckBox(this).apply {
            text = "退出前字色配置保留到下次进入"
            textSize = 13f
            setTextColor(themeInk)
            isChecked = keepColor
            setPadding(0, dp(4f), 0, dp(2f))
        }
        keepColorCheck.setOnCheckedChangeListener { _, checked ->
            try { Settings.setKeepTextColorOnReopen(checked) } catch (_: Throwable) {}
            try { if (::editor.isInitialized) editor.refreshTextDefaults() } catch (_: Throwable) {}
        }
        box.addView(keepColorCheck)
        box.addView(EditorUiKit.hint(this, "画区轮廓常驻隐藏、自动纸底强度、首页封面与声音已分别移到「画区」面板、「纸底」卡片与首页长按封面卡片。"))

        box.addView(smallSection("自动可读性纸底"))
        val autoPaperOn = try { Settings.notePaperBackdrop(noteId) } catch (_: Throwable) { false }
        val autoPaperCheck = CheckBox(this).apply {
            text = "按壁纸对比度自动垫纸底"
            textSize = 13f
            setTextColor(themeInk)
            isChecked = autoPaperOn
            setPadding(0, dp(4f), 0, dp(2f))
        }
        autoPaperCheck.setOnCheckedChangeListener { _, checked ->
            try { Settings.setNotePaperBackdrop(noteId, checked) } catch (_: Throwable) {}
            refreshAutoPaper()
        }
        box.addView(autoPaperCheck)
        box.addView(EditorUiKit.hint(this, "默认关闭；只给对比度不足的段落垫主题纸色/自定义纸底色，手动纸底优先；不改排版、不挡字。"))
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, anchor, "card.note.appearance", box)
    }

    private fun setCoverVideo(uri: Uri) {
        val dest = DynamicWall.coverFile(filesDir, DynamicWall.PAGE_VIDEO, noteId)
        com.sideroca.shinian.VideoPlayback.release("card:$noteId", null)
        if (!DynamicWall.copyUri(this, uri, dest)) {
            android.widget.Toast.makeText(this, "封面视频读取失败", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        coverVideoCropResult.launch(
            Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                .putExtra("video", dest.absolutePath)
                .putExtra("aspect", com.sideroca.shinian.HomeCardSpec.aspectFor(noteId))
                .putExtra("shape", com.sideroca.shinian.HomeCardSpec.shapeFor(noteId))
                .putExtra("radiusDp", com.sideroca.shinian.HomeCardSpec.radiusDpFor(noteId))
                .putExtra("focusX", Settings.noteCoverCropX(noteId))
                .putExtra("focusY", Settings.noteCoverCropY(noteId))
                .putExtra("zoom", Settings.noteCoverCropZ(noteId))
        )
    }

    private fun coverSummaryText(): String {
        val c = Settings.noteCoverWall(noteId)
        val f = DynamicWall.coverFile(filesDir, c, noteId)
        return when {
            DynamicWall.kind(c).isNotEmpty() && f.exists() && f.length() > 0 -> "独立封面视频 · 点击更改"
            DynamicWall.kind(note?.wall ?: "").isNotEmpty() -> "跟随笔记内部视频 · 点击可另选"
            else -> "未设置 · 点击选择封面视频"
        }
    }

    private fun coverCropSummaryText(): String {
        val c = Settings.noteCoverWall(noteId)
        val cf = DynamicWall.coverFile(filesDir, c, noteId)
        if (DynamicWall.kind(c) == "video" && cf.exists() && cf.length() > 0) return "当前调整：独立封面视频（卡片形状）"
        val wall = note?.wall ?: ""
        val nf = DynamicWall.noteFile(filesDir, wall, noteId)
        if (DynamicWall.kind(wall) == "video" && nf.exists() && nf.length() > 0) return "当前调整：笔记内部视频封面（卡片形状）"
        if (DynamicWall.kind(wall) == "gif" && nf.exists() && nf.length() > 0) return "当前调整：笔记内部动态图封面（卡片形状）"
        return "当前没有封面媒体"
    }

    private fun noteBgCropSummaryText(): String {
        val wall = note?.wall ?: ""
        val nf = DynamicWall.noteFile(filesDir, wall, noteId)
        return if (DynamicWall.kind(wall) == "video" && nf.exists() && nf.length() > 0)
            "当前调整：笔记背景视频（全屏）" else "当前没有笔记视频背景"
    }

    private fun noteBgGifCropSummaryText(): String {
        val wall = note?.wall ?: ""
        val nf = DynamicWall.noteFile(filesDir, wall, noteId)
        return if (DynamicWall.kind(wall) == "gif" && nf.exists() && nf.length() > 0)
            "当前调整：笔记背景动态图（全屏）" else "当前没有笔记动态图背景"
    }

    private fun launchNoteBgGifCrop() {
        val wall = note?.wall ?: ""
        val nf = DynamicWall.noteFile(filesDir, wall, noteId)
        if (DynamicWall.kind(wall) == "gif" && nf.exists() && nf.length() > 0) {
            noteGifCropResult.launch(
                Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                    .putExtra("video", nf.absolutePath)
                    .putExtra("aspect", DynamicWall.windowAspect(this))
                    .putExtra("shape", "rect")
                    .putExtra("radiusDp", 0f)
                    .putExtra("focusX", Settings.noteGifCropX(noteId))
                    .putExtra("focusY", Settings.noteGifCropY(noteId))
                    .putExtra("zoom", Settings.noteGifCropZ(noteId))
            )
            return
        }
        android.widget.Toast.makeText(this, "当前没有笔记动态图背景可调整", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun launchCoverVideoCrop() {
        val c = Settings.noteCoverWall(noteId)
        val cf = DynamicWall.coverFile(filesDir, c, noteId)
        if (DynamicWall.kind(c) == "video" && cf.exists() && cf.length() > 0) {
            coverVideoCropResult.launch(
                Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                    .putExtra("video", cf.absolutePath)
                    .putExtra("aspect", com.sideroca.shinian.HomeCardSpec.aspectFor(noteId))
                    .putExtra("shape", com.sideroca.shinian.HomeCardSpec.shapeFor(noteId))
                    .putExtra("radiusDp", com.sideroca.shinian.HomeCardSpec.radiusDpFor(noteId))
                    .putExtra("focusX", Settings.noteCoverCropX(noteId))
                    .putExtra("focusY", Settings.noteCoverCropY(noteId))
                    .putExtra("zoom", Settings.noteCoverCropZ(noteId))
            )
            return
        }
        val wall = note?.wall ?: ""
        val nf = DynamicWall.noteFile(filesDir, wall, noteId)
        if (DynamicWall.kind(wall) == "video" && nf.exists() && nf.length() > 0) {
            cardVideoCropResult.launch(
                Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                    .putExtra("video", nf.absolutePath)
                    .putExtra("aspect", com.sideroca.shinian.HomeCardSpec.aspectFor(noteId))
                    .putExtra("shape", com.sideroca.shinian.HomeCardSpec.shapeFor(noteId))
                    .putExtra("radiusDp", com.sideroca.shinian.HomeCardSpec.radiusDpFor(noteId))
                    .putExtra("focusX", Settings.noteCardVideoCropX(noteId))
                    .putExtra("focusY", Settings.noteCardVideoCropY(noteId))
                    .putExtra("zoom", Settings.noteCardVideoCropZ(noteId))
            )
            return
        }
        if (DynamicWall.kind(wall) == "gif" && nf.exists() && nf.length() > 0) {
            cardGifCropResult.launch(
                Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                    .putExtra("video", nf.absolutePath)
                    .putExtra("aspect", com.sideroca.shinian.HomeCardSpec.aspectFor(noteId))
                    .putExtra("shape", com.sideroca.shinian.HomeCardSpec.shapeFor(noteId))
                    .putExtra("radiusDp", com.sideroca.shinian.HomeCardSpec.radiusDpFor(noteId))
                    .putExtra("focusX", Settings.noteCardGifCropX(noteId))
                    .putExtra("focusY", Settings.noteCardGifCropY(noteId))
                    .putExtra("zoom", Settings.noteCardGifCropZ(noteId))
            )
            return
        }
        android.widget.Toast.makeText(this, "当前没有封面媒体可调整", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun launchNoteBgVideoCrop() {
        val wall = note?.wall ?: ""
        val nf = DynamicWall.noteFile(filesDir, wall, noteId)
        if (DynamicWall.kind(wall) == "video" && nf.exists() && nf.length() > 0) {
            noteVideoCropResult.launch(
                Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                    .putExtra("video", nf.absolutePath)
                    .putExtra("aspect", DynamicWall.windowAspect(this))
                    .putExtra("shape", "rect")
                    .putExtra("radiusDp", 0f)
                    .putExtra("focusX", Settings.noteDynCropX(noteId))
                    .putExtra("focusY", Settings.noteDynCropY(noteId))
                    .putExtra("zoom", Settings.noteDynCropZ(noteId))
            )
            return
        }
        android.widget.Toast.makeText(this, "当前没有笔记视频背景可调整", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun showCoverVideoDialog(anchor: View) {
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "封面视频"))
        box.addView(EditorUiKit.hint(this, "只改首页卡片缩略图，跟随笔记内部视频或单独选一条。"))
        var popup: android.widget.PopupWindow? = null
        fun act(label: String, run: () -> Unit) {
            box.addView(EditorUiKit.actionButton(this, label) { popup?.dismiss(); run() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        }
        act("跟随笔记内部视频（默认）") {
            Settings.setNoteCoverWall(noteId, "")
            com.sideroca.shinian.VideoPlayback.release("card:$noteId", null)
            android.widget.Toast.makeText(this, "封面已恢复跟随笔记内部视频/动态图", android.widget.Toast.LENGTH_SHORT).show()
        }
        act("选择独立封面视频…") { coverVideoPicker.launch("video/*") }
        val c = Settings.noteCoverWall(noteId)
        val cf = DynamicWall.coverFile(filesDir, c, noteId)
        val hasIndependentVideo = DynamicWall.kind(c) == "video" && cf.exists() && cf.length() > 0
        val wall = note?.wall ?: ""
        val hasInternalVideo = DynamicWall.kind(wall) == "video" &&
            DynamicWall.noteFile(filesDir, wall, noteId).let { it.exists() && it.length() > 0 }
        val hasInternalGif = DynamicWall.kind(wall) == "gif" &&
            DynamicWall.noteFile(filesDir, wall, noteId).let { it.exists() && it.length() > 0 }
        if (hasIndependentVideo) {
            act("调整封面取景（卡片形状）…") { launchCoverVideoCrop() }
        } else if (hasInternalVideo) {
            act("调整封面取景（笔记内部视频·卡片形状）…") { launchCoverVideoCrop() }
        } else if (hasInternalGif) {
            act("调整封面取景（笔记内部动态图·卡片形状）…") { launchCoverVideoCrop() }
        }
        if (DynamicWall.kind(c).isNotEmpty() && cf.exists() && cf.length() > 0) {
            act("清除独立封面，恢复跟随") {
                Settings.setNoteCoverWall(noteId, "")
                com.sideroca.shinian.VideoPlayback.release("card:$noteId", null)
                android.widget.Toast.makeText(this, "已恢复跟随", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, anchor, "card.note.cover_video", box)
    }

    private fun setDynamicWallpaperFromUri(uri: Uri, kind: String) {
        val wall = DynamicWall.wallValue(kind)
        val dest = DynamicWall.noteFile(filesDir, wall, noteId)
        if (DynamicWall.copyUri(this, uri, dest)) {
            note?.wall = wall
            scheduleSave()
            applyNoteWallpaper()
            android.widget.Toast.makeText(this, if (kind == "video") "视频背景已设置" else "动态图背景已设置", android.widget.Toast.LENGTH_SHORT).show()
            if (kind == "video") {
                noteVideoCropResult.launch(
                    Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                        .putExtra("video", dest.absolutePath)
                        .putExtra("aspect", DynamicWall.windowAspect(this))
                        .putExtra("shape", "rect")
                        .putExtra("radiusDp", 0f)
                        .putExtra("focusX", Settings.noteDynCropX(noteId))
                        .putExtra("focusY", Settings.noteDynCropY(noteId))
                        .putExtra("zoom", Settings.noteDynCropZ(noteId))
                )
            } else {
                noteGifCropResult.launch(
                    Intent(this, com.sideroca.shinian.VideoCropActivity::class.java)
                        .putExtra("video", dest.absolutePath)
                        .putExtra("aspect", DynamicWall.windowAspect(this))
                        .putExtra("shape", "rect")
                        .putExtra("radiusDp", 0f)
                        .putExtra("focusX", Settings.noteGifCropX(noteId))
                        .putExtra("focusY", Settings.noteGifCropY(noteId))
                        .putExtra("zoom", Settings.noteGifCropZ(noteId))
                )
            }
        } else {
            android.widget.Toast.makeText(this, "背景读取失败", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun setWallpaperFromUri(uri: Uri) {
        try {
            val tmp = File(cacheDir, "final_wall_src.jpg")
            val input = contentResolver.openInputStream(uri) ?: return
            input.use { inp -> tmp.outputStream().use { out -> inp.copyTo(out) } }
            val outFile = File(filesDir, "wallnote_${noteId}.jpg")
            try {
                wallpaperCropResult.launch(
                    Intent(this, com.sideroca.shinian.CropActivity::class.java)
                        .putExtra("src", tmp.absolutePath)
                        .putExtra("target", "note")
                        .putExtra("shape", "rect")
                        .putExtra("outPath", outFile.absolutePath)
                        .putExtra("deleteSrc", false)
                )
            } catch (_: Throwable) {
                val bmp = Settings.decodeUpright(tmp.absolutePath, 2560)
                if (bmp == null) {
                    android.widget.Toast.makeText(this, "背景读取失败", android.widget.Toast.LENGTH_SHORT).show()
                    return
                }
                outFile.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 95, out) }
                note?.wall = "custom"
                scheduleSave()
                applyNoteWallpaper()
            }
        } catch (_: Throwable) {
            android.widget.Toast.makeText(this, "背景读取失败", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /** 选区拦截+明确提示：选中文字时禁止插入图片/视频/音频；选区保留，折叠不受限。 */
    private fun blockMediaInsertIfTextSelected(): Boolean {
        val s = editor.currentSession() ?: return false
        if (com.sideroca.shinian.core.media.MediaInsertionRule.allowsMediaInsert(s.hasSelection())) return false
        android.widget.Toast.makeText(
            this,
            com.sideroca.shinian.core.media.MediaInsertionRule.BLOCKED_BY_SELECTION_MESSAGE,
            android.widget.Toast.LENGTH_SHORT
        ).show()
        return true
    }

    private fun insertPickedImage(uri: Uri) {
        if (blockMediaInsertIfTextSelected()) return
        try {
            val dir = File(filesDir, "media").apply { mkdirs() }
            val fileTmp = File(dir, "img_${System.nanoTime()}.img")
            val input = contentResolver.openInputStream(uri) ?: return
            input.use { inp ->
                FileOutputStream(fileTmp).use { out -> inp.copyTo(out) }
            }
            // 按文件头识别真实类型：GIF、动态 WebP、APNG 都要走动画媒体层；静态 WebP 仍按普通图片。
            val sniff = try { UiImageFormat.sniff(fileTmp) } catch (_: Throwable) { null }
            val isAnimated = try { UiImageFormat.isAnimated(fileTmp) } catch (_: Throwable) { false }
            val ext = when (sniff) {
                "gif", "webp", "apng" -> sniff
                else -> null
            }
            val file = if (ext != null) {
                val renamed = File(dir, "img_${System.nanoTime()}.$ext")
                if (fileTmp.renameTo(renamed)) renamed else fileTmp
            } else fileTmp
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            val bw = opts.outWidth
            val bh = opts.outHeight
            if (bw <= 0 || bh <= 0) {
                android.widget.Toast.makeText(this, "图片读取失败", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            val cw = editor.contentWidthForMedia()
            // 空间足够时按媒体原先像素尺寸呈现；不够时由 mediaInsertionPlacement 等比缩小
            val nat = MediaNaturalSize.forImage(file.absolutePath)
            val width = nat?.width ?: minOf(cw * 0.55f, 260f * d).coerceAtLeast(60f * d)
            val height = nat?.height ?: (width * bh.toFloat() / bw.toFloat())
            val slot = editor.mediaInsertionPlacement(width, height)
            if (slot == null) {
                android.widget.Toast.makeText(this, "请先把光标放到要插入的位置", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            val id = BlockId("m_${System.nanoTime()}")
            val media = MediaBlock(id, if (isAnimated) MediaKind.GIF else MediaKind.IMAGE, file.absolutePath)
            val pl = MediaPlacement(editor.currentPage(), slot.x, slot.y, slot.width, slot.height)
            if (editor.insertMediaAtCaret(media, pl)) {
                android.widget.Toast.makeText(this, if (isAnimated) "已插入动态图" else "已插入图片", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                android.widget.Toast.makeText(this, "插入失败", android.widget.Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            android.widget.Toast.makeText(this, "图片插入失败：${t.message}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleInlineObjectTap(blockId: BlockId, obj: InlineObject) {
        val s = editor.currentSession() ?: return
        when (obj.kind) {
            "fold" -> showFoldActionCard(blockId, obj)
            "math" -> showEditFormulaDialog(blockId, obj)
            "link" -> {
                val target = obj.payload["targetId"]?.toLongOrNull() ?: -1L
                if (target <= 0L || Repo.byId(target) == null) {
                    android.widget.Toast.makeText(this, "目标笔记不存在", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    flushSave()
                    startActivity(Intent(this, FinalEditActivity::class.java).putExtra("id", target))
                }
            }
            "audio" -> {
                val path = obj.payload["path"].orEmpty()
                if (path.isEmpty()) {
                    android.widget.Toast.makeText(this, "音频文件不存在", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    AudioNotePlayer.toggle(path, obj.payload["title"])
                }
            }
        }
    }

    internal fun deleteFoldObject(blockId: BlockId, objectId: BlockId) {
        val s = editor.currentSession() ?: return
        if (s.removeFoldRestoringContent(blockId, objectId)) {
            editor.notifyDocumentMutated()
            Toast.makeText(this, "已删除折叠并还原隐藏内容（可撤销）", Toast.LENGTH_SHORT).show()
        }
    }

    /** 折叠卡行：无灰线框、浅底圆角，标题 + 说明两层信息。 */
    private fun foldCardRow(title: String, desc: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 12f * d
                setColor(withAlphaPct(themeSub, 20))
            }
            isClickable = true
            setOnClickListener { onClick() }
            com.sideroca.shinian.Touch.press(this, 0.97f)
            addView(TextView(this@FinalEditActivity).apply {
                text = title
                textSize = 15f
                setTextColor(themeInk)
                includeFontPadding = false
            })
            addView(TextView(this@FinalEditActivity).apply {
                text = desc
                textSize = 11.5f
                setTextColor(withAlphaPct(themeSub, 190))
                includeFontPadding = false
                setPadding(0, dp(3f), 0, 0)
            })
        }

    /** 点折叠胶囊：展开内容（只预览不删折叠）/ 修改标题 / 删除（唯一删除入口，无取消按钮，点外/返回退出）。 */
    internal fun showFoldActionCard(blockId: BlockId, obj: InlineObject) {
        val s = editor.currentSession() ?: return
        val cur = (s.article.blocks[blockId] as? com.sideroca.shinian.core.model.TextBlock)
            ?.objects?.firstOrNull { it.id == obj.id } ?: obj
        val title = cur.payload["title"].orEmpty()
        var dlg: android.app.Dialog? = null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2f), 0, 0)
            addView(foldCardRow("展开内容", "查看折叠里的内容（不删除折叠）") {
                dlg?.dismiss()
                showFoldContentCard(blockId, cur.id)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(foldCardRow("修改标题", if (title.isBlank()) "给这个折叠/分标题起个名字" else "当前：$title") {
                dlg?.dismiss()
                showFoldTitleCard(blockId, cur.id)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6f) })
        }
        dlg = PageSpecDialogs.shellDialog(
            this, "dialog.note.fold_actions",
            title = if (title.isBlank()) "折叠" else "折叠 · $title",
            message = "折叠可作分标题/目录；展开查看不会删除折叠",
            slots = listOf("actions" to content),
            actions = listOf(
                PageSpecDialogs.ShellAction(
                    label = "删除",
                    actionId = "dialog.note.fold_actions.delete",
                    style = "danger"
                ) { deleteFoldObject(blockId, cur.id) }
            )
        )
    }

    /** 展开内容：只读预览折叠里的隐藏内容（不改 Article/不进撤销/折叠保持原样）；卡片只留一个删除入口。 */
    internal fun showFoldContentCard(blockId: BlockId, objectId: BlockId) {
        val s = editor.currentSession() ?: return
        val obj = (s.article.blocks[blockId] as? com.sideroca.shinian.core.model.TextBlock)
            ?.objects?.firstOrNull { it.id == objectId } ?: return
        val title = obj.payload["title"].orEmpty()
        val text = s.foldPreviewText(blockId, objectId).orEmpty()
        val body = TextView(this).apply {
            this.text = if (text.isEmpty()) "（折叠里的内容为空）" else text
            textSize = 14.5f
            setTextColor(themeInk)
            setLineSpacing(3f * d, 1f)
            setTextIsSelectable(true)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        }
        val scroll = ScrollView(this).apply {
            addView(body, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        PageSpecDialogs.shellDialog(
            this, "dialog.note.fold_content",
            title = if (title.isBlank()) "折叠内容" else "折叠内容 · $title",
            slots = listOf("content" to scroll),
            actions = listOf(
                PageSpecDialogs.ShellAction(
                    label = "删除",
                    actionId = "dialog.note.fold_content.delete",
                    style = "danger"
                ) { deleteFoldObject(blockId, objectId) }
            ),
            windowHeight = (resources.displayMetrics.heightPixels * 0.55f).toInt().coerceAtLeast(dp(180f))
        )
    }

    /** 修改折叠标题卡：保存 / 删除（唯一删除入口，无取消；点外/返回退出）。 */
    internal fun showFoldTitleCard(blockId: BlockId, objectId: BlockId) {
        val s = editor.currentSession() ?: return
        val obj = (s.article.blocks[blockId] as? com.sideroca.shinian.core.model.TextBlock)
            ?.objects?.firstOrNull { it.id == objectId } ?: return
        val input = EditorUiKit.field(this, obj.payload["title"].orEmpty(), "折叠标题（可留空）")
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        PageSpecDialogs.shellDialog(
            this, "dialog.note.fold_rename",
            title = "修改折叠标题",
            slots = listOf("input" to wrap),
            actions = listOf(
                PageSpecDialogs.ShellAction(
                    label = "保存",
                    actionId = "dialog.note.fold_rename.save",
                    style = "primary"
                ) {
                    val nt = input.text?.toString().orEmpty()
                    val b = editor.baseFontPx
                    val labelLen = if (nt.isNotEmpty()) nt.length else 4
                    val width = maxOf(48f * d, labelLen * b * 0.9f + 34f * d)
                    if (s.updateInlineObject(blockId, objectId) {
                            it.copy(payload = it.payload + ("title" to nt), width = width)
                        }) {
                        editor.notifyDocumentMutated()
                    }
                },
                PageSpecDialogs.ShellAction(
                    label = "删除",
                    actionId = "dialog.note.fold_rename.delete",
                    style = "danger"
                ) { deleteFoldObject(blockId, objectId) }
            )
        )
    }

    /** 长按折叠按钮：长度 / 样式图片（取景框）/ 形状预设+参数 JSON。 */
    private fun showFoldStyleCard(blockId: BlockId, obj: InlineObject) {
        val s = editor.currentSession() ?: return
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "折叠按钮样式"))

        val widthField = EditorUiKit.field(this, "%.0f".format(obj.width / d), "长度（宽度 dp）")
        box.addView(widthField, fieldLp())

        box.addView(EditorUiKit.sectionLabel(this, "形状"))
        val shapeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val shapeScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(shapeRow)
        }
        val shapes = listOf(
            "pill" to "胶囊", "rect" to "矩形", "round" to "圆角", "circle" to "椭圆",
            "diamond" to "菱形", "parallelogram" to "平行四边形", "custom" to "自定义"
        )
        var selectedShape = obj.payload["shape"] ?: "pill"
        fun rebuildShapes() {
            shapeRow.removeAllViews()
            shapes.forEach { (key, label) ->
                val chip = EditorUiKit.chip(this, label, selected = key == selectedShape) {
                    selectedShape = key
                    rebuildShapes()
                }
                shapeRow.addView(
                    chip,
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { marginEnd = dp(6f) }
                )
            }
        }
        rebuildShapes()
        box.addView(shapeScroll, fieldLp())

        val paramsField = EditorUiKit.field(
            this,
            obj.payload["shapeParams"].orEmpty(),
            "形状参数 JSON：corner(圆角dp) / slant(斜切 0~0.5) / points(\"0,0;1,0;1,1;0,1\")"
        )
        box.addView(paramsField, fieldLp())

        val fill = obj.payload["fill"].orEmpty()
        box.addView(EditorUiKit.sectionLabel(this, if (fill.isNotEmpty()) "填充图片：已设置（可重选/清除）" else "填充图片：未设置"))

        var popup: android.widget.PopupWindow? = null
        val fillRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fillRow.addView(EditorUiKit.chip(this, "选择图片（取景）") {
            foldStyleBlockId = blockId
            foldStyleObjectId = obj.id
            popup?.dismiss()
            foldImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        })
        fillRow.addView(
            EditorUiKit.chip(this, "清除图片") {
                if (s.updateInlineObject(blockId, obj.id) { it.copy(payload = it.payload - "fill") }) {
                    editor.notifyDocumentMutated()
                }
                popup?.dismiss()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(8f) }
        )
        box.addView(fillRow, fieldLp())
        box.addView(EditorUiKit.sliderRow(
            this, "折叠底色浓度", 30, 100, try { Settings.foldChipAlphaPct() } catch (_: Throwable) { 100 }, { "$it%" }
        ) { v ->
            Settings.setFoldChipAlphaPct(v)
            editor.refreshTextDefaults()
        })

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10f), 0, 0)
        }
        actionRow.addView(plainActionButton("删除", 0xFFD14343.toInt()) {
            deleteFoldObject(blockId, obj.id)
            popup?.dismiss()
        })
        actionRow.addView(
            EditorUiKit.chip(this, "保存", selected = true) {
                val wDp = widthField.text?.toString()?.trim()?.toFloatOrNull()
                val maxW = editor.contentWidthForMedia()
                val newW = if (wDp != null) (wDp * d).coerceIn(24f * d, maxW) else obj.width
                val newPayload = obj.payload + ("shape" to selectedShape) +
                    ("shapeParams" to (paramsField.text?.toString().orEmpty()))
                if (s.updateInlineObject(blockId, obj.id) { it.copy(width = newW, payload = newPayload) }) {
                    editor.notifyDocumentMutated()
                    popup?.dismiss()
                }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(8f) }
        )
        box.addView(actionRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.fold_style", box, focusable = true)
    }

    private fun showOldFormCard(title: String, fields: LinearLayout, confirmLabel: String, onConfirm: () -> Boolean) {
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, title))
        box.addView(fields)
        var popup: android.widget.PopupWindow? = null
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10f), 0, 0)
        }
        row.addView(EditorUiKit.chip(this, "取消") { popup?.dismiss() })
        row.addView(EditorUiKit.chip(this, confirmLabel, selected = true) {
            if (onConfirm()) popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.note.form", box, focusable = true)
    }

    private fun fieldLp(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) }

    private fun showEditFormulaDialog(blockId: BlockId, obj: InlineObject) {
        val s = editor.currentSession() ?: return
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val input = EditorUiKit.field(this, obj.payload["latex"].orEmpty(), "LaTeX")
        val display = CheckBox(this).apply {
            text = "独立公式"
            isChecked = obj.payload["display"] == "1"
            setTextColor(themeInk)
        }
        fields.addView(input, fieldLp()); fields.addView(display)
        showOldFormCard("编辑公式", fields, "保存") {
            val latex = input.text?.toString()?.trim().orEmpty()
            if (latex.isEmpty()) return@showOldFormCard false
            val isDisplay = display.isChecked
            val b = editor.baseFontPx
            val cw = editor.contentWidthForMedia()
            val width = if (isDisplay) maxOf(80f * d, cw * 0.58f)
            else maxOf(36f * d, latex.length * b * 0.55f)
            val ok = s.updateInlineObject(blockId, obj.id) {
                it.copy(
                    width = width,
                    payload = it.payload + mapOf("latex" to latex, "display" to if (isDisplay) "1" else "0")
                )
            }
            if (ok) editor.notifyDocumentMutated()
            ok
        }
    }

    private fun handleCustomTool(id: String) {
        when (id) {
            "image" -> {
                if (blockMediaInsertIfTextSelected()) return
                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            "video" -> {
                if (blockMediaInsertIfTextSelected()) return
                videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            }
            "gif" -> {
                if (blockMediaInsertIfTextSelected()) return
                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            "audio" -> {
                if (blockMediaInsertIfTextSelected()) return
                if (audioRecorder?.isRecording == true) finishRecordingAndInsert()
                else audioPicker.launch("audio/*")
            }
            "formula" -> showFormulaDialog()
            "fold" -> showFoldDialog()
            "link" -> showLinkDialog()
            "divider" -> insertDivider()
            "indent" -> {
                val half = try { Settings.indentHalfWidth() } catch (_: Throwable) { false }
                val count = try { Settings.indentCount() } catch (_: Throwable) { 2 }.coerceIn(1, 6)
                val indentText = (if (half) " " else "\u3000").repeat(count)
                val ok = editor.currentSession()?.indentParagraphs(indentText) == true
                if (ok) editor.notifyDocumentMutated()
                else android.widget.Toast.makeText(this, "没有需要缩进的段落", android.widget.Toast.LENGTH_SHORT).show()
            }
            "big_space" -> {
                val half = try { Settings.bigSpaceHalfWidth() } catch (_: Throwable) { false }
                val requested = try { Settings.bigSpaceCount() } catch (_: Throwable) { 10 }.coerceIn(1, 100)
                val count = try { editor.bigSpaceMaxCount(half, requested) } catch (_: Throwable) { requested }
                if (count <= 0) {
                    android.widget.Toast.makeText(this, "当前这一排右侧放不下大空格", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    val spaceText = (if (half) " " else "\u3000").repeat(count)
                    if (!editor.insertPlainText(spaceText)) {
                        android.widget.Toast.makeText(this, "先把光标放到要插入的位置", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            "flow_region" -> {
                if (editor.startFlowRegionDrawMode()) {
                    android.widget.Toast.makeText(this, "在正文上拖动画出文字区域", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(this, "当前没有可编辑页面", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            "cleanup" -> showCleanupDialog()
            "search" -> showSearchCard()
            "new_page" -> {
                if (!Settings.bookPageMode()) {
                    android.widget.Toast.makeText(this, "请先在操作面板打开「书页」模式", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    val p = editor.newPageAndSwitch()
                    if (p != null) {
                        updatePageIndicator()
                        android.widget.Toast.makeText(this, "已新建第 ${p + 1} 页", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            "book_mode" -> {
                val nv = !Settings.bookPageMode()
                Settings.setBookPageMode(nv)
                editor.bookModeEnabled = nv
                updatePageIndicator()
                android.widget.Toast.makeText(
                    this,
                    if (nv) "书页模式已开启" else "书页模式已关闭",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            "punct_hang" -> {
                val nv = !Settings.punctuationHangEnabled()
                Settings.setPunctuationHangEnabled(nv)
                editor.refreshStyle()
                android.widget.Toast.makeText(
                    this,
                    if (nv) "标点回上一行：已开启" else "标点回上一行：已关闭",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            "char_spacing" -> {
                if (editor.currentSession()?.selectedTextRanges()?.isEmpty() != false) {
                    android.widget.Toast.makeText(this, "请先长按/拖选要调整的文字", android.widget.Toast.LENGTH_SHORT).show()
                } else showCharSpacingCard()
            }
            "char_font" -> {
                if (editor.currentSession()?.selectedTextRanges()?.isEmpty() != false) {
                    android.widget.Toast.makeText(this, "请先长按/拖选要改字体的文字", android.widget.Toast.LENGTH_SHORT).show()
                } else showFontCard()
            }
            "region_hint" -> showRegionHintCard()
            "ambient" -> showAmbientAudioMenu(panelView ?: editor)
            "ai" -> {
                val d = AiChatDialog(
                    activity = this,
                    noteContextProvider = {
                        val article = editor.currentArticle()
                        val title = if (::titleEdit.isInitialized) titleEdit.text?.toString().orEmpty() else ""
                        val body = article?.let { ArticlePlainText.plain(it) }.orEmpty()
                        "标题：$title\n正文：\n$body"
                    },
                    onInsertReply = { text ->
                        editor.insertPlainText(text)
                        android.widget.Toast.makeText(this, "AI 回复已插入光标处", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    selectionContextProvider = {
                        val sess = editor.currentSession()
                        val ranges = sess?.selectedTextRanges().orEmpty()
                        val sb = StringBuilder()
                        for (r in ranges) {
                            val b = sess?.article?.blocks?.get(r.blockId) as? com.sideroca.shinian.core.model.TextBlock ?: continue
                            val st = r.start.coerceIn(0, b.text.length)
                            val en = r.end.coerceIn(st, b.text.length)
                            if (en > st) {
                                if (sb.isNotEmpty()) sb.append('\n')
                                sb.append(b.text.substring(st, en))
                            }
                        }
                        sb.toString().take(4000)
                    },
                    screenshotProvider = {
                        try {
                            val w = editor.width
                            val h = editor.height
                            if (w > 0 && h > 0) {
                                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                val c = android.graphics.Canvas(bmp)
                                editor.draw(c)
                                bmp
                            } else null
                        } catch (_: Throwable) { null }
                    },
                    onToolCall = { name, argsJson ->
                        val args = try {
                            org.json.JSONObject(argsJson.ifBlank { "{}" })
                        } catch (_: Throwable) {
                            org.json.JSONObject()
                        }
                        val res = when (name) {
                            "insert_text" -> aiAction("insert_text", args)
                            "set_title" -> aiAction("set_title", args)
                            "invoke_tool" -> aiAction("invoke_tool", args)
                            "measure_text" -> aiAction("measure_text", args)
                            "newspaper_row" -> aiAction("newspaper_row", args)
                            else -> if (name.startsWith("flow.") || name.startsWith("media.")) aiAction(name, args)
                            else org.json.JSONObject().put("ok", false).put("error", "unknown_tool")
                        }
                        res.toString()
                    }
                )
                aiChatDialog = d
                d.show()
            }
            else -> android.widget.Toast.makeText(this, "工具迁入中：$id", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun showCleanupDialog() {
        val labels = arrayOf("整理空格（行尾 + 连续空格）", "删除零宽/格式控制字符", "删除所有半角空格")
        val modes = arrayOf(TextCleanupMode.TIDY_SPACES, TextCleanupMode.REMOVE_ZERO_WIDTH, TextCleanupMode.REMOVE_HALF_SPACES)
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "清理"))
        box.addView(EditorUiKit.hint(this, "清格式 = 清除选中文字的富文本样式（加粗 / 斜体 / 字色 / 纸底等），文字内容保留。下面的文本清理只处理空格、零宽字符等文本杂项，不改样式。"))
        var popup: android.widget.PopupWindow? = null
        // 选中文字后长按/点按「清理」：卡片内提供富文本「清除格式」，不再单独占一个面板按钮
        box.addView(EditorUiKit.actionButton(this, "清除格式（富文本样式：粗体 / 斜体 / 字色 / 纸底等，保留文字）") {
            val s = editor.currentSession()
            val ok = if (s == null) false else {
                val before = s.article
                val done = com.sideroca.shinian.core.action.BuiltInActions.registry
                    .execute(com.sideroca.shinian.core.action.EditorActionIds.CLEAR_FORMAT, s, null)
                if (done && s.article != before) editor.notifyDocumentMutated()
                done
            }
            if (ok) {
                android.widget.Toast.makeText(this, "已清除富文本格式（文字保留）", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                android.widget.Toast.makeText(this, "请先选中要清格式的文字", android.widget.Toast.LENGTH_SHORT).show()
            }
            popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        for (i in labels.indices) {
            box.addView(EditorUiKit.actionButton(this, labels[i]) {
                val s = editor.currentSession()
                val ok = s?.applyTextCleanup(modes[i]) == true
                if (ok) {
                    editor.notifyDocumentMutated()
                    android.widget.Toast.makeText(this, "已清理", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    android.widget.Toast.makeText(this, "没有可清理内容", android.widget.Toast.LENGTH_SHORT).show()
                }
                popup?.dismiss()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        }
        // 旧多窄列显式恢复入口（默认绝不自动合并；只有用户点这里才按逻辑顺序并回最宽流，可撤销）。
        val narrowCands = try { editor.currentSession()?.narrowColumnCandidates().orEmpty() } catch (_: Throwable) { emptyList() }
        if (narrowCands.isNotEmpty()) {
            box.addView(EditorUiKit.sectionLabel(this, "旧版窄列恢复"))
            box.addView(EditorUiKit.hint(this, "发现 ${narrowCands.size} 个疑似旧版误点产生的窄列；默认不自动合并，点下面按钮才会显式并回同页最宽文字流（不丢字、一次撤销）。"))
            box.addView(EditorUiKit.actionButton(this, "合并旧窄列（${narrowCands.size} 个；显式恢复，可撤销）") {
                val s = editor.currentSession()
                val res = s?.recoverNarrowColumns()
                if (res?.changed == true) {
                    editor.notifyDocumentMutated()
                    Toast.makeText(this, "已合并 ${res.mergedStreams} 条旧窄列（可撤销）", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "没有需要合并的旧窄列", Toast.LENGTH_SHORT).show()
                }
                popup?.dismiss()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        }
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.cleanup", box)
    }

    private fun insertDivider() {
        val cw = editor.contentWidthForMedia()
        val b = editor.baseFontPx
        val style = try { Settings.dividerStyle() } catch (_: Throwable) { 0 }
        val stepPct = try { Settings.dividerStepPct() } catch (_: Throwable) { 78 }.coerceIn(20, 100)
        val ok = editor.insertInlineObjectAtCaret(
            kind = "divider",
            payload = mapOf("style" to style.toString(), "stepPct" to stepPct.toString()),
            width = cw * (stepPct / 100f),
            ascent = -b * 0.55f,
            descent = b * 0.55f,
            placeholder = '\uE003'
        )
        if (ok) android.widget.Toast.makeText(this, "已插入分割线", android.widget.Toast.LENGTH_SHORT).show()
    }

    /** 分割线参数卡：线型 + 每次插入宽度比例；长按分割线不再重复插入。 */
    private fun showDividerCard() {
        var styleIndex = try { Settings.dividerStyle() } catch (_: Throwable) { 0 }.coerceIn(0, 4)
        var stepPct = try { Settings.dividerStepPct() } catch (_: Throwable) { 78 }.coerceIn(20, 100)
        val styleNames = listOf("细线 ─", "粗线 ━", "双线 ═", "虚线 ┈", "点线 ┄")
        fun currentText(): String = "当前线型：${styleNames[styleIndex.coerceIn(0, 4)]}"
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        for (i in styleNames.indices) {
            actions.register("card.divider.style_$i") {
                styleIndex = i
                Settings.setDividerStyle(i)
                popup?.contentView?.let { root ->
                    com.sideroca.shinian.ui.UiPageSpecViewQuery.setText(root, "card.divider.current", currentText())
                }
                true
            }
        }
        actions.register(
            "card.divider.step",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = stepPct) }
        ) { args ->
            stepPct = (args?.optInt("value", stepPct) ?: stepPct).coerceIn(20, 100)
            Settings.setDividerStepPct(stepPct)
            true
        }
        actions.register("card.divider.reset") {
            styleIndex = 0
            stepPct = 78
            Settings.setDividerStyle(0)
            Settings.setDividerStepPct(78)
            popup?.contentView?.let { root ->
                com.sideroca.shinian.ui.UiPageSpecViewQuery.setText(root, "card.divider.current", currentText())
                com.sideroca.shinian.ui.UiPageSpecViewQuery.setSliderProgress(root, "card.divider.step", 20, 100, 78)
            }
            true
        }
        actions.register("card.divider.close") { popup?.dismiss(); true }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.divider(styleIndex, stepPct)
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            this, panelView ?: editor, com.sideroca.shinian.core.ui.UiCardSpecs.DIVIDER, defaultSpec, actions
        )
    }

    /** 缩进参数卡：每段缩进字数 + 全角/半角。 */
    private fun showIndentCard() {
        var count = try { Settings.indentCount() } catch (_: Throwable) { 2 }.coerceIn(1, 6)
        var half = try { Settings.indentHalfWidth() } catch (_: Throwable) { false }
        var popup: android.widget.PopupWindow? = null
        val actions = com.sideroca.shinian.core.ui.UiActionRegistry()
        actions.register(
            "card.indent.count",
            state = { com.sideroca.shinian.core.ui.UiActionState(value = count) }
        ) { args ->
            count = (args?.optInt("value", count) ?: count).coerceIn(1, 6)
            Settings.setIndentCount(count)
            true
        }
        actions.register(
            "card.indent.half_width",
            state = { com.sideroca.shinian.core.ui.UiActionState(checked = half) }
        ) { args ->
            half = args?.optBoolean("checked", !half) ?: !half
            Settings.setIndentHalfWidth(half)
            true
        }
        actions.register("card.indent.reset") {
            count = 2
            half = false
            Settings.setIndentCount(2)
            Settings.setIndentHalfWidth(false)
            popup?.contentView?.let { root ->
                com.sideroca.shinian.ui.UiPageSpecViewQuery.setSliderProgress(root, "card.indent.count", 1, 6, 2)
                com.sideroca.shinian.ui.UiPageSpecViewQuery.setSwitchChecked(root, "card.indent.half_width", false)
            }
            true
        }
        actions.register("card.indent.close") { popup?.dismiss(); true }
        val defaultSpec = com.sideroca.shinian.core.ui.UiCardSpecs.indent(count, half)
        popup = com.sideroca.shinian.ui.UiCardHost.show(
            this, panelView ?: editor, com.sideroca.shinian.core.ui.UiCardSpecs.INDENT, defaultSpec, actions
        )
    }

    /** 大空格参数卡：一次插入的空格数量 + 全/半角。 */
    private fun showBigSpaceCard() {
        var popup: android.widget.PopupWindow? = null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4f), dp(2f), dp(4f), dp(2f))
        }
        box.addView(EditorUiKit.title(this, "大空格"))
        box.addView(EditorUiKit.hint(this, "点一下按钮插入一组空白，并把光标移到空格右边；这里可改数量与全/半角。"))
        val countField = EditorUiKit.field(this, Settings.bigSpaceCount().toString(), "空格数量 1–100").apply {
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        box.addView(countField)
        val halfCheck = CheckBox(this).apply {
            text = "半角空格（默认全角）"
            textSize = 13f
            setTextColor(EditorUiKit.ink(this@FinalEditActivity))
            isChecked = Settings.bigSpaceHalfWidth()
        }
        box.addView(halfCheck)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8f), 0, 0)
        }
        row.addView(EditorUiKit.chip(this, "取消") { popup?.dismiss() })
        row.addView(EditorUiKit.chip(this, "应用", selected = true) {
            val v = countField.text?.toString()?.trim()?.toIntOrNull()?.coerceIn(1, 100) ?: Settings.bigSpaceCount()
            Settings.setBigSpaceCount(v)
            Settings.setBigSpaceHalfWidth(halfCheck.isChecked)
            popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        box.addView(row)
        popup = EditorUiKit.showCard(this, panelView ?: editor, box, focusable = true)
    }

    private fun showFormulaDialog() {
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val input = EditorUiKit.field(this, "", "LaTeX，如 x^2 + y^2")
        val display = CheckBox(this).apply { text = "独立公式"; textSize = 14f; setTextColor(themeInk) }
        fields.addView(input, fieldLp()); fields.addView(display)
        showOldFormCard("插入公式", fields, "插入") {
            val latex = input.text?.toString()?.trim().orEmpty()
            if (latex.isEmpty()) return@showOldFormCard false
            val isDisplay = display.isChecked
            val b = editor.baseFontPx
            val cw = editor.contentWidthForMedia()
            val width = if (isDisplay) maxOf(80f * d, cw * 0.58f)
            else maxOf(36f * d, latex.length * b * 0.55f)
            val ok = editor.insertInlineObjectAtCaret(
                kind = "math",
                payload = mapOf("latex" to latex, "display" to if (isDisplay) "1" else "0"),
                width = width,
                ascent = -b * 1.35f,
                descent = b * 0.38f,
                placeholder = '\uE001'
            )
            if (ok) android.widget.Toast.makeText(this, "已插入公式", android.widget.Toast.LENGTH_SHORT).show()
            ok
        }
    }

    private fun showFoldDialog() {
        val s = editor.currentSession()
        val ranges = s?.selectedTextRanges().orEmpty()
        if (ranges.size != 1) {
            android.widget.Toast.makeText(this, "请先选中同一段内的文字", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val input = EditorUiKit.field(this, "", "折叠标题（可留空）")
        fields.addView(input, fieldLp())
        showOldFormCard("折叠选中文字", fields, "折叠") {
            val title = input.text?.toString().orEmpty()
            val b = editor.baseFontPx
            val labelLen = if (title.isNotEmpty()) title.length else 4
            val width = maxOf(48f * d, labelLen * b * 0.9f + 34f * d)
            val ok = editor.foldSelectionAtCaret(title, width, -b * 1.25f, b * 0.35f)
            if (ok) android.widget.Toast.makeText(this, "已折叠", android.widget.Toast.LENGTH_SHORT).show()
            ok
        }
    }

    private fun showLinkDialog() {
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val idInput = EditorUiKit.field(this, "", "目标笔记编号（数字 id）")
        idInput.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        val labelInput = EditorUiKit.field(this, "", "显示文字（默认：跳转笔记）")
        fields.addView(idInput, fieldLp()); fields.addView(labelInput, fieldLp())
        showOldFormCard("插入笔记跳转", fields, "插入") {
            val target = idInput.text?.toString()?.trim()?.toLongOrNull() ?: 0L
            if (target <= 0L) return@showOldFormCard false
            val label = labelInput.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: "跳转笔记"
            val b = editor.baseFontPx
            val width = maxOf(56f * d, label.length * b + 26f * d)
            val ok = editor.insertInlineObjectAtCaret(
                kind = "link",
                payload = mapOf("targetId" to target.toString(), "label" to label),
                width = width,
                ascent = -b * 1.2f,
                descent = b * 0.35f,
                placeholder = '\uE002'
            )
            if (ok) android.widget.Toast.makeText(this, "已插入跳转", android.widget.Toast.LENGTH_SHORT).show()
            ok
        }
    }

    private fun insertPickedVideo(uri: Uri) {
        if (blockMediaInsertIfTextSelected()) return
        val dir = File(filesDir, "media").apply { mkdirs() }
        val file = File(dir, "vid_${System.nanoTime()}.mp4")
        var normalized: File? = null
        var inserted = false
        try {
            val input = contentResolver.openInputStream(uri) ?: return
            input.use { inp -> FileOutputStream(file).use { out -> inp.copyTo(out) } }
            // 先归一化方向（无损重封装去 rotation metadata），再从归一化文件只取一次真实方向尺寸，
            // 禁止 MMR 已旋转尺寸再被代码二次 swap。
            val norm = try { VideoNormalizer.normalizeIfNeeded(file.absolutePath) } catch (_: Throwable) { VideoNormalizer.Result(file.absolutePath, 0, false) }
            if (norm.normalized && norm.path.isNotEmpty() && norm.path != file.absolutePath) {
                normalized = File(norm.path)
            }
            val srcPath = normalized?.absolutePath ?: file.absolutePath
            val rot = VideoMediaNormalizer.normalizeDeg(norm.rotationDeg)
            val nat = MediaNaturalSize.forVideo(srcPath, rot)
            if (nat == null || nat.width <= 0f || nat.height <= 0f) {
                android.widget.Toast.makeText(this, "视频读取失败", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            // 原先尺寸 = 归一化后视频的真实方向像素宽高；空间不够时由插入位置等比缩小
            val slot = editor.mediaInsertionPlacement(nat.width, nat.height)
            if (slot == null) {
                android.widget.Toast.makeText(this, "请先把光标放到要插入的位置", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            val id = BlockId("m_${System.nanoTime()}")
            val media = MediaBlock(id, MediaKind.VIDEO, srcPath, rotationOffsetDeg = 0, baseRotationDeg = rot)
            val pl = MediaPlacement(editor.currentPage(), slot.x, slot.y, slot.width, slot.height)
            if (editor.insertMediaAtCaret(media, pl)) {
                inserted = true
                // 归一化成功且正文只引用 .rot0.mp4 时，删除原始 vid_*.mp4，避免同一条视频占两份。
                if (normalized != null && normalized?.absolutePath != file.absolutePath) {
                    try { file.delete() } catch (_: Throwable) {}
                }
                android.widget.Toast.makeText(this, "已插入视频（暂显示代表帧）", android.widget.Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            android.widget.Toast.makeText(this, "视频插入失败：${t.message}", android.widget.Toast.LENGTH_SHORT).show()
        } finally {
            // 插入失败/读取失败：清掉本次复制/归一化产生的临时文件，不留孤儿。
            if (!inserted) {
                try { file.delete() } catch (_: Throwable) {}
                try { normalized?.delete() } catch (_: Throwable) {}
            }
        }
    }

    private fun handleCustomLongTool(id: String) {
        when (id) {
            "flow_region" -> {
                val modes = arrayOf(
                    "矩形画区（拖动；画完点 ✔ 使用 / ✘ 取消）",
                    "多边形画区 · 弱纠正 POLYGONIZE（连直线）",
                    "多边形画区 · 强纠正 FILL（格子涂满）",
                    "多边形画区 · 无纠正 RAW",
                    "在已有区域放流动锚点",
                    "切换本页最后一个区域的纠正档",
                    "进入/退出区域编辑（拖内部移动/右下角↘缩放/拖顶点锚点，长按删除）",
                    "最后区域：顺序/删除/隐藏顶点",
                    "临时隐藏/显示当前页画区轮廓（本次打开）",
                    "常驻隐藏/显示画区轮廓（持久化设置）",
                    "本页区域列表/编辑面板（缩放/洞/起终点/锚点/markers）"
                )
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("手画文字区域")
                    .setItems(modes) { _, which ->
                        when (which) {
                            0 -> if (editor.startFlowRegionDrawMode()) android.widget.Toast.makeText(this, "在正文上拖动画出文字区域", android.widget.Toast.LENGTH_SHORT).show()
                            1 -> if (editor.startFlowPolygonDrawMode(com.sideroca.shinian.core.flow.SketchCorrectionMode.POLYGONIZE))
                                android.widget.Toast.makeText(this, "依次点按加点；双击最后一点或点回起点闭合（只连直线）", android.widget.Toast.LENGTH_SHORT).show()
                            2 -> if (editor.startFlowPolygonDrawMode(com.sideroca.shinian.core.flow.SketchCorrectionMode.FILL))
                                android.widget.Toast.makeText(this, "强纠正：每条线经过的格子都会涂满（点按加点，双击/点首点闭合）", android.widget.Toast.LENGTH_SHORT).show()
                            3 -> if (editor.startFlowPolygonDrawMode(com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW))
                                android.widget.Toast.makeText(this, "无纠正：原样保留手绘点（点按加点，双击/点首点闭合）", android.widget.Toast.LENGTH_SHORT).show()
                            4 -> if (editor.startFlowAnchorPlaceMode()) android.widget.Toast.makeText(this, "在已有区域里点一下放置流动锚点", android.widget.Toast.LENGTH_SHORT).show()
                            7 -> {
                                val acts = arrayOf("前移一位", "后移一位", "删除最后区域", "隐藏/显示顶点")
                                androidx.appcompat.app.AlertDialog.Builder(this)
                                    .setTitle("最后手画区域")
                                    .setItems(acts) { _, idx ->
                                        val ok = when (idx) {
                                            0 -> editor.moveLastFlowRegionOrder(-1)
                                            1 -> editor.moveLastFlowRegionOrder(1)
                                            2 -> editor.deleteLastFlowRegion()
                                            else -> editor.toggleLastFlowRegionHiddenVertices()
                                        }
                                        android.widget.Toast.makeText(this,
                                            if (ok) "已完成（可撤销）" else "操作失败（无区域/已到边界）",
                                            android.widget.Toast.LENGTH_SHORT).show()
                                    }.show()
                            }
                            6 -> {
                                val on = editor.toggleFlowRegionEditMode()
                                android.widget.Toast.makeText(this,
                                    if (on) "编辑模式：拖内部整体移动；拖右下角↘手柄缩放；拖顶点/锚点；长按删除；再点此菜单退出" else "已退出区域编辑模式",
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            8 -> {
                                val hidden = editor.toggleFlowRegionOutlineTempHidden()
                                android.widget.Toast.makeText(this,
                                    if (hidden) "本页画区轮廓已临时隐藏（本次打开有效）" else "本页画区轮廓已显示",
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            9 -> {
                                val hide = !try { Settings.flowRegionOutlineHidden() } catch (_: Throwable) { false }
                                Settings.setFlowRegionOutlineHidden(hide)
                                editor.refreshFlowOutlineVisibility()
                                android.widget.Toast.makeText(this,
                                    if (hide) "已常驻隐藏画区轮廓（可在「外观」或本菜单恢复）" else "已显示画区轮廓（常态若隐若现）",
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                            10 -> showFlowRegionListPanel()
                            5 -> {
                                val sm = arrayOf(
                                    "弱纠正 POLYGONIZE", "强纠正 FILL（格子涂满）", "无纠正 RAW"
                                )
                                androidx.appcompat.app.AlertDialog.Builder(this)
                                    .setTitle("切换最后一个区域纠正档")
                                    .setItems(sm) { _, idx ->
                                        val mode = when (idx) {
                                            0 -> com.sideroca.shinian.core.flow.SketchCorrectionMode.POLYGONIZE
                                            1 -> com.sideroca.shinian.core.flow.SketchCorrectionMode.FILL
                                            else -> com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW
                                        }
                                        val ok = editor.switchLastFlowRegionCorrection(mode)
                                        android.widget.Toast.makeText(this,
                                            if (ok) "已切换为 ${mode.name}（可撤销）" else "切换失败（无区域或自交非法）",
                                            android.widget.Toast.LENGTH_SHORT).show()
                                    }.show()
                            }
                        }
                    }
                    .show()
                return
            }
            "divider" -> {
                showDividerCard()
                return
            }
            "indent" -> {
                showIndentCard()
                return
            }
            "big_space" -> {
                showBigSpaceCard()
                return
            }
            "char_font" -> {
                showFontCard()
                return
            }
            "char_spacing" -> {
                showCharSpacingCard()
                return
            }
            "audio" -> {
                // 长按音频按钮只打开音频卡片（录音按钮、计时、停止都在卡片里）；不直接开始录音。
                showAudioCard()
            }
            "new_page" -> {
                val cur = editor.currentPage()
                val count = editor.pageCount()
                PageSpecDialogs.choice(
                    this, "dialog.note.page_menu", "第 ${cur + 1} 页 / 共 $count 页",
                    listOf("删除当前整个书页")
                ) { _ -> deleteCurrentPage() }
            }
            "ambient" -> {
                if (ambientConfig.path.isNotEmpty()) {
                    ambientConfig = ambientConfig.copy(enabled = !ambientConfig.enabled)
                    AmbientAudioStore.save(this, noteId, ambientConfig)
                    if (ambientConfig.enabled) startAmbient() else AmbientAudioController.pause()
                    android.widget.Toast.makeText(this, if (ambientConfig.enabled) "氛围音乐已开启" else "氛围音乐已关闭", android.widget.Toast.LENGTH_SHORT).show()
                } else showAmbientAudioMenu(panelView ?: editor)
            }
            else -> handleCustomTool(id)
        }
    }

    private fun flowPanelToast(msg: String) {
        try { android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
    }

    private fun fmtFlowNum(v: Float): String =
        String.format(java.util.Locale.US, "%.1f", v).trimEnd('0').trimEnd('.')

    private fun flowFrameShortLabel(region: com.sideroca.shinian.core.flow.FlowRegion): String {
        val ff = region.effectiveFlowFrame
        return when (ff.preset) {
            FlowFramePreset.HORIZONTAL_LTR -> if (ff.isDefaultHorizontal) "横排" else "横排(偏移)"
            FlowFramePreset.VERTICAL_LTR -> "竖排左起"
            FlowFramePreset.VERTICAL_RTL -> "古式竖排"
            FlowFramePreset.ANGLED -> "斜向 ${fmtFlowNum(ff.angleDeg)}°" + if (kotlin.math.abs(ff.shearDeg) > 0.01f) "/剪切 ${fmtFlowNum(ff.shearDeg)}°" else ""
            FlowFramePreset.RIBBON -> "Ribbon" + if (ff.glyphFollowPath) "(跟随切线)" else ""
        }
    }

    private fun flowFrameLabel(region: com.sideroca.shinian.core.flow.FlowRegion): String {
        val ff = region.effectiveFlowFrame
        return when (ff.preset) {
            FlowFramePreset.HORIZONTAL_LTR -> if (ff.isDefaultHorizontal) "横排（默认左上→右下）" else "横排（originX=${fmtFlowNum(ff.originX)}, originY=${fmtFlowNum(ff.originY)}）"
            FlowFramePreset.VERTICAL_LTR -> "竖排左起（列上→下，列左→右）"
            FlowFramePreset.VERTICAL_RTL -> "古式竖排（列上→下，列右→左）"
            FlowFramePreset.ANGLED -> "斜向 ${fmtFlowNum(ff.angleDeg)}°" + if (kotlin.math.abs(ff.shearDeg) > 0.01f) " / 剪切 ${fmtFlowNum(ff.shearDeg)}°" else ""
            FlowFramePreset.RIBBON -> "圆柱 Ribbon（宽 ${fmtFlowNum(ff.ribbonWidth)}，${if (ff.glyphFollowPath) "字形跟随切线" else "字形直立"}）"
        }
    }

    private fun showFlowRegionAngledDialog(regionId: String) {
        val s = editor.currentSession() ?: return
        val region = s.article.flowRegions.firstOrNull { it.id == regionId } ?: return
        val old = region.flowFrame?.takeIf { it.preset == FlowFramePreset.ANGLED }
        val angleField = EditText(this).apply {
            hint = "角度（度）"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(fmtFlowNum(old?.angleDeg ?: 30f))
        }
        val shearField = EditText(this).apply {
            hint = "剪切（度，可 0）"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(fmtFlowNum(old?.shearDeg ?: 0f))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(4f))
            addView(TextView(this@FinalEditActivity).apply {
                text = "斜向流向：字沿指定角度前进；剪切为非正交换行方向（0=正交）"
                textSize = 12f
                setTextColor(themeSub)
            })
            addView(angleField, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(shearField, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(TextView(this@FinalEditActivity).apply {
                text = "单位：度；默认 origin=(0,0)（与 AI flow.create/update 的 flowFrame 一致）"
                textSize = 10.5f
                setTextColor(withAlphaPct(themeSub, 170))
            })
        }
        AlertDialog.Builder(this)
            .setTitle("斜向流向")
            .setView(col)
            .setNegativeButton("取消") { _, _ -> showFlowRegionEditPanel(regionId) }
            .setPositiveButton("应用") { _, _ ->
                val angle = angleField.text?.toString()?.trim()?.toFloatOrNull()
                val shear = shearField.text?.toString()?.trim()?.toFloatOrNull() ?: 0f
                if (angle == null || !angle.isFinite() || !shear.isFinite()) {
                    flowPanelToast("角度/剪切需为数字")
                    showFlowRegionEditPanel(regionId)
                    return@setPositiveButton
                }
                val ox = old?.originX ?: 0f
                val oy = old?.originY ?: 0f
                val ok = editor.setFlowRegionFrame(regionId, FlowFrameSpec.angled(angle, shear, FlowPoint(ox, oy)))
                flowPanelToast(if (ok) "已设置斜向流向（可撤销）" else "设置失败（角度退化或锚点与新流向不兼容）")
                showFlowRegionEditPanel(regionId)
            }
            .show()
    }

    private fun showFlowRegionRibbonDialog(regionId: String) {
        val s = editor.currentSession() ?: return
        val region = s.article.flowRegions.firstOrNull { it.id == regionId } ?: return
        val old = region.flowFrame?.takeIf { it.preset == FlowFramePreset.RIBBON }
        val b = region.bounds
        if (b == null) { flowPanelToast("区域无几何"); return }
        val rg = android.widget.RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val labels = arrayOf("水平中线（从左到右）", "对角线上斜（左上→右下）", "对角线下斜（左下→右上）", "竖直中线（从上到下）")
        val ids = IntArray(labels.size) { 3100 + it }
        for (i in labels.indices) {
            val rb = android.widget.RadioButton(this).apply {
                id = ids[i]
                text = labels[i]
                textSize = 12f
                setTextColor(themeInk)
            }
            rg.addView(rb)
        }
        rg.check(ids[0])
        val widthField = EditText(this).apply {
            hint = "带状宽度元数据（像素）"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(fmtFlowNum(old?.ribbonWidth?.takeIf { it > 0f } ?: (minOf(b.right - b.left, b.bottom - b.top) * 0.6f).coerceAtLeast(8f)))
        }
        val followCheck = CheckBox(this).apply {
            text = "字形跟随路径切线旋转（关闭=字形直立）"
            textSize = 12f
            setTextColor(themeInk)
            isChecked = old?.glyphFollowPath ?: false
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(8f), dp(16f), dp(4f))
            addView(TextView(this@FinalEditActivity).apply {
                text = "圆柱/弯曲 Ribbon：选择中心线走向；实际裁切仍由区域 rings 决定，宽度仅作元数据保存。"
                textSize = 12f
                setTextColor(themeSub)
            })
            addView(rg)
            addView(widthField, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(followCheck)
        }
        AlertDialog.Builder(this)
            .setTitle("圆柱 Ribbon 流向")
            .setView(col)
            .setNegativeButton("取消") { _, _ -> showFlowRegionEditPanel(regionId) }
            .setPositiveButton("应用") { _, _ ->
                val centerline = when (ids.indexOfFirst { it == rg.checkedRadioButtonId }) {
                    1 -> listOf(FlowPoint(b.left, b.top), FlowPoint(b.right, b.bottom))
                    2 -> listOf(FlowPoint(b.left, b.bottom), FlowPoint(b.right, b.top))
                    3 -> listOf(FlowPoint((b.left + b.right) / 2f, b.top), FlowPoint((b.left + b.right) / 2f, b.bottom))
                    else -> listOf(FlowPoint(b.left, (b.top + b.bottom) / 2f), FlowPoint(b.right, (b.top + b.bottom) / 2f))
                }
                val width = widthField.text?.toString()?.trim()?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
                val frame = FlowFrameSpec.ribbon(centerline, width = width, glyphFollowPath = followCheck.isChecked)
                val ok = editor.setFlowRegionFrame(regionId, frame)
                flowPanelToast(if (ok) "已设置 Ribbon 流向（可撤销）" else "设置失败（中心线非法或锚点与新流向不兼容）")
                showFlowRegionEditPanel(regionId)
            }
            .show()
    }

    /** 本页手画区域列表：order/mode/纠正/锚点/markers/洞/隐藏/面积 + 真实 pending；可上下移、删除、进入编辑面板。 */
    private fun showFlowRegionListPanel() {
        if (!::editor.isInitialized) return
        val s = editor.currentSession() ?: return
        val page = editor.currentPage()
        val regions = s.article.flowRegions.filter { it.pageIndex == page }
            .sortedWith(compareBy<com.sideroca.shinian.core.flow.FlowRegion>({ it.order }, { it.id }))
        if (regions.isEmpty()) {
            flowPanelToast("当前页还没有手画区域")
            return
        }
        val pending = try { editor.flowRegionPendingChars() } catch (_: Throwable) { emptyMap() }
        val cw = editor.contentWidthForMedia()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(6f), dp(14f), dp(8f))
        }
        box.addView(TextView(this).apply {
            text = "本页 ${regions.size} 个区域（按 order 排序）"
            textSize = 13f
            setTextColor(themeInk)
            setPadding(0, dp(2f), 0, dp(4f))
        })
        box.addView(TextView(this).apply {
            text = "未排字数来自真实排版 pending；不写死区域容量。进入编辑后：拖内部移动、右下角↘缩放、拖顶点/锚点、长按删。"
            textSize = 10.5f
            setTextColor(withAlphaPct(themeSub, 180))
            setPadding(0, 0, 0, dp(6f))
        })
        var dlgRef: AlertDialog? = null
        fun reopenList() {
            try { dlgRef?.dismiss() } catch (_: Throwable) {}
            showFlowRegionListPanel()
        }
        fun chip(text: String, action: () -> Unit): TextView =
            EditorUiKit.chip(this, text) { action() }.apply {
                textSize = 12f
                setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            }
        fun chipLp() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(5f); topMargin = dp(4f)
        }
        val outlineRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        outlineRow.addView(chip(if (editor.isFlowRegionOutlineTempHidden()) "显示本页轮廓" else "临时隐藏本页轮廓") {
            editor.toggleFlowRegionOutlineTempHidden()
            reopenList()
        }, chipLp())
        val persistentHidden = try { Settings.flowRegionOutlineHidden() } catch (_: Throwable) { false }
        outlineRow.addView(chip(if (persistentHidden) "取消常驻隐藏轮廓" else "常驻隐藏轮廓") {
            Settings.setFlowRegionOutlineHidden(!persistentHidden)
            editor.refreshFlowOutlineVisibility()
            reopenList()
        }, chipLp())
        box.addView(outlineRow)
        for (r in regions) {
            val area = try { com.sideroca.shinian.core.flow.FlowRegionCorrection.areaInContentWidth(r, cw).toInt() } catch (_: Throwable) { 0 }
            val pend = pending[r.id]
            val holeCount = (r.rings.size - 1).coerceAtLeast(0)
            box.addView(TextView(this).apply {
                text = "#${r.order} · ${r.id} · ${r.mode.name} · 流向 ${flowFrameShortLabel(r)} · 纠正 ${r.correctionMode?.name ?: "未设"} · 锚点 ${r.anchors.size} · 标记 ${r.markers.size} · 洞 $holeCount · ${if (r.hiddenVertices) "隐藏顶点" else "显示顶点"} · 面积约 $area · ${if (pend != null) "未排 $pend 字" else "待排 0 字"}"
                textSize = 11.5f
                setTextColor(themeInk)
                setPadding(0, dp(7f), 0, dp(1f))
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(chip("编辑") {
                try { dlgRef?.dismiss() } catch (_: Throwable) {}
                if (editor.focusFlowRegion(r.id)) showFlowRegionEditPanel(r.id) else flowPanelToast("区域不存在")
            }, chipLp())
            row.addView(chip("上移") {
                if (editor.moveFlowRegionOrder(r.id, -1)) reopenList() else flowPanelToast("已在最前或顺序非法")
            }, chipLp())
            row.addView(chip("下移") {
                if (editor.moveFlowRegionOrder(r.id, 1)) reopenList() else flowPanelToast("已在最后或顺序非法")
            }, chipLp())
            row.addView(chip(if (r.hiddenVertices) "显示顶点" else "隐藏顶点") {
                if (editor.toggleFlowRegionHiddenVertices(r.id)) reopenList() else flowPanelToast("操作失败")
            }, chipLp())
            row.addView(chip("删除") {
                if (editor.deleteFlowRegion(r.id)) { flowPanelToast("已删除区域（可撤销）"); reopenList() }
                else flowPanelToast("删除失败")
            }, chipLp())
            box.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(box) }
        dlgRef = AlertDialog.Builder(this)
            .setTitle("本页手画区域")
            .setView(scroll)
            .setPositiveButton("关闭", null)
            .show()
    }

    /** 单个区域编辑面板：起终点、洞、锚点列表/排序/删除、markers、缩放提示、纠正/隐顶点/删除。 */
    private fun showFlowRegionEditPanel(regionId: String) {
        val s = editor.currentSession() ?: return
        val region = s.article.flowRegions.firstOrNull { it.id == regionId } ?: run {
            showFlowRegionListPanel(); return
        }
        val cw = editor.contentWidthForMedia()
        val area = try { com.sideroca.shinian.core.flow.FlowRegionCorrection.areaInContentWidth(region, cw).toInt() } catch (_: Throwable) { 0 }
        val pending = try { editor.flowRegionPendingChars()[regionId] } catch (_: Throwable) { null }
        val holes = region.rings.drop(1)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(6f), dp(14f), dp(8f))
        }
        box.addView(TextView(this).apply {
            text = "区域 ${region.id} · order ${region.order} · ${region.mode.name} · 纠正 ${region.correctionMode?.name ?: "未设"}"
            textSize = 13f
            setTextColor(themeInk)
        })
        box.addView(TextView(this).apply {
            text = "洞 ${holes.size} · 锚点 ${region.anchors.size} · 标记 ${region.markers.size} · ${if (region.hiddenVertices) "隐藏顶点" else "显示顶点"} · 面积约 $area · ${if (pending != null) "未排 $pending 字" else "待排 0 字"}"
            textSize = 11f
            setTextColor(withAlphaPct(themeSub, 190))
            setPadding(0, dp(3f), 0, dp(4f))
        })
        var dlgRef: AlertDialog? = null
        fun reopen() {
            try { dlgRef?.dismiss() } catch (_: Throwable) {}
            if (editor.currentSession()?.article?.flowRegions?.any { it.id == regionId } == true) showFlowRegionEditPanel(regionId)
            else showFlowRegionListPanel()
        }
        fun dismissAndPick(action: () -> Boolean, hint: String) {
            try { dlgRef?.dismiss() } catch (_: Throwable) {}
            if (!action()) flowPanelToast("无法进入该模式")
            else flowPanelToast(hint)
        }
        fun chip(text: String, action: () -> Unit): TextView =
            EditorUiKit.chip(this, text) { action() }.apply {
                textSize = 12f
                setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
            }
        fun chipLp() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(5f); topMargin = dp(4f)
        }
        fun section(title: String) {
            box.addView(TextView(this).apply {
                text = title
                textSize = 11.5f
                letterSpacing = 0.05f
                setTextColor(withAlphaPct(themeSub, 170))
                setPadding(dp(1f), dp(8f), 0, dp(2f))
            })
        }
        fun addFlowRow(vararg views: android.view.View) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            for (v in views) row.addView(v, chipLp())
            box.addView(row)
        }

        section("流向（FlowFrame；默认横排不变）")
        box.addView(TextView(this).apply {
            text = "当前流向：${flowFrameLabel(region)}"
            textSize = 12f
            setTextColor(themeInk)
        })
        addFlowRow(
            chip("默认横排") {
                if (editor.setFlowRegionFrame(regionId, null)) { flowPanelToast("已恢复默认横排（可撤销）"); reopen() }
                else flowPanelToast("已是默认横排或锚点与新流向不兼容")
            },
            chip("竖排左起") {
                if (editor.setFlowRegionFrame(regionId, FlowFrameSpec.verticalLtr())) { flowPanelToast("已设置竖排左起（可撤销）"); reopen() }
                else flowPanelToast("设置失败（锚点与新流向不兼容）")
            },
            chip("古式竖排") {
                if (editor.setFlowRegionFrame(regionId, FlowFrameSpec.verticalRtl())) { flowPanelToast("已设置古式竖排（可撤销）"); reopen() }
                else flowPanelToast("设置失败（锚点与新流向不兼容）")
            }
        )
        addFlowRow(
            chip("斜向…") {
                try { dlgRef?.dismiss() } catch (_: Throwable) {}
                showFlowRegionAngledDialog(regionId)
            },
            chip("圆柱 Ribbon…") {
                try { dlgRef?.dismiss() } catch (_: Throwable) {}
                showFlowRegionRibbonDialog(regionId)
            }
        )

        section("起点 / 终点（独立语义，不等同锚点）")
        box.addView(TextView(this).apply {
            text = "起点：${region.start?.let { "(${it.x.toInt()}, ${it.y.toInt()})" } ?: "未设置"} ｜ 终点：${region.end?.let { "(${it.x.toInt()}, ${it.y.toInt()})" } ?: "未设置"}"
            textSize = 11.5f
            setTextColor(themeInk)
        })
        addFlowRow(
            chip("设置起点") { dismissAndPick({ editor.startFlowStartPick(regionId) }, "请点区域内一点设置起点") },
            chip("设置终点") { dismissAndPick({ editor.startFlowEndPick(regionId) }, "请点区域内一点设置终点") },
            chip("清除起点") { if (editor.clearFlowRegionStart(regionId)) reopen() else flowPanelToast("没有起点") },
            chip("清除终点") { if (editor.clearFlowRegionEnd(regionId)) reopen() else flowPanelToast("没有终点") }
        )

        section("洞（even-odd；不改变外轮廓/文字）")
        if (holes.isEmpty()) {
            box.addView(TextView(this).apply { text = "暂无洞"; textSize = 11.5f; setTextColor(withAlphaPct(themeSub, 170)) })
        } else {
            for (i in holes.indices) {
                addFlowRow(
                    TextView(this).apply {
                        text = "洞 #${i + 1}（${holes[i].points.size} 点）"
                        textSize = 11.5f
                        setTextColor(themeInk)
                    },
                    chip("删除洞 #${i + 1}") { if (editor.removeFlowHole(regionId, i)) reopen() else flowPanelToast("删除洞失败") }
                )
            }
        }
        addFlowRow(
            chip("添加洞（点按多边形）") { dismissAndPick({ editor.startFlowHoleDraw(regionId) }, "依次点按画洞，双击/点回起点闭合；需在外轮廓内且不自交") },
            chip("删除最后洞") { if (editor.removeLastFlowHole(regionId)) reopen() else flowPanelToast("没有可删的洞") }
        )

        section("数字 Marker（对应 AI flow.set_markers）")
        if (region.markers.isEmpty()) {
            box.addView(TextView(this).apply { text = "暂无数字标记"; textSize = 11.5f; setTextColor(withAlphaPct(themeSub, 170)) })
        } else {
            box.addView(TextView(this).apply {
                text = region.markers.sortedBy { it.number }.joinToString("  ") { "M${it.number}(${it.x.toInt()},${it.y.toInt()})" }
                textSize = 11.5f
                setTextColor(themeInk)
            })
        }
        addFlowRow(
            chip("添加数字标记（点区域）") { dismissAndPick({ editor.startFlowMarkerPick(regionId) }, "请点区域内一点添加数字标记") },
            chip("删除最后标记") { if (editor.removeLastFlowMarker(regionId)) reopen() else flowPanelToast("没有标记") },
            chip("清空标记") { if (editor.clearFlowMarkers(regionId)) reopen() else flowPanelToast("没有标记") }
        )

        section("流动锚点（按 order 排序；可上移/下移/删除/高亮）")
        val anchors = region.anchors.sortedWith(compareBy({ it.order }, { it.id }))
        if (anchors.isEmpty()) {
            box.addView(TextView(this).apply { text = "暂无锚点（点区域放置后显示）"; textSize = 11.5f; setTextColor(withAlphaPct(themeSub, 170)) })
        } else {
            for (a in anchors) {
                addFlowRow(
                    TextView(this).apply {
                        text = "#${a.order} ${a.id} (${a.x.toInt()}, ${a.y.toInt()})"
                        textSize = 11.5f
                        setTextColor(themeInk)
                    },
                    chip("↑") {
                        if (editor.moveFlowAnchorOrder(regionId, a.id, -1)) reopen() else flowPanelToast("已在最前或顺序非法")
                    },
                    chip("↓") {
                        if (editor.moveFlowAnchorOrder(regionId, a.id, 1)) reopen() else flowPanelToast("已在最后或顺序非法")
                    },
                    chip("删除") {
                        if (editor.deleteFlowAnchor(regionId, a.id)) reopen() else flowPanelToast("删除锚点失败")
                    },
                    chip("高亮") {
                        try { dlgRef?.dismiss() } catch (_: Throwable) {}
                        editor.focusFlowRegion(regionId)
                        editor.highlightFlowAnchor(regionId, a.id)
                        flowPanelToast("已高亮锚点 #${a.order}")
                    }
                )
            }
        }
        addFlowRow(
            chip("添加锚点（点区域）") { dismissAndPick({ editor.startFlowAnchorPlaceMode() }, "请在区域内部点一下放置流动锚点") },
            chip("进入编辑模式") {
                try { dlgRef?.dismiss() } catch (_: Throwable) {}
                if (editor.focusFlowRegion(regionId)) {
                    flowPanelToast("编辑模式：拖内部移动 / 右下角↘缩放 / 拖顶点锚点")
                } else flowPanelToast("区域不存在")
            }
        )

        section("其他")
        addFlowRow(
            chip("弱纠正 POLYGONIZE") { if (editor.switchFlowRegionCorrection(regionId, com.sideroca.shinian.core.flow.SketchCorrectionMode.POLYGONIZE)) reopen() else flowPanelToast("切换失败") },
            chip("强纠正 FILL") { if (editor.switchFlowRegionCorrection(regionId, com.sideroca.shinian.core.flow.SketchCorrectionMode.FILL)) reopen() else flowPanelToast("切换失败") },
            chip("无纠正 RAW") { if (editor.switchFlowRegionCorrection(regionId, com.sideroca.shinian.core.flow.SketchCorrectionMode.RAW)) reopen() else flowPanelToast("切换失败") }
        )
        addFlowRow(
            chip(if (region.hiddenVertices) "显示顶点" else "隐藏顶点") {
                if (editor.toggleFlowRegionHiddenVertices(regionId)) reopen() else flowPanelToast("操作失败")
            },
            chip("返回区域列表") {
                try { dlgRef?.dismiss() } catch (_: Throwable) {}
                showFlowRegionListPanel()
            },
            chip("删除区域") {
                if (editor.deleteFlowRegion(regionId)) {
                    try { dlgRef?.dismiss() } catch (_: Throwable) {}
                    flowPanelToast("已删除区域（可撤销）")
                    showFlowRegionListPanel()
                } else flowPanelToast("删除失败")
            }
        )

        val scroll = ScrollView(this).apply { addView(box) }
        dlgRef = AlertDialog.Builder(this)
            .setTitle("区域编辑面板")
            .setView(scroll)
            .setPositiveButton("关闭", null)
            .show()
    }

    private fun deleteCurrentPage() {
        val s = editor.currentSession() ?: return
        if (editor.pageCount() <= 1) {
            android.widget.Toast.makeText(this, "至少要保留一页", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val removedPage = editor.currentPage()
        if (!s.deletePage(removedPage)) return
        val newPage = s.pageIndex
        editor.goToPage(newPage)
        editor.notifyDocumentMutated()
        updatePageIndicator()
        android.widget.Toast.makeText(this, "已删除第 ${removedPage + 1} 页", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun startAmbient() {
        val cfg = ambientConfig
        if (cfg.path.isBlank() || !File(cfg.path).exists()) return // 本页未设置氛围音乐：不打断其他页面正在播的音乐
        if (!cfg.enabled) {
            AmbientAudioController.pause()
            return
        }
        AmbientAudioController.play(cfg.path, cfg.volumePct)
    }

    private fun updateAudioTicker() {
        val running = AudioNotePlayer.currentPathOrNull()?.let { AudioNotePlayer.isPlaying(it) } == true
        if (!running) {
            audioTickRunnable?.let { audioTickHandler.removeCallbacks(it) }
            audioTickRunnable = null
            return
        }
        if (audioTickRunnable != null) return
        val r = object : Runnable {
            override fun run() {
                if (!::editor.isInitialized) return
                editor.postInvalidateOnAnimation()
                val p = AudioNotePlayer.currentPathOrNull()
                if (p != null && AudioNotePlayer.isPlaying(p)) {
                    audioTickHandler.postDelayed(this, 120L)
                } else {
                    audioTickRunnable = null
                }
            }
        }
        audioTickRunnable = r
        audioTickHandler.postDelayed(r, 120L)
    }

    /** 氛围音乐播放时：圆形音符图标像光盘一样顺时针持续旋转。 */
    private fun startDiscSpin(view: View) {
        try {
            val anim = android.animation.ObjectAnimator.ofFloat(view, View.ROTATION, 0f, 360f)
            anim.duration = 2400L
            anim.interpolator = android.view.animation.LinearInterpolator()
            anim.repeatCount = android.animation.ValueAnimator.INFINITE
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { if (!anim.isStarted) try { anim.start() } catch (_: Throwable) {} }
                override fun onViewDetachedFromWindow(v: View) { try { anim.cancel() } catch (_: Throwable) {} }
            })
            anim.start()
        } catch (_: Throwable) {}
    }

    private fun showAmbientAudioMenu(anchor: View) {
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "氛围音乐"))
        val fileName = if (ambientConfig.path.isEmpty()) "未设置" else File(ambientConfig.path).name
        val state = TextView(this).apply {
            text = "当前：$fileName · ${if (ambientConfig.enabled) "开启" else "关闭"}"
            textSize = 13f
            setTextColor(themeSub)
        }
        box.addView(state)
        box.addView(EditorUiKit.sliderRow(this, "音量", 0, 100, ambientConfig.volumePct, { "$it%" }) { v ->
            ambientConfig = ambientConfig.copy(volumePct = v)
            AmbientAudioStore.save(this, noteId, ambientConfig)
            if (AmbientAudioController.currentPath() == ambientConfig.path) AmbientAudioController.setVolume(v)
        })
        var popup: android.widget.PopupWindow? = null
        fun act(label: String, run: () -> Unit) {
            box.addView(EditorUiKit.actionButton(this, label) { popup?.dismiss(); run() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        }
        act("选择音频文件…") { ambientAudioPicker.launch("audio/*") }
        if (ambientConfig.path.isNotEmpty() && File(ambientConfig.path).exists()) {
            act(if (ambientConfig.enabled) "暂停氛围音乐" else "播放氛围音乐") {
                ambientConfig = ambientConfig.copy(enabled = !ambientConfig.enabled)
                AmbientAudioStore.save(this, noteId, ambientConfig)
                if (ambientConfig.enabled) startAmbient() else AmbientAudioController.pause()
            }
            act("移除氛围音乐") {
                val oldPath = ambientConfig.path
                AmbientAudioStore.clear(this, noteId)
                ambientConfig = AmbientConfig()
                AmbientAudioController.stopIfPath(oldPath)
                android.widget.Toast.makeText(this, "已移除氛围音乐", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        box.addView(EditorUiKit.hint(this, "氛围音乐独立于笔记正文：不显示内容块，进入笔记时在后台循环播放；离开页面自动暂停。"))
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, anchor, "card.note.ambient", box)
    }

    private fun beginRecording() {
        if (audioRecorder?.isRecording == true) return
        val rec = AudioRecorder(this)
        if (rec.start()) {
            audioRecorder = rec
            android.widget.Toast.makeText(this, "开始录音：在音频卡片里点「停止并插入」结束", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            android.widget.Toast.makeText(this, "录音启动失败（检查麦克风权限）", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 音频卡片（长按面板音频按钮打开）：
     * - 录音按钮 + 录音计时 + 停止并插入 + 取消录音；
     * - 选择音频文件；
     * 长按面板按钮不再直接开始录音，卡片内实时刷新计时。
     */
    private fun showAudioCard() {
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "音频"))
        val status = TextView(this).apply {
            textSize = 13.5f
            setTextColor(themeInk)
        }
        val timer = TextView(this).apply {
            textSize = 22f
            setTextColor(themeAccent)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(4f), 0, dp(2f))
        }
        val recordBtn = EditorUiKit.actionButton(this, "开始录音") {}
        val pickBtn = EditorUiKit.actionButton(this, "选择音频文件…") {}
        val cancelBtn = EditorUiKit.actionButton(this, "取消录音") {}
        val lp = { v: TextView ->
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f)
            }
        }
        box.addView(status)
        box.addView(timer)
        box.addView(recordBtn, lp(recordBtn))
        box.addView(pickBtn, lp(pickBtn))
        box.addView(cancelBtn, lp(cancelBtn))
        box.addView(EditorUiKit.hint(this, "长按面板上的音频按钮打开本卡片；点按音频按钮仍是直接选择音频文件。录音结束后会插入到当前光标处。"))
        var popup: android.widget.PopupWindow? = null
        val tickHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var tickRunnable: Runnable? = null
        fun fmt(ms: Long): String {
            val s = (ms.coerceAtLeast(0L) / 1000L)
            return String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60)
        }
        fun refresh() {
            val rec = audioRecorder
            val recording = rec?.isRecording == true
            if (recording) {
                status.text = "正在录音…"
                timer.text = "● " + fmt(rec?.elapsedMs() ?: 0L)
                recordBtn.text = "停止并插入"
                cancelBtn.visibility = View.VISIBLE
                pickBtn.visibility = View.GONE
            } else {
                status.text = if (audioRecorder == null) "未在录音" else "录音已停止"
                timer.text = ""
                recordBtn.text = "开始录音"
                cancelBtn.visibility = View.GONE
                pickBtn.visibility = View.VISIBLE
            }
        }
        recordBtn.setOnClickListener {
            if (audioRecorder?.isRecording == true) {
                finishRecordingAndInsert()
                popup?.dismiss()
            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                beginRecording()
                refresh()
            } else {
                recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        pickBtn.setOnClickListener {
            popup?.dismiss()
            audioPicker.launch("audio/*")
        }
        cancelBtn.setOnClickListener {
            try { audioRecorder?.cancel() } catch (_: Throwable) {}
            audioRecorder = null
            refresh()
            popup?.dismiss()
        }
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.note.audio", box, onDismiss = {
            audioCardRefresh = null
            tickRunnable?.let { tickHandler.removeCallbacks(it) }
            tickRunnable = null
        })
        audioCardRefresh = { refresh() }
        refresh()
        val r = object : Runnable {
            override fun run() {
                if (audioRecorder?.isRecording == true) {
                    refresh()
                    tickHandler.postDelayed(this, 200L)
                } else {
                    refresh()
                }
            }
        }
        tickRunnable = r
        tickHandler.post(r)
    }

    private fun finishRecordingAndInsert() {
        if (blockMediaInsertIfTextSelected()) {
            try { audioRecorder?.stop() } catch (_: Throwable) {}
            audioRecorder = null
            return
        }
        val rec = audioRecorder ?: return
        audioRecorder = null
        val res = rec.stop()
        if (res == null) {
            android.widget.Toast.makeText(this, "录音失败或无内容", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val b = editor.baseFontPx
        val ok = editor.insertInlineObjectAtCaret(
            kind = "audio",
            payload = mapOf(
                "path" to res.path,
                "title" to res.title,
                "durationMs" to res.durationMs.toString()
            ),
            width = 170f * d,
            ascent = -b * 1.4f,
            descent = b * 0.4f,
            placeholder = '\uE004'
        )
        if (ok) {
            AudioNotePlayer.onStateChanged = { editor.postInvalidateOnAnimation(); updateAudioTicker() }
            android.widget.Toast.makeText(this, "录音已保存并插入（${res.durationMs / 1000}秒）", android.widget.Toast.LENGTH_SHORT).show()
        }
        audioCardRefresh?.invoke()
    }

    private fun insertPickedAudio(uri: Uri) {
        if (blockMediaInsertIfTextSelected()) return
        try {
            val dir = File(filesDir, "media").apply { mkdirs() }
            val file = File(dir, "aud_${System.nanoTime()}.audio")
            val input = contentResolver.openInputStream(uri) ?: return
            input.use { inp -> FileOutputStream(file).use { out -> inp.copyTo(out) } }
            var duration = 0L
            var mmr: MediaMetadataRetriever? = null
            try {
                mmr = MediaMetadataRetriever()
                mmr.setDataSource(file.absolutePath)
                duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } catch (_: Throwable) {
            } finally {
                try { mmr?.release() } catch (_: Throwable) {}
            }
            val b = editor.baseFontPx
            val title = "语音"
            val ok = editor.insertInlineObjectAtCaret(
                kind = "audio",
                payload = mapOf(
                    "path" to file.absolutePath,
                    "title" to title,
                    "durationMs" to duration.toString()
                ),
                width = 170f * d,
                ascent = -b * 1.4f,
                descent = b * 0.4f,
                placeholder = '\uE004'
            )
            if (ok) {
                AudioNotePlayer.onStateChanged = { editor.postInvalidateOnAnimation(); updateAudioTicker() }
                android.widget.Toast.makeText(this, "已插入音频", android.widget.Toast.LENGTH_SHORT).show()
            }
        } catch (t: Throwable) {
            android.widget.Toast.makeText(this, "音频插入失败：${t.message}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun ensureAudioStillReferenced() {
        val path = AudioNotePlayer.currentPathOrNull() ?: return
        val article = editor.currentArticle() ?: return
        val still = article.blocks.values.any { b ->
            b is com.sideroca.shinian.core.model.TextBlock && b.objects.any { it.kind == "audio" && it.payload["path"] == path }
        }
        if (!still) AudioNotePlayer.stop()
    }

    private fun showMediaFullscreen(blockId: BlockId) {
        val s = editor.currentSession() ?: return
        val media = s.article.blocks[blockId] as? MediaBlock ?: return
        videoLayer?.onPause()
        val placement = s.article.mediaPlacements[blockId]
        MediaFullscreenDialog.show(this, media, placement) { videoLayer?.onResume() }
    }

    /** 新横向区域“生长框”参数卡片（装饰效果，不参与排版/命中）。 */
    private fun showRegionHintCard() {
        val cur = Settings.regionGrowStyle()
        var enabled = cur.enabled
        var duration = cur.durationMs.coerceIn(200, 3000)
        var fadeOut = cur.fadeOutMs.coerceIn(0, 1000)
        var lineWidth = Math.round(cur.lineWidthDp * 10f).coerceIn(5, 80)
        var corner = Math.round(cur.cornerRadiusDp).coerceIn(0, 40)
        var maxHeight = Math.round(cur.maxHeightDp).coerceIn(40, 400)
        var color: Int? = cur.color
        var imagePath = cur.imagePath
        var imageAlpha = Math.round(cur.imageAlpha * 100f).coerceIn(0, 100)
        var imageScale = Math.round(cur.imageScale * 100f).coerceIn(10, 300)
        var mode = if (cur.mode == "fade") "fade" else "grow"
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "区域生长框"))
        box.addView(EditorUiKit.hint(this, "插入媒体/换行切出新的横向空白区域时，两条线从左上角长到右下角汇合（上→右→下；左→下→右）。只是提示，不挡文字/点击；超高空白区最多画 maxHeight。颜色盘含 64 套配色预设 + 手动输入数值。"))
        var popup: android.widget.PopupWindow? = null
        val toggle = EditorUiKit.chip(this, if (enabled) "效果：开" else "效果：关", selected = enabled) {
            enabled = !enabled
            popup?.dismiss()
            showRegionHintCard()
        }
        box.addView(toggle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        modeRow.addView(EditorUiKit.chip(this, "两线生长", selected = mode == "grow") { mode = "grow" })
        modeRow.addView(EditorUiKit.chip(this, "整框淡入", selected = mode == "fade") { mode = "fade" }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        box.addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        box.addView(EditorUiKit.sliderRow(this, "生长速度（总时长）", 200, 3000, duration, { "${it} ms" }) { duration = it })
        box.addView(EditorUiKit.sliderRow(this, "结束后淡出", 0, 1000, fadeOut, { "${it} ms" }) { fadeOut = it })
        box.addView(EditorUiKit.sliderRow(this, "线宽", 5, 80, lineWidth, { String.format("%.1f dp", it / 10f) }) { lineWidth = it })
        box.addView(EditorUiKit.sliderRow(this, "圆角", 0, 40, corner, { "${it} dp" }) { corner = it })
        box.addView(EditorUiKit.sliderRow(this, "最大高度（无限高区域）", 40, 400, maxHeight, { "${it} dp" }) { maxHeight = it })
        val colorBtn = EditorUiKit.actionButton(this, "") {}
        fun colorText(): String = color?.let { String.format("线颜色：#%08X", it) } ?: "线颜色：跟随主题"
        colorBtn.text = colorText()
        colorBtn.setOnClickListener {
            EditorUiKit.showColorPalette(this, "区域框线颜色", color ?: themeAccent) { c ->
                color = c
                colorBtn.text = colorText()
            }
        }
        box.addView(colorBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        var imgBtn: android.widget.TextView? = null
        imgBtn = EditorUiKit.actionButton(this, if (imagePath.isBlank()) "导入图片（作为线纹理）" else "已导入图片（点此更换）") {
            regionHintImageCallback = { path ->
                imagePath = path
                imgBtn?.text = "已导入图片（点此更换）"
            }
            regionHintImagePicker.launch("image/*")
        }
        box.addView(imgBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        box.addView(EditorUiKit.sliderRow(this, "图片透明度", 0, 100, imageAlpha, { "${it}%" }) { imageAlpha = it })
        box.addView(EditorUiKit.sliderRow(this, "图片缩放", 10, 300, imageScale, { "${it}%" }) { imageScale = it })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, EditorUiKit.dp(this@FinalEditActivity, 10f), 0, 0)
        }
        row.addView(EditorUiKit.chip(this, "取消") { popup?.dismiss() })
        row.addView(EditorUiKit.chip(this, "清除图片") {
            imagePath = ""
            android.widget.Toast.makeText(this, "已清除区域框图片（点应用生效）", android.widget.Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        row.addView(EditorUiKit.chip(this, "应用", selected = true) {
            Settings.setRegionGrowStyle(
                cur.copy(
                    enabled = enabled,
                    durationMs = duration,
                    fadeOutMs = fadeOut,
                    lineWidthDp = lineWidth / 10f,
                    cornerRadiusDp = corner.toFloat(),
                    maxHeightDp = maxHeight.toFloat(),
                    color = color,
                    mode = mode,
                    imagePath = imagePath,
                    imageAlpha = imageAlpha / 100f,
                    imageScale = imageScale / 100f
                )
            )
            try { editor.previewRegionHints() } catch (_: Throwable) {}
            android.widget.Toast.makeText(this, "已保存区域框设置", android.widget.Toast.LENGTH_SHORT).show()
            popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        box.addView(row)
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.region_hint", box)
    }

    /** 选区字体卡片：先选文字，再从操作按钮里切换这一段/这几个字的字体。 */
    private fun showFontCard() {
        val s = editor.currentSession() ?: return
        val ranges = s.selectedTextRanges()
        val hasSelection = ranges.isNotEmpty()
        val cur = s.styleAtSelectionStart().fontFamily
        val count = ranges.sumOf { (it.end - it.start).coerceAtLeast(0) }
        val options = listOf<Pair<String?, String?>>(
            null to "默认（跟随整篇）",
            "sans" to "黑体（系统）",
            "serif" to "宋体",
            "mono" to "等宽",
            "wenkai" to "文楷",
            "xingshu" to "行书",
            "xiaowei" to "小薇宋",
            "smiley" to "得意黑"
        )
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "字体"))
        box.addView(EditorUiKit.hint(this, if (hasSelection) "批量应用到选中的 $count 个字；选中哪一段就改哪一段；默认=跟随整篇正文字体。" else "当前没有选区：选择的字体将作为下一次输入文字的字体；长按/拖选文字后再打开可批量改选中段。"))
        var popup: android.widget.PopupWindow? = null
        for ((key, label) in options) {
            val text = label + if (cur == key) "（当前）" else ""
            box.addView(EditorUiKit.actionButton(this, text) {
                if (s.applyTextStyle { it.copy(fontFamily = key) }) {
                    editor.notifyDocumentMutated()
                    Toast.makeText(this, "已切换字体：$label", Toast.LENGTH_SHORT).show()
                }
                popup?.dismiss()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = EditorUiKit.dp(this@FinalEditActivity, 5f)
            })
        }
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.note.font", box)
    }

    /** 长按选字后召唤的“字符间距”卡片：滑条实时预览，应用时只记一步撤销。 */
    private fun showCharSpacingCard() {
        val s = editor.currentSession() ?: return
        val ranges = s.selectedTextRanges()
        val hasSelection = ranges.isNotEmpty()
        val firstCp = ranges.firstNotNullOfOrNull { r ->
            val b = s.article.blocks[r.blockId] as? com.sideroca.shinian.core.model.TextBlock
            if (b != null && r.start in b.text.indices) Character.codePointAt(b.text, r.start) else null
        } ?: '字'.code
        val base = s.styleAtSelectionStart().glyphAdjust
            ?: Settings.glyphDefaults().forCodePoint(firstCp)
            ?: Settings.defaultGlyphAdjust()
            ?: GlyphAdjust()
        var before = Math.round(base.spaceBeforeEm * 100f).toInt().coerceIn(-100, 100)
        var after = Math.round(base.spaceAfterEm * 100f).toInt().coerceIn(-100, 100)
        var offsetX = Math.round(base.offsetXEm * 100f).toInt().coerceIn(-100, 100)
        var offsetY = Math.round(base.offsetYEm * 100f).toInt().coerceIn(-100, 100)
        var pitch = Math.round(base.pitchDeg).toInt().coerceIn(-60, 60)
        var rotation = Math.round(base.rotationDeg).toInt().coerceIn(-180, 180)
        val count = ranges.sumOf { (it.end - it.start).coerceAtLeast(0) }
        fun currentAdjust(): GlyphAdjust? = GlyphAdjust(
            spaceBeforeEm = before / 100f,
            spaceAfterEm = after / 100f,
            offsetXEm = offsetX / 100f,
            offsetYEm = offsetY / 100f,
            hangToPrevLine = base.hangToPrevLine,
            pitchDeg = pitch.toFloat(),
            rotationDeg = rotation.toFloat()
        ).normalized()
        fun previewNow() {
            if (!hasSelection) return
            s.previewGlyphAdjust(currentAdjust())
            editor.previewGlyphSpacingChanged()
        }
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "字符间距"))
        box.addView(EditorUiKit.hint(this, if (hasSelection) "批量作用于当前选中的 $count 个字：左/右间隔（相邻两字之间 = 左字的右间距 + 右字的左间距，会叠加）只改变视觉位置，不影响换行判定；偏移/朝向/旋转也不撑行高。拖动滑条实时预览。" else "当前没有选区：调整的字距/偏移/旋转将作为下一次输入文字的样式；长按/拖选文字后再打开可批量应用并实时预览。"))
        var popup: android.widget.PopupWindow? = null
        fun dragStart() = EditorUiKit.setPopupAlpha(popup, 0.28f)
        fun dragStop() = EditorUiKit.setPopupAlpha(popup, 1f)
        box.addView(EditorUiKit.sliderRowWithTracking(this, "左间距（字前）", -100, 100, before, { String.format("%.2f em", it / 100f) }, { dragStart() }, { dragStop() }) { before = it; previewNow() })
        box.addView(EditorUiKit.sliderRowWithTracking(this, "右间距（字后）", -100, 100, after, { String.format("%.2f em", it / 100f) }, { dragStart() }, { dragStop() }) { after = it; previewNow() })
        box.addView(EditorUiKit.sliderRowWithTracking(this, "左右偏移", -100, 100, offsetX, { String.format("%.2f em", it / 100f) }, { dragStart() }, { dragStop() }) { offsetX = it; previewNow() })
        box.addView(EditorUiKit.sliderRowWithTracking(this, "上下偏移", -100, 100, offsetY, { String.format("%.2f em", it / 100f) }, { dragStart() }, { dragStop() }) { offsetY = it; previewNow() })
        box.addView(EditorUiKit.sliderRowWithTracking(this, "立体朝向（正=朝用户 / 负=朝屏幕内）", -60, 60, pitch, { "${it}°" }, { dragStart() }, { dragStop() }) { pitch = it; previewNow() })
        box.addView(EditorUiKit.sliderRowWithTracking(this, "左右旋转（绕字中心）", -180, 180, rotation, { "${it}°" }, { dragStart() }, { dragStop() }) { rotation = it; previewNow() })
        var committed = false
        fun dismissCancel() { popup?.dismiss() }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, EditorUiKit.dp(this@FinalEditActivity, 10f), 0, 0)
        }
        row.addView(EditorUiKit.chip(this, "取消") { dismissCancel() })
        row.addView(EditorUiKit.chip(this, "恢复默认") {
            if (hasSelection) {
                s.previewGlyphAdjust(null)
                if (s.commitGlyphAdjustPreview()) {
                    editor.notifyDocumentMutated()
                    Toast.makeText(this, "已恢复选区字符间距", Toast.LENGTH_SHORT).show()
                } else {
                    editor.previewGlyphSpacingChanged()
                }
            } else {
                if (s.applyOrStoreStyle { it.copy(glyphAdjust = null) }) {
                    editor.notifyDocumentMutated()
                    Toast.makeText(this, "已清除下次输入字距", Toast.LENGTH_SHORT).show()
                }
            }
            committed = true
            popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = EditorUiKit.dp(this@FinalEditActivity, 6f) })
        row.addView(EditorUiKit.chip(this, "默认规则") {
            val cat = GlyphCategory.of(firstCp)
            committed = true
            s.cancelGlyphAdjustPreview()
            editor.previewGlyphSpacingChanged()
            popup?.dismiss()
            (panelView ?: editor).post { showGlyphDefaultsCard(cat) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = EditorUiKit.dp(this@FinalEditActivity, 6f) })
        box.addView(row)
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, EditorUiKit.dp(this@FinalEditActivity, 6f), 0, 0)
        }
        row2.addView(EditorUiKit.chip(this, if (hasSelection) "应用到选中的 $count 个字" else "设为下次输入字距", selected = true) {
            if (hasSelection) {
                s.beginGlyphAdjustPreview()
                s.previewGlyphAdjust(currentAdjust())
                if (s.commitGlyphAdjustPreview()) {
                    editor.notifyDocumentMutated()
                    Toast.makeText(this, "已应用到选中的 $count 个字", Toast.LENGTH_SHORT).show()
                } else {
                    editor.previewGlyphSpacingChanged()
                }
            } else {
                if (s.applyOrStoreStyle { it.copy(glyphAdjust = currentAdjust()) }) {
                    editor.notifyDocumentMutated()
                    Toast.makeText(this, "已设置为下次输入字距", Toast.LENGTH_SHORT).show()
                }
            }
            committed = true
            popup?.dismiss()
        })
        box.addView(row2)
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.char_spacing", box, onDismiss = {
            if (!committed) {
                s.cancelGlyphAdjustPreview()
                editor.previewGlyphSpacingChanged()
            }
        })
    }

    /** 默认字符间距：按字符类别 + 用户手动添加的指定字（单字默认优先于类别）。 */
    private fun showGlyphDefaultsCard(initialCategory: GlyphCategory = GlyphCategory.HAN) {
        var currentCat: GlyphCategory? = initialCategory
        var currentCp: Int? = null
        val stored = Settings.glyphDefaults()
        val map = LinkedHashMap<GlyphCategory, GlyphAdjust>()
        map.putAll(stored.byCategory)
        val charMap = LinkedHashMap<Int, GlyphAdjust>()
        charMap.putAll(stored.byCodePoint)
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "默认字符间距"))
        box.addView(EditorUiKit.hint(this, "按字符类别分别设置默认（大写/小写/汉字/数字/中文标点/英文标点/空白/其他），还可点「＋指定字」给某个具体字符单独的默认间距（优先于类别）。只改视觉位置，不影响换行；单字/选区的单独设置优先于这里。"))
        val chipsHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipsHost)
        }
        box.addView(chipsScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val slidersHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(slidersHost)
        var popup: android.widget.PopupWindow? = null
        var addCharDialog: () -> Unit = {}
        fun render() {
            chipsHost.removeAllViews()
            for (cat in GlyphCategory.values()) {
                val chip = EditorUiKit.chip(this, cat.label, selected = currentCp == null && cat == currentCat) {
                    currentCat = cat
                    currentCp = null
                    render()
                }
                chipsHost.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = EditorUiKit.dp(this@FinalEditActivity, 6f)
                })
            }
            for (cp in charMap.keys.toList()) {
                val label = "字「${String(Character.toChars(cp))}」"
                val chip = EditorUiKit.chip(this, label, selected = currentCp == cp) {
                    currentCp = cp
                    currentCat = null
                    render()
                }
                chipsHost.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = EditorUiKit.dp(this@FinalEditActivity, 6f)
                })
            }
            val addChip = EditorUiKit.chip(this, "＋指定字") { addCharDialog() }
            chipsHost.addView(addChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            slidersHost.removeAllViews()
            val cp = currentCp
            val cur = if (cp != null) {
                charMap[cp] ?: map[GlyphCategory.of(cp)] ?: GlyphAdjust()
            } else {
                map[currentCat ?: initialCategory] ?: GlyphAdjust()
            }
            var b = Math.round(cur.spaceBeforeEm * 100f).toInt().coerceIn(-100, 100)
            var a = Math.round(cur.spaceAfterEm * 100f).toInt().coerceIn(-100, 100)
            var x = Math.round(cur.offsetXEm * 100f).toInt().coerceIn(-100, 100)
            var y = Math.round(cur.offsetYEm * 100f).toInt().coerceIn(-100, 100)
            var p = Math.round(cur.pitchDeg).toInt().coerceIn(-60, 60)
            var r = Math.round(cur.rotationDeg).toInt().coerceIn(-180, 180)
            fun put() {
                val adj = GlyphAdjust(b / 100f, a / 100f, x / 100f, y / 100f, cur.hangToPrevLine, p.toFloat(), r.toFloat()).normalized()
                if (cp != null) {
                    if (adj == null) charMap.remove(cp) else charMap[cp] = adj
                } else {
                    val key = currentCat ?: initialCategory
                    if (adj == null) map.remove(key) else map[key] = adj
                }
            }
            slidersHost.addView(EditorUiKit.sliderRow(this, "左间距（字前）", -100, 100, b, { String.format("%.2f em", it / 100f) }) { b = it; put() })
            slidersHost.addView(EditorUiKit.sliderRow(this, "右间距（字后）", -100, 100, a, { String.format("%.2f em", it / 100f) }) { a = it; put() })
            slidersHost.addView(EditorUiKit.sliderRow(this, "左右偏移", -100, 100, x, { String.format("%.2f em", it / 100f) }) { x = it; put() })
            slidersHost.addView(EditorUiKit.sliderRow(this, "上下偏移", -100, 100, y, { String.format("%.2f em", it / 100f) }) { y = it; put() })
            slidersHost.addView(EditorUiKit.sliderRow(this, "立体朝向（正=朝用户 / 负=朝屏幕内）", -60, 60, p, { "${it}°" }) { p = it; put() })
            slidersHost.addView(EditorUiKit.sliderRow(this, "左右旋转（绕字中心）", -180, 180, r, { "${it}°" }) { r = it; put() })
        }
        addCharDialog = {

            val input = EditText(this).apply {
                hint = "输入一个字符（如 ， 或 的）"
                textSize = 16f
                isSingleLine = true
                setPadding(EditorUiKit.dp(this@FinalEditActivity, 16f), EditorUiKit.dp(this@FinalEditActivity, 10f),
                    EditorUiKit.dp(this@FinalEditActivity, 16f), EditorUiKit.dp(this@FinalEditActivity, 10f))
            }
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("添加指定字的默认间距")
                .setView(input)
                .setPositiveButton("添加") { _, _ ->
                    val txt = input.text?.toString().orEmpty().trim()
                    if (txt.isEmpty()) {
                        Toast.makeText(this, "请输入一个字符", Toast.LENGTH_SHORT).show()
                    } else {
                        val cp = Character.codePointAt(txt, 0)
                        if (!charMap.containsKey(cp)) {
                            charMap[cp] = map[GlyphCategory.of(cp)] ?: GlyphAdjust()
                        }
                        currentCp = cp
                        currentCat = null
                        render()
                    }
                }
                .setNegativeButton("取消", null)
                .show().also { com.sideroca.shinian.ui.UiDialogControls.attach(this, it) }
                }
        render()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, EditorUiKit.dp(this@FinalEditActivity, 10f), 0, 0)
        }
        row.addView(EditorUiKit.chip(this, "取消") { popup?.dismiss() })
        row.addView(EditorUiKit.chip(this, "清除当前") {
            val cp = currentCp
            if (cp != null) charMap.remove(cp) else map.remove(currentCat ?: initialCategory)
            render()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = EditorUiKit.dp(this@FinalEditActivity, 6f) })
        row.addView(EditorUiKit.chip(this, "应用", selected = true) {
            Settings.setGlyphDefaults(GlyphDefaults(LinkedHashMap(map), LinkedHashMap(charMap)))
            editor.refreshStyle()
            Toast.makeText(this, "已保存默认字符间距", Toast.LENGTH_SHORT).show()
            popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = EditorUiKit.dp(this@FinalEditActivity, 6f) })
        box.addView(row)
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, panelView ?: editor, "card.glyph_defaults", box)
    }

    private fun showMediaCard(blockId: BlockId) {
        val s = editor.currentSession() ?: return
        val media = s.article.blocks[blockId] as? MediaBlock ?: return
        val initialPl = s.article.mediaPlacements[blockId] ?: return
        if (!s.beginMediaEdit(blockId)) return
        editor.beginMediaGesturePreview(blockId)
        var finalized = false
        var popup: android.widget.PopupWindow? = null
        var syncing = false
        var overflowHint: TextView? = null
        var polygonEditor: MediaPolygonEditorView? = null
        fun currentPl(): MediaPlacement = s.article.mediaPlacements[blockId] ?: initialPl
        fun displayAspect(pl: MediaPlacement): Float {
            val disp = MediaGeometry.displayBox(pl)
            val a = disp.width / disp.height.coerceAtLeast(1f)
            return if (a.isFinite() && a > 0f) a else 1f
        }
        fun refreshOverflowHint() {
            val h = overflowHint ?: return
            val pl = currentPl()
            if (pl.displayExceedsPlaceholder) {
                h.text = "当前显示框大于占位框（${String.format("%.0f", pl.width)}×${String.format("%.0f", pl.height)} > ${String.format("%.0f", pl.occupancyWidth)}×${String.format("%.0f", pl.occupancyHeight)}）：允许溢出绘制，不裁剪画面；排版/命中/选择仍按占位框。"
            } else {
                h.text = "显示框可以大于占位框：允许溢出绘制，不裁剪画面；排版/命中/选择仍按占位框。"
            }
        }
        fun commitPreview() {
            if (finalized) return
            finalized = true
            val changed = s.endMediaEdit()
            editor.endMediaGesturePreview()
            if (changed) editor.notifyDocumentMutated()
        }
        fun cancelPreview() {
            if (finalized) return
            finalized = true
            s.cancelMediaEdit()
            editor.endMediaGesturePreview()
        }
        fun preview(transform: (MediaPlacement) -> MediaPlacement) {
            if (finalized) return
            if (s.updateMediaPlacementDuringGesture(blockId) { transform(it) }) {
                editor.updateMediaGesturePreview(blockId)
            }
            refreshOverflowHint()
            polygonEditor?.aspectRatio = displayAspect(currentPl())
        }
        fun fmtNum(v: Float): String = String.format("%.1f", v)
        fun numField(value: Float, hintText: String): EditText = EditorUiKit.field(this, fmtNum(value), hintText).apply {
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }

        val occWField = numField(initialPl.occupancyWidth, "占位宽")
        val occHField = numField(initialPl.occupancyHeight, "占位高")
        val scaleField = numField(initialPl.placeholderScale, "占位缩放")
        val dispWField = numField(initialPl.width, "显示宽")
        val dispHField = numField(initialPl.height, "显示高")
        val cornerField = numField(initialPl.cornerRadius, "圆角半径")
        val aspectField = numField(initialPl.shapeAspectRatio, "宽高比（0=跟随）")

        val shapeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val shapeScroll = HorizontalScrollView(this).apply { addView(shapeRow) }
        val shapeSpecs = listOf(
            MediaShape.RECT to "矩形",
            MediaShape.ROUND to "圆角矩形",
            MediaShape.CIRCLE to "圆形",
            MediaShape.OVAL to "椭圆",
            MediaShape.CAPSULE to "胶囊",
            MediaShape.CUSTOM to "自定义"
        )
        val fixedCheck = CheckBox(this).apply {
            text = "固定占位框（改显示宽高时占位框不变）"
            textSize = 13f
            setTextColor(EditorUiKit.ink(this@FinalEditActivity))
            isChecked = initialPl.placeholderFixed
            setPadding(0, dp(4f), 0, dp(2f))
        }
        val polyEditor = MediaPolygonEditorView(this).apply {
            previewBitmap = mediaCache?.bitmapFor(media, initialPl)
            aspectRatio = displayAspect(initialPl)
        }
        polygonEditor = polyEditor
        val addEdgeChip = EditorUiKit.chip(this, "＋边中点") { polyEditor.insertPointOnLongestEdge() }
        val deletePointChip = EditorUiKit.chip(this, "删除选中点") { polyEditor.deleteSelectedPoint() }
        val restorePolyChip = EditorUiKit.chip(this, "恢复四点矩形") { polyEditor.restoreRect() }

        fun updatePolygonButtons() {
            val canDelete = polyEditor.canDeleteSelected()
            deletePointChip.isEnabled = canDelete
            deletePointChip.alpha = if (canDelete) 1f else 0.4f
        }

        fun syncFieldsFromCurrent() {
            if (syncing) return
            syncing = true
            try {
                val pl = currentPl()
                occWField.setText(fmtNum(pl.occupancyWidth))
                occHField.setText(fmtNum(pl.occupancyHeight))
                scaleField.setText(fmtNum(pl.placeholderScale))
                dispWField.setText(fmtNum(pl.width))
                dispHField.setText(fmtNum(pl.height))
                cornerField.setText(fmtNum(pl.cornerRadius))
                aspectField.setText(fmtNum(pl.shapeAspectRatio))
                fixedCheck.isChecked = pl.placeholderFixed
            } finally {
                syncing = false
            }
            refreshOverflowHint()
        }

        fun syncPolygonEditorFromPlacement() {
            val pl = currentPl()
            // 统一从 MediaFootprint（显式 footprint 优先，否则旧 shape 派生）读取当前生效外环
            val pts = com.sideroca.shinian.core.model.MediaClipShapeBinder.outerPolygonPoints(pl)
            polyEditor.setPoints(pts)
            polyEditor.aspectRatio = displayAspect(pl)
            updatePolygonButtons()
        }

        fun rebuildShapes() {
            shapeRow.removeAllViews()
            val cur = currentPl()
            shapeSpecs.forEach { (shape, label) ->
                val chip = EditorUiKit.chip(this, label, selected = cur.shape == shape) {
                    preview { pl ->
                        when (shape) {
                            MediaShape.CUSTOM -> {
                                if (pl.footprint != null) pl.copy(shape = shape)
                                else {
                                    val pts = MediaPolygonGeometry.parse(pl.customPolygonPoints, pl.width, pl.height)
                                    if (pts.size >= 3 || pl.customShapePath.isNotBlank()) pl.copy(shape = shape)
                                    else MediaClipShapeBinder.applyPolygonPoints(pl, MediaPolygonGeometry.defaultRect())
                                        ?.copy(shape = shape, customPolygonPoints = MediaPolygonGeometry.serialize(MediaPolygonGeometry.defaultRect()))
                                        ?: pl.copy(shape = shape, customPolygonPoints = MediaPolygonGeometry.serialize(MediaPolygonGeometry.defaultRect()))
                                }
                            }
                            else -> {
                                // 选内建形状时清掉显式 footprint，避免旧自定义轮廓继续覆盖新选择
                                val base = MediaClipShapeBinder.clearFootprint(pl)
                                if (shape == MediaShape.CIRCLE && base.shapeAspectRatio <= 0f) base.copy(shape = shape, shapeAspectRatio = 1f)
                                else base.copy(shape = shape)
                            }
                        }
                    }
                    syncFieldsFromCurrent()
                    syncPolygonEditorFromPlacement()
                    rebuildShapes()
                }
                shapeRow.addView(chip, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6f) })
            }
        }

        fun bindNumeric(field: EditText, onChange: (Float) -> Unit) {
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(editable: Editable?) {
                    if (syncing) return
                    val v = editable?.toString()?.trim()?.toFloatOrNull() ?: return
                    onChange(v)
                }
            })
        }
        fun bindOptional(field: EditText, onChange: (Float?) -> Unit) {
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(editable: Editable?) {
                    if (syncing) return
                    val t = editable?.toString()?.trim().orEmpty()
                    if (t.isEmpty()) onChange(null) else t.toFloatOrNull()?.let(onChange) ?: return
                }
            })
        }

        bindOptional(occWField) { v ->
            if (v == null) preview { it.copy(placeholderWidth = null) }
            else if (v > 0f) preview { it.copy(placeholderWidth = v) }
        }
        bindOptional(occHField) { v ->
            if (v == null) preview { it.copy(placeholderHeight = null) }
            else if (v > 0f) preview { it.copy(placeholderHeight = v) }
        }
        bindNumeric(scaleField) { v -> if (v > 0f) preview { it.copy(placeholderScale = v) } }
        bindNumeric(dispWField) { v ->
            if (v > 0f) preview { pl -> pl.withDisplayWidth(v, preservePlaceholder = pl.placeholderFixed) }
        }
        bindNumeric(dispHField) { v ->
            if (v > 0f) preview { pl -> pl.withDisplayHeight(v, preservePlaceholder = pl.placeholderFixed) }
        }
        bindNumeric(cornerField) { v -> if (v >= 0f) preview { it.copy(cornerRadius = v) } }
        bindNumeric(aspectField) { v -> if (v >= 0f) preview { it.copy(shapeAspectRatio = v) } }
        fixedCheck.setOnCheckedChangeListener { _, checked ->
            if (syncing) return@setOnCheckedChangeListener
            preview { pl ->
                if (checked) pl.copy(
                    placeholderFixed = true,
                    placeholderWidth = pl.placeholderWidth ?: pl.occupancyWidth,
                    placeholderHeight = pl.placeholderHeight ?: pl.occupancyHeight
                ) else pl.copy(placeholderFixed = false)
            }
            syncFieldsFromCurrent()
        }

        polyEditor.onPolygonChanged = { pts ->
            val wasCustom = currentPl().shape == MediaShape.CUSTOM
            preview { pl ->
                val withFoot = MediaClipShapeBinder.applyPolygonPoints(pl, pts) ?: pl
                withFoot.copy(
                    shape = MediaShape.CUSTOM,
                    customPolygonPoints = MediaPolygonGeometry.serialize(pts),
                    customShapePath = ""
                )
            }
            if (!wasCustom) rebuildShapes()
        }
        polyEditor.onSelectionChanged = { updatePolygonButtons() }

        // 第 1 页：只放操作，不放参数/形状。
        val pageOps = EditorUiKit.box(this)
        pageOps.addView(EditorUiKit.title(this, if (media.kind == MediaKind.VIDEO) "视频操作" else "媒体操作"))
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("移动" to {
            editor.startMediaMove(blockId)
            android.widget.Toast.makeText(this, "按住媒体拖动改位置，点空白结束", android.widget.Toast.LENGTH_SHORT).show()
        })
        items.add("旋转 90°" to {
            if (s.updateMediaPlacement(blockId) { it.copy(rotationDeg = (it.rotationDeg + 90f) % 360f) }) {
                editor.notifyDocumentMutated()
            }
        })
        items.add("调整大小（占位面积）" to { showResizeMediaDialog(blockId) })
        items.add("删除（燃烧特效）" to { deleteMediaWithBurn(blockId) })
        items.add("黑洞吞噬删除" to { deleteMediaWithHole(blockId) })
        for ((label, action) in items) {
            pageOps.addView(EditorUiKit.actionButton(this, label) {
                commitPreview()
                popup?.dismiss()
                action()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        }
        // 操作卡片底部预留低视觉层级的内容区（后续导入素材/独立音效/删文字/搜索等自定义项排这里）。
        pageOps.addView(TextView(this).apply {
            text = "＋ 自定义内容区（后续可放导入素材 / 独立音效 / 删文字 / 搜索）"
            textSize = 10.5f
            setTextColor(withAlphaPct(themeSub, 110))
            gravity = Gravity.CENTER
            setPadding(dp(6f), dp(12f), dp(6f), dp(4f))
            alpha = 0.65f
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })

        // 第 2 页：形状/占位/显示参数 + 多边形点编辑器。
        val pageShape = EditorUiKit.box(this)
        pageShape.addView(EditorUiKit.title(this, "形状与占位"))
        pageShape.addView(EditorUiKit.hint(this, "占位框决定排版/命中/选择/避让/面积；显示形状只决定绘制裁切（画面等比不拉伸）。改动实时预览，应用后整体撤销。"))

        pageShape.addView(EditorUiKit.sectionLabel(this, "显示形状"))
        pageShape.addView(shapeScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        presetRow.addView(EditorUiKit.chip(this, "三角预设") {
            preview { pl -> MediaClipShapeBinder.applyPreset(pl, MediaClipPreset.TRIANGLE)?.copy(shape = MediaShape.CUSTOM) ?: pl }
            syncFieldsFromCurrent(); syncPolygonEditorFromPlacement(); rebuildShapes()
        })
        presetRow.addView(EditorUiKit.chip(this, "清除显式轮廓") {
            preview { pl -> MediaClipShapeBinder.clearFootprint(pl) }
            syncFieldsFromCurrent(); syncPolygonEditorFromPlacement(); rebuildShapes()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        pageShape.addView(presetRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
        pageShape.addView(EditorUiKit.hint(this, "圆形预设会写宽高比 1 得正圆；旧笔记 CIRCLE 且宽高比 0 仍按旧椭圆渲染，点“圆形”可改成正圆。"))

        // 第三档降级：暂不开放“占位缩放/占位宽高/固定占位/显示框”双尺寸控件；
        // 媒体面积统一在“操作 → 调整大小（占位面积）”里改；字段仍保留兼容旧数据。
        pageShape.addView(EditorUiKit.hint(this, "媒体面积请用“操作 → 调整大小（占位面积）”；旧数据的占位覆盖仍兼容读取。"))

        pageShape.addView(EditorUiKit.sectionLabel(this, "形状参数"))
        val paramRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        paramRow.addView(cornerField, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        paramRow.addView(aspectField, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f) })
        pageShape.addView(paramRow)
        pageShape.addView(EditorUiKit.hint(this, "圆角半径/宽高比单位与编辑器坐标一致；宽高比 0=跟随占位框。"))

        pageShape.addView(EditorUiKit.sectionLabel(this, "自定义多边形（CUSTOM 点编辑器）"))
        pageShape.addView(polyEditor, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
        pageShape.addView(EditorUiKit.hint(this, "拖顶点改形（支持凹多边形）；点边可加点；把一点拖到另一顶点附近会吸附合并（如 4→3 三角形）；至少 3 点。排版/命中/选择仍按矩形占位框，不按不规则轮廓。"))
        val polyBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }
        polyBtnRow.addView(addEdgeChip)
        polyBtnRow.addView(deletePointChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        polyBtnRow.addView(restorePolyChip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        pageShape.addView(polyBtnRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) })
        pageShape.addView(EditorUiKit.hint(this, "手绘/预设写入统一 MediaFootprint（显示框归一化），旧 customPolygonPoints 同步保留兼容；渲染/命中/全屏/视频/GIF 共用同一轮廓。"))

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8f), 0, 0)
        }
        actionRow.addView(EditorUiKit.chip(this, "取消") {
            cancelPreview()
            popup?.dismiss()
        })
        actionRow.addView(EditorUiKit.chip(this, "恢复默认") {
            preview { pl ->
                // 恢复打开卡片时的显示宽高 + 形状/占位/自定义默认；位置与旋转保持不变。
                pl.resetShapeDefaults(initialPl.width, initialPl.height)
            }
            syncFieldsFromCurrent()
            syncPolygonEditorFromPlacement()
            rebuildShapes()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        actionRow.addView(EditorUiKit.chip(this, "应用", selected = true) {
            commitPreview()
            popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6f) })
        pageShape.addView(actionRow)

        syncFieldsFromCurrent()
        syncPolygonEditorFromPlacement()
        rebuildShapes()
        refreshOverflowHint()
        updatePolygonButtons()

        popup = EditorUiKit.showTwoPageCard(
            activity = this,
            anchor = editor,
            tabLabels = listOf("操作", "形状与占位"),
            pages = listOf(pageOps, pageShape),
            initialPage = 0,
            focusable = true,
            onDismiss = { cancelPreview() }
        )
        if (popup == null) cancelPreview()
    }

    private fun showResizeMediaDialog(blockId: BlockId) {
        val s = editor.currentSession() ?: return
        val initialPl = s.article.mediaPlacements[blockId] ?: return
        val cw = editor.contentWidthForMedia().coerceAtLeast(1f)
        // 面积滑条语义：调整的是占位框（排版/命中/避让），显示框按同一比例缩放。
        val startOccW = initialPl.occupancyWidth.takeIf { it > 0f } ?: initialPl.width.coerceAtLeast(1f)
        val startOccH = initialPl.occupancyHeight.takeIf { it > 0f } ?: initialPl.height.coerceAtLeast(1f)
        // 面积滑条范围放开：1% 内容宽（可小于一行高）到 400% 内容宽（可放到远超屏幕）
        val minPct = 1
        val maxPct = 400
        val initialPct = ((startOccW / cw) * 100f).toInt().coerceIn(minPct, maxPct)
        val startPct = initialPct
        if (!s.beginMediaEdit(blockId)) return
        editor.beginMediaGesturePreview(blockId)
        var finalized = false
        var popup: android.widget.PopupWindow? = null
        fun cancelPreview() {
            if (finalized) return
            finalized = true
            s.cancelMediaEdit()
            editor.endMediaGesturePreview()
            EditorUiKit.setPopupAlpha(popup, 1f)
        }
        fun applyPreview() {
            if (finalized) return
            finalized = true
            val okEnd = s.endMediaEdit()
            editor.endMediaGesturePreview()
            EditorUiKit.setPopupAlpha(popup, 1f)
            if (okEnd) editor.notifyDocumentMutated()
        }
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "媒体占位面积（占位框保持比例，位置不动）"))
        box.addView(EditorUiKit.sliderRowWithTracking(
            this,
            "占位框宽度（内容宽%）",
            minPct, maxPct, startPct,
            { "$it%" },
            onStartTracking = { EditorUiKit.setPopupAlpha(popup, 0.28f) },
            onStopTracking = { EditorUiKit.setPopupAlpha(popup, 1f) }
        ) { v ->
            if (finalized) return@sliderRowWithTracking
            val targetOccW = cw * v / 100f
            val targetOccH = (targetOccW * startOccH / startOccW).coerceAtLeast(1f)
            if (s.updateMediaPlacementDuringGesture(blockId) { it.withOccupancy(targetOccW, targetOccH) }) {
                editor.updateMediaGesturePreview(blockId)
            }
        })
        box.addView(EditorUiKit.hint(this, "滑条改占位框面积（显示框等比跟随，画面不拉伸）；范围 1%–400% 内容宽；拖动时卡片半透明看预览，松手恢复；应用后一次撤销"))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10f), 0, 0)
        }
        row.addView(EditorUiKit.chip(this, "取消") {
            cancelPreview()
            popup?.dismiss()
        })
        row.addView(EditorUiKit.chip(this, "应用", selected = true) {
            applyPreview()
            popup?.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8f) })
        box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        popup = com.sideroca.shinian.ui.UiCardHost.showNativeCard(this, editor, "card.media.resize", box, onDismiss = {
            EditorUiKit.setPopupAlpha(popup, 1f)
            cancelPreview()
        })
    }

    private fun updatePageIndicator() {
        val ind = pageIndicator ?: return
        if (!::editor.isInitialized) return
        val book = Settings.bookPageMode()
        val cur = editor.currentPage()
        val count = editor.pageCount()
        ind.visibility = if (book) View.GONE else View.VISIBLE
        ind.text = "${cur + 1}/$count"
        val badge = bookPageBadge
        if (badge != null) {
            badge.visibility = if (book) View.VISIBLE else View.GONE
            badge.text = "${cur + 1} / $count"
            val lp = badge.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                val bm = dp(12f) + (lastBarsBottomInset.coerceAtLeast(0))
                if (lp.bottomMargin != bm) {
                    lp.bottomMargin = bm
                    badge.layoutParams = lp
                }
            }
        }
        updateWordCount()
    }

    /** 实际字数显示（不写死画区容量；容量随字号/行高/字形宽度/样式由真实排版动态决定）。 */
    private fun updateWordCount() {
        val view = wordCountView ?: return
        if (!::editor.isInitialized) return
        val article = editor.currentArticle() ?: run {
            view.text = "· 全篇 0 字"
            return
        }
        val page = editor.currentPage()
        if (wordCountArticle === article && wordCountPage == page) return
        wordCountArticle = article
        wordCountPage = page
        val (pageChars, totalChars) = NoteWordCount.counts(article, page)
        val totalPages = editor.pageCount()
        view.text = if (totalPages <= 1) {
            "· 全篇 $totalChars 字"
        } else {
            "· 本页 $pageChars / 全篇 $totalChars 字"
        }
    }

    private fun refreshSelectionBar() {
        val has = editor.currentSession()?.hasSelection() == true
        selectionBar?.visibility = if (has) View.VISIBLE else View.GONE
        if (has) {
            val s = editor.currentSession()
            val sel = s?.selectedTextForCopy()?.trim().orEmpty()
            val kind = com.sideroca.shinian.core.edit.SmartSelection.linkKind(sel)
            selectionLinkChip?.let { chip ->
                chip.visibility = if (kind != null) View.VISIBLE else View.GONE
                chip.text = when (kind) { "email" -> "发邮件"; "url" -> "打开链接"; else -> "打开链接" }
            }
            updateSelectionColorRow()
            if (!selectionBarWasVisible) rebuildSelectionQuickRow()
            selectionBarWasVisible = true
        } else {
            selectionBarWasVisible = false
            selectionColorRow?.visibility = View.GONE
        }
        updateEditingChrome(lastImeOpen)
    }

    /** 长按选区操作条：显示选中文字颜色（默认色 + 所有显式字色，多色全部显示）。 */
    private fun updateSelectionColorRow() {
        val row = selectionColorRow ?: return
        val s = editor.currentSession()
        val a = s?.selectionAnchor
        val f = s?.caret
        if (s == null || a == null || f == null) {
            row.removeAllViews()
            row.visibility = View.GONE
            return
        }
        val stats = SelectionMath.textColorStats(s.article, a, f)
        row.removeAllViews()
        if (stats.colors.isEmpty()) {
            row.visibility = View.GONE
            return
        }
        row.visibility = View.VISIBLE
        val label = TextView(this).apply {
            text = if (stats.hasMultipleColors) "选中字色（${stats.colors.size} 种）" else "选中字色"
            textSize = 11.5f
            setTextColor(withAlphaPct(themeSub, 200))
            includeFontPadding = false
        }
        row.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8f) })
        for (c in stats.colors) {
            val swatch = View(this)
            val fill = c.color ?: themeInk
            swatch.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(fill)
                setStroke(dp(1f).coerceAtLeast(1), withAlphaPct(themeSub, 150))
            }
            val desc = if (c.isDefault) "默认字色" else String.format("#%06X", (c.color ?: 0) and 0xFFFFFF)
            swatch.contentDescription = desc
            swatch.tag = "selection_color_${c.color ?: 0}"
            row.addView(swatch, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(6f) })
        }
        val detail = stats.colors.joinToString(" · ") { c ->
            val name = if (c.isDefault) "默认" else String.format("#%06X", (c.color ?: 0) and 0xFFFFFF)
            "$name×${c.count}"
        }
        val detailView = TextView(this).apply {
            text = detail
            textSize = 10.5f
            setTextColor(withAlphaPct(themeSub, 175))
            includeFontPadding = false
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(detailView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun toolLabelFor(id: String): String =
        EditorPanelSpecs.defaultTools().firstOrNull { it.id == id }?.label ?: id

    /** 无灰线框的纯文字按钮（折叠卡删除/配置卡重置等使用）。 */
    private fun plainActionButton(label: String, color: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(color)
            background = null
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            minHeight = dp(42f)
            isClickable = true
            setOnClickListener { onClick() }
            com.sideroca.shinian.Touch.press(this, 0.96f)
        }

    /** 按当前使用频次/偏好重建选区第一面板常用三按钮。 */
    private fun rebuildSelectionQuickRow() {
        val row = selectionQuickRow ?: return
        val usage = try { Settings.toolUsageCounts() } catch (_: Throwable) { emptyMap() }
        val preferred = try { Settings.selectionQuickToolsPreferred() } catch (_: Throwable) { emptyList() }
        val ids = SelectionQuickTools.resolve(usage, preferred)
        val available = EditorPanelSpecs.defaultTools().map { it.id }.toSet()
        row.removeAllViews()
        for ((idx, id) in ids.withIndex()) {
            if (id !in available) continue
            val label = toolLabelFor(id)
            val chip = EditorUiKit.chip(this, label) {
                panelController?.tapTool(id)
            }
            chip.contentDescription = "选区常用:$label"
            row.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (idx > 0) marginStart = dp(6f) })
        }
    }

    /** 常用三按钮设置/重置入口：点选最多 3 个工具（顺序即显示顺序），重置清空偏好与使用频次。 */
    internal fun showSelectionQuickToolsConfig() {
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "选区常用三按钮"))
        box.addView(EditorUiKit.hint(this, "点选最常用的工具（最多 3 个，顺序即显示顺序）；操作面板里对应按钮仍保留。"))
        val usage = try { Settings.toolUsageCounts() } catch (_: Throwable) { emptyMap() }
        val preferred = try { Settings.selectionQuickToolsPreferred() } catch (_: Throwable) { emptyList() }
        val selected = SelectionQuickTools.resolve(usage, preferred).toMutableList()
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var render: () -> Unit
        render = {
            grid.removeAllViews()
            var line: LinearLayout? = null
            for ((i, id) in SelectionQuickTools.ELIGIBLE_IDS.withIndex()) {
                if (i % 4 == 0) {
                    line = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(3f), 0, 0)
                    }
                    grid.addView(line, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ))
                }
                val order = selected.indexOf(id)
                val base = toolLabelFor(id)
                val label = if (order >= 0) "${order + 1}.$base" else base
                val chip = EditorUiKit.chip(this, label, selected = order >= 0) {
                    if (selected.contains(id)) {
                        selected.remove(id)
                    } else if (selected.size >= SelectionQuickTools.MAX_COUNT) {
                        Toast.makeText(this, "最多选 3 个常用工具", Toast.LENGTH_SHORT).show()
                        return@chip
                    } else {
                        selected.add(id)
                    }
                    try { Settings.setSelectionQuickToolsPreferred(selected) } catch (_: Throwable) {}
                    render()
                    rebuildSelectionQuickRow()
                }
                line?.addView(chip, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6f) })
            }
        }
        render()
        box.addView(grid, fieldLp())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8f), 0, 0)
        }
        row.addView(plainActionButton("重置默认", themeSub) {
            try { Settings.resetSelectionQuickTools() } catch (_: Throwable) {}
            selected.clear()
            selected.addAll(SelectionQuickTools.resolve(emptyMap(), emptyList()))
            render()
            rebuildSelectionQuickRow()
            Toast.makeText(this, "已重置为默认常用三按钮", Toast.LENGTH_SHORT).show()
        })
        row.addView(EditorUiKit.chip(this, "完成", selected = true) {
            rebuildSelectionQuickRow()
            selectionQuickPopup?.dismiss()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8f) })
        box.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        selectionQuickPopup = EditorUiKit.showCard(this, panelView ?: editor, box, focusable = true)
    }

    private fun openSelectedLink() {
        val text = editor.currentSession()?.selectedTextForCopy()?.trim().orEmpty()
        if (text.isEmpty()) return
        val kind = com.sideroca.shinian.core.edit.SmartSelection.linkKind(text) ?: return
        try {
            if (kind == "email") {
                startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${text}")))
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                    com.sideroca.shinian.core.edit.SmartSelection.normalizeUrl(text)
                )))
            }
        } catch (_: Throwable) {
            android.widget.Toast.makeText(this, "没有可处理该链接的应用", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun searchHighlightLabel(color: Int): String =
        String.format("高亮色 #%08X", color)

    internal fun showSearchCard(prefill: String = "") {
        val s = editor.currentSession() ?: return
        activeSearchHighlightColor = try { Settings.searchHighlightColor() } catch (_: Throwable) { 0x66FFD54F.toInt() }
        val box = EditorUiKit.box(this)
        box.addView(EditorUiKit.title(this, "搜索正文"))
        val field = EditorUiKit.field(this, prefill, "输入要查找的文字")
        field.isSingleLine = true
        box.addView(field, fieldLp())
        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4f), 0, 0)
        }
        val colorChip = EditorUiKit.chip(this, searchHighlightLabel(activeSearchHighlightColor))
        metaRow.addView(colorChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        val countLabel = TextView(this).apply {
            textSize = 12f
            setTextColor(withAlphaPct(themeSub, 190))
            includeFontPadding = false
            setPadding(dp(10f), 0, 0, 0)
        }
        metaRow.addView(countLabel, LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ))
        box.addView(metaRow, fieldLp())

        val resultList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val resultScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(resultList, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        box.addView(resultScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(230f)
        ).apply { topMargin = dp(4f) })

        var popup: android.widget.PopupWindow? = null
        lateinit var refreshResults: () -> Unit
        fun makeSnippet(m: ArticleSearchMatch): CharSequence {
            val ssb = android.text.SpannableStringBuilder()
            ssb.append("${m.index + 1}. ")
            val start = ssb.length
            ssb.append(m.snippet)
            val r = ArticleSearch.snippetHighlight(m)
            if (r != null) {
                ssb.setSpan(
                    android.text.style.BackgroundColorSpan(activeSearchHighlightColor),
                    start + r.first, start + r.last + 1,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                ssb.setSpan(
                    android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    start + r.first, start + r.last + 1,
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            return ssb
        }
        refreshResults = {
            val q = field.text?.toString().orEmpty()
            val matches = if (q.isEmpty()) emptyList() else ArticleSearch.findAll(s.article, q)
            resultList.removeAllViews()
            countLabel.text = when {
                q.isEmpty() -> ""
                matches.isEmpty() -> "没有匹配"
                else -> "共 ${matches.size} 处"
            }
            for (m in matches.take(80)) {
                val row = TextView(this).apply {
                    text = makeSnippet(m)
                    textSize = 13.5f
                    setTextColor(themeInk)
                    includeFontPadding = false
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(8f), dp(9f), dp(8f), dp(9f))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = 8f * d
                        setColor(withAlphaPct(themeSub, 14))
                    }
                    isClickable = true
                    setOnClickListener {
                        jumpToSearchMatch(m)
                        popup?.dismiss()
                    }
                }
                resultList.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4f) })
            }
        }
        colorChip.setOnClickListener {
            EditorUiKit.showColorPalette(this, "搜索高亮色", activeSearchHighlightColor) { c ->
                activeSearchHighlightColor = c
                try { Settings.setSearchHighlightColor(c) } catch (_: Throwable) {}
                colorChip.text = searchHighlightLabel(c)
                if (activeSearchMatch != null) editor.setSearchHighlight(activeSearchMatch, c)
                refreshResults()
            }
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshResults() }
        })
        popup = EditorUiKit.showCard(this, panelView ?: editor, box, focusable = true)
        if (prefill.isNotEmpty()) field.setSelection(prefill.length)
        refreshResults()
    }

    /** 点搜索片段：切到所在页、选中命中文字、页面高亮关键词（非默认字色文字不高亮覆盖）。 */
    internal fun jumpToSearchMatch(m: ArticleSearchMatch) {
        val s = editor.currentSession() ?: return
        val pair = ArticleSearch.selectionFor(s.article, m) ?: run {
            Toast.makeText(this, "这段文字已变化，请重新搜索", Toast.LENGTH_SHORT).show()
            return
        }
        if (s.pageIndex != m.pageIndex) s.goToPage(m.pageIndex)
        if (!s.selectTextRange(m.blockId, m.start, m.end)) return
        activeSearchMatch = m
        editor.setSearchHighlight(m, activeSearchHighlightColor)
        updatePageIndicator()
        panelController?.refresh()
        refreshSelectionBar()
        editor.revealCaret()
    }

    private fun copySelection() {
        val text = editor.currentSession()?.selectedTextForCopy().orEmpty()
        if (text.isEmpty()) {
            android.widget.Toast.makeText(this, "没有可复制的文字", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("拾念", text))
        android.widget.Toast.makeText(this, "已复制", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isEmpty()) return
        editor.insertPlainText(text)
    }

    private fun shareSelection() {
        val text = editor.currentSession()?.selectedTextForCopy().orEmpty()
        if (text.isEmpty()) return
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(i, "分享选区"))
    }

    private fun loadArticle(n: Note) {
        val sourceNote = if (backMode) {
            val data = BackNoteStore.load(this, noteId)
            n.copy(title = backTitleText.ifEmpty { n.title + "·背面" }, content = data?.content.orEmpty())
        } else n
        val article = NoteArticleLoader.load(
            context = this,
            note = sourceNote,
            contentWidth = (resources.displayMetrics.widthPixels - dp(40f)).coerceAtLeast(120).toFloat(),
            baseFontPx = editor.baseFontPx,
            density = d
        )
        editor.setArticle(article)
        // 不再从 alpha=0 做 360ms 浮现：切后台/重建回来会看到“先空白一会儿才显示文字”。
        var ambCfg = AmbientAudioStore.load(this, noteId)
        if (ambCfg.path.isNotBlank() && File(ambCfg.path).exists() &&
            Settings.ambientAutoPlayOnOpen() && !ambCfg.enabled) {
            ambCfg = ambCfg.copy(enabled = true)
            AmbientAudioStore.save(this, noteId, ambCfg)
        }
        ambientConfig = ambCfg
        updateUndoButtons()
        panelController?.refresh()
        updatePageIndicator()
        editor.post { syncMediaLayers() }
    }

    private fun syncMediaLayers() {
        try { videoLayer?.sync() } catch (_: Throwable) {}
        try { gifLayer?.sync() } catch (_: Throwable) {}
        try { chromeLayer?.bringToFront() } catch (_: Throwable) {}
    }

    /** 顶部撤销/重做统一入口：文档刷新、按钮状态、字数/页码、选区/面板、媒体层一起刷新。 */
    private fun performUndo(): Boolean {
        val ok = editor.undo()
        updateUndoButtons()
        updatePageIndicator()
        panelController?.refresh()
        refreshSelectionBar()
        return ok
    }

    private fun performRedo(): Boolean {
        val ok = editor.redo()
        updateUndoButtons()
        updatePageIndicator()
        panelController?.refresh()
        refreshSelectionBar()
        return ok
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
        if (legacyBackedUp || raw.isBlank()) return
        if (raw.contains("\"formatVersion\"")) {
            // 正常 v2：不用旧格式备份；但 v2 解析失败（损坏或版本比当前新）必须在覆盖前单独留底。
            val valid = try { ArticleCodec.decode(raw) != null } catch (_: Throwable) { false }
            if (valid) return
            try {
                val dir = File(filesDir, "legacy_note_backup").apply { mkdirs() }
                val f = File(dir, "note_${noteId}_v2corrupt.json")
                if (!f.exists()) f.writeText(raw)
                legacyBackedUp = true
            } catch (_: Throwable) {
            }
            return
        }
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
        try {
            val encoded = ArticleCodec.encode(article)
            // 保存前文字守恒保护：非删除操作若让正文文字骤减，至少把上一版完整留底并写日志。
            try {
                val oldRaw = n.content
                if (oldRaw.isNotBlank()) {
                    val oldArticle = ArticleCodec.decode(oldRaw)
                    if (oldArticle != null) {
                        val oldLen = ArticlePlainText.plain(oldArticle).length
                        val newLen = ArticlePlainText.plain(article).length
                        if (oldLen >= 100 && newLen < oldLen * 0.4 && oldLen - newLen > 60) {
                            val dir = File(filesDir, "pre_shrink_backup").apply { mkdirs() }
                            File(dir, "note_${noteId}_pre_shrink.json").writeText(oldRaw)
                            Logs.w(
                                "FinalEditActivity",
                                "保存时文字骤减 ${oldLen}→${newLen}（note=$noteId），已把上一版留底到 pre_shrink_backup"
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            if (backMode) {
                BackNoteStore.save(this, noteId, backTitleText, encoded)
                Repo.byId(noteId)?.let { cur -> Repo.update(cur.copy(updatedAt = System.currentTimeMillis())) }
                dirty = false
                return
            }
            ensureLegacyBackupIfNeeded(n.content)
            n.content = encoded
            n.updatedAt = System.currentTimeMillis()
            Repo.update(n)
            dirty = false
        } catch (t: Throwable) {
            Logs.e("FinalEditActivity", t, "flushSave 失败 noteId=$noteId")
        }
    }

    // ───────────────────────── 本地 AI 控制台宿主接口 ─────────────────────────

    override fun aiState(): org.json.JSONObject {
        val out = org.json.JSONObject().put("ok", true)
        try {
            val s = editor.currentSession()
            val article = s?.article ?: editor.currentArticle()
            out.put("noteId", noteId)
                .put("title", if (::titleEdit.isInitialized) titleEdit.text.toString() else note?.title.orEmpty())
                .put("text", article?.let { ArticlePlainText.plain(it) } ?: "")
                .put("formatVersion", ArticleCodec.FORMAT_VERSION)
                .put("pageCount", editor.pageCount())
                .put("currentPage", editor.currentPage())
                .put("engine", "final")
            if (s != null) {
                out.put("undoDepth", s.undoDepth).put("redoDepth", s.redoDepth)
                val c = s.caret
                if (c != null) {
                    out.put("caret", org.json.JSONObject()
                        .put("streamId", c.streamId.value)
                        .put("blockId", c.blockId?.value ?: "")
                        .put("offset", c.offsetInBlock)
                        .put("virtual", c.isVirtual))
                }
                out.put("hasSelection", s.hasSelection())
                val ranges = org.json.JSONArray()
                for (r in s.selectedTextRanges()) {
                    ranges.put(org.json.JSONObject().put("blockId", r.blockId.value)
                        .put("start", r.start).put("end", r.end))
                }
                out.put("selectionRanges", ranges)
                out.put("selectedMedia", s.selectedMedia?.value ?: "")
                val blocks = org.json.JSONArray()
                for (id in s.article.logicalOrder) {
                    val b = s.article.blocks[id] ?: continue
                    val bo = org.json.JSONObject().put("id", id.value).put("type",
                        when (b) {
                            is com.sideroca.shinian.core.model.TextBlock -> "text"
                            is MediaBlock -> "media"
                            else -> "pageBreak"
                        })
                    if (b is com.sideroca.shinian.core.model.TextBlock) {
                        bo.put("chars", b.text.length).put("objects", b.objects.size)
                    }
                    blocks.put(bo)
                }
                out.put("blocks", blocks)
                val media = org.json.JSONArray()
                for (id in s.article.logicalOrder) {
                    val pl = s.article.mediaPlacements[id] ?: continue
                    val blk = s.article.blocks[id] as? MediaBlock ?: continue
                    media.put(org.json.JSONObject().put("id", id.value).put("kind", blk.kind.name.lowercase())
                        .put("source", blk.source)
                        .put("x", pl.x.toDouble()).put("y", pl.y.toDouble())
                        .put("width", pl.width.toDouble()).put("height", pl.height.toDouble())
                        .put("shape", pl.shape.name.lowercase())
                        .put("shapeRadius", pl.cornerRadius.toDouble())
                        .put("rotation", pl.rotationDeg.toInt()))
                }
                out.put("media", media)
                try {
                    out.put("flow", com.sideroca.shinian.core.flow.FlowCommandHandler.state(s))
                } catch (_: Throwable) {}
            }
            val tools = org.json.JSONArray()
            for (t in com.sideroca.shinian.editor.panel.EditorPanelSpecs.defaultTools()) tools.put(t.id)
            out.put("tools", tools)
        } catch (t: Throwable) {
            out.put("ok", false).put("error", t.message ?: "state_failed")
        }
        return out
    }

    override fun aiSnapshotPng(): ByteArray? {
        return try {
            val v = findViewById<View>(android.R.id.content) ?: window?.decorView ?: return null
            val w = v.width
            val h = v.height
            if (w <= 0 || h <= 0) return null
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            v.draw(c)
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            try { bmp.recycle() } catch (_: Throwable) {}
            out.toByteArray()
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveAiColor(v: Any?): Int? {
        if (v == null) return null
        if (v is Number) return v.toInt()
        val s = v.toString().trim()
        if (s.startsWith("#")) {
            val h = s.substring(1)
            val full = when (h.length) { 6 -> "FF$h"; 8 -> h; else -> return null }
            return full.toLongOrNull(16)?.toInt()
        }
        if (s.startsWith("0x", true)) return s.substring(2).toLongOrNull(16)?.toInt()
        s.toLongOrNull()?.toInt()?.let { return it }
        val token = when (s.lowercase()) {
            "ink" -> R.attr.cInk
            "note_ink", "noteink" -> R.attr.cNoteInk
            "sub", "subtext" -> R.attr.cSub
            "accent" -> R.attr.cAccent
            "page", "bg", "background" -> R.attr.cBg
            "card" -> R.attr.cCard
            "line" -> R.attr.cLine
            "danger", "red" -> R.attr.cRed
            else -> 0
        }
        if (token != 0) return try { Themes.color(this, token) } catch (_: Throwable) { null }
        return null
    }

    private fun aiFindMedia(args: org.json.JSONObject): BlockId? {
        val s = editor.currentSession() ?: return null
        val direct = args.optString("id", args.optString("mediaId", ""))
        if (direct.isNotEmpty() && s.article.mediaPlacements.containsKey(BlockId(direct))) return BlockId(direct)
        val idx = args.optInt("mediaIndex", args.optInt("index", -1))
        if (idx >= 0) {
            var i = 0
            for (id in s.article.logicalOrder) {
                if (s.article.mediaPlacements.containsKey(id)) {
                    if (i == idx) return id
                    i++
                }
            }
        }
        return null
    }

    private fun aiInsertMediaFromPath(path: String, kind: MediaKind, args: org.json.JSONObject): Boolean {
        val f = File(path)
        if (!f.exists() || f.length() <= 0L) return false
        val cw = editor.contentWidthForMedia()
        var mw = args.optDouble("width", 0.0).toFloat()
        var mh = 0f
        var sourcePath = path
        var baseRot = -1
        if (kind == MediaKind.VIDEO) {
            val norm = try { VideoNormalizer.normalizeIfNeeded(path) } catch (_: Throwable) { VideoNormalizer.Result(path, 0, false) }
            sourcePath = if (norm.normalized && norm.path.isNotEmpty()) norm.path else path
            baseRot = VideoMediaNormalizer.normalizeDeg(norm.rotationDeg)
            val nat = MediaNaturalSize.forVideo(sourcePath, baseRot) ?: return false
            if (mw <= 0f) {
                mw = nat.width
                mh = nat.height
            } else {
                mh = mw * nat.height / nat.width
            }
        } else {
            val nat = MediaNaturalSize.forImage(path) ?: return false
            if (mw <= 0f) {
                mw = nat.width
                mh = nat.height
            } else {
                mh = mw * nat.height / nat.width
            }
        }
        val pl = if (args.has("x") && args.has("y")) {
            MediaPlacement(
                editor.currentPage(),
                args.optDouble("x", 0.0).toFloat().coerceAtLeast(0f),
                args.optDouble("y", 0.0).toFloat().coerceAtLeast(0f),
                mw, mh
            )
        } else {
            val slot = editor.mediaInsertionPlacement(mw, mh) ?: return false
            MediaPlacement(editor.currentPage(), slot.x, slot.y, slot.width, slot.height)
        }
        val id = BlockId("m_${System.nanoTime()}")
        val media = MediaBlock(id, kind, sourcePath, baseRotationDeg = baseRot)
        return editor.insertMediaAtCaret(media, pl)
    }

    override fun aiAction(action: String, args: org.json.JSONObject): org.json.JSONObject {
        val out = org.json.JSONObject()
        try {
            val s = editor.currentSession()
            if (action.startsWith("flow.")) {
                val sess = s ?: return out.put("ok", false).put("error", "no_note_open")
                val res = com.sideroca.shinian.core.flow.FlowCommandHandler.execute(sess, action, args)
                if (res.optBoolean("ok", false)) editor.notifyDocumentMutated()
                return res
            }
            if (action.startsWith("media.")) {
                val sess = s ?: return out.put("ok", false).put("error", "no_note_open")
                val res = com.sideroca.shinian.core.media.MediaCommandHandler.execute(sess, action, args)
                if (res.optBoolean("ok", false)) editor.notifyDocumentMutated()
                return res
            }
            when (action) {
                "invoke_tool" -> {
                    val id = args.optString("tool", args.optString("id", ""))
                    val arg = if (args.has("arg")) args.optString("arg") else null
                    val ok = panelController?.invokeTool(id, arg) == true
                    return out.put("ok", ok).put("tool", id).also { if (!ok) it.put("error", "unknown_or_disabled_tool") }
                }
                "new_page" -> {
                    val p = editor.newPageAndSwitch()
                    updatePageIndicator()
                    return if (p != null) out.put("ok", true).put("page", p) else out.put("ok", false).put("error", "new_page_failed")
                }
                "undo" -> return out.put("ok", performUndo())
                "redo" -> return out.put("ok", performRedo())
                "save" -> { flushSave(); return out.put("ok", true) }
                "set_glyph_adjust" -> {
                    val ok = if (args.optBoolean("clear", false)) {
                        s?.applyGlyphAdjust(null) == true
                    } else {
                        val adj = GlyphAdjust(
                            spaceBeforeEm = args.optDouble("space_before_em", args.optDouble("space_before", 0.0)).toFloat(),
                            spaceAfterEm = args.optDouble("space_after_em", args.optDouble("space_after", 0.0)).toFloat(),
                            offsetXEm = args.optDouble("offset_x_em", args.optDouble("offset_x", 0.0)).toFloat(),
                            offsetYEm = args.optDouble("offset_y_em", args.optDouble("offset_y", 0.0)).toFloat(),
                            hangToPrevLine = args.optBoolean("hang_to_prev_line", false),
                            pitchDeg = args.optDouble("pitch_deg", args.optDouble("pitch", 0.0)).toFloat(),
                            rotationDeg = args.optDouble("rotation_deg", args.optDouble("rotation", 0.0)).toFloat()
                        ).normalized()
                        s?.applyGlyphAdjust(adj) == true
                    }
                    if (ok) editor.notifyDocumentMutated()
                    return out.put("ok", ok).also { if (!ok) it.put("error", "no_selection") }
                }
                "set_title" -> {
                    val txt = args.optString("text", args.optString("title", ""))
                    if (::titleEdit.isInitialized) titleEdit.setText(txt)
                    return out.put("ok", true)
                }
                "set_text" -> {
                    val txt = args.optString("text", "")
                    val bid = BlockId("t_ai")
                    val a = Article(
                        id = "note_$noteId",
                        title = note?.title.orEmpty(),
                        blocks = mapOf(bid to com.sideroca.shinian.core.model.TextBlock(bid, txt)),
                        logicalOrder = listOf(bid),
                        streams = listOf(com.sideroca.shinian.core.model.TextStream(
                            com.sideroca.shinian.core.model.StreamId("main"), 0,
                            com.sideroca.shinian.core.model.StreamAnchor(1f, 1f), listOf(bid)
                        )),
                        mediaPlacements = emptyMap()
                    )
                    editor.setArticle(a)
                    panelController?.refresh()
                    updatePageIndicator()
                    scheduleSave()
                    return out.put("ok", true).put("chars", txt.length)
                }
                "measure_text" -> {
                    val txt = args.optString("text", "")
                    val width = args.optDouble("width", 800.0).toFloat().coerceAtLeast(1f)
                    val st = args.optJSONObject("style")
                    val scale = (st?.optDouble("sizeScale", 1.0)?.toFloat() ?: 1f).coerceIn(0.2f, 5f)
                    val bold = st?.optBoolean("bold", false) == true
                    val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = editor.baseFontPx * scale
                        typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                    }
                    val layout = android.text.StaticLayout.Builder
                        .obtain(txt, 0, txt.length.coerceAtLeast(0), paint, width.toInt().coerceAtLeast(1))
                        .setIncludePad(false)
                        .build()
                    val lines = layout.lineCount.coerceAtLeast(0)
                    val height = layout.height
                    val charsPerLine = if (lines > 0) txt.length / lines else 0
                    return out.put("ok", true)
                        .put("lines", lines)
                        .put("height", height)
                        .put("charsPerLine", charsPerLine)
                        .put("fits", true)
                }
                "newspaper_row" -> {
                    val side = args.optString("side", "left").lowercase().let { if (it == "right") "right" else "left" }
                    val widthPct = args.optDouble("widthPct", 42.0).toFloat().coerceIn(15f, 70f)
                    val gap = 3f * resources.displayMetrics.density
                    val cw = editor.contentWidthForMedia()
                    val mw = (cw * widthPct / 100f).coerceAtLeast(30f * resources.displayMetrics.density)
                    val src = args.optString("media", args.optString("path", ""))
                    val asset = args.optString("asset", "")
                    val path = run {
                        val cands = listOf(
                            File(src),
                            File(filesDir, "ai_assets" + File.separator + src),
                            File(filesDir, "ai_assets" + File.separator + asset),
                            File(filesDir, "media" + File.separator + src)
                        )
                        cands.firstOrNull { it.exists() && it.length() > 0L }?.absolutePath ?: ""
                    }
                    if (path.isEmpty()) return out.put("ok", false).put("error", "media_not_found")
                    val ext = path.substringAfterLast('.', "").lowercase()
                    val srcFile = File(path)
                    val animatedFile = try { UiImageFormat.isAnimated(srcFile) } catch (_: Throwable) { false }
                    val kind = when {
                        args.optString("kind", "").lowercase() == "video" || ext in setOf("mp4", "webm", "mov", "mkv") -> MediaKind.VIDEO
                        args.optString("kind", "").lowercase() == "gif" || ext == "gif" || ext == "apng" ||
                            animatedFile -> MediaKind.GIF
                        else -> MediaKind.IMAGE
                    }
                    var vw = 0; var vh = 0
                    if (kind == MediaKind.VIDEO) {
                        var mmr: MediaMetadataRetriever? = null
                        try {
                            mmr = MediaMetadataRetriever(); mmr.setDataSource(path)
                            vw = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                            vh = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        } finally { try { mmr?.release() } catch (_: Throwable) {} }
                    } else {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(path, opts)
                        vw = opts.outWidth; vh = opts.outHeight
                    }
                    if (vw <= 0 || vh <= 0) return out.put("ok", false).put("error", "media_invalid")
                    val mh = mw * vh.toFloat() / vw.toFloat()
                    val baseY = editor.insertionYForMedia()
                    val mx = if (side == "right") (cw - mw).coerceAtLeast(0f) else 0f
                    val pl = MediaPlacement(editor.currentPage(), mx, baseY, mw, mh)
                    val mid = BlockId("m_airow_${System.nanoTime()}")
                    val media = MediaBlock(mid, kind, path)
                    if (!editor.insertMediaAtCaret(media, pl)) return out.put("ok", false).put("error", "insert_media_failed")

                    fun scaleOf(o: org.json.JSONObject?, def: Float): Float =
                        (o?.optDouble("sizeScale", def.toDouble())?.toFloat() ?: def).coerceIn(0.3f, 3f)
                    fun colorOf(o: org.json.JSONObject?): Int? =
                        try { resolveAiColor(o?.opt("color")) } catch (_: Throwable) { null }
                    val title = args.optString("title", "")
                    val body = args.optString("text", "")
                    val tStyle = args.optJSONObject("titleStyle")
                    val bStyle = args.optJSONObject("style")
                    var tScale = scaleOf(tStyle, 1.35f)
                    var bScale = scaleOf(bStyle, 0.95f)
                    val textW = (cw - mw - gap).coerceAtLeast(40f * resources.displayMetrics.density)
                    val maxLines = args.optInt("maxLines", 0).let { if (it > 0) it else Int.MAX_VALUE }
                    val autoShrink = args.optBoolean("autoShrink", true)
                    val tBold = tStyle?.optBoolean("bold", false) == true
                    val bBold = bStyle?.optBoolean("bold", false) == true
                    fun measureHeight(txt: String, sc: Float, bold: Boolean): Int {
                        if (txt.isEmpty()) return 0
                        val p = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            textSize = editor.baseFontPx * sc
                            typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                        }
                        return android.text.StaticLayout.Builder
                            .obtain(txt, 0, txt.length, p, textW.toInt().coerceAtLeast(1))
                            .setIncludePad(false).build().height
                    }
                    fun totalLines(tSc: Float, bSc: Float): Int {
                        var n = 0
                        if (title.isNotEmpty()) {
                            val p = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                textSize = editor.baseFontPx * tSc
                                typeface = if (tBold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                            }
                            n += android.text.StaticLayout.Builder.obtain(title, 0, title.length, p, textW.toInt().coerceAtLeast(1)).setIncludePad(false).build().lineCount
                        }
                        if (body.isNotEmpty()) {
                            val p = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                textSize = editor.baseFontPx * bSc
                                typeface = if (bBold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                            }
                            n += android.text.StaticLayout.Builder.obtain(body, 0, body.length, p, textW.toInt().coerceAtLeast(1)).setIncludePad(false).build().lineCount
                        }
                        return n
                    }
                    if (autoShrink && maxLines != Int.MAX_VALUE) {
                        var guard = 0
                        while (totalLines(tScale, bScale) > maxLines && guard++ < 12 &&
                            (tScale > 0.55f || bScale > 0.55f)) {
                            tScale = (tScale * 0.92f).coerceAtLeast(0.45f)
                            bScale = (bScale * 0.92f).coerceAtLeast(0.45f)
                        }
                    }
                    // 文本块：标题 + 换行 + 正文；样式按区间写入
                    val combined = buildString {
                        if (title.isNotEmpty()) append(title)
                        if (title.isNotEmpty() && body.isNotEmpty()) append('\n')
                        if (body.isNotEmpty()) append(body)
                    }
                    if (combined.isNotEmpty()) {
                        val spans = ArrayList<com.sideroca.shinian.core.model.TextSpan>()
                        if (title.isNotEmpty()) {
                            spans.add(com.sideroca.shinian.core.model.TextSpan(
                                0, title.length,
                                com.sideroca.shinian.core.model.TextStyle(
                                    fontScale = tScale,
                                    bold = if (tBold) 0.45f else 0f,
                                    color = colorOf(tStyle)
                                )
                            ))
                        }
                        if (body.isNotEmpty()) {
                            val st = title.length + if (title.isNotEmpty()) 1 else 0
                            spans.add(com.sideroca.shinian.core.model.TextSpan(
                                st, st + body.length,
                                com.sideroca.shinian.core.model.TextStyle(
                                    fontScale = bScale,
                                    bold = if (bBold) 0.45f else 0f,
                                    color = colorOf(bStyle)
                                )
                            ))
                        }
                        val anchor = if (side == "left") {
                            com.sideroca.shinian.core.model.StreamAnchor((cw - 1f).coerceAtLeast(1f), baseY + 1f)
                        } else {
                            com.sideroca.shinian.core.model.StreamAnchor(1f, baseY + 1f)
                        }
                        s?.addTextStreamBlock(editor.currentPage(), anchor, combined, spans)
                    }
                    editor.notifyDocumentMutated()
                    updatePageIndicator()
                    val textH = maxOf(measureHeight(title, tScale, tBold), measureHeight(body, bScale, bBold))
                    return out.put("ok", true)
                        .put("side", side)
                        .put("media", path)
                        .put("textWidth", textW)
                        .put("lines", totalLines(tScale, bScale))
                        .put("nextRowY", baseY + maxOf(mh, textH.toFloat()) + gap)
                }
                "insert_text" -> {
                    val txt = args.optString("text", "")
                    if (txt.isEmpty()) return out.put("ok", true).put("inserted", 0)
                    val ok = editor.insertPlainText(txt)
                    return out.put("ok", ok).put("inserted", if (ok) txt.length else 0)
                }
                "set_text_color" -> {
                    val color = resolveAiColor(args.opt("color")) ?: return out.put("ok", false).put("error", "invalid_color")
                    val ok = s?.applyTextStyle { it.copy(color = color) } == true
                    if (ok) editor.notifyDocumentMutated()
                    return out.put("ok", ok).also { if (!ok) it.put("error", "selection_required") }
                        .put("color", String.format("#%08X", color))
                }
                "select" -> {
                    if (args.optBoolean("all", false) || !args.has("start")) {
                        return out.put("ok", editor.selectAllNow())
                    }
                    return out.put("ok", false).put("error", "use_all_true_or_gesture")
                }
                "insert_image" -> {
                    if (s?.hasSelection() == true) return out.put("ok", false)
                        .put("error", "selection_active")
                        .put("message", com.sideroca.shinian.core.media.MediaInsertionRule.BLOCKED_BY_SELECTION_MESSAGE)
                    val ok = aiInsertMediaFromPath(args.optString("path", ""), MediaKind.IMAGE, args)
                    return out.put("ok", ok).also { if (!ok) it.put("error", "image_not_found") }
                }
                "insert_video" -> {
                    if (s?.hasSelection() == true) return out.put("ok", false)
                        .put("error", "selection_active")
                        .put("message", com.sideroca.shinian.core.media.MediaInsertionRule.BLOCKED_BY_SELECTION_MESSAGE)
                    val ok = aiInsertMediaFromPath(args.optString("path", ""), MediaKind.VIDEO, args)
                    return out.put("ok", ok).also { if (!ok) it.put("error", "video_not_found") }
                }
                "insert_audio" -> {
                    if (s?.hasSelection() == true) return out.put("ok", false)
                        .put("error", "selection_active")
                        .put("message", com.sideroca.shinian.core.media.MediaInsertionRule.BLOCKED_BY_SELECTION_MESSAGE)
                    val path = args.optString("path", "")
                    val f = File(path)
                    if (!f.exists()) return out.put("ok", false).put("error", "audio_not_found")
                    var dur = 0L
                    var mmr: MediaMetadataRetriever? = null
                    try {
                        mmr = MediaMetadataRetriever(); mmr.setDataSource(path)
                        dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } catch (_: Throwable) {
                    } finally { try { mmr?.release() } catch (_: Throwable) {} }
                    val title = args.optString("title", f.nameWithoutExtension).ifBlank { "语音" }
                    val b = editor.baseFontPx
                    val ok = editor.insertInlineObjectAtCaret(
                        "audio",
                        mapOf("path" to path, "title" to title, "durationMs" to dur.toString()),
                        170f * d, -b * 1.4f, b * 0.4f, '\uE004'
                    )
                    return out.put("ok", ok)
                }
                "insert_formula" -> {
                    val latex = args.optString("latex", "")
                    if (latex.isBlank()) return out.put("ok", false).put("error", "latex_required")
                    val display = args.optBoolean("display", false)
                    val b = editor.baseFontPx
                    val cw = editor.contentWidthForMedia()
                    val width = if (display) maxOf(80f * d, cw * 0.58f) else maxOf(36f * d, latex.length * b * 0.55f)
                    val ok = editor.insertInlineObjectAtCaret(
                        "math", mapOf("latex" to latex, "display" to if (display) "1" else "0"),
                        width, -b * 1.35f, b * 0.38f, '\uE001'
                    )
                    return out.put("ok", ok)
                }
                "insert_fold" -> {
                    val text = args.optString("text", "")
                    if (text.isEmpty()) return out.put("ok", false).put("error", "text_required")
                    val title = args.optString("title", "")
                    val b = editor.baseFontPx
                    val labelLen = if (title.isNotEmpty()) title.length else 4
                    val width = maxOf(48f * d, labelLen * b * 0.9f + 34f * d)
                    val ok = editor.insertInlineObjectAtCaret(
                        "fold", mapOf("hidden" to text, "title" to title),
                        width, -b * 1.25f, b * 0.35f, '\uE000'
                    )
                    return out.put("ok", ok)
                }
                "insert_link" -> {
                    val target = args.optLong("targetId", args.optLong("id", -1L))
                    if (target <= 0L) return out.put("ok", false).put("error", "targetId_required")
                    val label = args.optString("label", "").ifBlank { "跳转笔记" }
                    val b = editor.baseFontPx
                    val width = maxOf(56f * d, label.length * b + 26f * d)
                    val ok = editor.insertInlineObjectAtCaret(
                        "link", mapOf("targetId" to target.toString(), "label" to label),
                        width, -b * 1.2f, b * 0.35f, '\uE002'
                    )
                    return out.put("ok", ok)
                }
                "set_media_rect" -> {
                    val id = aiFindMedia(args) ?: return out.put("ok", false).put("error", "media_not_found")
                    val ok = s?.updateMediaPlacement(id) { pl ->
                        pl.copy(
                            width = if (args.has("width")) args.optDouble("width").toFloat().coerceAtLeast(8f) else pl.width,
                            height = if (args.has("height")) args.optDouble("height").toFloat().coerceAtLeast(8f) else pl.height,
                            x = if (args.has("x")) args.optDouble("x").toFloat().coerceAtLeast(0f) else pl.x,
                            y = if (args.has("y")) args.optDouble("y").toFloat().coerceAtLeast(0f) else pl.y,
                            rotationDeg = if (args.has("rotation")) args.optDouble("rotation").toFloat() else pl.rotationDeg
                        )
                    } == true
                    if (ok) editor.notifyDocumentMutated()
                    return out.put("ok", ok)
                }
                "set_media_shape" -> {
                    val id = aiFindMedia(args) ?: return out.put("ok", false).put("error", "media_not_found")
                    val sh = args.optString("shape", "rect")
                    val shape = MediaShape.fromKey(sh)
                    val radius = args.optDouble("shapeRadius", args.optDouble("radius", 0.0)).toFloat()
                    val ok = s?.updateMediaPlacement(id) {
                        it.copy(
                            shape = shape,
                            cornerRadius = radius,
                            shapeAspectRatio = if (args.has("aspect")) args.optDouble("aspect").toFloat().coerceAtLeast(0f) else it.shapeAspectRatio,
                            placeholderWidth = if (args.has("placeholderWidth")) args.optDouble("placeholderWidth").toFloat().coerceAtLeast(1f) else it.placeholderWidth,
                            placeholderHeight = if (args.has("placeholderHeight")) args.optDouble("placeholderHeight").toFloat().coerceAtLeast(1f) else it.placeholderHeight
                        )
                    } == true
                    if (ok) editor.notifyDocumentMutated()
                    return out.put("ok", ok)
                }
                "set_theme" -> {
                    val id = args.optString("id", args.optString("theme", ""))
                    if (id.isNotEmpty() && Themes.byId(this, id) == null) {
                        return out.put("ok", false).put("error", "unknown_theme")
                    }
                    Themes.select(this, id)
                    recreate()
                    return out.put("ok", true).put("theme", id.ifEmpty { "default" })
                }
                else -> return out.put("ok", false).put("error", "unknown_action")
            }
        } catch (t: Throwable) {
            return out.put("ok", false).put("error", t.message ?: "action_failed")
        }
    }

    override fun onPause() {
        try { UiControlRuntime.capturePreview(this, UiControlRuntime.NOTE_PAGE, findViewById(android.R.id.content)) } catch (_: Throwable) {}
        AiApiBridge.detach(this)
        if (audioRecorder?.isRecording == true) finishRecordingAndInsert()
        try { if (bgVideoPlayer?.isPlaying == true) bgVideoPlayer?.pause() } catch (_: Throwable) {}
        try { bgAnimatedDrawable?.stop() } catch (_: Throwable) {}
        try { gifLayer?.onPause() } catch (_: Throwable) {}
        flushSave()
        // 音频条不随 Activity 暂停而停止：切后台/锁屏继续播放，由 AudioNoteService 保持前台；
        // 只有用户主动暂停/停止/播完或删除该音频时才停。
        try { AudioNotePlayer.onStateChanged = null } catch (_: Throwable) {}
        audioTickRunnable?.let { audioTickHandler.removeCallbacks(it) }
        audioTickRunnable = null
        videoLayer?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        try {
            UiControlRuntime.applyPage(this, findViewById(android.R.id.content), UiControlRuntime.NOTE_PAGE)
            applyNotePaperSurfaceFromRuntime()
        } catch (_: Throwable) {}
        try {
            AudioNotePlayer.onStateChanged = {
                try {
                    if (::editor.isInitialized) {
                        editor.postInvalidateOnAnimation()
                        updateAudioTicker()
                    }
                } catch (_: Throwable) {}
            }
            if (AudioNotePlayer.currentPathOrNull()?.let { AudioNotePlayer.isPlaying(it) } == true) {
                editor.postInvalidateOnAnimation()
                updateAudioTicker()
            }
        } catch (_: Throwable) {}
        videoLayer?.onResume()
        gifLayer?.onResume()
        try { if (::editor.isInitialized) editor.refreshStyle() } catch (_: Throwable) {}
        try { com.sideroca.shinian.fx.BurnSound.warmUp(this) } catch (_: Throwable) {}
        startAmbient()
        try {
            if (bgVideoPrepared && bgVideoView?.visibility == View.VISIBLE && bgVideoPlayer?.isPlaying == false) {
                bgVideoPlayer?.start()
            }
        } catch (_: Throwable) {}
        try { bgAnimatedDrawable?.takeIf { !it.isRunning }?.start() } catch (_: Throwable) {}
        AiApiBridge.attach(this)
    }

    override fun onDestroy() {
        try { AudioNotePlayer.onStateChanged = null } catch (_: Throwable) {}
        pendingSave?.let { saveHandler.removeCallbacks(it) }
        pendingSave = null
        flushSave()
        formulaCache?.destroy()
        formulaCache = null
        releaseBgVideoPlayer()
        bgVideoPath = null
        bgVideoView = null
        try { bgAnimatedDrawable?.stop() } catch (_: Throwable) {}
        bgAnimatedDrawable = null
        gifLayer?.release()
        gifLayer = null
        videoLayer?.release()
        videoLayer = null
        super.onDestroy()
    }
}

/** 笔记实际字数统计（不设固定容量；画区容量随字号/行高/字形宽度/样式由真实排版决定）。 */
object NoteWordCount {
    /** 返回 (当前页字数, 全篇字数)；统计非空白 Unicode 字符（emoji 按 1 字）。 */
    fun counts(article: Article, pageIndex: Int): Pair<Int, Int> {
        val pageBlocks = HashSet<BlockId>()
        for (st in article.streams) if (st.pageIndex == pageIndex) pageBlocks.addAll(st.blockIds)
        var page = 0
        var total = 0
        for (id in article.logicalOrder) {
            val tb = article.blocks[id] as? com.sideroca.shinian.core.model.TextBlock ?: continue
            val n = countText(tb.text)
            total += n
            if (id in pageBlocks) page += n
        }
        return page to total
    }

    fun countText(text: String): Int {
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            i += Character.charCount(cp)
            if (!Character.isWhitespace(cp)) count++
        }
        return count
    }
}
