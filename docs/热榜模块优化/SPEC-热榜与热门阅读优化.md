# Spec: 热榜与热门阅读优化（MySQL 权威事实 + Redis 可重建派生）

> 来源：`docs/热榜模块优化/热榜与热门阅读优化设计.md`（rev5）+ 四轮审查与回应（14 + 3 + 2 + 1 项）。
> 说明：本轮按用户要求只产出规格文档，不发布到 issue tracker。
> 范围：门户「热门阅读」（首页栏）+「阅读榜」（首页栏 + 榜单页）。

## Problem Statement

读者在门户看到的两块热度内容，底层是两套互不相干、且都不够可信的数据：

1. **「阅读榜」把 Redis 当成事实存。** 点击用 `ZINCRBY` 累加进 ZSet，Redis 丢盘或清库即永久少计数，无法从 MySQL 重建；为了算「7 日 / 30 日」，运行期还要对 N 个按天分 key 做 `ZUNIONSTORE` 再缓存 5 分钟，读路径既复杂又有分数滞后。
2. **Redis 一挂，同一个接口的分值就跳变。** 降级分支按 `visit_count` 排序，而 Redis 里是从 0 起算的点击量 —— 语义不同，用户看到的是「榜单数字突然变大」，不是「降级了」。
3. **榜上会出现不该出现的书。** Redis 分支只按 ID 取书、不过滤上下架，下架书/草稿书继续挂榜；而降级分支反而有过滤，两条路径行为不一致。
4. **日粒度点击事实根本不存在。** `stat_daily_book.read_count` 来自「阅读进度保存」，语义是阅读行为次数，不是详情页 PV。所以「近 7 天热度」在当前数据模型下物理上算不出来，只能靠 40 天过期的 Redis 日榜撑着。
5. **冷启动首页自相矛盾。** 种子数据只写 `visit_count`，从不写 Redis 榜单，于是首次上线「热门阅读」有 8 本、右边「阅读榜」显示「还没有阅读记录」。
6. **读详情会污染「最近更新」排序。** `content_book.update_time` 带 `ON UPDATE CURRENT_TIMESTAMP`，而 PV 自增是一次真实 UPDATE —— 每读一次详情，这本书就被推到「最近更新」最前。产品语义是「谁更新了内容谁在前」，实际效果是「谁被点得多谁在前」。

附带：日榜 key 40 天过期、旧聚合临时 key 前缀不同难以清理、`topIds()` 与一段不可达分支是死代码、两个热点读接口都没有限流。

## Solution

把边界重画一次：**MySQL 是唯一权威事实，Redis 只存可以整批丢弃重建的派生物。**

- 新增按日点击事实表，让 7 日 / 30 日榜有可重建的数据来源；
- 热榜改由定时任务从 MySQL 全量重算，用一条 Lua 脚本原子完成「替数 + TopK 裁剪 + 版本递增」，并用版本号丢弃过期扫描结果、用分布式锁保证多实例只有一个在执行；
- 读路径从「聚合并缓存」简化成「直读一个已经算好的 ZSet」，并且只有在「该榜确实成功重建过」时才信任 Redis 结果（否则回落 MySQL 的等价查询，两边口径一致）；
- 热门阅读的取数方式**不动**（继续查 MySQL），只修 `update_time` 被 PV 污染这一个缺陷，并补限流。

完成后判定标准只有一条：**删掉 Redis 全部相关 key，功能不降级、数据不丢失、读请求立刻返回完整榜单。**

## User Stories

**热门阅读（首页栏）**

1. As a reader, I want the home "热门阅读" grid to reflect real click popularity, so that what I see is what people are actually reading
2. As a reader, I want "更多热门" to page through the same ordering as the home grid, so that the front page and the list never contradict each other
3. As a reader, I want the default "最近更新" sort to stop being hijacked by frequently clicked books, so that newly updated books are actually discoverable
4. As a reader, I want the hot grid to keep rendering when the ranking cache is unavailable, so that the front page never breaks
5. As a reader, I want the hot grid to arrive in one cached response, so that the first screen is fast

