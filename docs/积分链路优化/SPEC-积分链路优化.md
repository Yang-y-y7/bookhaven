# Spec: 积分链路优化（兑换幂等 + 权益闭环 + 对账/限流/验证）

> 来源：`docs/积分链路优化/积分链路优化设计.md`（v2.3，grilling 访谈 + 两轮审查 + TICKETS 评审吸收）综合而成 ｜
> 审查与回应：`docs/积分链路优化/积分链路优化设计-审查意见.md`、`docs/积分链路优化/积分链路优化设计-审查回应.md` ｜
> SPEC 评审：`docs/积分链路优化/SPEC-积分链路优化-评审结果.md` 1 轮，2 条 P2 已吸收（Out of Scope 幂等键必填例外、用例 9 拆 9a/9b 精确断言）｜
> TICKETS 评审：`TICKETS-积分链路优化-审查意见.md` 6 条验收可达性问题已吸收（通知补 H2 三表、序列/位图/cron 归运行期、09 补手工清单与 TEST_SEED 前置）；测试基座与对账告警用例已同步｜
> Triage label：`ready-for-agent`（按用户要求，本 spec **不发布到 issue tracker**）

## Problem Statement

积分是 BookHaven 的虚拟资产，也是简历叙事里的核心一致性案例；但当前链路存在用户能真实感知的问题：

1. **兑换会重复扣分**：门户兑换请求从不携带幂等键（服务端也未强制），双击或网络重试会产生多笔订单、多次扣分；并发同键请求还会在唯一键冲突时直接 500，而不是幂等返回首次结果
2. **花了积分买不到东西**：门户兑换从不传 `targetId`，章节解锁券/整书畅读券（种子商品 3 个中的 2 个）兑换后根本不发权益；重复购买已持有的权益时，积分和库存照扣、权益静默丢弃；且 VIP 章节的付费墙可被全局缓存绕过——任一有权益用户读过一次，其他用户就能白读
3. **积分只能在个人中心"看"，不能在阅读中"花"**：VIP 章节只有锁图标，没有解锁入口，积分消费闭环在真实阅读路径上不存在
4. **对账不可运维**：手动触发、逐用户全表扫描（O(N×M)）、只检测不修正、没有定时任务与差异告警；"流水即事实、差异为 0"目前只是注释里的宣称
5. **产出入口无防护、无验证**：签到/兑换无用户维度限流；积分域在仓库中 **0 测试**，"100 并发不重复发放、不出现负余额"没有可重复执行的证据；签到 Bitmap 只写不读，月视图仍走 DB

## Solution

保留已验证正确的一致性骨架（签到三层防重、`changePoints` 乐观锁条件更新、同事务流水、兑换四步同事务、`uk_points_biz`），在其上做**缺陷修复 + 消费侧闭环 + 运维强化 + 验证补齐**：

- **兑换幂等闭环**：幂等键成为必填契约（前端生成 UUID、后端校验）；订单插入作为并发 claim 先行于库存扣减，撞键后用当前读回查并返回首次订单，回查不到才原样抛出
- **权益语义修正**：权益发放改为 claim 先行（insert → 撞键 → 当前读回查 → 续期叠加），重复购买变为"在原过期时间上叠加 N 天"，不再出现扣分不到账
- **付费墙修复 + 解锁入口**：缓存命中的 VIP 章节同样校验权益；门户阅读页在锁定态展示「解锁本章 / 整书畅读」，用积分即时解锁并重载正文
- **对账强化**：单条 SQL 聚合检测 + 每日定时 + 管理员告警 + 管理端一键修正（修正写入 `RECONCILE_FIX` 流水，保持 `sum(log)==balance` 不变式）
- **防护与验证**：签到/兑换接 USER 维度限流；签到月视图改读 Bitmap（miss 回源并回填）；订单号改 Redis 每日序列；补齐 H2 测试基座与积分域 HTTP 回归测试，并提供真实实例并发验证脚本

全部决策经 grilling 访谈逐项敲定，并经两轮逐条代码核实审查（3 个 P0、2 个 P1、5 个 P2；审查方撤回 1 条、接受 1 条反驳）。

## User Stories

**兑换与幂等**

