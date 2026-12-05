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
        <el-select v-model="query.status" placeholder="状态" clearable style="width:140px" @change="search">
          <el-option label="正常" :value="1" />
          <el-option label="已隐藏" :value="0" />
        </el-select>
        <el-button type="primary" plain @click="search">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="records" style="width:100%">
        <el-table-column label="评论人" width="140">
          <template #default="{ row }">{{ row.nickname || `#${row.userId}` }}</template>
        </el-table-column>
        <el-table-column label="内容" min-width="320">
          <template #default="{ row }">
            <div class="cell-title">{{ row.content }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="likeCount" label="点赞" width="80" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" effect="plain">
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
      <el-pagination v-model:current-page="query.current" v-model:page-size="query.size"
        :total="total" :page-sizes="[10, 20, 50]" layout="total, sizes, prev, pager, next"
        style="margin-top:16px;justify-content:flex-end;" @change="load" />
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：评论治理：全量分页（内容/状态过滤）、隐藏（status=0 门户立即不可见）、恢复、软删（顶层级联楼内回复）。
 */

import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { commentAdminApi } from '../../api/content'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const loading = ref(false)
const records = ref<any[]>([])
const total = ref(0)
const query = reactive<any>({ current: 1, size: 10, keyword: '', status: null })

const can = (code: string) => store.hasPerm(code)

async function load() {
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
  await ElMessageBox.confirm('确定删除该评论吗？顶层评论会连同其全部回复一起删除。', '删除确认', { type: 'warning' })
  await commentAdminApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}

onMounted(load)
</script>

<style scoped>
.filter-bar {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}
</style>
