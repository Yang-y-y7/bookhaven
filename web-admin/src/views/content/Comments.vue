<template>
  <div>
    <div class="page-head">
      <div>
        <h1>评论管理</h1>
        <p>隐藏/恢复/删除读者评论；隐藏后门户侧立即不可见</p>
      </div>
    </div>

    <div class="panel panel-pad">
      <div class="filter-bar">
        <el-input v-model="query.keyword" placeholder="按评论内容搜索" clearable style="width:240px" @keyup.enter="search" />
        <!-- 状态筛选占位符与其余列表页统一为「全部状态」（F17） -->
        <el-select v-model="query.status" placeholder="全部状态" clearable style="width:140px" @change="search">
          <el-option label="正常" :value="1" />
          <el-option label="已隐藏" :value="0" />
        </el-select>
        <el-button type="primary" plain @click="search">查询</el-button>
      </div>

      <!-- F8：批量操作条——有选中行时出现在表格上方；隐藏/恢复均复用既有单条接口逐条循环，
           不新增后端批量端点（理由见 batchHide 注释）；按钮权限与单条操作一致（content:comment:hide） -->
      <div v-if="selectedRows.length > 0" class="batch-bar">
        <span class="batch-info">已选 {{ selectedRows.length }} 条</span>
        <el-button v-if="can('content:comment:hide')" type="warning" plain size="small"
          :disabled="hideableCount === 0" :loading="batching" @click="batchHide">批量隐藏（{{ hideableCount }}）</el-button>
        <el-button v-if="can('content:comment:hide')" type="primary" plain size="small"
          :disabled="restorableCount === 0" :loading="batching" @click="batchRestore">批量恢复（{{ restorableCount }}）</el-button>
        <el-button text size="small" @click="clearSelection">取消选择</el-button>
      </div>

      <el-table v-loading="loading" :data="records" style="width:100%" ref="commentTableRef" @selection-change="onSelectionChange">
        <!-- F8：批量操作选择列（多选），配合上方批量操作条使用 -->
        <el-table-column type="selection" width="46" />
        <el-table-column label="评论人" width="140">
          <template #default="{ row }">{{ row.nickname || `#${row.userId}` }}</template>
        </el-table-column>
        <el-table-column label="内容" min-width="320">
          <template #default="{ row }">
            <div class="cell-title">{{ row.content }}</div>
          </template>
        </el-table-column>
        <!-- 所属书籍（F21）：书名可跳转书籍管理页并带 keyword 预填过滤（该页 onMounted 读 query.keyword 初始化），
             隐藏/删除前先看波及面；无书名时保留纯文本占位 -->
        <el-table-column label="所属书籍" min-width="160">
          <template #default="{ row }">
            <div class="cell-title">
              <router-link v-if="row.bookTitle" class="book-link"
                :to="{ path: '/content/books', query: { keyword: row.bookTitle } }">{{ row.bookTitle }}</router-link>
              <span v-else>—</span>
            </div>
            <div class="cell-sub">书籍 #{{ row.bookId }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="likeCount" label="点赞" width="80">
          <template #default="{ row }"><span class="amount">{{ row.likeCount }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" effect="plain" class="status-tag">
              {{ row.status === 1 ? '正常' : '已隐藏' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="发表时间" width="170">
          <template #default="{ row }"><span class="cell-sub">{{ row.createTime }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 1 && can('content:comment:hide')" text type="warning" size="small" @click="hide(row)">隐藏</el-button>
            <el-button v-if="row.status !== 1 && can('content:comment:hide')" text type="primary" size="small" @click="restore(row)">恢复</el-button>
            <el-button v-if="can('content:comment:delete')" text type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <!-- 分页：统一走全局 pager 容器（右对齐），去掉旧内联样式 -->
      <div class="pager">
        <el-pagination v-model:current-page="query.current" v-model:page-size="query.size"
          :total="total" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next"
          @change="load" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：评论治理：全量分页（内容/状态过滤）、隐藏（status=0 门户立即不可见）、恢复、软删（顶层级联楼内回复）。
 */

import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { commentAdminApi } from '../../api/content'
import { confirmDanger } from '../../utils/confirm'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const loading = ref(false)
const records = ref<any[]>([])
const total = ref(0)
const query = reactive<any>({ current: 1, size: 10, keyword: '', status: null })

const can = (code: string) => store.hasPerm(code)

async function load() {
  // F8：列表刷新（搜索/翻页/批量操作后）后旧选中行已失效，统一清空批量选择
  clearSelection()
  loading.value = true
  try {
    const result = await commentAdminApi.page(query)
    records.value = result.records || []
    total.value = result.total || 0
  } finally {
    loading.value = false
  }
}
function search() {
  query.current = 1
  load()
}
async function hide(row: any) {
  await ElMessageBox.confirm('确定隐藏该评论吗？隐藏后门户立即不可见。', '隐藏确认', { type: 'warning' })
  await commentAdminApi.hide(row.id)
  ElMessage.success('已隐藏')
  load()
}
async function restore(row: any) {
  await commentAdminApi.restore(row.id)
  ElMessage.success('已恢复')
  load()
}
async function remove(row: any) {
  // F14：删除为危险操作，走统一确认封装（确认按钮不自动抢焦点，防回车误触）
  await confirmDanger('确定删除该评论吗？顶层评论会连同其全部回复一起删除。', '删除确认')
  await commentAdminApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

/* ---------------- F8：评论批量隐藏 / 批量恢复 ---------------- */

// F8：表格实例引用（清空勾选用）、选中行集合与批处理进行中标记
const commentTableRef = ref<any>()
const selectedRows = ref<any[]>([])
const batching = ref(false)
// 可批量隐藏（正常状态）与可批量恢复（已隐藏）的数量：同一行状态互斥，对应按钮分别置灰
const hideableCount = computed(() => selectedRows.value.filter((r) => r.status === 1).length)
const restorableCount = computed(() => selectedRows.value.filter((r) => r.status !== 1).length)

/** F8：表格勾选变化回调——同步选中行集合，供批量操作条计数与按钮显隐 */
function onSelectionChange(rows: any[]) {
  selectedRows.value = rows
}

/** F8：清空勾选——表格 clearSelection + 本地集合复位（操作完成后与刷新前调用） */
function clearSelection() {
  commentTableRef.value?.clearSelection()
  selectedRows.value = []
}

/**
 * F8：批量隐藏。实现路线选「前端逐条循环既有单条隐藏接口」（Promise 顺序执行）而非新增后端批量端点：
 * 1) 复用既有接口的 RBAC 权限校验、审核事件/留痕链路与缓存失效逻辑，单条行为已验证；
 *    新增批量端点需在服务端重放逐条事务并重复暴露权限面，收益低；
 * 2) 评论治理按分页操作（页大小 ≤50 条），顺序循环耗时可接受。
 * 逐条 try/catch 统计失败数（错误提示由 http 拦截器统一弹出），部分失败不中断其余条目；
 * 完成后清空选择并刷新列表。
 */
async function batchHide() {
  const targets = selectedRows.value.filter((r) => r.status === 1)
  if (!targets.length) return
  await confirmDanger(`将隐藏 ${targets.length} 条评论，隐藏后门户立即不可见。`, '批量隐藏确认')
  batching.value = true
  let failed = 0
  try {
    for (const row of targets) {
      try {
        await commentAdminApi.hide(row.id)
      } catch {
        failed++
      }
    }
  } finally {
    batching.value = false
  }
  if (failed === 0) {
    ElMessage.success(`已隐藏 ${targets.length} 条评论`)
  } else {
    ElMessage.warning(`批量隐藏完成：成功 ${targets.length - failed} 条，失败 ${failed} 条`)
  }
  clearSelection()
  load()
}

/**
 * F8：批量恢复——恢复接口（restore）已存在，故与批量隐藏同理支持；
 * 循环策略、失败统计与收尾逻辑同 batchHide（见其注释）。
 */
async function batchRestore() {
  const targets = selectedRows.value.filter((r) => r.status !== 1)
  if (!targets.length) return
  await confirmDanger(`将恢复 ${targets.length} 条评论为门户可见。`, '批量恢复确认')
  batching.value = true
  let failed = 0
  try {
    for (const row of targets) {
      try {
        await commentAdminApi.restore(row.id)
      } catch {
        failed++
      }
    }
  } finally {
    batching.value = false
  }
  if (failed === 0) {
    ElMessage.success(`已恢复 ${targets.length} 条评论`)
  } else {
    ElMessage.warning(`批量恢复完成：成功 ${targets.length - failed} 条，失败 ${failed} 条`)
  }
  clearSelection()
  load()
}

onMounted(load)
</script>

<style scoped>
/* F21：书名跳转链接——砖红信号色（DESIGN.md §2：链接属砖红配额内），hover 下划线沿用文字链接语言 */
.book-link {
  color: var(--color-accent);
  text-decoration: none;
}
.book-link:hover {
  text-decoration: underline;
}

/* F8：批量操作条——表格上方的行内操作带，纸面加深一阶 + 发丝线框，颜色全走设计 token */
.batch-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 8px 12px;
  margin-bottom: 12px;
  background: var(--color-paper-2);
  border: 1px solid var(--color-rule);
}
.batch-info {
  font-family: var(--font-ui);
  font-size: 13px;
  color: var(--color-ink-2);
}
</style>
