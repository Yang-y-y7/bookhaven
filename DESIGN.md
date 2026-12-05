# 书港 BookHaven · 设计系统「书评版」（The Broadsheet）

> 本文件是书港双端的**锁定设计基准**（locked design system）。所有新页面、hallmark / impeccable 工具调用，均以本文件为最高优先信源；
> 本文件与各端既有代码冲突时，以本文件为准并逐步迁移代码。
> 声音来源：Hallmark **Newsprint** 主题（报纸书评版），翻译到中文语境 + 书港品牌。
> 取代基准：`.impeccable/design.json`（暖纸书房）——其赭石信号色以「砖红」形式延续，其余纸感体系退役。

---

## 1. 北极星与声音

**一份为爱书人排的晨报书评版。** 米白报纸铺底，暖黑油墨，粗衬线大标题压双细线，正文两端对齐走栏间发丝线，砖红是唯一的信号色——像磅数压实的新闻纸，不像发光的屏幕。

- 是：书评列栏、连载目录、榜单版面、读者来信（评论）、编辑部（后台）。
- 不是：霓虹渐变、玻璃拟态、圆角气泡、居中的营销 hero。
- 中文语气：标题用词简短有力（头版式），正文完整句，栏目名两到四字（「榜单」「书评」「连载」「书架」）。

## 2. 色彩 Token（双色式）

所有颜色必须走 token（Floor 规则 1），写在各端 `style.css` 的 `:root`；夜间版式挂在 `html[data-theme="night"]`。值全部 OKLCH。

### 浅色（默认，双端共用）

```css
:root {
  --color-paper: oklch(94% 0.011 92);      /* 报纸米白 */
  --color-paper-2: oklch(90.5% 0.015 88);  /* 版面分区纸 */
  --color-paper-3: oklch(87% 0.017 86);    /* 深一阶纸/油墨底纹 */
  --color-ink: oklch(17% 0.012 60);        /* 暖黑油墨 */
  --color-ink-2: oklch(27% 0.012 58);
  --color-muted: oklch(46% 0.014 60);      /* 灰墨 #5E5650；vs paper #EEEBE3 实测对比度 6.03:1（AA 正文 ≥4.5 达标，F8） */
  --color-rule: oklch(68% 0.016 75);       /* 发丝线 */
  --color-rule-2: oklch(34% 0.012 60);     /* 重墨线 */
  --color-accent: oklch(44% 0.13 32);      /* 砖红（唯一信号色） */
  --color-accent-ink: oklch(95% 0.012 90); /* 砖红上的文字 */
  --color-focus: oklch(48% 0.17 32);
}
```

### 夜间（仅门户；「夜版报纸」）

```css
html[data-theme="night"] {
  --color-paper: oklch(17% 0.012 60);
  --color-paper-2: oklch(21% 0.012 60);
  --color-paper-3: oklch(25% 0.013 58);
  --color-ink: oklch(92% 0.012 90);
  --color-ink-2: oklch(80% 0.012 88);
  --color-muted: oklch(62% 0.012 80);      /* 灰墨 #8A857E；vs 夜纸 #130E0A 实测对比度 5.24:1（AA 正文 ≥4.5 达标，F8） */
  --color-rule: oklch(38% 0.014 60);
  --color-rule-2: oklch(58% 0.012 70);
  --color-accent: oklch(70% 0.13 40);      /* 砖红提亮为炉火色 */
  --color-accent-ink: oklch(15% 0.012 60);
  --color-focus: oklch(75% 0.14 40);
}
```

规则：
- 砖红是**唯一**信号色：链接、当前态、关键数字、主按钮。禁止引入第二强调色。
- 砖红每视口 ≤5 处；列表列级数值用 ink 粗体，仅极值（第一名）、当前态与主行动用砖红（2026-12 第三轮评审 F16）。
- 照片处理：新闻纸印刷感——黑白或轻降饱和（`filter: grayscale(.2) contrast(1.02)`），书封除外（封面保持全彩，是版面上唯一的「彩色实物」，如同报纸上的书影插页）。
- 禁止发光阴影、径向光晕。阴影只允许 `0 1px 0 var(--color-rule)` 一类的「压印」，不做悬浮投影。

## 3. 字体（三轨制）

