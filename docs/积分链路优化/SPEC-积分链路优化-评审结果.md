# SPEC 积分链路优化 · 评审结果

> 评审对象：`docs/积分链路优化/SPEC-积分链路优化.md`（55 条 user stories + Implementation/Testing/Out of Scope）
> 评审基准：设计文档 v2.1（`积分链路优化设计.md`）、审查意见终版、审查回应、仓库源码实测
> **总体结论：SPEC 质量高、可开工——55 条 US 对设计 v2.1 八个目标全覆盖且无编造，Implementation/Testing Decisions 与设计逐处一致（含上轮全部审查意见的吸收）；发现 2 条需修订的问题（1 条 Out of Scope 内部矛盾、1 条测试断言精度缺口），均为小改，不阻塞方向。**

---

## 1. 覆盖度核对：55 条 US vs 设计 v2.1 八个目标

| 设计目标 | SPEC US | 核对结论 |
|---|---|---|
| 目标 1 兑换幂等闭环 | US1-9 | ✅ 全覆盖（含 @NotBlank/@Size→400、pending 锁、claim 先行） |
| 目标 2 权益发放正确 | US10-17 | ✅ 全覆盖（首购/续期基准/恢复/过期生效/并发单行/配置化） |
| 目标 3 消费侧闭环+付费墙 | US18-26 | ✅ 全覆盖（解锁面板/单章/整书/未登录/即时重载/缓存后置鉴权/锁标识/**同类多商品确定性**/余额不足提示） |
| 目标 4 对账强化 | US27-35 | ✅ 全覆盖（SQL 聚合/定时/告警/差异列表/一键修正/连修 no-op/契约不变/复用权限/失败不炸 job） |
| 目标 5 写接口防刷 | US36-39 | ✅ 全覆盖（签到/兑换 USER 维度、明确文案、Redis 故障本地降级） |
| 目标 6 Bitmap 改读 | US40-43 | ✅ 全覆盖（位图优先/回源回填/连续天数正确/注释纠偏） |
| 目标 7 订单号序列 | US44-47 | ✅ 全覆盖（每日序列/过期/流水唯一键约定/60007 类型化） |
| 目标 8 验证补齐 | US50-55 | ✅ 全覆盖（H2 基座/HTTP 回归/付费墙回归/限流隔离/并发脚本/限流关闭前置） |

US 编号 1-55 连续无跳号；Problem Statement 5 条现状描述逐条回源码核实全部成立（Profile.vue:156 不传幂等键与 targetId、撞 uk_entitlement 静默丢弃且积分库存照扣、缓存绕过付费墙、O(N×M) 对账、积分域 0 测试）。

---

## 2. 需修订的 2 条发现

### F1（P2）Out of Scope 与"幂等键必填"字面自相矛盾

**证据**：

- SPEC *Out of Scope* 写："**接口破坏性变更**（新增字段/新端点允许，既有响应结构不动）"——列为不做的事。
- SPEC *Implementation Decisions → 模块与接口* 写："门户兑换请求**新增必填幂等键**（唯一客户端同轮修改）"——必填化本身就是对既有接口请求结构的破坏性变更（`idempotencyKey` 从可选变必填）。
- 设计 v2.1 对此早有裁决：§3.1"契约影响：唯一真实客户端，同步修改；Swagger 调用方需显式传 key"、§6 风险表"`@NotBlank` 破坏兼容"条目——设计方是**有意接受**这一变更的。

**影响**：实施 agent / 后续审查读到自相矛盾的规格时，要么拒绝实现 @NotBlank（漏掉 P0-3 的契约强制），要么擅自放宽。规格必须消除歧义。

**修法**：Out of Scope 该行补例外说明，例如：

> 接口破坏性变更（新增字段/新端点允许，既有响应结构不动）；**唯一例外：兑换幂等键必填化——设计 v2.1 §3.1/§6 已裁决接受（唯一真实客户端同轮修改），见 Implementation Decisions**

