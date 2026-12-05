# TICKETS: 内容安全流水线（10 张 tracer-bullet tickets）

> 来源：`docs/SPEC-内容安全流水线.md` + `docs/审核与内容安全改造设计.md` 拆分而成 ｜ 拆分原则：每张票贯穿 schema→API→UI→测试形成窄而完整的可演示路径，单票体量可放进一个 fresh context window
> 状态：**已按第三轮评审修订（9 条全部吸收，含 1 个阻断项），待确认发布**
> 发布参数：label `ready-for-agent`；tracker 二选一——GitHub Issues `Yang-y-y7/bookhaven`（native blocking edges，当前连接器 403 需授权）或本地 `.scratch/content-safety/issues/01-10.md`（每票一个文件）
> **真相源规则**：逐票 `Blocked by` 是依赖关系的唯一事实源，下方依赖图仅为可读视图；若发布到 GitHub（native edges），依赖图不再维护

## 依赖总览（视图，以逐票 Blocked by 为准）

```text
执行顺序建议（∥ = 可并行）：
T1 基座
  ├→ T2 词库运营 ∥ T3 事件层硬化 ∥ T5 常量收敛      ← frontier: T1、T3（T2/T5 仅依赖 T1）
  ├→ T4 章节机审+复核        [T1,T2,T3,T5]
  ├→ T6 书籍契约+作者事件     [T1,T2,T3,T5]
  ├→ T7 评论互动与治理       [T1,T5]
  │     └→ T8 评论机审+回复通知 [T2,T3,T7]
  ├→ T9 采集接入机审         [T2,T5]
  └→ T10 看板与收尾          [T4,T8,T9]
```

**Story → Ticket 映射**（40 条全覆盖，验收方式见 SPEC Testing Decisions）：

| Story | 摘要 | 票 | 验收方式 |
|---|---|---|---|
| 1–9 | 章节机审与复核 | T4 | HTTP seam + ChapterStatusFlowTest |
| 10–13 | 词库运营 | T2 | SensitiveWordFilterTest + HTTP |
| 14, 21, 22–24 | 评论机审/拒绝留痕/回复通知/门户铃铛 | T8 | HTTP seam + ConsumeIdempotencyTest |
| 15–20 | 楼中楼/点赞/限流/治理页/隐藏 | T7 | HTTP seam + CommentThreadTest |
| 25–27 | 书籍契约/元数据机审/作者通知 | T6 | HTTP seam（含在架书回归项） |
| 28–32 | 采集机审/失败清单/重试跳过/旧正文保留 | T9 | 手工验证（同步任务日志） |
| 33–38 | 事件层可靠性 | T3 | ConsumeIdempotencyTest + EventBindingCoverageTest + 手工 |
| 39–40 | 看板卡片/待复核徽标 | T10 | HTTP + 手工 |

---

## T1: 基座——三张 schema 表 + 10 权限幂等补丁 + 常量类与错误码

**What to build:** 后续所有票的共同地基。三张新表、评论表 root_id 列与存量回填、幂等权限补丁（老库自动补齐缺失权限）、状态常量类与两个新错误码、敏感词演示种子与楼中楼评论种子。本票不改变任何现有业务行为，纯"make the change easy"。

**Blocked by:** None（can start immediately）

**Status:** ready-for-agent

- [ ] comment_like / content_audit_log / content_sensitive_word 三表建表语句就绪（CREATE TABLE IF NOT EXISTS）
- [ ] **加列必须幂等（阻断级）**：schema.sql 以 `spring.sql.init.mode=always + continue-on-error=false` 每次启动执行且全库无 ALTER 先例，MySQL 8 不支持 ADD COLUMN IF NOT EXISTS——采用 information_schema 判断 + PREPARE 动态执行（DDL 仍留在 schema.sql，符合 AGENTS 约定），**必须在真实 MySQL 上实测两次启动**；若该方案实测失败，兜底改走启动器幂等补丁（JdbcTemplate 查询后 ALTER），并在 AGENTS.md 显式记录豁免（不得静默违反）
- [ ] book_comment 加 root_id 列 + 索引 + 幂等回填 SQL；连续执行两次回填，第二次受影响行数为 0
- [ ] **连续启动应用两次均成功**（第二次不得因 schema.sql 报错失败）
- [ ] 幂等补丁补齐 10 个权限（content:chapter:review、content:comment:list/hide/delete、content:sensitive:list/add/edit/delete、menu:content:comments、menu:content:sensitive-words）；连续启动两次无重复数据
- [ ] BookStatus（DRAFT/ON_SHELF/OFF_SHELF）、ChapterStatus（DRAFT/PUBLISHED/PENDING_REVIEW）、AuthorStatus（APPROVED/REJECTED）常量类创建
- [ ] ErrorCode 新增 AUDIT_STATE_ILLEGAL、SENSITIVE_WORD_HIT
- [ ] 敏感词演示种子（无害词）与楼中楼评论种子落库
- [ ] **归属约定：本票只出 DDL 与种子；三张表的实体与 Mapper 由首个消费票创建**（content_sensitive_word→T2、content_audit_log→T4、comment_like→T7），避免多票重复定义
- [ ] 全量构建通过，启动无报错，现有功能无回归

