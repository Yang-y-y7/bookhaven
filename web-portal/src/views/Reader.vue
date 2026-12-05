<template>
  <div class="reader-page" v-loading="loading">
    <div class="reader-toolbar">
      <div style="display:flex;align-items:center;gap:14px;">
        <el-button text :icon="Back" @click="backToBook">返回详情</el-button>
        <span class="book-name">{{ chapter?.bookTitle || '' }}</span>
        <span v-if="chapter">· 第 {{ chapter.chapterNo }} 章</span>
      </div>
      <div style="display:flex;align-items:center;gap:8px;">
        <el-button text size="small" @click="fontSize = Math.max(14, fontSize - 1)">A-</el-button>
        <span style="font-size:11px;">{{ fontSize }}px</span>
        <el-button text size="small" @click="fontSize = Math.min(24, fontSize + 1)">A+</el-button>
        <el-switch v-model="night" active-text="夜间" style="margin-left:8px;" />
        <el-button text :icon="List" @click="drawer = true">目录</el-button>
      </div>
    </div>

    <template v-if="chapter">
      <article class="reader-content" :class="{ night }" :style="{ fontSize: fontSize + 'px' }">
        <h1>{{ chapter.title }}</h1>
        <div class="chapter-sub">{{ chapter.bookTitle }} · 第 {{ chapter.chapterNo }} 章 · {{ chapter.wordCount }} 字</div>
        <p v-for="(p, idx) in paragraphs" :key="idx">{{ p }}</p>
      </article>
      <div class="reader-bottom">
        <el-button size="large" :disabled="!chapter.prevChapterId" @click="go(chapter.prevChapterId)">← 上一章</el-button>
        <el-button size="large" :disabled="!chapter.nextChapterId" type="primary" @click="go(chapter.nextChapterId)">下一章 →</el-button>
      </div>
    </template>

    <!-- 付费墙：接口返回 60001 时进来。积分消费闭环的入口就在这里，而不是个人中心。 -->
    <div v-else-if="locked && !loading" class="unlock-panel">
      <div class="unlock-lock">🔒</div>
      <h2>本章是付费章节</h2>
      <p class="unlock-desc">用积分解锁后即可继续阅读；权益到期后需要重新解锁。</p>

      <div v-if="store.isLoggedIn" class="unlock-actions">
        <el-button
          v-if="chapterGoods"
          type="primary"
          size="large"
          round
          :loading="unlocking === 'CHAPTER'"
          :disabled="unlocking !== null"
          @click="unlock('CHAPTER')"
        >
          解锁本章 · {{ chapterGoods.pointsPrice }} 积分
        </el-button>
        <el-button
          v-if="bookGoods && bookId"
          size="large"
          round
          :loading="unlocking === 'BOOK'"
          :disabled="unlocking !== null"
          @click="unlock('BOOK')"
        >
          整书畅读 · {{ bookGoods.pointsPrice }} 积分
        </el-button>
        <p v-if="!chapterGoods && !bookGoods" class="unlock-tip">暂无可用的解锁商品，请联系管理员。</p>
        <p v-else class="unlock-tip">
          <span v-if="chapterGoods">{{ chapterGoods.name }} · {{ chapterGoods.configJson || '解锁本章' }}</span>
          <span v-if="chapterGoods && bookGoods && bookId"> ｜ </span>
          <span v-if="bookGoods && bookId">{{ bookGoods.name }} · {{ bookGoods.configJson || '整本畅读' }}</span>
        </p>
        <p v-if="bookGoods && !bookId" class="unlock-tip">从书籍详情进入可一次性解锁整本。</p>
      </div>

      <div v-else class="unlock-actions">
        <el-button type="primary" size="large" round @click="goLogin">登录后解锁</el-button>
        <p class="unlock-tip">登录后可用积分解锁，解锁会绑定到你的账号。</p>
      </div>

      <el-button text class="unlock-back" @click="backToBook">返回书籍详情</el-button>
    </div>

    <div v-else-if="!loading" class="empty-state">
      <p>{{ error || '章节不存在或暂时无法阅读' }}</p>
      <el-button type="primary" plain @click="backToBook">返回书籍详情</el-button>
    </div>

    <el-drawer v-model="drawer" title="目录" size="360px">
      <div v-for="c in catalog" :key="c.id" class="catalog-item" :style="{ borderColor: c.id === chapter?.id ? '#c98a63' : 'transparent' }" @click="go(c.id)">
        <span style="flex:1;">{{ c.title }}</span>
        <span v-if="c.isVip">🔒</span>
        <span v-else>{{ c.wordCount }} 字</span>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：阅读器页：章节正文渲染、上一章/下一章导航、自动上报阅读进度（触发 CHAPTER_READ 统计事件）。
 * 付费章节：接口返回业务码 60001（本章节需要解锁后阅读）时展示积分解锁面板，
 * 解锁成功后就地重新加载正文，不打断阅读路径。
 */

