<template>
  <div class="portal-shell">
    <!-- F2（第四轮评审）：阅读路由沉浸布局——结构解法取代旧「reader-folded 滚动收起」补丁。
         DESIGN.md §8.1「Reader = 纯正文纸面」的单一焦点承诺：/read 路由下报头与页脚整体
         不渲染（v-if），搜索框与主导航从阅读面彻底移除，只留 Reader 自带工具行；
         非 /read 路由行为零变化。原滚动收起监听/样式已随补丁一并移除——那是补丁被
         结构解法取代，不是功能回退。 -->
    <header v-if="!isReaderRoute" class="portal-header">
      <div class="header-inner">
        <router-link to="/" class="portal-brand">
          <span class="name">书港 <em>BookHaven</em></span>
          <span class="sub">晨间书评 · 阅读社区</span>
        </router-link>
        <nav class="portal-nav">
          <router-link to="/" :class="{ active: route.path === '/' }">首页</router-link>
          <!-- 书库高亮排除 /bookshelf：'/bookshelf'.startsWith('/books') 为 true 会导致双高亮 -->
          <router-link to="/books" :class="{ active: (route.path.startsWith('/books') || route.path.startsWith('/book/')) && !route.path.startsWith('/bookshelf') }">书库</router-link>
          <router-link to="/rankings" :class="{ active: route.path === '/rankings' }">排行榜</router-link>
          <router-link to="/bookshelf" :class="{ active: route.path.startsWith('/bookshelf') }">书架</router-link>
        </nav>
        <div class="header-actions">
          <!-- 夜间档：夜版报纸色式，html[data-theme] + localStorage 持久化 -->
          <button class="theme-toggle" type="button" @click="toggleTheme" :title="isNight ? '切换到日间版' : '切换到夜间版'">
            <el-icon :size="14"><component :is="isNight ? Sunny : Moon" /></el-icon>
            {{ isNight ? '日间' : '夜间' }}
          </button>
          <el-input
            v-model="keyword"
            class="header-search"
            placeholder="搜索书名 / 作者"
            aria-label="搜索书名或作者"
            :prefix-icon="Search"
            clearable
            @keyup.enter="search"
          />
          <template v-if="store.isLoggedIn">
            <!-- 站内信铃铛：未读徽标 + 抽屉通知列表；F1：外包原生 button（键盘 Tab 可达），
                 aria-label 带未读数播报（无未读时只报「站内通知」） -->
            <el-badge :value="unread" :hidden="!unread" :max="99" class="notify-bell">
              <button
                type="button"
                class="bell-btn"
                :aria-label="'站内通知' + (unread ? `，${unread} 条未读` : '')"
                @click="openNotify"
              >
                <el-icon :size="20"><Bell /></el-icon>
              </button>
            </el-badge>
            <el-dropdown trigger="click" @command="onCommand">
              <div class="portal-user">
                <el-avatar :size="30" :src="store.user?.avatar">{{ store.displayName[0] }}</el-avatar>
                <span>{{ store.displayName }}</span>
                <el-icon><ArrowDown /></el-icon>
              </div>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="profile">个人中心</el-dropdown-item>
                  <el-dropdown-item command="shelf">我的书架</el-dropdown-item>
                  <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
          <!-- F10：主按钮双文案——宽屏显示「登录 / 注册」，820px 窄屏只显示「登录」，CSS 显隐防换行破版 -->
          <el-button v-else type="primary" class="auth-btn" @click="goLogin">
            <span class="label-full">登录 / 注册</span>
            <span class="label-short">登录</span>
          </el-button>
        </div>
      </div>
    </header>

    <main class="portal-main">
      <router-view />
    </main>

    <el-drawer v-model="notifyDrawer" title="站内通知" size="380px">
      <div style="display:flex;justify-content:flex-end;margin-bottom:10px;">
        <el-button text type="primary" size="small" :disabled="!unread" @click="markAll">全部已读</el-button>
      </div>
      <!-- F3（第四轮评审）：拉取期间 v-loading 盖列表区，「暂无通知」只在拉取完成
           （try/finally 保证 loading 复位）且确实为空时出现——空态是最强的系统在说话，
           不允许在数据到达前闪现「假空」。 -->
      <div v-loading="notifyLoading" class="notify-list">
        <div v-for="n in notifies" :key="n.id" class="notify-item" :class="{ unread: !n.isRead }" @click="markRead(n)">
          <div class="notify-title">
            <el-badge v-if="!n.isRead" is-dot />
            <strong>{{ n.title }}</strong>
          </div>
          <div class="notify-content">{{ n.content }}</div>
          <div class="notify-time">{{ n.createTime }}</div>
        </div>
        <div v-if="!notifyLoading && notifies.length === 0" class="empty-state" style="padding:40px 0;">暂无通知</div>
      </div>
    </el-drawer>

    <!-- F2：页脚同报头——阅读路由下整体不渲染，阅读页满屏无门户残留 -->
    <footer v-if="!isReaderRoute" class="portal-footer">
      <div class="footer-inner">
        <div>
          <strong>书港 BookHaven</strong>
          <p>一间安静的书房：收藏好书、追更连载、签到攒积分，把每一本想读的书留在书架上。</p>
        </div>
        <div class="footer-links">
          <router-link to="/books">书库</router-link>
          <router-link to="/rankings">排行榜</router-link>
          <router-link to="/login">登录</router-link>
        </div>
        <div class="footer-note">书目来自示例书源 · 仅供学习交流</div>
      </div>
    </footer>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：门户整体布局：顶部导航（首页/书库/排行/书架/个人中心）、登录状态与积分余额展示。
 */