1. As a reader, I want my exchange request to carry a stable idempotency key, so that retries and double-clicks never charge me twice
2. As a reader, I want a repeated submission with the same key to return the original order instead of an error, so that the result is consistent no matter how many times I submit
3. As a reader, I want concurrent duplicate submissions to resolve to exactly one order, so that my points and the stock are charged once
4. As a reader, I want the order claim to happen before stock deduction, so that a rejected duplicate never leaks stock
5. As a reader, I want insufficient points to fail without any irreversible side effect, so that nothing is deducted
6. As a reader, I want out-of-stock to fail cleanly without leaving a phantom order, so that I can retry later
7. As a reader, I want my balance and order count to stay consistent after any failure, so that I can trust the ledger
8. As a developer, I want a missing or oversized idempotency key rejected as a bad request, so that client bugs surface as 400 instead of silent double charging
9. As a reader, I want the exchange button to stay disabled while a request is in flight, so that I cannot create two orders by double-clicking

**权益发放与续期**

10. As a reader, I want buying a chapter unlock to actually grant the entitlement, so that spending points unlocks the chapter
11. As a reader, I want buying a whole-book pass to unlock every VIP chapter of that book, so that the purchase matches its description
12. As a reader, I want re-buying an entitlement I already own to extend it, so that my points are never wasted
13. As a reader, I want the extension to add days from the later of now and my current expiry, so that buying early never shortens my access
14. As a reader, I want a previously disabled entitlement to be restored when I buy it again, so that paying always works
15. As a reader, I want expired entitlements to lock content again, so that access follows the purchased period
16. As a reader, I want concurrent purchases of the same target to end with exactly one entitlement row, so that I never see duplicates
17. As an operator, I want the entitlement validity period configurable, so that I can adjust it without a code change

**章节解锁与付费墙**

18. As a reader, when I open a VIP chapter without entitlement, I want a clear unlock panel with price, so that I know how to continue reading
19. As a reader, I want to unlock the current chapter with points in one click, so that reading is interrupted as little as possible
20. As a reader, I want to unlock the whole book when the book context is known, so that I can read all VIP chapters
21. As a guest, I want to be prompted to log in before unlocking, so that I understand why I cannot buy
22. As a reader, I want the chapter to load immediately after unlocking, so that I don't have to navigate again
23. As a reader, I want cached VIP content to still require entitlement, so that my paid content is never leaked to others
24. As a reader, I want the catalog and book detail to keep showing lock markers, so that I can tell VIP chapters apart
25. As an operator, I want the unlock offer to be deterministic when several goods of the same type exist, so that pricing never changes unpredictably
26. As a reader, I want insufficient points at unlock time to show a clear message and charge nothing, so that I can top up and retry

**对账**

27. As an admin, I want reconciliation to complete in one aggregate query, so that it scales beyond a toy dataset
28. As an admin, I want a daily scheduled reconciliation, so that drift is detected without me remembering to click
29. As an admin, I want an alert notification when drift is found, so that I can act quickly
30. As an admin, I want the drift list to show user, balance and ledger sum, so that I can judge the gap
31. As an admin, I want a one-click fix that restores the balance to the ledger sum and records an adjustment entry, so that the invariant holds afterwards
32. As an admin, I want a second fix to be a no-op, so that repeated clicks are safe
33. As an admin, I want the existing reconcile endpoint's response unchanged, so that the current admin page keeps working
34. As an admin, I want the fix action protected by the existing order permission, so that no new permission seed/migration is needed
35. As an admin, I want a scheduled reconciliation failure to be logged without breaking the job, so that the next run still happens

**限流**

36. As a platform operator, I want sign-in limited per user, so that scripts cannot farm points
37. As a platform operator, I want exchange limited per user, so that retry storms cannot hammer inventory
38. As a reader, I want a clear "too frequent" message when limited, so that I know to wait
39. As a platform operator, I want rate limiting to keep working locally when Redis is unavailable, so that protection does not vanish with the cache

**签到与月视图**

