<template>
  <div>
    <!-- 页题：栏目名 + 一句提要；右侧文字链去书架（不粘箭头字符） -->
    <div class="page-title">
      <div><h1>个人中心</h1><p>签到、积分与兑换记录都在这里</p></div>
      <router-link class="more-link" to="/bookshelf">我的书架</router-link>
    </div>

    <!-- 读者卡双栏：左会员卡 + 签到日历，右商城与统计行列表 -->
    <div class="profile-grid">
      <!-- 左栏：读者会员卡 -->
      <aside class="stack">
        <div class="panel-card">
          <!-- 会员卡头：方形头像 + 昵称 + 订户名（报纸全直角） -->
          <div class="member-head">
            <el-avatar :size="52" shape="square" :src="store.user?.avatar">{{ store.displayName[0] }}</el-avatar>
            <div>
              <h3 class="member-name">{{ store.displayName }}</h3>
              <div class="member-id">@{{ store.user?.username }}</div>
            </div>
          </div>
          <!-- 积分余额：大数字是版面主角，砖红只给关键值 -->
          <div class="member-points">
            <div class="points-label">当前积分</div>
            <div class="points-balance">{{ formatNumber(account.balance) }}</div>
            <div class="points-sum">累计获得 {{ formatNumber(account.totalEarned) }} · 累计消耗 {{ formatNumber(account.totalSpent) }}</div>
          </div>
          <el-button type="primary" class="sign-btn" :disabled="monthData.signedToday" @click="signIn">
            {{ monthData.signedToday ? '今天已签到' : '签到领积分 +5' }}
          </el-button>
        </div>

        <!-- 签到日历：全局 calendar-grid 已直角砖红化 -->
        <div class="panel-card">
          <div class="cal-head">
            <div>
              <h3 class="cal-title">本月签到</h3>
              <div class="cal-sub">连续 {{ monthData.continuousDays }} 天</div>
            </div>
            <span class="cal-month">{{ monthData.month }}</span>
          </div>
          <div class="calendar-grid">
            <div v-for="d in ['日','一','二','三','四','五','六']" :key="d" class="calendar-cell head">{{ d }}</div>
            <div v-for="(day, idx) in calendarCells" :key="idx" class="calendar-cell" :class="{ signed: day && signedSet.has(day), today: day === todayNum }">
              {{ day || '' }}
            </div>
          </div>
        </div>
      </aside>

      <!-- 右栏：积分商城 + 记录行式列表 -->
      <div class="stack">
        <!-- 积分商城：goods-grid 三栏直角货卡 -->
        <section class="section">
          <div class="section-head">
            <div>
              <h2>积分商城<span class="count">余额 {{ formatNumber(account.balance) }}</span></h2>
              <p>虚拟权益 · 兑换即时到账</p>
            </div>
          </div>
          <div class="goods-grid">
            <div v-for="g in goods" :key="g.id" class="goods-card">
              <h4>{{ g.name }}</h4>
              <!-- F7：不再直出 configJson 原文，安全解析 note 字段展示，解析失败回退固定文案 -->
              <p>{{ formatConfigNote(g.configJson) }}</p>
              <div class="goods-foot">
                <span class="price">{{ formatNumber(g.pointsPrice) }} <small>积分</small></span>
                <!--
                  F4：章节/整书券必须绑定解锁目标，而个人中心没有书籍上下文
                  （业务约束来自后端兑换接口的校验：无目标必拒），所以这里不提供直接兑换。
                  按钮改为可点击，点击仅做引导说明，不再是一按没反应的禁用死路。
                -->
                <el-button v-if="needsTarget(g)" size="small" @click="guideToBookUnlock(g)">去书页解锁</el-button>
                <el-button v-else size="small" :loading="exchanging === g.id" :disabled="exchanging !== null || account.balance < g.pointsPrice || g.stock <= 0" @click="exchange(g)">兑换</el-button>
              </div>
              <!-- F6：兑换不可用时的原因小注（售罄 / 积分差额），可正常兑换时不显示 -->
              <div v-if="exchangeHint(g)" class="goods-hint">{{ exchangeHint(g) }}</div>
            </div>
          </div>
          <!-- F3：加载中显示 loading-block，空态只在加载完成且确实为空时出现 -->
          <div v-if="loading" class="loading-block">正在加载…</div>
          <div v-if="!loading && goods.length === 0" class="empty-state">商城暂时没有可兑换的物品</div>
        </section>

        <!-- 积分流水：行式列表，砖红只标收入关键值 -->
        <section class="section">
          <div class="section-head">
            <div><h2>积分流水</h2><p>每一笔获得与消耗都有据可查</p></div>
          </div>
          <div class="ledger">
            <div v-for="row in logs" :key="row.id" class="list-row">
              <span class="row-title">{{ bizTypeText(row) }}</span>
              <span class="row-sub">{{ row.remark || '积分变动' }}</span>
              <span class="row-meta">
                <span class="amount" :class="{ earn: row.changeAmount > 0 }">{{ row.changeAmount > 0 ? '+' : '' }}{{ formatNumber(row.changeAmount) }}</span>
                <span>余额 {{ formatNumber(row.balanceAfter) }}</span>
                <span>{{ formatDateTime(row.createTime) }}</span>
              </span>
            </div>
            <!-- F3：加载中显示 loading-block，空态只在加载完成且确实为空时出现 -->
            <div v-if="loading" class="loading-block">正在加载…</div>
            <div v-if="!loading && logs.length === 0" class="empty-state">还没有积分记录</div>
          </div>
        </section>

        <!-- 兑换订单：行式列表 -->
        <section class="section">
          <div class="section-head">
            <div><h2>兑换订单</h2><p>订单与券码可随时回查</p></div>
          </div>
          <div class="ledger">
            <div v-for="row in orders" :key="row.id" class="list-row">
              <span class="row-title">{{ row.orderNo }}</span>
              <span class="row-sub">券码 {{ row.couponCode || '—' }} · {{ orderStatusText(row.status) }}</span>
              <span class="row-meta">
                <span class="cost">{{ formatNumber(row.pointsCost) }} 积分</span>
                <span>{{ formatDateTime(row.createTime) }}</span>
              </span>
            </div>
            <!-- F3：加载中显示 loading-block，空态只在加载完成且确实为空时出现 -->
            <div v-if="loading" class="loading-block">正在加载…</div>
            <div v-if="!loading && orders.length === 0" class="empty-state">还没有兑换记录</div>
          </div>
        </section>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
