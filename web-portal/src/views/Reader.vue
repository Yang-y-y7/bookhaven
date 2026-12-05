<template>
  <!-- F7：夜档阅读环境——阅读器选「夜间」纸面时给页面环境挂 theme-night-env 类
       （深色底样式定义在 style.css，走 --rs-* 字面令牌体系），工具行/章末区随环境
       转深，消除「黑纸浮在白报纸上」的割裂；纸张/护眼摘除类，环境恢复米白 -->
  <div class="reader-page" :class="{ 'theme-night-env': theme === 'night' }" v-loading="loading">
    <!-- 阅读工具行：重墨线压底，左书籍定位 / 右阅读操作（全局 .reader-toolbar）。
         F2：字号组包一层 .font-size-group 以便窄屏整体归行——桌面版留在右组（desktop），
         移动版复制一份随左组书名后（mobile），显隐互换规则全部收在 style.css 820px 断点内 -->
    <div class="reader-toolbar">
      <div class="toolbar-left">
        <el-button text :icon="Back" @click="backToBook">返回详情</el-button>
        <span class="book-name">{{ chapter?.bookTitle || '' }}</span>
        <span v-if="chapter" class="toolbar-meta">· 第 {{ chapter.chapterNo }} 章</span>
        <!-- 移动版字号组：桌面隐藏（style.css 基础规则），≤820px 显示并归入第一行 -->
        <span class="font-size-group font-size-group-mobile">
          <el-button text size="small" @click="fontSize = Math.max(14, fontSize - 1)">A-</el-button>
          <!-- F26：字号读数 aria-live，调字号时读屏播报当前值 -->
          <span class="font-size-label" aria-live="polite">{{ fontSize }}px</span>
          <el-button text size="small" @click="fontSize = Math.min(24, fontSize + 1)">A+</el-button>
        </span>
      </div>
      <div class="toolbar-right">
        <!-- 字号步进：14–24px，跟随本地存储（桌面版，≤820px 隐藏） -->
        <span class="font-size-group font-size-group-desktop">
          <el-button text size="small" @click="fontSize = Math.max(14, fontSize - 1)">A-</el-button>
          <!-- F26：同上，桌面版读数同步声明 live region -->
          <span class="font-size-label" aria-live="polite">{{ fontSize }}px</span>
          <el-button text size="small" @click="fontSize = Math.min(24, fontSize + 1)">A+</el-button>
        </span>
        <!-- 三主题：只切换阅读面 surface（背景/字色），排版始终一致 -->
        <el-radio-group v-model="theme" size="small" class="reader-theme-group">
          <el-radio-button value="paper">纸张</el-radio-button>
          <el-radio-button value="eyecare">护眼</el-radio-button>
          <el-radio-button value="night">夜间</el-radio-button>
        </el-radio-group>
        <el-button text :icon="List" @click="drawer = true">目录</el-button>
      </div>
    </div>

    <template v-if="chapter">
      <!-- 阅读纸面：压印阴影 + 17px/2.1 行距 + 段首缩进 2em + 两端对齐（全局 .reader-content）。
           F5：正文包一层 .reader-body 做栏宽约束（DESIGN.md §4 栏宽上限 38em），
           纸面宽度与投影不变，标题/副题/正文统一居中限宽 -->
      <article class="reader-content" :class="theme === 'paper' ? '' : 'theme-' + theme" :style="{ fontSize: fontSize + 'px' }">
        <div class="reader-body">
          <h1>{{ chapter.title }}</h1>
          <div class="chapter-sub">{{ chapter.bookTitle }} · 第 {{ chapter.chapterNo }} 章 · {{ chapter.wordCount }} 字</div>
          <p v-for="(p, idx) in paragraphs" :key="idx">{{ p }}</p>
        </div>
      </article>
      <!-- 章末导航：上一章描边 / 下一章砖红主按钮（箭头经伪元素与文字留距）。
           F23：末章灰死——当前章已是最后一章时按钮降级为「已更至最新」，
           保留 disabled + title 提示，不再是文案与状态无关的「死」下一章 -->
      <div class="reader-bottom">
        <el-button size="large" class="btn-prev" :disabled="!chapter.prevChapterId" @click="go(chapter.prevChapterId)">上一章</el-button>
        <el-button
          size="large"
          type="primary"
          class="btn-next"
          :disabled="isLastChapter"
          :title="isLastChapter ? '已经是最新一章' : undefined"
          @click="go(chapter.nextChapterId)"
        >
          {{ isLastChapter ? '已更至最新' : '下一章' }}
        </el-button>
      </div>
    </template>

    <!-- 付费墙：接口返回 60001 时进来。积分消费闭环的入口就在这里，而不是个人中心。 -->
    <div v-else-if="locked && !loading" class="unlock-panel">
      <div class="unlock-lock"><el-icon :size="40"><Lock /></el-icon></div>
      <h2>本章是付费章节</h2>
      <p class="unlock-desc">用积分解锁后即可继续阅读；权益到期后需要重新解锁。</p>
      <!-- F24：登录态显示实时余额——读者在点按钮前就能判断积分够不够；
           数据只在登录 + 面板出现时拉取，失败静默隐藏该行（见 loadPointsBalance） -->
      <p v-if="pointsBalance !== null" class="unlock-balance">当前积分 <strong>{{ formatNumber(pointsBalance) }}</strong></p>

      <div v-if="store.isLoggedIn" class="unlock-actions">
        <el-button
          v-if="chapterGoods"
          type="primary"
          size="large"
          :loading="unlocking === 'CHAPTER'"
          :disabled="unlocking !== null"
          @click="unlock('CHAPTER')"
        >
          解锁本章 · {{ chapterGoods.pointsPrice }} 积分
        </el-button>
        <el-button
          v-if="bookGoods && bookId"
          size="large"
          :loading="unlocking === 'BOOK'"
          :disabled="unlocking !== null"
          @click="unlock('BOOK')"
        >
          整书畅读 · {{ bookGoods.pointsPrice }} 积分
        </el-button>
        <p v-if="!chapterGoods && !bookGoods" class="unlock-tip">暂无可用的解锁商品，请联系管理员。</p>
        <!-- F7：configJson 安全解析出 note 展示，解析失败/无 note 回退「详见兑换说明」，不再直出 JSON 原文 -->
        <p v-else class="unlock-tip">
          <span v-if="chapterGoods">{{ chapterGoods.name }} · {{ formatConfigNote(chapterGoods.configJson) }}</span>
          <span v-if="chapterGoods && bookGoods && bookId"> ｜ </span>
          <span v-if="bookGoods && bookId">{{ bookGoods.name }} · {{ formatConfigNote(bookGoods.configJson) }}</span>
        </p>
        <p v-if="bookGoods && !bookId" class="unlock-tip">从书籍详情进入可一次性解锁整本。</p>
      </div>

      <div v-else class="unlock-actions">
        <el-button type="primary" size="large" @click="goLogin">登录后解锁</el-button>
        <p class="unlock-tip">登录后可用积分解锁，解锁会绑定到你的账号。</p>
      </div>

      <el-button text class="unlock-back" @click="backToBook">返回书籍详情</el-button>
    </div>

    <div v-else-if="!loading" class="empty-state">
      <p>{{ error || '章节不存在或暂时无法阅读' }}</p>
      <el-button type="primary" plain @click="backToBook">返回书籍详情</el-button>
    </div>

    <!-- 目录抽屉：行式目录，当前章砖红标线（新闻页签式）。
         F13：VIP 章节行复用 BookDetail 的 vip-cell 结构（锁图标 + VIP 文字），
         样式同源全局 style.css 的 .catalog-item .vip-cell，两页视觉自动一致 -->
    <el-drawer v-model="drawer" title="目录" size="360px">
      <div v-for="c in catalog" :key="c.id" class="catalog-item" :class="{ 'is-current': c.id === chapter?.id }" @click="go(c.id)">
        <span class="catalog-name">{{ c.title }}</span>
        <span v-if="c.isVip" class="vip-cell"><el-icon><Lock /></el-icon>VIP</span>
        <span v-else>{{ c.wordCount }} 字</span>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：「阅读纸面」版面（design.md §8.1）：重墨线工具行 + 纸面正文
 * （17px/2.1 行距/段首缩进 2em/两端对齐），章末上一章/下一章导航；
 * 纸张/护眼/夜间三主题只切换 surface 令牌，不改排版。
 * 章节正文渲染、上一章/下一章导航、真实阅读进度上报（停留时长 + 滚动深度，
 * 触发 CHAPTER_READ 统计事件；F10：不再使用 0.01/30 秒假数据，切章/页面隐藏/
 * 离开页面时结算上报）。
 * 付费章节：接口返回业务码 60001（本章节需要解锁后阅读）时展示积分解锁面板，
 * 解锁成功后就地重新加载正文，不打断阅读路径。
 */

