<template>
  <div>
    <!-- 页题：栏目名 + 一句提要；右侧文字链去书库（不粘箭头字符） -->
    <div class="page-title">
      <div><h1>我的书架</h1><p>继续上次的章节，或者整理一下收藏</p></div>
      <router-link class="more-link" to="/books">去书库逛逛</router-link>
    </div>

    <!-- 加载中：统一占位文案 -->
    <div v-if="loading" class="loading-block">正在整理书架…</div>

    <!-- 空态：一句话 + 文字按钮，不画插画框（design.md §5） -->
    <div v-else-if="items.length === 0" class="empty-state">
      <p>书架还是空的，去挑一本喜欢的书吧</p>
      <button class="text-link" @click="$router.push('/books')">去书库逛逛</button>
    </div>

    <template v-else>
      <!-- 书封实物排架：BookCard 书卡网格，封面是版面上唯一的彩色实物 -->
      <section class="section">
        <div class="section-head">
          <div>
            <h2>书架藏书<span class="count">{{ items.length }} 本</span></h2>
            <p>点击书封回到书籍页</p>
          </div>
        </div>
        <div class="book-grid">
          <BookCard v-for="item in items" :key="item.book.id" :book="item.book" />
        </div>
      </section>

      <!-- 续读目录：行式列表（row-title 书名 / row-sub 进度 / row-meta 时间与操作） -->
      <section class="section">
        <div class="section-head">
          <div>
            <h2>继续阅读</h2>
            <p>按最近阅读排序，接着上次往下读</p>
          </div>
        </div>
        <div class="resume-list">
          <div v-for="item in items" :key="item.book.id" class="list-row">
            <router-link :to="`/book/${item.book.id}`" class="row-title">{{ item.book.title }}</router-link>
            <!-- F1：更新至章数 > 已读章号时加砖红「有更新」描边小签（ui 轨 11px，书名旁） -->
            <span v-if="hasUpdate(item)" class="update-badge">有更新</span>
            <!-- F1：进度行带出「更新至第 Y 章」——chapterCount 由书架接口的 book 卡片（BookCardVO）直接带出 -->
            <span class="row-sub">
              读至第 {{ item.lastChapterNo || 1 }} 章<template v-if="Number(item.book?.chapterCount) > 0"> · 更新至第 {{ item.book.chapterCount }} 章</template>
            </span>
            <span class="row-meta">
              <span>{{ formatTime(item.updateTime) }}</span>
              <button class="row-action" @click="continueRead(item)">续读</button>
              <button class="row-action is-quiet" @click="remove(item)">移出</button>
            </span>
          </div>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：我的书架（版面角色「书架版面」）：书封实物排架（BookCard + book-grid）
 * 与续读目录（list-row 行式：书名 / 进度 / 最近阅读时间与续读、移出操作）。需登录。
 */

import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { portalApi } from '../api/portal'
import BookCard from '../components/BookCard.vue'

const router = useRouter()
const items = ref<any[]>([])
const loading = ref(true)

/** 拉取书架列表（后端按最近阅读时间倒序返回）。 */
async function load() {
  loading.value = true
  try { items.value = await portalApi.shelf() } finally { loading.value = false }
}

/**
 * F1：是否「有更新」——书架接口的 book 卡片带出总章数 chapterCount（BookCardVO 字段，
 * 后端 BookAssembler 从 book 表组装，无需额外请求），大于已读章号即认为有新章可读。
 */
function hasUpdate(item: any): boolean {
  const total = Number(item.book?.chapterCount || 0)
  return total > 0 && Number(item.lastChapterNo || 1) < total
}

/** 正在解析下一章的书 id：续读按钮 pending 锁，防连点重复跳转。 */
const continuingId = ref<number | null>(null)

/**
 * F1：续读直达「下一章」——复用既有目录接口（/portal/books/{id}/chapters，后端带
 * 5 分钟缓存，点击时单次请求，成本可控），按上次章节定位后继章跳转；目录失败 /
 * 已读至末章 / 定位不到时保持原行为跳上次章节。带 bookId：付费章节才能提供「整书畅读」。
 */
async function continueRead(item: any) {
  // 从未读过：无章节记录，回书籍页选章（原行为不变）
  if (!item.lastChapterId) { router.push(`/book/${item.book.id}`); return }
  // 回退路径：跳上次章节
  const jumpLast = () => router.push(`/read/${item.lastChapterId}?bookId=${item.book.id}`)
  // 已读至末章（无更新）：直接跳上次章节，省一次目录请求
  if (!hasUpdate(item)) { jumpLast(); return }
  if (continuingId.value !== null) return
  continuingId.value = item.book.id
  try {
    const catalog: any[] = await portalApi.chapters(item.book.id)
    // 先按章节 id 定位上次读到哪，取目录顺序的下一章；定位失败兜底按章号 +1 匹配
    const idx = catalog.findIndex((c) => String(c.id) === String(item.lastChapterId))
    const next = idx >= 0
      ? catalog[idx + 1]
      : catalog.find((c) => Number(c.chapterNo) === Number(item.lastChapterNo || 1) + 1)
    if (next) router.push(`/read/${next.id}?bookId=${item.book.id}`)
    else jumpLast()
  } catch {
    jumpLast() // 目录接口失败：回退跳上次章节，不阻塞续读路径
  } finally {
    continuingId.value = null
  }
}

/** 移出书架：调接口成功后本地剔除并提示。 */
async function remove(item: any) {
  await portalApi.removeShelf(item.book.id)
  items.value = items.value.filter((x) => x.book.id !== item.book.id)
  ElMessage.success('已移出书架')
}

/** 最近阅读时间格式化：ISO 串转「MM-DD HH:mm」短式，空值或解析失败回退「—」。 */
function formatTime(value?: string): string {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return '—'
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

onMounted(load)
</script>

<style scoped>
/* 空态文字按钮：墨字，hover 时显 2px 砖红下划线（design.md §5 文字按钮） */
.empty-state p { margin: 0 0 14px; }
.text-link {
  border: none; background: none; padding: 0; cursor: pointer;
  font-family: var(--font-ui); font-size: 13px; color: var(--color-ink);
}
.text-link:hover {
  text-decoration: underline; text-decoration-color: var(--color-accent);
  text-decoration-thickness: 2px; text-underline-offset: 3px;
}

/* 续读行内文字操作：续读为砖红信号色，移出为弱墨色，hover 均显下划线 */
.row-action {
  border: none; background: none; padding: 0; cursor: pointer;
  font-family: var(--font-ui); font-size: 12px; color: var(--color-accent);
}
.row-action:hover {
  text-decoration: underline; text-decoration-color: var(--color-accent);
  text-decoration-thickness: 2px; text-underline-offset: 3px;
}
.row-action.is-quiet { color: var(--color-muted); }
.row-action.is-quiet:hover { text-decoration-color: var(--color-muted); }

/* F1：「有更新」小签——ui 轨 11px 描边式直角小签（砖红描边 + 砖红字，DESIGN.md §5
   状态胶囊的描边式变体），缀在续读行书名旁提示有新章 */
.update-badge {
  flex-shrink: 0; padding: 1px 6px; border: 1px solid var(--color-accent); border-radius: 0;
  color: var(--color-accent); background: transparent;
  font-family: var(--font-ui); font-size: 11px; line-height: 1.4; white-space: nowrap;
}
</style>
