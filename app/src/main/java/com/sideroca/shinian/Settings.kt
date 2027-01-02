package com.sideroca.shinian

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import com.sideroca.shinian.core.layout.RegionGrowStyle
import com.sideroca.shinian.core.ui.UiAudioBarSpec
import com.sideroca.shinian.core.model.GlyphAdjust
import com.sideroca.shinian.core.model.GlyphCategory
import com.sideroca.shinian.core.model.GlyphDefaults
import java.io.File
import kotlin.math.max

/** 外观设置：壁纸（预设 / 相册图）与遮罩浓度，按「页面 / 笔记」分开保存 */
object Settings {

    private lateinit var sp: SharedPreferences
    private var appCtx: Context? = null

    /** 新增项只往末尾加，保证旧版保存的墙纸索引不变 */
    val presetNames = listOf("无", "米白", "暖黄", "雾蓝", "暮金", "天水碧", "竹青", "汝窑", "龙泉", "冷白")

    /* 壁纸来源：
     *  · 书布 — "Book cover fabric" — Delany Dean — CC BY 2.0 — 维基共享资源
     *  · 星空夜/墨金/花瓣笺/横线笺/米纸云/青叶/薄荷糖/黑革 — 拾念原创生成（可自由分发）
     *  · 多肉 / 雪山夜 — Flickr（CC0 / 公共领域，经 Openverse 检索）
     *  · 雪山星河 — 用户 AI 生成图（豆包），已去水印与增强，仅自用
     *  · 蓝山星河 — 同上（豆包 AI 生成，去水印与增强，仅自用）
     */
    val openNames = listOf(
        "书布", "星空夜", "墨金", "花瓣笺", "横线笺", "米纸云", "青叶", "薄荷糖", "黑革", "多肉", "雪山星河", "蓝山星河"
    )

    private val assetCache = HashMap<String, Bitmap>()

    fun assetPath(i: Int): String = "wallpapers/wl" + (i + 1).toString().padStart(2, '0') + ".jpg"

