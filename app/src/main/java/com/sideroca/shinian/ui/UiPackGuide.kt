package com.sideroca.shinian.ui

import android.content.Context

/** 内置「UI 数据包说明」：设置项/编辑器里可以展示、也可导出给 AI 助手照着写参数。 */
object UiPackGuide {
    fun text(ctx: Context, page: String): String {
        val controls = UiControlRuntime.descriptors(ctx, page)
        val sb = StringBuilder()
        sb.appendLine("拾念 · 自定义主题 / UI 数据包说明")
        sb.appendLine("适用于页面：$page")
        sb.appendLine()
        sb.appendLine("一、你可以给 AI 助手什么")
        sb.appendLine("1) C 入口点「一键导出全部页面 AI 数据包（.zip）」：一次导出所有页面（不用逐页导出）——catalog_all.json（全页面控件目录/默认与当前页面结构/动作 + 顶层 packSchema）、guide.md（全页面说明）、palettes.json（64 套基础配色）、manifest.json（当前整套 UiPack 数据）以及所有引用素材。")
        sb.appendLine("2) 备用：在 C 入口单独导出当前页 catalog_${page}.json（控件 id / 中文名 / 短码 / 默认动作 + packSchema）。")
        sb.appendLine("3) 或直接把下面的数据包格式发给 AI 助手")
        sb.appendLine("4) AI 输出纯 JSON（pack.json）或 zip 即可导回；导入前会显示预览，应用前自动备份。")
        sb.appendLine()
        sb.appendLine("二、pack.json 格式（导入后立即生效，不用重新打包）")
        sb.appendLine("""{
  "formatVersion": 1,
  "name": "我的主题",
  "baseThemeId": "",
  "pages": {
    "look": {
      "pageId": "look", "title": "外观", "version": 1,
      "root": { "type": "Column", "children": [
        { "type": "Section", "title": "背景与声音", "collapsible": true, "defaultOpen": true,
          "children": [ { "type": "NativeSlot", "slotId": "look.lookbar" } ] },
        { "type": "Tabs", "tabs": [
          { "id": "theme", "label": "主题", "children": [
            { "type": "ActionRef", "label": "配色主题", "actionId": "look.theme" }
          ] }
        ] }
      ] }
    }
  },
  "overrides": {
    "home.search": {
      "controlId": "home.search",
      "removed": false,
      "hidden": false,
      "actionId": "",
      "zIndex": 0,
      "visual": {
        "normalImage": "", "pressedImage": "", "selectedImage": "", "disabledImage": "",
        "fit": "FIT_CENTER", "alpha": 1.0,
        "scaleX": 1.0, "scaleY": 1.0, "rotationDeg": 0.0,
        "offsetX": 0.0, "offsetY": 0.0,
        "tintColor": "", "fillColor": "", "visible": true, "effectJson": ""
      },
      "hit": {
        "kind": "RECT", "x": 0, "y": 0, "width": 0, "height": 0,
        "rotationDeg": 0, "enabled": true, "points": []
      }
    }
  }
}""")
        sb.appendLine()
        sb.appendLine("三、页面层级 pages（AI 可不打包重排 UI 层级）")
        sb.appendLine("- 节点类型：Column/Row/Grid/Card/Section/Tabs/Text/Slider/Switch/SearchField/InputField/ChoiceList/Condition/Stack/Free/Styled/ActionRef/ControlRef/NativeSlot/Repeat/Spacer/Divider")
        sb.appendLine("- 容器节点 Column/Row/Grid/Card/Section/Tabs/Stack/Free/Condition/Repeat 也支持 controlId 与 hidden（写进 JSON 即可被 overrides 改外观/隐藏/命中/拆掉；hidden=true 静态隐藏不占位）")
        sb.appendLine("- 导入补丁：pack.json 默认按字段级增量合并导入；带 patchVersion/removeOverrides/removePages 等的差分补丁走 UiPackPatch.applyTo（可删条目/回滚）；应用前自动备份")
        sb.appendLine("- Slider 可带 valueScale/valueDecimals（只影响显示，如加粗 28 显示 0.28；存储/动作仍是原整数）")
        sb.appendLine("- InputField：{label,value,hint,singleLine,actionId,controlId}；ChoiceList：{label,items[],selectedIndex,actionId,controlId}（点击回传 index/item）")
        sb.appendLine("- Text 可带可选 controlId；Styled 可带可选 controlId：有值时渲染层打 tag，可按 UiPack.overrides 改文字样式/外形/可见性/命中区")
        sb.appendLine("- ActionRef style 新增 pill（气泡胶囊按钮，内容宽度）/ dangerEntry（红色文字入口）；旧 entry/button/primary/danger/card 不变")
        sb.appendLine("- Text/ActionRef 可带 textStyle：fontFamily/fontSizeSp/fontWeight/italic/skewXDeg/textColor/letterSpacing/lineSpacingMult/lineSpacingAddDp/gravity/maxLines/ellipsize")
        sb.appendLine("- Styled 外壳节点可包任意子树并加 shapeStyle：fillColor/imagePath/imageFit/gradientStartColor/gradientEndColor/gradientAngleDeg/cornerRadiusDp/cornerRadiiDp/strokeColor/strokeWidthDp/elevationDp/paddingDp/paddingHorizontalDp/paddingVerticalDp/alpha/visible")
        sb.appendLine("- Styled 还可写布局约束：weight（在 Column/Row/Grid 父容器中占权重）、widthDp、heightDp；在 Stack/Free 父容器中可用 xDp/yDp 绝对定位，或用 anchorX/anchorY 百分比锚点（0=左/上，0.5=居中，1=右/下）")
        sb.appendLine("- Styled 可写 videoPath/videoLoop/videoMuted：PageSpec 内用 TextureView+MediaPlayer 播放短循环视频背景（静音默认；非硬限制，文件过大/过多会卡；生命周期离开页面释放）")
        sb.appendLine("- Styled 可写 spriteSheet：{image,columns,rows,frameCount,fps,loop,startFrame,endFrame}，作为节点背景逐帧动画播放")
        sb.appendLine("- Styled / visual 可写 lottie：{path,loop,autoPlay,speed}；本地 Lottie JSON（不带远程 URL/脚本），作为背景动画播放；已登记控件用 visual.lottie")
        sb.appendLine("- 音频 audio：{click:\"audio/clicks/click.ogg\", click.tap:\"audio/clicks/tap.ogg\", click.cursor:\"audio/clicks/cursor.ogg\", \"click.page.home\":\"...\", \"click.action.<actionId>\":\"...\", \"click.control.<controlId>\":\"...\", delete:\"audio/delete.mp3\", ambient:\"audio/ambient.mp3\"}；点击类音效放 audio/clicks/ 下，其它放 audio/ 下；导入预览询问是否应用（click/click.tap/click.cursor=全局/空白/光标点击音，delete=删除燃烧音效，ambient=当前首页氛围音乐）。")
        sb.appendLine("- 统一主题层 theme：{paletteId:\"song\", colors:{bg,card,accent,text,subText,panelBg,panelText,panelSub,barBg,barText,cardStroke}, shapes:{cardRadius,btnRadius,elev}, effects:{solidBtn}, fontFamily, noteFontSizeSp, bodyStrokePct, audioBar:{bg,border,play,text,progress}}；导入预览可勾选同时应用主题配色/色槽。")
        sb.appendLine("- 音频条配色 theme.audioBar：bg=底色 / border=边框 / play=播放钮 / text=文字 / progress=进度；每项可写 accent（跟随主题强调色）/ paper（跟随页面纸张）/ text（跟随文字色）/ #RRGGBB / #AARRGGBB 显式颜色；缺省 bg/border/play/progress=accent、text=text，与旧视觉逐值一致（不写该字段=旧数据零变化）。")
        sb.appendLine("- 批量涂装 batch：[{targets:\"*\"或\"home.*\"或controlId, exclude:\"home.search\", image:\"images/oil.png\", fit:\"TILE\", backgroundOnly:true, tintColor, fillColor, alpha}]；只作用在没有显式 override 的控件，显式 override 优先。")
        sb.appendLine("- 设置页顶部标题/搜索是宿主固定 chrome（SettingsPageSpec.meta.hostChrome 标记）；PageSpec 管设置页主体层级。")
        sb.appendLine("- 结构编辑器：自定义主题 → 页面结构编辑器（重排分组/折叠/顶层标签页/JSON/校验/布局预览）")
        sb.appendLine("- Section 可折叠：collapsible/defaultOpen；Tabs 标签页：tabs[{id,label,children}]")
        sb.appendLine("- ActionRef：label + actionId + optional style(entry/button/primary/danger)；已有动作才可调用")
        sb.appendLine("- NativeSlot：复杂原生区域插槽（现默认只剩 look.lookbar；旧 UiPack 仍写 look.settings_bg/look.wall_pan/look.home_ambient/look.audio_link/look.font/look.size/look.stroke 时宿主保留原生兜底）")
        sb.appendLine("- ControlRef：引用已登记 controlId；Repeat：动态列表模板；未知节点会被安全降级为空容器")
        sb.appendLine("- 设置页背景区已 PageSpec 化，稳定 controlId：look.settings_bg.title / .follow / .custom / .choose / .status / .clear / .panel_title / .panel_choose / .panel_clear / .surface；另有 look.wall_pan / look.home_ambient / look.audio_link")
        sb.appendLine("- 设置页可用动作 id：" + SettingsPageSpec.actionIds.joinToString(", "))
        sb.appendLine("- 当前会读取 UiPack.pages 的页面：look / lab / custom_home / theme_mix / card.paper / card.font_size / card.bold / card.italic / card.alpha / card.quote / card.para_gap / card.strike / card.shadow / card.underline / card.size_down / card.size_up / card.divider / card.indent / card.note.font / card.char_spacing / card.glyph_defaults / card.media.resize / card.fold_style / card.cleanup / card.note.appearance / card.note.cover_video / card.note.ambient / card.region_hint / card.note.form / card.home.cover / card.home.card_menu / card.custom_mode.ball / card.note.audio / card.param.*；未写时继续用内置默认 PageSpec；首页/笔记目前仍走 overrides，不吃 PageSpec 层级。")
        sb.appendLine("- 旧 UiPack.pages.look 兼容：加载时若发现 NativeSlot(\"look.lookbar\" / \"look.settings_bg\" / \"look.wall_pan\" / \"look.home_ambient\" / \"look.audio_link\") 会原地替换成新 PageSpec 节点（look.lookbar → Styled 外壳 look.lookbar + 内部 look.lookbar.view），其余节点/顺序保留")
        sb.appendLine("- 设置页稳定 controlId：look.section.bg/theme/data/custom、look.lookbar（外壳）+ look.lookbar.*（壁纸预设/相册/遮罩/文字透明/卡片浓度/卡片蒙层/取景/封面）、look.chrome.title/done/search、look.settings_bg.*；均可用 overrides 改样式/隐藏/命中")
        sb.appendLine("- 设置页参数弹窗 body 已 PageSpec 化：dialog.look.home_ambient / dialog.look.audio_link / dialog.look.pan_speed（仅 preview 自定义视图仍是 NativeSlot）；旧覆盖含 NativeSlot body 时走原生兜底")
        sb.appendLine("- 参数卡 PageSpec（#11）：完整 PageSpec 卡片 card.paper/font_size/bold/italic/alpha/quote/para_gap/strike/shadow/underline/size_down/size_up/divider/indent；复杂旧卡用 pageId card.* + <pageId>.content 稳定 controlId + NativeSlot 外壳（UiCardSpecs.nativeShell/UiCardHost.showNativeCard）；card.media 两页卡保留 showTwoPageCard 并已有 card.media.tab/page 稳定 controlId。")
        sb.appendLine("- 动效：pages.<页>.enterMotion = {type:fade/slideUp/slideDown/scale/fadeScale/rotate/spring/none, durationMs, delayMs, easing, fromAlpha/toAlpha, fromScale/toScale, fromX/toX, fromY/toY, fromRotation/toRotation}；")
        sb.appendLine("- 转场：pages.<页>.transition = {type:none/fade/zoom/sharedElement/camera, durationMs, easing, sourceControlId, targetControlId, motion:{...}}；只允许已注册类型和参数，不执行代码。")
        sb.appendLine()
        sb.appendLine("四、字段说明")
        sb.appendLine("- controlId：下面列出的稳定 id；override 的 key 也用 controlId")
        sb.appendLine("- visual.fit：FIT_CENTER（不裁剪保持原形）/ STRETCH / TILE / NINE_PATCH")
        sb.appendLine("- visual.fillColor / tintColor：颜色可写 #RRGGBB 或 #AARRGGBB")
        sb.appendLine("- visual.effectJson：{\"alpha\":0.8,\"elevationDp\":4,\"textColor\":\"#RRGGBB\",\"textShadowColor\":\"#AA000000\",\"textShadowRadiusDp\":6,\"textShadowDx\":1.5,\"textShadowDy\":2,\"glowColor\":\"#FFFFCC00\",\"glowRadiusDp\":8}；文字阴影/发光映射到 TextView，描边/渐变优先 shapeStyle，其他文字样式用 textStyle")
        sb.appendLine("- visual.textStyle（已登记控件）：同 PageSpec textStyle；对 ActionRef/容器控件会作用到其内部文字子视图；visual.shapeStyle（已登记控件）：fillColor/gradient/cornerRadiusDp/cornerRadiiDp/strokeColor/strokeWidthDp/elevationDp")
        sb.appendLine("- 新输入文字默认样式状态机：Text 节点/卡片可调 Settings.defaultTextFontScale/defaultTextAlpha/defaultTextBold/defaultTextItalic/defaultTextUnderline(+Color/OffsetEm/WidthEm)/defaultTextStrike/defaultTextShadow/defaultTextQuoteIndent/defaultTextParaGapPx/defaultTextColor（null=继承光标处，非 null=新文字覆盖；重启保留）")
        sb.appendLine("- visual.backgroundOnly=true：图片仅作背景纹理，保留原文字/图标（用于批量油漆/纹理）；默认 false=图片替换整个按钮皮肤")
        sb.appendLine("- **增量补丁**：overrides 的 visual/hit/removed/hidden/zIndex/actionId/clickSound 都是增量补丁——只写要改的字段，未写字段跟随控件默认基线（App 默认皮肤升级能进入旧页面）；只改点击音/动作不会再写出一整份 visual/hit 快照；旧版整份快照 JSON 导入时自动迁移（等于旧默认值的字段会丢弃）")
        sb.appendLine("- zIndex：命中优先级（高→低）+ **绘制层叠顺序**（Android View Z / translationZ，同层兄弟间生效，不改布局位置）")
        sb.appendLine("- hit：真实命中区，独立于外观；坐标=**控件本地坐标**（原点控件左上，px；Android/core 同一真相）；width/height 为 0 时沿用原控件尺寸（x/y 归 0）；kind 可选 RECT/OVAL/POLYGON/NONE；旋转围绕命中区中心")
        sb.appendLine("- hit.points：POLYGON 时用归一化点数组 [[x,y],...]，例如 [[0.5,0],[1,1],[0,1]]")
        sb.appendLine("- removed=true 等于拆掉这个控件（不画、不命中、不占位）；hidden=true 仅隐藏")
        sb.appendLine("- actionId：可重绑已有动作；空字符串表示沿用默认动作")
        sb.appendLine("- clickSound：单控件专属点击音效路径（如 \"audio/clicks/home_search.ogg\" 或导入后的本地路径）；空=跟随 actionId/页面/全局默认。点击音效优先级：override.clickSound > audio[\"click.control.<controlId>\"] > audio[\"click.action.<actionId>\"] > audio[\"click.page.<page>\"] > 设置全局 > audio[\"click\"]；空白点击用 audio[\"click.tap\"]/tap，编辑器光标/输入框用 audio[\"click.cursor\"]/cursor 兜底；没有自定义音时播放内置短音/系统点击音。")
        sb.appendLine("- 点击音效总开关/全局点击音/空白点击音/光标点击音/音量在 外观 → 自定义外观 → 点击音效 里设置；单控件可在 自定义主题 → 逐控件编辑 → 按钮点击音 选择/清除。")
        sb.appendLine()
        sb.appendLine("五、图片/模板")
        sb.appendLine("- A 模板图：短码条在上方，透明内容区放图；导入只切内容区，不裁剪、不强制形状；空白格跳过")
        sb.appendLine("- B 包：zip 内 manifest.json + images/ + anim/ + assets/ + wallpapers/ + audio/（点击音效在 audio/clicks/）；控件/页面里的图片、SpriteSheet、Lottie、视频、壁纸、音频与 override.clickSound 都会随包打包并在导入时解析。")
        sb.appendLine("- C 全页面包：在 B 包结构基础上额外带 catalog_all.json + guide.md + palettes.json；manifest.json 就是当前整套 UiPack（全部页面 overrides/pages/theme/wallpapers/audio/batch），所以导回时可直接当整包 ZIP 预览导入。")
        sb.appendLine("- C 单页目录备用：只含当前页控件目录/默认与当前 PageSpec/动作 + packSchema；主路径是上面的一键全页面包。")
        sb.appendLine("- 控件图片格式：静态 PNG/JPG/WebP；GIF/动态 WebP/APNG 在 Android 9+（API 28+）会走 ImageDecoder 动画播放（Android 8.x 只显示首帧）。系统不做文件大小/时长硬限制，但动画太大或同屏太多会卡，只作提醒；视频按钮皮肤暂未接入。")
        sb.appendLine("- Sprite Sheet：visual.spriteSheet={image,columns,rows,frameCount,fps,loop,startFrame,endFrame}；一张图按网格逐帧播放。")
        sb.appendLine("- 壁纸数据：pack.json 可带 wallpapers:{home:{path,fit,crop,focalX,focalY}, settings:..., panel:...}；fit=COVER/CONTAIN/STRETCH/TILE，crop=[left,top,right,bottom] 归一化 0..1；ZIP 内放 wallpapers/ 下图片；导入预览会询问是否同时应用壁纸（home=首页所有页面壁纸，settings=设置页壁纸，panel=底部操作面板壁纸）。")
        sb.appendLine("- 任意透明 PNG 都可以当按钮，不会自动套取景框")
        sb.appendLine()
        sb.appendLine("六、当前页面的控件（controlId · 短码 · 名称 · 类型）")
        for (d in controls) {
            sb.appendLine("${d.controlId}  ${d.shortCode}  ${d.displayName}  ${d.kind}")
        }
        sb.appendLine()
        sb.appendLine("七、安全说明")
        sb.appendLine("- pack.json 只改数据（图片/布局/命中/已有动作绑定），不执行任意代码；")
        sb.appendLine("- 拆掉控件不会删除 Kotlin 功能；重置/撤销可恢复。")
        return sb.toString()
    }
}
