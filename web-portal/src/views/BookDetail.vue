<template>
  <div v-loading="loading">
    <template v-if="book">
      <!-- 版面上半：书影（版面唯一彩色实物，压印阴影）+ 版本信息栏 -->
      <div class="detail-grid">
        <div>
          <el-image :src="book.coverUrl" fit="cover" class="detail-cover">
            <template #error>
              <div class="detail-cover book-cover placeholder"><span>{{ (book.title || '书')[0] }}</span></div>
            </template>
          </el-image>
        </div>
        <div class="detail-info">
          <!-- 书名：书评版大标题（display 轨 38px，全局 .detail-info h1） -->
          <h1>{{ book.title }}</h1>
          <!-- 版本信息行：作者 / 篇幅 / 流量（ui 轨小字，tabular-nums） -->
          <div class="detail-meta">
            <span>{{ book.authorName }}</span>
            <span>·</span>
            <span>{{ book.chapterCount }} 章</span>
            <span>·</span>
            <span>{{ formatNumber(book.wordCount) }} 字</span>
            <span>·</span>
            <span>{{ formatNumber(book.visitCount) }} 次阅读</span>
          </div>
          <!-- 栏目签：分类描边签 + VIP 油墨反白签（砖红只留给关键分值） -->
          <div class="detail-tags">
            <el-tag effect="plain">{{ book.categoryName }}</el-tag>
            <el-tag v-if="book.isVip" effect="dark" class="tag-vip">VIP</el-tag>
          </div>
          <!-- 评分概览：星级 + 砖红关键分值 + 人数小字（星星统一走砖红 token，禁 EP 默认橙黄）。
               F3：与 BookCard 的 score>0 策略对齐——没有真实评分（ratingCount=0）时不渲染
               星级与分值大字，避免「砖红 0.0」形似差评误导读者；有评分时保持原样 -->
          <div v-if="Number(book.ratingCount || 0) > 0" class="detail-score">
            <el-rate
              :model-value="Number(book.score || 0)"
              disabled
              allow-half
              :colors="['var(--color-accent)', 'var(--color-accent)', 'var(--color-accent)']"
              void-color="var(--color-rule)"
            />
            <strong>{{ Number(book.score || 0).toFixed(1) }}</strong>
            <span class="score-sub">{{ book.ratingCount }} 人评分</span>
          </div>
          <!-- F3：零评分引导文案（body 轨），替代 0 星 + 0.0 大字的裸显 -->
          <p v-else class="score-empty">还没有读者评分，读完来打第一个分</p>
          <!-- 书评正文：两端对齐（全局 .detail-intro） -->
          <p class="detail-intro">{{ book.intro }}</p>
          <!-- 行动区：砖红主按钮 + 描边次按钮（全直角） -->
          <div class="detail-actions">
            <el-button type="primary" size="large" @click="startRead">开始阅读</el-button>
            <el-button v-if="record" size="large" plain @click="continueRead">继续阅读 · 第 {{ record.chapterNo }} 章</el-button>
            <el-button size="large" plain :loading="shelfLoading" @click="addShelf">
              {{ inShelf ? '已在书架' : '加入书架' }}
            </el-button>
          </div>
          <!-- 我的打分行：ui 轨说明文字 + 星级（星星同样砖红化，与上方概览一致） -->
          <div class="detail-rate">
            <span class="rate-label">给这本书打分</span>
            <el-rate
              v-model="myScore"
              :colors="['var(--color-accent)', 'var(--color-accent)', 'var(--color-accent)']"
              void-color="var(--color-rule)"
              @change="submitRating"
            />
          </div>
          <!-- 统计行：大数字走重墨线夹持（全局 .detail-stats）。
               F12：四格中「章数/字数/阅读量」与上方 detail-meta 重复，替换为本接口独有的
               增量信息——最近更新（updateTime）与阅读模式（isVip），评分人数保留；meta 行不变。
               「完结状态」无可靠数据源：book.status 是审核生命周期（DRAFT/PENDING_REVIEW/
               ON_SHELF/OFF_SHELF）而非连载完结态，故不设完结格（取舍依据）。 -->
          <div class="detail-stats">
            <div><strong>{{ formatUpdateTime(book.updateTime) }}</strong><span>最近更新</span></div>
            <div><strong>{{ book.ratingCount }}</strong><span>评分人数</span></div>
            <div><strong>{{ book.isVip ? 'VIP' : '免费' }}</strong><span>阅读模式</span></div>
          </div>
        </div>
      </div>

      <!-- 目录：发丝线行式双栏（全局 .catalog / .catalog-item） -->
      <section class="section">
        <div class="section-head">
          <div><h2>目录<span class="count">共 {{ chapters.length }} 章</span></h2><p>点击章节开始阅读</p></div>
        </div>
        <!-- F8：目录行用 router-link（a 标签），键盘 Tab 可达、回车可跳；跳转目标与原 click 一致 -->
        <div class="catalog">
          <!-- F22：v-for 改走 visibleChapters 切片，大目录默认只渲染前 50 章 -->
          <router-link
            v-for="c in visibleChapters"
            :key="c.id"
            :to="`/read/${c.id}?bookId=${bookId}`"
            class="catalog-item"
            :class="{ 'is-read': String(c.id) === lastReadChapterId }"
          >
            <span class="catalog-name">{{ c.title }}</span>
            <span v-if="c.isVip" class="vip-cell"><el-icon><Lock /></el-icon>VIP</span>
            <span v-else>{{ c.wordCount }} 字</span>
          </router-link>
        </div>
        <!-- F22：防真实采集 500+ 章一次性渲染卡顿——超出 50 章时收在「展开全部」后，
             点击才全量渲染；≤50 章不出现此按钮，行为不变 -->
        <div v-if="chapters.length > CATALOG_PREVIEW_LIMIT && !showAllChapters" class="catalog-expand">
          <button type="button" @click="showAllChapters = true">展开全部 {{ chapters.length }} 章</button>
        </div>
      </section>

      <!-- 读者来信：投稿台 + 来信列；楼中楼走左栏发丝线缩进，不做卡中卡 -->
      <section class="section">
        <div class="section-head">
          <div><h2>读者评论<span class="count">共 {{ book.commentCount ?? commentTotal }} 条</span></h2><p>支持楼中楼回复</p></div>
        </div>
        <div class="comment-box">
          <!-- 投稿台：回复定位时占位符自动切换为「回复 @某人」 -->
          <div class="comment-compose">
            <el-input v-model="commentText" type="textarea" :rows="3" maxlength="1000" show-word-limit
              :placeholder="replyTarget ? `回复 @${replyTarget.nickname}：` : '写下你的阅读感受…'" />
            <div class="compose-side">
              <el-button v-if="replyTarget" text size="small" @click="clearReplyTarget">取消回复</el-button>
              <el-button type="primary" @click="submitComment">发表</el-button>
            </div>
          </div>
          <!-- 来信列：发丝线分行 -->
          <div v-for="t in threads" :key="t.id" class="comment-item">
            <div class="comment-head">
              <el-avatar :size="28" shape="square" :src="t.avatar">{{ (t.nickname || '书')[0] }}</el-avatar>
              <strong>{{ t.nickname }}</strong>
              <span>{{ t.createTime }}</span>
            </div>
            <p class="comment-content">{{ t.content }}</p>
            <div class="comment-actions">
              <!-- F4：已赞置灰锁定（.liked + aria-disabled），登录门与幂等见 like() -->
              <button @click="like(t)" :class="{ liked: isLiked(t.id) }" :aria-disabled="isLiked(t.id)"><el-icon><Pointer /></el-icon>{{ t.likeCount }}</button>
              <button @click="startReply(t)">回复</button>
              <button v-if="canDelete(t)" @click="removeComment(t)">删除</button>
            </div>
            <!-- 楼中楼：回复按时间正序，回复的回复带「回复 @某人」标记 -->
            <div v-if="t.replies?.length" class="reply-list">
              <div v-for="r in t.replies" :key="r.id" class="reply-item">
                <div class="comment-head">
                  <el-avatar :size="22" shape="square" :src="r.avatar">{{ (r.nickname || '书')[0] }}</el-avatar>
                  <strong>{{ r.nickname }}</strong>
                  <span v-if="r.replyToNickname" class="reply-to">回复 @{{ r.replyToNickname }}</span>
                  <span>{{ r.createTime }}</span>
                </div>
                <p class="comment-content">{{ r.content }}</p>
                <div class="comment-actions">
                  <!-- F4：楼内回复同款点赞锁定 -->
                  <button @click="like(r)" :class="{ liked: isLiked(r.id) }" :aria-disabled="isLiked(r.id)"><el-icon><Pointer /></el-icon>{{ r.likeCount }}</button>
                  <button @click="startReply(r, t)">回复</button>
                  <button v-if="canDelete(r)" @click="removeReply(t, r)">删除</button>
                </div>
              </div>
            </div>
          </div>
          <div v-if="threads.length === 0" class="empty-state comment-empty">还没有评论，来写第一条吧</div>
          <!-- 来信区尾行：加载更多 / 到底提示 -->
          <div v-if="threads.length" class="comment-foot">
            <el-button v-if="commentPage.current < commentPage.pages" text type="primary" @click="loadMore">加载更多评论</el-button>
            <span v-else class="no-more">没有更多了</span>
          </div>
        </div>
      </section>
    </template>
    <div v-else-if="!loading" class="empty-state">
      <p>书籍不存在或已下架</p>
      <el-button type="primary" plain @click="$router.push('/books')">回到书库</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：「书评版书页」版面（design.md §8.1）：书影 + 版本信息栏 → 简介 → 行动 → 统计 →
 * 章节目录（VIP 标记）→ 读者来信式评论；覆盖封面/评分概览、加入书架、开始/继续阅读；
 * 访问即触发详情限流接口。
 */

