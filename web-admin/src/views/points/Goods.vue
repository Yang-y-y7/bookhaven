<template>
  <div>
    <div class="page-head">
      <div>
        <h1>积分商品</h1>
        <p>维护兑换商品、积分价格与库存</p>
      </div>
      <div class="page-actions">
        <el-button v-if="can('points:goods:add')" type="primary" :icon="Plus" @click="openCreate">新增商品</el-button>
      </div>
    </div>

    <div class="panel table-panel">
      <el-table v-loading="loading" :data="goods" style="width:100%">
        <el-table-column prop="name" label="商品名称" min-width="200">
          <!-- 副行说明：安全解析 configJson 的 note 字段展示，不再直出 JSON 原文（F11） -->
          <template #default="{ row }"><div class="cell-title">{{ row.name }}</div><div class="cell-sub">{{ safeConfigNote(row.configJson) }}</div></template>
        </el-table-column>
        <!-- 类型列：中文映射，与新增/编辑弹窗下拉同一套文案（F15） -->
        <el-table-column prop="type" label="类型" width="160">
          <template #default="{ row }">{{ typeText(row.type) }}</template>
        </el-table-column>
        <el-table-column label="积分价格" width="110">
          <!-- F16：列级数值降墨色粗体，砖红不再占用（DESIGN.md 砖红配额——信号色只给链接/当前态/主按钮） -->
          <template #default="{ row }"><span class="amount" style="color:var(--color-ink);font-weight:600;">{{ row.pointsPrice }}</span></template>
        </el-table-column>
        <el-table-column prop="stock" label="库存" width="90" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }"><el-tag :type="row.status === 1 ? 'success' : 'info'" effect="plain">{{ row.status === 1 ? '上架' : '下架' }}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button v-if="can('points:goods:edit')" text type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="can('points:goods:delete')" text type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑商品' : '新增商品'" width="520px" destroy-on-close>
      <el-form :model="form" label-width="90px">
        <el-form-item label="商品名称" required><el-input v-model="form.name" /></el-form-item>
        <el-form-item label="类型" required>
          <el-select v-model="form.type" style="width:100%">
            <el-option label="章节解锁券 (CHAPTER_UNLOCK)" value="CHAPTER_UNLOCK" />
            <el-option label="书籍畅读券 (BOOK_VIP)" value="BOOK_VIP" />
            <el-option label="普通券码 (COUPON)" value="COUPON" />
          </el-select>
        </el-form-item>
        <div style="display:grid;grid-template-columns:1fr 1fr;gap:16px;">
          <el-form-item label="积分价格"><el-input-number v-model="form.pointsPrice" :min="1" style="width:100%" /></el-form-item>
          <el-form-item label="库存"><el-input-number v-model="form.stock" :min="0" style="width:100%" /></el-form-item>
        </div>
        <el-form-item label="状态"><el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="上架" /></el-form-item>
        <!-- F9：原 JSON textarea 拆为「兑换说明」单行输入，保存时前端序列化 { note }，configJson 字段契约不变 -->
        <el-form-item label="兑换说明">
          <el-input v-model="form.configNote" maxlength="100" show-word-limit placeholder="例如：兑换后可在书架激活 30 天畅读" />
          <div class="cell-sub">将展示在兑换卡片与解锁面板</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：积分商品管理：商品 CRUD（价格/库存/上下架）。
 * F9：录入侧「兑换说明」为纯文本（maxlength 100），保存时序列化为 { note } JSON 存 configJson，
 * 杜绝手写 JSON 语法错误；列表展示与门户解析（formatConfigNote 取 note）兼容不变。
 */

import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import { goodsApi } from '../../api/points'
import { confirmDanger } from '../../utils/confirm'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const loading = ref(false)
const saving = ref(false)
const goods = ref<any[]>([])
const dialogVisible = ref(false)
const editingId = ref('')
const form = reactive<any>({ name: '', type: 'CHAPTER_UNLOCK', pointsPrice: 30, stock: 100, status: 1, configNote: '' })
const can = (code: string) => store.hasPerm(code)