**阅读榜**

6. As a reader, I want three tabs — 总榜 / 7 日 / 30 日 — so that I can look at different time windows
7. As a reader, I want "7 日榜" to really mean clicks in the last 7 days, so that the label is honest
8. As a reader, I want a book taken off shelf to disappear from the ranking immediately, so that I never click into an unavailable book
9. As a reader, I want rank numbers to be continuous with no gaps, so that the leaderboard reads correctly
10. As a reader, I want the leaderboard to survive a Redis flush without showing a single-book list, so that a cache incident never becomes a visible product accident
11. As a reader, I want the scores from cache and from database to mean the same thing, so that numbers never jump when the cache is down
12. As a reader, I want a leaderboard URL with `?type=7d` to open that exact tab, so that I can share a specific board
13. As a reader, I want an invalid or uppercase `type` to fall back to 总榜, so that a malformed link never breaks the page
14. As a reader, I want the leaderboard to still answer under heavy traffic, so that a hot page doesn't stall or get scraped to death

**事实与派生边界（平台维护者）**

15. As a platform maintainer, I want click facts persisted in MySQL, so that Redis can be dropped and rebuilt at any time
16. As a platform maintainer, I want daily click facts stored separately from reading-behavior counts, so that "PV" and "read" never pollute each other
17. As a platform maintainer, I want the total board to be driven by cumulative clicks and the window boards by range sums, so that each board's semantics matches its label
18. As a platform maintainer, I want rebuild to be idempotent, so that running it N times produces exactly the same leaderboard
19. As a platform maintainer, I want a stale scan result to be discarded, so that a slow rebuild can never overwrite a newer one
20. As a platform maintainer, I want only one instance rebuilding at a time, so that multiple app instances don't duplicate the scan
21. As a platform maintainer, I want a startup self-heal, so that a fresh or emptied deployment recovers without manual seeding
22. As a platform maintainer, I want the system to know "this board has been rebuilt", so that a fragment assembled from stray clicks is never trusted
23. As a platform maintainer, I want real-time increments between rebuilds, so that the "实时累计" copy stays honest
24. As a platform maintainer, I want the window-board drift bounded and documented, so that nobody is surprised by a few minutes of staleness
25. As a platform maintainer, I want readers to never observe a half-written board, so that rebuilds are invisible
26. As a platform maintainer, I want an empty 7-day board on day one to be treated as correct, so that honest empty data isn't "fixed" into fake data
27. As a platform maintainer, I want the daily fact table's growth planned, so that it doesn't grow forever unnoticed

**运营**

28. As an operator, I want unpublishing a book to remove it from rankings without waiting for a rebuild, so that moderation is immediate
29. As an operator, I want editing an on-shelf book to never change its shelf status, so that my edits can't accidentally unpublish it（**现状已满足**：书籍保存契约修复已交付，`update` 不触碰状态；本条为回归保护，本期不新增逻辑）
30. As an operator, I want rankings to stay purely data-driven with no manual pinning, so that the board can't be quietly bought

**可观测与验收**

31. As a developer, I want one HTTP seam to verify every reader-visible behavior, so that tests assert behavior rather than implementation
32. As a developer, I want a test that fails when the daily table isn't written, so that a swallowed exception cannot produce a false green
33. As a developer, I want a test asserting the same normalized type drives both the board key and its version key, so that a case mismatch can't silently disable caching
34. As a developer, I want the raw click count asserted through a public API where one exists, so that direct-database assertions stay minimal
35. As a developer, I want a documented reason whenever an assertion must read the database directly, so that the standards' exception clause is satisfied
36. As a developer, I want Redis-only paths verified manually with written preconditions, so that "can't automate" is explicit rather than forgotten
37. As a developer, I want two consecutive startups to succeed, so that the new DDL is genuinely idempotent
38. As a developer, I want the test schema and cleanup list updated, so that test cases don't pollute each other
39. As a developer, I want a stale-batch log line, so that version discarding is observable in production
40. As a developer, I want deprecated keys cleaned in one documented step, so that they don't linger forever

