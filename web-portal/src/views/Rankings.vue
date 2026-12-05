<template>
  <div>
    <!-- 栏头：榜单版面页题 + 一句提要 -->
    <div class="page-title">
      <div><h1>阅读排行榜</h1><p>点击量实时累计，支持 7 日 / 30 日 / 总榜切换</p></div>
    </div>

    <!-- 榜单周期页签：报纸栏目式切换（复用全局 chip，替代旧 radio 按钮组）。
         F6：切换统一走 selectType，同步写 URL query（可分享/可回退）
         F26：chip 补 aria-pressed，读屏可感知当前选中周期 -->
    <div class="chip-row">
      <button class="chip" :class="{ active: type === '7d' }" :aria-pressed="type === '7d'" @click="selectType('7d')">7 日榜</button>
      <button class="chip" :class="{ active: type === '30d' }" :aria-pressed="type === '30d'" @click="selectType('30d')">30 日榜</button>
      <button class="chip" :class="{ active: type === 'all' }" :aria-pressed="type === 'all'" @click="selectType('all')">总榜</button>
    </div>

    <!-- 加载 / 空态：一句正文轨文字 + 一条按钮，不画插画框 -->
    <div v-if="loading" class="loading-block">正在取书…</div>
    <div v-else-if="items.length === 0" class="empty-state">
      <p>这个时间段还没有阅读数据，先去读几章吧</p>
      <el-button type="primary" plain @click="$router.push('/books')">去书库</el-button>
    </div>

    <!-- 榜单行：名次大数字是版面主角，第一名自动砖红放大（top1 全局类） -->
    <div v-else class="rank-list">
      <router-link v-for="item in items" :key="item.book.id" :to="`/book/${item.book.id}`" class="rank-row">
        <div class="rank-no" :class="`top${item.rank}`">{{ item.rank }}</div>
        <!-- 书影：版面上唯一的彩色实物；加载失败回退为首字油墨占位 -->
        <el-image :src="item.book.coverUrl" fit="cover" class="rank-cover">
          <template #error><div class="rank-cover cover-fallback">{{ (item.book.title || '书')[0] }}</div></template>
        </el-image>
        <div class="rank-info">
          <strong>{{ item.book.title }}</strong>
          <p>{{ item.book.authorName }} · {{ item.book.categoryName }} · {{ item.book.chapterCount }} 章</p>
        </div>
        <!-- 右侧关键数字：点击量（ui 轨 tabular-nums），小注跟随当前榜单周期 -->
        <div class="score-cell">
          <div class="rank-score">{{ formatNumber(item.score) }}</div>
          <div class="score-label">{{ scoreLabel }}</div>
        </div>
      </router-link>
    </div>

    <!-- 稀疏态补位：上榜书不足 5 本时，榜单下方补一段编辑位说明，避免版面大面积留白「开天窗」 -->
    <div v-if="!loading && items.length > 0 && items.length < 5" class="rank-sparse">
      <p class="sparse-text">新榜起步：上榜需要更多读者点击。先去热门阅读挑一本，或看看最近上架的新书。</p>
      <div class="sparse-links">
        <router-link to="/books">去书库</router-link>
        <router-link to="/books?sort=new">看新书</router-link>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：排行榜页「榜单栏」：周期页签（7 日 / 30 日 / 总榜）+ 名次大数字行式列表。
 * 版式基准见根目录 design.md（书评版），全局类词汇见 src/style.css。
 */

import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { portalApi } from '../api/portal'
import { formatNumber } from '../utils/format'

const route = useRoute()
const router = useRouter()
// F6：榜单周期合法值集合——URL 恢复/回退同步时校验，非法值回退总榜
const TYPES = ['7d', '30d', 'all']
// F6：从路由 query 恢复周期（分享 URL 直达 ?type=7d 生效），默认总榜
const type = ref(typeof route.query.type === 'string' && TYPES.includes(route.query.type) ? route.query.type : 'all')
const items = ref<any[]>([])
const loading = ref(false)

/**
 * F6：切换榜单周期——同步写 URL query（replace 时只改 query 保留当前路径与既有
 * 其它参数，不破坏外部入口的 query 结构），默认总榜移除 type 键保持地址干净。
 */
function selectType(value: string) {
  if (value === type.value) return
  type.value = value
  const query: any = { ...route.query }
  if (value && value !== 'all') query.type = value
  else delete query.type
  router.replace({ query })
  load()
}

/** 分值小注跟随周期：总榜是累计总点击，7d/30d 是对应周期的点击聚合（与后端 RankService 口径一致） */
const scoreLabel = computed(() => ({ '7d': '7日点击', '30d': '30日点击' }[type.value] || '点击量'))

/*
 * F26：榜单分值格式化不再本地实现，统一走 utils/format.ts 的 formatNumber
 * （≥1w 缩写 x.xw，否则千分位，与本页原 formatScore 同口径；榜单数字是版面
 * 主角，保留千分位便于逐位比较）。
 */

/** 按当前周期拉取榜单（前 20 名），切换页签时重新加载 */
async function load() {
  loading.value = true
  try { items.value = await portalApi.rankings(type.value, 20) } finally { loading.value = false }
}

// F6：周期随路由变化（浏览器回退/前进）时同步本地状态并刷新；
// selectType 已先行更新本地值，watch 命中相同值时跳过，避免双重请求
watch(() => route.query.type, (v) => {
  const next = typeof v === 'string' && TYPES.includes(v) ? v : 'all'
  if (type.value !== next) { type.value = next; load() }
})

onMounted(load)
</script>

<style scoped>
/* 本页特有：书影加载失败的首字占位（颜色全部走 token） */
.cover-fallback {
  display: grid;
  place-items: center;
  background: var(--color-paper-3);
  color: var(--color-muted);
  font-family: var(--font-display);
  font-size: 16px;
}
/* 右侧得分列：数字与「点击量」小注右对齐 */
.score-cell { flex-shrink: 0; text-align: right; }
.score-label {
  margin-top: 2px;
  color: var(--color-muted);
  font-family: var(--font-ui);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
/* 页签与榜单之间留白 */
.rank-list { margin-top: 8px; }
/* 稀疏态补位：榜单下方编辑位，1px 发丝线与榜单分隔，正文轨文案 + 文字链接 */
.rank-sparse { margin-top: 18px; padding-top: 16px; border-top: 1px solid var(--color-rule); }
.sparse-text {
  margin: 0; color: var(--color-muted);
  font-family: var(--font-body); font-size: 13px; line-height: 1.8;
}
.sparse-links { margin-top: 10px; display: flex; gap: 18px; }
/* 文字链接：ui 轨油墨色，hover 下划线（报纸文字链惯例），不粘箭头 */
.sparse-links a {
  color: var(--color-ink); font-family: var(--font-ui); font-size: 13px;
}
.sparse-links a:hover { text-decoration: underline; text-underline-offset: 3px; }
</style>
