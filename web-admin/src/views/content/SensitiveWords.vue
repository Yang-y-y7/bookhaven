<template>
  <div>
    <div class="page-head">
      <div>
        <h1>敏感词库</h1>
        <p>词库变更即时生效（扫描器热更新），空词库时机审全通过</p>
      </div>
      <div class="page-actions">
        <el-button v-if="can('content:sensitive:add')" type="primary" :icon="Plus" @click="addVisible = true">新增敏感词</el-button>
        <el-button v-if="can('content:sensitive:add')" @click="openImport">批量导入</el-button>
      </div>
    </div>

    <div class="panel table-panel">
      <div class="toolbar">
        <el-input v-model="query.keyword" placeholder="按词模糊搜索" clearable style="width:240px" @keyup.enter="search" />
        <el-button type="primary" plain @click="search">查询</el-button>
      </div>
      <el-table v-loading="loading" :data="records" style="width:100%">
        <el-table-column prop="word" label="敏感词" min-width="220">
          <template #default="{ row }"><span style="font-weight:600;">{{ row.word }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-switch v-if="can('content:sensitive:edit')" :model-value="row.enabled === 1" :active-text="'启用'"
              inline-prompt @change="toggle(row)" />
            <el-tag v-else :type="row.enabled === 1 ? 'success' : 'info'" effect="plain">{{ row.enabled === 1 ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="添加时间" width="180">
          <template #default="{ row }"><span class="cell-sub">{{ row.createTime }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button v-if="can('content:sensitive:delete')" text type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <!-- 分页：统一走全局 pager 容器（右对齐），去掉旧内联样式（F16） -->
      <div class="pager">
        <el-pagination v-model:current-page="query.current" v-model:page-size="query.size"
          :total="total" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next"
          @change="load" />
      </div>
    </div>

    <el-dialog v-model="addVisible" title="新增敏感词" width="460px" destroy-on-close>
      <el-form label-width="80px">
        <el-form-item label="敏感词" required><el-input v-model="newWord" placeholder="输入敏感词" @keyup.enter="add" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="add">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="importVisible" title="批量导入敏感词" width="560px" destroy-on-close>
      <p class="cell-sub" style="margin:0 0 8px;">每行一个词，重复词与库中已存在的词会被自动跳过。</p>
      <el-input v-model="importText" type="textarea" :rows="10" placeholder="示例敏感词一&#10;示例敏感词二" />
      <template #footer>
        <el-button @click="importVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="importBatch">导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：敏感词库管理：分页搜索、单个新增、批量导入、启停、删除。
 * 词变更由后端即时重建 DFA 扫描器，无需重启。
 */

import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import { sensitiveWordApi } from '../../api/content'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const loading = ref(false)
const saving = ref(false)
const records = ref<any[]>([])
const total = ref(0)
const query = reactive<any>({ current: 1, size: 10, keyword: '' })
const addVisible = ref(false)
const importVisible = ref(false)
const newWord = ref('')
const importText = ref('')

const can = (code: string) => store.hasPerm(code)

async function load() {
  loading.value = true
  try {
    const result = await sensitiveWordApi.page(query)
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
async function add() {
  if (!newWord.value.trim()) { ElMessage.warning('请输入敏感词'); return }
  saving.value = true
  try {
    await sensitiveWordApi.add(newWord.value.trim())
    ElMessage.success('已添加')
    addVisible.value = false
    newWord.value = ''
    await load()
  } finally {
    saving.value = false
  }
}
function openImport() {
  importText.value = ''
  importVisible.value = true
}
async function importBatch() {
  const words = importText.value.split('\n').map((line) => line.trim()).filter(Boolean)
  if (!words.length) { ElMessage.warning('请粘贴至少一个词'); return }
  saving.value = true
  try {
    const added = await sensitiveWordApi.addBatch(words)
    ElMessage.success(`导入完成：新增 ${added} 个，跳过重复 ${words.length - added} 个`)
    importVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}
async function toggle(row: any) {
  const next = row.enabled === 1 ? 0 : 1
  await sensitiveWordApi.update(row.id, next)
  row.enabled = next
  ElMessage.success(next === 1 ? '已启用' : '已停用')
}
async function remove(row: any) {
  await ElMessageBox.confirm(`确定删除敏感词「${row.word}」吗？`, '删除确认', { type: 'warning' })
  await sensitiveWordApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}
</style>