**契约与前端**

41. As a reader, I want no visual change to either module, so that an optimization doesn't turn into a redesign
42. As a frontend developer, I want the leaderboard item shape unchanged, so that I don't have to touch any page

## Implementation Decisions

**范围裁决**

- 只优化现有两块：首页「热门阅读」+「阅读榜」（首页栏与榜单页）。**不做**热 Feed、兴趣推荐、分类榜、日/周/月榜扩充、运营置顶或排除位、时间衰减、多因子加权。
- `/books?sort=hot` 已经提供按热度翻页的能力，热 Feed 形态无需新建模块。
- 本期不新增任何管理端接口，因此不新增权限码。

**事实 / 派生边界（判定标准）**

- 判定标准：删掉 Redis 全部相关 key，功能不降级、数据不丢失。改造前 `rv:rank:click:total` 不满足，改造后满足。
- 事实层：`content_book.visit_count`（累计 PV）、`stat_book_click_daily`（按日 PV，新增）、`content_book.status`（可见性）。
- 派生层：三把榜单 ZSet + 三把版本号 String，全部可丢弃。

**Schema 变更**

- 新增按日点击事实表（不复用 `stat_daily_book`，其 `read_count` 是阅读行为次数，混用会造成不可逆的语义污染）：

```sql
CREATE TABLE IF NOT EXISTS stat_book_click_daily (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stat_date DATE NOT NULL,
    book_id BIGINT NOT NULL,
    click_count INT NOT NULL DEFAULT 0,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stat_click (stat_date, book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
```

- 单索引同时服务 upsert 去重与区间聚合的前缀扫描，不再加索引。
- 保留窗口只需 30 天（最长区间跨度），总榜走 `visit_count` 不依赖此表。

**写入路径**

- 详情页 PV 在**同一个 `try` 块**内做三件事：`visit_count` 原子自增、日表 upsert（`ON DUPLICATE KEY UPDATE click_count = click_count + 1`）、实时榜单增量。顺序必须是**先库后 Redis**。
  - 为什么三件事要在同一 try 内：只讲顺序堵不住失败路径 —— 若两条事实写抛异常被吞掉、实时增量仍在 try 外执行，照样产生「Redis 有、事实无」的脏增量。把增量放在同一条 try 的成功路径上，事实写失败即跳过实时写，脏增量才真正被堵住。（设计文档 §4.1 的示例原本把 `recordClick` 放在 try 外，本 SPEC 定为 try 内，设计文档已同步修正；`recordClick` 自身对 Redis 异常另有内部 catch，放入 try 不会改变它的容错行为。）
- `visit_count` 自增语句必须**显式把 `update_time` 写回原值**，压住 DDL 的 `ON UPDATE CURRENT_TIMESTAMP`。这是修「读详情污染最近更新排序」的唯一手段，不改列定义（受「只加列/加表」规范约束）。
- 计数失败一律静默：弱一致指标不得阻塞阅读主流程。

**派生层与原子写**

- Key：`rv:rank:book:all` / `:7d` / `:30d`（ZSet，member=bookId，score=点击量），配套 `rv:rank:book:rev:{type}`（String，版本号，24h TTL）。
- 重建写入必须由一条 Lua 脚本原子完成三步，顺序不可拆：**版本校验 → `DEL` 后批量 `ZADD` 替数 → `ZREMRANGEBYRANK` 裁剪 TopK → `INCR` 版本**。
  - 「替数」而非 `ZINCRBY`：分数来自事实重算的绝对值，重放幂等；累加语义在重试/重建时翻倍。
  - `DEL` 而非逐条覆盖：「上次在榜、这次掉出 TopK」的书不会被 `ZADD` 命中，旧分会残留，`DEL` 是让「缺失即消失」的唯一简单做法；脚本原子执行，外部读不到空窗。
  - 版本校验必须在脚本内完成比对（Java 侧 read-then-write 是 TOCTOU）；版本不符整批丢弃且不写任何字节；版本 key 缺失时 fail-open（否则清库后任何重建都被拒，榜单永久为空）。