// 商品类型中文映射：与新增/编辑弹窗下拉一致（后端枚举 CHAPTER_UNLOCK / BOOK_VIP / COUPON，未知类型兜底显示原值）
const typeText = (t: string) =>
  ({ CHAPTER_UNLOCK: '章节解锁券', BOOK_VIP: '书籍畅读券', COUPON: '普通券码' } as any)[t] || t

/**
 * 安全解析商品 configJson 中的 note 字段，作为列表副行说明展示（F11）。
 * 与门户 utils/format.ts 的 formatConfigNote 同逻辑（后台与门户互不依赖，故本地实现）：
 * 解析失败 / 非字符串 / 无有效 note 一律回退「—」，绝不把 JSON 原文渲染进表格。
 * @param configJson 商品配置 JSON 串（脏数据容忍）
 * @returns note 文案，解析不出时为「—」
 */
function safeConfigNote(configJson: unknown): string {
  if (typeof configJson !== 'string' || !configJson.trim()) return '—'
  try {
    const parsed = JSON.parse(configJson) as { note?: unknown } | null
    const note = parsed?.note
    return typeof note === 'string' && note.trim() ? note : '—'
  } catch {
    // JSON 损坏等解析异常一律走兜底占位符
    return '—'
  }
}

/**
 * 反向解析 configJson 取 note 用于编辑回填（F9）：解析失败 / 无 note / 非字符串一律回退空串；
 * 与列表 safeConfigNote 区分——编辑态需要空串而非「—」占位符，避免把占位符存回库。
 * @param configJson 商品配置 JSON 串（脏数据容忍）
 * @returns note 文案，解析不出时为空串
 */
function parseConfigNote(configJson: unknown): string {
  if (typeof configJson !== 'string' || !configJson.trim()) return ''
  try {
    const note = (JSON.parse(configJson) as { note?: unknown } | null)?.note
    return typeof note === 'string' ? note : ''
  } catch {
    // JSON 损坏等解析异常回退空串，录入后保存会用合法 JSON 覆盖
    return ''
  }
}

async function load() {
  loading.value = true
  try { goods.value = await goodsApi.list() } finally { loading.value = false }
}
function openCreate() {
  editingId.value = ''
  Object.assign(form, { name: '', type: 'CHAPTER_UNLOCK', pointsPrice: 30, stock: 100, status: 1, configNote: '' })
  dialogVisible.value = true
}
function openEdit(row: any) {
  editingId.value = row.id
  // F9：编辑时把存量 configJson 反向解析回填 note（历史任意 JSON 脏数据容忍，回退空串）
  Object.assign(form, { name: row.name, type: row.type, pointsPrice: row.pointsPrice, stock: row.stock, status: row.status, configNote: parseConfigNote(row.configJson) })
  dialogVisible.value = true
}
async function save() {
  if (!form.name) { ElMessage.warning('请填写商品名称'); return }
  saving.value = true
  try {
    // F9：兑换说明序列化为 { note } JSON，configJson 字段名与提交契约不变；说明为空存 {"note":""}（门户/列表解析兼容）；
    // configNote 为录入辅助字段，不随 payload 上送
    const payload = { name: form.name, type: form.type, pointsPrice: form.pointsPrice, stock: form.stock, status: form.status, configJson: JSON.stringify({ note: (form.configNote || '').trim() }) }
    if (editingId.value) await goodsApi.update(editingId.value, payload)
    else await goodsApi.create(payload)
    ElMessage.success('已保存')
    dialogVisible.value = false
    load()
  } finally { saving.value = false }
}
async function remove(row: any) {
  // F5：删除为不可逆危险操作，换统一确认封装 confirmDanger（确认按钮不自动抢焦点，防回车误触）
  await confirmDanger(`确定删除「${row.name}」吗？删除后不可恢复。`, '删除确认')
  await goodsApi.remove(row.id)
  ElMessage.success('已删除')
  load()
}
onMounted(load)
</script>