### F2（P2）用例 9 断言精度不足，US13"提前购买不缩短"会漏验

**证据链**：

- US13："I want the extension to add days from the **later of now and my current expiry**, so that buying early never shortens my access"——续期基准有两个分支：`base = max(now, 现有过期时间)`。
- 设计 v2.1 §4.2 用例 9 断言仅为"复购后仍 1 行权益，`expire_time` **延长 ≥ 7 天**，status=1，两次各扣一次分"；SPEC Testing Decisions 同样只写"权益续期与 status 恢复"。
- 推演：若预置的现有过期时间在**过去**（或用例只构造了首购记录），"延长 ≥ 7 天"对两种实现**都成立**——错误实现（总是 `now + N`）与正确实现（`max(now, expire) + N`）断言结果相同。US13 的"buying early never shortens"分支在现有用例清单下**没有任何用例真正验证**。
- 关联风险：SPEC 自己写明"本 feature 无纯函数需求"——`renew` 的基准计算（`expire == null || expire.isBefore(now) ? now : expire`）其实是可抽的纯函数；不抽纯函数的前提下，这个双分支语义**只能**靠 HTTP 断言区分，断言写糊了就失去唯一防线。

**修法**：用例 9 拆成两个预置态（或拆为 9a/9b），断言写精确：

1. **预置未来过期**（如 `expire = now + 30d`）→ 复购 → 断言 `新 expire ≈ 旧 expire + N 天`（区间容差 ±分钟级），**明确断言"早买不缩短"**——错误实现（now+N）会让过期时间缩短 23 天，断言立即红；
2. **预置过期时间为过去**（如 `expire = now - 2d`）→ 复购 → 断言 `新 expire ≈ now + N 天`——覆盖"过期后复购从现在起算"分支；
3. status=1 恢复、两次各扣一次分、仍 1 行权益的断言保留。

若设计方更愿意抽纯函数（`renew` 基准计算入 `SensitiveWordFilterTest` 式纯函数 seam），亦可替代 1/2 的区间断言——但 SPEC 需改"无纯函数需求"为准确表述，二选一，不能既不抽纯函数又用模糊断言。

---

## 3. 逐节确认无误清单（复核通过，不再展开）

| 章节 | 核对结论 |
|---|---|
| Problem Statement | ✅ 5 条现状全部经源码核实成立，表述与设计 v2.1 §1.2 一致 |
| Solution | ✅ 六项方案与设计 v2.1 §3 一致；"审查方撤回 1 条、接受 1 条反驳"表述准确 |
| US1-9 兑换幂等 | ✅ 与 §3.1 claim 顺序、当前读回查、回查不到 rethrow、@NotBlank+@Size(max=64)（对齐 `idempotency_key VARCHAR(64)`，schema.sql:319）、pending 锁逐项对应 |
| US10-17 权益 | ✅ 与 §3.2 claim 先行一致；异常继承链已按上轮意见**写全**（`DeadlockLoserDataAccessException → PessimisticLockingFailureException → ConcurrencyFailureException → TransientDataAccessException`）；防御性重抛、续期基准、entitlement-days 对应无误 |
| US18-26 解锁与付费墙 | ✅ 缓存命中补校验、canReadVip 改签名（缓存路径只有 VO 无实体）、DB 回源保留双谓词一致；**US25 同类多商品规则**（最低价+同价 id 最小，前端显式二次排序，后端 `goods()` 仅价格升序同价不稳定）与 v2.1 §3.4:182-184 一致——上轮补充意见已吸收 |
| US27-35 对账 | ✅ 检测 SQL/契约不变（US33 对应设计"接口契约不变"）/fix 权限复用 `points:order:list`/修正算法（FOR UPDATE、delta 符号调整、version+1、RECONCILE_FIX biz_id=NULL 豁免、不变式）/定时 3:10 错开采集 3:30（CrawlScheduler cron 实测）/通知失败只记日志/铃铛不渲染 type（P2-3 结论）逐项一致 |
| US36-39 限流 | ✅ 3/min、5/min、TOO_MANY_REQUESTS→HTTP 429、本地降级（RateLimitAspect 既有能力） |
| US40-43 月视图 | ✅ BITFIELD GET 整月、RedisCallback+BitFieldSubCommands、三空统一 miss 回源回填、仅查最新记录取连续天数、注释纠偏 |
| US44-47 订单号与流水 | ✅ 序列 key 首次创建设 2 天过期或 Lua、兜底方案保留、uk_order_no 最后防线、javadoc fail-fast 约定、60007 |
| US48-49 错误码与配置 | ✅ 60001/60002/60003/60004/42901 全部经 HTTP 非 2xx 走 error 分支可由 bizCode 区分（GlobalExceptionHandler 6xxxx→400 已实测）；两项新配置 |
| US50-55 测试 | ✅ Seam 划分（HTTP 唯一新 seam + 并发脚本非 CI）、覆盖边界显式声明、Prior art 三文件实测存在（ChapterReviewGuardTest/CommentAuditTrailTest/SensitiveWordFilterTest）、限流关闭前置、用例间独立 userId |
| Out of Scope | ⚠️ 见 F1（幂等键必填例外未写明）；其余七项与设计 §2 非目标/§7 演进一致 |
| Further Notes | ✅ 实施顺序引用 §5 正确；已知边界四条与 §6 风险表一致；完成标准与 AGENTS/coding-standards 一致（mvn -o test 全绿，非编译通过）；版本引用 v2.1 与设计文档实测一致（§3.4/§8 已含多商品规则与完整继承链） |

