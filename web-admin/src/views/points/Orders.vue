<template>
  <div>
    <div class="page-head">
      <div>
        <h1>兑换订单</h1>
        <p>查看积分兑换流水与权益发放结果</p>
      </div>
      <div class="page-actions">
        <el-button :icon="Refresh" @click="load">刷新</el-button>
        <el-button type="primary" plain @click="reconcile">执行对账</el-button>
      </div>
    </div>

    <div class="panel table-panel">
      <el-table v-loading="loading" :data="orders" style="width:100%">
        <el-table-column prop="orderNo" label="订单号" min-width="210" />
        <el-table-column prop="userId" label="用户 ID" width="120" />
        <el-table-column prop="goodsId" label="商品 ID" width="110" />
        <el-table-column label="消耗积分" width="110">
          <template #default="{ row }"><span class="amount">{{ row.pointsCost }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><el-tag type="success" effect="plain">{{ row.status }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="couponCode" label="券码" width="150" />
        <el-table-column prop="createTime" label="创建时间" width="170" />
      </el-table>
      <div class="pager">
        <el-pagination v-model:current-page="query.current" v-model:page-size="query.size" background layout="total, prev, pager, next" :total="total" @current-change="load" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：兑换订单查询：管理端查看全部兑换订单。
 */

import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { goodsApi } from '../../api/points'

const loading = ref(false)
const orders = ref<any[]>([])
const total = ref(0)
const query = reactive({ current: 1, size: 10 })

async function load() {
  loading.value = true
  try {
    const page: any = await goodsApi.orders(query)
    orders.value = page.records || []
    total.value = page.total || 0
  } finally { loading.value = false }
}
async function reconcile() {
  const diffs = await goodsApi.reconcile()
  if (!diffs.length) {
    ElMessage.success('对账完成：账户余额与流水一致')
    return
  }
  // 对出差异后给一次性修正入口：修正会把余额拉回流水和并留下 RECONCILE_FIX 流水
  try {
    await ElMessageBox.confirm(
      `发现 ${diffs.length} 个账户余额与流水不一致：\n${diffs.join('\n')}\n\n修正会以流水为准改写余额，并记录一条修正流水。`,
      '发现差异',
      { type: 'warning', confirmButtonText: '一键修正', cancelButtonText: '稍后处理' }
    )
  } catch {
    return
  }
  const result: any = await goodsApi.fixReconcile()
  ElMessage.success(`已修正 ${result.fixed} 个账户（检出 ${result.checked} 个）`)
}
onMounted(load)
</script>
