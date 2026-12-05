<template>
  <div>
    <!-- 版面角色「编辑部晨会」：报头（重墨线压底的 page-head 为全局构件） -->
    <div class="page-head">
      <div>
        <h1>编辑部晨会</h1>
        <p>内容、阅读与采集的实时概览 · {{ todayText }}</p>
      </div>
      <div class="page-actions">
        <el-button :icon="Refresh" @click="loadAll">刷新数据</el-button>
      </div>
    </div>

    <!-- 统计行：大数字 + 上下重墨线夹持（全局 stat-grid）。
         F1：四张统计卡均为纯计数（书籍/章节/用户/阅读），不含「待办/需要行动」语义，
         stat-mark 图标统一加 is-muted 降灰墨——按 DESIGN.md §2「砖红每视口 ≤5 处」配额，
         本页砖红只留给「今日待办」列栏的行动数字（待复核/待处理任务，.todo-value.accent） -->
    <div class="stat-grid">
      <div class="panel stat-card">
        <div class="stat-label">书籍总数</div>
        <div class="stat-value">{{ summary.books }}</div>
        <div class="stat-foot">已上架与待上架内容</div>
        <div class="stat-mark is-muted"><el-icon><Notebook /></el-icon></div>
      </div>
      <div class="panel stat-card">
        <div class="stat-label">章节总数</div>
        <div class="stat-value">{{ summary.chapters }}</div>
        <div class="stat-foot">可供阅读的发布章节</div>
        <div class="stat-mark is-muted"><el-icon><Document /></el-icon></div>
      </div>
      <div class="panel stat-card">
        <div class="stat-label">注册用户</div>
        <div class="stat-value">{{ summary.users }}</div>
        <div class="stat-foot">读者 / 运营 / 管理员</div>
        <div class="stat-mark is-muted"><el-icon><User /></el-icon></div>
      </div>
      <div class="panel stat-card">
        <div class="stat-label">今日阅读</div>
        <div class="stat-value">{{ summary.todayReads }}</div>
        <div class="stat-foot">今日发生阅读行为的记录数</div>
        <div class="stat-mark is-muted"><el-icon><Reading /></el-icon></div>
      </div>
    </div>

    <!-- F18：汇总统计失败占位——失败时不显示误导性的 0 值大数字，给出失败说明与重试入口 -->
    <div v-if="failedRequests.has('summary')" class="panel load-fallback is-row">
      <span>统计数据加载失败</span>
      <el-button text type="primary" @click="loadSummary">重试</el-button>
    </div>

    <!-- 图表区：双栏并排折线，系列色由设计 token（--color-accent 等）经 oklch→rgb 换算（见 script F19） -->
    <div class="chart-grid">
      <div class="panel chart-panel">
        <h3>新增书籍趋势</h3>
        <div class="chart-sub">最近 7 天入库的书籍数量</div>
        <!-- F18：失败时显示占位行 + 重试文字链（重跑对应加载函数）；首帧未就绪时「正在取数…」占位 -->
        <div v-if="failedRequests.has('trend')" class="load-fallback is-panel">
          <span>数据加载失败</span>
          <el-button text type="primary" @click="loadTrend">重试</el-button>
        </div>
        <div v-else-if="!trendReady" class="load-fallback is-panel">正在取数…</div>
        <div v-show="trendReady" ref="bookChartRef" class="chart"></div>
      </div>
      <div class="panel chart-panel">
        <h3>阅读活跃</h3>
        <div class="chart-sub">最近 7 天阅读记录变化</div>
        <!-- F18：同书籍趋势面板的失败/加载占位 -->
        <div v-if="failedRequests.has('activity')" class="load-fallback is-panel">
          <span>数据加载失败</span>
          <el-button text type="primary" @click="loadActivity">重试</el-button>
        </div>
        <div v-else-if="!activityReady" class="load-fallback is-panel">正在取数…</div>
        <div v-show="activityReady" ref="readChartRef" class="chart"></div>
      </div>
    </div>

    <!-- 主区：左「最新书讯」行式表格 + 右「今日待办」列栏 -->
    <div class="desk-grid">
      <div class="panel table-panel">
        <div class="panel-head">
          <div>
            <h3 class="panel-title">最近更新的书籍</h3>
            <div class="cell-sub">按更新时间倒序</div>
          </div>
          <el-button text type="primary" @click="$router.push('/content/books')">查看全部</el-button>
        </div>
        <el-table :data="recentBooks" style="width:100%">
          <el-table-column label="书籍" min-width="220">
            <template #default="{ row }">
              <div style="display:flex;gap:12px;align-items:center;">
                <el-image :src="row.coverUrl" fit="cover" class="cover-thumb" />
                <div>
                  <div class="cell-title">{{ row.title }}</div>
                  <div class="cell-sub">{{ row.authorName }} · {{ row.categoryName }}</div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="statusType(row.status)" effect="plain" class="status-tag">{{ statusText(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="chapterCount" label="章节" width="80" />
          <el-table-column prop="visitCount" label="访问" width="100" />
          <el-table-column prop="score" label="评分" width="80" />
        </el-table>
      </div>

      <!-- 待办列栏：行式发丝线列表，左标签（ui 轨）+ 右大数字（tabular-nums） -->
      <div class="panel panel-pad todo-panel">
        <h3>今日待办</h3>
        <div class="chart-sub">机审复核与采集任务待处理项</div>
        <div class="todo-row">
          <span class="todo-label">待复核章节</span>
          <span class="todo-side">
            <span class="todo-value accent">{{ security.pendingReview }}</span>
            <!-- F2：带 status 直达章节页跨书待复核视图，Chapters onMounted 读 query 初始化 -->
            <el-button text type="primary" @click="$router.push('/content/chapters?status=PENDING_REVIEW')">去复核</el-button>
          </span>
        </div>
        <div class="todo-row">
          <span class="todo-label">待处理采集任务</span>
          <!-- 有数有门：数字 + 同款文字链接跳采集任务页（F12），样式复用 todo-side 与「去复核」一致 -->
          <span class="todo-side">
            <span class="todo-value accent">{{ summary.pendingTasks }}</span>
            <el-button text type="primary" @click="$router.push('/operation/tasks')">去处理</el-button>
          </span>
        </div>
        <div class="todo-row">
          <span class="todo-label">今日机审拦截</span>
          <!-- F28：机审拦截行补链——后台无独立内容安全页，链到敏感词库（机审词源维护入口） -->
          <span class="todo-side">
            <span class="todo-value">{{ security.todayBlocked }}</span>
            <el-button text type="primary" @click="$router.push('/content/sensitive-words')">去词库</el-button>
          </span>
        </div>
        <div class="todo-row">
          <span class="todo-label">复核放行 / 驳回</span>
          <!-- F28：放行/驳回统计行链到跨书待复核视图（与首行「去复核」同目标，带 status 直达） -->
          <span class="todo-side">
            <span class="todo-value">{{ security.reviewPassed }} / {{ security.reviewRejected }}</span>
            <el-button text type="primary" @click="$router.push('/content/chapters?status=PENDING_REVIEW')">去复核</el-button>
          </span>
        </div>
        <div class="todo-row">
          <span class="todo-label">敏感词库（启用 / 全部）</span>
          <!-- F28：敏感词库统计行链到敏感词页 -->
          <span class="todo-side">
            <span class="todo-value">{{ security.wordEnabled }} / {{ security.wordTotal }}</span>
            <el-button text type="primary" @click="$router.push('/content/sensitive-words')">去维护</el-button>
          </span>
        </div>
        <div class="todo-row">
          <span class="todo-label">采集任务完成率</span>
          <!-- F28：完成率行链到采集任务页（与「待处理任务」行的「去处理」区分动作用「看任务」） -->
          <span class="todo-side">
            <span class="todo-value">{{ summary.crawlSuccessRate.toFixed(1) }}<span class="todo-unit">%</span></span>
            <el-button text type="primary" @click="$router.push('/operation/tasks')">看任务</el-button>
          </span>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：编辑部晨会（数据看板）：统计大数字行（stat-grid 重墨线夹持）、
 * 书籍/阅读趋势折线图（ECharts 用色由设计 token 经 oklch→rgb 换算，F19）、
 * 今日待办列栏（行式发丝线，F28 起统计行带跳转链接）与最新书讯表格。
 * F18：summary/trend/activity 三路请求独立加载、独立失败态——失败面板显示占位与重试，互不阻断。
 */

import { nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import * as echarts from 'echarts'
import { Refresh } from '@element-plus/icons-vue'
import { dashboardApi } from '../api/system'
import { bookApi, contentSecurityApi } from '../api/content'

const summary = reactive<any>({
  books: 0, chapters: 0, users: 0, todayReads: 0, pendingTasks: 0, crawlSuccessRate: 0
})
const security = reactive<any>({
  todayBlocked: 0, pendingReview: 0, reviewPassed: 0, reviewRejected: 0, wordTotal: 0, wordEnabled: 0
})
const recentBooks = ref<any[]>([])
const bookChartRef = ref<HTMLDivElement>()
const readChartRef = ref<HTMLDivElement>()
let bookChart: echarts.ECharts | null = null
let readChart: echarts.ECharts | null = null

// F18：加载失败集合（ref 包 Set，Vue 3 对集合类型做响应式代理）——summary/trend/activity 各自独立失败态
const failedRequests = ref(new Set<string>())
// F18：两个图表面板的数据就绪标记——成功前显示「正在取数…」占位，成功后显示图表
const trendReady = ref(false)
const activityReady = ref(false)

const todayText = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'full' }).format(new Date())

/* ---------------- F19：设计 token → ECharts 用色换算 ---------------- */

/**
 * OKLCH → sRGB 颜色转换（Björn Ottosson 的标准 Oklab/OKLCH 公开实现，下同）：
 * 1) OKLCH 极坐标转 OKLab 直角坐标（a = C·cosH，b = C·sinH）；
 * 2) OKLab 非线性格 L'M'S'（3×3 矩阵）；
 * 3) 立方还原为线性 LMS；
 * 4) LMS 经 3×3 矩阵转线性 sRGB；
 * 5) sRGB gamma 编码并截断到 0–255（宽色域 oklch 值可能超出 sRGB）。
 * 用途：getComputedStyle 对 CSS 自定义属性返回原始声明值（oklch(...) 字符串），
 * ECharts 不识别 oklch()，故在图表 init 前把 token 原值一次性换算成 rgb() 喂入（F19）。
 * 函数内数值常量均为颜色数学矩阵系数，不属于 UI 硬编码色值。
 */
function oklchToRgb(l: number, c: number, hDeg: number): string {
  const hRad = (hDeg * Math.PI) / 180
  const a = c * Math.cos(hRad)
  const b = c * Math.sin(hRad)
  // OKLab → 非线性格 L'M'S'
  const l_ = l + 0.3963377774 * a + 0.2158037573 * b
  const m_ = l - 0.1055613458 * a - 0.0638541728 * b
  const s_ = l - 0.0894841775 * a - 1.291485548 * b
  // 立方还原线性 LMS
  const lC = l_ * l_ * l_
  const mC = m_ * m_ * m_
  const sC = s_ * s_ * s_
  // LMS → 线性 sRGB
  const rLin = 4.0767416621 * lC - 3.3077115913 * mC + 0.2309699292 * sC
  const gLin = -1.2684380046 * lC + 2.6097574011 * mC - 0.3413193965 * sC
  const bLin = -0.0041960863 * lC - 0.7034186147 * mC + 1.707614701 * sC
  // 线性 → sRGB gamma 编码，越界截断到 [0,255]
  const encode = (x: number) => {
    const v = x <= 0.0031308 ? 12.92 * x : 1.055 * Math.pow(x, 1 / 2.4) - 0.055
    return Math.round(Math.min(1, Math.max(0, v)) * 255)
  }
  return `rgb(${encode(rLin)}, ${encode(gLin)}, ${encode(bLin)})`
}

/**
 * 读取 :root 上 CSS 变量的原始声明值并解析 oklch(L% C H)，返回 ECharts 可用的 rgb() 字符串（F19）。
 * @param name CSS 自定义属性名（含 -- 前缀），如 '--color-accent'
 */
function tokenToRgb(name: string): string {
  const raw = getComputedStyle(document.documentElement).getPropertyValue(name).trim()
  const m = raw.match(/oklch\(\s*([\d.]+)%\s+([\d.]+)\s+([\d.]+)\s*\)/)
  // 非 oklch 声明（未来 token 换形态如 hex）时原样返回，保证对 token 形态变化宽容
  if (!m) return raw
  return oklchToRgb(parseFloat(m[1]) / 100, parseFloat(m[2]), parseFloat(m[3]))
}

/**
 * rgb() 字符串转同色低透明 rgba()（图表面积淡印用，替代原十六进制追加 '1f' 的写法）。
 * @param rgb 形如 'rgb(r, g, b)' 的颜色串
 * @param alpha 透明度 0–1
 */
function withAlpha(rgb: string, alpha: number): string {
  return rgb.replace(/^rgb\((.+)\)$/, `rgba($1, ${alpha})`)
}

// ECharts 用色全部源自设计 token：砖红主线 / 发丝线轴线分割线 / 灰墨刻度字（F19，字面十六进制清零）
const chartPalette = {
  accent: tokenToRgb('--color-accent'),
  rule: tokenToRgb('--color-rule'),
  muted: tokenToRgb('--color-muted')
}

function statusText(status: string) {
  return ({ DRAFT: '草稿', PENDING: '待审', ON_SHELF: '已上架', OFF_SHELF: '已下架', REJECTED: '已驳回' } as any)[status] || status
}
function statusType(status: string) {
  return ({ DRAFT: 'info', PENDING: 'warning', ON_SHELF: 'success', OFF_SHELF: 'info', REJECTED: 'danger' } as any)[status] || 'info'
}

/**
 * 折线图配置（F19）：轴线/分割线取 --color-rule、刻度字取 --color-muted、主线取 --color-accent，
 * 均为 script 顶部由 token 换算的 rgb 值，双图共用同一套配色。
 * @param data 趋势点数组（{ date, value }）
 */
function lineOption(data: any[]) {
  return {
    grid: { left: 36, right: 16, top: 24, bottom: 28 },
    tooltip: { trigger: 'axis' },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: data.map((p) => p.date.slice(5)),
      // 轴线取 --color-rule（发丝线），刻度字取 --color-muted（灰墨）——均为 token 换算值（F19）
      axisLine: { lineStyle: { color: chartPalette.rule } },
      axisLabel: { color: chartPalette.muted, fontSize: 12 }
    },
    yAxis: {
      type: 'value',
      // 分割线对应版面栏间发丝线（--color-rule）
      splitLine: { lineStyle: { color: chartPalette.rule } },
      axisLabel: { color: chartPalette.muted, fontSize: 12 }
    },
    series: [{
      type: 'line',
      smooth: true,
      symbol: 'circle',
      symbolSize: 5,
      data: data.map((p) => p.value),
      // 主线砖红（--color-accent 换算值），双图同色（砖红为唯一信号色）
      lineStyle: { width: 2.5, color: chartPalette.accent },
      itemStyle: { color: chartPalette.accent },
      // 报纸风禁渐变（Floor 规则）：面积填充为纯色低透明淡印
      areaStyle: { color: withAlpha(chartPalette.accent, 0.12) }
    }]
  }
}

/** 标记请求失败（F18）：错误 toast 已由 http 拦截器统一弹出，这里静默记录，供面板显示占位与重试 */
function markFailed(key: string) {
  failedRequests.value.add(key)
}

/** 清除失败标记（F18）：重试入口先调用，使面板回到「正在取数…」加载态再发起请求 */
function clearFailed(key: string) {
  failedRequests.value.delete(key)
}

/** 汇总统计加载（F18）：独立请求独立失败态；失败时统计区显示占位行，避免误导性的 0 值大数字 */
async function loadSummary() {
  clearFailed('summary')
  try {
    const s = await dashboardApi.summary()
    Object.assign(summary, s)
  } catch {
    markFailed('summary')
  }
}

/** 最新书讯加载：非关键区块，失败静默（拦截器已提示），保留旧数据 */
async function loadRecentBooks() {
  try {
    const page: any = await bookApi.page({ current: 1, size: 5 })
    recentBooks.value = page.records || []
  } catch {
    // interceptor shows message
  }
}

/** 内容安全统计加载：非关键区块，失败静默，保持既有行为 */
async function loadSecurityStats() {
  try {
    const stats: any = await contentSecurityApi.stats()
    Object.assign(security, stats)
  } catch {
    // stats is non-critical
  }
}

/** 书籍趋势加载（F18）：失败记录失败态供面板占位；成功后先置就绪再等一帧初始化/更新图表（容器此时可见，尺寸正确） */
async function loadTrend() {
  clearFailed('trend')
  trendReady.value = false
  try {
    const trend = await dashboardApi.bookTrend(7)
    trendReady.value = true
    await nextTick()
    if (bookChartRef.value) {
      bookChart = bookChart || echarts.init(bookChartRef.value)
      bookChart.setOption(lineOption(trend), true)
      bookChart.resize()
    }
  } catch {
    markFailed('trend')
  }
}

/** 阅读活跃加载（F18）：同 loadTrend 的失败占位与重试语义 */
async function loadActivity() {
  clearFailed('activity')
  activityReady.value = false
  try {
    const activity = await dashboardApi.readActivity(7)
    activityReady.value = true
    await nextTick()
    if (readChartRef.value) {
      readChart = readChart || echarts.init(readChartRef.value)
      readChart.setOption(lineOption(activity), true)
      readChart.resize()
    }
  } catch {
    markFailed('activity')
  }
}

/** 全量刷新（F18）：五路请求并行且互不阻断，任一失败只影响自身面板 */
function loadAll() {
  loadSummary()
  loadRecentBooks()
  loadSecurityStats()
  loadTrend()
  loadActivity()
}

function resize() {
  bookChart?.resize()
  readChart?.resize()
}

onMounted(() => {
  loadAll()
  window.addEventListener('resize', resize)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  bookChart?.dispose()
  readChart?.dispose()
})
</script>

<style scoped>
/* 主区两栏：左书讯表格（1.15fr）+ 右待办列栏（0.85fr），与 chart-grid 栏宽呼应 */
.desk-grid {
  display: grid;
  grid-template-columns: 1.15fr 0.85fr;
  gap: 18px;
  margin-top: 18px;
  align-items: start;
}
/* 面板小标题：display 轨衬线，替代原内联样式 */
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px 10px;
}
.panel-title {
  margin: 0;
  font-family: var(--font-display);
  font-size: 16px;
}
/* 待办列栏头 */
.todo-panel h3 {
  margin: 0 0 4px;
  font-family: var(--font-display);
  font-size: 16px;
}
/* 待办行：发丝线分行，左标签（ui 轨）+ 右数字 */
.todo-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 16px;
  padding: 13px 2px;
  border-bottom: 1px solid var(--color-rule);
}
.todo-row:last-child {
  border-bottom: none;
}
.todo-label {
  font-family: var(--font-ui);
  font-size: 13px;
  color: var(--color-ink-2);
}
.todo-value {
  font-family: var(--font-ui);
  font-size: 22px;
  font-weight: 700;
  color: var(--color-ink);
  font-variant-numeric: tabular-nums;
}
/* 关键待办值（待复核/待处理任务）用砖红——唯一信号色 */
.todo-value.accent {
  color: var(--color-accent);
}
/* F1：砖红配额收敛（DESIGN.md §2「砖红每视口 ≤5 处」）——统计卡为纯计数、无待办语义，
   角标图标降灰墨（--color-muted）；选择器带 .stat-card 前缀以覆盖全局 .stat-card .stat-mark 的砖红声明 */
.stat-card .stat-mark.is-muted {
  color: var(--color-muted);
}
/* 数字后缀单位：小号 ui 轨 */
.todo-unit {
  font-size: 13px;
  font-weight: 500;
  margin-left: 2px;
}
/* 待办行右侧：数字与文字按钮并排 */
.todo-side {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}
/* F18：加载/失败占位行：居中灰墨文案（muted token）+ 文字链重试，颜色全走 token */
.load-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: var(--color-muted);
  font-family: var(--font-ui);
  font-size: 13px;
}
/* 图表面板内占位：与 .chart 同高度，避免占位/图表切换时面板跳动 */
.load-fallback.is-panel {
  height: 220px;
}
/* 统计区失败占位：面板行式布局 */
.load-fallback.is-row {
  margin-top: 18px;
  padding: 14px 16px;
  justify-content: flex-start;
}
@media (max-width: 1100px) {
  .desk-grid {
    grid-template-columns: 1fr;
  }
}
</style>
