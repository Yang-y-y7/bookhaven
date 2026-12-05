<template>
  <div>
    <div class="page-head">
      <div>
        <h1>章节管理</h1>
        <p>按书籍维护目录、正文与发布状态；正文发布前经敏感词机审，命中转待复核，可切「只看待复核」跨书集中处理</p>
      </div>
      <div class="page-actions">
        <el-button v-if="can('content:chapter:add')" type="primary" :icon="Plus" :disabled="!selectedBook" @click="openCreate">新增章节</el-button>
      </div>
    </div>

    <div class="panel panel-pad">
      <div class="filter-bar">
        <!-- 书籍下拉：远程搜索（F25），按关键字拉取替代原「一次取前 100 本」封顶；选中书籍即退出跨书待复核视图（F2） -->
        <el-select v-model="selectedBook" filterable remote clearable :remote-method="searchBooks" :loading="bookSearching"
          placeholder="输入书名搜索书籍" style="width: 320px" @change="onBookChange">
          <el-option v-for="b in books" :key="b.id" :label="`${b.title} · ${b.authorName}`" :value="b.id" />
        </el-select>
        <!-- F2：跨书待复核开关——开启后清空书籍选择，仅按 status=PENDING_REVIEW 拉全库待复核章节；再次点击退回单书模式 -->
        <el-button :type="pendingOnly ? 'warning' : 'default'" :plain="!pendingOnly" @click="togglePendingOnly">只看待复核</el-button>
        <span class="cell-sub" v-if="pendingOnly">跨书视图 · 待复核共 {{ chapters.length }} 章</span>
        <span class="cell-sub" v-else-if="selectedBook">共 {{ chapters.length }} 章 · 待复核 {{ pendingCount }} 章</span>
        <div class="spacer"></div>
        <el-button :icon="Refresh" @click="loadChapters">刷新</el-button>
      </div>

      <!-- F8：跨书待复核批量放行操作条——仅跨书待复核视图出现（单书视图保持既有单条流，不加批量）；
           驳回必须逐条填写备注，故批量仅支持放行，驳回仍走单条复核弹窗 -->
      <div v-if="pendingOnly && selectedRows.length > 0" class="batch-bar">
        <span class="batch-info">已选 {{ selectedRows.length }} 章待复核</span>
        <el-button v-if="can('content:chapter:review')" type="primary" plain size="small"
          :loading="batching" @click="batchApprove">批量放行（{{ selectedRows.length }}）</el-button>
        <el-button text size="small" @click="clearSelection">取消选择</el-button>
      </div>

      <el-table v-loading="loading" :data="pagedChapters" style="width: 100%" :empty-text="emptyText"
        ref="chapterTableRef" @selection-change="onSelectionChange">
        <!-- F8：批量操作选择列——仅跨书待复核视图启用；单书视图不渲染，列表行为与原先一致 -->
        <el-table-column v-if="pendingOnly" type="selection" width="46" />
        <!-- F2：跨书待复核视图增加「所属书籍」列，书名来自 bookId → 书名映射（未命中兜底 #bookId） -->
        <el-table-column v-if="pendingOnly" label="所属书籍" min-width="180">
          <template #default="{ row }">
            <div class="cell-title">{{ bookTitleMap[row.bookId] || '#' + row.bookId }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="chapterNo" label="章节号" width="80" />
        <el-table-column label="标题" min-width="260">
          <template #default="{ row }">
            <div class="cell-title">{{ row.title }}</div>
            <div class="cell-sub">{{ (row.content || '').slice(0, 46) }}{{ (row.content || '').length > 46 ? '…' : '' }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="wordCount" label="字数" width="90">
          <template #default="{ row }"><span class="amount">{{ row.wordCount }}</span></template>
        </el-table-column>
        <el-table-column label="VIP" width="80">
          <template #default="{ row }">
            <el-tag v-if="row.isVip" type="warning" effect="plain" size="small" class="status-tag">VIP</el-tag>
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

      <!-- F22：客户端分页——章节列表接口为全量返回（单书数百级、跨书待复核量更小），前端切片分页
           避免动后端契约；数据量到千级时再切后端分页。翻页后滚回内容区顶部 -->
      <div v-if="chapters.length > PAGE_SIZE" class="pager">
        <el-pagination
          v-model:current-page="pageCurrent"
          :page-size="PAGE_SIZE"
          :total="chapters.length"
          :pager-count="7"
          layout="total, prev, pager, next"
          @current-change="scrollContentTop"
        />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑章节' : '新增章节'" width="820px" destroy-on-close>
      <!-- F30：已发布章编辑警示（后端 update 编辑即重走机审：未命中保持 PUBLISHED 立即生效，命中转待复核并暂时下线） -->
      <div v-if="editingPublished" class="published-tip">
        该章已发布：保存后内容立即更新；若新内容命中敏感词将转「待复核」并从读者端暂时下线，复核通过后重新发布。
      </div>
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
      <!-- 正文只读区（F3）：复核人必须能读到被审正文才能放行/驳回；机审命中词以 mark 高亮 -->
      <div v-if="reviewing" class="review-reading">
        <div class="cell-title review-reading-title">章节正文</div>
        <div v-if="reviewContentHtml" class="review-content" v-html="reviewContentHtml"></div>
        <div v-else class="review-content review-content-empty">（正文加载中或为空）</div>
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
            <template #default="{ row }"><el-tag size="small" effect="plain" class="status-tag">{{ actionText(row.action) }}</el-tag></template>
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
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { auditLogApi, bookApi, chapterApi } from '../../api/content'
import { confirmDanger } from '../../utils/confirm'
import { useUserStore } from '../../stores/user'

const store = useUserStore()
const route = useRoute()
const books = ref<any[]>([])
const selectedBook = ref('')
// F2：跨书「只看待复核」模式——true 时不按书籍、仅按 status=PENDING_REVIEW 拉全库章节
const pendingOnly = ref(false)
// F2：跨书视图 bookId → 「书名 · 作者」映射（列表展示用），未命中的行兜底 #bookId
const bookTitleMap = ref<Record<string, string>>({})
// 书籍远程搜索进行中标记：供下拉 loading 态（F25）
const bookSearching = ref(false)
const chapters = ref<any[]>([])
const loading = ref(false)
// F22：客户端分页——章节列表接口为全量返回，单书数百级量前端切片即可，避免后端改动；到千级再后端化
const PAGE_SIZE = 20
const pageCurrent = ref(1)
// F30：编辑对象为已发布章节时，弹窗顶部显示警示条（保存会立即更新读者侧内容并重走机审）
const editingPublished = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const editingId = ref('')
const form = reactive<any>({ chapterNo: 1, title: '', content: '', isVip: false })

const reviewVisible = ref(false)
const reviewing = ref<any>(null)
const reviewAction = ref('APPROVE')
const reviewRemark = ref('')
/** 复核弹窗正文原文：打开弹窗时拉取，只读展示不做编辑态 */
const reviewContent = ref('')
const history = ref<any[]>([])

const pendingCount = computed(() => chapters.value.filter((c) => c.status === 'PENDING_REVIEW').length)
/** F22：当前页章节切片——单书视图与跨书待复核视图共用 chapters 数据源，分页状态也共用（数据源切换时在 loadChapters 统一重置） */
const pagedChapters = computed(() => {
  const start = (pageCurrent.value - 1) * PAGE_SIZE
  return chapters.value.slice(start, start + PAGE_SIZE)
})
/** F22：翻页后把后台内容区（el-main，后台滚动容器）滚回顶部，避免停留在大表尾部 */
function scrollContentTop() {
  document.querySelector('.admin-content')?.scrollTo({ top: 0 })
}
/** 空表占位文案：按当前视图给出引导（F2） */
const emptyText = computed(() => {
  if (pendingOnly.value) return '暂无待复核章节'
  return selectedBook.value ? '该书暂无章节' : '请选择书籍，或点「只看待复核」查看跨书待复核'
})
const lastHitWords = computed(() => {
  const flagged = history.value.find((h) => h.action === 'FLAGGED')
  return flagged?.remark || ''
})
/** 机审命中词列表：FLAGGED 留痕 remark 即命中词「、」拼接（后端 flagForReview 落库），拆词并按长度降序（正则「或」分支取首个命中，长词须在前）。 */
const hitWordList = computed(() => {
  if (!lastHitWords.value) return []
  return lastHitWords.value
    .split('、')
    .map((w) => w.trim())
    .filter((w) => w.length > 0)
    .sort((a, b) => b.length - a.length)
})
/**
 * 正文高亮 HTML（F3）：先整体 HTML 转义防 XSS（v-html 直渲染），再把命中词包 <mark>。
 * 多词合并为单趟「或」正则替换，避免后一轮替换命中前一轮插入的 <mark> 标签文本；
 * 同一位置多个词可命中时，长度降序保证最长词优先。
 */
const reviewContentHtml = computed(() => {
  const raw = reviewContent.value || ''
  if (!raw) return ''
  const escaped = escapeHtml(raw)
  const words = hitWordList.value
  if (!words.length) return escaped
  const alternation = words.map((w) => escapeRegExp(escapeHtml(w))).join('|')
  return escaped.replace(new RegExp(alternation, 'g'), (m) => `<mark>${m}</mark>`)
})

/** HTML 转义：尖括号/引号全部换实体，正文里若含标签按纯文本展示（v-html 前必过）。 */
function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

/** 正则元字符转义：命中词可能含 .*+?() 等符号，直接拼 RegExp 会报错或误匹配。 */
function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}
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

/** 初始书籍选项：仅加载前 20 条供下拉，更多书籍通过下拉远程搜索获取（F25）；
 *  F2 起默认进页不再自动选中第一本书，未选书时展示空态引导（跨书待复核或选书）。 */
async function loadBooks() {
  const page: any = await bookApi.page({ current: 1, size: 20 })
  books.value = page.records || []
}

/**
 * F2：拉取书籍分页构建 bookId → 书名映射，供跨书待复核列表展示所属书籍；
 * 复核场景待复核量有限，取前 100 本已够用，未命中的行模板层兜底 #bookId。
 */
async function loadBookTitles() {
  const page: any = await bookApi.page({ current: 1, size: 100 })
  const map: Record<string, string> = {}
  for (const b of page.records || []) map[b.id] = `${b.title} · ${b.authorName}`
  bookTitleMap.value = map
}

/**
 * F2：跨书待复核开关。开启即清空书籍选择并按 status 拉全库待复核；
 * 再次点击退回单书模式并清空列表（等待用户选书）。
 */
async function togglePendingOnly() {
  if (pendingOnly.value) {
    pendingOnly.value = false
    chapters.value = []
    return
  }
  pendingOnly.value = true
  selectedBook.value = ''
  await loadBookTitles()
  await loadChapters()
}

/**
 * F2：书籍下拉联动。选中书籍即退出跨书待复核视图、回到原单书管理流；
 * 清空选择（clearable）时仅清空列表，不改变模式。
 */
function onBookChange() {
  if (selectedBook.value) pendingOnly.value = false
  loadChapters()
}

/**
 * 下拉远程搜索：按关键字取前 20 条更新选项（bookId v-model 与联动逻辑不变）；
 * 选中值回显复用既有 el-option 的 label 绑定（title · authorName）。
 */
async function searchBooks(keyword: string) {
  bookSearching.value = true
  try {
    const page: any = await bookApi.page({ keyword, current: 1, size: 20 })
    books.value = page.records || []
  } finally {
    bookSearching.value = false
  }
}
/** 章节列表加载：跨书待复核模式仅传 status（F2），单书模式保持原 bookId 行为不变。 */
async function loadChapters() {
  // F8：数据源切换/刷新后旧选中行已失效，统一清空批量选择
  clearSelection()
  loading.value = true
  try {
    // F22：数据源（单书/跨书/刷新）变化时统一回到第一页
    pageCurrent.value = 1
    if (pendingOnly.value) {
      chapters.value = await chapterApi.list(undefined, 'PENDING_REVIEW')
    } else {
      if (!selectedBook.value) { chapters.value = []; return }
      chapters.value = await chapterApi.list(selectedBook.value)
    }
  } finally {
    loading.value = false
  }
}
function openCreate() {
  editingId.value = ''
  editingPublished.value = false
  const nextNo = chapters.value.length ? Math.max(...chapters.value.map((c) => c.chapterNo || 0)) + 1 : 1
  Object.assign(form, { chapterNo: nextNo, title: '', content: '', isVip: false })
  dialogVisible.value = true
}
function openEdit(row: any) {
  editingId.value = row.id
  // F30：已发布章编辑前打警示标记（弹窗顶部提示条），新增场景复位
  editingPublished.value = row.status === 'PUBLISHED'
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
/**
 * 打开复核弹窗：重置表单，先以列表行内正文兜底展示，再调详情接口（与编辑弹窗同源，含全文）刷新，
 * 最后加载审核历史；详情拉取失败不阻断复核流程。
 */
async function openReview(row: any) {
  reviewing.value = row
  reviewAction.value = 'APPROVE'
  reviewRemark.value = ''
  reviewContent.value = row.content || ''
  reviewVisible.value = true
  try {
    const detail: any = await chapterApi.detail(row.id)
    reviewContent.value = detail?.content || reviewContent.value
  } catch {
    // 详情接口异常时保留列表行内正文兜底，复核不被阻塞
  }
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
  // F5：删除为不可逆危险操作，换统一确认封装 confirmDanger（确认按钮不自动抢焦点，防回车误触）
  await confirmDanger(`确定删除「${row.title}」吗？删除后不可恢复。`, '删除确认')
  await chapterApi.remove(row.id)
  ElMessage.success('已删除')
  loadChapters()
}

/* ---------------- F8：跨书待复核批量放行 ---------------- */

// F8：表格实例引用（清空勾选用）与选中行集合、批处理进行中标记
const chapterTableRef = ref<any>()
const selectedRows = ref<any[]>([])
const batching = ref(false)

/** F8：表格勾选变化回调——同步选中行集合，供批量操作条计数与按钮显隐 */
function onSelectionChange(rows: any[]) {
  selectedRows.value = rows
}

/** F8：清空勾选——表格 clearSelection + 本地集合复位（操作完成后与刷新前调用） */
function clearSelection() {
  chapterTableRef.value?.clearSelection()
  selectedRows.value = []
}

/**
 * F8：批量放行（仅跨书待复核视图）。实现路线选「前端逐条循环既有单条复核接口」而非新增后端批量端点：
 * 1) 复用既有接口的 RBAC 权限校验、审核留痕（独立事务）、缓存失效与事件通知链路，行为已验证；
 *    新增批量端点要么在服务端重放逐条事务，要么绕开留痕粒度，收益低、风险高；
 * 2) 跨书待复核队列量级小（通常 ≤50 条），顺序循环耗时可接受。
 * 逐条 try/catch 统计失败数（错误提示由 http 拦截器统一弹出），部分失败不中断其余条目；
 * 完成后清空选择并刷新列表。驳回（REJECT）必须逐条填写备注，故批量仅支持放行。
 */
async function batchApprove() {
  const targets = selectedRows.value
  if (!targets.length) return
  await confirmDanger(`将放行 ${targets.length} 章，放行后立即发布至读者端。`, '批量放行确认')
  batching.value = true
  let failed = 0
  try {
    for (const row of targets) {
      try {
        // 与单条复核放行同接口同参数形态；备注注明批量来源，便于审核留痕追溯
        await chapterApi.review(row.id, { action: 'APPROVE', remark: '批量放行' })
      } catch {
        failed++
      }
    }
  } finally {
    batching.value = false
  }
  if (failed === 0) {
    ElMessage.success(`已放行 ${targets.length} 章`)
  } else {
    ElMessage.warning(`批量放行完成：成功 ${targets.length - failed} 章，失败 ${failed} 章`)
  }
  clearSelection()
  loadChapters()
}

/** F2：进页初始化——Dashboard「去复核」带 ?status=PENDING_REVIEW 直达跨书待复核视图；
 *  无 query 时保持默认：不自动选书，展示空态引导。原单书管理流（选书→列表）不受影响。 */
onMounted(async () => {
  if (route.query.status === 'PENDING_REVIEW') {
    pendingOnly.value = true
    await loadBookTitles()
  }
  await loadBooks()
  if (pendingOnly.value) await loadChapters()
})
</script>

<style scoped>
/* F30：已发布章编辑警示条：12px warning 色字 + 深一阶纸底（均走 style.css 既有 token，警告色 token 名为 --el-color-warning） */
.published-tip {
  margin-bottom: 12px;
  padding: 8px 12px;
  background: var(--color-paper-2);
  color: var(--el-color-warning);
  font-size: 12px;
  line-height: 1.6;
}

/* 复核弹窗正文只读区（F3）：纸底 + 1px 发丝线框、320px 高可滚动；正文走 body 轨衬线 15px/1.9 两端对齐 */
.review-reading {
  margin-bottom: 14px;
}
.review-reading-title {
  margin-bottom: 8px;
}
.review-content {
  height: 320px;
  overflow-y: auto;
  padding: 14px 16px;
  border: 1px solid var(--color-rule);
  background: var(--color-paper);
  color: var(--color-ink);
  font-family: var(--font-body);
  font-size: 15px;
  line-height: 1.9;
  text-align: justify;
  white-space: pre-wrap;
  word-break: break-word;
}

/* 机审命中词高亮：去 mark 默认黄底，纸色加深一档（color-mix 掺砖红）+ 砖红墨字 */
.review-content mark {
  background: color-mix(in oklab, var(--color-paper-3), var(--color-accent) 16%);
  color: var(--color-accent);
  padding: 0 1px;
}

/* 空正文占位：居中灰字，颜色一律走 token */
.review-content-empty {
  color: var(--color-muted);
  font-family: var(--font-ui);
  font-size: 13px;
  text-align: center;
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
