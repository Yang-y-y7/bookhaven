/*
 * 端到端验收：积分消费闭环（后台置 VIP → 付费墙 → 登录 → 积分不足 → 签到 → 解锁本章 → 热缓存下匿名仍锁 → 后台订单与对账）
 *
 * 与 verify.mjs 的区别：verify.mjs 只做「页面能打开」的冒烟；本脚本对每步做可判定的断言，
 * 并用带 token 的直连请求核对余额/订单这类看板之外的真相（UI 显示正确不等于账目正确）。
 *
 * 运行前提：后端 8080（真实 MySQL/Redis/RabbitMQ，限流开启）、web-admin 5173、web-portal 5174。
 * 输出：docs/screenshots/e2e-points/*.png + 控制台 PASS/FAIL 清单。
 */
import { chromium } from 'playwright-core'
import { execSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'

const CHROME = process.env.RV_CHROME || 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
const ADMIN = process.env.RV_ADMIN_URL || 'http://localhost:5173'
const PORTAL = process.env.RV_PORTAL_URL || 'http://localhost:5174'
const API = process.env.RV_API_URL || 'http://localhost:8080'
const OUT = process.env.RV_OUT || 'E:\\java-project\\readverse\\docs\\screenshots\\e2e-points'
fs.mkdirSync(OUT, { recursive: true })

const CHAPTER_GOODS_PRICE = Number(process.env.RV_CHAPTER_PRICE || 30)
const BOOK_GOODS_PRICE = Number(process.env.RV_BOOK_PRICE || 100)
const SIGN_IN_REWARD = Number(process.env.RV_SIGN_REWARD || 5)
// 夹具固定起点余额：高于整书价（测得出「积分不足」负向路径），又够付一次本章解锁
const FIXTURE_BALANCE = Number(process.env.RV_FIXTURE_BALANCE || 80)

// 签到只能一天一次：为了让脚本可重复执行，默认复位当天签到（删当天 SIGN_IN 流水 + 同步扣回等额余额 + 清月视图位图）。
// 复位时按流水里的真实 change_amount 回退，保证「余额 == 流水和」这条对账不变式不被夹具破坏。
const MYSQL_CONTAINER = process.env.RV_MYSQL_CONTAINER || 'rv-mysql'
const MYSQL_PASSWORD = process.env.RV_MYSQL_PASSWORD || '123456'
const REDIS_CONTAINER = process.env.RV_REDIS_CONTAINER || 'rv-redis-docker'
const REDIS_PASSWORD = process.env.RV_REDIS_PASSWORD || 'readverse'
const DB_NAME = process.env.RV_DB_NAME || 'readverse'

function mysql(sql) {
  try {
    return execSync(
      `docker exec ${MYSQL_CONTAINER} mysql -uroot -p${MYSQL_PASSWORD} -N --default-character-set=utf8mb4 -e "${sql}"`,
      { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }
    ).trim()
  } catch (e) {
    return ''
  }
}

const results = []
function check(name, ok, detail = '') {
  results.push({ name, ok, detail })
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? '  [' + detail + ']' : ''}`)
}

const httpLog = []
const consoleErrors = []

/** 付费墙 60001、积分不足 60002 都是业务 4xx：浏览器会记成资源加载失败，属预期，不算缺陷。 */
function isExpectedBusinessUrl(url) {
  return url.includes('/api/portal/chapters/') || url.includes('/api/portal/points/exchange')
}

async function api(token, urlPath, options = {}) {
  const res = await fetch(`${API}${urlPath}`, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(options.headers || {})
    }
  })
  let body = null
  try { body = await res.json() } catch { body = null }
  return { status: res.status, body }
}

const browser = await chromium.launch({ executablePath: CHROME, headless: true })
const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, locale: 'zh-CN' })
const page = await context.newPage()

function attachLogging(p) {
  p.on('console', (msg) => {
    if (msg.type() !== 'error') return
    const text = msg.text()
    const loc = msg.location()?.url || ''
    if (/Failed to load resource/.test(text) && isExpectedBusinessUrl(loc)) return
    consoleErrors.push(`console: ${text} @ ${loc}`)
  })
  p.on('pageerror', (err) => consoleErrors.push(`pageerror: ${err.message}`))
  p.on('requestfailed', (req) => {
    if (!req.url().includes('favicon')) consoleErrors.push(`requestfailed: ${req.url()} ${req.failure()?.errorText}`)
  })
  p.on('response', (res) => {
    if (res.status() >= 400) httpLog.push({ status: res.status(), url: res.url() })
  })
}
attachLogging(page)

async function shot(name) {
  await page.screenshot({ path: path.join(OUT, `${name}.png`) })
}

/**
 * 打开章节管理并选中目标书籍。
 * 「书评版」改版后该页按书籍维度展示（默认不列全库章节），必须先在书籍下拉里远程检索并选中，
 * 章节行才会出现；早前版本直接 goto 即可见行的假设已不成立。
 */
async function openBookChapters(bookTitle) {
  await page.goto(`${ADMIN}/content/chapters`, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(1500)
  const bookSelect = page.locator('.filter-bar .el-select').first()
  await bookSelect.click()
  await bookSelect.locator('input').fill(bookTitle)
  await page.waitForTimeout(1500)
  await page.locator('.el-select-dropdown__item').filter({ hasText: bookTitle }).first().click()
  await page.waitForTimeout(1200)
}

/** 轮询直到条件成立，返回是否成立（避免用固定 sleep 等异步结果）。 */
async function until(fn, timeout = 10000, interval = 250) {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    try {
      if (await fn()) return true
    } catch { /* 继续轮询 */ }
    await new Promise((r) => setTimeout(r, interval))
  }
  return false
}

const state = {
  adminToken: '',
  readerToken: '',
  book: null,
  chapter: null,
  balanceBefore: 0,
  balanceAfterSignIn: 0,
  ordersBefore: 0
}

try {
  // ---------------- Phase 0：环境自检 ----------------
  const health = await api(null, '/api/portal/books?size=1')
  check('后端 8080 可用', health.status === 200 && Array.isArray(health.body?.data?.records),
    `http=${health.status}`)
  if (health.status !== 200) throw new Error('后端不可用，后续步骤无法执行')

  // ---------------- Phase 1：后台把一章置为 VIP（真实后台 UI） ----------------
  await page.goto(`${ADMIN}/login`, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(800)
  const adminInputs = page.locator('.login-box input')
  await adminInputs.nth(0).fill('admin')
  await adminInputs.nth(1).fill('Admin@123')
  await page.locator('.login-btn').click()
  await page.waitForURL('**/dashboard', { timeout: 20000 })
  await page.waitForTimeout(1200)
  state.adminToken = await page.evaluate(() => localStorage.getItem('rv_admin_token') || '')
  check('管理员登录成功并取得 token', !!state.adminToken)

  // 章节页默认选中的就是 bookApi.page 的第一本，按接口取同一份数据，避免和下拉框较劲
  const booksResp = await api(state.adminToken, '/api/admin/books?current=1&size=100')
  const books = booksResp.body?.data?.records || []
  check('后台书籍列表可读', books.length > 0, `books=${books.length}`)
  if (!books.length) throw new Error('无可用于验收的书籍')

  state.book = books[0]
  const chaptersResp = await api(state.adminToken, `/api/admin/chapters?bookId=${state.book.id}`)
  const chapters = chaptersResp.body?.data || []
  // 选一个已发布且当前免费的章节：它能在付费墙下被置 VIP 而不改动机审状态
  state.chapter = chapters.find((c) => c.status === 'PUBLISHED' && !c.isVip) || null
  check('找到可用章节（已发布、当前免费）', !!state.chapter,
    state.chapter ? `book#${state.book.id} chapter#${state.chapter.id} 《${state.chapter.title}》` : `chapters=${chapters.length}`)
  if (!state.chapter) throw new Error('没有可用于置 VIP 的章节')

  // 夹具：清掉 reader 对本章/本书的既有权益。上一次跑留下的权益会让付费墙直接不出现，
  // 脚本就变成了「验证已经买过的东西」——必须每次从「未解锁」状态起步。
  if (process.env.RV_RESET_SIGNIN !== '0') {
    const readerLogin = await api(null, '/api/auth/login', {
      method: 'POST', body: JSON.stringify({ username: 'reader', password: 'Reader@123' })
    })
    const readerTokenEarly = readerLogin.body?.data?.accessToken || ''
    const meResp = await api(readerTokenEarly, '/api/auth/me')
    state.readerUserId = meResp.body?.data?.id ?? null
    if (state.readerUserId) {
      const cleared = mysql(`DELETE FROM ${DB_NAME}.reader_entitlement WHERE user_id=${state.readerUserId}`
        + ` AND ((target_type='CHAPTER' AND target_id=${state.chapter.id}) OR (target_type='BOOK' AND target_id=${state.book.id}));`
        + ` SELECT ROW_COUNT();`)
      console.log(`权益夹具清理：reader#${state.readerUserId} 对 chapter#${state.chapter.id} / book#${state.book.id} 的旧权益 ${cleared || 0} 行`)
    }
  }

  await openBookChapters(state.book.title)
  const vipRow = page.locator('.el-table__row').filter({ hasText: state.chapter.title }).first()
  await vipRow.waitFor({ timeout: 10000 })
  await vipRow.getByText('编辑', { exact: true }).click()
  const dialog = page.locator('.el-dialog').filter({ hasText: '编辑章节' }).first()
  await dialog.waitFor({ timeout: 10000 })
  const vipSwitch = dialog.locator('.el-switch').first()
  // Element Plus 把 aria-checked 放在内层 input.el-switch__input 上，外层 .el-switch 只有 is-checked 类
  const vipInput = vipSwitch.locator('input.el-switch__input')
  if ((await vipInput.getAttribute('aria-checked')) !== 'true') await vipSwitch.click()
  const switchOn = await until(async () => (await vipInput.getAttribute('aria-checked')) === 'true', 5000)
  check('编辑弹窗打开 VIP 开关', switchOn)
  await dialog.getByRole('button', { name: '保存' }).click()
  await page.locator('.el-message--success').first().waitFor({ timeout: 10000 })
  await page.waitForTimeout(800)
  await shot('admin-chapter-vip')

  const vipRowAfter = page.locator('.el-table__row').filter({ hasText: state.chapter.title }).first()
  check('列表回显 VIP 标记', (await vipRowAfter.locator('.el-tag', { hasText: 'VIP' }).count()) > 0)

  const afterVip = await api(state.adminToken, `/api/admin/chapters/${state.chapter.id}`)
  check('VIP 标记已落库', afterVip.body?.data?.isVip === true && afterVip.body?.data?.status === 'PUBLISHED',
    `isVip=${afterVip.body?.data?.isVip} status=${afterVip.body?.data?.status}`)

  // ---------------- Phase 2：匿名读者撞付费墙 ----------------
  const readerUrl = `${PORTAL}/read/${state.chapter.id}?bookId=${state.book.id}`
  await page.goto(readerUrl, { waitUntil: 'domcontentloaded' })
  const paywallTitle = page.getByText('本章是付费章节')
  check('匿名读者看到付费墙', await paywallTitle.waitFor({ timeout: 15000 }).then(() => true).catch(() => false))
  check('付费墙下不渲染正文', (await page.locator('.reader-content').count()) === 0)
  check('匿名付费墙只有登录入口', await page.getByRole('button', { name: '登录后解锁' }).isVisible().catch(() => false))
  await shot('portal-paywall-anon')

  // ---------------- Phase 3：付费墙 → 登录 → 回到原章节 ----------------
  await page.getByRole('button', { name: '登录后解锁' }).click()
  await page.waitForURL('**/login**', { timeout: 10000 })
  check('登录页带上回跳地址', page.url().includes('redirect='), page.url())
  await page.getByRole('button', { name: /reader \/ Reader@123/ }).click()
  await page.getByRole('button', { name: '登录', exact: true }).click()
  const backToReader = await until(async () => page.url().includes(`/read/${state.chapter.id}`), 15000)
  check('登录后回跳到原章节', backToReader, page.url())
  await paywallTitle.waitFor({ timeout: 15000 })
  state.readerToken = await page.evaluate(() => localStorage.getItem('rv_portal_token') || '')
  check('读者登录成功并取得 token', !!state.readerToken)

  const chapterUnlockBtn = page.getByRole('button', { name: new RegExp(`解锁本章 · ${CHAPTER_GOODS_PRICE}`) })
  const bookUnlockBtn = page.getByRole('button', { name: new RegExp(`整书畅读 · ${BOOK_GOODS_PRICE}`) })
  check('登录后付费墙展示两个解锁商品', (await chapterUnlockBtn.isVisible().catch(() => false))
    && (await bookUnlockBtn.isVisible().catch(() => false)))
  // 等登录成功提示条（ElMessage，约 3s）消失再截，截图里不留 toast
  await page.waitForTimeout(3200)
  await shot('portal-paywall-logged')

  const acct0 = await api(state.readerToken, '/api/portal/points/account')
  state.balanceBefore = Number(acct0.body?.data?.balance)
  const orders0 = await api(state.readerToken, '/api/portal/points/orders?current=1&size=10')
  state.ordersBefore = Number(orders0.body?.data?.total ?? 0)
  check('读到读者初始余额与订单数', Number.isFinite(state.balanceBefore),
    `balance=${state.balanceBefore} orders=${state.ordersBefore}`)

  // ---------------- Phase 4：积分不足的负向路径（整书 100 > 当前余额） ----------------
  if (state.balanceBefore < BOOK_GOODS_PRICE) {
    await bookUnlockBtn.click()
    // 屏幕上可能还挂着进页面时 60001 的旧提示，所以收集全部错误 toast 再判定，不能只看第一个
    const errToasts = page.locator('.el-message--error')
    const gotInsufficient = await until(async () => {
      const texts = await errToasts.allInnerTexts()
      return texts.some((t) => /积分不足/.test(t))
    }, 12000)
    check('积分不足时给出明确提示', gotInsufficient,
      (await errToasts.allInnerTexts().catch(() => [])).join(' | ').replace(/\s+/g, ' '))
    const acctAfterFail = await api(state.readerToken, '/api/portal/points/account')
    check('积分不足不扣分', Number(acctAfterFail.body?.data?.balance) === state.balanceBefore,
      `balance=${acctAfterFail.body?.data?.balance}`)
    const ordersAfterFail = await api(state.readerToken, '/api/portal/points/orders?current=1&size=10')
    check('积分不足不生成订单', Number(ordersAfterFail.body?.data?.total) === state.ordersBefore,
      `orders=${ordersAfterFail.body?.data?.total}`)
    await shot('portal-insufficient-points')
  } else {
    check('积分不足负向路径（跳过：余额足够买整书）', true, `balance=${state.balanceBefore}`)
  }

  // ---------------- Phase 5：签到拿分（个人中心 UI + 月视图） ----------------
  if (process.env.RV_RESET_SIGNIN !== '0') {
    const me = await api(state.readerToken, '/api/auth/me')
    const uid = me.body?.data?.id
    const now = new Date()
    const ym = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`

    // 1) 复位当天签到：月视图读的是 reader_sign_in（签到事实表），积分流水另记一笔 SIGN_IN，
    //    两张表各自独立清理（上一轮可能只清了流水）；余额按流水真实金额回退，最后清月视图位图。
    const todayRows = mysql(`SELECT COUNT(*), COALESCE(SUM(change_amount),0) FROM ${DB_NAME}.reader_points_log WHERE user_id=${uid} AND biz_type='SIGN_IN' AND DATE(create_time)=CURDATE()`)
    const [rowCount, rowSum] = (todayRows || '0\t0').split('\t').map((v) => Number(v || 0))
    if (rowCount > 0) {
      mysql(`DELETE FROM ${DB_NAME}.reader_points_log WHERE user_id=${uid} AND biz_type='SIGN_IN' AND DATE(create_time)=CURDATE();`
        + ` UPDATE ${DB_NAME}.reader_points_account SET balance = balance - (${rowSum}), version = version + 1 WHERE user_id=${uid};`)
      console.log(`签到夹具复位：删除今日 SIGN_IN 流水 ${rowCount} 条、余额回退 ${rowSum}`)
    }
    const signFact = mysql(`SELECT COUNT(*) FROM ${DB_NAME}.reader_sign_in WHERE user_id=${uid} AND sign_date=CURDATE()`)
    if (Number(signFact || 0) > 0) {
      mysql(`DELETE FROM ${DB_NAME}.reader_sign_in WHERE user_id=${uid} AND sign_date=CURDATE()`)
      console.log(`签到夹具复位：删除今日签到事实 ${signFact} 条`)
    }
    try {
      execSync(`docker exec ${REDIS_CONTAINER} redis-cli -a ${REDIS_PASSWORD} --no-auth-warning DEL rv:signin:${uid}:${ym}`, { stdio: 'ignore' })
      console.log(`签到夹具复位：清位图 rv:signin:${uid}:${ym}`)
    } catch (e) { /* 位图不存在也无所谓 */ }

    // 2) 把余额拉回固定起点，否则每跑一次解锁 30 分会让下一次「积分不足」负向用例永远无法通过。
    //    充值必须同时写等额 TEST_SEED 流水，不然对账立刻出现差异。
    const acctNow = await api(state.readerToken, '/api/portal/points/account')
    const balNow = Number(acctNow.body?.data?.balance ?? 0)
    if (balNow < FIXTURE_BALANCE) {
      const delta = FIXTURE_BALANCE - balNow
      mysql(`INSERT INTO ${DB_NAME}.reader_points_log (user_id, change_amount, balance_after, biz_type, remark)`
        + ` VALUES (${uid}, ${delta}, ${FIXTURE_BALANCE}, 'TEST_SEED', 'e2e 夹具充值');`
        + ` UPDATE ${DB_NAME}.reader_points_account SET balance = ${FIXTURE_BALANCE}, version = version + 1 WHERE user_id=${uid};`)
      console.log(`积分夹具充值：+${delta} → ${FIXTURE_BALANCE}（同步写 TEST_SEED 流水）`)
    }

    const acctReset = await api(state.readerToken, '/api/portal/points/account')
    state.balanceBefore = Number(acctReset.body?.data?.balance)
    const drift = await api(state.adminToken, '/api/admin/points/reconcile', { method: 'POST' })
    check('夹具复位后账目自洽（余额==流水和）', Array.isArray(drift.body?.data) && drift.body.data.length === 0,
      `balance=${state.balanceBefore} drift=${JSON.stringify(drift.body?.data || [])}`)
  }

  await page.goto(`${PORTAL}/profile`, { waitUntil: 'domcontentloaded' })
  await page.locator('.points-balance').waitFor({ timeout: 10000 })
  // 余额是异步填充的：元素先以初始值 0 渲染，请求返回后才更新。
  // 只等元素出现会抢在请求之前读到 0（曾造成稳定的假失败），必须等值。
  const balanceShown = await until(
    async () => Number((await page.locator('.points-balance').innerText()).trim()) === state.balanceBefore,
    10000,
  )
  const balanceText = (await page.locator('.points-balance').innerText()).trim()
  check('个人中心显示余额与接口一致', balanceShown, `ui=${balanceText} api=${state.balanceBefore}`)

  const signBtn = page.getByRole('button', { name: /签到/ })
  const alreadySigned = /今天已签到/.test(await signBtn.innerText().catch(() => ''))
  if (!alreadySigned) {
    await signBtn.click()
    const ok = await until(async () => {
      const t = (await page.locator('.points-balance').innerText()).trim()
      return Number(t) === state.balanceBefore + SIGN_IN_REWARD
    }, 12000)
    check('签到后 UI 余额增加', ok, `expected=${state.balanceBefore + SIGN_IN_REWARD}`)
  } else {
    check('签到按钮已是「今天已签到」（本日重复运行）', true)
  }
  state.balanceAfterSignIn = Number((await page.locator('.points-balance').innerText()).trim())

  const month = await api(state.readerToken, '/api/portal/sign-in/month')
  const today = new Date().getDate()
  check('月视图 signedDays 含今天', Array.isArray(month.body?.data?.signedDays)
    && month.body.data.signedDays.includes(today), `signedDays=${JSON.stringify(month.body?.data?.signedDays)}`)
  check('月视图 signedToday 为真', month.body?.data?.signedToday === true)
  check('连续签到天数 ≥ 1', Number(month.body?.data?.continuousDays) >= 1,
    `continuousDays=${month.body?.data?.continuousDays}`)
  const signedCell = page.locator('.calendar-grid .calendar-cell.signed')
  check('UI 日历标记出已签到日', (await signedCell.count()) >= 1, `signedCells=${await signedCell.count()}`)
  await shot('portal-profile-signed')

  // ---------------- Phase 6：解锁本章 → 正文立即渲染 ----------------
  await page.goto(readerUrl, { waitUntil: 'domcontentloaded' })
  await paywallTitle.waitFor({ timeout: 15000 })
  // 同一章重复解锁必须按幂等处理：第二次不应再扣分（本章此前没有权益，这里只解一次）
  await chapterUnlockBtn.click()
  const unlocked = await page.locator('.reader-content h1').waitFor({ timeout: 20000 }).then(() => true).catch(() => false)
  check('解锁后正文立即渲染（无需刷新）', unlocked)
  if (unlocked) {
    const h1 = (await page.locator('.reader-content h1').innerText()).trim()
    check('渲染的是目标章节', h1.includes(state.chapter.title), `h1=${h1}`)
    check('正文段落非空', (await page.locator('.reader-content p').count()) > 0)
  }
  // 等「解锁成功」提示条消失再截，正文纸面上不留浮层
  await page.waitForTimeout(3200)
  await shot('portal-reader-unlocked')

  const acct1 = await api(state.readerToken, '/api/portal/points/account')
  const expectedAfterUnlock = state.balanceAfterSignIn - CHAPTER_GOODS_PRICE
  check('解锁扣分金额正确', Number(acct1.body?.data?.balance) === expectedAfterUnlock,
    `balance=${acct1.body?.data?.balance} expected=${expectedAfterUnlock}`)
  const orders1 = await api(state.readerToken, '/api/portal/points/orders?current=1&size=10')
  check('订单数 +1', Number(orders1.body?.data?.total) === state.ordersBefore + 1,
    `orders=${orders1.body?.data?.total}`)

  // ---------------- Phase 7：刷新不重复扣分 ----------------
  await page.reload({ waitUntil: 'domcontentloaded' })
  const stillReadable = await page.locator('.reader-content h1').waitFor({ timeout: 15000 }).then(() => true).catch(() => false)
  check('刷新后仍可读（权益生效）', stillReadable)
  const acct2 = await api(state.readerToken, '/api/portal/points/account')
  check('刷新不重复扣分', Number(acct2.body?.data?.balance) === expectedAfterUnlock,
    `balance=${acct2.body?.data?.balance}`)
  const orders2 = await api(state.readerToken, '/api/portal/points/orders?current=1&size=10')
  check('刷新不产生新订单', Number(orders2.body?.data?.total) === state.ordersBefore + 1)

  // ---------------- Phase 8：正文已进缓存，匿名读者仍被拦（付费墙不看缓存脸色） ----------------
  const guestContext = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale: 'zh-CN' })
  const guestPage = await guestContext.newPage()
  attachLogging(guestPage)
  await guestPage.goto(readerUrl, { waitUntil: 'domcontentloaded' })
  const guestLocked = await guestPage.getByText('本章是付费章节').waitFor({ timeout: 15000 }).then(() => true).catch(() => false)
  check('热缓存下匿名读者仍被付费墙拦住', guestLocked && (await guestPage.locator('.reader-content').count()) === 0)
  await guestPage.screenshot({ path: path.join(OUT, 'portal-paywall-anon-cached.png') })
  await guestContext.close()

  // ---------------- Phase 9：后台核对订单 + 执行对账 ----------------
  await page.goto(`${ADMIN}/points/orders`, { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(1500)
  const orderRows = await page.locator('.el-table__row').count()
  check('后台订单列表有数据', orderRows > 0, `rows=${orderRows}`)
  const costCell = page.locator('.el-table__row .amount').filter({ hasText: String(CHAPTER_GOODS_PRICE) }).first()
  check('订单列表出现本章解锁的扣分记录', await costCell.count() > 0, `rows=${orderRows}`)
  await shot('admin-points-orders')

  await page.getByRole('button', { name: '执行对账' }).click()
  const reconcileDone = await page.locator('.el-message--success').first().waitFor({ timeout: 15000 })
    .then(() => true).catch(() => false)
  const reconcileText = reconcileDone ? (await page.locator('.el-message--success').first().innerText()).replace(/\s+/g, ' ') : ''
  check('执行对账无差异', reconcileDone && /一致/.test(reconcileText), reconcileText)
  await shot('admin-points-reconcile')

  // ---------------- Phase 10：还原演示数据（VIP 关闭） ----------------
  await openBookChapters(state.book.title)
  const restoreRow = page.locator('.el-table__row').filter({ hasText: state.chapter.title }).first()
  await restoreRow.waitFor({ timeout: 10000 })
  await restoreRow.getByText('编辑', { exact: true }).click()
  const dialog2 = page.locator('.el-dialog').filter({ hasText: '编辑章节' }).first()
  await dialog2.waitFor({ timeout: 10000 })
  const vipSwitch2 = dialog2.locator('.el-switch').first()
  const vipInput2 = vipSwitch2.locator('input.el-switch__input')
  if ((await vipInput2.getAttribute('aria-checked')) !== 'false') await vipSwitch2.click()
  await until(async () => (await vipInput2.getAttribute('aria-checked')) === 'false', 5000)
  await dialog2.getByRole('button', { name: '保存' }).click()
  await page.locator('.el-message--success').first().waitFor({ timeout: 10000 })
  await page.waitForTimeout(800)
  const freeRow = page.locator('.el-table__row').filter({ hasText: state.chapter.title }).first()
  check('列表回显为免费章节', (await freeRow.locator('.el-tag', { hasText: 'VIP' }).count()) === 0)
  const restored = await api(state.adminToken, `/api/admin/chapters/${state.chapter.id}`)
  check('演示数据已还原（VIP 关闭）', restored.body?.data?.isVip === false, `isVip=${restored.body?.data?.isVip}`)
} catch (e) {
  check('流程未中断', false, e.message)
  await shot('error-state')
  console.error(e)
} finally {
  // 兜底还原：流程中途失败也不能把演示章节留在 VIP 状态
  if (state.adminToken && state.chapter) {
    try {
      const cur = await api(state.adminToken, `/api/admin/chapters/${state.chapter.id}`)
      if (cur.body?.data?.isVip) {
        const c = cur.body.data
        const res = await api(state.adminToken, `/api/admin/chapters/${c.id}`, {
          method: 'PUT',
          body: JSON.stringify({
            bookId: c.bookId, chapterNo: c.chapterNo, title: c.title, content: c.content, isVip: false
          })
        })
        console.log(`兜底还原 VIP 标记：chapter#${c.id} isVip=false（http=${res.status}）`)
      }
    } catch (e) {
      console.log('兜底还原失败，需人工确认：' + e.message)
    }
  }

  // 业务码 4xx 属预期（付费墙 60001、积分不足 60002），5xx 一律算问题
  const expected = httpLog.filter((r) => r.status === 400 && isExpectedBusinessUrl(r.url))
  const unexpected = httpLog.filter((r) => !expected.includes(r))
  check('无未预期的 HTTP 错误（4xx/5xx）', unexpected.length === 0,
    unexpected.length ? unexpected.map((r) => `${r.status} ${r.url}`).join(' | ') : 'none')
  check('无浏览器控制台错误', consoleErrors.length === 0,
    consoleErrors.length ? consoleErrors.slice(0, 5).join(' | ') : 'none')

  const passed = results.filter((r) => r.ok).length
  console.log(`\n--- E2E 汇总：${passed}/${results.length} 通过 ---`)
  for (const r of results.filter((r) => !r.ok)) console.log(`  FAIL: ${r.name} [${r.detail}]`)
  console.log(`预期内业务 4xx：${expected.length} 次`)
  console.log(`截图目录：${OUT}`)
  await browser.close()
  process.exitCode = passed === results.length ? 0 : 1
}