- 版本号双职责：重建时丢弃过期批次；读时作为「该榜可信」的物证。两者共用同一个事实，不是两个机制。

**重建任务**

- 调度沿用仓库既有范式：`@ConditionalOnProperty(rv.scheduler.enabled)` 的 Job + 配置化 cron（默认 10 分钟）。
- 单实例执行：`DistributedLock` 用 `wait=0` 不等待，拿不到锁抛出的业务异常由调用方捕获并翻译成「跳过本次」，不改锁接口契约。
- `lease` 与版本号是互补的两道防线：lease 防持有方宕机死锁；指定 lease 后不启用自动续期，扫描超时导致锁提前释放时，由版本号拦住第二个实例的写入。
- 启动自愈放在服务层（**不放**带调度开关的 Job）：它的语义是「应用一启动就要有一次」，与「是否启用本地 cron」正交；外部调度平台接管时不应连带失效。方法内先判 Redis 开关，无 Redis 直接返回。
- 取数：总榜按 `visit_count` 倒序，且**四个条件齐全** —— 仅上架、`deleted = 0`（防御对齐）、`visit_count > 0`、`LIMIT topK`。7d/30d 按日表区间 `SUM` 分组并 `JOIN` 上架条件（让下架书根本不进 ZSet）。
  - `visit_count > 0` 不能省：0 访问书若以 score=0 进 ZSet，而降级分支（同样带 `visit_count > 0`）排除它们，两条路径口径会重新分叉 —— 正是本设计要消灭的那类问题。
  - `deleted = 0` 无功能影响（该列恒 0，无逻辑删除注解），但必须与 7d/30d 的 `b.deleted = 0` 对齐，否则读文档的人会怀疑漏写。

**读路径**

- 删掉运行期 `ZUNIONSTORE`、临时 key 与 5 分钟聚合缓存；读路径变成单次 `ZREVRANGE`。
- 信任 Redis 的条件是**版本 key 存在**，不是「结果非空」：有数据但无版本 ⇔ 这份榜不是重建产物 ⇔ 实时增量零星拼出来的，不可信。
- 兜底仍保留「版本在但结果为空」时落库，覆盖榜 key 被单独删除的残窗。
- 可见性双重保证：写侧 SQL 已过滤上架；读侧取到书后**再过滤一次** `status`，兜住「构建后被下架、还没到下一轮重建」的空窗，且名次只在真正加入结果时自增，不产生空洞。
- 降级查询必须与 Redis 同口径：总榜累计、7d/30d 区间 `SUM`。改造后两条路径的分数语义一致，跳变消失。
- 归一化只允许一个调用点：榜单 key 与版本 key 必须由同一个归一化结果派生，用原始入参拼版本 key 会让大小写/非法值请求永久走库且不报错、不打日志。
- 实时增量三把 key 全写；`7d` 因 ZSet 只加不减会单调漂移，漂移上界 = 一个重建周期，由重建归位；旧实现里日榜 key 的 40 天过期逻辑随旧 key 一并删除。

**热门阅读（不改取数）**

- `home()` 继续查 MySQL（`visit_count` 倒序取 8），不改为读 Redis 派生物。理由：首页当前不依赖 Redis，改读会让首页可用性绑定缓存；两端口径一致性已由同一个 `visit_count` 事实保证，剩余差异只有一个重建周期，UI 上不可感知。
- 本期只做两件事：修 `update_time` 污染、补限流。
- PV 自增与榜单变化**不清首页整包缓存**，靠 60 秒 TTL 自然过期；否则每读一本书就打穿一次首页缓存。

**限流**