import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, Pointer } from '@element-plus/icons-vue'
import { portalApi } from '../api/portal'
import { useUserStore } from '../stores/user'
import { formatNumber } from '../utils/format'
import { confirmDanger } from '../utils/confirm'

const route = useRoute()
const router = useRouter()
const store = useUserStore()
const book = ref<any>(null)
const chapters = ref<any[]>([])
const threads = ref<any[]>([])
const commentPage = ref<any>({ current: 1, pages: 1 })
const commentText = ref('')
const replyTarget = ref<any>(null)
const myScore = ref(0)
const record = ref<any>(null)
const inShelf = ref(false)
const loading = ref(true)
const shelfLoading = ref(false)

const bookId = computed(() => String(route.params.id))
const canDelete = (c: any) => store.user?.id === c.userId || store.user?.roles?.includes('ADMIN')
// F8：目录「已读标线」数据源——阅读进度接口只返回最近一次阅读的章节（record.chapterId），
// 没有全量已读章节列表，因此只给「上次阅读到」的那一行加标线；未登录/无进度时不标。
const lastReadChapterId = computed(() => String(record.value?.chapterId ?? ''))

/* ---- F22：大目录渐进渲染 ----
 * 真实采集的书常有 500+ 章长目录，一次性渲染全部目录行（router-link）会明显卡顿；
 * 默认只切片渲染前 50 章，≤50 章行为不变，超出时展示「展开全部 N 章」按钮后全量渲染。 */