import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back, List } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { portalApi } from '../api/portal'
import { useUserStore } from '../stores/user'

const route = useRoute()
const router = useRouter()
const store = useUserStore()
const chapter = ref<any>(null)
const catalog = ref<any[]>([])
const loading = ref(false)
const error = ref('')
const drawer = ref(false)
const fontSize = ref(Number(localStorage.getItem('rv_reader_font') || 17))
const night = ref(localStorage.getItem('rv_reader_night') === '1')

// 付费墙状态：locked 只在业务码 60001 时置位，与"章节不存在/网络失败"分开
const locked = ref(false)
const unlocking = ref<'CHAPTER' | 'BOOK' | null>(null)
const goodsList = ref<any[]>([])

const chapterId = computed(() => String(route.params.chapterId || ''))
// 整书畅读的目标书籍：由书籍详情页跳转时带过来，直接访问章节 URL 时为空
const bookId = computed(() => String(route.query.bookId || ''))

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

async function load(id: string) {
  if (!id) return
  loading.value = true
  error.value = ''
  locked.value = false
  try {
    const data: any = await portalApi.chapter(id)
    chapter.value = data
    if (route.params.chapterId !== id) {
      await router.replace({ path: `/read/${id}`, query: route.query })
    }
    if (!catalog.value.length || catalog.value[0]?.id !== data.id) {
      await loadCatalog(data.bookId)
    }
    await saveProgress()
    window.scrollTo({ top: 0, behavior: 'smooth' })
  } catch (e: any) {
    chapter.value = null
    // 60001 由拦截器挂在 bizCode 上：这是"付费未解锁"，不是加载失败
    if (e?.bizCode === 60001) {
      locked.value = true
      // 未登录时面板只需要「登录后解锁」按钮：查解锁商品要登录态，匿名发这个请求只会换来 401
      if (store.isLoggedIn) await loadUnlockGoods()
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
async function saveProgress() {
  if (!store.isLoggedIn || !chapter.value) return
  try {
    await portalApi.saveRecord({
      bookId: chapter.value.bookId,
      chapterId: chapter.value.id,
      chapterNo: chapter.value.chapterNo,
      progress: 0.01,
      readSeconds: 30
    })
  } catch (e) {
    // reading should never be blocked by progress sync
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
watch(night, (v) => localStorage.setItem('rv_reader_night', v ? '1' : '0'))
watch(() => route.params.chapterId, (id) => { if (id) load(String(id)) })

onMounted(() => {
  load(String(route.params.chapterId))
})
</script>

<style scoped>
.unlock-panel {
  max-width: 560px;
  margin: 48px auto;
  padding: 40px 28px;
  text-align: center;
  background: var(--rv-card);
  border: 1px solid var(--rv-line);
  border-radius: 16px;
}
.unlock-lock { font-size: 34px; line-height: 1; }
.unlock-panel h2 { margin: 14px 0 8px; font-size: 20px; }
.unlock-desc { margin: 0 0 22px; color: var(--rv-muted); font-size: 13px; }
.unlock-actions { display: flex; flex-direction: column; align-items: center; gap: 12px; }
.unlock-actions .el-button { margin-left: 0; min-width: 220px; }
.unlock-tip { margin: 4px 0 0; color: var(--rv-muted); font-size: 12px; }
.unlock-back { margin-top: 18px; color: var(--rv-muted); }
</style>