import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back, List, Lock } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { portalApi } from '../api/portal'
import { useUserStore } from '../stores/user'
import { formatConfigNote, formatNumber } from '../utils/format'

const route = useRoute()
const router = useRouter()
const store = useUserStore()
const chapter = ref<any>(null)
const catalog = ref<any[]>([])
const loading = ref(false)
const error = ref('')
const drawer = ref(false)
const fontSize = ref(Number(localStorage.getItem('rv_reader_font') || 17))
// 阅读主题：纸张/护眼/夜间；兼容旧版夜间开关的存储键
const theme = ref(localStorage.getItem('rv_reader_theme') || (localStorage.getItem('rv_reader_night') === '1' ? 'night' : 'paper'))

// 付费墙状态：locked 只在业务码 60001 时置位，与"章节不存在/网络失败"分开
const locked = ref(false)
const unlocking = ref<'CHAPTER' | 'BOOK' | null>(null)
const goodsList = ref<any[]>([])

const chapterId = computed(() => String(route.params.chapterId || ''))
// 整书畅读的目标书籍：由书籍详情页跳转时带过来，直接访问章节 URL 时为空
const bookId = computed(() => String(route.query.bookId || ''))

// ---- F10：真实进度上报状态（非响应式，不参与渲染） ----
// 当前章节进入时刻（毫秒时间戳）；0 表示「无待结算停留」（已上报或未进入章节）
let enterAt = 0
// 本次停留期间记录的最大滚动比例（0–1）
let maxScrollRatio = 0
// 滚动节流时间戳：滚动事件高频触发，2s 节流足够记录最大值
let lastScrollAt = 0

