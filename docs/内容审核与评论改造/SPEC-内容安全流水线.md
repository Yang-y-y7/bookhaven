# Spec: 内容安全流水线（章节 DFA 机审 + 评论治理 + 事件层硬化）

> 来源：`docs/审核与内容安全改造设计.md`（grilling 访谈 + 两轮审查定稿）综合而成 ｜ 目标 tracker：GitHub Issues `Yang-y-y7/bookhaven`（发布受阻，见文末说明）｜ Triage label：`ready-for-agent`

## Problem Statement

BookHaven（原 ReadVerse）是一个由内部运营录入内容的阅读社区（无作者投稿通道）。当前内容安全与协作链路存在四类问题：

1. **章节正文零内容检查**：管理端录入与采集入库两条通道的章节正文发布时均无任何扫描，外部书源正文入库即发布——这是全系统信任度最低的内容来源
2. **评论（读者唯一 UGC 入口）无治理能力**：管理员不能查看/隐藏/删除评论（status 字段恒为 1，门户过滤是死防）；点赞无防重可无限刷；发表无限流；楼中楼回复写了数据但读者看不见
3. **站内通知名不副实**：本地事件同步消费、无消费幂等、通知发给全员含操作人本人；且通知仅管理端可读，读者（评论作者）无通知入口
4. **书籍审核是流程表演**：元数据由信任员工录入，人工审核不产生风险收益，反而存在"保存可携带状态直接上架""编辑可能重置在架状态"等真实缺陷

## Solution

**取消书籍审核，聚焦内容安全**：引入 DFA 敏感词机审（统一扫描点覆盖章节正文、评论、书籍元数据三个文本入口）——机审未命中自动放行、命中按入口分级处置（章节拦截进人工单级复核、评论直接拒绝、书籍元数据报错）；词库可运营化（CRUD + 批量导入 + 热更新）；评论链路全面完善（管理端治理、楼中楼、点赞防重、限流、回复通知）；事件层硬化（RabbitMQ 主通道 + 本地降级兜底、DB 唯一键消费幂等、AFTER_COMMIT 异步化）。

全部实现决策经 grilling 访谈逐项敲定，并吸收两轮逐文件核实审查（第一轮 19 项 + 第二轮 7 条，含审查方 2 条撤回），过程见 `docs/审核与内容安全改造设计.md` 与 `docs/审核与内容安全改造设计-审查回应.md`。

## User Stories

**章节机审与复核**

1. As a reader, I want chapters published by operators to be automatically scanned for sensitive words, so that I never see harmful content in chapter bodies
2. As a reader, I want a flagged chapter to become invisible immediately and readable again right after approval, so that the platform feels consistent
3. As an operator, I want clean chapters to publish instantly without extra steps, so that the safety pipeline doesn't slow down normal work
4. As an operator, I want a chapter containing sensitive words to be held for human review instead of silently rejected, so that borderline content can be judged in context
5. As a reviewer, I want to see which words triggered the flag, so that I can judge quickly
6. As a reviewer, I want to approve or reject a pending chapter with a remark, so that decisions are recorded
7. As a reviewer, I want a notification when a chapter is flagged, so that I don't have to poll the list
8. As an admin, I want every review decision written to an audit history, so that content decisions are traceable
9. As an admin, I want the pending-review state to be releasable only through the review action, so that publish and review responsibilities never overlap

**词库运营**

10. As an admin, I want to add/remove/enable/disable sensitive words, so that the filter evolves without code changes
11. As an admin, I want to batch-import words pasted line by line, so that migrating an existing word list is fast
12. As an admin, I want word changes to take effect immediately, so that newly banned words are enforced without restart
13. As an admin, I want an empty word bank to simply pass everything, so that the system degrades gracefully instead of breaking

**评论治理**

