<template>
  <div>
    <div class="page-head">
      <div>
        <h1>章节管理</h1>
        <p>按书籍维护目录、正文与发布状态；正文发布前经敏感词机审，命中转待复核</p>
      </div>
      <div class="page-actions">
        <el-button v-if="can('content:chapter:add')" type="primary" :icon="Plus" :disabled="!selectedBook" @click="openCreate">新增章节</el-button>
      </div>
    </div>

    <div class="panel panel-pad">
      <div class="filter-bar">
        <el-select v-model="selectedBook" filterable placeholder="选择书籍" style="width: 320px" @change="loadChapters">
          <el-option v-for="b in books" :key="b.id" :label="`${b.title} · ${b.authorName}`" :value="b.id" />
        </el-select>
        <span class="cell-sub" v-if="selectedBook">共 {{ chapters.length }} 章 · 待复核 {{ pendingCount }} 章</span>
        <div class="spacer"></div>
        <el-button :icon="Refresh" @click="loadChapters">刷新</el-button>
      </div>

      <el-table v-loading="loading" :data="chapters" style="width: 100%">
        <el-table-column prop="chapterNo" label="章节号" width="80" />
        <el-table-column label="标题" min-width="260">
          <template #default="{ row }">
            <div class="cell-title">{{ row.title }}</div>
            <div class="cell-sub">{{ (row.content || '').slice(0, 46) }}{{ (row.content || '').length > 46 ? '…' : '' }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="wordCount" label="字数" width="90" />
        <el-table-column label="VIP" width="80">
          <template #default="{ row }">
            <el-tag v-if="row.isVip" type="warning" effect="plain" size="small">VIP</el-tag>
            <span v-else class="cell-sub">免费</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="statusTagType(row.status)" effect="plain" class="status-tag">{{ statusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="publishTime" label="发布时间" width="160">
          <template #default="{ row }"><span class="cell-sub">{{ row.publishTime || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button v-if="can('content:chapter:edit')" text type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="can('content:chapter:review') && row.status === 'PENDING_REVIEW'" text type="warning" size="small" @click="openReview(row)">复核</el-button>
            <el-button v-if="can('content:chapter:publish') && row.status === 'DRAFT'" text size="small" @click="publish(row)">发布</el-button>
            <el-button v-if="can('content:chapter:delete')" text type="danger" size="small" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑章节' : '新增章节'" width="820px" destroy-on-close>
      <el-form :model="form" label-width="80px">
        <div style="display:grid;grid-template-columns:160px 1fr;gap:16px;">
          <el-form-item label="章节号" required>
            <el-input-number v-model="form.chapterNo" :min="1" :max="9999" style="width:100%" />
          </el-form-item>
          <el-form-item label="标题" required>
            <el-input v-model="form.title" placeholder="例如：第三章 风起" />
          </el-form-item>
        </div>
        <el-form-item label="正文" required>
          <el-input v-model="form.content" type="textarea" :rows="14" placeholder="粘贴或输入章节正文（发布前经敏感词机审）" />
        </el-form-item>
        <div style="display:grid;grid-template-columns:1fr 1fr;gap:16px;">
          <el-form-item label="VIP">
            <el-switch v-model="form.isVip" active-text="VIP 章节" />
          </el-form-item>
          <el-form-item label="字数">
            <span class="cell-sub">约 {{ (form.content || '').replace(/\s/g, '').length }} 字</span>
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reviewVisible" title="复核待审章节" width="680px" destroy-on-close>
      <div v-if="reviewing" style="margin-bottom:12px;">
        <div class="cell-title" style="font-size:15px;">第 {{ reviewing.chapterNo }} 章 · {{ reviewing.title }}</div>
        <div class="cell-sub" v-if="lastHitWords">机审命中：{{ lastHitWords }}</div>
      </div>
      <el-form label-width="80px">
        <el-form-item label="复核结论">
          <el-radio-group v-model="reviewAction">
            <el-radio value="APPROVE">放行发布</el-radio>
            <el-radio value="REJECT">驳回修改</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="reviewAction === 'REJECT' ? '驳回备注' : '备注'">
          <el-input v-model="reviewRemark" type="textarea" :rows="3"
            :placeholder="reviewAction === 'REJECT' ? '驳回必填，请说明原因' : '可留空'" />
        </el-form-item>
      </el-form>
      <div v-if="history.length" style="margin-top:8px;">
        <div class="cell-title" style="margin-bottom:8px;">审核历史</div>
        <el-table :data="history" size="small" style="width:100%">
          <el-table-column prop="createTime" label="时间" width="170" />
          <el-table-column label="动作" width="130">
            <template #default="{ row }"><el-tag size="small" effect="plain">{{ actionText(row.action) }}</el-tag></template>
          </el-table-column>
          <el-table-column prop="operatorId" label="操作人" width="90">
            <template #default="{ row }"><span class="cell-sub">#{{ row.operatorId }}</span></template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="180">
            <template #default="{ row }"><span class="cell-sub">{{ row.remark || '—' }}</span></template>
          </el-table-column>
        </el-table>
      </div>
      <template #footer>
        <el-button @click="reviewVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitReview">提交复核</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：章节管理：按书籍列出章节、新增/编辑正文与 VIP 标记、发布、删除；
 * 机审命中章节进入待复核，复核人通过复核弹窗放行/驳回并查看审核历史。
 */

import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { auditLogApi, bookApi, chapterApi } from '../../api/content'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const books = ref<any[]>([])
const selectedBook = ref('')
const chapters = ref<any[]>([])
const loading = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const editingId = ref('')
const form = reactive<any>({ chapterNo: 1, title: '', content: '', isVip: false })

const reviewVisible = ref(false)
const reviewing = ref<any>(null)
const reviewAction = ref('APPROVE')
const reviewRemark = ref('')
const history = ref<any[]>([])

const pendingCount = computed(() => chapters.value.filter((c) => c.status === 'PENDING_REVIEW').length)
const lastHitWords = computed(() => {
  const flagged = history.value.find((h) => h.action === 'FLAGGED')
  return flagged?.remark || ''
})
const can = (code: string) => store.hasPerm(code)

function statusText(status: string) {
  if (status === 'PUBLISHED') return '已发布'
  if (status === 'PENDING_REVIEW') return '待复核'
  return '草稿'
}
function statusTagType(status: string) {
  if (status === 'PUBLISHED') return 'success'
  if (status === 'PENDING_REVIEW') return 'warning'
  return 'info'
}
function actionText(action: string) {
  const map: Record<string, string> = {
    FLAGGED: '机审拦截',
    REVIEW_PASSED: '复核放行',
    REVIEW_REJECTED: '复核驳回'
  }
  return map[action] || action
}

async function loadBooks() {
  const page: any = await bookApi.page({ current: 1, size: 100 })
  books.value = page.records || []
  if (!selectedBook.value && books.value.length) {
    selectedBook.value = books.value[0].id
    await loadChapters()
  }
}
async function loadChapters() {
  if (!selectedBook.value) return
  loading.value = true
  try {
    chapters.value = await chapterApi.list(selectedBook.value)
  } finally {
    loading.value = false
  }
}
function openCreate() {
  editingId.value = ''
  const nextNo = chapters.value.length ? Math.max(...chapters.value.map((c) => c.chapterNo || 0)) + 1 : 1
  Object.assign(form, { chapterNo: nextNo, title: '', content: '', isVip: false })
  dialogVisible.value = true
}
function openEdit(row: any) {
  editingId.value = row.id
  Object.assign(form, { chapterNo: row.chapterNo, title: row.title, content: row.content || '', isVip: !!row.isVip })
  dialogVisible.value = true
}
async function save() {
  if (!form.title || !form.content || !form.chapterNo) {
    ElMessage.warning('请填写章节号、标题与正文')
    return
  }
  saving.value = true
  try {
    const payload = { ...form, bookId: selectedBook.value }
    if (editingId.value) {
      await chapterApi.update(editingId.value, payload)
      ElMessage.success('章节已更新')
    } else {
      await chapterApi.create(payload)
      ElMessage.success('章节已创建')
    }
    dialogVisible.value = false
    await loadChapters()
  } finally {
    saving.value = false
  }
}
async function publish(row: any) {
  await chapterApi.publish(row.id)
  ElMessage.success('章节已发布')
  loadChapters()
}
async function openReview(row: any) {
  reviewing.value = row
  reviewAction.value = 'APPROVE'
  reviewRemark.value = ''
  reviewVisible.value = true
  const page: any = await auditLogApi.page({ bizType: 'CHAPTER', bizId: row.id, current: 1, size: 20 })
  history.value = page.records || []
}
async function submitReview() {
  if (reviewAction.value === 'REJECT' && !reviewRemark.value.trim()) {
    ElMessage.warning('驳回必须填写备注')
    return
  }
  saving.value = true
  try {
    await chapterApi.review(reviewing.value.id, { action: reviewAction.value, remark: reviewRemark.value.trim() })
    ElMessage.success(reviewAction.value === 'APPROVE' ? '已放行发布' : '已驳回至草稿')
    reviewVisible.value = false
    await loadChapters()
  } finally {
    saving.value = false
  }
}
async function remove(row: any) {
  await ElMessageBox.confirm(`确定删除「${row.title}」吗？`, '删除确认', { type: 'warning' })
  await chapterApi.remove(row.id)
  ElMessage.success('已删除')
  loadChapters()
}

onMounted(loadBooks)
</script>
