<template>
  <!-- 订户登记：窄纸面单栏表单，panel-card 直角纸面板（design.md §8.1） -->
  <div class="portal-login">
    <div class="panel-card">
      <!-- 标题衬线大字与一句提要（字体字号由全局 .portal-login 提供） -->
      <h1>{{ mode === 'login' ? '欢迎回来' : '加入书港' }}</h1>
      <p class="sub">{{ mode === 'login' ? '登录后同步书架、阅读进度与积分' : '注册一个读者账号，开始收藏与签到' }}</p>

      <!-- 登记表单：输入框走全局直角发丝线框，聚焦转砖红 -->
      <el-form :model="form" label-position="top" @submit.prevent="submit">
        <el-form-item label="用户名">
          <!-- F27：autocomplete 语义——登录模式 username，浏览器密码管理器可正确关联账号 -->
          <el-input v-model="form.username" size="large" placeholder="4-30 个字符" autocomplete="username" :prefix-icon="User" />
        </el-form-item>
        <el-form-item v-if="mode === 'register'" label="昵称">
          <el-input v-model="form.nickname" size="large" placeholder="给自己取个名字" />
        </el-form-item>
        <el-form-item label="密码">
          <!-- F27：密码 autocomplete 按模式切换——登录 current-password（允许密码管理器回填），
               注册 new-password（提示管理器生成新密码、不误回填旧密码） -->
          <el-input
            v-model="form.password"
            type="password"
            size="large"
            show-password
            placeholder="至少 6 位"
            :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
            :prefix-icon="Lock"
            @keyup.enter="submit"
          />
        </el-form-item>
        <el-button type="primary" size="large" class="login-submit" :loading="loading" @click="submit">
          {{ mode === 'login' ? '登录' : '注册并登录' }}
        </el-button>
      </el-form>

      <!-- 登录/注册切换：砖红文字链（F5：改用 button[type=button]，键盘 Tab 可达、回车可触发） -->
      <p class="login-switch">
        <span v-if="mode === 'login'">还没有账号？<button type="button" class="switch-link" @click="mode = 'register'">立即注册</button></span>
        <span v-else>已经有账号？<button type="button" class="switch-link" @click="mode = 'login'">去登录</button></span>
      </p>

      <!-- 演示账号：发丝线隔开的登记贴士（全局 login-demo） -->
      <div class="login-demo">
        <span>演示账号</span>
        <button @click="fillDemo">reader / Reader@123</button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：订户登记（版面角色「订户登记」）：窄纸面单栏登录/注册表单，
 * 登录成功后回跳来源页（redirect）。
 */

import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'

const store = useUserStore()
const route = useRoute()
const router = useRouter()
const mode = ref<'login' | 'register'>('login')
const loading = ref(false)
const form = reactive({ username: '', password: '', nickname: '' })

/** 一键填充演示读者账号，方便快速体验。 */
function fillDemo() {
  form.username = 'reader'
  form.password = 'Reader@123'
}

/** 提交登录/注册：校验必填后走 store，成功按 redirect 回跳来源页。 */
async function submit() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  if (mode.value === 'register' && !form.nickname) {
    ElMessage.warning('请输入昵称')
    return
  }
  loading.value = true
  try {
    if (mode.value === 'login') await store.login({ username: form.username, password: form.password })
    else await store.register({ username: form.username, password: form.password, nickname: form.nickname })
    ElMessage.success(mode.value === 'login' ? '登录成功' : '注册成功')
    const redirect = (route.query.redirect as string) || '/'
    router.replace(redirect)
  } catch (e) {
    // interceptor handles
  } finally {
    loading.value = false
  }
}

// 已登录访客直接离开登记页，回跳来源页
onMounted(() => {
  if (store.isLoggedIn) router.replace((route.query.redirect as string) || '/')
})
</script>

<style scoped>
/* 主按钮：纸面通栏，高度取设计规范 44 档 */
.login-submit { width: 100%; height: 44px; margin-top: 4px; }

/* 切换行：muted 正文 + 砖红文字链，hover 显下划线 */
.login-switch { margin: 18px 0 0; text-align: center; font-size: 12px; color: var(--color-muted); font-family: var(--font-ui); }
/* F5：切换链接改用 <button type="button">——去掉按钮默认外观（无背景无边框、padding 0、
   继承父行字号），视觉与原文字链一致；文字色砖红、hover 下划线行为不变 */
.switch-link {
  border: none; background: none; padding: 0; margin: 0;
  font-family: inherit; font-size: inherit; color: var(--color-accent); cursor: pointer;
}
.switch-link:hover { text-decoration: underline; text-underline-offset: 3px; }
</style>