/*
 * 页面说明：个人中心（版面角色「读者卡」）：左侧会员卡面板（积分大数字 + 签到
 * 日历），右侧积分商城与积分流水、兑换订单行式列表。
 */

import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { portalApi } from '../api/portal'
import { useUserStore } from '../stores/user'
import { formatConfigNote, formatNumber } from '../utils/format'

const store = useUserStore()
const account = ref<any>({ balance: 0, totalEarned: 0, totalSpent: 0 })
const monthData = ref<any>({ month: '', signedDays: [], continuousDays: 0, signedToday: false })
const goods = ref<any[]>([])
const logs = ref<any[]>([])
const orders = ref<any[]>([])
// F3（第四轮评审）：外层加载标志——空态是最强的系统在说话，商城/流水/订单的
// 「还没有…」空态只允许在数据到达后且确实为空时出现，加载中一律显示 loading-block
const loading = ref(true)
// 兑换进行中的商品 ID：按钮 pending 锁，确保一次确认只发一个请求
const exchanging = ref<any>(null)

/**
 * 积分流水业务类型 → 中文标签映射。
 * 枚举值以后端真实写入为准（rv-content 模块全量 grep setBizType/changePoints 的结果）：
 * - SIGN_IN：每日签到（PointsService）
 * - EXCHANGE：积分商城兑换（PointsService）
 * - RECONCILE_FIX：账实对账修正（PointsService 对账任务）
 * - INIT：新用户初始演示积分（rv-server DataInitializer 种子数据）
 * 后端暂无阅读/解锁类积分写入；未收录的新枚举走「备注 → 原始值」兜底，不裸显内部码优先。
 */
const bizTypeMap: Record<string, string> = {
  SIGN_IN: '签到',
  EXCHANGE: '兑换',
  RECONCILE_FIX: '对账修正',
  INIT: '初始积分'
}

/** 流水标题：先查映射，未收录类型回退备注，最后才裸显原始枚举值兜底。 */
function bizTypeText(row: any): string {
  return bizTypeMap[row.bizType] || row.remark || row.bizType
}

