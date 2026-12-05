# 编码标准（judgement calls）

> 本文件承载**工具链抓不到、只能靠判断**的规则。机械性约束（格式化、编译、类型检查）交给构建与 CI，不在这里重复。
> 触发时机：改内容安全链路、写审核留痕、加管理端权限、写集成测试前，先读对应小节；code review 时逐条对照。

## 完成标准

- 后端改动的完成标准是 **`mvn -o test` 全绿**，不是「编译通过」。编译通过不等于改对——内容安全链路的三个 P1 都是这样溜过去的。
- 新增或修改管理端接口时，`@PreAuthorize` 用到的权限码必须同时登记进 `PermissionSeeds`（全量种子的唯一事实源）。`PermissionSeedCoverageTest` 会反射全部 `@RestController` 做比对，漏登记即测试失败。
- 表结构变更要同步 `rv-server/src/test/resources/schema-h2.sql`（生产的精简副本）。测试库比生产宽松，会让测试在生产会拒绝的数据上通过。

## 内容安全流水线

### 章节状态矩阵

章节状态只由机审与审核动作决定，**编辑不改状态**。

| 操作前状态 | 新内容命中敏感词 | 新内容干净 |
|---|---|---|
| `PUBLISHED` | `PENDING_REVIEW` | `PUBLISHED`（保持） |
| `PENDING_REVIEW` | `PENDING_REVIEW` | `PENDING_REVIEW`（只认复核端点放行） |
| `DRAFT` | `PENDING_REVIEW` | `DRAFT`（只认 publish 端点） |

理由：`update` 只要求 `content:chapter:edit`，`publish` 才要求 `content:chapter:publish`。让编辑自动发布等于让编辑权覆盖发布权，被驳回的章节可以绕过发布权限重新上线。

### 机审分支

- 章节命中是**正常分支**：落 `PENDING_REVIEW`，不抛异常。抛异常会回滚事务，把拦截结果一起吞掉。
- 评论 / 书籍元数据命中直接拒绝 `SENSITIVE_WORD_HIT`，文案通用化、**不回显命中词**（防逐词试撞库）；命中词只进审核历史 `remark`。
- 采集走两阶段前置：整书文本（书名 + 简介 + 全部章节）先扫后写，命中整本拒绝、不碰库，旧正文天然保留在线。

### 留痕事务

- **留痕后紧接抛异常的路径必须用独立事务**（`AuditLogService.recordIndependent`，`REQUIRES_NEW`）。同事务留痕会被拒绝异常一并回滚，表现为「拦截生效、审核历史为空、看板拦截数永远为 0」。
- 正常路径仍用 `record()`（与业务同事务）。若一律改成独立事务，业务回滚后会留下「已通过复核」的假历史，比丢一条留痕更糟。
- 留痕失败不得改变拒绝语义：独立留痕要包 try-catch，用户仍应收到 `SENSITIVE_WORD_HIT` 而不是 500。

### 缓存

- 「待复核立即不可见」依赖 `update()` 同时清正文 key 与空值 key。重构章节缓存清理时不得移除，否则不可见延迟最长 30 分钟，且纯函数单测发现不了。

## 测试 seam

- HTTP 集成测试在 `rv-server/src/test/java/com/readverse/api`：MockMvc + 直接注入 `LoginUser`（不走 JWT）+ 每例清库。
- 断言只走 public API；直接插库只用于 arrange，不能用于验证行为。
- 例外：断言的事实若**没有** public 读取接口（如权益过期时间、唯一键行数），允许只读回库核对，但必须在测试类 javadoc 写明「为什么行为断言区分不出来」。例：`PointsEntitlementApiTest` 的续期基准——从旧过期时间叠加还是从今天重算，当下都可读，差的 23 天要等 30 天才暴露。有了 public 接口后应改回接口断言。
- 测试库是 H2（`MODE=MySQL`）+ 精简 schema，验证的是**事务与状态机语义**，不是 MySQL 方言兼容性；方言相关（幂等 ALTER、`ON DUPLICATE KEY UPDATE`）仍靠真实 MySQL 手工验收。
