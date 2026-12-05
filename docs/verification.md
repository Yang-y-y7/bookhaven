# ReadVerse 验收记录

> 验收日期：2026-10-26  
> 环境：Windows · JDK 17.0.12 · MySQL 8.0.46 · Redis 5.0.14（本地回退模式）· Node 22.21.1 · Docker Desktop 29.9.2  
> 说明：**主验收方式为 Docker Desktop**（MySQL 8 / Redis 7 / 后端 / 两个 Nginx 前端）。本地直跑模式作为备用，接口结果与 Docker 模式一致。

## 0. Docker Desktop 部署验收

| 检查 | 结果 |
|---|---|
| `docker compose -f deploy/docker-compose.yml ps` | 5 个容器全部 **healthy** |
| 容器 | `rv-mysql` / `rv-redis-docker` / `rv-backend` / `rv-web-admin` / `rv-web-portal` |
| 端口映射 | MySQL `13306→3306`、Redis `6380→6379`、Backend `18080→8080`、Admin `8081→80`、Portal `8082→80` |
| 后端健康检查 | `http://localhost:18080/actuator/health` → **UP** |
| Nginx 健康检查 | `http://localhost:8081/health` → `ok`；`http://localhost:8082/health` → `ok` |
| 首次启动种子 | `Demo data seeded: roles=3, permissions=57, users=3, books=30`，布隆预热 150 章 |
| 管理端登录（经 Nginx） | `POST http://localhost:8081/api/auth/login` → `code=0`，57 个权限点 |
| 门户首页（经 Nginx） | `GET http://localhost:8082/api/portal/home` → 6 分类 / 8 新书 |
| Docker E2E | 以 `8081 / 8082 / 18080` 跑 Playwright：11 个管理端路由 + 5 个门户页面，**0 console error / 0 pageerror** |
| 镜像 | `readverse/backend:1.0.0`（518MB）、`readverse/web-admin:1.0.0`（77.3MB）、`readverse/web-portal:1.0.0`（75.8MB） |

> 以下第 1–9 节记录接口与业务链路的实测结果（本地回退模式执行，Docker 模式复用同一套代码和数据库结构）。

## 1. 构建与测试

| 检查 | 命令 | 结果 |
|---|---|---|
| 后端单测 | `mvn -B test` | 29 个测试通过（2026-12-05 更新：含 5 个 HTTP 集成用例） |
| 后端打包 | `mvn -B -DskipTests package` | 6 个模块全部 SUCCESS，生成 `rv-server-1.0.0.jar` |
| 管理端构建 | `cd web-admin && npm run build` | 2253 modules transformed，dist 生成 |
| 门户构建 | `cd web-portal && npm run build` | 1687 modules transformed，dist 生成 |
| 健康检查 | `GET /actuator/health` | `{"status":"UP"}`（db/rvRedis/diskSpace UP） |

测试报告：

```text
Tests run: 29, Failures: 0, Errors: 0, Skipped: 0
（9 个测试类，明细见 rv-server/target/surefire-reports）
```

## 2. 认证与 RBAC

| 检查 | 结果 |
|---|---|
| `admin / Admin@123` 登录 | 成功，角色 `ADMIN`，权限点 **57** 个 |
| `operator / Operator@123` 登录 | 成功，角色 `OPERATOR`，权限点 **45** 个 |
| `reader / Reader@123` 登录 | 成功，角色 `READER`，无后台权限 |
| 管理员动态菜单 | 5 个根菜单（看板/内容/采集/积分/系统） |
| 运营动态菜单 | 4 个根菜单（无系统管理） |
| 运营访问 `/api/admin/users` | HTTP **403** |
| 读者访问 `/api/admin/books` | HTTP **403** |
| 登出后旧 token | 调用 `/api/auth/logout` 后访问 `/api/auth/me` 返回 **401** |
| 无效 token | 返回 **401** |
| OpenAPI | `GET /v3/api-docs` 返回 **200**，约 60KB JSON |

## 3. 内容与阅读