/**
 * F4：兑换订单状态 → 中文映射（与后台 web-admin points/Orders.vue 同表同语义）。
 * 全集经后端 grep 确认：rv-content 的 PointsService 目前仅写入 SUCCESS
 * （schema.sql 默认值一致），PENDING/DELIVERED/REFUNDED/FAILED 为订单生命周期
 * 预留语义（向前兼容）；未知值兜底「处理中」，不再裸显英文枚举。
 */
const orderStatusMap: Record<string, string> = {
  SUCCESS: '兑换成功',
  PENDING: '待发放',
  DELIVERED: '已发放',
  REFUNDED: '已退款',
  FAILED: '兑换失败'
}

/** 订单状态文案：先查映射，未收录状态一律兜底「处理中」。 */
function orderStatusText(status?: string): string {
  return orderStatusMap[String(status || '')] || '处理中'
}

/** 生成日历格子：按当月首日补前置空白，再排 1 号到月末。 */
const calendarCells = computed(() => {
  const month = monthData.value.month || new Date().toISOString().slice(0, 7)
  const [year, m] = month.split('-').map(Number)
  const firstDay = new Date(year, m - 1, 1).getDay()
  const days = new Date(year, m, 0).getDate()
  const cells: (number | null)[] = []
  for (let i = 0; i < firstDay; i++) cells.push(null)
  for (let d = 1; d <= days; d++) cells.push(d)
  return cells
})

/** 已签到日期集合：供日历格命中渲染。 */
const signedSet = computed(() => new Set<number>(monthData.value.signedDays || []))
/** 今日环：仅当展示的月份是当前月时标今天（contribution graph 惯例）。 */
const todayNum = computed(() => {
  const now = new Date()
  const currentMonth = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
  return monthData.value.month === currentMonth ? now.getDate() : 0
})

/** 加载积分账户与本月签到数据。 */
async function loadAccount() {
  account.value = await portalApi.pointsAccount()
  monthData.value = await portalApi.signMonth()
}

/** 加载积分商城在售商品。 */
async function loadGoods() {
  goods.value = await portalApi.goods()
}

/** 并行拉取积分流水与兑换订单各一页（每页 20 条）。 */
async function loadRecords() {
  const [logPage, orderPage] = await Promise.all([
    portalApi.pointsLogs({ current: 1, size: 20 }),
    portalApi.orders({ current: 1, size: 20 })
  ])
  logs.value = logPage.records || []
  orders.value = orderPage.records || []
}

/** 一次性刷新全部面板数据；F3：finally 复位加载标志，失败时不让空列表冒充空态。 */
async function loadAll() {
  try {
    await Promise.all([loadAccount(), loadGoods(), loadRecords()])
  } finally {
    loading.value = false
  }
}

/** 今日签到：成功后刷新账户与流水（重复签到由拦截器统一提示）。 */
async function signIn() {
  try {
    const result = await portalApi.signIn()
    ElMessage.success(`签到成功，+${result.reward} 积分，连续 ${result.continuousDays} 天`)
    await loadAccount()
    await loadRecords()
  } catch (e) {
    // interceptor handles duplicate sign-in
  }
}

/** 积分兑换：确认后携幂等键下单，成功弹券码并全量刷新；进行中加锁防重复提交。 */
async function exchange(g: any) {
  if (exchanging.value !== null) return
  // 双保险：后端也会拒绝，这里先拦住，避免用户点了才看到报错
  if (needsTarget(g)) {
    ElMessage.warning('章节/整书券需绑定书籍目标，请在书籍详情页发起解锁后兑换')
    return
  }
  await ElMessageBox.confirm(`使用 ${g.pointsPrice} 积分兑换「${g.name}」？`, '兑换确认', { type: 'warning' })
  exchanging.value = g.id
  try {
    // 幂等键由前端生成：服务端据此识别重复提交并返回首次订单
    const result = await portalApi.exchange({ goodsId: g.id, idempotencyKey: newIdempotencyKey() })
    ElMessageBox.alert(`兑换成功！券码：${result.couponCode}，订单号：${result.orderNo}`, '兑换成功', { type: 'success' })
    await loadAll()
  } finally {
    exchanging.value = null
  }
}