import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search, ArrowDown, Bell, Sunny, Moon } from '@element-plus/icons-vue'
import { notifyApi, portalApi } from '../api/portal'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const route = useRoute()
const router = useRouter()
const keyword = ref('')

// 夜间档：初始化即生效（localStorage 记忆用户选择，默认日间版）
const THEME_KEY = 'bh-theme'
const isNight = ref(localStorage.getItem(THEME_KEY) === 'night')
function applyTheme() {
  if (isNight.value) document.documentElement.setAttribute('data-theme', 'night')
  else document.documentElement.removeAttribute('data-theme')
}
function toggleTheme() {
  isNight.value = !isNight.value
  localStorage.setItem(THEME_KEY, isNight.value ? 'night' : 'day')
  applyTheme()
}
applyTheme()

// ---- F2（第四轮评审）：阅读路由判定 ----
// /read 路由下报头与页脚 v-if 整体不渲染（结构解法）。原「reader-folded 滚动收起」
// 的 scroll 监听、folded 类与折叠样式已整体移除：报头不渲染后收起补丁失去意义，
// 属于补丁被结构解法取代，而非功能回退。
const isReaderRoute = computed(() => route.path.startsWith('/read'))

// 站内信：未读徽标 + 抽屉列表（登录状态变化时刷新，未读数据不轮询——打开抽屉时刷新）
const unread = ref(0)
const notifies = ref<any[]>([])
const notifyDrawer = ref(false)
// F3：通知列表拉取中标志——抽屉列表区 v-loading 盖住，「暂无通知」空态在拉取
// 完成前不渲染，防止数据到达前闪现假空态
const notifyLoading = ref(false)

async function loadUnread() {
  if (!store.isLoggedIn) {
    unread.value = 0
    notifies.value = []
    return
  }
  try {
    // Number 强转：后端若把计数序列化为字符串（如 "0"），truthy 字符串会让 :hidden="!unread" 失效、徽标显示 "0"
    unread.value = Number(await notifyApi.unreadCount()) || 0
  } catch (e) {
    unread.value = 0
  }
}
/** F3：打开通知抽屉并拉取列表——拉取期间列表区盖 v-loading，finally 复位后空态才允许出现。 */
async function openNotify() {
  notifyDrawer.value = true
  notifyLoading.value = true
  try {
    const page: any = await notifyApi.page({ current: 1, size: 20 })
    notifies.value = page.records || []
  } finally {
    // 拉取失败也要复位：此时列表为空、loading 已结束，「暂无通知」按完成态出现
    notifyLoading.value = false
  }
}
async function markRead(n: any) {
  if (n.isRead) return
  await notifyApi.markRead(n.id)
  n.isRead = true
  unread.value = Math.max(0, unread.value - 1)
}
async function markAll() {
  await notifyApi.markAllRead()
  notifies.value = notifies.value.map((n: any) => ({ ...n, isRead: true }))
  unread.value = 0
}

watch(() => store.isLoggedIn, loadUnread, { immediate: true })

function search() {
  router.push({ path: '/books', query: keyword.value ? { keyword: keyword.value } : {} })
}
function goLogin() {
  router.push({ path: '/login', query: { redirect: route.fullPath } })
}
async function onCommand(command: string) {
  if (command === 'profile') router.push('/profile')
  else if (command === 'shelf') router.push('/bookshelf')
  else if (command === 'logout') {
    await store.logout()
    ElMessage.success('已退出登录')
    router.push('/')
  }
}
</script>

<style scoped>
.notify-bell {
  margin-right: 14px;
  display: flex;
  align-items: center;
}
/* F1：铃铛按钮——无边框无底色、继承文字色，仅保留指针与 4px 内边距；
   行高 1 + inline-flex 让图标与徽标在 badge 槽内垂直居中对齐 */
.bell-btn {
  border: none;
  background: none;
  color: inherit;
  font: inherit;
  padding: 4px;
  line-height: 1;
  display: inline-flex;
  align-items: center;
  cursor: pointer;
}
.notify-item {
  padding: 10px 12px;
  cursor: pointer;
  margin-bottom: 8px;
  border-bottom: 1px solid var(--color-rule);
}
.notify-item.unread {
  background: var(--color-paper-3);
}
.notify-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
}
.notify-content {
  font-size: 13px;
  color: var(--color-muted);
  margin: 4px 0;
}
.notify-time {
  font-size: 12px;
  color: var(--color-muted);
}

/* F3：通知列表区最小高度——v-loading 遮罩需要可感知的覆盖面，
   拉取期间不至于塌缩成一条缝 */
.notify-list {
  min-height: 140px;
}

/* ---- F10：主按钮双文案显隐——宽屏显示完整「登录 / 注册」，820px 窄屏只显示「登录」 ---- */
.auth-btn .label-short {
  display: none;
}
@media (max-width: 820px) {
  .auth-btn .label-full {
    display: none;
  }
  .auth-btn .label-short {
    display: inline;
  }
}
</style>