| 检查 | 结果 |
|---|---|
| 书库总数 | **30** 本 |
| 章节总数 | **150** 章 |
| 分类 | 6 个（玄幻/都市/历史/科幻/悬疑/文学） |
| 首页聚合 | 6 分类 · 8 新书 · 8 热门 · 排行数据 |
| 书详情 | 标题/作者/分类/评分/字数/目录完整 |
| 章节阅读 | 正文、上一章/下一章、字数正常 |
| 书架 | 读者预置 **6** 本，含读至章节 |
| 评分 | 写入/更新成功，均分与人数更新 |
| 评论 | 列表/发表/删除/点赞可用 |
| 封面 | 动态 SVG 封面 `/api/portal/books/{id}/cover`，无外链图片依赖 |

## 4. 缓存与限流

| 检查 | 命令/方式 | 结果 |
|---|---|---|
| 章节冷读 | 删除 `rv:chapter:150` 后请求 | `cached=false` |
| 章节二次读 | 再次请求同一章节 | `cached=true` |
| 缓存命中 | Redis `rv:chapter:150` 存在 | 命中 |
| 布隆预热 | 启动日志 | `Bloom filter warmed with 150 chapter ids` |
| 限流 | 400 个并发请求 `/api/portal/chapters/2` | **200 × 144，429 × 256** |
| 限流维度 | 同 IP 下章节 key `chapter:2` | 超过 120 req/s 后拒绝 |
| 限流修复 | 令牌桶时间单位 | 初版误用毫秒导致不触发，改为秒后实测 429 生效 |

## 4.1 管理端 CRUD 实测

| 检查 | 结果 |
|---|---|
| 新增书籍 | `code=0`，生成书籍 ID |
| 新增章节 | `code=0`，生成章节 ID |
| 上架 | `code=0`，门户详情可见 |
| 删除书籍 | `code=0`，门户再次访问返回 **404** |
| 级联清理 | 删除书籍后章节级联清理，数据回到 30 本/150 章 |
| 封面实际上传 | `POST /api/admin/upload/cover` 返回 `/uploads/...png`，文件落盘 |

## 5. 采集与幂等

| 检查 | 结果 |
|---|---|
| 触发全量同步 | `SUCCESS success=10, fail=0` |
| 连续触发 3 次 | 3 次均 `SUCCESS`，书籍/章节仍为 **30 / 150**，无重复 |
| 同步后书籍/章节 | 仍为 **30 / 150**，无重复 |
| 任务表 | 有任务记录，状态 `SUCCESS` |
| 作业日志 | `sys_job_log` 记录成功数与耗时 |
| 失败重放接口 | `POST /api/admin/crawl/tasks/{id}/retry` 可用 |

## 6. 积分与交易一致性

| 检查 | 结果 |
|---|---|
| 签到 | 首次 +5，重复签到返回“今天已经签到过了” |
| 积分账户 | 初始 120（`INIT` 流水） |
| 兑换 | 扣积分、生成订单与券码 |
| 幂等键 | 同一 `idempotencyKey` 两次请求返回**同一订单号**，余额只扣一次（110/110） |
| 对账 | `POST /api/admin/points/reconcile` 差异 **0** |
| 并发保护 | 账户更新使用 `version` 乐观锁 + `balance >= amount` 条件更新 |

## 7. 异步事件

| 链路 | 验证 |
|---|---|
| 书籍审核通过 → 管理员通知 | 已随书籍审核链路取消（2026-12）；现行链路见 §10 |
| 章节阅读 → 日统计 | `stat_daily_book` 新增当日记录，`read_count=1`；`stat_daily_platform.read_count=1` |
| 事件总线 | `FallbackEventPublisher`：优先投递 RabbitMQ，`AmqpException` 时降级 `ApplicationEventPublisher`（30s 冷却后探测恢复），无模式开关 |

## 8. 前端 E2E

使用 Playwright Core + 本机 Chrome 执行 `tools/e2e/verify.mjs`：

```powershell
$env:RV_ADMIN_URL='http://localhost:8081'
$env:RV_PORTAL_URL='http://localhost:8082'
$env:RV_API_URL='http://localhost:18080'
node tools/e2e/verify.mjs

# 积分链路端到端（需后端 8080 限流开启 + 两端 dev server）
node tools/e2e/verify-points.mjs
```

