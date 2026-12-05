<template>
  <div>
    <!-- 栏头：版面页题 + 一句提要（分类书目版） -->
    <div class="page-title">
      <div>
        <h1>{{ route.query.keyword ? '搜索结果' : '全部书库' }}</h1>
        <p v-if="route.query.keyword">关键词：{{ route.query.keyword }} · 共 {{ total }} 本</p>
        <p v-else>在 {{ total }} 本在架好书中，找到下一本想读的书</p>
      </div>
    </div>

    <!-- 排序页签：报纸栏目式下划线页签（复用全局 chip，替代旧 radio 按钮组）。
         F6：切换统一走 selectSort，同步写 URL query（可分享/可回退）
         F26：chip 补 aria-pressed，读屏可感知当前选中页签 -->
    <div class="chip-row">
      <span class="filter-label">排序</span>
      <button class="chip" :class="{ active: sort === 'update' }" :aria-pressed="sort === 'update'" @click="selectSort('update')">最近更新</button>
      <button class="chip" :class="{ active: sort === 'new' }" :aria-pressed="sort === 'new'" @click="selectSort('new')">最新上架</button>
      <button class="chip" :class="{ active: sort === 'hot' }" :aria-pressed="sort === 'hot'" @click="selectSort('hot')">最多阅读</button>
      <button class="chip" :class="{ active: sort === 'score' }" :aria-pressed="sort === 'score'" @click="selectSort('score')">评分最高</button>
    </div>

    <!-- 分类页签：当前项砖红下划线；切换逻辑沿用 selectCategory，仍同步路由 query -->
    <div class="chip-row">
      <span class="filter-label">分类</span>
      <button class="chip" :class="{ active: !activeCategory }" :aria-pressed="!activeCategory" @click="selectCategory('')">全部分类</button>
      <button v-for="c in categories" :key="c.id" class="chip" :class="{ active: activeCategory === String(c.id) }" :aria-pressed="activeCategory === String(c.id)" @click="selectCategory(String(c.id))">
        {{ c.name }}
      </button>
    </div>

    <!-- 加载 / 空态：一句正文轨文字 + 一条按钮，不画插画框（F24：加载文案与版面语境对齐） -->
    <div v-if="loading" class="loading-block">正在取书…</div>
    <div v-else-if="books.length === 0" class="empty-state">
      <p>没有找到匹配的书籍，换个关键词试试</p>
      <el-button type="primary" plain @click="$router.push('/books')">回到全部书库</el-button>
    </div>
    <!-- 书卡网格 + 分页：书影是版面上唯一的彩色实物 -->
    <template v-else>
      <div class="book-grid">
        <BookCard v-for="book in books" :key="book.id" :book="book" />
      </div>
      <div class="pager-row">
        <el-pagination
          v-model:current-page="current"
          :page-size="size"
          background
          layout="prev, pager, next"
          :total="total"
          @current-change="load"
        />
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：书库页「分类书目版」：栏头 + 排序/分类双页签 + 书卡网格 + 分页。
 * 版式基准见根目录 design.md（书评版），全局类词汇见 src/style.css。
 */

import { onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import BookCard from '../components/BookCard.vue'
import { portalApi } from '../api/portal'

const route = useRoute()
const router = useRouter()
const categories = ref<any[]>([])
const books = ref<any[]>([])
const total = ref(0)
const current = ref(1)
const size = 12
const sort = ref('update')
// F6：排序合法值集合——URL 恢复/回退同步时校验，防外部构造的非法 query 值进入查询
const SORTS = ['update', 'new', 'hot', 'score']
const activeCategory = ref('')
const loading = ref(false)

/** 拉取当前页书目：组装分页 / 关键词 / 分类参数后请求书库接口 */
async function load() {
  loading.value = true
  try {
    const params: any = { current: current.value, size, sort: sort.value }
    if (route.query.keyword) params.keyword = route.query.keyword
    if (activeCategory.value) params.categoryId = activeCategory.value
    const page: any = await portalApi.books(params)
    books.value = page.records || []
    total.value = page.total || 0
  } finally {
    loading.value = false
  }
}

/** 筛选条件变化后回到第 1 页重查 */
function reload() {
  current.value = 1
  load()
}

/** 切换分类：同步路由 query（可分享/可回退）并重新加载 */
function selectCategory(id: string) {
  activeCategory.value = id
  const query: any = { ...route.query }
  if (id) query.categoryId = id
  else delete query.categoryId
  router.replace({ path: '/books', query })
  reload()
}

/**
 * F6：切换排序——同步写 URL query（与 selectCategory 同法：replace 保留既有
 * keyword/categoryId 等参数，可分享/可回退；sort 为空时移除键），并回到第 1 页重查。
 */
function selectSort(value: string) {
  sort.value = value
  const query: any = { ...route.query }
  if (value) query.sort = value
  else delete query.sort // 清空排序时移除键，保持地址干净
  router.replace({ path: '/books', query })
  reload()
}

/** 载入分类名录，并按路由 query 恢复已选分类 */
async function loadCategories() {
  categories.value = await portalApi.categories()
  if (route.query.categoryId) activeCategory.value = String(route.query.categoryId)
}

// 关键词 / 分类变化（如头部搜索、首页入口跳转）时重置页码并刷新列表
watch(() => route.query.keyword, () => { current.value = 1; load() })
watch(() => route.query.categoryId, (v) => { activeCategory.value = v ? String(v) : ''; current.value = 1; load() })
// F6：排序随路由变化（浏览器回退/前进、外部入口带 ?sort=）时同步本地状态并刷新；
// selectSort 已先行更新本地值，watch 命中相同值时跳过，避免双重请求
watch(() => route.query.sort, (v) => {
  const next = typeof v === 'string' && SORTS.includes(v) ? v : 'update'
  if (sort.value !== next) { sort.value = next; current.value = 1; load() }
})

onMounted(async () => {
  // F6：从路由 query 恢复排序（分享 URL 直达 ?sort=new 生效）；非法值回退默认
  const qs = route.query.sort
  if (typeof qs === 'string' && SORTS.includes(qs)) sort.value = qs
  await loadCategories()
  load()
})
</script>

<style scoped>
/* 本页特有：页签行内的功能小标签（ui 轨 12px，非眉题、无大写与加宽字距） */
.filter-label {
  align-self: center;
  flex-shrink: 0;
  margin-right: 8px;
  padding-left: 2px;
  color: var(--color-muted);
  font-family: var(--font-ui);
  font-size: 12px;
}
/* 排序、分类两条页签行之间的呼吸 */
.chip-row + .chip-row { margin-top: 12px; }
/* 页签区与书卡网格之间留白 */
.book-grid { margin-top: 28px; }
</style>
