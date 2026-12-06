# 《SPEC-热榜与热门阅读优化》评审结果

> 评审对象：`docs/热榜模块优化/SPEC-热榜与热门阅读优化.md`
> 评审基准：设计文档 rev5（`热榜与热门阅读优化设计.md`）、四轮审查结果与回应、仓库真实代码（文件:行号取证）。
> 评审日期：2026-12-06
> 评审方式：42 条 user stories 逐条对照设计决策与代码事实；Implementation/Testing Decisions 逐条对照 rev5 与仓库既有 seam；所有断言给出证据。

---

## 0. 总体结论

**SPEC 质量很高：来源版本引用准确、问题陈述与代码事实完全一致、42 条 story 对设计决策点的覆盖完整、Out of Scope 与设计 §2.2/§13 完全对齐、10a/10b 分阶段验收正确吸收了第四轮 N6。**

但存在 **2 处必须修正的缺陷**（S1 死代码分支张冠李戴——照做会产生真缺陷；S7 恒绿假测试混入自动化 seam）与 **2 处 SPEC/设计分歧需显式裁决**（S3 实时增量的 try 归属——SPEC 版本其实更符合设计自己的理由；S2 总榜取数遗漏两个过滤条件）。修正后即可按三阶段开工。

---

## 1. 核实矩阵：正确性确认

### 1.1 来源与追溯

| 声明 | 证据 | 结论 |
|---|---|---|
| 来源标注 rev5 | 设计文档头：`rev4 → 吸收第四轮 N6 → rev5` | ✅ |
| 四轮审查 14+3+2+1 项 | 与审查结果/回应文档一致 | ✅ |
| N6 已正确吸收：10a（Phase 1 回库）/ 10b（Phase 2 API）分属两阶段，§11 两步验收清单对应更新 | 设计文档 §8 第 10a/10b 条、§11 第 605/612 行 | ✅ SPEC 实施顺序与设计完全同步 |
| 反驳 5 处全部接受、方向层零返工 | 与审查历史一致 | ✅ |

### 1.2 Problem Statement（6 点 + 附带）——逐条与代码事实一致

| # | 声明 | 证据 | 结论 |
|---|---|---|---|
| 1 | ZINCRBY 当事实 + ZUNIONSTORE 5 分钟缓存 | `RankService.java:61-67,110-138` | ✅ |
| 2 | 降级口径跳变 | `RankService.java:94-103`、种子 1200+（`DataInitializer:386`） | ✅ |
| 3 | Redis 分支不过滤上下架 | `RankService.java:150,156-161` | ✅ |
| 4 | `stat_daily_book.read_count` 来自阅读进度保存 | `ChapterReadStatsHandler.java:35-42`（`PUT /portal/read-record` → CHAPTER_READ） | ✅ |
| 5 | 冷启动自相矛盾 | 种子只写 visit_count、无模拟点击 | ✅ |
| 6 | PV 污染「最近更新」 | `schema.sql:166` ON UPDATE + `BookService:134-136` | ✅ |
| 附带 | 40 天过期 / 临时 key 前缀不同 / 死代码 / 两接口无限流 | `RankService.java:67,124,166`、`PortalBookController.java:44,88` | ✅ |

### 1.3 User Stories（42 条）——覆盖完整，抽查落点真实

- Story 2 的「更多热门」入口**真实存在**：`web-portal/src/views/Home.vue:24`（`<router-link to="/books?sort=hot">更多热门</router-link>`）、`:44`（查看全部热门）、`BookList.vue:19`（「最多阅读」排序 chip）——首页热书（`visit_count desc limit 8`）与 `/books?sort=hot`（`visit_count desc` 分页，`BookService.portalPage:88-89`）同序，story 可验证 ✅。
- Story 13（非法/大写 type 回落总榜）、33（归一化同时驱动双 key）、34/35（API 断言优先 + 例外 javadoc）、37（连续两次启动）、38（schema-h2 + TABLES）、39（stale-batch 日志）、40（旧 key 一步清理）——分别对应 rev5 的归一化契约、N1 防线、§8.3、验收第 2 条、§8.1 硬性要求、§8 第 9 条、§9.4，**逐条有设计出处** ✅。
- Story 25（读不到半写榜）、22（重建物证）、24（漂移有界）、26（首日空榜是诚实结果）、27（日表增长规划）——对应 Lua 原子性、rev 双职责、§4.3 漂移声明、§6.4 DataInitializer 不改、B1 backlog ✅。