- 榜单接口补 IP 维度限流；首页接口同维度补一条（成本为零，符合「门户核心读接口默认接入」的规范要求）。

**清理与配置**

- 上线一次性清理：旧总榜、旧日榜、以及 `ZUNIONSTORE` 产生的两族聚合临时 key（前缀与点击 key 不同，最易漏）。
- 新配置项默认值内嵌在注解占位符里，两份 yml 都可选覆盖，不存在必须双份同步的要求。
- 删除无调用方的 `topIds()` 与不可达的 `keys.isEmpty()` 分支（`days` 恒为 7/30，`remove(0)` 后还剩 6/29 个）。**`days == 0` 的归一化回落必须保留** —— 它承载「非法 type 回落到总榜」的契约（story 13），删掉它 `/rankings?type=10d` 会在空列表上 `remove(0)` 抛越界异常返回 500。

**实施顺序（三阶段，每阶段独立验收）**

1. **事实层**：建表（生产 schema、测试 schema、测试基类清表清单三处同步）+ 写入接入 + `update_time` 压值。验收第 2/6/10a 条。
2. **派生层**：Lua 脚本 + 重建服务 + 任务 + 启动自愈 + 读路径重写（含降级分支补 7d/30d 区间聚合）。验收第 3/4/5/7/8/9 + 10b 条。
3. **收尾**：限流补齐 + 死代码清理 + 旧 key 清理 + 文档同步。

## Testing Decisions

**好测试的标准**：只断言外部行为（HTTP 状态、响应体字段、可观察的事实表状态），不断言私有方法或内部实现细节。唯一例外由规范明确许可（见下）。

**Seam 1（主 seam）：HTTP API。** 复用仓库现有测试基座（真实 Spring 上下文 + H2 + MockMvc + 每例清库）。所有读者可见行为走这里：

- 日表累加（**10a**：Phase 1 用回库断言「只有一行且 `click_count=10`」，因为此时降级分支还没有 type 分支，无公开可观察面）
- 日表累加（**10b**：Phase 2 落地后同一场景改走 `/rankings?type=7d`，断言 `score=10.0`。此时该接口走降级分支直查日表区间聚合，顺带把降级 SQL 一起验了；10a 的累加部分退役，只保留唯一键行数回库）
- 下架即出榜（不触发重建）
- `type` 归一化（非法值/大写回落总榜）
- Redis 不可用时接口仍返回完整榜单（测试 profile 通过显式开关关闭 Redis，走降级分支）

> `update_time` 不被 PV 污染**不在**这一层验证：测试库刻意避开了 `ON UPDATE CURRENT_TIMESTAMP`（H2 无法执行），该行为在 H2 上根本不发生，断言恒绿 —— 修复前也绿。它属于手工验收（见下）。这是「假绿」的第二种形态：不是被 `catch` 吞掉，而是测试库没有那个语义。

**Seam 2（次 seam）：纯函数单测。** 统一放在仓库唯一含测试依赖的模块下，只覆盖 HTTP 观察不到的三处：

- 区间起点计算（7 日 → today-6，30 日 → today-29）
- 名次编排：跨过下架/缺失 ID 时名次连续、无空洞
- **归一化结果同时驱动榜单 key 与版本 key**（用大写 `type` 断言两把 key 指向同一榜）—— 这是「判据与被判对象错位」这类缺陷唯一的自动化防线

**为什么只有两个 seam**：两者都是仓库既有 seam，不新建模块级测试基建。仓库全部测试（21 个测试类 + 1 个基类）都在同一个模块下，两个 seam 各有多个先例：HTTP seam = 11 个测试基类派生类；纯函数 seam = 5 个（评论组树、章节状态迁移、敏感词扫描、订单号工厂、签到位图编解码）。

**例外条款**：「唯一键只有一行」无法从任何公开接口观察（聚合值区分不了「一行 10 次」与「十行各 1 次」），允许只读回库核对，但必须在测试类 javadoc 写明「为什么行为断言区分不出来」—— 这正是规范举例的场景。