const CATALOG_PREVIEW_LIMIT = 50
const showAllChapters = ref(false)
// 未展开时只渲染前 50 条，防长目录一次性渲染卡顿
const visibleChapters = computed(() =>
  showAllChapters.value ? chapters.value : chapters.value.slice(0, CATALOG_PREVIEW_LIMIT)
)

/**
 * F12：最近更新时间格式化——ISO 串转「YYYY-MM-DD」，空值/解析失败回退「—」；
 * 仅本页统计行使用，与 Bookshelf 的 formatTime 同法，不进公共 utils。
 */
function formatUpdateTime(value?: string): string {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return '—'
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

async function load() {
  loading.value = true
  try {
    const [detail, chapterList, rating, commentPageResult] = await Promise.all([
      portalApi.bookDetail(bookId.value),
      portalApi.chapters(bookId.value),
      portalApi.rating(bookId.value),
      portalApi.comments(bookId.value, { current: 1, size: 10 })
    ])
    book.value = detail
    chapters.value = chapterList || []
    myScore.value = rating.myScore || 0
    threads.value = commentPageResult.records || []
    commentPage.value = { current: 1, pages: Math.ceil((commentPageResult.total || 0) / 10) }
    if (store.isLoggedIn) {
      record.value = await portalApi.readRecord(bookId.value).catch(() => null)
      const shelf: any[] = await portalApi.shelf().catch(() => [])
      inShelf.value = shelf.some((item) => item.book.id === bookId.value)
    }
  } catch (e) {
    book.value = null
  } finally {
    loading.value = false
  }
}
async function loadMore() {
  const next = commentPage.value.current + 1
  const page: any = await portalApi.comments(bookId.value, { current: next, size: 10 })
  // 顶层追加：楼内回复已随各自顶层全量返回
  threads.value = threads.value.concat(page.records || [])
  commentPage.value = { current: next, pages: Math.ceil((page.total || 0) / 10) }
}
function startRead() {
  const first = chapters.value[0]
  if (!first) return
  // 带上 bookId：阅读页据此提供「整书畅读」解锁选项
  router.push(`/read/${first.id}?bookId=${bookId.value}`)
}
function continueRead() {
  if (record.value?.chapterId) router.push(`/read/${record.value.chapterId}?bookId=${bookId.value}`)
  else startRead()
}
function requireLogin() {
  if (!store.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return false
  }
  return true
}
async function addShelf() {
  if (!requireLogin()) return
  if (inShelf.value) {
    await portalApi.removeShelf(bookId.value)
    inShelf.value = false
    ElMessage.success('已移出书架')
    return
  }
  shelfLoading.value = true
  try {
    await portalApi.addShelf(bookId.value)
    inShelf.value = true
    ElMessage.success('已加入书架')
  } finally {
    shelfLoading.value = false
  }
}
async function submitRating() {
  if (!requireLogin()) return
  try {
    const summary = await portalApi.rate(bookId.value, myScore.value)
    book.value.score = summary.average
    book.value.ratingCount = summary.count
    ElMessage.success('评分已更新')
  } catch (e) {
    // interceptor handles
  }
}
function startReply(target: any, thread?: any) {
  if (!requireLogin()) return
  // 回复定位：回复顶层=parentId 顶层 id；楼内互回=parentId 该回复 id（后端归组 root_id）
  replyTarget.value = { id: target.id, nickname: target.nickname, rootThread: thread || target }
}
function clearReplyTarget() {
  replyTarget.value = null
}
async function submitComment() {
  if (!requireLogin()) return
  if (!commentText.value.trim()) {
    ElMessage.warning('先写点什么吧')
    return
  }
  const payload: any = { bookId: bookId.value, content: commentText.value }
  if (replyTarget.value) {
    payload.parentId = replyTarget.value.id
  }
  await portalApi.addComment(payload)
  commentText.value = ''
  clearReplyTarget()
  await load()
  ElMessage.success('评论已发表')
}
/* ---- F4：评论点赞三重防护 ----
 * ① 登录门：未登录 ElMessage 提示并跳登录（复用页面 requireLogin，携带回跳）；
 * ② 本地已赞锁定：localStorage 按「评论×用户」记录（bh-liked-<commentId>-<userId>），
 *    已赞置灰不可再点，刷新后仍锁定（本地记录的已知边界：跨设备不同步）；
 * ③ 服务端幂等：后端 rv-content 已有 comment_like 表唯一键 (user_id, comment_id)，
 *    重复点赞抛 409 冲突且计数不累加（本次未改后端，幂等已存在）。 */
const LIKED_KEY_PREFIX = 'bh-liked-'

/** 判断当前用户是否已赞过该评论：读 localStorage 本地已赞标记；未登录一律视为未赞 */
function isLiked(commentId: unknown): boolean {
  const uid = store.user?.id
  if (uid === null || uid === undefined) return false
  return localStorage.getItem(`${LIKED_KEY_PREFIX}${commentId}-${uid}`) === '1'
}

/** 写入/清除本地已赞标记：点赞成功后落标，刷新页面后锁定仍生效 */
function markLiked(commentId: unknown, liked: boolean) {
  const uid = store.user?.id
  if (uid === null || uid === undefined) return
  const key = `${LIKED_KEY_PREFIX}${commentId}-${uid}`
  if (liked) localStorage.setItem(key, '1')
  else localStorage.removeItem(key)
}

/** 点赞：登录门 → 本地已赞短路 → 请求；成功后本地计数 +1 并落已赞标记（防连点刷计数） */
async function like(c: any) {
  if (!requireLogin()) {
    ElMessage.info('登录后才能为评论点赞')
    return
  }
  if (isLiked(c.id)) return
  try {
    await portalApi.likeComment(c.id)
    c.likeCount = (c.likeCount || 0) + 1
    markLiked(c.id, true)
  } catch {
    // 失败提示（含重复点赞 409 冲突）由 http 拦截器统一弹出，这里不重复弹
  }
}
/**
 * F27：删除顶层评论——先弹确认框（提示楼内回复会一并删除），确认后才调接口；
 * 取消确认直接返回，不做任何请求。删除与本地移除逻辑保持不变。
 * F14：确认框统一走 confirmDanger——不自动聚焦「确定」按钮，防手滑回车误删。
 */
async function removeComment(t: any) {
  try {
    await confirmDanger('删除后该评论的回复将一并删除，确定删除这条评论吗？', '删除评论')
  } catch {
    return // 用户取消删除
  }
  await portalApi.deleteComment(t.id)
  // 顶层级联软删：楼内回复随顶层一起消失
  threads.value = threads.value.filter((item) => item.id !== t.id)
  ElMessage.success('已删除')
}
/** F27：删除楼中楼回复——同样先确认再调接口，取消则不请求。F14：确认框关自动聚焦。 */
async function removeReply(t: any, r: any) {
  try {
    await confirmDanger('确定删除这条回复吗？', '删除回复')
  } catch {
    return // 用户取消删除
  }
  await portalApi.deleteComment(r.id)
  t.replies = (t.replies || []).filter((item: any) => item.id !== r.id)
  t.replyCount = Math.max(0, (t.replyCount || 1) - 1)
  ElMessage.success('已删除')
}

watch(() => route.params.id, load)
onMounted(load)
</script>

<style scoped>
/* ============================================================
   书评版书页（BookDetail）页面级样式
   版式骨架（detail-grid / detail-stats / catalog / comment-*）
   由 style.css 全局提供，这里只写本页特有的微调；颜色一律走
   var(--color-*) 令牌。
   ============================================================ */

/* 栏目签：直角 + ui 轨；VIP 用油墨反白块（避开第二强调色） */
.detail-tags :deep(.el-tag) { border-radius: 0; font-family: var(--font-ui); }
.tag-vip {
  --el-tag-bg-color: var(--color-ink);
  --el-tag-border-color: var(--color-ink);
  --el-tag-text-color: var(--color-paper);
  letter-spacing: 0.1em;
}

/* 评分概览：关键分值砖红（唯一信号色的「关键数字」位） */
.detail-score { display: flex; align-items: center; gap: 12px; margin-bottom: 16px; }
.detail-score strong {
  font-family: var(--font-ui); font-size: 20px; font-weight: 700;
  color: var(--color-accent); font-variant-numeric: tabular-nums;
}
.score-sub { color: var(--color-muted); font-size: 12px; font-family: var(--font-ui); }

/* F3：零评分引导文案——body 轨一句正文（与上方 detail-score 的 16px 底距对齐），
   不渲染任何分值数字，与 BookCard 的 score>0 不显角标同一策略 */
.score-empty { margin: 0 0 16px; color: var(--color-muted); font-size: 13px; font-family: var(--font-body); }

/* 我的打分行 */
.detail-rate { display: flex; align-items: center; gap: 12px; }
.rate-label { color: var(--color-muted); font-size: 13px; font-family: var(--font-ui); }

/* 目录章节名：吃掉行内余量，右侧留字数 / VIP 标记 */
.catalog-name { flex: 1; min-width: 0; }

/* F8：目录行由 div 改为 router-link（a 标签）后压掉浏览器默认下划线，外观与原版一致；
   全局 .catalog-item 已提供 display:flex / 颜色 / 边线，无需重复声明 */
.catalog-item { text-decoration: none; }
/* F8：键盘 Tab 聚焦可见性——focus 描边走令牌色，不用硬编码色值 */
.catalog-item:focus-visible { outline: 2px solid var(--color-focus); outline-offset: 1px; }
/* F8：「上次阅读到」章节行加砖红标线（inset 底边阴影，不占布局空间，新闻页签式） */
.catalog-item.is-read { box-shadow: inset 0 -2px 0 var(--color-accent); }

/* F22：展开全部目录的文字按钮——ui 轨砖红文字链式（报纸文字链惯例 hover 显下划线） */
.catalog-expand { padding: 14px 2px 2px; text-align: center; }
.catalog-expand button {
  border: none; background: none; padding: 0; cursor: pointer;
  font-family: var(--font-ui); font-size: 13px; color: var(--color-accent);
}
.catalog-expand button:hover { text-decoration: underline; text-underline-offset: 3px; }

/* 投稿台：输入吃满宽度、按钮纵排与文本域底边齐平，下方发丝线分隔来信 */
.comment-compose { display: flex; align-items: flex-end; gap: 12px; padding-bottom: 14px; border-bottom: 1px solid var(--color-rule); }
.comment-compose :deep(.el-textarea) { flex: 1; }
.compose-side { display: flex; flex-direction: column; gap: 8px; }

/* 楼中楼：左栏发丝线缩进的行式列表（不做卡中卡、不画底色块） */
.reply-list { margin: 10px 0 0 40px; padding-left: 14px; border-left: 2px solid var(--color-rule); }
.reply-item { padding: 10px 0; border-bottom: 1px solid var(--color-rule); }
.reply-item:last-child { border-bottom: none; }
.reply-item .comment-content { font-size: 13px; }
.reply-to { color: var(--color-accent); }

/* 来信区尾行：空态收紧、加载更多居中 */
.comment-empty { padding: 30px 0 10px; }
.comment-foot { padding-top: 12px; text-align: center; }
.no-more { color: var(--color-muted); font-size: 12px; font-family: var(--font-ui); }
</style>