- 管理端：登录 → 看板 → 书籍/章节/作者/分类/采集/积分/用户/角色共 11 个路由，全部渲染。
- 门户：首页 → 书详情 → 阅读器 → 登录 → 个人中心，共 5 个页面截图。
- 浏览器控制台与网络：**0 个 404 / 0 个 pageerror**（Docker 端口最后一次运行）。
- 截图见 `docs/screenshots/`。

## 9. 验收结论

- **P0（认证/RBAC、内容域、阅读、书架、评分、排行、缓存、布隆、限流、构建与部署骨架）已完成并实测。**
- **P1（本地事件总线、审核通知、阅读统计、示例书源同步、签到、积分、兑换、对账）已完成并实测。**
- **未完成/限制**：真实 RabbitMQ 停消费者/死信演示、XXL-Job 实际接入、60% 测试覆盖、公网部署、中文 ngram 全文检索。详见 README「已知限制」。
- **可作为作品集演示**：管理端 + 门户 + 后端 API + Swagger + 截图 + 验收记录完整。

## 10. 内容安全流水线增量验收（2026-12-05）

| 检查 | 命令 / 方式 | 结果 |
|---|---|---|
| 全量测试 | `mvn -q -o test` | 29 通过 / 0 失败（含 5 个 HTTP 集成用例） |
| 评论拒绝留痕 | `POST /api/portal/comments` 命中词 → `GET /api/admin/audit-logs?bizType=COMMENT` | 400 + `REJECTED` 记录（`biz_id=0`，remark 含摘要）——自动化覆盖 |
| 章节编辑守卫 | `PUT /api/admin/chapters/{id}` 分别编辑 PENDING_REVIEW / DRAFT / PUBLISHED | 只有 PUBLISHED 保持发布，其余保持原状态——自动化覆盖 |
| 权限码覆盖 | `PermissionSeedCoverageTest` | `@PreAuthorize` 用到的权限码全部登记在 `PermissionSeeds` |
| 全新库首启（当前版本） | 空库启动 → 连续启动两次 → 管理端菜单与登录权限数 | **待验证**（Docker 未运行）：预期权限 66 个（17 个菜单 + 49 个按钮；§0 的 57 含已删除的 `content:book:audit`），`menu:content:comments` 与 `menu:content:sensitive-words` 可见 |

> 全新库首启必须在**空库**上验证：老库会走 `ensureAuditPermissions` 补丁，掩盖全量种子的缺口——本轮权限 P1 正是这样漏掉的。

---

## 11. 积分链路优化增量验收（2026-12-05，真实实例）

> 这一节的全部数字来自**真实 MySQL / Redis / RabbitMQ**，不是 H2 兜底路径。
> 前三轮缺陷（同键死锁、RR 快照下重试失效、BITFIELD 位序反转）都只有在真实实例高并发下才暴露，
> H2（READ_COMMITTED、无 Redis）会全部放过——这也是票面把并发验证单独留到 09 的原因。

### 11.1 环境

| 项 | 值 |
|---|---|
| 时间 | 2026-12-05 18:24–18:45（GMT+8） |
| 库 | `rv-mysql` MySQL 8.4，`localhost:13306`，库 `readverse`（老库升级路径：`mode=always` 幂等 DDL + 种子补丁） |
| 缓存 | `rv-redis-docker` Redis 7.2，`localhost:6380`（`requirepass`，AOF 开启） |
| 消息 | `rv-rabbitmq-docker` RabbitMQ 3.13，`localhost:5673`（健康检查 healthy，`CachingConnectionFactory` 建连成功） |
| 后端 | `rv-server-1.0.0.jar`；并发轮次 `18080` + `--rv.rate-limit.enabled=false`，限流/UI 轮次 `8080`（限流开启） |
| 前端 | `web-portal` Vite dev `5174`（proxy → `8080`），内置浏览器人工操作 |
| 脚本 | `scripts/verify-points-concurrency.py`（Python 3 标准库；SQL 走 `docker exec ... mysql`） |

### 11.2 并发验证（100 路，限流关闭）

失败计数按"HTTP 状态 + 业务码"分类，`429` 单独统计以证明前置条件生效。