40. As a reader, I want my month calendar served from the sign-in bitmap when available, so that the page stays fast
41. As a reader, I want the calendar to fall back to the database and refill the bitmap if Redis lost data, so that my history is never wrong
42. As a reader, I want continuous days and today's status to stay correct, so that bonuses are computed on facts
43. As a developer, I want the controller comment to describe the real Bitmap behavior, so that docs do not lie

**订单号与流水约定**

44. As a platform operator, I want order numbers generated from a per-day sequence, so that collisions no longer cause 500s
45. As a platform operator, I want the sequence key to expire, so that Redis does not accumulate stale keys
46. As a developer, I want the ledger's unique key documented as a fail-fast guard rather than an idempotency entry, so that future business types don't swallow real errors
47. ~~As a developer, I want "account busy" to be a typed error code, so that clients and logs can distinguish it~~ → **已废止（2026-12-05）**：原子条件更新后不存在"账户繁忙"这一状态，该 story 随方案失效；余额不足仍是可区分的 `60002`。

**前端错误与配置**

48. As a reader, I want locked / insufficient / duplicate sign-in / out-of-stock / rate-limited errors distinguishable by code, so that the UI reacts appropriately instead of matching message text
49. As an operator, I want entitlement days and the reconcile schedule configurable, so that tuning does not require a rebuild

**测试与验证**

50. As a developer, I want the points tables present in the H2 test schema, so that regression tests can run offline
51. As a developer, I want HTTP-level tests for idempotency, insufficient points, out-of-stock, entitlement renewal and reconcile fix, so that P0 fixes never regress
52. As a developer, I want a regression test proving cached VIP content still requires entitlement, so that the paywall cannot silently reopen
53. As a developer, I want rate-limit tests isolated per user, so that test windows do not contaminate each other
54. As a developer, I want a reproducible concurrency script for sign-in and exchange, so that "no double grant, no oversell, no negative balance" is evidenced with numbers
55. As a developer, I want the concurrency run executed with rate limiting disabled, so that the limiter does not mask the results

## Implementation Decisions

**范围裁决**

- 一致性骨架不动：签到三层防重、`changePoints` 的 version 乐观锁 + `balance >= |delta|` 条件更新 + 同事务流水、兑换"任一失败整体回滚"、`uk_points_biz` 唯一键
- 所有新增赚分/扣分入口收敛到 `changePoints` 单一入口；本轮**不新增赚分场景**（阅读/评论给分仅作为演进取向记录，不进代码）
- 表结构零变更、无新第三方依赖、无权限种子变更

**兑换（订单 claim）**

- 新执行顺序：幂等预查 → 商品校验 → **订单 claim 插入** → 条件扣库存 → 扣积分 → 权益发放 → 返回。订单插入必须先于一切副作用，否则撞键路径会泄漏 `stock-1`
- 撞键处理：捕获重复键后用**当前读**（`FOR UPDATE`）按（用户，幂等键）回查并发 winner 的订单并返回其订单号/券码/成本/当前余额/状态；回查不到则原样抛出（用于区分订单号撞键）
- 为什么需要当前读：MySQL 默认 REPEATABLE READ，事务首读（幂等预查）已建立快照，普通 SELECT 看不到并发刚提交的订单；H2 默认 READ_COMMITTED，行为一致
- catch 重复键后继续事务是安全的：重复键是语句级回滚，不污染连接、不标记外层事务 rollback-only（异常未穿过 Spring 代理边界）
- 幂等键契约：服务端 `@NotBlank` + 长度上限 64（对齐 `uk_order_idem` 列宽）；前端每次确认兑换生成一个 UUID，按钮 pending 期间禁用
- 已知业务语义：绕过前端连发两个不同 key 会各自成功 → 扣两次分、权益只续期一次；符合"重复购买=续期"的定价语义，前端 pending 锁 + 限流兜底，不作为正确性依赖

**权益发放与续期**

- claim 先行：直接 insert → 撞键 → 当前读回查 → `renew`；不采用"先 `SELECT ... FOR UPDATE` 再 insert"——两个事务对不存在的行各拿间隙锁（互相兼容），随后 INSERT 互等形成死锁（1213），Spring 翻译为 `DeadlockLoserDataAccessException`（经 `PessimisticLockingFailureException` → `ConcurrencyFailureException` → `TransientDataAccessException`），与 `DataIntegrityViolationException` 的 NonTransient 分支互斥，catch 接不住
- 续期基准：`max(now, 现有过期时间) + N 天`，同时 `status=1`（付费优先于治理停用状态）；日期在 Java 侧计算，跨 MySQL/H2 一致
- 有效期 N 取配置 `rv.points.entitlement-days`（默认 7），替换硬编码
- 回查不到权益行时防御性重抛（撞键必有行，理论不可达）