**为什么 Redis / Lua 分支只能手工验**：测试 profile 显式关闭 Redis（不是连接失败），启动自愈守卫也判这个开关 —— 守卫在则单测空转，守卫不在则去连一个不存在的实例。「拿不到锁」只在真实 `tryLock` 超时路径产生，本地降级锁是阻塞等待而非抛异常。这个成本是设计约束的必然结果，用真实例换确定性。

**手工验收（Redis / Lua 分支 + MySQL 语义）**：需要真实例。前置：起 MySQL + Redis + RabbitMQ，两个开关都开，把重建 cron 临时调小。

- 运行中清空 Redis 后不出现残缺榜（立刻返回库里的完整榜单，下一轮重建后恢复缓存路径）
- 并发重建不产生脏结果（版本号单调递增，`ZCARD` 稳定）
- 手工改动版本号后，重建日志出现「stale batch discarded」，榜单保持上一轮结果
- 停 Redis 时接口 200，分值来自区间聚合
- **读 5 次详情后 `update_time` 不变、`visit_count` +5**（`ON UPDATE` 只在真实 MySQL 上存在，H2 无法验证）
- 连续启动两次零 SQL 错误

**Prior art**：HTTP 集成测试参考仓库现有 `ApiTestBase` 派生类；纯函数测试参考评论组树、签到位图编解码、订单号工厂的写法。

## Out of Scope

- 热 Feed / 无限下拉 / 游标分页（产品无入口，`/books?sort=hot` 已覆盖）
- 兴趣推荐与用户画像
- 分类榜、日榜/周榜/月榜扩充
- 运营置顶位与排除位
- 时间衰减、多因子加权（点击 + 读完率 + 评分）
- 日表历史清理任务（列为 backlog，行数 = 书数 × 天，当前量级无压力）
- 增量重算（只重算当日有变更的书）
- 把 PV 的两条事实写收进一个事务（读热点路径加事务，代价大于弱一致收益）
- 管理端手动触发重建
- 修复 `update_time` 推进语义漂移（现状由 PV 驱动，本期修 P6 后由评分驱动 —— 两者都不符合「内容变更才推进」的产品语义；修它需先给采集侧元数据刷新加变化判断，属另一改动面）
- 给 `content_book.deleted` 补逻辑删除注解（内容域全局议题）
- 修改已有列定义（含 `ON UPDATE` 属性）
- 前端任何改动

## Further Notes

- **四轮审查全部关闭**，决策可完整追溯：设计文档（rev5）、审查回应（四轮逐条核实）。我方共反驳 5 处（降级残缺榜方案、`@Async` 后果、验收触发通道、`update_time` 修复前提、javadoc 例外范围），审查方全部接受；方向层（事实/派生分层、Lua 原子重建、版本丢弃、锁互补、首页不绑定 Redis）四轮零返工。
- **两处刻意保留的「不彻底」**，均有明确理由而非遗漏：① 保留实时 `ZINCRBY` 而非纯定时重建，否则「实时累计」的文案会说谎，代价是重建瞬间可能丢一次增量、由下轮重建追平；② 热门阅读不合并到 Redis 派生物，否则首页可用性绑定缓存。
- **已知边界**（设计文档风险表与非目标均有记录）：`7d` key 单向漂移上界 = 一个重建周期；版本 key 幸存而榜 key 被单独删除/驱逐时仍有 ≤ 1 周期的残缺窗口（显式接受，探测它等于把已被否决的阈值判据请回来）；PV 两条事实写的崩溃窗口会让日表永久少一次点击；冷启动首日 7d/30d 为空是诚实结果，不是缺陷。
- **一处验收口径的时序约束**：累加语义的「公开可观察面」由 Phase 2 产出，所以 `10a`（回库）与 `10b`（API）分属两个阶段，不可把 `10b` 提前 —— 提前它必红，且红的不是代码缺陷。
