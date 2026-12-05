<template>
  <router-link :to="`/book/${book.id}`" class="book-card" :class="{ 'is-compact': compact }">
    <div class="book-cover-wrap">
      <el-image :src="book.coverUrl" fit="cover" class="book-cover" lazy>
        <template #error>
          <div class="book-cover placeholder">
            <span>{{ (book.title || '书')[0] }}</span>
          </div>
        </template>
      </el-image>
      <span v-if="book.isVip" class="vip-badge">VIP</span>
      <!-- F8：无评分书（score≤0 或缺失）不渲染评分角标，避免「0.0」形似差评误导读者
           F1（第四轮评审）：默认角标油墨色；仅 score≥4.5 的极值书转砖红——
           DESIGN.md「砖红每视口 ≤5 处」配额规则：角标全量砖红会让首屏 10 卡全亮，
           砖红失去信号意义，降级为列级数值、只留极值语义 -->
      <span
        v-if="Number(book.score) > 0"
        class="book-score"
        :class="{ 'is-top-score': Number(book.score) >= 4.5 }"
      >{{ Number(book.score).toFixed(1) }}</span>
    </div>
    <div class="book-body">
      <h3>{{ book.title }}</h3>
      <p class="book-author">{{ book.authorName }} · {{ book.categoryName }}</p>
      <template v-if="!compact">
        <p class="book-intro">{{ book.intro }}</p>
        <div class="book-meta">
          <span>{{ book.chapterCount }} 章</span>
          <span>{{ formatNumber(book.visitCount) }} 阅读</span>
        </div>
      </template>
      <div v-else class="book-meta">
        <span>{{ formatNumber(book.visitCount) }} 阅读</span>
      </div>
    </div>
  </router-link>
</template>

<script setup lang="ts">
/*
 * 页面说明：书籍卡片通用组件：封面、书名、作者、评分、简介摘要，供首页/书库/排行/书架复用。
 * compact 模式：隐藏简介与章节 meta，用于首页等高密度场景。
 */

import { formatNumber } from '../utils/format'

defineProps<{ book: any; compact?: boolean }>()
// F26：阅读量千分位口径统一收敛到 utils/format.ts 的 formatNumber（≥10000 折算 x.xw）
</script>
