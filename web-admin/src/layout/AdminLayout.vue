<template>
  <el-container class="admin-shell">
    <el-aside :width="collapsed ? '72px' : '232px'" class="admin-aside">
      <!-- 品牌区（报头式）：砖红字标 + 「书港」站名 + 英文副题，样式走全局 admin-aside / brand -->
      <div class="brand" :class="{ collapsed }">
        <div class="brand-mark">港</div>
        <div v-if="!collapsed" class="brand-text">
          <strong>书港</strong>
          <span>BookHaven Admin</span>
        </div>
      </div>
      <el-scrollbar class="menu-scroll">
        <el-menu
          :default-active="route.path"
          :collapse="collapsed"
          :collapse-transition="false"
          router
          class="admin-menu"
        >
          <template v-for="menu in menus" :key="menu.id">
            <el-sub-menu v-if="menu.children && menu.children.length" :index="menu.path">
              <template #title>
                <el-icon><component :is="menu.icon || 'Menu'" /></el-icon>
                <span>{{ menu.name }}</span>
              </template>
              <el-menu-item v-for="child in menu.children" :key="child.id" :index="child.path">
                <el-icon><component :is="child.icon || 'Document'" /></el-icon>
                <template #title>
                  <span class="menu-item-with-badge">
                    {{ child.name }}
                    <el-badge v-if="child.path === '/content/chapters' && pendingReview" :value="pendingReview" :max="99"
                      class="review-badge" />
                  </span>
                </template>
              </el-menu-item>
            </el-sub-menu>
            <el-menu-item v-else :index="menu.path">
              <el-icon><component :is="menu.icon || 'Menu'" /></el-icon>
              <template #title>{{ menu.name }}</template>
            </el-menu-item>
          </template>
        </el-menu>
      </el-scrollbar>
      <div class="aside-bottom" v-if="!collapsed">
        <span class="dot"></span>
        <span>服务运行中</span>
      </div>
    </el-aside>

    <el-container class="admin-main">
      <el-header class="admin-header">
        <div class="header-left">
          <el-button text circle @click="collapsed = !collapsed">
            <el-icon :size="18"><Fold v-if="!collapsed" /><Expand v-else /></el-icon>
          </el-button>
          <el-breadcrumb separator="/">
            <el-breadcrumb-item>书港</el-breadcrumb-item>
            <el-breadcrumb-item>{{ route.meta.title || '管理后台' }}</el-breadcrumb-item>
          </el-breadcrumb>
        </div>
        <div class="header-right">
          <el-badge :value="unread" :hidden="unread === 0" :max="99">
            <el-button text circle @click="showNotify = true">
              <el-icon :size="18"><Bell /></el-icon>
            </el-button>
          </el-badge>
          <el-dropdown trigger="click" @command="onCommand">
            <div class="user-chip">
              <!-- shape=square：报纸风全站直角，头像不做圆形气泡 -->
              <el-avatar :size="32" shape="square" :src="store.user?.avatar">{{ (store.user?.nickname || 'R')[0] }}</el-avatar>
              <div class="user-meta">
                <strong>{{ store.user?.nickname || '未登录' }}</strong>
                <span>{{ roleText }}</span>
              </div>
              <el-icon><ArrowDown /></el-icon>
            </div>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="profile">账号信息</el-dropdown-item>
                <el-dropdown-item divided command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="admin-content">
        <router-view v-slot="{ Component }">
          <transition name="page" mode="out-in">
            <component :is="Component" />
          </transition>
        </router-view>
      </el-main>
    </el-container>

    <el-drawer v-model="showNotify" title="站内通知" size="380px">
      <!-- 顶部工具条：全部已读按钮，未读为 0 时禁用（F11，对齐门户通知中心能力） -->
      <div class="notify-toolbar">
        <el-button size="small" text type="primary" :disabled="unread === 0" @click="markAllRead">全部已读</el-button>
      </div>
      <div v-if="notifications.length === 0" class="empty-text">暂时没有新通知</div>
      <!-- 通知项可点击置为已读，未读高亮样式保持不变 -->
      <div v-for="item in notifications" :key="item.id" class="notify-item" :class="{ unread: !item.isRead }"
        @click="markOneRead(item)">
        <div class="notify-title">{{ item.title }}</div>
        <div class="notify-content">{{ item.content }}</div>
        <div class="notify-time">{{ item.createTime }}</div>
      </div>
    </el-drawer>

    <el-dialog v-model="profileVisible" title="账号信息" width="420px">
      <el-descriptions :column="1" border>
        <el-descriptions-item label="用户名">{{ store.user?.username }}</el-descriptions-item>
        <el-descriptions-item label="昵称">{{ store.user?.nickname }}</el-descriptions-item>
        <el-descriptions-item label="角色">{{ roleText }}</el-descriptions-item>
        <el-descriptions-item label="权限点">{{ store.user?.permissions?.length || 0 }} 个</el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </el-container>