14. As a reader, I want my comment rejected immediately with a generic message if it contains sensitive words, so that harmful UGC never becomes visible
15. As a reader, I want replies grouped under top-level comments (楼中楼), so that discussions are readable
16. As a reader, I want to reply within a thread with "回复 @某人" marking, so that conversations stay clear
17. As a reader, I want to like a comment only once, so that like counts are meaningful
18. As a reader, I want comment posting rate-limited, so that spam scripts can't flood the discussion
19. As an admin, I want a comment management page (list/filter/hide/restore/delete), so that I can govern reader UGC
20. As a reader, I want hidden comments to disappear from the portal immediately, so that moderation takes effect instantly
21. As an admin, I want rejected-comment records with content excerpts, so that I can audit what was blocked and why

**回复通知与门户站内信**

22. As a reader, I want a notification when someone replies to my comment, so that I don't miss conversations
23. As a reader, I want a bell with unread count in the portal, so that I can check notifications without leaving the page
24. As a reader, I want to mark notifications read (single and all), so that the unread badge reflects reality

**书籍与作者**

25. As an admin, I want book saving to never change shelf status, so that editing an on-shelf book can't accidentally unpublish it
26. As an admin, I want book title/intro rejected with an error if they contain sensitive words, so that metadata stays clean without a review workflow
27. As an admin, I want author audit results to notify admins, so that author decisions are visible without checking the list

**采集接入**

28. As an operator, I want synced chapter content to pass the same sensitive-word scan, so that external sources can't inject harmful text
29. As an operator, I want a sync run containing flagged content to fail as a whole with rejected bookIds listed, so that batch flagging doesn't pollute the human review queue
30. As an operator, I want retries to skip previously rejected books, so that a permanently failing source doesn't loop forever
31. As an operator, I want unchanged books skipped on re-sync, so that repeated full syncs don't rewrite the database
32. As a reader, I want to keep reading the old chapter content when an update is rejected, so that rejection never blanks out live content

**事件层可靠性**

33. As a platform maintainer, I want events delivered via RabbitMQ with automatic fallback to in-process delivery, so that notifications survive broker downtime without config switches
34. As a platform maintainer, I want consumer idempotency via a DB unique key, so that redelivered events never duplicate notifications
35. As a platform maintainer, I want misrouted events logged as ERROR via mandatory/returns, so that binding mistakes are visible
36. As a platform maintainer, I want a CI test asserting every event type has a binding, so that binding drift is caught before deploy
37. As a platform maintainer, I want statistics listeners to run after commit with internal error handling, so that stats failures never roll back reading progress
38. As a platform maintainer, I want notification receivers to exclude the acting operator (resolved from event payload), so that nobody gets notified about their own actions

**看板**