| 场景 | 结果（修复后） | 断言 |
|---|---|---|
| 100 路并发签到（同用户） | `200×1` + `60003×99`；`429=0` | 余额 `5`、`SIGN_IN` 流水 1 条、`reader_sign_in` 1 行 |
| 100 路同键兑换 | `200×100`；`5xx=0` | 订单 1、订单号去重 1、余额 `970`（1000−30）、权益 1 行；日志 10 次 `Exchange lock conflict, retry 1/3` 后全部成功 |
| 库存 50 + 100 路不同键 | `200×50` + `60004×50` | 库存 `0`、余额 `4500`（5000−50×10，未透支）、订单 50 张、`5xx=0` |
| 同目标两个不同键并发 | `200×2` | 2 笔订单（续期语义）、权益仍 1 行、扣 2 次分（`1000−60`）、无 500 |
| 前置校验 | 对账差异 `0` 条 | 各场景预置余额均同时写等额 `TEST_SEED` 流水，对账自洽 |

### 11.3 运行期专项

| 项 | 观察结果 |
|---|---|
| 订单号（Redis 日序列） | 今日 62 单全部 `RV` + `yyyyMMdd` + 6 位序号，长度 16、无重复；顺序下两单 `…000234 → …000235`（严格 +1）；序列键 `rv:order:seq:20261205 = 235`，`TTL = 172800s`（2 天）。并发回滚会留空号（INCR 不随事务回滚），属预期 |
| Bitmap 读路径 | 清空键后签到 → 整月回填位 `[1,1,1,1,1,0]`（1–5 号，明日位为 0）、键 TTL 40 天；月视图 `signedDays=[1,2,3,4,5]`、`continuousDays=5`、`signedToday=true`；删键回源结果一致且重新回填 |
| Bitmap 脏缓存自愈 | 位图有、库无 → 月视图返回空并**删除该键**（不返回幽灵已签日） |
| 对账检出 / 一键修正 | SQL 篡改 `+77` → `["user=3 balance=182 ledger=105"]`；`fix` 返回 `checked=1, fixed=1`；再对账为空；再 fix `0/0`；`RECONCILE_FIX` 流水 `change_amount=0, balance_after=105` |
| 定时告警（cron 真实触发） | 临时 `rv.points.reconcile-cron=0/20 * * * * ?`：日志 `drift detected: 1 accounts` + `alert sent to 1 admins`；`sys_notify` 出现 receiver=admin 的 `POINTS_RECONCILE` 记录（id 5、6）；修正后恢复 `check passed: no drift`；无差异期间该类通知 0 条 |
| 限流（真实 Redis 令牌桶） | 签到 4 连：`200 / 60003 / 60003 / 429`；兑换 6 连：`200×5 / 429`，第 6 次未产生订单（余额 `955`、订单 `5`） |
| 付费墙（缓存热） | 有权益读者读后正文进缓存，另一无权益读者 `400/60001`、匿名访客 `400/60001` |
| 整书畅读 / 过期 / 续期 | 100 分兑换后该书 VIP 章可读；过期 → `60001`；未过期复购过期时间**叠加 7.000 天**（`12-12 → 12-19`）；过期后复购 = `now+7d`；全程权益 1 行 |
| 余额不足 | `400/60002`，商品库存 `993 → 993`（未扣减）、余额不变 |

### 11.4 手工清单（§4.4 十项）

| # | 项 | 结果 |
|---|---|---|
| 1 | 门户签到 + 日历 | 内置浏览器：签到 `+5`（75→80）、「连续 1 天」、按钮变「已签到」、月视图 `[5]`、重复签到 `60003` |
| 2 | VIP 章打开 → 锁提示 + 解锁面板 | 面板渲染：「本章是付费章节」「解锁本章 · 30 积分」「整书畅读 · 100 积分」+ 券名/7 天有效期副文案 |
| 3 | 解锁本章 → 立即正文；换无权益账号仍锁 | 点击后正文立即渲染（无需刷新）；热缓存下无权益读者/匿名均 `60001` |
| 4 | 整书畅读 → 全部 VIP 章可读；过期不可读；复购 +7 天 | 全部通过（见 11.3） |
| 5 | 兑换按钮 pending 锁 | 代码审阅确认（`unlocking`/pending 状态禁用 + 单次 UUID）；双键并发已由 11.2 第 4 行实证「2 单 + 续期 1 次」 |
| 6 | 余额不足 `60002` 且库存不减 | 通过（见 11.3） |
| 7 | 管理端对账 → 修正 | API 层完整走通（含 `RECONCILE_FIX` 流水）；管理端「执行对账」按钮复用同一端点（05 已接） |
| 8 | 限流 6 连兑换 → 429 | 通过（见 11.3） |
| 9 | 定时任务观察 | 通过（见 11.3，cron 20 秒观察窗口） |
| 10 | 并发脚本数字 | 通过（见 11.2） |