**付费墙（缓存后置鉴权）**

- 章节详情缓存命中路径补 VIP 校验：缓存 VO 的 `isVip=true` 时先校验（单章权益或整书权益、未过期、status=1），不通过抛 `CHAPTER_LOCKED`；普通章节零额外查询
- `canReadVip` 由接收实体改为接收（bookId, chapterId）——缓存路径只有 VO，没有实体
- DB 回源路径的校验保留，两条路径共用同一谓词；缓存 key 不含用户维度，鉴权必须发生在缓存命中之后

**章节解锁入口**

- 阅读页锁定态展示解锁面板：按商品类型筛选已上架商品，「解锁本章」对应 CHAPTER 类、「整书畅读」对应 BOOK 类
- 同类多商品选择规则：取 `pointsPrice` 最低、同价取 id 最小；前端显式二次排序保证确定性（后端仅按价格升序，同价顺序不稳定）；多档商品选择 UI 留作演进
- 「整书畅读」依赖书 id：书详情三处跳转携带 `?bookId=` 查询参数；直接访问章节 URL 无 bookId 时只展示单章解锁
- 未登录展示「登录后解锁」并跳转登录带回跳；兑换成功关闭面板并重新加载章节
- 门户 HTTP 拦截器：6xxxx 业务码经全局异常处理器映射为 HTTP 400，走 **error 拦截器**而非业务成功分支；在 error 分支挂 `err.bizCode`（不覆盖 AxiosError 自带的字符串 `code`），阅读页按 `bizCode === 60001` 判定锁定态

**对账与修正**

- 检测 SQL：账户 LEFT JOIN 流水，按用户聚合求和，`HAVING balance <> SUM(change_amount)`；现有 `idx_points_user_time` 支撑
- 既有 `POST /api/admin/points/reconcile` **响应结构不变**（仍为字符串列表），管理端页面展示逻辑不动
- 新增 `POST /api/admin/points/reconcile/fix`（权限复用 `points:order:list`，不新增权限点）：返回 `checked / fixed / details`
- 修正算法（整体一个事务）：账目行 `FOR UPDATE` → `delta = SUM(log) - balance` → 余额置为流水和、累计获得/消费按 delta 符号调整、version+1 → 写一条 `RECONCILE_FIX` 流水（`biz_id=NULL` 是**故意豁免**唯一键去重，允许多次修正；remark 记录修正前后值）
- 不变式：修正后 `sum(log) == balance` 恒成立（新流水 delta + 原流水和 = 新余额）
- 定时任务放 rv-content（积分域内聚），受 `rv.scheduler.enabled` 与 cron 配置控制，每日 3:10（错开采集 3:30）；只检测不修正；差异非空时按 ADMIN 角色查收件人发 `POINTS_RECONCILE` 通知，通知失败只记日志不影响任务
- 门户通知铃铛不渲染通知 type（只渲染标题/内容/时间/已读），新 type 无需前端映射

**限流**

- 签到：USER 维度 3 次/分钟；兑换：USER 维度 5 次/分钟；超限返回 `TOO_MANY_REQUESTS`（HTTP 429）
- Redis 故障自动降级本地固定窗口（既有能力，不改框架）

**签到月视图（Bitmap 读路径）**

- 月视图优先读位图：`BITFIELD GET u{当月天数} 0` 一次取整月；Spring Data Redis 无直接 API，用 `RedisCallback` + `BitFieldSubCommands`
- 位图为 null / 空列表 / 全零统一视为 miss → 回源 DB 并回填位图（40 天 TTL），返回 DB 结果；Redis 未启用或异常直接走 DB
- 位图非空时仅再查一条最新签到记录取连续天数；`signedToday` 由位图判定
- 控制器注释同步改为真实行为（"优先 Bitmap、DB 兜底"）