---

## 4. 三份前置文档到 SPEC 的追溯抽查

| 上轮意见 | SPEC 落点 | 结论 |
|---|---|---|
| P0-A bizCode | Implementation Decisions 解锁入口节 + US48 | ✅ 已吸收 |
| P0-B claim 先行 + 继承链 | US16 + Implementation Decisions 权益节 | ✅ 已吸收（继承链写全） |
| P0-C 限流关闭前置 | US55 + Testing Decisions Seam 2 | ✅ 已吸收 |
| P1-A 用例 6 覆盖边界 | Testing Decisions 覆盖边界声明 | ✅ 已吸收 |
| P1-B AGENTS 措辞 | 模块与接口节（"该文件本地未跟踪"） | ✅ 已吸收 |
| P2-1 INCR 原子性 | 订单号节（首次创建设过期或 Lua） | ✅ 已吸收 |
| P2-2 BITFIELD 三空统一 | 月视图节 | ✅ 已吸收（撤回后的正确口径） |
| P2-3 铃铛不渲染 type | 对账节末条 | ✅ 已吸收（核查结论沉淀） |
| P2-4 连修两次 | Testing Decisions 用例清单 | ✅ 已吸收 |
| P2-5 独立 userId | Testing Decisions 用例清单 | ✅ 已吸收 |
| 复核补充①继承链写全 | Implementation Decisions 权益节 | ✅ 已吸收 |
| 复核补充②同类多商品规则 | US25 + Implementation Decisions（最低价+同价 id 最小） | ✅ 已吸收（与 v2.1 §3.4 一致） |

---

## 5. 结论与修订建议

- **两条修订均不改变方案方向**，属规格文本完善：
  1. F1：Out of Scope 补"幂等键必填"例外说明（一句话）；
  2. F2：用例 9 拆双预置态并写精确断言（未来过期 → `旧 expire + N`；过期/无过期 → `now + N`），或等价地抽 `renew` 纯函数并更正"无纯函数需求"表述。
- 修订后 SPEC 与设计 v2.1、审查意见终版完全对齐，**即可按 Further Notes 实施顺序开工**。
- 实施时注意（承接审查意见终版 §7.3）：`ConcurrencyFailureException` 一级继承写进代码注释；多商品"最低价"规则已在 SPEC 落定，实现勿现场发挥。