```css
--font-display: "Zilla Slab", "Noto Serif SC", "Source Han Serif SC", "Songti SC", "SimSun", serif;
--font-body: "Spectral", "Noto Serif SC", "Source Han Serif SC", "Songti SC", "SimSun", serif;
--font-ui: "Libre Franklin", "PingFang SC", "Microsoft YaHei", system-ui, sans-serif;
```

- **display（标题轨）**：Zilla Slab 600/700 + 中文宋体。区块大题、书名、头版主标。中文标题**不加字距**、不用斜体。
- **body（正文轨）**：Spectral + 宋体。书评正文、章节内容、简介。章节阅读页：17px / 行距 2.1 / 段首缩进 2em / `text-align: justify`。
- **ui（操作轨）**：Libre Franklin + 系统黑体。按钮、表单、标签、表格数字（`font-variant-numeric: tabular-nums`）、导航、面包屑。**操作文字一律无衬线**——「书斋与柜台各归其位」原则延续。
- 字号台阶（layout 基准）：12 / 13 / 14 / 17 / 22 / 28 / 38 / 54。头版主标用 54（移动端降到 38）。
- 字体加载：拉丁三族经 Google Fonts `<link>` 引入（`display=swap`），离线/加载失败时整栈回落 Georgia/宋体，报纸感不塌。中文一律系统字栈，**不打包中文 web font**。
- 标签、表格头、导航：ui 轨 13px 以下一档，sentence case，**禁止**大写加宽字距（Floor 规则 9）、禁止眉题（eyebrow）。

## 4. 版式语言（排版规则）

1. **标尺线体系**：区块与区块之间用 2px 重墨线（`--color-rule-2`）；行与行之间用 1px 发丝线（`--color-rule`）；头版主标上下各一道双细线（`border-top/bottom: double 3px`）。
2. **直角**：全站圆角 0（按钮、卡片、输入框、图片）。唯一例外：状态胶囊 `border-radius: 999px`。
3. **正文两端对齐**：所有多行中文正文 `text-align: justify`；长文栏宽上限 38em；多栏列表用栏间 1px 发丝线（`column-rule: 1px solid var(--color-rule)`）。
4. **版面结构**：容器上限 1200px 居中，1920 宽屏只长留白不拉宽（Floor 规则 14）。头版首屏：主标 + 一句提要 + 主行动在 1280×800 内完整可见（Floor 规则 12）。
5. **列表即版面**：书单/章节/评论一律「行式列表」——发丝线分行，左标题（display 轨）+ 中摘要（body 轨，1 行截断）+ 右操作/元数据（ui 轨），不用栅格卡片海。
6. **数字是主角**：榜单名次、统计数、价格用 ui 轨粗体大号（22–38），砖红只给第一名/关键值。
7. **页头（报头）**：左站名（display 轨 22px「书港」+ ui 轨小字副题），中导航（ui 轨），右行动（夜间开关/登录/主按钮）；报头下 2px 重墨线贯通。
8. **留白是油墨的呼吸**：区块内边距 20/28/40 三档；不做小于 12px 的挤压，也不留超过 96px 的空段。
9. **照片配说明**：新闻纸式的图注（ui 轨 12px，muted 色，前置短破折号）。

## 5. 组件语言

- **按钮**：矩形直角。主按钮=砖红底 `--color-accent` + `--color-accent-ink` 文字；次按钮=1.5px 墨线描边、纸底墨字；文字按钮=墨字 + 2px 砖红下划线（hover 才显）。高度 36/44 两档。
- **输入框**：1px 发丝线框 + 纸底，聚焦转 2px 砖红框；placeholder 用 muted。
- **状态胶囊**：ui 轨 12px，描边式（当前态砖红实底）；用于「连载中/已完结」「在架/借出」「通过/待审/驳回」。
- **卡片**：只用于「实物感」对象（书封卡、读者卡）：`--color-paper-2` 底 + 1px 纸纹线 + 压印阴影；**禁止卡中卡**（Floor 规则 11）。
- **书封**：比例 3:4.1 不变；封面是版面唯一彩色实物，直接压在纸面上，不加外框。
- **表格（后台主力）**：表头 ui 轨 13px + 2px 重墨线压底；行间发丝线；行 hover 转 `--color-paper-2`；数字列右对齐 + tabular-nums。
- **导航/页签**：ui 轨，当前项 2px 砖红下划线（新闻栏目式），非当前项墨字。
- **空态**：一段 body 轨句子 + 一条文字按钮，不画插画框（防「空框架页」Reflex 门禁）。
- **稀疏态**：数据不足 5 条的榜单/列表**不留大片空纸**——1 至 4 条时在列表下方以「编辑位」补版：上方 1px 发丝线 + 一句 body 轨说明（如「新榜起步：上榜需要更多读者点击」）+ 至多两条文字链接引导；只有 0 条才用空态文案。分值旁必须带周期小注（点击量/7日点击/30日点击），与书卡数字口径同源或各自明确标注，禁止同一版面两套口径互斥。