**订单号**

- Redis 正常：`RV + yyyyMMdd + 6 位当日序列`（`INCR` 当日 key）；序列 key 在首次创建时设置 2 天过期（或整段 Lua 原子执行）
- Redis 关闭/异常：保留原"时间戳 + 4 位随机"兜底；`uk_order_no` 继续作为最后防线

**错误码与配置**

- ~~新增 `POINTS_ACCOUNT_BUSY(60007)`，替换 `changePoints` 中的字符串异常~~ → **已废止（2026-12-05 运行期裁决）**：`changePoints` 改为单条原子条件更新后不再有"读-改-写冲突"，busy 分支整段不存在，故不新增该码（`ErrorCode` 仍止于 60006）。原"账户繁忙"场景的失败语义由 `POINTS_NOT_ENOUGH`（扣减条件不满足）承担。详见设计文档 §3.1 实测补录与 §10 修订记录。
- 兑换目标校验复用 `BAD_REQUEST(40000)`：章节/整书券不传 `targetId` 时拒绝（原实现静默跳过权益发放 → 扣分不发权益），不新增业务码
- 新配置：`rv.points.entitlement-days`、`rv.points.reconcile-cron`
- 流水唯一键约定写入 javadoc：撞键是"业务层漏了幂等"的 fail-fast 信号，不吞异常、不按幂等返回；`RECONCILE_FIX` 是唯一允许 `biz_id=NULL` 的类型

**模块与接口**

- rv-common：错误码
- rv-content：积分服务（兑换/权益/对账/月视图/订单号）、章节服务（缓存后置鉴权）、积分相关 mapper 查询、对账修正结果 VO、定时对账任务、门户/管理端控制器
- rv-server：配置项、H2 测试 schema、集成测试
- web-portal：HTTP 拦截器 bizCode、个人中心兑换幂等键与按钮 pending、阅读页解锁面板、书详情跳转带 bookId
- web-admin：积分 API 增加修正调用、兑换订单页增加"修正差异"入口
- scripts/docs：并发验证脚本、验证记录、AGENTS 模块职责表措辞（rv-crawl 行改为"采集调度"；该文件本地未跟踪）
- 管理端接口契约：仅新增修正端点，其余不变；门户兑换请求新增必填幂等键（唯一客户端同轮修改）

## Testing Decisions

- **Seam 1（唯一新增测试 seam，且复用既有基座）：HTTP API**——全部行为通过管理端/门户 REST 接口验证，使用既有 `ApiTestBase`（MockMvc + H2 + 每例清库 + 注入登录主体）。两个属性覆盖变体属于同一 seam：缓存开启（验证付费墙回归）、限流开启（验证 429），不新增测试基础设施
- 测试只断言外部行为：HTTP 状态码、响应体业务码、余额/库存/订单数/流水数等可观察状态；不断言内部方法调用、不 mock 业务协作者
- 用例清单：签到成功/重复/连续第 7 天；兑换成功/同键重放/预插订单命中/余额不足回滚/售罄；**权益续期拆两个预置态**——9a 现有未过期（预置 `expire = now + 30d`）→ 新 expire ≈ 旧 expire + N（±分钟级），9b 已过期（预置 `expire = now - 2d`）→ 新 expire ≈ now + N；两者均断言 status=1、仍 1 行权益、两次各扣一次分。**断言必须相对旧 expire 度量**，只写"延长 ≥ N 天"或只对 now 度量会让错误实现（总是 `now + N`）漏过；对账检出+修正+连修两次（第二次全 0，顺带实证 H2 的 NULL 唯一键语义）；对账告警（预置 ADMIN 角色与用户，`sys_notify` 落 `POINTS_RECONCILE`；cron 真实触发归运行期）；缺幂等键 400；VIP 缓存命中仍锁定；限流 429（用例间用不同 userId，限流切面的本地窗口是单例状态、不随清库重置）
- **覆盖边界（显式声明）**：兑换 catch→当前读回查路径在 H2 单线程下无法顺序构造（幂等预查会短路），不写成"假覆盖"用例；该路径由真实实例并发脚本覆盖，CI 盲区记录在案
- **Seam 2（验证脚本，非 CI 测试）：真实实例并发**——`scripts/points-concurrency-check.sh` 打本地实例 + Docker MySQL，验证：100 路并发签到只发一次分、100 路同键并发只产生一单、100 路不同键并发不超卖且余额不为负。**前置条件：实例必须关闭限流**（USER 5 次/分钟会让断言不可达），脚本输出区分 429 与业务拒绝
- Prior art：`ChapterReviewGuardTest`、`CommentAuditTrailTest`（HTTP seam + ApiTestBase）、`SensitiveWordFilterTest`（纯函数 seam 的先例）。本 feature **不新增纯函数 seam**：`renew` 基准计算（`max(now, expire) + N`）虽然可抽，但通过 9a/9b 两个 HTTP 预置态已能精确区分双分支，抽纯函数只会多一个 seam、不增加保障
- 测试基座前置改动：H2 schema 补齐 6 张积分表（含全部唯一键，唯一键是并发仲裁点，缺失会让测试失真）+ 通知链路 3 表（`sys_role` / `sys_user_role` / `sys_notify`，对账告警验收需要真实写入通知）；清库表列表增补上述表（子表在前）