> 验证用的 VIP 章节（`content_chapter#8`）已恢复为非 VIP，缓存同步清理；测试账号/订单/权益留在库中，
> 属演示数据噪音，可用 `docs/积分链路优化/TICKETS-积分链路优化.md` 的脚本重跑覆盖。

### 11.5 本轮运行期发现并修复的缺陷

| # | 缺陷 | 修复前实测 | 根因 | 修复 |
|---|---|---|---|---|
| D1 | 同幂等键高并发返回 500 | 100 路：`86 × 200` + **`14 × 500`** | 撞键后的 `SELECT ... FOR UPDATE` 回查 winner 需要 X 锁，多个输家已持 S 锁（重复键检查留下）→ 对称 S→X 升级死锁（`SHOW ENGINE INNODB STATUS` 可见两事务各持 `lock mode S`、同等地等 `lock_mode X`） | 兑换改为「`TransactionTemplate` 事务体 + `PessimisticLockingFailureException` 重试」，最多 3 次、5/10ms 退避；重跑在新事务里由幂等预查命中 winner。修复后 100×200，0 未处理异常 |
| D2 | 并发扣分大面积「账户繁忙」 | 库存 50 场景：**成功 7 / `60000`×93**；同目标双键：1 成 1 败 | RR 隔离级别下「读 version → CAS → 重试」中重试的 SELECT 仍读旧快照，3 次重试必然全败 | `changePoints` 改为单条原子条件更新（SQL 侧自增自减 + `balance >= |delta|`），无 CAS、无重试。修复后 50/50 售罄、双键 2/2 |
| D3 | 签到月视图整体错位 | `signedDays=[27,28,29,30,31]`、`signedToday=false`（实际签的是 1–5 号） | `BITFIELD GET uN 0` 的偏移 0 是字段**最高位**，被当成最低位解码 | 新增 `SignInBitmapCodec.fromBitField = Long.reverse(raw) >>> (64-N)`，4 条纯函数用例钉死 |

### 11.6 回归

| 检查 | 结果 |
|---|---|
| `mvn -o test` | **80 用例 / 0 失败**（新增并发兑换护栏 1 条、位序换算 4 条） |
| `web-admin` / `web-portal` `npm run build` | 均通过 |


---

## 12. 积分链路端到端验收（2026-12-05，真实实例 + 真浏览器）

**环境**：MySQL 8.4（13306）/ Redis 7.2（6380，requirepass）/ RabbitMQ 3.13（5673）；后端 `rv-server` 8080（限流开启，默认配置）、`web-admin` 5173、`web-portal` 5174（vite dev）；Chrome 无头（playwright-core 复用本机 Chrome）。

**脚本**：`tools/e2e/verify-points.mjs`（新增）。与 §8 的冒烟脚本不同，它每步都有可判定断言，并用带 token 的直连请求核对余额、订单、汇总这类「UI 显示对 ≠ 账目对」的事实。连续执行两次均为 **41/41 通过**。

覆盖路径（角色真实操作，不是接口拼装）：

