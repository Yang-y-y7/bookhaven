<template>
  <div class="portal-shell">
    <header class="portal-header">
      <div class="header-inner">
        <router-link to="/" class="portal-brand">
          <span class="mark">RV</span>
          <span class="name">ReadVerse <em>阅界</em></span>
        </router-link>
        <nav class="portal-nav">
          <router-link to="/" :class="{ active: route.path === '/' }">首页</router-link>
          <router-link to="/books" :class="{ active: route.path.startsWith('/books') || route.path.startsWith('/book/') }">书库</router-link>
          <router-link to="/rankings" :class="{ active: route.path === '/rankings' }">排行榜</router-link>
          <router-link to="/bookshelf" :class="{ active: route.path === '/bookshelf' }">书架</router-link>
        </nav>
        <div class="header-actions">
          <el-input
            v-model="keyword"
            class="header-search"
            placeholder="搜索书名 / 作者"
            :prefix-icon="Search"
            clearable
            @keyup.enter="search"
          />
          <template v-if="store.isLoggedIn">
            <!-- 站内信铃铛：未读徽标 + 抽屉通知列表 -->
            <el-badge :value="unread" :hidden="!unread" :max="99" class="notify-bell">
              <el-icon :size="20" style="cursor:pointer;" @click="openNotify"><Bell /></el-icon>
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
          <el-button v-else type="primary" round @click="goLogin">登录 / 注册</el-button>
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
      <div v-for="n in notifies" :key="n.id" class="notify-item" :class="{ unread: !n.isRead }" @click="markRead(n)">
        <div class="notify-title">
          <el-badge v-if="!n.isRead" is-dot />
          <strong>{{ n.title }}</strong>
        </div>
        <div class="notify-content">{{ n.content }}</div>
        <div class="notify-time">{{ n.createTime }}</div>
      </div>
      <div v-if="notifies.length === 0" class="empty-state" style="padding:40px 0;">暂无通知</div>
    </el-drawer>

    <footer class="portal-footer">
      <div class="footer-inner">
        <div>
          <strong>ReadVerse · 阅界</strong>
          <p>一个用于演示缓存、消息、调度与积分一致性的原创阅读社区项目。</p>
        </div>
        <div class="footer-links">
          <router-link to="/books">书库</router-link>
          <router-link to="/rankings">排行榜</router-link>
          <router-link to="/login">登录</router-link>
        </div>
        <div class="footer-note">示例内容，仅用于技术演示</div>
      </div>
    </footer>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：门户整体布局：顶部导航（首页/书库/排行/书架/个人中心）、登录状态与积分余额展示。
 */

import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Search, ArrowDown, Bell } from '@element-plus/icons-vue'
import { notifyApi, portalApi } from '../api/portal'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const route = useRoute()
const router = useRouter()
const keyword = ref('')

// 站内信：未读徽标 + 抽屉列表（登录状态变化时刷新，未读数据不轮询——打开抽屉时刷新）
const unread = ref(0)
const notifies = ref<any[]>([])
const notifyDrawer = ref(false)

async function loadUnread() {
  if (!store.isLoggedIn) {
    unread.value = 0
    notifies.value = []
    return
  }
  try {
    unread.value = await notifyApi.unreadCount() || 0
  } catch (e) {
    unread.value = 0
  }
}
async function openNotify() {
  notifyDrawer.value = true
  const page: any = await notifyApi.page({ current: 1, size: 20 })
  notifies.value = page.records || []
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
.notify-item {
  padding: 10px 12px;
  border-radius: 8px;
  cursor: pointer;
  margin-bottom: 8px;
}
.notify-item.unread {
  background: #faf6f2;
}
.notify-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
}
.notify-content {
  font-size: 13px;
  color: #6f6459;
  margin: 4px 0;
}
.notify-time {
  font-size: 12px;
  color: #a3978b;
}
</style>