/** 章节/整书券需要绑定解锁目标（后端按 type 含 CHAPTER/BOOK 判定），个人中心无书籍上下文。 */
function needsTarget(g: any): boolean {
  const type = String(g.type || '').toUpperCase()
  return type.includes('CHAPTER') || type.includes('BOOK')
}

/**
 * F4：「去书页解锁」点击引导——章节/整书券必须绑定解锁目标，后端兑换接口在
 * 缺少目标时必然拒绝（业务约束来自 rv-content 积分兑换校验），而个人中心
 * 没有书籍上下文，无法替用户选定目标，因此这里只做引导：提示用户去对应
 * 书籍详情页兑换章节券/整书券，成功后回到个人中心查看。
 */
function guideToBookUnlock(g: any) {
  ElMessage.info(`「${g.name}」需要绑定到具体书籍：请进入对应书籍详情页兑换章节券/整书券，成功后回到个人中心即可查看。`)
}

/**
 * F6：兑换按钮不可用时的原因小注（仅针对可直接兑换的商品）：
 * 库存为 0 显示「已售罄」；积分不足显示差额「积分还差 N」；可正常兑换返回空串（不渲染）。
 */
function exchangeHint(g: any): string {
  if (needsTarget(g)) return '' // 去书页解锁按钮有自己的引导文案，不走这个小注
  if (Number(g.stock) <= 0) return '已售罄'
  const gap = Number(g.pointsPrice || 0) - Number(account.value.balance || 0)
  if (gap > 0) return `积分还差 ${formatNumber(gap)}`
  return ''
}

/** 优先用 crypto.randomUUID；不支持时降级为时间戳 + 随机串（仍满足列宽限制）。 */
function newIdempotencyKey(): string {
  const webCrypto = (globalThis as any).crypto
  if (webCrypto && typeof webCrypto.randomUUID === 'function') {
    return webCrypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`
}

/** 时间格式化：ISO 串转「YYYY-MM-DD HH:mm」，去掉 T 分隔符，空值回退「—」。 */
function formatDateTime(value?: string): string {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return String(value)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

onMounted(loadAll)
</script>

<style scoped>
/* 左右栏内纵向堆叠间距（栅格间距由全局 profile-grid 提供） */
.stack { display: flex; flex-direction: column; gap: 24px; }

/* ---- 会员卡：卡头 + 积分块 + 签到钮 ---- */
.member-head { display: flex; align-items: center; gap: 14px; }
.member-name { margin: 0 0 4px; font-family: var(--font-display); font-size: 18px; font-weight: 700; }
.member-id { color: var(--color-muted); font-size: 12px; font-family: var(--font-ui); }
.member-points { margin-top: 18px; padding-top: 16px; border-top: 1px solid var(--color-rule); }
.points-sum { color: var(--color-muted); font-size: 12px; font-family: var(--font-ui); font-variant-numeric: tabular-nums; }
.sign-btn { width: 100%; margin-top: 16px; }

/* ---- 签到日历卡头：栏名 + 月份元数据 ---- */
.cal-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
.cal-title { margin: 0; font-family: var(--font-display); font-size: 16px; font-weight: 700; }
.cal-sub { color: var(--color-muted); font-size: 12px; font-family: var(--font-ui); margin-top: 4px; }
.cal-month { color: var(--color-muted); font-size: 12px; font-family: var(--font-ui); font-variant-numeric: tabular-nums; }

/* ---- 行式账目：编号/类型是数据，用操作轨；收入金额砖红关键值 ---- */
.ledger .row-title { font-family: var(--font-ui); font-size: 13px; font-weight: 600; max-width: 38%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ledger .empty-state { padding: 30px 0; }
.amount { font-weight: 600; color: var(--color-muted); }
.amount.earn { color: var(--color-accent); }
.cost { color: var(--color-ink-2); font-weight: 600; }

/* ---- 商城货卡底行：价格与兑换钮两端对齐 ---- */
.goods-foot { display: flex; align-items: center; justify-content: space-between; }
/* ---- F6：兑换不可用原因小注——12px 弱化色，右对齐贴兑换钮一侧 ---- */
.goods-hint { margin-top: 6px; text-align: right; color: var(--color-muted); font-size: 12px; font-family: var(--font-ui); font-variant-numeric: tabular-nums; }
</style>