    fun assetBitmap(c: Context, i: Int, maxDim: Int = 0): Bitmap? {
        val key = i.toString() + "-" + maxDim
        assetCache[key]?.let { return it }
        return try {
            c.assets.open(assetPath(i)).use { input ->
                val bmp = if (maxDim <= 0) {
                    BitmapFactory.decodeStream(input)
                } else {
                    val bytes = input.readBytes()
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    var smp = 1
                    val longSide = maxOf(o.outWidth, o.outHeight)
                    while (smp < 32 && longSide / smp > maxDim) smp *= 2
                    val o2 = BitmapFactory.Options().apply { inSampleSize = smp }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
                }
                bmp?.also { assetCache[key] = it }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun paperColor(target: String): Int = baseColor(target)

    fun drawableFor(c: Context, w: String, custom: File?, target: String, maxDim: Int = 4096): Drawable {
        val oi = openIndex(w)
        return when {
            w == "custom" && custom != null && custom.exists() ->
                decode(custom.absolutePath, maxDim)?.let { WallDrawable(it) } ?: presetDrawable(0, target)
            oi >= 0 ->
                assetBitmap(c, oi)?.let { WallDrawable(it) } ?: presetDrawable(0, target)
            else -> presetDrawable(w.toIntOrNull() ?: 0, target)
        }
    }

    fun openIndex(w: String): Int {
        if (!w.startsWith("open:")) return -1
        val i = w.substringAfter("open:").toIntOrNull() ?: -1
        return if (i in 0 until openNames.size) i else -1
    }

    /** 相册选图入库前用：带 EXIF 方向纠正的读取 */
    fun decodeUpright(path: String, maxDim: Int = 1600): Bitmap? {
        val b = decode(path, maxDim) ?: return null
        val ori = try {
            androidx.exifinterface.media.ExifInterface(path)
                .getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)
        } catch (e: Exception) {
            1
        }
        val m = android.graphics.Matrix()
        when (ori) {
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        }
        if (m.isIdentity) return b
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    fun init(c: Context) {
        if (appCtx == null) appCtx = c.applicationContext
        if (!::sp.isInitialized) {
            sp = c.applicationContext.getSharedPreferences("shinian", Context.MODE_PRIVATE)
        }
        // 一次性迁移：删除「蓝湖」壁纸 —— 用过蓝湖的目标改为 'none'（无壁纸 / 默认纸色）；
        // 「书布」顺位到第 0 格（open:1 → open:0）
        if (!sp.getBoolean("wall_retire_lanhu", false)) {
            val ed = sp.edit()
            val all = sp.all.toMap()
            for ((k, v) in all) {
                when (v) {
                    "open:0" -> ed.putString(k, "none")
                    "open:1" -> ed.putString(k, "open:0")
                }
            }
            ed.putBoolean("wall_retire_lanhu", true).apply()
        }

        // ★ 删掉「雪山夜」（原本 = open:10 → wl11.jpg）之后，索引 11/12 **各前移一位**。
        //   不做这一步的话，用户现在正用着的「雪山星河 / 蓝山星河」会**悄悄换成别的图** ✗
        //   （照抄上面 retire_lanhu 的写法；`all` 是快照，所以不会连锁替换）
        if (!sp.getBoolean("wall_retire_snow", false)) {
            val ed = sp.edit()
            val all = sp.all.toMap()
            for ((k, v) in all) {
                when (v) {
                    "open:10" -> ed.putString(k, "none")      // 雪山夜：已删
                    "open:11" -> ed.putString(k, "open:10")   // 雪山星河 → 前移
                    "open:12" -> ed.putString(k, "open:11")   // 蓝山星河 → 前移
                }
            }
            ed.putBoolean("wall_retire_snow", true).apply()
        }

        // 光标默认值从「火把」改为「系统细线」：位置由系统 Editor 负责，最稳。
        // 只迁移旧默认值；用户之后仍可在「自定义外观 → 光标」里切回火把/导入图。
        if (!sp.getBoolean("cursor_default_migrated", false)) {
            if (sp.getString("cursor_style", null) == "torch") {
                sp.edit().putString("cursor_style", "default").apply()
            }
            sp.edit().putBoolean("cursor_default_migrated", true).apply()
        }
        // 新版默认：软件一安装默认看到「火把」；“默认/系统”只有用户主动点才切换
        if (!sp.getBoolean("cursor_torch_default_v2", false)) {
            val cur = sp.getString("cursor_style", null)
            if (cur == null || cur == "default") {
                sp.edit().putString("cursor_style", "torch").apply()
            }
            sp.edit().putBoolean("cursor_torch_default_v2", true).apply()
        }
        // 安装 app→UI 引擎宿主适配（Settings.init 在 App.onCreate 与测试 setup 都会调用，保证幂等）。
        try { com.sideroca.shinian.appui.UiAppHostAdapter.install() } catch (_: Throwable) {}
    }

    fun wall(target: String): String = sp.getString("wall_" + target, "none") ?: "none"

    /** 首页每个页面独立的皮肤 target（page:<id>；无页面时退回旧的 page） */
    fun pageTarget(pageId: Long): String = if (pageId > 0) "page:$pageId" else "page"

    /**
     * 首次访问某个页面时，把旧版全局 "page" 皮肤复制一份到该页面自己的 key。
     * 之后在该页面外观页改壁纸/遮罩/浓度/取景，只写 page:<id>，不会影响其它页面。
     */
    fun ensurePageProfile(c: Context, pageId: Long) {
        if (pageId <= 0) return
        val t = pageTarget(pageId)
        val newProfile = !sp.contains("wall_$t")
        val ed = sp.edit()
        if (newProfile) {
            ed.putString("wall_$t", wall("page"))
                .putInt("scrim_$t", scrim("page"))
                .putInt("cardop_$t", cardOpacity("page"))
                .putFloat("wall_pan_pos_$t", wallPanPos("page"))
        }
        // 旧版视频取景是全局一套（dyn_page_*）：每个页面第一次拿到自己的 key 时复制一份
        //（包括 v1.13.2 已经建过皮肤但当时还没有每页取景的页面），之后互不影响
        val dk = dynCropKey(t)
        if (!sp.contains("${dk}_crop_x")) {
            ed.putFloat("${dk}_crop_x", dynPageCropX("page"))
            ed.putFloat("${dk}_crop_y", dynPageCropY("page"))
            ed.putFloat("${dk}_crop_z", dynPageCropZ("page"))
        }
        ed.apply()
        try {
            val legacy = customFile(c, "page")
            val dest = customFile(c, t)
            if (newProfile && legacy.exists() && !dest.exists()) {
                legacy.copyTo(dest, overwrite = true)
            }
            // 旧版全局动态壁纸文件（dyn_page.mp4/.gif）迁移到该页面自己的文件：
            // 只有页面 wall 是动态的且自己的文件还没有时才复制（也修复 v1.13.2 漏拷的页面）
            val w = wall(t)
            if (DynamicWall.kind(w).isNotEmpty()) {
                val src = DynamicWall.pageFile(c.filesDir, w, "page")
                val dst = DynamicWall.pageFile(c.filesDir, w, t)
                if (src.exists() && !dst.exists()) src.copyTo(dst, overwrite = true)
            }
        } catch (t2: Throwable) {
            Logs.e("Settings", t2, "迁移旧页面壁纸失败")
        }
    }

    /** 主题包导入：把一张壁纸文件应用到首页所有页面 profile（没有 profile 时写 legacy page）。 */
    fun applyHomeWallpaperFileToAllPages(c: Context, src: File): Boolean {
        return try {
            if (!src.exists() || src.length() <= 0L) return false
            val targets = LinkedHashSet<String>()
            targets.add("page")
            for (k in sp.all.keys) {
                if (k.startsWith("wall_page:")) targets.add(k.removePrefix("wall_"))
            }
            for (t in targets) {
                src.copyTo(customFile(c, t), overwrite = true)
                setWall(t, "custom")
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun setWall(target: String, v: String) {
        val e = sp.edit().putString("wall_" + target, v)
        if (target == "page") e.putFloat("wall_pan_pos", 0.5f)
        else e.putFloat("wall_pan_pos_$target", 0.5f)
        e.apply()
    }

    /** 首页壁纸边缘长按平移：0=关闭，1..100 越大越快（默认 20，很慢） */
    // ===== 设置页（外观页）自己的背景 =====
    // theme = 主题纸色；follow = 跟随当前首页壁纸；custom = 设置页独立自定义壁纸
    fun settingsWallMode(): String {
        val m = sp.getString("settings_wall_mode", "theme") ?: "theme"
        return if (m == "follow" || m == "custom") m else "theme"
    }
    fun setSettingsWallMode(mode: String) {
        val m = if (mode == "follow" || mode == "custom") mode else "theme"
        sp.edit().putString("settings_wall_mode", m).apply()
    }
    fun settingsWallFile(c: Context): File = File(c.filesDir, "settings_wall.jpg")
    fun hasSettingsWall(c: Context): Boolean =
        settingsWallFile(c).let { it.exists() && it.length() > 0L }
    /** 底部操作面板壁纸（独立于首页/设置页壁纸；手动缩放截取后存 jpg）。 */
    fun panelWallpaperFile(c: Context): File = File(c.filesDir, "panel_wallpaper.jpg")
    fun hasPanelWallpaper(c: Context): Boolean =
        panelWallpaperFile(c).let { it.exists() && it.length() > 0L }

    fun wallPanSpeed(): Int = sp.getInt("wall_pan_speed", 20).coerceIn(0, 100)

    fun setWallPanSpeed(v: Int) {
        sp.edit().putInt("wall_pan_speed", v.coerceIn(0, 100)).apply()
    }

    /** 屏幕左/右边缘触发区宽度（dp，默认 40） */
    fun wallPanEdgeDp(): Int = sp.getInt("wall_pan_edge_dp", 40).coerceIn(12, 120)

    fun setWallPanEdgeDp(v: Int) {
        sp.edit().putInt("wall_pan_edge_dp", v.coerceIn(12, 120)).apply()
    }

    /** 边缘长按多久触发平移（毫秒，默认 1800） */
    fun wallPanHoldMs(): Int = sp.getInt("wall_pan_hold_ms", 1800).coerceIn(500, 4000)

    fun setWallPanHoldMs(v: Int) {
        sp.edit().putInt("wall_pan_hold_ms", v.coerceIn(500, 4000)).apply()
    }

    /** 单击屏幕后壁纸滑条/声音按钮停留多久（毫秒，默认 1000）。不设小范围限制：支持 0.1 秒甚至 100 秒以上。 */
    fun wallPanSliderMs(): Int = sp.getInt("wall_pan_slider_ms", 1000).coerceAtLeast(0)

    /**
     * #37 首页媒体位置滑条显示期间首页 UI/笔记卡片的处理：
     * "hide"=全部隐身（默认）；"dim"=临时提高透明度（半透明）。滑条与喇叭按钮始终可见。
     */
    fun wallPanSliderUiMode(): String =
        if (sp.getString("wall_pan_slider_ui_mode", "hide") == "dim") "dim" else "hide"

    fun setWallPanSliderUiMode(v: String) {
        sp.edit().putString("wall_pan_slider_ui_mode", if (v == "dim") "dim" else "hide").apply()
    }

    fun setWallPanSliderMs(v: Int) {
        sp.edit().putInt("wall_pan_slider_ms", v.coerceAtLeast(0)).apply()
    }

    /** 壁纸取景横向位置：0=最左，0.5=居中，1=最右（按页面 target 独立） */
    fun wallPanPos(target: String = "page"): Float {
        val key = if (target == "page") "wall_pan_pos" else "wall_pan_pos_$target"
        return sp.getFloat(key, sp.getFloat("wall_pan_pos", 0.5f)).coerceIn(0f, 1f)
    }

    /** 当前页的壁纸横向位置是否被用户专门调过（没调过的页面切换时继承当前页的位置，避免同图换页突然跳位置） */
    fun wallPanExplicit(target: String = "page"): Boolean {
        if (target == "page") return true
        if (sp.getBoolean("wall_pan_explicit_$target", false)) return true
        val key = "wall_pan_pos_$target"
        if (!sp.contains(key)) return false
        // 兼容旧数据：旧版每页复制 pan 后只会改写被拖过的那一页
        val v = sp.getFloat(key, 0.5f)
        val g = sp.getFloat("wall_pan_pos", 0.5f)
        return kotlin.math.abs(v - g) > 0.002f
    }

    fun setWallPanPos(v: Float, target: String = "page", explicit: Boolean = true) {
        val key = if (target == "page") "wall_pan_pos" else "wall_pan_pos_$target"
        val ed = sp.edit().putFloat(key, v.coerceIn(0f, 1f))
        if (explicit && target != "page") ed.putBoolean("wall_pan_explicit_$target", true)
        ed.apply()
    }

    fun scrim(target: String): Int = sp.getInt("scrim_" + target, 0)

    /** 单篇笔记的遮罩浓度：不再和所有笔记共用 scrim_note；没改过就沿用旧全局默认。 */
    fun noteScrim(noteId: Long): Int = sp.getInt("scrim_note_$noteId", scrim("note"))

    fun setNoteScrim(noteId: Long, v: Int) {
        sp.edit().putInt("scrim_note_$noteId", v.coerceIn(0, 100)).apply()
    }

    /** 单篇笔记内部的文字透明度（0..100，默认 100）；与壁纸「遮罩」互不替代 */
    /** 单篇笔记标题字色：0 = 跟随主题/笔记默认；否则 ARGB 颜色（可与正文字色不同） */
    fun noteTitleColor(noteId: Long): Int = sp.getInt("note_title_color_$noteId", 0)

    fun setNoteTitleColor(noteId: Long, v: Int) {
        if (v == 0) sp.edit().remove("note_title_color_$noteId").apply()
        else sp.edit().putInt("note_title_color_$noteId", v).apply()
    }

    fun noteTextAlpha(noteId: Long): Int =
        sp.getInt("note_text_alpha_$noteId", 100).coerceIn(0, 100)

    fun setNoteTextAlpha(noteId: Long, v: Int) {
        sp.edit().putInt("note_text_alpha_$noteId", v.coerceIn(0, 100)).apply()
    }

    /** 单篇笔记卡片缩略图的取景位置（0..100，50=居中；横图调左右，竖图调上下） */
    fun noteCardCropX(noteId: Long): Int =
        sp.getInt("note_card_crop_x_$noteId", 50).coerceIn(0, 100)

    fun setNoteCardCropX(noteId: Long, v: Int) {
        sp.edit().putInt("note_card_crop_x_$noteId", v.coerceIn(0, 100)).apply()
    }

    fun noteCardCropY(noteId: Long): Int =
        sp.getInt("note_card_crop_y_$noteId", 50).coerceIn(0, 100)

    fun setNoteCardCropY(noteId: Long, v: Int) {
        sp.edit().putInt("note_card_crop_y_$noteId", v.coerceIn(0, 100)).apply()
    }

    /**
     * 单篇笔记「卡片缩略图遮罩」：独立于笔记内部的 scrim_note_<id>。
     * 没单独改过时跟随内部遮罩；拖过「缩略图遮罩」后存自己的值，不再跟内部联动。
     */
    fun noteCardScrim(noteId: Long): Int =
        sp.getInt("note_card_scrim_$noteId", noteScrim(noteId)).coerceIn(0, 100)

    fun setNoteCardScrim(noteId: Long, v: Int) {
        sp.edit().putInt("note_card_scrim_$noteId", v.coerceIn(0, 100)).apply()
    }

    /** 单篇笔记独立封面视频：空串 = 跟随笔记内部动态视频；"dyn:video"/"dyn:gif" = 独立封面文件 */
    fun noteCoverWall(noteId: Long): String =
        sp.getString("note_cover_wall_$noteId", "") ?: ""

    fun setNoteCoverWall(noteId: Long, v: String) {
        if (v.isBlank()) sp.edit().remove("note_cover_wall_$noteId").apply()
        else sp.edit().putString("note_cover_wall_$noteId", v).apply()
    }

    // ===== 视频取景（zoom / focusX / focusY；播放矩阵与卡片封面共用） =====
    private fun cropX(k: String) = sp.getFloat("${k}_crop_x", 0.5f).coerceIn(0f, 1f)
    private fun cropY(k: String) = sp.getFloat("${k}_crop_y", 0.5f).coerceIn(0f, 1f)
    private fun cropZ(k: String) = sp.getFloat("${k}_crop_z", 1f).coerceIn(1f, 3.5f)
    private fun putCrop(k: String, x: Float, y: Float, z: Float) {
        sp.edit()
            .putFloat("${k}_crop_x", x.coerceIn(0f, 1f))
            .putFloat("${k}_crop_y", y.coerceIn(0f, 1f))
            .putFloat("${k}_crop_z", z.coerceIn(1f, 3.5f))
            .apply()
    }
    /** 每页视频取景的 key：旧 page 沿用 dyn_page，page:<id> 用 dyn_page_<id> */
    private fun dynCropKey(target: String): String =
        if (target == "page") "dyn_page"
        else "dyn_" + target.replace(':', '_').replace('/', '_')
    fun dynPageCropX(target: String = "page"): Float = cropX(dynCropKey(target))
    fun dynPageCropY(target: String = "page"): Float = cropY(dynCropKey(target))
    fun dynPageCropZ(target: String = "page"): Float = cropZ(dynCropKey(target))
    fun setDynPageCrop(x: Float, y: Float, z: Float, target: String = "page") =
        putCrop(dynCropKey(target), x, y, z)

    /** 首页每页视频壁纸声音开关：导入视频时默认设为 true（让用户手动关一次），手动关闭后记住。 */
    private fun videoWallSoundKey(target: String): String =
        if (target == "page") "dyn_page_sound" else "dyn_" + target.replace(':', '_').replace('/', '_') + "_sound"
    fun videoWallSoundEnabled(target: String = "page"): Boolean = sp.getBoolean(videoWallSoundKey(target), false)
    fun setVideoWallSoundEnabled(target: String, v: Boolean) {
        sp.edit().putBoolean(videoWallSoundKey(target), v).apply()
    }
    fun noteDynCropX(id: Long): Float = cropX("note_dyn_$id")
    fun noteDynCropY(id: Long): Float = cropY("note_dyn_$id")
    fun noteDynCropZ(id: Long): Float = cropZ("note_dyn_$id")
    fun setNoteDynCrop(id: Long, x: Float, y: Float, z: Float) = putCrop("note_dyn_$id", x, y, z)

    /** 首页卡片封面（跟随笔记内部视频时）的独立取景；未单独设置时沿用笔记背景视频取景。 */
    private fun hasCrop(k: String): Boolean = sp.contains("${k}_crop_x")
    fun noteCardVideoCropX(id: Long): Float {
        val k = "note_cardvideo_$id"
        return if (hasCrop(k)) cropX(k) else noteDynCropX(id)
    }
    fun noteCardVideoCropY(id: Long): Float {
        val k = "note_cardvideo_$id"
        return if (hasCrop(k)) cropY(k) else noteDynCropY(id)
    }
    fun noteCardVideoCropZ(id: Long): Float {
        val k = "note_cardvideo_$id"
        return if (hasCrop(k)) cropZ(k) else noteDynCropZ(id)
    }
    fun setNoteCardVideoCrop(id: Long, x: Float, y: Float, z: Float) = putCrop("note_cardvideo_$id", x, y, z)
    fun hasNoteCardVideoCrop(id: Long): Boolean = hasCrop("note_cardvideo_$id")

    /** 笔记背景动态图（GIF/动态 WebP）取景 */
    fun noteGifCropX(id: Long): Float = cropX("note_gif_$id")
    fun noteGifCropY(id: Long): Float = cropY("note_gif_$id")
    fun noteGifCropZ(id: Long): Float = cropZ("note_gif_$id")
    fun setNoteGifCrop(id: Long, x: Float, y: Float, z: Float) = putCrop("note_gif_$id", x, y, z)
    /** 首页卡片封面（跟随笔记内部动态图时）的独立取景；未单独设置时沿用背景动态图取景。 */
    fun noteCardGifCropX(id: Long): Float {
        val k = "note_cardgif_$id"
        return if (hasCrop(k)) cropX(k) else noteGifCropX(id)
    }
    fun noteCardGifCropY(id: Long): Float {
        val k = "note_cardgif_$id"
        return if (hasCrop(k)) cropY(k) else noteGifCropY(id)
    }
    fun noteCardGifCropZ(id: Long): Float {
        val k = "note_cardgif_$id"
        return if (hasCrop(k)) cropZ(k) else noteGifCropZ(id)
    }
    fun setNoteCardGifCrop(id: Long, x: Float, y: Float, z: Float) = putCrop("note_cardgif_$id", x, y, z)
    fun hasNoteCardGifCrop(id: Long): Boolean = hasCrop("note_cardgif_$id")

    /** 首页声音按钮拖拽连线的自定义参数/图片（空 JSON = 默认银白细线） */
    fun homeAudioLinkParamsJson(): String = sp.getString("home_audio_link_params", "") ?: ""
    fun setHomeAudioLinkParamsJson(v: String) {
        sp.edit().putString("home_audio_link_params", v).apply()
    }
    fun homeAudioLinkImageFile(c: Context): File = File(c.filesDir, "home_audio_link.img")
    fun hasHomeAudioLinkImage(c: Context): Boolean {
        val f = homeAudioLinkImageFile(c)
        return f.exists() && f.length() > 0
    }
    fun importHomeAudioLinkImage(c: Context, uri: android.net.Uri): Boolean {
        return try {
            val dest = homeAudioLinkImageFile(c)
            val tmp = File(c.filesDir, "home_audio_link.tmp")
            val inp = c.contentResolver.openInputStream(uri) ?: return false
            inp.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (tmp.length() <= 0L) { tmp.delete(); return false }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        } catch (_: Throwable) {
            false
        }
    }
    fun clearHomeAudioLinkImage(c: Context) {
        try { homeAudioLinkImageFile(c).delete() } catch (_: Throwable) {}
    }
    fun noteCoverCropX(id: Long): Float = cropX("note_cover_$id")
    fun noteCoverCropY(id: Long): Float = cropY("note_cover_$id")
    fun noteCoverCropZ(id: Long): Float = cropZ("note_cover_$id")
    fun setNoteCoverCrop(id: Long, x: Float, y: Float, z: Float) = putCrop("note_cover_$id", x, y, z)

    /** 外观页「自定义模式」开关：开启后各页面显示「自定」悬浮球（默认关闭；点击球进入狙击镜） */
    fun uiEditEntryBall(): Boolean = sp.getBoolean("ui_edit_entry_ball", false)

    fun setUiEditEntryBall(on: Boolean) {
        sp.edit().putBoolean("ui_edit_entry_ball", on).apply()
    }

    // ===== 可读性「局部纸底」正式版参数（与可读性实验室共用） =====
    fun paperVeilHeight(): Int = sp.getInt("paper_veil_height", 35).coerceIn(0, 100)

    fun setPaperVeilHeight(v: Int) {
        sp.edit().putInt("paper_veil_height", v.coerceIn(0, 100)).apply()
    }

    /** 0 = 跟随笔记纸色；其它为 ARGB/RGB 颜色 */
    fun paperVeilColor(): Int = sp.getInt("paper_veil_color", 0)

    fun setPaperVeilColor(v: Int) {
        if (v == 0) sp.edit().remove("paper_veil_color").apply()
        else sp.edit().putInt("paper_veil_color", v).apply()
    }

    fun paperVeilStrength(): Int = sp.getInt("paper_veil_strength", 70).coerceIn(0, 100)

    fun setPaperVeilStrength(v: Int) {
        sp.edit().putInt("paper_veil_strength", v.coerceIn(0, 100)).apply()
    }

    /** 触发阈值（WCAG 对比度 × 10，默认 45 = 4.5:1） */
    fun paperVeilThresholdX10(): Int = sp.getInt("paper_veil_threshold_x10", 45).coerceIn(20, 80)

    fun setPaperVeilThresholdX10(v: Int) {
        sp.edit().putInt("paper_veil_threshold_x10", v.coerceIn(20, 80)).apply()
    }

    /** 自动纸底按每段实际字色（TextColorSpan/引用灰/默认字色）判断对比度，而不是只用整篇默认字色 */
    fun paperRespectCustomColor(): Boolean = sp.getBoolean("paper_respect_custom_color", true)

    fun setPaperRespectCustomColor(v: Boolean) {
        sp.edit().putBoolean("paper_respect_custom_color", v).apply()
    }

    /** 单篇笔记自动可读性纸底开关（默认关；旧笔记行为不变） */
    fun notePaperBackdrop(noteId: Long): Boolean =
        sp.getBoolean("note_paper_backdrop_$noteId", false)

    fun setNotePaperBackdrop(noteId: Long, on: Boolean) {
        sp.edit().putBoolean("note_paper_backdrop_$noteId", on).apply()
    }

    /** 单篇笔记自动纸底强度（0..100；没改过跟随全局 paperVeilStrength） */
    fun notePaperAutoStrength(noteId: Long): Int =
        sp.getInt("note_paper_auto_strength_$noteId", paperVeilStrength()).coerceIn(0, 100)

    fun setNotePaperAutoStrength(noteId: Long, v: Int) {
        sp.edit().putInt("note_paper_auto_strength_$noteId", v.coerceIn(0, 100)).apply()
    }

    // ===== 多布局方案（独立于 64 配色；未来绘画 AI 主题可各自绑定一个布局方案） =====
    fun uiLayoutProfile(): String {
        val p = sp.getString("ui_layout_profile", "默认") ?: "默认"
        return p.ifBlank { "默认" }
    }

    fun setUiLayoutProfile(name: String) {
        sp.edit().putString("ui_layout_profile", name.ifBlank { "默认" }).apply()
    }

    fun uiLayoutProfiles(): List<String> {
        val raw = sp.getString("ui_layout_profiles", "") ?: ""
        val list = ArrayList<String>()
        if (raw.isNotBlank()) {
            try {
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val n = arr.optString(i, "").trim()
                    if (n.isNotEmpty() && n !in list) list.add(n)
                }
            } catch (_: Throwable) {
            }
        }
        if ("默认" !in list) list.add(0, "默认")
        return list
    }

    private fun saveUiLayoutProfiles(list: List<String>) {
        val arr = org.json.JSONArray()
        list.distinct().forEach { arr.put(it) }
        sp.edit().putString("ui_layout_profiles", arr.toString()).apply()
    }

    fun addUiLayoutProfile(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || n.length > 24) return false
        val list = uiLayoutProfiles().toMutableList()
        if (n in list) return false
        list.add(n)
        saveUiLayoutProfiles(list)
        return true
    }

    fun deleteUiLayoutProfile(name: String): Boolean {
        if (name == "默认") return false
        val list = uiLayoutProfiles().toMutableList()
        if (!list.remove(name)) return false
        saveUiLayoutProfiles(list)
        if (uiLayoutProfile() == name) setUiLayoutProfile("默认")
        return true
    }

    fun cardOpacity(target: String): Int = sp.getInt("cardop_" + target, 100)

    fun setCardOpacity(target: String, v: Int) {
        sp.edit().putInt("cardop_" + target, v).apply()
    }

    fun setScrim(target: String, v: Int) {
        sp.edit().putInt("scrim_" + target, v).apply()
    }

    fun customFile(c: Context, target: String): File = File(c.filesDir, "wall_" + target.replace(':', '_') + ".jpg")

    fun prefHas(key: String): Boolean = sp.contains(key)

    // ===== 首页笔记卡片外观（每张卡片可独立设置形状/圆角）=====
    fun noteCardShape(noteId: Long): String =
        sp.getString("note_card_shape_$noteId", "roundrect")?.takeIf { it.isNotBlank() } ?: "roundrect"
    fun setNoteCardShape(noteId: Long, shape: String) {
        sp.edit().putString("note_card_shape_$noteId", shape).apply()
    }
    fun noteCardRadiusDp(noteId: Long): Float =
        sp.getFloat("note_card_radius_$noteId", 12f).coerceIn(0f, 80f)
    fun setNoteCardRadiusDp(noteId: Long, radiusDp: Float) {
        sp.edit().putFloat("note_card_radius_$noteId", radiusDp.coerceIn(0f, 80f)).apply()
    }

    // ===== 文件夹按钮外观（形状 / 大小 / 颜色）=====
    fun folderShape(): String = sp.getString("folder_shape", "") ?: ""

    fun setFolderShape(v: String) {
        sp.edit().putString("folder_shape", v).apply()
    }

    fun folderSizeDp(): Int = sp.getInt("folder_size", 52)

    fun setFolderSizeDp(v: Int) {
        sp.edit().putInt("folder_size", v).apply()
    }

    fun folderColor(): Int = sp.getInt("folder_color", 0)

    fun setFolderColor(v: Int) {
        sp.edit().putInt("folder_color", v).apply()
    }

    /** 文件夹自定义图标图片（保存在 App 私有目录；folderShape() == "image" 时使用） */
    fun folderIconFile(c: Context): File = File(c.filesDir, "folder_icon.png")

    // ===== 正文字体：sans（默认，知乎式系统黑体）/ serif / mono / 内置字体 =====
    fun editorFont(): String = sp.getString("editor_font", "sans") ?: "sans"

    fun setEditorFont(v: String) {
        sp.edit().putString("editor_font", v).apply()
    }

    // ===== 笔记正文默认字号（sp），设置页可改 =====
    fun noteFontSize(): Float = sp.getFloat("note_font_size", 15f).coerceIn(12f, 24f)

    fun setNoteFontSize(v: Float) {
        sp.edit().putFloat("note_font_size", v.coerceIn(12f, 24f)).apply()
    }

    /**
     * 某篇笔记在「第一次手动改字号」时冻结下来的基准字号（sp）。
     * 0 = 还没手动改过字号 → 跟随全局默认 noteFontSize()；
     * >0 = 这篇笔记内部改过字号 → 以后改全局默认字号不影响它。
     */
    fun noteFontBase(noteId: Long): Float = sp.getFloat("note_font_base_$noteId", 0f)

    fun setNoteFontBase(noteId: Long, v: Float) {
        sp.edit().putFloat("note_font_base_$noteId", v.coerceIn(8f, 48f)).apply()
    }

    // ===== 新输入文字的默认状态机（持久化；null = 未设，不覆盖继承样式）=====
    fun defaultTextFontScale(): Float? =
        if (sp.contains("default_text_font_scale")) sp.getFloat("default_text_font_scale", 1f).coerceIn(0.5f, 3f) else null

    fun setDefaultTextFontScale(v: Float?) {
        if (v == null) sp.edit().remove("default_text_font_scale").apply()
        else sp.edit().putFloat("default_text_font_scale", v.coerceIn(0.5f, 3f)).apply()
    }

    fun defaultTextAlpha(): Int? =
        if (sp.contains("default_text_alpha")) sp.getInt("default_text_alpha", 255).coerceIn(0, 255) else null

    fun setDefaultTextAlpha(v: Int?) {
        if (v == null) sp.edit().remove("default_text_alpha").apply()
        else sp.edit().putInt("default_text_alpha", v.coerceIn(0, 255)).apply()
    }

    // ===== 新输入文字默认样式状态机（B/I/引用/段距/删除线/阴影/下划线等；null=不覆盖）=====
    fun defaultTextBold(): Float? =
        if (sp.contains("default_text_bold")) sp.getFloat("default_text_bold", 0f).coerceIn(0f, 1.8f) else null
    fun setDefaultTextBold(v: Float?) {
        if (v == null) sp.edit().remove("default_text_bold").apply()
        else sp.edit().putFloat("default_text_bold", v.coerceIn(0f, 1.8f)).apply()
    }

    fun defaultTextItalic(): Float? =
        if (sp.contains("default_text_italic")) sp.getFloat("default_text_italic", 0f).coerceIn(0f, 0.8f) else null
    fun setDefaultTextItalic(v: Float?) {
        if (v == null) sp.edit().remove("default_text_italic").apply()
        else sp.edit().putFloat("default_text_italic", v.coerceIn(0f, 0.8f)).apply()
    }

    fun defaultTextUnderline(): Boolean? =
        if (sp.contains("default_text_underline")) sp.getBoolean("default_text_underline", false) else null
    fun setDefaultTextUnderline(v: Boolean?) {
        if (v == null) sp.edit().remove("default_text_underline").apply()
        else sp.edit().putBoolean("default_text_underline", v).apply()
    }

    /** null=不覆盖；0=跟随文字颜色；其它=颜色值。 */
    fun defaultTextUnderlineColor(): Int? =
        if (sp.contains("default_text_underline_color")) sp.getInt("default_text_underline_color", 0) else null
    fun setDefaultTextUnderlineColor(v: Int?) {
        if (v == null) sp.edit().remove("default_text_underline_color").apply()
        else sp.edit().putInt("default_text_underline_color", v).apply()
    }

    fun defaultTextUnderlineOffsetEm(): Float? =
        if (sp.contains("default_text_underline_offset_em")) sp.getFloat("default_text_underline_offset_em", 0.14f).coerceIn(0f, 0.8f) else null
    fun setDefaultTextUnderlineOffsetEm(v: Float?) {
        if (v == null) sp.edit().remove("default_text_underline_offset_em").apply()
        else sp.edit().putFloat("default_text_underline_offset_em", v.coerceIn(0f, 0.8f)).apply()
    }

    fun defaultTextUnderlineWidthEm(): Float? =
        if (sp.contains("default_text_underline_width_em")) sp.getFloat("default_text_underline_width_em", 0.05f).coerceIn(0.01f, 0.3f) else null
    fun setDefaultTextUnderlineWidthEm(v: Float?) {
        if (v == null) sp.edit().remove("default_text_underline_width_em").apply()
        else sp.edit().putFloat("default_text_underline_width_em", v.coerceIn(0.01f, 0.3f)).apply()
    }

    fun defaultTextStrike(): Boolean? =
        if (sp.contains("default_text_strike")) sp.getBoolean("default_text_strike", false) else null
    fun setDefaultTextStrike(v: Boolean?) {
        if (v == null) sp.edit().remove("default_text_strike").apply()
        else sp.edit().putBoolean("default_text_strike", v).apply()
    }

    fun defaultTextShadow(): Boolean? =
        if (sp.contains("default_text_shadow")) sp.getBoolean("default_text_shadow", false) else null
    fun setDefaultTextShadow(v: Boolean?) {
        if (v == null) sp.edit().remove("default_text_shadow").apply()
        else sp.edit().putBoolean("default_text_shadow", v).apply()
    }

    fun defaultTextQuoteIndent(): Float? =
        if (sp.contains("default_text_quote_indent")) sp.getFloat("default_text_quote_indent", 16f).coerceIn(0f, 200f) else null
    fun setDefaultTextQuoteIndent(v: Float?) {
        if (v == null) sp.edit().remove("default_text_quote_indent").apply()
        else sp.edit().putFloat("default_text_quote_indent", v.coerceIn(0f, 200f)).apply()
    }

    fun defaultTextParaGapPx(): Float? =
        if (sp.contains("default_text_para_gap_px")) sp.getFloat("default_text_para_gap_px", 0f).coerceIn(-60f, 120f) else null
    fun setDefaultTextParaGapPx(v: Float?) {
        if (v == null) sp.edit().remove("default_text_para_gap_px").apply()
        else sp.edit().putFloat("default_text_para_gap_px", v.coerceIn(-60f, 120f)).apply()
    }

    /** 退出前字色配置保留到下次进入（默认开；关=下次进入不套用持久化默认字色）。 */
    fun keepTextColorOnReopen(): Boolean = sp.getBoolean("keep_text_color_on_reopen", true)
    fun setKeepTextColorOnReopen(on: Boolean) { sp.edit().putBoolean("keep_text_color_on_reopen", on).apply() }

    fun defaultTextColor(): Int? =
        if (!keepTextColorOnReopen()) null
        else if (sp.contains("default_text_color")) sp.getInt("default_text_color", 0) else null
    fun setDefaultTextColor(v: Int?) {
        if (v == null) sp.edit().remove("default_text_color").apply()
        else sp.edit().putInt("default_text_color", v).apply()
    }

    fun textDefaults(): com.sideroca.shinian.core.model.TextDefaults {
        val uc = defaultTextUnderlineColor()?.let { if (it == 0) -1 else it }
        return com.sideroca.shinian.core.model.TextDefaults(
            fontScale = defaultTextFontScale(),
            alpha = defaultTextAlpha(),
            bold = defaultTextBold(),
            italicSkew = defaultTextItalic(),
            underline = defaultTextUnderline(),
            underlineColor = uc,
            underlineOffsetEm = defaultTextUnderlineOffsetEm(),
            underlineWidthEm = defaultTextUnderlineWidthEm(),
            strike = defaultTextStrike(),
            shadow = defaultTextShadow(),
            quoteIndent = defaultTextQuoteIndent(),
            paragraphGapPx = defaultTextParaGapPx(),
            color = defaultTextColor()
        )
    }

    // ===== 自动备份的节流标记 =====
    fun autoBackupDay(): String = sp.getString("auto_backup_day", "") ?: ""

    fun setAutoBackupDay(day: String) {
        sp.edit().putString("auto_backup_day", day).apply()
    }

    fun lastRunVersion(): String = sp.getString("last_run_version", "") ?: ""

    fun setLastRunVersion(v: String) {
        sp.edit().putString("last_run_version", v).apply()
    }

    // ===== 段落间距 =====
    // 50 = 原来的观感；10~100 可调。只影响「回车/空行」处，不改变同一段内的行距。
    fun paraGap(): Int = sp.getInt("para_gap", 50).coerceIn(10, 100)

    fun setParaGap(v: Int) {
        sp.edit().putInt("para_gap", v.coerceIn(10, 100)).apply()
    }

    // ===== 自定义字色（最近使用）=====
    fun customTextColors(): List<Int> {
        val raw = sp.getString("custom_text_colors", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(',').mapNotNull { it.toIntOrNull() }.take(12)
    }

    fun addCustomTextColor(color: Int) {
        val list = customTextColors().toMutableList()
        list.remove(color)
        list.add(0, color)
        val out = list.take(12).joinToString(",")
        sp.edit().putString("custom_text_colors", out).apply()
    }

    // ===== 全局正文笔画粗细（百分比，0 = 原样）=====
    fun bodyStroke(): Int = sp.getInt("body_stroke", 0).coerceIn(0, 8)

    fun setBodyStroke(v: Int) {
        sp.edit().putInt("body_stroke", v.coerceIn(0, 8)).apply()
    }

    // ===== B 按钮上次使用的加粗力度（0..1.6）=====
    // 默认只轻微加粗，避免一点 B 就变成“黑体大粗字”；可在长按 B 卡片里继续调
    fun boldWeight(): Float = sp.getFloat("bold_weight", 0.45f).coerceIn(0f, 1.6f)

    fun setBoldWeight(v: Float) {
        sp.edit().putFloat("bold_weight", v.coerceIn(0f, 1.6f)).apply()
    }

    /** 面板各按钮的持久化默认参数（如 bold=0.67、italic=0.22、quote=20 等）。 */
    fun toolDefaultArg(toolId: String): String? =
        sp.getString("tool_default_" + toolId, null)?.takeIf { it.isNotBlank() }
    fun setToolDefaultArg(toolId: String, arg: String) {
        sp.edit().putString("tool_default_" + toolId, arg).apply()
    }
    fun clearToolDefaultArg(toolId: String) {
        sp.edit().remove("tool_default_" + toolId).apply()
    }

    // ===== 格式按钮详情卡片（每个按钮独立参数，长按弹出）=====
    // I 斜体
    // 默认轻微倾斜，不再默认 0.28（约 16°）那么斜
    fun italicSkew(): Float = sp.getFloat("italic_skew", 0.20f).coerceIn(0f, 0.8f)
    fun setItalicSkew(v: Float) { sp.edit().putFloat("italic_skew", v.coerceIn(0f, 0.8f)).apply() }

    // U 下划线：改为每段 TextStyle underlineColor/OffsetEm/WidthEm + card.underline（旧全局 ul_* 字段已废弃清理）

    // S 删除线
    fun strikeWidthDp(): Float = sp.getFloat("strike_width_dp", 1.1f).coerceIn(0.5f, 4f)
    fun setStrikeWidthDp(v: Float) { sp.edit().putFloat("strike_width_dp", v.coerceIn(0.5f, 4f)).apply() }
    /** 相对文字中线上下偏移百分比（-30..30，0=中线） */
    fun strikePosPct(): Int = sp.getInt("strike_pos_pct", 0).coerceIn(-30, 30)
    fun setStrikePosPct(v: Int) { sp.edit().putInt("strike_pos_pct", v.coerceIn(-30, 30)).apply() }
    fun strikeColor(): Int = sp.getInt("strike_color", 0)
    fun setStrikeColor(c: Int) {
        if (c == 0) sp.edit().remove("strike_color").apply() else sp.edit().putInt("strike_color", c).apply()
    }

    // 阴影（默认较旧版略增强：圆角 5dp / 浓度 60%，旧用户已保存的值继续沿用不覆盖）
    fun shadowRadiusDp(): Float = sp.getFloat("shadow_radius_dp", 5f).coerceIn(0f, 16f)
    fun setShadowRadiusDp(v: Float) { sp.edit().putFloat("shadow_radius_dp", v.coerceIn(0f, 16f)).apply() }
    fun shadowDxDp(): Float = sp.getFloat("shadow_dx_dp", 0f).coerceIn(-10f, 10f)
    fun setShadowDxDp(v: Float) { sp.edit().putFloat("shadow_dx_dp", v.coerceIn(-10f, 10f)).apply() }
    fun shadowDyDp(): Float = sp.getFloat("shadow_dy_dp", 2f).coerceIn(-10f, 10f)
    fun setShadowDyDp(v: Float) { sp.edit().putFloat("shadow_dy_dp", v.coerceIn(-10f, 10f)).apply() }
    fun shadowColor(): Int = sp.getInt("shadow_color", 0xFF000000.toInt())
    fun setShadowColor(c: Int) { sp.edit().putInt("shadow_color", c or 0xFF000000.toInt()).apply() }
    fun shadowAlpha(): Int = sp.getInt("shadow_alpha", 60).coerceIn(0, 100)
    fun setShadowAlpha(v: Int) { sp.edit().putInt("shadow_alpha", v.coerceIn(0, 100)).apply() }

    // ===== 音频条配色（底色/边框/播放钮/文字/进度；独立于 11 色槽）=====
    fun audioBarSpec(): UiAudioBarSpec {
        val def = UiAudioBarSpec.DEFAULT
        return UiAudioBarSpec(
            bg = sp.getString("audio_bar_bg", def.bg) ?: def.bg,
            border = sp.getString("audio_bar_border", def.border) ?: def.border,
            play = sp.getString("audio_bar_play", def.play) ?: def.play,
            text = sp.getString("audio_bar_text", def.text) ?: def.text,
            progress = sp.getString("audio_bar_progress", def.progress) ?: def.progress
        ).normalized()
    }

    fun setAudioBarSpec(spec: UiAudioBarSpec) {
        val n = spec.normalized()
        val def = UiAudioBarSpec.DEFAULT
        val ed = sp.edit()
        fun putOrRemove(key: String, value: String, default: String) {
            if (value == default) ed.remove(key) else ed.putString(key, value)
        }
        putOrRemove("audio_bar_bg", n.bg, def.bg)
        putOrRemove("audio_bar_border", n.border, def.border)
        putOrRemove("audio_bar_play", n.play, def.play)
        putOrRemove("audio_bar_text", n.text, def.text)
        putOrRemove("audio_bar_progress", n.progress, def.progress)
        ed.apply()
    }

    fun resetAudioBarSpec() = setAudioBarSpec(UiAudioBarSpec.DEFAULT)

    // 引用
    fun quoteBarWidthDp(): Float = sp.getFloat("quote_bar_width_dp", 3f).coerceIn(1f, 10f)
    fun setQuoteBarWidthDp(v: Float) { sp.edit().putFloat("quote_bar_width_dp", v.coerceIn(1f, 10f)).apply() }
    fun quoteGapDp(): Float = sp.getFloat("quote_gap_dp", 8f).coerceIn(0f, 40f)
    fun setQuoteGapDp(v: Float) { sp.edit().putFloat("quote_gap_dp", v.coerceIn(0f, 40f)).apply() }
    /** 0 = 跟随主题强调色；否则为 RGB 色 */
    fun quoteBarColor(): Int = sp.getInt("quote_bar_color", 0)
    fun setQuoteBarColor(c: Int) {
        if (c == 0) sp.edit().remove("quote_bar_color").apply() else sp.edit().putInt("quote_bar_color", c).apply()
    }
    fun quoteTextAlphaPct(): Int = sp.getInt("quote_text_alpha", 100).coerceIn(20, 100)
    fun setQuoteTextAlphaPct(v: Int) { sp.edit().putInt("quote_text_alpha", v.coerceIn(20, 100)).apply() }

    // 分割线（insertDivider/渲染器读取；card.divider 调）
    /** 0 ─ 细线 / 1 ━ 粗线 / 2 ═ 双线 / 3 ┈ 虚线 / 4 ┄ 点线 */
    fun dividerStyle(): Int = sp.getInt("divider_style", 0).coerceIn(0, 4)
    fun setDividerStyle(v: Int) { sp.edit().putInt("divider_style", v.coerceIn(0, 4)).apply() }
    /** 每次点击新增约占整行的百分比（20..100，默认 78 与旧固定宽度一致） */
    fun dividerStepPct(): Int = sp.getInt("divider_step_pct", 78).coerceIn(20, 100)
    fun setDividerStepPct(v: Int) { sp.edit().putInt("divider_step_pct", v.coerceIn(20, 100)).apply() }

    // 缩进
    fun indentCount(): Int = sp.getInt("indent_count", 2).coerceIn(1, 6)
    fun setIndentCount(v: Int) { sp.edit().putInt("indent_count", v.coerceIn(1, 6)).apply() }
    /** false = 全角空格（两格作文）；true = 半角空格 */
    fun indentHalfWidth(): Boolean = sp.getBoolean("indent_half", false)
    fun setIndentHalfWidth(v: Boolean) { sp.edit().putBoolean("indent_half", v).apply() }

    // 大空格按钮：一次插入一组连续空格并把光标移到右侧
    fun bigSpaceCount(): Int = sp.getInt("big_space_count", 10).coerceIn(1, 100)
    fun setBigSpaceCount(v: Int) { sp.edit().putInt("big_space_count", v.coerceIn(1, 100)).apply() }
    fun bigSpaceHalfWidth(): Boolean = sp.getBoolean("big_space_half", false)
    fun setBigSpaceHalfWidth(v: Boolean) { sp.edit().putBoolean("big_space_half", v).apply() }

    // 插图
    fun insertImageInlineDefault(): Boolean = sp.getBoolean("insert_image_inline_default", false)
    fun setInsertImageInlineDefault(v: Boolean) { sp.edit().putBoolean("insert_image_inline_default", v).apply() }
    /** 正文插图解码长边上限：1600 / 2560 / 4096 / 8192（原图） */
    fun insertImageMaxDim(): Int = sp.getInt("insert_image_max_dim", 4096).coerceIn(1024, 12000)
    fun setInsertImageMaxDim(v: Int) { sp.edit().putInt("insert_image_max_dim", v.coerceIn(1024, 12000)).apply() }

    // 清理：旧 cleanupConfirm/cleanupDefaultAction 从未被任何 UI 消费，已废弃清理（清理卡固定提供三种文本清理 + 清除格式）

    // 折叠：胶囊底色浓度（渲染器读取；折叠样式卡调）
    fun foldChipAlphaPct(): Int = sp.getInt("fold_chip_alpha", 100).coerceIn(30, 100)
    fun setFoldChipAlphaPct(v: Int) { sp.edit().putInt("fold_chip_alpha", v.coerceIn(30, 100)).apply() }
    // 旧 foldLabelStyle/foldAskTitle 从未接入当前 Flow 编辑器，已废弃清理

    // ===== 自定义外观：光标 / 删除音效 =====
    // 软件默认给火把；「default」是用户主动选择的系统样式。
    /** 用户选择的原始光标样式：torch（默认）/ default / custom。 */
    fun cursorStyleRaw(): String = sp.getString("cursor_style", "torch") ?: "torch"

    fun setCursorStyle(v: String) {
        sp.edit().putString("cursor_style", v).apply()
    }

    // ===== #2 火把光标 / 燃烧音效 / 燃烧特效：默认开启，可跟随系统 =====
    // 策略值：on=始终开启（默认，保持旧行为）/ off=关闭 / system=跟随系统（动画缩放/系统音效开关）。
    fun cursorPolicy(): String = sp.getString("cursor_policy", "on") ?: "on"
    fun setCursorPolicy(v: String) { sp.edit().putString("cursor_policy", v).apply() }

    /** 生效光标样式：off/system（系统关闭动画）时退回系统默认；否则用用户选择（默认火把）。 */
    fun cursorStyle(): String = when (cursorPolicy()) {
        "off" -> "default"
        "system" -> if (systemAnimationsDisabled()) "default" else cursorStyleRaw()
        else -> cursorStyleRaw()
    }

    fun burnSoundPolicy(): String = sp.getString("burn_sound_policy", "on") ?: "on"
    fun setBurnSoundPolicy(v: String) { sp.edit().putString("burn_sound_policy", v).apply() }

    /** 燃烧音效是否生效：默认开；system 跟随系统「触摸/提示音效」开关。 */
    fun burnSoundEnabled(): Boolean = when (burnSoundPolicy()) {
        "off" -> false
        "system" -> systemSoundEffectsEnabled()
        else -> true
    }

    fun burnEffectPolicy(): String = sp.getString("burn_effect_policy", "on") ?: "on"
    fun setBurnEffectPolicy(v: String) { sp.edit().putString("burn_effect_policy", v).apply() }

    /** 燃烧特效是否生效：默认开；system 跟随系统「动画时长缩放=0（移除动画）」设置。 */
    fun burnEffectEnabled(): Boolean = when (burnEffectPolicy()) {
        "off" -> false
        "system" -> !systemAnimationsDisabled()
        else -> true
    }

    private fun systemAnimationsDisabled(): Boolean = try {
        val ctx = appCtx ?: return false
        android.provider.Settings.Global.getFloat(
            ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        ) <= 0.01f
    } catch (_: Throwable) {
        false
    }

    private fun systemSoundEffectsEnabled(): Boolean = try {
        val ctx = appCtx ?: return true
        android.provider.Settings.System.getInt(
            ctx.contentResolver, android.provider.Settings.System.SOUND_EFFECTS_ENABLED, 1
        ) != 0
    } catch (_: Throwable) {
        true
    }

    // ===== 选区手柄（长按选字后两端的手柄；可自定义形状/导入图片）=====
    /** bar=简洁竖条（默认）/ circle=圆点 / teardrop=水滴 / image=导入图片 */
    fun selectionHandleStyle(): String = sp.getString("selection_handle_style", "bar") ?: "bar"

    fun setSelectionHandleStyle(v: String) {
        sp.edit().putString("selection_handle_style", v).apply()
    }

    fun selectionHandleFile(ctx: android.content.Context): java.io.File =
        java.io.File(ctx.filesDir, "selection_handle.png")

    fun selectionHandlePath(): String = sp.getString("selection_handle_path", "") ?: ""

    fun setSelectionHandlePath(v: String) {
        sp.edit().putString("selection_handle_path", v).apply()
    }

    // ===== 全屏媒体旋转按钮（右下角横竖屏切换；可调透明度 + 导入自定义图片）=====
    fun fullscreenRotateAlpha(): Float =
        sp.getFloat("fullscreen_rotate_alpha", 0.35f).coerceIn(0.05f, 1f)

    fun setFullscreenRotateAlpha(v: Float) {
        sp.edit().putFloat("fullscreen_rotate_alpha", v.coerceIn(0.05f, 1f)).apply()
    }

    fun fullscreenRotateIconFile(ctx: android.content.Context): java.io.File =
        java.io.File(ctx.filesDir, "fullscreen_rotate_icon.png")

    fun fullscreenRotateIconPath(): String = sp.getString("fullscreen_rotate_icon_path", "") ?: ""

    fun setFullscreenRotateIconPath(v: String) {
        sp.edit().putString("fullscreen_rotate_icon_path", v).apply()
    }

    fun burnSound(): String = sp.getString("burn_sound", "default") ?: "default"

    fun setBurnSound(v: String) {
        sp.edit().putString("burn_sound", v).apply()
    }

    // ===== 点击音效（全局/空白/编辑器光标；空路径=内置短音/系统点击音）=====
    fun clickSoundEnabled(): Boolean = sp.getBoolean("click_sound_enabled", false)

    fun setClickSoundEnabled(v: Boolean) {
        sp.edit().putBoolean("click_sound_enabled", v).apply()
    }

    fun clickSoundPath(): String = sp.getString("click_sound_path", "") ?: ""

    fun setClickSoundPath(v: String) {
        sp.edit().putString("click_sound_path", v).apply()
    }

    fun blankClickSoundPath(): String = sp.getString("blank_click_sound_path", "") ?: ""

    fun setBlankClickSoundPath(v: String) {
        sp.edit().putString("blank_click_sound_path", v).apply()
    }

    fun cursorClickSoundPath(): String = sp.getString("cursor_click_sound_path", "") ?: ""

    fun setCursorClickSoundPath(v: String) {
        sp.edit().putString("cursor_click_sound_path", v).apply()
    }

    fun clickSoundVolumePct(): Int = sp.getInt("click_sound_volume_pct", 70).coerceIn(0, 100)

    fun setClickSoundVolumePct(v: Int) {
        sp.edit().putInt("click_sound_volume_pct", v.coerceIn(0, 100)).apply()
    }

    // ===== 删除燃烧特效（视频/图片/折叠/文字） =====
    /** 燃烧特效预设：classic=经典 / cold=冷焰 / crimson=赤焰 / custom=导入贴图。 */
    fun burnEffectStyle(): String = sp.getString("burn_effect_style", "classic") ?: "classic"
    fun setBurnEffectStyle(v: String) { sp.edit().putString("burn_effect_style", v).apply() }

    /** 媒体/折叠燃烧时长（毫秒），默认 2000，可调 600..5000。 */
    fun burnEffectDurationMs(): Int = sp.getInt("burn_effect_duration_ms", 2000).coerceIn(600, 5000)
    fun setBurnEffectDurationMs(v: Int) { sp.edit().putInt("burn_effect_duration_ms", v.coerceIn(600, 5000)).apply() }

    // ===== 正文文字与图片/视频边缘的距离 =====
    /** 文字距图片/视频边缘的距离（dp），默认 3dp，可调 0..24。 */
    fun mediaTextGapDp(): Int = sp.getInt("media_text_gap_dp", 3).coerceIn(0, 24)
    fun setMediaTextGapDp(v: Int) { sp.edit().putInt("media_text_gap_dp", v.coerceIn(0, 24)).apply() }

    // ===== 笔记底部操作栏离底/导航栏的上移距离（默认 50dp，可在自定义外观里自由调 0–160dp） =====
    fun flowPanelBottomMarginDp(): Int = sp.getInt("flow_panel_bottom_margin_dp", 50).coerceIn(0, 160)
    fun setFlowPanelBottomMarginDp(v: Int) { sp.edit().putInt("flow_panel_bottom_margin_dp", v.coerceIn(0, 160)).apply() }

    // ===== 正文行距额外量（同时作为媒体上下留白，默认 6dp，0–24dp） =====
    fun flowLineSpacingExtraDp(): Int = sp.getInt("flow_line_spacing_extra_dp", 6).coerceIn(0, 24)
    fun setFlowLineSpacingExtraDp(v: Int) { sp.edit().putInt("flow_line_spacing_extra_dp", v.coerceIn(0, 24)).apply() }

    // ===== Flow 底部操作栏按钮顺序（逗号分隔 id；空=默认顺序） =====
    fun flowToolOrder(): List<String> = sp.getString("flow_tool_order", "")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
    fun setFlowToolOrder(ids: List<String>) { sp.edit().putString("flow_tool_order", ids.joinToString(",")).apply() }

    // ===== 长按选区第一面板「常用三按钮」：使用频次 + 用户偏好（持久化） =====
    fun toolUsageCounts(): Map<String, Int> =
        com.sideroca.shinian.core.edit.SelectionQuickTools.parseUsage(sp.getString("tool_usage_counts", "") ?: "")

    fun recordToolUsage(toolId: String) {
        if (toolId.isBlank()) return
        val m = LinkedHashMap(toolUsageCounts())
        m[toolId] = ((m[toolId] ?: 0) + 1).coerceAtMost(999_999)
        sp.edit().putString(
            "tool_usage_counts",
            com.sideroca.shinian.core.edit.SelectionQuickTools.encodeUsage(m)
        ).apply()
    }

    fun selectionQuickToolsPreferred(): List<String> =
        com.sideroca.shinian.core.edit.SelectionQuickTools.parsePreferred(sp.getString("selection_quick_tools", "") ?: "")

    fun setSelectionQuickToolsPreferred(ids: List<String>) {
        sp.edit().putString(
            "selection_quick_tools",
            com.sideroca.shinian.core.edit.SelectionQuickTools.encodePreferred(ids)
        ).apply()
    }

    /** 重置常用三按钮：清空偏好与使用频次，回到默认。 */
    fun resetSelectionQuickTools() {
        sp.edit().remove("selection_quick_tools").remove("tool_usage_counts").apply()
    }

    // ===== 编辑器正文搜索高亮色（ARGB；默认半透明黄） =====
    fun searchHighlightColor(): Int = sp.getInt("search_highlight_color", 0x66FFD54F.toInt())
    fun setSearchHighlightColor(c: Int) { sp.edit().putInt("search_highlight_color", c).apply() }

    // ===== 手画文字区域轮廓显示 =====
    /** 常驻隐藏手画区域轮廓（默认 false：非编辑时显示若隐若现的低透明度细线；编辑/确认预览时仍会显示可编辑轮廓）。 */
    fun flowRegionOutlineHidden(): Boolean = sp.getBoolean("flow_region_outline_hidden", false)
    fun setFlowRegionOutlineHidden(hidden: Boolean) { sp.edit().putBoolean("flow_region_outline_hidden", hidden).apply() }

    // ===== 正文视频右下角声音按钮 =====
    /** 视频声音按钮图标透明度 0..100（默认 85；0=完全隐形但方块仍可点击）。 */
    fun videoSoundButtonAlpha(): Int = sp.getInt("video_sound_btn_alpha", 85).coerceIn(0, 100)
    fun setVideoSoundButtonAlpha(v: Int) { sp.edit().putInt("video_sound_btn_alpha", v.coerceIn(0, 100)).apply() }

    /** 自定义声音图标路径（空=内置浅白喇叭/听筒图标）。 */
    fun videoSoundIconPath(): String = sp.getString("video_sound_icon_path", "") ?: ""
    fun setVideoSoundIconPath(v: String) { sp.edit().putString("video_sound_icon_path", v).apply() }

    fun videoSoundIconFile(c: Context): File = File(c.filesDir, "video_sound_icon.png")

    /** 正文视频隐形声音热区/图标所在角：br(右下默认)/bl/tr/tl。 */
    fun videoSoundCorner(): String = sp.getString("video_sound_corner", "br") ?: "br"
    fun setVideoSoundCorner(v: String) = sp.edit().putString("video_sound_corner", v).apply()

    /** 正文视频声音图标自动隐藏前停留时间（毫秒；默认 1200=1.2 秒；0=常驻不隐藏）。 */
    fun videoSoundIconShowMs(): Int = sp.getInt("video_sound_icon_show_ms", 1200).coerceIn(0, 30000)
    fun setVideoSoundIconShowMs(v: Int) = sp.edit().putInt("video_sound_icon_show_ms", v.coerceIn(0, 30000)).apply()

    /** 新横向文字区域“生长框”装饰样式（纯视觉，存 JSON）。 */
    fun regionGrowStyle(): RegionGrowStyle {
        val raw = sp.getString("region_grow_style_json", "") ?: ""
        if (raw.isBlank()) return RegionGrowStyle.DEFAULT
        return try {
            val o = org.json.JSONObject(raw)
            RegionGrowStyle(
                enabled = o.optBoolean("enabled", true),
                durationMs = o.optInt("durationMs", 900).coerceIn(100, 5000),
                fadeOutMs = o.optInt("fadeOutMs", 260).coerceIn(0, 3000),
                lineWidthDp = o.optDouble("lineWidthDp", 1.5).toFloat().coerceIn(0.5f, 12f),
                cornerRadiusDp = o.optDouble("cornerRadiusDp", 10.0).toFloat().coerceIn(0f, 48f),
                maxHeightDp = o.optDouble("maxHeightDp", 160.0).toFloat().coerceIn(24f, 600f),
                color = if (o.has("color") && !o.isNull("color") && o.optString("color").isNotBlank()) parseColorOrNull(o.optString("color")) else null,
                alpha = o.optInt("alpha", 255).coerceIn(0, 255),
                mode = o.optString("mode", "grow").takeIf { it in RegionGrowStyle.MODES } ?: "grow",
                imagePath = o.optString("imagePath", ""),
                imageAlpha = o.optDouble("imageAlpha", 1.0).toFloat().coerceIn(0f, 1f),
                imageScale = o.optDouble("imageScale", 1.0).toFloat().coerceIn(0.1f, 6f)
            )
        } catch (_: Throwable) {
            RegionGrowStyle.DEFAULT
        }
    }

    fun setRegionGrowStyle(style: RegionGrowStyle) {
        try {
            val o = org.json.JSONObject()
            o.put("enabled", style.enabled)
            o.put("durationMs", style.durationMs)
            o.put("fadeOutMs", style.fadeOutMs)
            o.put("lineWidthDp", style.lineWidthDp.toDouble())
            o.put("cornerRadiusDp", style.cornerRadiusDp.toDouble())
            o.put("maxHeightDp", style.maxHeightDp.toDouble())
            if (style.color != null) o.put("color", String.format("#%08X", style.color)) else o.put("color", org.json.JSONObject.NULL)
            o.put("alpha", style.alpha)
            o.put("mode", style.mode)
            o.put("imagePath", style.imagePath)
            o.put("imageAlpha", style.imageAlpha.toDouble())
            o.put("imageScale", style.imageScale.toDouble())
            sp.edit().putString("region_grow_style_json", o.toString()).apply()
        } catch (_: Throwable) {
        }
    }

    private fun parseColorOrNull(raw: String): Int? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        return try {
            when {
                t.startsWith("#") -> {
                    val h = t.substring(1)
                    when (h.length) {
                        6 -> (0xFF000000L or h.toLong(16)).toInt()
                        8 -> h.toLong(16).toInt()
                        else -> null
                    }
                }
                t.startsWith("0x", true) -> t.substring(2).toLong(16).toInt()
                else -> t.toLong().toInt()
            }
        } catch (_: Throwable) { null }
    }

    /** 书页模式状态机：开启后才有分页 / 魔法翻页 / 书页页码。默认关闭。 */
    fun bookPageMode(): Boolean = sp.getBoolean("book_page_mode", false)
    fun setBookPageMode(v: Boolean) = sp.edit().putBoolean("book_page_mode", v).apply()

    /** 标点回上一行状态机：默认开启；按钮切换不显示选中特效。 */
    fun punctuationHangEnabled(): Boolean = sp.getBoolean("punctuation_hang_enabled", true)
    fun setPunctuationHangEnabled(v: Boolean) = sp.edit().putBoolean("punctuation_hang_enabled", v).apply()

    /** 排版内核「按形状绕排」实验开关：默认关（旧矩形排版）；开=轮廓排版 + 使用媒体显示形状。 */
    fun contourLayoutEnabled(): Boolean = sp.getBoolean("contour_layout_enabled", false)
    fun setContourLayoutEnabled(v: Boolean) = sp.edit().putBoolean("contour_layout_enabled", v).apply()

    /** 全局默认字符微调（未单独设置 glyphAdjust 的字使用；null=无）。 */
    fun defaultGlyphAdjust(): GlyphAdjust? {
        val b = sp.getFloat("glyph_default_before_em", 0f)
        val a = sp.getFloat("glyph_default_after_em", 0f)
        val x = sp.getFloat("glyph_default_offset_x_em", 0f)
        val y = sp.getFloat("glyph_default_offset_y_em", 0f)
        val hang = sp.getBoolean("glyph_default_hang", false)
        if (b == 0f && a == 0f && x == 0f && y == 0f && !hang) return null
        return GlyphAdjust(b, a, x, y, hang)
    }
    fun setDefaultGlyphAdjust(ga: GlyphAdjust?) {
        sp.edit()
            .putFloat("glyph_default_before_em", ga?.spaceBeforeEm ?: 0f)
            .putFloat("glyph_default_after_em", ga?.spaceAfterEm ?: 0f)
            .putFloat("glyph_default_offset_x_em", ga?.offsetXEm ?: 0f)
            .putFloat("glyph_default_offset_y_em", ga?.offsetYEm ?: 0f)
            .putBoolean("glyph_default_hang", ga?.hangToPrevLine == true)
            .apply()
    }

    /** 按字符类别独立的默认间距（大写/小写/汉字/数字/中文标点/英文标点/空白/其他）。 */
    fun glyphDefaults(): GlyphDefaults {
        val raw = sp.getString("glyph_defaults_json", "") ?: ""
        if (raw.isBlank()) return GlyphDefaults.EMPTY
        return try {
            val root = org.json.JSONObject(raw)
            val map = LinkedHashMap<GlyphCategory, GlyphAdjust>()
            val charMap = LinkedHashMap<Int, GlyphAdjust>()
            fun parseGa(o: org.json.JSONObject): GlyphAdjust? = GlyphAdjust(
                spaceBeforeEm = o.optDouble("b", 0.0).toFloat(),
                spaceAfterEm = o.optDouble("a", 0.0).toFloat(),
                offsetXEm = o.optDouble("x", 0.0).toFloat(),
                offsetYEm = o.optDouble("y", 0.0).toFloat(),
                hangToPrevLine = o.optBoolean("h", false),
                pitchDeg = o.optDouble("p", 0.0).toFloat(),
                rotationDeg = o.optDouble("r", 0.0).toFloat()
            ).normalized()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k == "chars") {
                    val co = root.optJSONObject("chars") ?: continue
                    val ck = co.keys()
                    while (ck.hasNext()) {
                        val cpKey = ck.next()
                        val cp = cpKey.toIntOrNull() ?: continue
                        val ga = co.optJSONObject(cpKey)?.let { parseGa(it) } ?: continue
                        charMap[cp] = ga
                    }
                    continue
                }
                val cat = GlyphCategory.fromKey(k) ?: continue
                val o = root.optJSONObject(k) ?: continue
                val ga = parseGa(o) ?: continue
                map[cat] = ga
            }
            GlyphDefaults(map, charMap)
        } catch (_: Throwable) {
            GlyphDefaults.EMPTY
        }
    }

    fun setGlyphDefaults(defaults: GlyphDefaults) {
        val root = org.json.JSONObject()
        for ((cat, ga) in defaults.byCategory) {
            if (ga.isDefault) continue
            root.put(cat.key, org.json.JSONObject().apply {
                put("b", ga.spaceBeforeEm.toDouble())
                put("a", ga.spaceAfterEm.toDouble())
                put("x", ga.offsetXEm.toDouble())
                put("y", ga.offsetYEm.toDouble())
                put("h", ga.hangToPrevLine)
                if (ga.pitchDeg != 0f) put("p", ga.pitchDeg.toDouble())
                if (ga.rotationDeg != 0f) put("r", ga.rotationDeg.toDouble())
            })
        }
        if (defaults.byCodePoint.isNotEmpty()) {
            val chars = org.json.JSONObject()
            for ((cp, ga) in defaults.byCodePoint) {
                if (ga.isDefault) continue
                chars.put(cp.toString(), org.json.JSONObject().apply {
                    put("b", ga.spaceBeforeEm.toDouble())
                    put("a", ga.spaceAfterEm.toDouble())
                    put("x", ga.offsetXEm.toDouble())
                    put("y", ga.offsetYEm.toDouble())
                    put("h", ga.hangToPrevLine)
                    if (ga.pitchDeg != 0f) put("p", ga.pitchDeg.toDouble())
                    if (ga.rotationDeg != 0f) put("r", ga.rotationDeg.toDouble())
                })
            }
            root.put("chars", chars)
        }
        sp.edit().putString("glyph_defaults_json", root.toString()).apply()
    }

    /** 首页卡片封面视频声音开关（按 noteId 持久化，重启后恢复）。 */
    fun cardVideoSoundOn(noteId: Long): Boolean = sp.getBoolean("card_video_sound_$noteId", false)
    fun setCardVideoSoundOn(noteId: Long, on: Boolean) =
        sp.edit().putBoolean("card_video_sound_$noteId", on).apply()

    /** 首页单击后出现的声音按钮图标：a4 / m2 / m3 / custom（用户上传，支持 GIF/动态图）。 */
    fun homeAudioIconStyle(): String = sp.getString("home_audio_icon_style", "a4") ?: "a4"
    fun setHomeAudioIconStyle(v: String) = sp.edit().putString("home_audio_icon_style", v).apply()
    fun homeAudioIconPath(): String = sp.getString("home_audio_icon_path", "") ?: ""
    fun setHomeAudioIconPath(v: String) = sp.edit().putString("home_audio_icon_path", v).apply()
    fun homeAudioIconFile(c: Context): File = File(c.filesDir, "home_audio_icon.img")
    /** 首页声音按钮相对默认位置的偏移（dp；负数=向左/向上）。默认左、上各 15。 */
    fun homeAudioIconOffsetXDp(): Int = sp.getInt("home_audio_offset_x_dp", -15)
    fun setHomeAudioIconOffsetXDp(v: Int) = sp.edit().putInt("home_audio_offset_x_dp", v).apply()
    fun homeAudioIconOffsetYDp(): Int = sp.getInt("home_audio_offset_y_dp", -15)
    fun setHomeAudioIconOffsetYDp(v: Int) = sp.edit().putInt("home_audio_offset_y_dp", v).apply()

    /** 氛围音乐（笔记/首页）每次打开 App 是否强制重新播放；默认 false = 保持上次开关状态。 */
    fun ambientAutoPlayOnOpen(): Boolean = sp.getBoolean("ambient_auto_play_on_open", false)
    fun setAmbientAutoPlayOnOpen(v: Boolean) = sp.edit().putBoolean("ambient_auto_play_on_open", v).apply()

    /** 单篇笔记同时播放的视频路数上限（1–8，默认 4）。 */
    fun videoPlayLimit(): Int = sp.getInt("video_play_limit", 8).coerceIn(1, 8)
    fun setVideoPlayLimit(v: Int) = sp.edit().putInt("video_play_limit", v.coerceIn(1, 8)).apply()

    /** 单篇笔记同时有声播放的视频路数上限（0–8，默认 8=允许多路同时有声；0 = 全部静音）。 */
    fun videoSoundLimit(): Int = sp.getInt("video_sound_limit", 8).coerceIn(0, 8)
    fun setVideoSoundLimit(v: Int) = sp.edit().putInt("video_sound_limit", v.coerceIn(0, 8)).apply()

    // ===== 首页笔记卡片翻转惯性 =====
    /** 卡片翻转甩动惯性：默认开启；关闭后恢复旧行为（只按 0.5 阈值吸附，不甩多圈）。 */
    fun cardFlipInertia(): Boolean = sp.getBoolean("card_flip_inertia", true)
    fun setCardFlipInertia(on: Boolean) {
        sp.edit().putBoolean("card_flip_inertia", on).apply()
    }

    /** 卡片翻转惯性强度/灵敏度 0..100，默认 50（中等）；0 等效关闭甩动。 */
    fun cardFlipInertiaStrength(): Int = sp.getInt("card_flip_inertia_strength", 50).coerceIn(0, 100)
    fun setCardFlipInertiaStrength(v: Int) {
        sp.edit().putInt("card_flip_inertia_strength", v.coerceIn(0, 100)).apply()
    }

    /** 黑洞皮肤风格：cosmic = 星环/星尘（默认），lotus = 莲华（不旋转） */
    fun bhStyle(): String = sp.getString("bh_style", "cosmic") ?: "cosmic"
    fun setBhStyle(v: String) = sp.edit().putString("bh_style", v).apply()

    /** 主页黑洞是否完全隐藏：不绘制、不能拖、不能作为删除投放区。默认 false = 显示。 */
    fun bhHidden(): Boolean = sp.getBoolean("bh_hidden", false)
    fun setBhHidden(v: Boolean) = sp.edit().putBoolean("bh_hidden", v).apply()

    /** 隐藏状态下长按拖拽临时显示的黑洞起始位置：相对底部居中位置的偏移（dp）。默认上移 80dp，更靠近屏幕中上部。 */
    fun bhHiddenOffsetXDp(): Int = sp.getInt("bh_hidden_offset_x_dp", 0).coerceIn(-200, 200)
    fun setBhHiddenOffsetXDp(v: Int) = sp.edit().putInt("bh_hidden_offset_x_dp", v.coerceIn(-200, 200)).apply()
    fun bhHiddenOffsetYDp(): Int = sp.getInt("bh_hidden_offset_y_dp", -80).coerceIn(-400, 100)
    fun setBhHiddenOffsetYDp(v: Int) = sp.edit().putInt("bh_hidden_offset_y_dp", v.coerceIn(-400, 100)).apply()

    // ===== 首页「吞噬动画」参数（设置页可调）=====
    fun bhEatDuration(): Float = sp.getFloat("bh_eat_duration", 4.0f).coerceIn(1f, 15f)
    fun setBhEatDuration(v: Float) = sp.edit().putFloat("bh_eat_duration", v.coerceIn(1f, 15f)).apply()

    fun bhEatBaseTurns(): Float = sp.getFloat("bh_eat_base_turns", 3.4f).coerceIn(0.5f, 8f)
    fun setBhEatBaseTurns(v: Float) = sp.edit().putFloat("bh_eat_base_turns", v.coerceIn(0.5f, 8f)).apply()

    fun bhEatExtraTurns(): Float = sp.getFloat("bh_eat_extra_turns", 1.8f).coerceIn(0f, 6f)
    fun setBhEatExtraTurns(v: Float) = sp.edit().putFloat("bh_eat_extra_turns", v.coerceIn(0f, 6f)).apply()

    fun bhEatFinalTurns(): Float = sp.getFloat("bh_eat_final_turns", 1.8f).coerceIn(0f, 6f)
    fun setBhEatFinalTurns(v: Float) = sp.edit().putFloat("bh_eat_final_turns", v.coerceIn(0f, 6f)).apply()

    fun bhEatFinalStart(): Float = sp.getFloat("bh_eat_final_start", 0.84f).coerceIn(0.60f, 0.95f)
    fun setBhEatFinalStart(v: Float) = sp.edit().putFloat("bh_eat_final_start", v.coerceIn(0.60f, 0.95f)).apply()

    fun bhEatRadiusPow(): Float = sp.getFloat("bh_eat_radius_pow", 0.50f).coerceIn(0.30f, 1.20f)
    fun setBhEatRadiusPow(v: Float) = sp.edit().putFloat("bh_eat_radius_pow", v.coerceIn(0.30f, 1.20f)).apply()

    /** 首页那颗黑洞的位置（视图宽高的比例）。用户可以把它拖到别处，拖过就记住。 */
    fun bhPosX(): Float = sp.getFloat("bh_pos_x", 0.5f)

    /** -1 = 还没拖过 → 用默认位置（底部居中） */
    fun bhPosY(): Float = sp.getFloat("bh_pos_y", -1f)

    /** 黑洞拖动时的透镜方向：0 = 外扩（透镜），1 = 内拉（吸引） */
    fun bhLensMode(): Int = sp.getInt("bh_lens_mode", 1).coerceIn(0, 1)
    fun setBhLensMode(m: Int) = sp.edit().putInt("bh_lens_mode", m.coerceIn(0, 1)).apply()

    /** 黑洞拖动时的影响范围倍数（只影响透镜半径，不改洞本身大小） */
    fun bhLensScale(): Float = sp.getFloat("bh_lens_scale", 1f).coerceIn(0.5f, 1.5f)
    fun setBhLensScale(v: Float) =
        sp.edit().putFloat("bh_lens_scale", v.coerceIn(0.5f, 1.5f)).apply()

    /**
     * 黑洞拖动时的「影响强度」：同一影响半径内，弯折/吸引的力度。
     * 1 = 现在的默认；0 = 几乎看不出；2 = 强烈。不改半径、不改洞大小。
     */
    fun bhLensStrength(): Float = sp.getFloat("bh_lens_strength", 1f).coerceIn(0f, 2f)
    fun setBhLensStrength(v: Float) =
        sp.edit().putFloat("bh_lens_strength", v.coerceIn(0f, 2f)).apply()

    /** 首页黑洞核半径 = 画面高 × size%。默认 4.0（和旧版完全一样）。 */
    fun bhSizePct(): Float = sp.getFloat("bh_size_pct", 4.0f).coerceIn(2.5f, 6.0f)
    fun setBhSizePct(v: Float) =
        sp.edit().putFloat("bh_size_pct", v.coerceIn(2.5f, 6.0f)).apply()

    fun setBhPos(x: Float, y: Float) {
        sp.edit().putFloat("bh_pos_x", x).putFloat("bh_pos_y", y).apply()
    }

    // ===== 卡片蒙层 =====
    // 「有壁纸的便签卡」上，壁纸与文字之间那一层。默认 35% —— 与 v0.35 的写死值一致，
    // 所以老用户看上去没有任何变化，但现在可以调了。
    fun cardScrim(target: String): Int = sp.getInt("cardscrim_" + target, 35)

    fun setCardScrim(target: String, v: Int) {
        sp.edit().putInt("cardscrim_" + target, v).apply()
    }

    // ===== 黑洞配色（5 个语义槽，定义见 Palette）=====
    fun bhColor(key: String): Int = sp.getInt(key, Palette.defaultOf(key))

    fun setBhColor(key: String, color: Int) {
        sp.edit().putInt(key, color).apply()
    }

    fun applyBhPreset(p: Palette.Preset) {
        val ed = sp.edit()
        Palette.SLOTS.forEach { d ->
            p.colors[d.key]?.let { ed.putInt(d.key, it) }
        }
        ed.apply()
    }

    // ===== 「上次离开这篇笔记之前的样子」=====
    // 用来让**撤销能跨进出**：撤销栈是页面的内存，退出就没了；
    // 所以离开时把"打开时的样子"留一份，下次进来塞进撤销栈的栈底。
    fun prevNoteContent(id: Long): String? = sp.getString("prev_c_$id", null)
    fun prevNoteTitle(id: Long): String? = sp.getString("prev_t_$id", null)

    fun setPrevNote(id: Long, title: String?, content: String?) {
        val ed = sp.edit()
        if (title == null || content == null) {
            ed.remove("prev_c_$id")
            ed.remove("prev_t_$id")
        } else {
            ed.putString("prev_c_$id", content)
            ed.putString("prev_t_$id", title)
        }
        ed.apply()
    }

    // ===== 首页分页 =====
    fun currentPage(): Long = sp.getLong("cur_page", 1L)

    fun setCurrentPage(v: Long) {
        sp.edit().putLong("cur_page", v).apply()
    }

    // ===== 64 套配色主题 =====
    fun themeId(): String = sp.getString("theme_id", "") ?: ""

    fun setThemePalette(id: String, bg: Int, card: Int, accent: Int, ink: Int, sub: Int, line: Int, panel: Int) {
        sp.edit()
            .putString("theme_id", id)
            .putInt("theme_bg", bg)
            .putInt("theme_card", card)
            .putInt("theme_accent", accent)
            .putInt("theme_ink", ink)
            .putInt("theme_sub", sub)
            .putInt("theme_line", line)
            .putInt("theme_panel", panel)
            .apply()
    }

    fun setThemeExtraColors(colors: Map<String, Int>) {
        val ed = sp.edit()
        for ((k, v) in colors) ed.putInt("theme_$k", v)
        ed.apply()
    }

    fun clearTheme() {
        sp.edit()
            .remove("theme_id").remove("theme_bg").remove("theme_card")
            .remove("theme_accent").remove("theme_ink").remove("theme_sub")
            .remove("theme_line").remove("theme_panel")
            .remove("theme_panelText").remove("theme_panelSub")
            .remove("theme_barBg").remove("theme_barText").apply()
    }

    private fun themeActive(): Boolean = themeId().isNotEmpty()

    /** 读取当前 64 主题的语义色（无主题时用 fallback）。 */
    fun themeColor(key: String, fallback: Int): Int {
        if (!themeActive()) return fallback
        return sp.getInt("theme_" + key, fallback)
    }

    private fun baseColor(target: String): Int {
        if (themeActive()) return sp.getInt("theme_bg", 0xFFEFF3EA.toInt())
        // 笔记默认纸色保持用户确认的冷白 #F4F6F9（不改笔记纸张）；页面默认底改用茶文化·竹青 #EFF3EA。
        return if (target == "note") 0xFFF4F6F9.toInt() else 0xFFEFF3EA.toInt()
    }

    private fun gradientOf(idx: Int, target: String): GradientDrawable {
        val d = GradientDrawable()
        when (idx) {
            1 -> d.setColor(0xFFFBF8F0.toInt())
            2 -> {
                d.colors = intArrayOf(0xFFFDF4D8.toInt(), 0xFFF7E9BA.toInt())
                d.orientation = GradientDrawable.Orientation.TL_BR
            }
            3 -> {
                d.colors = intArrayOf(0xFFEAF2F6.toInt(), 0xFFD9E7EF.toInt())
                d.orientation = GradientDrawable.Orientation.TL_BR
            }
            4 -> {
                d.colors = intArrayOf(0xFFF6EEDC.toInt(), 0xFFE9D9B8.toInt())
                d.orientation = GradientDrawable.Orientation.TL_BR
            }
            5 -> d.setColor(0xFFD6ECF0.toInt())
            6 -> d.setColor(0xFFEFF3EA.toInt())
            7 -> d.setColor(0xFFC7F2F9.toInt())
            8 -> d.setColor(0xFFDBF9E9.toInt())
            9 -> d.setColor(0xFFF4F6F9.toInt())
            else -> d.setColor(baseColor(target))
        }
        return d
    }

    fun presetDrawable(idx: Int, target: String): GradientDrawable = gradientOf(idx, target)

    fun boxDrawable(
        idx: Int,
        sel: Boolean,
        density: Float,
        target: String = "page",
        lineColor: Int = 0xFFC5D1BC.toInt(),
        accentColor: Int = 0xFF789262.toInt()
    ): GradientDrawable {
        val d = gradientOf(idx, target)
        d.cornerRadius = 16 * density
        val w = if (sel) (2.5f * density).toInt() else (1 * density).toInt()
        d.setStroke(w, if (sel) accentColor else lineColor)
        return d
    }

    /**
     * 解码图片。采样时保证结果长边尽量 >= maxDim（旧的 2 倍幂上取整会把 1440x3200 直接压到 180x400）。
     * 默认 4096：覆盖本机 1440x3200 屏幕与常见手机原图，不主动丢分辨率。
     */
    private val decodeCache = object : LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 2
    }

    fun decode(path: String, maxDim: Int = 4096): Bitmap? {
        val f = File(path)
        if (!f.exists()) return null
        val cacheKey = "$path|$maxDim|${f.length()}|${f.lastModified()}"
        synchronized(decodeCache) { decodeCache[cacheKey]?.let { return it } }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        val longSide = maxOf(o.outWidth, o.outHeight)
        var s = 1
        while (s < 64 && longSide / s > maxDim) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        val bmp = BitmapFactory.decodeFile(path, o2)
        if (bmp != null) {
            synchronized(decodeCache) { decodeCache[cacheKey] = bmp }
        }
        return bmp
    }

    /** 正文插图用：按实际显示宽度解码，先尽量保留 ≥ 需要宽度的像素，再缩到需要的宽度 */
    fun decodeToWidth(path: String, reqW: Int): Bitmap? {
        if (reqW <= 0) return decode(path)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var s = 1
        while (s < 64 && o.outWidth / (s * 2) >= reqW) s *= 2
        val b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        if (b.width <= reqW) return b
        val h = (b.height.toLong() * reqW / b.width).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(b, reqW, h, true)
        if (scaled !== b) b.recycle()
        return scaled
    }

    /**
     * 笔记卡片缩略图：按卡片长宽比取景（cropX/cropY 0..100）直接从原图区域解码，
     * 再最多缩到 maxOutW，避免先整张缩成 180px 宽再放大。
     */
    fun decodeCardWall(
        c: Context,
        wall: String,
        custom: File?,
        cropX: Int,
        cropY: Int,
        targetAspect: Float,
        maxOutW: Int = 1600
    ): Bitmap? {
        val aspect = targetAspect.coerceAtLeast(0.01f)
        val oi = openIndex(wall)
        var dec: android.graphics.BitmapRegionDecoder? = null
        var stream: java.io.InputStream? = null
        try {
            when {
                wall == "custom" && custom != null && custom.exists() -> {
                    dec = android.graphics.BitmapRegionDecoder.newInstance(custom.absolutePath, false)
                }
                oi >= 0 -> {
                    stream = c.assets.open(assetPath(oi))
                    dec = android.graphics.BitmapRegionDecoder.newInstance(stream, false)
                }
            }
            if (dec != null) {
                val sw = dec.width
                val sh = dec.height
                if (sw > 0 && sh > 0) {
                    val srcAspect = sw.toFloat() / sh
                    var cw: Int
                    var ch: Int
                    if (srcAspect > aspect) {
                        ch = sh
                        cw = (sh * aspect).toInt().coerceIn(1, sw)
                    } else {
                        cw = sw
                        ch = (sw / aspect).toInt().coerceIn(1, sh)
                    }
                    val left = ((sw - cw) * (cropX.coerceIn(0, 100) / 100f))
                        .toInt().coerceIn(0, sw - cw)
                    val top = ((sh - ch) * (cropY.coerceIn(0, 100) / 100f))
                        .toInt().coerceIn(0, sh - ch)
                    val raw = dec.decodeRegion(
                        android.graphics.Rect(left, top, left + cw, top + ch),
                        BitmapFactory.Options()
                    )
                    if (raw != null) {
                        val ow = minOf(cw, maxOutW).coerceAtLeast(1)
                        val oh = (ow / aspect).toInt().coerceAtLeast(1)
                        if (ow < raw.width || oh < raw.height) {
                            val scaled = Bitmap.createScaledBitmap(raw, ow, oh, true)
                            if (scaled !== raw) raw.recycle()
                            return scaled
                        }
                        return raw
                    }
                }
            }
        } catch (_: Throwable) {
            // 某些格式 region decoder 不支持 → 走下面完整解码再裁
        } finally {
            try {
                dec?.recycle()
            } catch (_: Throwable) {
            }
            try {
                stream?.close()
            } catch (_: Throwable) {
            }
        }
        // 兜底：完整解码后按同一套取景逻辑裁
        val full = when {
            wall == "custom" && custom != null && custom.exists() -> decode(custom.absolutePath)
            oi >= 0 -> assetBitmap(c, oi, 0)
            else -> null
        } ?: return null
        val sw = full.width
        val sh = full.height
        if (sw <= 0 || sh <= 0) return null
        var cw: Int
        var ch: Int
        val srcAspect = sw.toFloat() / sh
        if (srcAspect > aspect) {
            ch = sh
            cw = (sh * aspect).toInt().coerceIn(1, sw)
        } else {
            cw = sw
            ch = (sw / aspect).toInt().coerceIn(1, sh)
        }
        val left = ((sw - cw) * (cropX.coerceIn(0, 100) / 100f)).toInt().coerceIn(0, sw - cw)
        val top = ((sh - ch) * (cropY.coerceIn(0, 100) / 100f)).toInt().coerceIn(0, sh - ch)
        val crop = Bitmap.createBitmap(full, left, top, cw, ch)
        if (crop !== full) full.recycle()
        val ow = minOf(cw, maxOutW).coerceAtLeast(1)
        val oh = (ow / aspect).toInt().coerceAtLeast(1)
        return if (ow < crop.width || oh < crop.height) {
            val scaled = Bitmap.createScaledBitmap(crop, ow, oh, true)
            if (scaled !== crop) crop.recycle()
            scaled
        } else crop
    }

    /** 给「窗口背景」用的合成壁纸（壁纸 + 遮罩），键盘弹出也不会跟着缩放 */
    fun windowDrawable(c: Context, target: String): Drawable {
        val w = wall(target)
        val f = customFile(c, target)
        val oi = openIndex(w)
        val base: Drawable = if (w == "custom" && f.exists()) {
            val bmp = decode(f.absolutePath)
            if (bmp != null) {
                WallDrawable(bmp)
            } else {
                presetDrawable(w.toIntOrNull() ?: 0, target)
            }
        } else if (oi >= 0) {
            val bmp = assetBitmap(c, oi)
            if (bmp != null) WallDrawable(bmp) else presetDrawable(w.toIntOrNull() ?: 0, target)
        } else {
            presetDrawable(w.toIntOrNull() ?: 0, target)
        }
        val scrimLayer = ColorDrawable(baseColor(target))
        scrimLayer.alpha = scrim(target) * 255 / 100
        return LayerDrawable(arrayOf(base, scrimLayer))
    }

    /**
     * 状态栏不再用主题里那块固定米黄：透明状态栏 + 窗口背景 = 当前页面的壁纸。
     * 这样换任何壁纸/自定义图片，状态栏都会跟着铺满。
     */
    fun applyStatusBar(activity: android.app.Activity, target: String) {
        try {
            activity.window.statusBarColor = android.graphics.Color.TRANSPARENT
            Themes.applyTransparentNav(activity)
            activity.window.setBackgroundDrawable(windowDrawable(activity, target))
        } catch (t: Throwable) {
            Logs.e("Settings", t, "状态栏跟随壁纸失败")
        }
    }

    /**
     * 已有「全屏 bgImage」的页面（首页 / 文件夹页）专用：
     * 状态栏用**纯纸色**，不再把同一张壁纸铺到 window 背景上。
     *
     * 旧实现 window 背景 = 壁纸，页面里又有一张 bgImage = 壁纸；两层的
     * centerCrop 基准不同（一个含状态栏、一个不含），于是同一张龙娘图会被
     * 画两遍、错开一个状态栏高度 —— 看起来就是“4 个龙角”的重影。
     *
     * 这里让壁纸只由 bgImage 画一次；状态栏是干净的纸色。
     * 设置页没有 bgImage，仍用 [applyStatusBar] 的壁纸背景。
     */
    fun applyStatusBarFlat(activity: android.app.Activity, target: String) {
        try {
            activity.window.statusBarColor = android.graphics.Color.TRANSPARENT
            Themes.applyTransparentNav(activity)
            activity.window.setBackgroundDrawable(ColorDrawable(baseColor(target)))
        } catch (t: Throwable) {
            Logs.e("Settings", t, "状态栏改纯色失败")
        }
    }

    fun applyLook(c: Context, target: String, image: ImageView, base: View, scrimView: View) {
        val w = wall(target)
        val f = customFile(c, target)
        val oi = openIndex(w)
        if (w == "custom" && f.exists()) {
            image.visibility = View.VISIBLE
            image.setImageBitmap(decode(f.absolutePath))
            base.background = ColorDrawable(baseColor(target))
        } else if (oi >= 0 && assetBitmap(c, oi) != null) {
            image.visibility = View.VISIBLE
            image.setImageBitmap(assetBitmap(c, oi))
            base.background = ColorDrawable(baseColor(target))
        } else {
            image.visibility = View.GONE
            image.setImageDrawable(null)
            base.background = presetDrawable(w.toIntOrNull() ?: 0, target)
        }
        scrimView.setBackgroundColor(baseColor(target))
        scrimView.alpha = scrim(target) / 100f
    }

    /** 恢复默认主题/界面时清理壁纸：首页所有页壁纸、设置页壁纸模式、底部面板壁纸。 */
    fun resetWallpapers(ctx: Context) {
        try {
            val targets = LinkedHashSet<String>()
            targets.add("page")
            for (k in sp.all.keys) {
                if (k == "wall_page" || k.startsWith("wall_page:")) targets.add(k.removePrefix("wall_"))
            }
            for (t in targets) {
                setWall(t, "none")
                try { customFile(ctx, t).delete() } catch (_: Throwable) {}
            }
            val ed = sp.edit()
            for (k in sp.all.keys) {
                if (k.startsWith("wall_pan_pos") || k.startsWith("wall_pan_explicit_")) ed.remove(k)
            }
            ed.apply()
            setSettingsWallMode("theme")
            try { settingsWallFile(ctx).delete() } catch (_: Throwable) {}
            try { panelWallpaperFile(ctx).delete() } catch (_: Throwable) {}
        } catch (_: Throwable) {
        }
    }

    /** 恢复默认界面时清掉旧版布局方案列表与当前方案。 */
    fun resetUiLayoutProfiles() {
        sp.edit().remove("ui_layout_profile").remove("ui_layout_profiles").apply()
    }

}