## T2: 词库运营全链路——DFA 扫描器 + scanOrHold + 词库 API/管理页

**What to build:** 管理端敏感词库页（列表/新增/编辑启停/删除/批量导入），词变更即时生效；DFA 扫描器与统一扫描点 scanOrHold 就绪供后续票调用。端到端演示：管理页加一个词 → 立即具备拦截能力 → 停用后不再拦截。

**Blocked by:** T1

**Status:** ready-for-agent

- [ ] 词库 CRUD + 批量导入（逐行解析、去重跳过已存在），接口权限为 content:sensitive:list/add/edit/delete
- [ ] 词变更后 DFA 同步重建、volatile 原子替换（读无锁）；空词库/全部停用时扫描全通过
- [ ] scanOrHold 统一扫描点就绪（最长匹配/归一化/干扰符白名单跳过），返回去重命中词列表
- [ ] web-admin 敏感词库页（含导入），路由登记 + MENU 权限下发后侧边栏可见
- [ ] SensitiveWordFilterTest 全场景 green（命中/未命中/最长匹配/归一化/干扰符/空词库/误伤样例）

## T3: 事件层硬化 ⚠️wide refactor

**What to build:** 事件传输层加固，对现有业务透明（旧 BOOK_AUDIT 链路在本票之后、T6 之前保持工作）。RabbitMQ 主通道 + 本地降级兜底、消费幂等、监听器事务语义修正。演示：停掉 RabbitMQ 后发一条现有事件，通知照常产生且首事件秒级降级。

**Blocked by:** None（can start immediately）

**Status:** ready-for-agent

- [ ] FallbackEventPublisher 替代双实现：MQ 优先 / AmqpException 降级本地 / 失败冷却窗口 30s；rv.mq.enabled 开关移除
- [ ] application.yml：connection-timeout 1s；publisher-returns + template.mandatory（未路由消息 ERROR 日志）
- [ ] RabbitMQ 拓扑：新增 4 个绑定（author_audit_passed/_rejected、chapter_audit_flagged、comment_replied）；删除 BOOK_QUEUE 死拓扑；**旧 book_audit 两个绑定暂留**（发布方在 T6 才删除）
- [ ] 通知监听器改 AFTER_COMMIT + fallbackExecution=true + @Async；消费幂等 msg_consume_log 唯一键且与通知写入同事务；通知 Handler 改名并扩展过滤（保留 BOOK_AUDIT 分支至 T6）
- [ ] 统计监听器改 AFTER_COMMIT 同步消费 + try-catch；统计聚合改 ON DUPLICATE KEY UPDATE
- [ ] 验证：停 RabbitMQ 后现有事件通知照常、首事件秒级降级；同 eventId 重投不重复；EventBindingCoverageTest green
- [ ] **拆分边界**：若实施超出单次上下文，可拆为 T3a（发布器 + 配置 + 拓扑）与 T3b（监听器语义 + 消费幂等 + 统计加固），**但两半必须同一 PR 落地**——拆开合并会造成事件双消费或漏消费

## T4: 章节机审 + 复核流水线

**What to build:** 第一条贯通"扫描→拦截→通知→复核→历史"的完整链路：发布含敏感词的章节 → 自动拦截进待复核 → 复核人收到通知 → 放行后章节立即可读 / 驳回退回可改。含第一张贯通 UI 的复核弹窗与审核历史查询。

**Blocked by:** T1, T2, T3, T5（常量收敛先行——本票大量修改章节服务，避免与字面量替换同文件冲突）

**Status:** ready-for-agent

