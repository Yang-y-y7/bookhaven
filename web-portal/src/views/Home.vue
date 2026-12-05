<template>
  <div>
    <!-- 头版刊头：日期行 + 头版主标 + 一句提要（1280×800 内完整可见） -->
    <header class="broadsheet-head">
      <div class="broadsheet-date">
        <span>书港晨间书评 · {{ todayText }}</span>
        <span>书目来自示例书源 · 仅供学习交流</span>
      </div>
      <h1 class="broadsheet-headline">今天，大家都在读什么。</h1>
      <p class="broadsheet-standfirst">
        热门阅读实时累计，新书刚刚上架。挑一本从第一章读起，或看完整榜单——书港把每一本想读的书，留在你的书架上。
      </p>
    </header>

    <!-- 本期热门 + 阅读榜：头版双栏，开门见山给热度 -->
    <section class="section hot-section">
      <div class="hot-rank-grid">
        <div>
          <div class="section-head opening-head">
            <div>
              <h2 class="opening-title">热门阅读</h2>
              <p>点击量实时累计，大家正在读这些</p>
            </div>
            <router-link to="/books?sort=hot">更多热门</router-link>
          </div>
          <!-- F3：数据到达前显示 loading-block，热门网格与编辑位占位卡不渲染 -->
          <div v-if="loading" class="loading-block">正在取书…</div>
          <div v-else class="book-grid five">
            <BookCard v-for="book in data.hotBooks.slice(0, 10)" :key="book.id" :book="book" compact />
            <!-- F6：DESIGN.md「稀疏态/编辑位」语言的网格应用——热门书不足 10 本（末行有空洞）
                 且不为 0 时，网格末尾补一张「查看全部」编辑位占位卡填住空槽；
                 恰好满槽（=10）或暂无数据（=0）时不渲染。
                 F11：占位卡动态跨列——热门书 L 本（1≤L<10）时占位卡紧随第 L 格之后、
                 一路 span 到第 10 格收口（N = 10 - L），末行不留洞；
                 上下限钳制：最小 1 防零/负跨度，最大 5 防超出 5 列显式网格时按规范
                 触发隐式列扩展破版（评审文中「10 - L - 1」会固定漏一列空洞，
                 与「跨列填满不留洞」目标矛盾，按目标修正为 10 - L）。
                 F3：v-else 分支已保证 !loading，占位卡只在加载完成后出现。 -->
            <div
              v-if="data.hotBooks.length > 0 && data.hotBooks.length < 10"
              class="grid-edit-slot"
              :style="{ gridColumn: `span ${editSlotSpan}` }"
            >
              <router-link to="/books?sort=hot">查看全部热门</router-link>
            </div>
          </div>
        </div>
        <aside>
          <div class="section-head">
            <div><h2>阅读榜</h2><p>实时累计</p></div>
            <router-link to="/rankings">完整榜单</router-link>
          </div>
          <!-- F3：榜单拉取中显示 loading-block，「还没有阅读记录」空态只在
               加载完成且确实为空时出现（v-else 已保证 !loading） -->
          <div v-if="loading" class="loading-block">正在取书…</div>
          <div v-else class="rank-list">
            <router-link v-for="item in data.rankings" :key="item.book.id" :to="`/book/${item.book.id}`" class="rank-row">
              <div class="rank-no" :class="`top${item.rank}`">{{ item.rank }}</div>
              <img :src="item.book.coverUrl" class="rank-cover" alt="" />
              <div class="rank-info">
                <strong>{{ item.book.title }}</strong>
                <p>{{ item.book.authorName }} · {{ item.book.categoryName }}</p>
              </div>
              <!-- 右侧分值列：总榜点击量 + 12px muted 小注（与 Rankings 的 score-cell 同构，口径可对照） -->
              <!-- F9：口径已核实与 /rankings 总榜同源（RankService.top('all')），数值差异为访问时点不同 -->
              <div class="score-cell">
                <div class="rank-score">{{ formatNumber(item.score) }}</div>
                <div class="score-label">点击量</div>
              </div>
            </router-link>
            <div v-if="data.rankings.length === 0" class="empty-state">还没有阅读记录，去读一章吧</div>
          </div>
        </aside>
      </div>
    </section>

    <!-- 新书上架 -->
    <section class="section">
      <div class="section-head">
        <div>
          <h2>新书上架</h2>
          <p>刚刚入库的作品，适合从第一章开始</p>
        </div>
        <router-link to="/books?sort=new">更多新书</router-link>
      </div>
      <!-- F3：新书网格同样等数据到位后再渲染，加载中显示 loading-block -->
      <div v-if="loading" class="loading-block">正在取书…</div>
      <div v-else class="book-grid five">
        <BookCard v-for="book in data.newBooks" :key="book.id" :book="book" compact />
      </div>
    </section>

    <!-- 分类栏目：页签式，整行入书库 -->
    <section class="section">
      <div class="section-head">
        <div>
          <h2>按兴趣逛逛</h2>
          <p>六个分类，覆盖科幻、都市、历史与文学</p>
        </div>
        <router-link to="/books">全部书库</router-link>
      </div>
      <div class="chip-row">
        <button class="chip" @click="$router.push('/books')">全部</button>
        <button v-for="c in data.categories" :key="c.id" class="chip" @click="$router.push({ path: '/books', query: { categoryId: c.id } })">
          {{ c.name }}
        </button>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：门户首页「头版」：刊头（日期行 + 大主标 + 提要）→ 热门阅读与阅读榜
 * 双栏 → 新书上架 → 分类栏目页签。版式基准见根目录 design.md（书评版）。
 */