const paragraphs = computed(() => {
  const text = chapter.value?.content || ''
  return text.split(/\n+/).map((p: string) => p.trim()).filter(Boolean)
})

/** 同类商品取最低价，同价取 id 最小——保证任何时候「解锁本章」的价格都是确定的。 */
function pickGoods(keyword: 'CHAPTER' | 'BOOK') {
  return goodsList.value
    .filter((g: any) => String(g.type || '').toUpperCase().includes(keyword))
    .sort((a: any, b: any) => Number(a.pointsPrice) - Number(b.pointsPrice) || Number(a.id) - Number(b.id))[0] || null
}
const chapterGoods = computed(() => pickGoods('CHAPTER'))
const bookGoods = computed(() => pickGoods('BOOK'))

/**
 * F23：是否末章——数据源两路印证：① chapter 接口的 nextChapterId 为空（后端按目录
 * 链生成，与原禁用态同一判据）；② 目录已加载时再对目录末位 id 兜底，防单链数据缺口。
 * 后端书籍无连载完结态字段（book.status 是审核生命周期 DRAFT/ON_SHELF 等），
 * 故文案统一「已更至最新」，不显「已完结」。
 */
const isLastChapter = computed(() => {
  const cur = chapter.value
  if (!cur) return false
  if (!cur.nextChapterId) return true
  const last = catalog.value[catalog.value.length - 1]
  return !!last && String(last.id) === String(cur.id)
})

// F24：解锁面板余额——null 表示「未拉到 / 未登录」，模板据此静默隐藏该行
const pointsBalance = ref<number | null>(null)

/** F24：拉取当前积分账户余额（与 Profile 同一个 /portal/points/account 接口）；失败静默，不阻塞解锁主路径。 */
async function loadPointsBalance() {
  try {
    const account: any = await portalApi.pointsAccount()
    pointsBalance.value = Number(account?.balance ?? 0)
  } catch {
    pointsBalance.value = null
  }
}

/**
 * F25：回顶滚动尊重系统「减少动态效果」偏好（DESIGN.md §7 / Floor 规则 7）——
 * matchMedia 命中 prefers-reduced-motion: reduce 时改用 behavior:'auto' 瞬时定位，
 * 否则保持 'smooth' 平滑滚动；切章回顶统一走此函数。
 */
function scrollToTop() {
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  window.scrollTo({ top: 0, behavior: reduceMotion ? 'auto' : 'smooth' })
}

async function load(id: string) {
  if (!id) return
  // F10：切章前先结算上一章的真实停留（首次进入/付费墙态时无上一章，空转返回）
  await flushProgress()
  loading.value = true
  error.value = ''
  locked.value = false
  try {
    const data: any = await portalApi.chapter(id)
    chapter.value = data
    // F10：进入新章节——重新计时并清零滚动记录；进度上报改为切章/离开页面时结算，
    // 删除原「打开章节即发 0.01 / 30 秒」的假数据上报
    enterAt = Date.now()
    maxScrollRatio = 0
    if (route.params.chapterId !== id) {
      await router.replace({ path: `/read/${id}`, query: route.query })
    }
    if (!catalog.value.length || catalog.value[0]?.id !== data.id) {
      await loadCatalog(data.bookId)
    }
    scrollToTop()
  } catch (e: any) {
    chapter.value = null
    // 60001 由拦截器挂在 bizCode 上：这是"付费未解锁"，不是加载失败
    if (e?.bizCode === 60001) {
      locked.value = true
      // 未登录时面板只需要「登录后解锁」按钮：查解锁商品要登录态，匿名发这个请求只会换来 401
      if (store.isLoggedIn) {
        await Promise.all([loadUnlockGoods(), loadPointsBalance()])
      }
      // 有书籍上下文就顺手拉目录：锁着也能翻目录，找免费章继续读
      if (bookId.value) await loadCatalog(bookId.value)
    } else {
      error.value = e?.message || '章节加载失败'
    }
  } finally {
    loading.value = false
  }
}