## Out of Scope

- 新赚分场景（阅读/评论/评分给分、事件驱动积分监听器）——仅作为演进方向记录
- 积分过期、积分等级/VIP、积分规则配置 UI（奖励值维持配置项）
- 管理端手动调整积分入口（对账修正除外）
- 库存热点优化（Redis 预扣/分段库存）——只保留演进方案，不改代码
- 对账差异自动修正（只告警 + 人工一键修正）
- 商品软删、订单售后状态机/退款流程
- 权益有效期按商品粒度配置（`config_json` 结构化）
- 同类多商品的完整选择 UI（本轮固定"最低价"规则）
- 接口破坏性变更（新增字段/新端点允许，既有响应结构不动）；**唯一例外：兑换幂等键必填化**——设计文档 §3.1/§6 已裁决接受（`idempotencyKey` 由可选变必填，唯一真实客户端同轮修改），见 Implementation Decisions；`deploy/` 目录改动

### 实施期例外（2026-12-05 运行期补充，已实施）

以下两项原列 Out of Scope，因运行期证伪必须同轮修复，记录在此以免与"范围蔓延"混淆：

1. **`tools/e2e` 改动**——`verify.mjs` 的 Windows 路径拼接 bug（`new URL().pathname` 得 `/E:/...`，拼出 `E:/E:/...` → mkdir ENOENT，本机此前从未跑通）阻塞验收，改为 `fileURLToPath`；另新增 `verify-points.mjs` 覆盖本轮积分链路。属验收工具，不参与构建。
2. **`web-portal/src/api/http.ts` 的 401 语义调整**——原 spec 只授权"error 分支挂 `err.bizCode`"，实际还需"仅在本地已有 token 时才跳登录"：匿名读者打开付费章节会无条件请求解锁商品接口拿到 401，拦截器 `location.href` 整页跳登录，付费墙被吞掉。该改动影响全站 401 处理，已在 `docs/verification.md` §12 记录为缺陷修复，非顺手改动。

## Further Notes

- 决策与审查全程可追溯：设计文档 v2.1、审查意见（含第二轮复核终版）、审查回应（含 v1→v2 修改清单与自我纠错记录）
- 实施顺序见设计文档 §5：测试基座 → 兑换重排+幂等键 → 权益续期 → VIP 缓存修复 → 解锁入口 → 对账 → 限流 → Bitmap → 订单号 → 并发脚本与文档
- 已知边界：catch 回查路径无 CI 单测（由并发脚本覆盖）；H2 与 MySQL 在并发插入等待行为上存在差异，最终以真实实例验证为准；双击双 key 的"双倍积分换一次续期"属业务允许；AGENTS.md 为本地未跟踪文件，职责表修订不随仓库分发
- 完成标准：`mvn -o test` 全绿（不是编译通过）+ 两端 `npm run build` 通过 + 并发脚本数字落 `docs/verification.md` + 手工验收清单 10 项通过
- 按用户要求，本 spec 未发布到 issue tracker，仅落本地 `docs/积分链路优化/`