### 1.4 Implementation / Testing Decisions——与 rev5 逐条对照

DDL（逐字段一致）、先库后 Redis、`update_time` 压值、静默容错、三把 ZSet + 三把 rev、Lua 四步（版本校验→DEL+ZADD→裁剪→INCR）、fail-open、版本双职责、调度范式、wait=0 锁语义、lease/版本互补、启动自愈落点与 Redis 开关守卫、rev 信任判据 + 空结果兜底、可见性双重保证、归一化单一调用点、三把 key 实时增量 + 漂移声明 + 删 40 天过期、首页不动 + 不清 `rv:home`、限流、清理三族 key、配置说明——**均与 rev5 一致** ✅。

Phase 验收划分（Phase 1 = 2/6/10a；Phase 2 = 3/4/5/7/8/9 + 10b）与 rev5 §11 逐字一致 ✅。

Out of Scope 12 项与设计 §2.2 + §9.2 + §13（P7/B1–B4）+ deleted 注解 + 列定义约束 + 前端零改动**完全对齐**，无遗漏、无私货 ✅。

---

## 2. 必须修正的缺陷

### S1【事实错误·照做会产生真缺陷】死代码分支张冠李戴：不可达的是 `keys.isEmpty()`，不是 `days == 0`

**SPEC 原文**（清理与配置节）：「删除无调用方的 `topIds()` 与不可达的 `days == 0` 分支」。

**证据**：`RankService.java:110-138`——`days == 0` 分支是**非法 type 的归一化回落**（`"10d"` → `days=0` → `return TOTAL_KEY`），**可达且必须保留**（story 13、归一化契约、N1 测试 seam 全部依赖它）；真正不可达的是 `days` 非 0 路径里 `keys.remove(0)` 之后的 `keys.isEmpty()` 分支（`days` 恒为 7/30，remove 后剩 6/29 个）。设计文档 rev5 两处都写对了（§1.4 附带、§9.3「删 `keys.isEmpty()` 分支」），SPEC 转述时写错。

**后果**：实施者照 SPEC 删掉 `days == 0` 分支后，非法 type 请求会走到空列表的 `keys.remove(0)` 抛 `IndexOutOfBoundsException` → `/rankings?type=10d` 返回 500，**直接违反 story 13**，且纯函数 seam 的「非法值回落总榜」用例会当场抓住——但抓的方式是 S1 已经造成了返工。

**改法**：SPEC 改为「删除无调用方的 `topIds()` 与不可达的 `keys.isEmpty()` 分支（`days == 0` 的归一化回落必须保留）」。

### S7【恒绿假测试】「update_time 不被 PV 污染」被归入 Seam 1（HTTP API），该行为在 H2 上不可观察

**SPEC 原文**（Seam 1 清单）：「`update_time` 不被 PV 污染」。

**证据**：`rv-server/src/test/resources/schema-h2.sql:3` 明文「刻意避开 MySQL 专用语法（ENGINE / COLLATE / **ON UPDATE CURRENT_TIMESTAMP**）」——H2 测试库根本没有 `ON UPDATE` 语义，PV 自增**修不修** `update_time` 都不会变。在 H2 上断言「读 5 次详情后 update_time 不变」**恒绿**：修复前也绿。这恰恰违反 SPEC 自己立的「好测试的标准」（不断言实现细节、不产生假绿），也违背四轮审查反复强调的「防 catch 静默假绿」主题。

**设计文档的处理是对的**：rev5 §8 第 6 条是通用验收项（MySQL 运行时），§8.1 的 HTTP seam 行只列「降级可用」与「下架不出榜」，**未包含** update_time。

**改法**：SPEC Seam 1 清单删掉这一条，移入「手工验收」清单（MySQL 实例，对应设计 §8 第 6 条）。

---

## 3. SPEC 与设计文档的实质分歧（需显式裁决，建议按 SPEC 版本定）

### S3 实时增量的 try 归属：SPEC「三件事同一 try」与设计示例「recordClick 在 try 外」矛盾——且 SPEC 版本更符合设计自己的理由

**证据**：

- SPEC：「详情页 PV 在**同一个 try 块**内做三件事：visit_count 自增、日表 upsert、实时榜单增量。顺序必须先库后 Redis，否则产生『Redis 有、事实无』的脏增量。」
- 设计 rev5 §4.1 代码：`try { visit_count + upsert } catch (ignored)`，`rankService.recordClick(id)` 在 **try 之外**（设计文档 153 行）。