async function loadUnlockGoods() {
  try {
    goodsList.value = await portalApi.goods()
  } catch (e) {
    goodsList.value = []
  }
}

async function unlock(kind: 'CHAPTER' | 'BOOK') {
  const goods = kind === 'CHAPTER' ? chapterGoods.value : bookGoods.value
  if (!goods || unlocking.value !== null) return
  const targetId = kind === 'CHAPTER' ? chapterId.value : bookId.value
  if (!targetId) {
    ElMessage.warning('缺少书籍信息，请从书籍详情页进入后再解锁整本')
    return
  }
  unlocking.value = kind
  try {
    // 幂等键一次确认一个：重复点击由 pending 锁挡在发起之前
    await portalApi.exchange({ goodsId: goods.id, targetId, idempotencyKey: newIdempotencyKey() })
    ElMessage.success('解锁成功，正在打开正文')
    // 权益已落库，重新拉正文即可（付费墙按当前读者实时校验，不需要等缓存过期）
    await load(chapterId.value)
  } catch (e) {
    // 失败文案（积分不足 / 售罄 / 限流）由 http 拦截器统一提示，这里不重复弹
  } finally {
    unlocking.value = null
  }
}

function goLogin() {
  const redirect = encodeURIComponent(route.fullPath)
  router.push(`/login?redirect=${redirect}`)
}

async function loadCatalog(bookId: string) {
  try {
    catalog.value = await portalApi.chapters(bookId)
  } catch (e) {
    catalog.value = []
  }
}
/**
 * F10：滚动深度记录——passive 监听 + 2s 节流，只抬升本次停留的最大滚动比例（0–1）。
 * 无滚动空间（短章节）时比例保持 0，上报时如实写 0。
 */
function onScroll() {
  const now = Date.now()
  if (now - lastScrollAt < 2000) return
  lastScrollAt = now
  const doc = document.documentElement
  const scrollable = doc.scrollHeight - doc.clientHeight
  if (scrollable <= 0) return
  const ratio = (window.scrollY || doc.scrollTop || 0) / scrollable
  if (ratio > maxScrollRatio) maxScrollRatio = ratio
}

/**
 * F10：真实进度上报——结算「当前章节停留秒数 + 本次最大滚动深度」并写入进度接口。
 * 上报时机：切章前（load 顶部）/ 页面转入后台（visibilitychange hidden）/ 组件卸载；
 * 接口与调用契约不变（仍是 PUT /portal/read-record 同一接口、同一字段），只改值为真实。
 * 停留秒数取简单方案：按进入时间差直算，不扣除页面不可见时间——隐藏瞬间即会触发
 * 一次结算、回前台重新计时，长挂后台的虚增已被切开，误差可控；单次上限 1800s 防悬挂虚增。
 * progress 取本次停留记录的最大滚动比例（0–1，保留两位小数），无滚动时如实上报 0。
 */
async function flushProgress() {
  if (!store.isLoggedIn || !chapter.value || enterAt === 0) return
  const readSeconds = Math.min(1800, Math.round((Date.now() - enterAt) / 1000))
  const progress = Math.round(Math.min(1, Math.max(0, maxScrollRatio)) * 100) / 100
  // 结算即重置：同一段停留只上报一次；转前台时由 onVisibilityChange 重新开启一段
  enterAt = 0
  maxScrollRatio = 0
  if (readSeconds <= 0 && progress <= 0) return // 停留不足 1 秒且无滚动：无有效增量，免一次空写
  try {
    await portalApi.saveRecord({
      bookId: chapter.value.bookId,
      chapterId: chapter.value.id,
      chapterNo: chapter.value.chapterNo,
      progress,
      readSeconds
    })
  } catch (e) {
    // reading should never be blocked by progress sync
  }
}