- [ ] 章节 create/update/publish 三处 PUBLISHED 路径接入 scanOrHold：未命中直接 PUBLISHED、命中落 PENDING_REVIEW（正常返回不抛异常）；发布入参不再含状态字段，服务端行为不变（现状即硬编码，删除死字段）
- [ ] 复核端点（APPROVE→PUBLISHED / REJECT→DRAFT，备注），权限 content:chapter:review；放行分支同时失效正文与空值缓存，既有 publish 的单清漏洞补齐
- [ ] **审核历史查询：AuditLogController + GET /api/admin/audit-logs**（bizType/bizId 过滤、分页，权限 hasAnyAuthority(content:chapter:review, content:author:audit)），供复核弹窗历史抽屉使用
- [ ] FLAGGED 事件发布（payload 含 operatorId/operatorNickname/命中词）→ 复核人通知；历史留痕 FLAGGED/REVIEW_PASSED/REVIEW_REJECTED；机审自动通过不打历史
- [ ] 章节 create/update 相关方法补 @Transactional 或确认已有（防 AFTER_COMMIT 静默吞事件）
- [ ] web-admin 章节管理：状态列（待复核）、复核弹窗（命中词/备注/历史抽屉）；Chapters.vue 删除 form.status 初始化与编辑回填
- [ ] 验证：发布含敏感词章节→拦截→通知→放行→立即可读；驳回→DRAFT 改后重发；未命中直接发布
- [ ] ChapterStatusFlowTest green

## T5: 状态常量全量收敛 ⚠️wide refactor

**What to build:** 全项目约 30 处状态魔法字符串替换为 T1 的常量类，按模块分批迁移（书籍/章节/采集/种子数据），每批保持构建 green，无任何行为变化。**仅依赖 T1，可与 T2/T3 并行，且必须先于 T4/T6/T7/T9**（这些票大量修改同一批服务文件，避免字面量替换与新代码冲突）。

**Blocked by:** T1

**Status:** ready-for-agent

- [ ] 书籍状态字符串迁移完成（BookService/RankService/ReadingService 等）
- [ ] 章节状态字符串迁移完成（ChapterService/CrawlService 等）
- [ ] 作者状态与种子数据迁移完成（AuthorService/CrawlService/DataInitializer）
- [ ] 全量构建 + 现有测试 green，无行为变化

## T6: 书籍契约修复 + 作者审核事件

**What to build:** 修复"编辑在架书被静默下架"的数据事故通道；书籍元数据过机审；作者审核产生通知与历史；同步删除书籍审核残留（端点/方法/权限/旧绑定）。

**Blocked by:** T1, T2, T3, T5

**Status:** ready-for-agent

- [ ] 实体映射拆 create/update 两路：create 固定落 DRAFT，update 不碰状态；书籍保存请求移除状态字段
- [ ] 书籍 title/intro 接入 scanOrHold：命中报错（SENSITIVE_WORD_HIT），不留痕
- [ ] 书籍审核端点/方法/content:book:audit 种子定义删除；旧 book_audit 两绑定删除 + Handler 的 BOOK_AUDIT 分支移除；AuditRequest 保留（作者审核在用）
- [ ] 作者审核发布 AUTHOR_AUDIT_PASSED/_REJECTED（payload 含操作人）→ ADMIN 全员通知（排除操作人）+ 历史留痕
- [ ] 验证：编辑在架书状态保持 ON_SHELF；create 落 DRAFT 且 publish 为唯一上架通道；简介含敏感词报错；作者审核后管理员收到通知
- [ ] Authors.vue 零改动回归（作者审核 UI 照常工作）

## T7: 评论互动与治理

**What to build:** 读者评论的完整互动体验与治理能力：楼中楼展示与回复、点赞防重、管理端治理页。端到端演示：读者发评论→楼中楼回复→管理员隐藏→门户立即不可见。

**Blocked by:** T1, T5

**Status:** ready-for-agent