**分析**：设计的 §4.3 只论证了「先库后 Redis」的顺序，但顺序本身堵不住失败路径——若两条事实写**失败**（被 `catch (ignored)` 吞掉），`recordClick` 在 try 外**照常执行**，照样产生「Redis 有、事实无」的脏增量，恰好踩中 §4.3 自己警告的场景。而 SPEC 的「三件事同一 try」：任一事实写失败 → 跳过实时增量 → 脏增量被堵住。**SPEC 版本才是「先库后 Redis」理由的完整实现**，设计示例反而是不彻底的。

**改法（二选一，但必须两边一致）**：建议按 SPEC 版本定——设计 rev5 §4.1 把 `recordClick(id)` 移入 try 块（或在 §4.3 补一句「事实写失败时跳过实时增量」），并注明这是对示例的有意修正；若设计方坚持 try 外，则 SPEC 改回与设计一致，并在 §4.3 承认「事实写失败时的脏增量由下一轮重建追平」。行为差异极小（下次重建自愈），但 SPEC 是实施契约，不能两处各说各话。

### S2 总榜取数遗漏两个过滤条件

**SPEC 原文**：「取数：总榜按 `visit_count` 倒序且仅上架」。

**证据**：rev5 §6.3 的总榜查询是三个条件——`.eq(status, ON_SHELF)` + **`.eq(deleted, 0)`**（R9 防御对齐）+ **`.gt(visitCount, 0)`**。SPEC 只写了「仅上架」。

**后果**：缺 `.gt(visitCount, 0)` 会让 0 访问书以 score=0 进 ZSet，而 §7.3 的降级分支（有 `visit_count > 0`）会排除它们——**两条路径口径再次分叉**，正是本设计要消灭的 P3 类问题；缺 `.eq(deleted, 0)` 无功能影响（deleted 恒 0）但破坏 R9 的防御对齐。

**改法**：SPEC 补全为「总榜按 `visit_count` 倒序、仅上架、`visit_count > 0`、`deleted = 0`（防御对齐）」。

---

## 4. 轻微问题（措辞/精度，不阻塞）

| # | 问题 | 证据与改法 |
|---|---|---|
| S4 | Out of Scope 的 P7 描述「『最近更新』**目前**由评分驱动，改造前由 PV 驱动」时序含混——现状（改造前）是 PV 驱动，「评分驱动」是**本期修完 P6 后**的状态 | 改为「本期修 P6 后由评分驱动，现状由 PV 驱动，同样不符合产品语义」（与 rev5 §1.3/§10 对齐） |
| S5 | 「测试基座与纯函数测试目录**均已有 22 个先例**」——22 是仓库测试类总数（`rv-server/src/test`），不是每个 seam 各 22 个；HTTP seam 实为 11 个 `ApiTestBase` 派生类 + 1 基类，纯函数 seam 为 5 个（`CommentThreadTest`/`ChapterStatusFlowTest`/`SensitiveWordFilterTest`/`OrderNoFactoryTest`/`SignInBitmapCodecTest`） | 改为「仓库 22 个测试类全部位于 rv-server，两个 seam 各有多个先例」并给出真实计数 |
| S6 | Story 29（编辑在架书不改上架状态）是 T6 已交付的现状行为（`BookService.update` 不触碰 status），本 SPEC 不新增交付 | 建议标注「现状已满足，本 story 为回归保护」，避免实施者误以为要新增逻辑 |

---

## 5. 评审结论

1. **SPEC 主体可信**：来源版本、问题陈述、42 条 story、Out of Scope、阶段划分（10a/10b）全部与 rev5 及代码事实对齐；「Prior art」引用的三个纯函数先例真实存在。
2. **S1、S7 必须修正后才可开工**：S1 是会把归一化契约删掉的转述错误（有真缺陷风险）；S7 是违反 SPEC 自立标准的恒绿假测试。
3. **S3 建议采纳 SPEC 版本并回写设计文档**（三件事同一 try 堵住失败路径的脏增量），S2 补全两个过滤条件；S4~S6 随手改。
4. 评审不重复设计四轮已关闭的决策（rev 信任判据、Lua 原子性、锁互补、首页不绑定 Redis 等），SPEC 对这些的转述全部准确。