/**
 * F10：页面可见性切换——转后台即结算一次停留（切签/最小化的时间不再虚增阅读秒数）；
 * 回前台时若上一段停留已结算（enterAt=0），重新计时开启新一段停留。
 */
function onVisibilityChange() {
  if (document.visibilityState === 'hidden') {
    flushProgress()
  } else if (chapter.value && enterAt === 0) {
    enterAt = Date.now()
    maxScrollRatio = 0
  }
}

function go(id?: string) {
  if (!id) return
  drawer.value = false
  // 带上 bookId：切章后仍能提供「整书畅读」，也不至于丢掉书籍上下文
  router.push({ path: `/read/${id}`, query: bookId.value ? { bookId: bookId.value } : {} })
}
function backToBook() {
  const target = chapter.value?.bookId || bookId.value
  if (target) router.push(`/book/${target}`)
  else router.push('/books')
}

/** 优先 crypto.randomUUID；不支持时降级为时间戳 + 随机串（仍满足列宽限制）。 */
function newIdempotencyKey(): string {
  const webCrypto = (globalThis as any).crypto
  if (webCrypto && typeof webCrypto.randomUUID === 'function') {
    return webCrypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`
}

watch(fontSize, (v) => localStorage.setItem('rv_reader_font', String(v)))
watch(theme, (v) => localStorage.setItem('rv_reader_theme', String(v)))
watch(() => route.params.chapterId, (id) => { if (id) load(String(id)) })

onMounted(() => {
  // F10：滚动深度记录（passive）与页面隐藏结算监听，卸载时成对移除
  window.addEventListener('scroll', onScroll, { passive: true })
  document.addEventListener('visibilitychange', onVisibilityChange)
  load(String(route.params.chapterId))
})

// F10：离开阅读页（路由切走/刷新前的组件卸载）前结算本次真实停留（异步发送，不阻塞卸载）
onBeforeUnmount(() => {
  window.removeEventListener('scroll', onScroll)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  flushProgress()
})
</script>

<style scoped>
/* ============================================================
   阅读纸面（Reader）页面级样式
   纸面排版（压印阴影 / 17px / 行距 / 段首缩进 / 三主题 --rs-* 令牌）
   由 style.css 全局提供，这里只写工具行、章末导航、目录抽屉与
   付费墙的本页特有样式；颜色一律走 var(--color-*) 令牌。
   ============================================================ */

/* 工具行左右分组（重墨线压底来自全局 .reader-toolbar） */
.toolbar-left, .toolbar-right { display: flex; align-items: center; gap: 10px; }
.toolbar-meta { font-variant-numeric: tabular-nums; }

/* 当前字号读数：ui 轨等宽数字，固定宽度防步进抖动 */
.font-size-label { min-width: 46px; text-align: center; font-size: 12px; font-variant-numeric: tabular-nums; }

/* 章末导航：箭头独立成符并与文字留距，不与文字粘连 */
.btn-prev::before { content: "←"; margin-right: 8px; }
.btn-next::after { content: "→"; margin-left: 8px; }

/* 目录抽屉：章节名吃满行宽；当前章砖红标线（新闻页签式） */
.catalog-name { flex: 1; min-width: 0; }
.catalog-item.is-current { color: var(--color-accent); border-bottom-color: var(--color-accent); font-weight: 600; }

/* 付费墙（解锁面板）：直角分区纸面板 + 压印阴影，不圆角、不发光 */
.unlock-panel {
  max-width: 560px; margin: 48px auto; padding: 40px 32px; text-align: center;
  background: var(--color-paper-2); border: 1px solid var(--color-rule);
  box-shadow: 4px 4px 0 var(--color-paper-3);
}
.unlock-lock { display: flex; justify-content: center; color: var(--color-accent); }
.unlock-panel h2 { margin: 14px 0 8px; font-family: var(--font-display); font-size: 24px; font-weight: 700; }
.unlock-desc { margin: 0 0 22px; color: var(--color-muted); font-size: 13px; }
/* F24：余额行——负上边距贴住 desc、ui 轨小字；数字用油墨粗体（F16 配额：非关键值
   不再叠加砖红，砖红留给解锁主行动按钮），等宽数字防跳位 */
.unlock-balance { margin: -14px 0 22px; color: var(--color-muted); font-size: 13px; font-family: var(--font-ui); }
.unlock-balance strong { color: var(--color-ink); font-weight: 700; font-variant-numeric: tabular-nums; }
.unlock-actions { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.unlock-actions .el-button { margin-left: 0; min-width: 220px; }
.unlock-tip { margin: 4px 0 0; color: var(--color-muted); font-size: 12px; }
.unlock-back { margin-top: 18px; color: var(--color-muted); }
</style>