## 6. Element Plus 映射（变量对齐 + 关键覆盖）

各端 `style.css` 统一覆盖：

```css
:root {
  --el-color-primary: var(--color-accent);
  --el-color-success: oklch(52% 0.09 150);
  --el-color-warning: oklch(62% 0.12 70);
  --el-color-danger: oklch(50% 0.16 25);
  --el-border-radius-base: 0px;
  --el-border-color: var(--color-rule);
  --el-border-color-light: var(--color-rule);
  --el-text-color-primary: var(--color-ink);
  --el-text-color-regular: var(--color-ink-2);
  --el-text-color-secondary: var(--color-muted);
  --el-bg-color: var(--color-paper);
  --el-fill-color-light: var(--color-paper-2);
  --el-font-family: var(--font-ui);
}
```

另对 `el-table`（表头重墨线/行发丝线）、`el-button`（直角/描边次按钮）、`el-pagination`（ui 轨 + 砖红当前页）、`el-dialog`（直角纸面板 + 2px 重墨线头）做报纸化覆盖，详见各端 `style.css`。

## 7. 动效

- 只用 `opacity / transform`；单段 0.15–0.2s ease；**禁止** `transition: all`、禁止动 `width/height/top/left`（Floor 规则 2）。
- 页面切换：淡入 0.18s；卡片 hover：压印加深，**不做** translateY 抬升悬浮（报纸不飘）。
- 所有动画必须带 `prefers-reduced-motion: reduce` 回退（Floor 规则 7）。

## 8. 页面结构与覆盖范围

### 8.1 读者门户 `web-portal`（本期全量 9 页）

| 页面 | 版面角色 |
|---|---|
| Home | **头版**：主标提要 + 今日推荐「本期书评」行列表 + 榜单栏 |
| BookList | **分类书目版**：栏头 + 行式列表 + 分类页签 |
| BookDetail | **书评版书页**：书影 + 版本信息栏 + 简介 + 评论列栏 |
| Reader | **阅读纸面**：纯正文纸面，栏宽 38em，行距 2.1，夜间档主战场 |
| Rankings | **榜单栏**：名次大数字 + 行式列表，第一名砖红 |
| Bookshelf | **我的书架**：书封实物排架 + 续读行 |
| Profile | **读者卡**：会员卡式面板 + 阅读统计行 + 签到日历（ui 轨） |
| Login | **订户登记**：窄纸面单栏表单 |
| NotFound | **寻书启事**：一句话 + 返回头版 |

### 8.2 管理后台 `web-admin`（本期核心 6 页）

| 页面 | 版面角色 |
|---|---|
| Dashboard | **编辑部晨会**：统计大数字行 + 待办列栏 |
| content/Books | 书目稿件台（行式表格） |
| content/Chapters | 章节稿件台 + 审核留痕 |
| content/Comments | 读者来信审读 |
| content/Authors + Categories | 作者/分类名录 |
| Login / Forbidden / NotFound | 与门户同语言的窄纸面 |

其余页面（SensitiveWords、operation/Sources、operation/Tasks、points/Orders、points/Goods、system/Users、system/Roles）：沿用本系统自动对齐 EP 变量与表格语言，**本期不重排结构**，渐进迁移。

## 9. Floor 硬底线（永远生效，不可豁免）

对比度达标、`:focus-visible` 即时可见、`prefers-reduced-motion` 回退、无脚本时内容可见、不造假的数字/评价/Logo 墙、移动端不破版、每个颜色与字体走 token、CSS 首行带 Hallmark 戳记与本文件指针。

---

*基准版本：v1.0（2026-12-05）· 来源：Hallmark Newsprint 主题 × 书港中文语境 · 变更须同步 `.impeccable/design.json` 与双端 `style.css`。*
