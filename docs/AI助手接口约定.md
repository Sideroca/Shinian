# 拾念 · AI 助手接口约定（给 AI 读，不用读源码）

> 状态：现行约定｜接口事实以 docs/00-当前事实.md 与源码为准。

> 目的：AI 只读这份约定 + 调接口，就能写笔记、排魔法报纸、配色、插媒体。
> 服务：`http://127.0.0.1:8791`（只监听本机；App 运行时可连）。所有动作走同一套撤销/自动保存。

## 1. 先看能力与状态
- `GET /v1/capabilities`：版本、工具 ID（底部 26 键）、动作清单、当前主题色槽位、导出格式。
- `GET /v1/notes`：可打开的笔记（`id/title/folder/updatedAt`）。
- `POST /v1/action {"action":"open_note","id":...或"title":"..."}`：打开笔记。
- `GET /v1/state`：当前 `noteId/title/text/selection/visiblePage/pageCount`、`media[]`、当前行表/可用文字区（`textAreas`）、主题色。
- `GET /v1/palettes`：完整 64 套配色（id/name/分组/冷暖/全部颜色 hex）+ 当前主题。
- `GET /v1/snapshot`：当前画面 PNG（看的到什么就是什么；GL/TextureView 可能为空，只用于文字/图片/版式检查）。

## 2. 颜色约定（正文支持按选区改色，不是整篇一个颜色）
- **局部文字颜色**：先用 `select {"start":..,"end":..}` 选中一段，再 `set_text_color {"color":...}`；只改选中范围。可多次选不同段落用不同颜色。
- 颜色值优先级：
  1. 语义色名：`ink/sub/accent/page/card/line/quote/danger`（跟随当前主题）；
  2. 中国传统色库名：`朱砂/胭脂/黛/竹青/天水碧/石青...`（完整名册见 `extract`）；或直接 `#RRGGBB` / `#AARRGGBB`；
  3. 精确数值：JSON 数组 `[r,g,b]` 或 `"rgb(r,g,b)"`（0–255）。
- **64 套主题**：`GET /v1/palettes` 看全部；`set_theme {"id":"..."}` 切换（空串=拾念默认可纸色）。主题改变全笔记语义色，但已手动设局部颜色仍保留。
- 新插入文字也可带样式：`{"action":"insert_text","text":"小标题","style":{"sizeScale":1.35,"bold":true,"color":"accent"}}`
- 引用/纸底/分割线等同样按带样式的选区或 tool 参数处理；AI 不需要读源码色表。

## 3. 常用动作（POST /v1/action）
- `invoke_tool {"tool":"bold|italic|underline|strike|shadow|quote|divider|indent|paper|cleanup|undo|redo|new_page|..."}`：等价点底部按钮（普通点击）。
- `set_title {"text":"..."}`
- `insert_text {"text":"...","style":{"sizeScale":1.0,"bold":false,"color":"ink",...},"at":可选}`
- `set_text` / `select {"start":..,"end":..}` / `undo` / `redo` / `save`
- `insert_image|insert_video|insert_audio {"path":"上传后返回的 path","x":可选,"y":可选,"width":可选,"shape":"rect|round|circle","shapeRadius":可选}`
- `set_media_rect {"offset":..,"x":..,"y":..,"width":..,"rotation":..}`
- `set_media_shape {"offset":..,"shape":"rect|round|circle","shapeRadius":..}`
- `insert_formula {"latex":"...","display":false}`
- `insert_fold {"text":"...","title":"..."}`
- `insert_link {"targetId":笔记id,"label":"..."}`

## 3.5 素材库（用户预置素材 + AI 上传）
- `GET /v1/assets`：列出 `filesDir/ai_assets`（name/path/bytes/kind/url）；
- `POST /v1/assets/upload?name=foo.jpg`（原始字节）：上传进素材库；
- `GET /v1/assets/file?name=foo.jpg`：取回原文件字节；
- `insert_image/video` 与 `newspaper_row` 的 `asset` 参数可直接传素材文件名。

## 4. 媒体上传
`POST /v1/media/upload?name=foo.jpg&kind=image|video|audio`，body 为原始字节；返回 `{"ok":true,"path":"应用私有路径"}`。之后把 path 传给 `insert_image/video/audio`。

## 5. 测量与换行（AI 不靠目测）
- `POST /v1/action {"action":"measure_text","text":"...","width":800,"style":{...}}` → 返回 `lines/height/charsPerLine/fits`。
- `insert_*` 和 `newspaper_row` 的返回带当前 `layout`：`media[].rect`、`textAreas[]`（可写区宽/高/建议行数/字数）、`nextRowY`。
- **首选** `newspaper_row`（高层版式命令）：
  `{"action":"newspaper_row","side":"left|right","media":"path/assetId","widthPct":42,"title":"...","titleStyle":{"sizeScale":1.35,"bold":true,"color":"accent"},"text":"...","style":{"sizeScale":0.95,"color":"ink"},"maxLines":7,"autoShrink":true}`
  拾念自动做：媒体摆左/右、文字排另一侧、量高、自动换行/必要时缩字号、计算本行高度与 `nextRowY`，下一行自动从下方开始。下一行换 `side:"right"` 就形成左右交替的魔法报纸。

## 6. 推荐工作流
1. `capabilities` 看工具/色名；`notes`+`open_note` 打开目标。
2. 需要素材：上传或从素材库选；需要版式：直接调 `newspaper_row`（或先用 `measure_text` 试字号/长度）。
3. 写完一段 call `snapshot` 看效果，再用 `set_media_rect/set_media_shape/select+invoke_tool` 微调。
4. `save`（不调也会自动保存；返回前确保 `ok:true`）。
5. 失败看返回 `error`，不要假设成功；错误可用 `undo` 回退。

## 7. 边界
- 只操作当前打开的笔记；禁止读写文件系统/数据库（只经 API）。
- 媒体是应用私有副本，不改系统相册；AI 联网找图由 AI 侧完成后再上传。
- 不要依赖内部 span 类名/源码细节；能力以 `capabilities` 为准。
