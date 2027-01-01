package com.sideroca.shinian


/** 设置项搜索索引：标题 + 关键词 + 本页滚动目标或子页面。 */
data class SettingsSearchEntry(
    val title: String,
    val category: String,
    val keywords: String,
    val scrollText: String? = null,
    val activityClass: Class<*>? = null
)

object SettingsSearchIndex {
    fun entries(): List<SettingsSearchEntry> = listOf(
        SettingsSearchEntry("壁纸 / 背景", "外观", "壁纸 背景 图片 相册 动态图 GIF 视频 自定义壁纸 取景 wall wallpaper", scrollText = "相册"),
        SettingsSearchEntry("遮罩", "外观", "遮罩 蒙层 暗度 scrim", scrollText = "遮罩"),
        SettingsSearchEntry("卡片浓度", "外观", "卡片浓度 卡片透明度 卡片不透明度 卡片 浓度 透明 opacity", scrollText = "卡片浓度"),
        SettingsSearchEntry("壁纸边缘平移 / 滑条停留时间", "外观", "壁纸平移 平移速度 滑条停留 自动隐藏 声音按钮停留 边缘触发 长按时间", scrollText = "壁纸边缘平移"),
        SettingsSearchEntry("首页氛围音乐", "外观", "氛围音乐 首页音乐 背景音乐 音乐 声音 音量 ambient", scrollText = "首页氛围音乐"),
        SettingsSearchEntry("操作面板壁纸", "外观", "操作面板壁纸 面板背景 按钮面板壁纸 底部面板壁纸 panel wallpaper", scrollText = "操作面板壁纸"),
        SettingsSearchEntry("设置页背景 / 设置页壁纸", "外观", "设置页背景 设置页壁纸 跟随首页 自定义壁纸 settings wallpaper", scrollText = "设置页背景"),
        SettingsSearchEntry("首页声音按钮连线", "外观", "声音连线 拖拽连线 银线 连线 图片 自定义图片 线宽 粗细 光晕 参数 JSON 快捷连线", scrollText = "首页声音按钮连线"),
        SettingsSearchEntry("配色主题 · 64 套", "主题", "配色 主题 64套 颜色 皮肤 palette theme", activityClass = ThemeActivity::class.java),
        SettingsSearchEntry("主题混搭 · 色槽 / 按钮图片", "主题", "主题混搭 色槽 按钮图片 控件 覆盖 颜色 皮肤", activityClass = ThemeMixActivity::class.java),
        SettingsSearchEntry("色槽覆盖", "主题", "色槽 颜色 覆盖 主题色 6 11 个语义色", activityClass = ThemeMixActivity::class.java),
        SettingsSearchEntry("音频条配色", "主题", "音频条 语音条 音频 配色 底色 边框 播放钮 文字 进度 颜色 audio bar", activityClass = ThemeMixActivity::class.java),
        SettingsSearchEntry("工具按钮图片", "主题", "按钮图片 控件图片 底部工具 自定义按钮", activityClass = ThemeMixActivity::class.java),
        SettingsSearchEntry("文件夹按钮 · 形状 / 大小 / 颜色", "外观", "文件夹按钮 文件夹 形状 大小 颜色 folder shape", activityClass = ButtonStyleActivity::class.java),
        SettingsSearchEntry("自定义外观", "外观", "自定义外观 光标 音效 黑洞 卡片翻转 翻面 惯性 视频 声音 热区 行距 媒体上下距离", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("正文字体", "字体", "正文字体 字体 字体选择 文楷 行书 小薇 宋体 serif sans", scrollText = "正文字体"),
        SettingsSearchEntry("笔记默认字号", "字体", "默认字号 字号 字体大小 font size", scrollText = "笔记默认字号"),
        SettingsSearchEntry("正文笔画粗细", "字体", "笔画 粗细 描边 正文描边 stroke", scrollText = "正文笔画粗细"),
        SettingsSearchEntry("备份与恢复", "数据", "备份 恢复 导入 导出 快照 backup", scrollText = "备份与恢复"),
        SettingsSearchEntry("回收站", "数据", "回收站 恢复删除 已删除 清空回收站 trash", activityClass = TrashActivity::class.java),
        SettingsSearchEntry("运行日志 · 复制给 AI", "数据", "运行日志 日志 崩溃 log", activityClass = LogActivity::class.java),
        SettingsSearchEntry("界面文字 / 卡片结构总入口", "界面", "界面文字 按钮文字 卡片结构 PageSpec 自定义 编辑 总入口", activityClass = com.sideroca.shinian.ui.UiPageSpecEditorActivity::class.java),
        SettingsSearchEntry("自定义模式 · 自由 UI 编辑", "界面", "自定义模式 狙击镜 自由UI 编辑 悬浮球", scrollText = "自定义模式"),
        SettingsSearchEntry("布局方案", "界面", "布局方案 布局 profile", scrollText = "布局方案"),
        SettingsSearchEntry("界面自定义数据 · 复制 / 导入 JSON", "界面", "界面自定义数据 JSON 导入 导出 ui edit", scrollText = "界面自定义数据"),
        SettingsSearchEntry("清空全部界面自定义", "界面", "清空 重置 界面自定义", scrollText = "清空全部界面自定义"),
        SettingsSearchEntry("实验室", "实验", "实验室 实验 原型 版式预览 发光 可读性 试验田 ∞盒子 M14 黑洞视频", activityClass = LabActivity::class.java),
        SettingsSearchEntry("版式预览 · 曲面实验", "实验", "版式预览 曲面 实验 layout preview", activityClass = LayoutPreviewActivity::class.java),
        SettingsSearchEntry("发光实验室", "实验", "发光 实验室 正文效果 glow", activityClass = GlowLabActivity::class.java),
        SettingsSearchEntry("可读性实验室", "实验", "可读性 壁纸文字 自适应 readability", activityClass = ReadabilityLabActivity::class.java),
        SettingsSearchEntry("试验田 · 物理实验", "实验", "试验田 物理 实验", activityClass = ExperimentActivity::class.java),

        // 自定义外观子页内的重点设置（打开页面后自动滚动高亮匹配项）
        SettingsSearchEntry("卡片翻转 / 翻面", "自定义外观", "卡片翻转 翻面 3D 翻转 惯性", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("光标 / 光标样式", "自定义外观", "光标 光标样式 光标形状 光标图片 系统默认 火把 自定义光标 导入光标 光标高度 闪烁", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("选区手柄", "自定义外观", "选区手柄 手柄 选区 拖动手柄 选择手柄 selection handle 圆点 竖条 水滴 导入图片", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("文本删除特效", "自定义外观", "文本删除特效 删除燃烧特效 燃烧 燃烧特效 火焰 冷焰 赤焰 自定义贴图 删除特效 时长 视频 图片 折叠 公式", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("音效", "自定义外观", "音效 点击音 声音效果", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("黑洞", "自定义外观", "黑洞 颜色 大小 位置 隐身 吞噬 吸积盘", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("全屏旋转按钮", "自定义外观", "全屏 媒体 视频 图片 动态图 横屏 竖屏 旋转 按钮 透明度 自定义图片 导入图片", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("视频声音热区", "自定义外观", "视频 声音 热区 隐形 角落 透明度 图标 自定义图标 停留时间 自动隐藏 常驻 1.2秒", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("视频同时播放上限", "自定义外观", "同时播放 视频 上限 数量 4", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("视频同时有声上限", "自定义外观", "同时有声 声音上限 静音 抢占", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("首页声音图标", "自定义外观", "首页 声音 图标 A4 m2 m3 自定义 动图", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("底部操作栏位置", "自定义外观", "操作栏 底栏 底部 边距 位置", activityClass = CustomStyleActivity::class.java),
        SettingsSearchEntry("正文排版 · 行距 / 媒体上下距离", "自定义外观", "行距 媒体上下距离 正文排版 文字间距", activityClass = CustomStyleActivity::class.java)
    )

    private data class PinyinHay(val compact: String, val initials: String, val syllables: String)

    private val pinyinCache = HashMap<String, PinyinHay>()

    @Suppress("NewApi")
    private fun pinyinOf(text: String): PinyinHay {
        synchronized(pinyinCache) { pinyinCache[text]?.let { return it } }
        var out = PinyinHay("", "", "")
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val tr = android.icu.text.Transliterator.getInstance("Han-Latin")
                val raw = tr.transliterate(text)
                val normalized = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
                    .replace(Regex("\\p{M}+"), "")
                    .lowercase()
                val syll = normalized.replace(Regex("[^a-z0-9]+"), " ").trim()
                val compact = syll.replace(" ", "")
                val initials = syll.split(" ").filter { it.isNotEmpty() }.joinToString("") { it.first().toString() }
                out = PinyinHay(compact, initials, syll)
            }
        } catch (_: Throwable) {}
        synchronized(pinyinCache) { pinyinCache[text] = out }
        return out
    }

    fun search(query: String): List<SettingsSearchEntry> {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        return entries().mapNotNull { e ->
            val hay = (e.title + " " + e.category + " " + e.keywords).lowercase()
            val py = if (tokens.any { it.any { c -> c in 'a'..'z' } }) pinyinOf(hay) else PinyinHay("", "", "")
            val matched = tokens.all { t ->
                hay.contains(t) || py.compact.contains(t) ||
                    py.initials.contains(t) || py.syllables.contains(t)
            }
            if (matched) {
                // 标题命中 / 拼音标题命中优先
                val titleLower = e.title.lowercase()
                val titlePy = if (tokens.any { it.any { c -> c in 'a'..'z' } }) pinyinOf(titleLower) else PinyinHay("", "", "")
                val score = if (titleLower.contains(tokens.first()) ||
                    titlePy.compact.contains(tokens.first()) ||
                    titlePy.initials.contains(tokens.first())
                ) 0 else 1
                score to e
            } else null
        }.sortedWith(compareBy({ it.first }, { it.second.title })).map { it.second }
    }
}