- [ ] 楼中楼：root_id 归组查询 + 内存组树 + 批量用户映射（消 N+1）；回复校验（存在/同书/未软删）；级联软删（顶层删除子回复消失）
- [ ] 点赞防重：comment_like 记录表 + 实体与 Mapper（本票创建，消费 comment_like 表）+ 唯一键 + 原子计数（不为负）+ 登录校验；评论创建与点赞 USER 维度限流
- [ ] **BookService 新增 evictDetail(bookId) 只清详情缓存 key**（本票创建，防走通用失效误清首页聚合）；BookDetailVO 加 commentCount + 装配层补计数查询，失效走 evictDetail
- [ ] 管理端评论治理页：分页（bookId/status/keyword 过滤）/隐藏/恢复/软删，权限 content:comment:list/hide/delete
- [ ] web-admin 路由登记；web-portal 评论区改造第一部分（组树渲染/回复按钮/加载更多）
- [ ] 验证：楼中楼展示与"回复 @昵称"；删除顶层后子回复不再出现（HTTP 验证）；连点仅 +1；隐藏后门户立即不可见；commentCount 刷新

## T8: 评论机审 + 回复通知 + 门户站内信

**What to build:** 评论入口的安全与回响：命中敏感词直接拒绝（不透词、留痕可查）；回复触发父评论作者通知；读者在门户拥有铃铛通知中心。

**Blocked by:** T2, T3, T7

**Status:** ready-for-agent

- [ ] 评论发表接入 scanOrHold：命中抛 SENSITIVE_WORD_HIT（通用文案）；COMMENT_REJECTED 历史（biz_id=0 + 内容前 100 字摘要 + 发表者 operator_id）
- [ ] 回复成功发 COMMENT_REPLIED（自回复不发）→ 父评论作者通知（排除操作人）
- [ ] 门户通知接口：分页/未读数/已读/全读（复用通知服务，防越权校验既有）；SecurityConfig 路径 authenticated
- [ ] web-portal 铃铛组件：未读徽标 + 通知列表 + 已读操作
- [ ] 验证：命中词评论拒绝且文案不含命中词；历史可查摘要；回复后父作者铃铛收到通知；自回复不通知；同 eventId 重投通知不重复

## T9: 采集接入机审 + 重试防死循环

**What to build:** 采集通道（信任度最低的内容来源）接入统一扫描：含敏感词的同步整本失败且可读出被拒书单，重试不再永久循环，重复同步零写库。

**Blocked by:** T2, T5

**Status:** ready-for-agent

- [ ] 采集章节入库前接入 scanOrHold：命中→整本判失败（fail++ + 任务 message 带被拒 bookId 清单）+ SYNC_REJECTED 历史（biz_id=bookId）；未命中维持直接发布
- [ ] 重试任务启动时按失败清单跳过被拒书籍
- [ ] diff 跳过：可变字段无变化的重同步不写库不触碰状态
- [ ] 同步简介/书名过机审（命中报错记失败日志）
- [ ] 验证：含敏感词同步 fail++ 且清单可读；重试跳过被拒书；二次同步受影响行数 0；命中时旧正文保留在线

## T10: 看板与文档收尾

**What to build:** 内容安全运营可视化 + 全量收尾：看板统计卡片与待复核徽标、品牌更名统一、上线清缓存、手工验证清单全绿。

**Blocked by:** T4, T8, T9（SYNC_REJECTED 统计口径由 T9 产生，未上线前该格显示 0 属预期，为避免验收误判直接加依赖）

**Status:** ready-for-agent

- [ ] stats 接口（今日拦截/待复核数/复核结果/词库规模）+ Dashboard 内容安全卡片 + AdminLayout 待复核徽标
- [ ] README/AGENTS.md/设计文档标题与关联链接统一更名 BookHaven
- [ ] 上线后清一次书籍详情旧缓存
- [ ] 设计文档 §6 手工验证清单 9 组场景全绿；全量构建 + 两前端构建通过
- [ ] AGENTS.md 按 Phase 7 约定补充：权限标识格式、事件总线降级架构、内容安全扫描器、msg_consume_log 幂等约定

---

## 发布说明（待确认项）

1. **粒度**：维持 10 张（评审确认合理）；T3 若超窗可拆 T3a/T3b 但必须同一 PR 落地（票内已注明）
2. **阻塞边**：已按第三轮评审修正——T5 前移至功能票之前（T4 增加 T5 依赖）、T10 增加 T9 依赖、图补 T2→T6 与 T5→T9 两条边；**逐票 Blocked by 为唯一真相源**
3. **Tracker**：GitHub 连接器对 `Yang-y-y7/bookhaven` 当前 403。方案 A=修复授权后发布 GitHub Issues（native blocking edges，此后依赖图不再维护）；方案 B=发布到本地 `.scratch/content-safety/issues/01-10.md`（每票一文件、文本 edge），授权修复后可迁移