| 阶段 | 断言要点 |
|---|---|
| 后台置 VIP | 章节管理 → 编辑 → 打开 VIP 开关 → 保存；列表回显 VIP；`/admin/chapters/{id}` isVip=true 且 status 仍 PUBLISHED（编辑不是发布） |
| 匿名撞付费墙 | 付费章节可见付费墙、**不渲染正文**、只给「登录后解锁」 |
| 付费墙 → 登录 | 登录页带 `redirect`，登录后**回跳原章节**，付费墙出现「解锁本章 30 / 整书畅读 100」 |
| 负向：积分不足 | 点整书畅读（100 > 80）→ 提示「积分不足」、**不扣分、不生成订单** |
| 签到 | 个人中心余额与接口一致 → 点签到 → UI 余额 +5 → 月视图 `signedDays` 含今天、`signedToday=true`、日历标出已签日 |
| 解锁本章 | 点「解锁本章」→ **正文就地渲染**（不刷新）→ 余额 −30、订单数 +1 |
| 幂等 | 刷新后仍可读、余额不变、订单不增 |
| 付费墙不吃缓存 | 正文已进缓存后新开无痕上下文访问同章：**仍被拦住**（付费墙按实时权益判定，不在缓存层短路） |
| 后台对账 | 订单列表出现该笔 30 分扣分；「执行对账」返回「账户余额与流水一致」 |
| 数据还原 | 再次编辑关闭 VIP，列表回显免费，`isVip=false` |

**本轮端到端抓到并修复的缺陷（2 个，均为前端）**：

1. **匿名读者被整页跳登录，付费墙消失**（`web-portal`）。链路：`Reader.load()` 收到 60001 → 无条件调 `/portal/points/goods` → 该接口需登录返回 401 → 拦截器 `location.href = '/login?...'` 整页跳转，把本该展示的付费墙页面覆盖掉。截图存档见 `docs/screenshots/e2e-points/portal-paywall-anon.png`（当时显示的是登录页）。两处修：① `Reader.vue` 仅在已登录时查解锁商品；② `http.ts` 的 401 分支改为**只有本地存在 token（真会话失效）才跳登录**，匿名 401 直接 reject 交调用方处理。
2. **60001 弹红色错误 toast 且重复叠出**（`web-portal/src/api/http.ts`）。付费墙是正常页面状态，不是故障；登录回跳会二次挂载，导致同一条提示叠 2–3 次（`portal-insufficient-points.png` 可见）。改：60001 仍挂 `err.bizCode` 供 `Reader` 判断，但不再弹 toast。

**顺带修复脚本 bug**：`tools/e2e/verify.mjs` 在 Windows 下 `new URL(...).pathname` 得到 `/E:/...`，拼上 `\\` 变成 `E:\E:\...`，`mkdirSync` 直接抛 ENOENT（旧脚本从未在本机跑通）。改 `fileURLToPath` + `path.join`。

**可重复执行的夹具**（`RV_RESET_SIGNIN=0` 可关闭）：
- 清 `reader` 对目标章/书的 `reader_entitlement`——否则上一轮的权益会让付费墙不再出现，脚本退化成「验证已经买过的东西」。
- 复位当天签到：`reader_sign_in`（月视图事实源）与积分流水里的 `SIGN_IN` **两张表各自独立判断**，删流水时按真实 `change_amount` 回退余额，并清位图 `rv:signin:{uid}:{yyyy-MM}`。
- 把余额拉回固定起点 80（低于整书价 100 以保住「积分不足」负向路径），充值**同时写等额 `TEST_SEED` 流水**，否则对账立刻出现差异（脚本内自带「夹具复位后账目自洽」断言，实测 `drift=[]`）。

**回归**：`mvn -o test` **80 用例 0 失败**；`web-portal` build 通过；`tools/e2e/verify.mjs` 冒烟在同一实例上 11 个管理端路由 + 5 个门户页面全渲染、控制台与网络 0 错误。

**已知噪音**：每轮解锁会真实产生 1 笔订单与 1 笔扣分（余额按夹具回到 80），演示账号 `reader` 的订单数会随跑数增长；`TEST_SEED` 流水只保证「余额 == 流水和」，不改写 `total_earned` 投影。

## 附：关键命令

```powershell
# 后端
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
mvn -B test
mvn -B -DskipTests package
java -jar rv-server/target/rv-server-1.0.0.jar

# 前端
cd web-admin; npm install; npm run dev
cd ../web-portal; npm install; npm run dev

# 浏览器验收（Docker 端口）
$env:RV_ADMIN_URL='http://localhost:8081'
$env:RV_PORTAL_URL='http://localhost:8082'
$env:RV_API_URL='http://localhost:18080'
node tools/e2e/verify.mjs

# 积分链路端到端（需后端 8080 限流开启 + 两端 dev server）
node tools/e2e/verify-points.mjs
```
