<template>
  <!-- 「订户登记」：左油墨视觉版（双细线内框 + 剪报浮签，全局 login-visual/orbit-card）+ 右纸面表单 -->
  <div class="login-page">
    <div class="login-visual">
      <!-- 报头式品牌：站名「书港」+ 英文副题（.brand span 走全局砖红 ui 轨样式） -->
      <div class="brand">书港 <span>BookHaven</span></div>
      <h1>让每一本书<br />都有它的回声</h1>
      <p>阅读社区 · 内容运营 · 数据采集 · 积分体系</p>
      <!-- 剪报式浮签：只写产品事实词、不写具体数量（F14，Floor 规则 8：不造数据，
           避免假数字随真实数据增长而腐烂），样式全在全局 orbit-card -->
      <div class="visual-orbit">
        <div class="orbit-card card-a">示例书库</div>
        <div class="orbit-card card-b">章节连载</div>
        <div class="orbit-card card-c">积分商城</div>
        <div class="orbit-card card-d">三色权限</div>
      </div>
    </div>
    <div class="login-panel">
      <div class="login-box">
        <h2>管理后台</h2>
        <p class="sub">使用运营或管理员账号登录</p>
        <el-form :model="form" label-position="top" @submit.prevent="submit">
          <el-form-item label="用户名">
            <!-- F27：autocomplete 交给浏览器密码管理器识别（用户名 username） -->
            <el-input v-model="form.username" size="large" placeholder="请输入用户名" autocomplete="username" :prefix-icon="User" />
          </el-form-item>
          <el-form-item label="密码">
            <!-- F27：登录表单用 current-password；本页无注册模式，无需 new-password -->
            <el-input v-model="form.password" type="password" size="large" show-password placeholder="请输入密码" autocomplete="current-password" :prefix-icon="Lock" @keyup.enter="submit" />
          </el-form-item>
          <el-button type="primary" size="large" class="login-btn" :loading="loading" @click="submit">进入后台</el-button>
        </el-form>
        <div class="demo-accounts">
          <span>演示账号</span>
          <button @click="fill('admin', 'Admin@123')">管理员</button>
          <button @click="fill('operator', 'Operator@123')">运营</button>
          <button @click="fill('reader', 'Reader@123')">读者</button>
        </div>
      </div>
      <div class="login-foot">BookHaven · 原创阅读社区项目</div>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：后台登录页：用户名密码登录，成功后按权限加载动态菜单跳转看板。
 */

import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'

// 表单默认值置空：不预填管理员明文密码；「演示账号」快捷填充按钮保留（F18：便利不变，安全信号修正）
const form = reactive({ username: '', password: '' })
const loading = ref(false)
const router = useRouter()
const route = useRoute()
const store = useUserStore()

function fill(username: string, password: string) {
  form.username = username
  form.password = password
}

async function submit() {
  if (!form.username || !form.password) {
    ElMessage.warning('请输入用户名和密码')
    return
  }
  loading.value = true
  try {
    await store.login(form.username, form.password)
    ElMessage.success(`欢迎回来，${store.user?.nickname || form.username}`)
    await router.push((route.query.redirect as string) || '/dashboard')
  } catch (e) {
    // interceptor already shows the message
  } finally {
    loading.value = false
  }
}
</script>