import { computed, onMounted, reactive, ref } from 'vue'
import BookCard from '../components/BookCard.vue'
import { portalApi } from '../api/portal'
import { formatNumber } from '../utils/format'

const data = reactive<any>({ categories: [], newBooks: [], hotBooks: [], rankings: [] })
// F3（第四轮评审）：首屏加载标志——空态是最强的系统在说话，数据到达前
// 不允许「还没有阅读记录」等空态与占位卡闪现，一律先显示 loading-block
const loading = ref(true)

/**
 * F11：编辑位占位卡的跨列数——热门网格 5 列 × 2 行共 10 格，已渲染 L 本热门书时
 * 占位卡需 span（10 - L）列才能填到第 10 格收口；最小 1、最大 5 钳制
 * （5 列显式网格内 span 上限，防止隐式列扩展破版），非稀疏态时不会被渲染。
 */
const editSlotSpan = computed(() => {
  const len = data.hotBooks.length
  if (len <= 0 || len >= 10) return 1
  return Math.min(5, Math.max(1, 10 - len))
})

// 头版日期行：中文长日期（如「2026年12月5日 星期六」）
const todayText = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric', month: 'long', day: 'numeric', weekday: 'long',
}).format(new Date())

/*
 * F26：榜单分值格式化不再本地实现，统一走 utils/format.ts 的 formatNumber
 * （≥1w 缩写 x.xw，否则千分位，与本页原 formatScore 同口径）。首页侧栏榜单
 * 取自 home 接口的总榜前五（后端 rankService.top("all", 5)），score 语义是
 * 累计总点击量；与 /rankings 的口径核实结论见模板处 F9 注释。
 */

// F3：home 接口前后置位 loading——finally 保证失败也复位（失败时空列表不冒充空态）
onMounted(async () => {
  try {
    const home: any = await portalApi.home()
    Object.assign(data, home)
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
/* 头版与热门栏的间距微调（其余版式类全站共用，见 style.css） */
.hot-section { margin-top: 36px; }
/* 侧栏榜单分值列：数字与小注右对齐（结构与 Rankings 的 score-cell 一致） */
.score-cell { flex-shrink: 0; text-align: right; }
.score-label {
  margin-top: 2px;
  color: var(--color-muted);
  font-family: var(--font-ui);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
/* F6：热门网格稀疏态编辑位占位卡——与书卡同一版式语言（paper-2 纸底 + 1px 发丝线边、
   零直角全直角），网格行高自动拉伸保证与同排书卡同高；内容为居中 ui 轨文字链接，
   hover 砖红引导去完整热门书库。 */
.grid-edit-slot {
  display: flex; align-items: center; justify-content: center;
  background: var(--color-paper-2);
  border: 1px solid var(--color-rule);
  border-radius: 0;
}
.grid-edit-slot a {
  font-family: var(--font-ui); font-size: 13px; color: var(--color-ink);
}
.grid-edit-slot a:hover { color: var(--color-accent); }
</style>