39. As an admin, I want a content-security stats card (today's blocks / pending / reviewed / word bank size), so that moderation activity is visible at a glance
40. As an admin, I want a pending-review badge on the menu, so that reviewers notice new work

## Implementation Decisions

**范围裁决**

- 书籍审核取消：删除审核端点/方法/权限定义/BOOK_AUDIT_* 事件；书籍状态机维持 DRAFT ⇄ ON_SHELF ⇄ OFF_SHELF，publish 为唯一上架通道
- 保存契约修复：**书籍与章节的保存请求均不再携带状态字段**（章节侧为同类死字段——服务端硬编码 PUBLISHED 完全忽略入参，"传什么都发布"比没有字段更有害）；书籍实体映射拆 create/update 两路——create 固定落 DRAFT，update 完全不改状态（否则每次编辑会静默下架在架书）；章节状态只能由机审与复核动作决定
- 作者审核保留现状（单级），仅补事件通知与历史留痕

**状态机**

- 章节：新增（入参不含状态）→ 机审未命中直接 PUBLISHED、命中落 PENDING_REVIEW；DRAFT 仅由复核驳回产生；DRAFT → PUBLISHED 走 publish 端点且再过一次机审（不绕过扫描）。PENDING_REVIEW → PUBLISHED 只认复核动作，与 publish 端点不重叠。现状创建即直接以 PUBLISHED 落库，不存在"先 DRAFT 再升级"的路径，实施不得引入多余的中间 UPDATE——章节元数据统计只认 PUBLISHED 状态，先插 DRAFT 再更新会让统计落在旧状态上
- 书籍状态与章节状态均收敛为常量类（全项目约 30 处魔法字符串替换）

**机审**

- 统一扫描点 scanOrHold：章节服务与采集服务共用一份逻辑，不造两套
- DFA 实现：最长匹配；小写/全角归一化；干扰符白名单跳过（·.*-空格，对抗"敏.感.词"变体）；词库增删改后同步重建、volatile 引用原子替换（读无锁）；空词库空树全通过
- 新增错误码：AUDIT_STATE_ILLEGAL、SENSITIVE_WORD_HIT（全局异常处理器默认映射 HTTP 400，前端直接展示 message——前端靠 SENSITIVE_WORD_HIT 区分"敏感词拒绝"与普通参数错误）
- 章节命中转 PENDING_REVIEW 的"立即不可见"**依赖章节服务 update() 既有双缓存失效**（正文 + 空值两 key 同时清）；正文缓存 TTL 1800s，重构该方法缓存清理时不得移除，否则不可见延迟最长 30 分钟且纯函数单测无法发现
- 入口处置矩阵：章节命中→PENDING_REVIEW（正常分支，不抛异常，防事务回滚吞拦截）+ 通知复核人；采集命中→整本同步判失败（fail++ 计任务日志 + 任务 message 带被拒 bookId 清单），不进人工队列；评论命中→直接拒绝，文案通用化不透出命中词（防撞库），历史记录含内容前 100 字摘要；书籍 title/intro 命中→报错提示修改
- 采集配套：diff 跳过（内容无变化的重复同步不写库）；重试启动时按失败清单跳过被拒书籍（防"失败→重试→再命中"永久循环）；命中回滚丢弃本次更新、旧正文保留在线；SYNC_REJECTED 历史的 biz_id 语义为 bookId（新章节未入库，粒度为整本）
- 词库接口使用独立权限码 content:sensitive:list/add/edit/delete（仓库中不存在 system:config 码，禁止凭空引用）

**评论**

- 楼中楼：评论表加 root_id 列（顶层 0，回复=所属顶层 id）+ 索引 + 存量幂等回填 SQL；查询为顶层分页 + root_id 批量拉回复 + 批量用户映射 + 内存组树；回复带"回复 @昵称"（经 parentId 反查，不加冗余列）；每页顶层的回复全量返回
- 回复校验：父评论必须存在、同书、正常状态、未软删；级联软删：顶层删除时按 root_id 级联（修复"父删子留"）
- 点赞：comment_like 记录表（user_id+comment_id 唯一）+ 原子计数更新（不为负）；like 端点补登录校验（修复登录用户无限刷赞）
- 限流：评论创建与点赞用 USER 单一维度（现有限流组件仅支持单维度，不为此改框架）
- 治理：管理端评论分页（bookId/status/keyword 过滤）+ 隐藏/恢复（接线 status 死防字段）+ 软删；N+1 改批量用户查询；书详情 VO 加 commentCount
- commentCount 失效用新增的 evictDetail(bookId) 只清详情 key——禁止走通用失效方法（其会连清首页聚合整包，评论量将决定首页缓存命中率，伤及两级缓存门面指标）

**通知与事件层**

- 事件类型：CHAPTER_AUDIT_FLAGGED / AUTHOR_AUDIT_PASSED / AUTHOR_AUDIT_REJECTED / COMMENT_REPLIED；payload 统一携带 operatorId/operatorNickname（异步消费线程禁止读 SecurityContext）
- 通知矩阵：FLAGGED→ADMIN+OPERATOR 全员（排除操作人）；AUTHOR_AUDIT_*→ADMIN 全员（排除操作人）；COMMENT_REPLIED→父评论作者（操作人与收件人天然不同人）
- 发布器：删除 rv.mq.enabled 双模式开关，单一 FallbackEventPublisher——RabbitMQ 优先、AmqpException 降级进程内事件、失败冷却窗口 30s；配置 connection-timeout: 1s（覆盖建连阶段；broker 假死受 channel RPC 超时约束，已知边界）；publisher-returns + template.mandatory（正确键为 spring.rabbitmq.template.mandatory）让未路由消息打 ERROR 日志——returns 是事后可见非事前兜底
- RabbitMQ 拓扑：移除书籍审核两个旧绑定；删除无发布方无消费者的 BOOK_QUEUE 死拓扑（含死信路由）；新增 4 个精确绑定（不使用 event.# 通配——避免高频阅读事件污染通知队列）
- 消费幂等：复用既有 msg_consume_log 唯一键表（废弃 Redis SETNX）；**幂等 INSERT 与通知写入必须同一事务**（防"日志已提交、通知失败→重投判重复跳过→通知永久丢失"的 fail-closed 事故）；仅限低频通知 Handler，禁用于 chapter_read 链路
- 监听器语义：通知监听器 `AFTER_COMMIT + fallbackExecution=true + @Async`（事务外发布→立即消费，防静默吞事件；现有发布点均已核实带事务）；统计监听器 `AFTER_COMMIT` 同步消费（不加 @Async）+ Handler 内 try-catch——修复"统计异常沿同步事件链回滚阅读进度保存"的现有耦合；统计聚合改 INSERT ... ON DUPLICATE KEY UPDATE（消除唯一键冲突抛错）

**权限**

- 幂等补丁机制：启动时按权限码查缺失才插、按（角色，权限）查缺失才绑定（老库种子整体跳过的兜底）
- 新增 10 个权限：content:chapter:review；content:comment:list/hide/delete；content:sensitive:list/add/edit/delete；menu:content:comments 与 menu:content:sensitive-words（MENU 码遵循既有 menu: 前缀惯例，缺 MENU 则侧边栏不出现）
- stats 看板接口权限为 hasAnyAuthority(stats:view, content:sensitive:list)（看板入口是 stats:view，仅用后者会使只有 stats:view 的角色看到页面但卡片 403）
- 另补敏感词演示种子与楼中楼评论种子

**Schema 变更**

- book_comment 加 root_id 列 + 索引 + 幂等回填 SQL（老回复 root_id=0 → 按 parent 链回填）
- 新表 comment_like（user_id+comment_id 唯一）、content_audit_log（biz_type: CHAPTER/AUTHOR/COMMENT；**biz_id——评论拒绝类固定为 0**，评论未入库无实体 id，非空列塞 null 会直接报错，可追溯靠 remark 前 100 字摘要 + operator_id；**action 值域固定**：FLAGGED / REVIEW_PASSED / REVIEW_REJECTED / PASS / REJECT / REJECTED / SYNC_REJECTED，看板聚合按此口径；operator_id 系统动作约定 0；from/to_status；remark）、content_sensitive_word（word 唯一、enabled）
- 机审自动通过不打历史（历史表只记异常与人工动作）

**API 契约**

- 管理端：PUT /api/admin/chapters/{id}/review；GET/POST/PUT/DELETE /api/admin/sensitive-words（POST 支持 words 批量导入）；GET /api/admin/comments；PUT /api/admin/comments/{id}/hide|restore；DELETE /api/admin/comments/{id}；GET /api/admin/audit-logs（权限 hasAnyAuthority(content:chapter:review, content:author:audit)）；GET /api/admin/content-security/stats（权限 hasAnyAuthority(stats:view, content:sensitive:list)）
- 门户：GET /api/portal/comments 返回楼中楼树（顶层分页 + 楼内回复 + replyCount，支持可选 chapterId 过滤）；POST 发表（机审→校验→落库→回复事件）；点赞/删除保持既有路径；GET/PUT /api/portal/notifications（分页/未读数/已读/全读）

**前端**

- web-admin：评论治理页（新）、敏感词库页（新）、看板内容安全卡片 + 菜单待复核徽标、章节管理复核弹窗（含命中词与历史抽屉）、书籍管理删除表单状态选择器（后端删字段后残留会静默失效）、**章节管理删除 form.status 初始化与编辑回填（同类死字段）**、路由登记新页面
- web-portal：书详情评论区重构（楼中楼渲染/回复按钮携带 parentId/加载更多分页）、顶部导航铃铛通知组件

## Testing Decisions

- **Seam 1（主 seam）：HTTP API**——全部用户故事的行为走管理端/门户 REST 接口验证：机审拦截→复核放行→章节立即可读（空值缓存双清）、采集命中整本失败、评论拒绝文案不含命中词、楼中楼展示与回复通知、点赞防重连点仅 +1、隐藏即时生效、权限 403、编辑在架书状态不被重置、**删除顶层评论后重拉列表子回复不再出现（级联软删）**
- **Seam 2：纯函数单元测试**，统一放 rv-server/src/test（仓库中唯一含 test 依赖的模块，其余模块不动 pom）：敏感词扫描器（命中/未命中/最长匹配/归一化/干扰符/空词库/误伤样例）、章节状态迁移矩阵、通知矩阵（收件人定位与操作人排除，操作人取自 payload）、消费幂等（唯一键冲突跳过）、评论组树（组树/回复校验）、事件绑定覆盖（每个事件 type 在 RabbitMQ 拓扑均有绑定）。**级联删与回填幂等不属于纯函数单测**（前者需断言数据访问层行为、后者是 SQL JOIN）：级联删移至 Seam 1 验证，回填幂等移至手工验证清单（连续执行两次回填 SQL，第二次受影响行数应为 0）
- 测试只断言外部行为，不断言实现细节
- Prior art：rv-server 已有 JUnit 5 + AssertJ 单测（JWT/BCrypt）
- 手工验证清单（9 组场景）见设计文档 §6；部署注意项（上线后主动清一次书籍详情旧缓存、回填 SQL 幂等验证）见设计文档 §5 Phase 7 与 §7 风险表

## Out of Scope

- 敏感词自动替换星号化
- 楼内回复分页（每页顶层的回复全量返回）
- WebSocket 实时推送（站内信为拉取式）
- 审核消息 outbox（MQ 事务回滚的幽灵事件容忍，已知取舍）
- 章节两级复核（机审已是第一道分级）
- 评论"已删除"占位展示
- deploy/ 目录与 docker-compose 改动（RabbitMQ 容器保持可选 profile，不带 profile 启动自动降级本地通道）
- 书籍审核流程（已决策取消，仅保留状态字段契约修复）

## Further Notes

- 决策与审查全程可追溯：设计文档 `docs/审核与内容安全改造设计.md`（含两轮逐文件核实审查 19+7 条意见的吸收记录）、审查回应 `docs/审核与内容安全改造设计-审查回应.md`、原始审查 `docs/审核与内容安全改造设计-审查意见.md`
- 实施顺序 Phase 1-7 已在设计文档 §5 定义（基座 → DFA/词库 → 章节机审+复核 → 评论链路 → 事件层 → 前端 → 单测/构建/验证/文档同步）；测试统一放 rv-server/src/test，6 个测试类
- 已知边界显式记录于设计文档 §7 风险表：connection-timeout 不覆盖 broker 假死；returns 事后可见非事前兜底；楼内回复不分页；删除语义变更（404）前端无依赖
- 项目品牌已统一为 BookHaven（README 已更名），模块名（rv-*）与包结构不变；设计文档标题/关联链接与 AGENTS.md 中的 ReadVerse 字样待 Phase 7 文档同步时一并更名

---

## 发布说明（本文件非 spec 正文）

本 spec 已生成完毕，发布到 GitHub Issues `Yang-y-y7/bookhaven` 时被拒绝：**403 Resource not accessible by integration**——GitHub 连接器（集成应用）未被授予该仓库的访问权限，需要人工处理，二选一：

1. **修复连接器授权**：在 GitHub → Settings → Applications → 授权的 WorkBuddy/GitHub 集成中，将 `Yang-y-y7/bookhaven` 加入可访问仓库列表（或改选 All repositories），然后由 AI 重新发布
2. **手动发布**：复制本文件正文（"发布说明"以上部分）到 GitHub Issues 新建页（https://github.com/Yang-y-y7/bookhaven/issues/new），标题用文档第一行，并创建/应用 label `ready-for-agent`