</template>

<script setup lang="ts">
/*
 * 页面说明：后台整体布局：动态侧边栏菜单（后端 /menus 按权限返回）、通知铃铛（未读数/已读）、用户下拉（改密/登出）。
 */

import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'
import { notifyApi } from '../api/system'
import { contentSecurityApi } from '../api/content'
import { Bell, ArrowDown, Fold, Expand } from '@element-plus/icons-vue'

const store = useUserStore()
const route = useRoute()
const router = useRouter()
const collapsed = ref(false)
const showNotify = ref(false)
const profileVisible = ref(false)
const unread = ref(0)
const notifications = ref<any[]>([])
// 待复核章节徽标：复核人可见，60s 轮询保持新鲜
const pendingReview = ref(0)
let pollTimer: number | undefined

const menus = computed(() => store.menus)
const roleText = computed(() => {
  const roles = store.user?.roles || []
  if (roles.includes('ADMIN')) return '管理员'
  if (roles.includes('OPERATOR')) return '运营'
  return roles.join(' / ') || '读者'
})

async function loadNotify() {
  try {
    // Number 强转：后端若把计数序列化为字符串（如 "0"），truthy 字符串会让 0 值徽标错误显示
    unread.value = Number(await notifyApi.unreadCount()) || 0
    const page: any = await notifyApi.page({ current: 1, size: 20 })
    notifications.value = page.records || []
  } catch (e) {
    // notification is non-critical
  }
}

/** 点击单条通知置为已读：仅未读项调接口，本地未读徽标联动递减；失败不打断浏览（拦截器统一报错）。 */
async function markOneRead(item: any) {
  if (item.isRead) return
  try {
    await notifyApi.markRead(item.id)
    item.isRead = true
    unread.value = Math.max(0, unread.value - 1)
  } catch (e) {
    // 已读标记失败时保留未读状态，用户可重试
  }
}

/** 一键全部已读：调接口后本地同步列表与未读徽标清零，避免整页重拉。 */
async function markAllRead() {
  try {
    await notifyApi.markAllRead()
    notifications.value.forEach((n) => (n.isRead = true))
    unread.value = 0
  } catch (e) {
    // 拦截器已提示错误，状态不变
  }
}

async function onCommand(command: string) {
  if (command === 'logout') {
    await store.logout()
    ElMessage.success('已退出登录')
    router.push('/login')
  } else if (command === 'profile') {
    profileVisible.value = true
  }
}

async function loadPendingReview() {
  if (!store.hasPerm('content:chapter:review')) return
  try {
    const stats: any = await contentSecurityApi.stats()
    // Number 强转：同上，防止字符串 "0" 让「章节管理」徽标在无待复核时仍然显示
    pendingReview.value = Number(stats.pendingReview) || 0
  } catch (e) {
    // badge is non-critical
  }
}

onMounted(async () => {
  if (!store.user) {
    try {
      await store.loadProfile()
    } catch (e) {
      // router guard handles it
    }
  }
  loadNotify()
  loadPendingReview()
  pollTimer = window.setInterval(loadPendingReview, 60_000)
})
onBeforeUnmount(() => {
  if (pollTimer) window.clearInterval(pollTimer)
})
</script>

<style scoped>
/* 菜单徽标行：章名与待复核数并排 */
.menu-item-with-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.review-badge :deep(.el-badge__content) {
  position: static;
  transform: none;
}
/* 抽屉顶部工具条：全部已读按钮右对齐（F11） */
.notify-toolbar {
  display: flex;
  justify-content: flex-end;
  margin-bottom: 8px;
}
/* 通知项可点击置已读：手型提示 */
.notify-item {
  cursor: pointer;
}
/* 报纸风直角兜底：全局只压平了 is-round，头部的圆形图标按钮（折叠/铃铛）需在此补直角 */
.el-button.is-circle {
  border-radius: 0;
}
</style>
