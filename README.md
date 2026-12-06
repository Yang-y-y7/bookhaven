# BookHaven 书港 · 全栈阅读社区

> 从 0 到 1 构建的全栈阅读社区：**Spring Boot 3 + Vue 3 + MySQL + Redis**。
> 把「两级缓存、布隆过滤器、令牌桶限流、分布式锁、积分一致性与幂等、权益付费墙、书源同步状态机、DFA 内容机审、可整批重建的热榜」这些后端高频面试题，落成真实可运行的业务代码。
> 双端共用一套「书评版」设计系统：米白报纸、暖黑油墨、砖红是唯一的信号色。

![管理后台](docs/screenshots/admin-dashboard.png)

**在线演示（Docker Desktop）**

- 管理后台：<http://localhost:8081>（`admin / Admin@123`）
- 读者门户：<http://localhost:8082>（`reader / Reader@123`）
- 后端 Swagger：<http://localhost:18080/swagger-ui.html>

---

## ✨ 技术亮点

| # | 亮点 | 方案 | 关键细节 / 实测 |
|---|---|---|---|
| 1 | **两级缓存** | Caffeine L1 + Redis L2，Cache-Aside | 章节详情 L1 60s / L2 30min±随机抖动；更新后删 L2 再删 L1，延迟双删；含空值缓存 |
| 2 | **布隆过滤器防穿透** | Redis Bitmap 自实现（MD5 四路哈希） | 启动预热 + 每日重建 + 失效 fail-open 兜底，Redis 清空时不误杀请求 |
| 3 | **注解式限流** | `@RateLimit` + Redis Lua 令牌桶 | 支持 IP / USER / GLOBAL 三维度；书详情 200 req/s、章节 120 req/s，签到 3 次/分、兑换 5 次/分（USER）；实测 400 并发：144 个 200 + 256 个 429 |
| 4 | **JWT 双 Token + RBAC** | JJWT 0.12，Access 30min / Refresh 7d | Token 白名单存 Redis，登出即失效；`@PreAuthorize` 按钮级鉴权 + 后端动态菜单 |
| 5 | **积分一致性** | 流水为事实源 + SQL 原子扣减 + 幂等键 | 单条 `balance = balance + delta`（扣减带 `balance >= \|delta\|`）在行锁上排队，**不做 CAS 重试**；兑换 `idempotencyKey` 必填，`uk_order_idem` 仲裁 + 同键死锁整事务重试；权益同目标复购转续期叠加；对账一条聚合 SQL，差异可一键修正 |
| 6 | **书源同步状态机** | 幂等 upsert + 失败重试/重放 | `PENDING → RUNNING → SUCCESS/FAILED`；唯一键防重，全量同步重复 3 次不产生脏数据 |
| 7 | **事件总线自动降级** | 统一 `DomainEvent` + 单一 `FallbackEventPublisher` | RabbitMQ 主通道，`AmqpException` 时自动降级进程内事件（30s 冷却后探测恢复），业务代码零感知；消费端 `eventId` 唯一键幂等 |
| 8 | **分布式锁** | Redisson | 评分聚合、榜单重建等并发敏感写操作串行化；重建用 `wait=0` 抢锁，抢不到视为「其他实例在跑」直接跳过 |
| 9 | **热榜可整批重建** | MySQL 存事实，Redis 只存派生物 | 详情页落 `stat_book_click_daily` 日点击事实；三榜（all / 7d / 30d）由重建服务用一条 Lua 脚本「版本校验 → DEL 替数 → TopK 裁剪 → INCR 版本」原子替换；读侧只信任版本 key 存在，否则同口径回落库查询 |
| 10 | **内容安全流水线** | DFA 敏感词（最长匹配 + 归一化 + 干扰符跳过） | 章节命中转待复核、评论命中直接拒绝（文案不回显命中词）、采集整书前置扫描；词库热更新；审核历史只记异常与人工动作 |
| 11 | **付费墙不被缓存旁路** | 缓存命中后仍做权益鉴权 | `canReadVip(bookId, chapterId)` 让 L1/L2 命中与 DB 回源共用同一谓词；无权益抛 `60001`，阅读页就地弹解锁面板（单章 / 整书），解锁后原地重载正文 |
| 12 | **双端统一设计系统** | 「书评版」报纸视觉，token 化落地 | 双端 `style.css` 共用 OKLCH 双色式令牌：砖红唯一信号色、全站直角、发丝线/重墨线标尺、三轨字体；门户另有夜版报纸色式与阅读器三档纸面 |

---

## 🏗️ 架构总览

```mermaid
flowchart LR
    subgraph Clients
        A[读者门户 Vue3 :8082]
        B[管理后台 Vue3 :8081]
    end
    subgraph Backend[Spring Boot 3 :18080]
        C[JWT 认证过滤器] --> D[RBAC 鉴权]
        D --> E["@RateLimit 限流 Lua 令牌桶"]
        E --> F{布隆过滤器}
        F -->|不存在| G[返回空值缓存]
        F -->|可能存在| H[Caffeine L1 60s]
        H -->|miss| I[Redis L2 30min]
        I -->|miss| J[(MySQL 8)]
        J -.->|日点击事实整批重算| R[榜单重建]
        R -.->|Lua 原子替数 + 版本递增| I
        K[业务 Service] -->|DomainEvent| L[FallbackEventPublisher]
        L -->|MQ 可用| N[RabbitMQ]
        L -->|AmqpException 降级| M[本地事件总线]
        M & N --> O[阅读日统计 / 审核通知 / 评论回复]
    end
    A & B -->|/api 反代| C
```

---

## 🧱 技术栈

| 层 | 选型 |
|---|---|
| 后端 | JDK 17、Spring Boot 3.5.16、Spring Security 6、MyBatis-Plus 3.5.18 |
| 认证 | JJWT 0.12.6，Access 30min + Refresh 7d，Redis Token 白名单 |
| 缓存 | Caffeine 3.2（L1）+ Redis 7（L2） |
| 锁 / 布隆 | Redisson 3.52 + Redis Bitmap 自实现布隆 |
| 数据库 | MySQL 8.0，`schema.sql` 自动建表 + Java 种子数据 |
| 消息 | RabbitMQ 主通道 + 本地事件总线自动降级（`FallbackEventPublisher`，无模式开关） |
| 前端 | Vue 3.5、Vite 5.4、TypeScript、Element Plus 2.9、Pinia、ECharts |
| 设计系统 | 「书评版」The Broadsheet：OKLCH 色彩令牌 + 三轨字体，双端 `style.css` 同源 |
| 文档 / 质量 | SpringDoc OpenAPI 2.8、JUnit 5、AssertJ、MockMvc + H2 集成测试、Playwright 验收、GitHub Actions CI |

---

## 📦 模块结构

```text
bookhaven/
├── rv-common        # R<T> / PageResult / ErrorCode / BizException
├── rv-framework     # JWT / RBAC / 两级缓存 / 布隆 / 限流 / Redisson 锁 / MQ 事件
├── rv-system        # 用户、角色、权限、菜单、通知分发、事件消费幂等
├── rv-content       # 作者/分类/书籍/章节/阅读/评分/评论/排行/积分/权益/统计/内容安全
├── rv-crawl         # 书源适配器、同步任务状态机、重试/重放、作业日志、调度
├── rv-server        # 启动模块、schema.sql、种子数据、文件上传、OpenAPI
├── web-admin        # 管理后台（Vue 3 + Element Plus）
├── web-portal       # 读者门户（Vue 3 + Element Plus）
├── deploy           # docker-compose + MySQL 初始化脚本
├── docs             # 实施计划、验证记录、编码标准、截图
└── tools/e2e        # Playwright 验收脚本（不参与构建）
```

---

## 🚀 快速启动（Docker Desktop，推荐）

无需本机安装 JDK / Maven / MySQL / Redis / Node，镜像内已全部包含。

```powershell
git clone https://github.com/Yang-y-y7/bookhaven.git
cd bookhaven
powershell -ExecutionPolicy Bypass -File .\scripts\docker-start.ps1
```

首次启动自动构建 5 个容器（MySQL、Redis、后端、管理端 Nginx、门户 Nginx）并等待健康检查；日常启动同一条命令不重复构建，改代码后加 `-Build` 显式重建。

| 端 | 地址 | 账号 |
|---|---|---|
| 管理后台 | http://localhost:8081 | `admin / Admin@123`、`operator / Operator@123` |
| 读者门户 | http://localhost:8082 | `reader / Reader@123` |
| 后端 API | http://localhost:18080 | Swagger：`/swagger-ui.html` |

```powershell
# 停止（保留数据）
powershell -ExecutionPolicy Bypass -File .\scripts\docker-stop.ps1

# 手动 Compose
docker compose -f deploy/docker-compose.yml up -d --build
docker compose -f deploy/docker-compose.yml ps   # 5 个服务均应为 healthy
```

<details>
<summary><b>端口映射、RabbitMQ 可选启用与无 Docker 本地启动</b>（点击展开）</summary>

**端口映射**

| 服务 | 宿主机端口 | 容器内端口 |
|---|---:|---:|
| MySQL | 13306 | 3306 |
| Redis | 6380 | 6379 |
| Backend | 18080 | 8080 |
| web-admin | 8081 | 80 |
| web-portal | 8082 | 80 |
| RabbitMQ（可选） | 5673 / 15673 | 5672 / 15672 |

**启用 RabbitMQ 演示真实 broker**

```powershell
docker compose -f deploy/docker-compose.yml --profile mq up -d rabbitmq
docker compose -f deploy/docker-compose.yml up -d --force-recreate backend
```

无需改任何开关：后端优先投递 MQ，Broker 不可用时自动降级本地事件总线（30s 冷却窗口，恢复后自动切回）。

管理台：<http://localhost:15673>（`rv / rv123456`）。

**无 Docker 时**：见 [docs/local-start.md](docs/local-start.md)。宿主机构建：`mvn -B -DskipTests package`，前端 `cd web-admin && npm run build`。

</details>

---

## 🔑 关键设计详解

### JWT + RBAC

- JWT 只放 `userId / username / jti`；登录态（角色 + 权限）存 Redis `rv:auth:token:{jti}`，登出即失效，Refresh Token 7 天续期。
- `@PreAuthorize("hasAuthority('content:book:edit')")` 接口级鉴权，前端按权限码控制按钮显隐；侧边栏由 `/api/admin/menus` 动态下发。

### 二级缓存 + 布隆 + 限流

- 章节详情读链路：Caffeine L1（60s）→ Redis L2（30min ± 随机）→ MySQL；写后删 L2、删 L1 并延迟双删。
- 布隆过滤器基于 Redis Bitmap + MD5 四路哈希，启动预热全量章节；Redis 不可用时 fail-open，宁可穿透不误杀。
- 实测 400 并发章节请求：**144 个 200 + 256 个 429**；冷读 `cached=false`，二次读 `cached=true`（`docs/verification.md`）。

### 热榜：事实在 MySQL，榜单是可整批重建的派生物

- **两套事实、边界清楚**：`content_book.visit_count` 是累计访问量（总榜分数）；`stat_book_click_daily(stat_date, book_id, click_count)` 是按日点击事实（7 日 / 30 日窗口榜分数，`ON DUPLICATE KEY UPDATE` 原子累加）。两者与 `stat_daily_book.read_count`（保存阅读进度触发的阅读行为）语义正交，不混用。
- **详情页一次写三条**：`visit_count = visit_count + 1, update_time = update_time`（显式压住 `ON UPDATE`，读详情不推进「最近更新」排序）→ 日表 upsert → 榜单增量。三条同一个 try，失败只留 debug 日志，不阻塞阅读主流程；增量放在事实写成功之后，避免出现「Redis 有、事实无」的脏增量。
- **原子重建**：三把 ZSet `rv:rank:book:{all|7d|30d}` + 三把版本 key（TTL 24h）。一条 Lua 脚本完成「版本校验 → `DEL` 后批量 `ZADD` 替数 → `ZREMRANGEBYRANK` 裁剪 TopK 200 → `INCR` 版本」。用 `DEL` 而不是逐条覆盖，是因为掉出 TopK 的旧成员不会被 `ZADD` 命中、会残留脏分。
- **防覆盖**：期望版本在**扫描前**读取。扫描期间若另一实例完成重建并递增版本，本批旧版本会被 Lua 整批丢弃；反过来「扫描后再读版本」会让过期快照必然通过校验、覆盖新榜。
- **读侧判据是「版本 key 存在」**，不是「结果非空」：只有实时增量、从未重建过的 ZSet 一律不信任，直接回落库查询。降级路径与重建共用同一个窗口起点函数、同一条聚合 SQL、同一个名次编排纯函数，口径不靠两处复制维持。
- **调度**：启动自愈（`ApplicationReadyEvent`，异步，不受调度开关影响）+ 定时 Job（默认 `0 */10 * * * ?`，`rv.scheduler.enabled=true` 才启用；接外部调度平台时由平台触发）；重建以 `rank:rebuild` 锁串行（`wait=0`、lease 300s、不自动续期），抢不到即跳过，扫描超时由版本号兜住晚到的写入。
- **重建间隔内的实时性**：`recordClick` 对三把 ZSet `ZINCRBY 1`，它只是增量视图，丢了不影响正确性；跨天与窗口的单向漂移上界是一个重建周期，由下一轮替数归位。
- **口径单点**：`normalize(type)` 是全仓唯一解释榜单类型的地方——榜单 key、版本 key、限流分桶都由它派生，`type=ALL`、`" 7d"` 这类变体不会各自成 key 或成桶；窗口含今天在内共 N 天（7 日 = 今天减 6，30 日 = 今天减 29）。
- **上线收尾**：`scripts/cleanup-legacy-rank-keys.sh` 一次性清理改造前的 `rv:rank:click:*`、`rv:rank:7d|30d:{date}` 旧 key（密码必须显式传入，不内置默认值）。

### 异步事件与审核通知

- 统一事件体 `DomainEvent(eventId, type, bizId, occurredAt, payload)`；事件类型收敛在 `EventTypes`，绑定覆盖由测试保证。
- 发布端 `FallbackEventPublisher`：RabbitMQ 优先，抛 `AmqpException` 时降级进程内事件并冷却 30s，业务代码不感知传输方式。
- 消费端：通知类 `AFTER_COMMIT + @Async`（事务提交后才消费，回滚不产生通知）；统计类 `AFTER_COMMIT` 同步 + 内部 try-catch（统计失败不回滚业务事务）。
- 幂等：`msg_consume_log(event_id, consumer)` 唯一键与通知写入同事务，MQ 重投不会重复发通知。
- 链路：章节机审命中 → 复核人通知；作者审核 → 管理员通知；评论回复 → 父评论作者站内信；章节阅读 → 书/平台日统计。

### 内容安全流水线

- 统一扫描点 `SensitiveWordService.scan`：DFA 最长匹配、大小写/全角归一化、干扰符（`·.*-` 与空格）跳过；词库增删改后整体重建（volatile 原子替换），空词库全通过。
- 章节三路径（新增 / 编辑 / 发布）统一机审：未命中直接发布，命中落 `PENDING_REVIEW`（正常分支不抛异常，避免事务回滚吞掉拦截）；放行只认复核端点，编辑不会改变待复核状态。
- 评论与书籍元数据命中直接拒绝 `SENSITIVE_WORD_HIT`，文案通用化、不回显命中词；采集走两阶段前置，整书文本先扫后写，命中整本拒绝、不碰库。
- 审核历史 `content_audit_log` 只记异常与人工动作；管理端提供审核历史、评论治理、敏感词库与内容安全看板。

### 书源同步状态机

- 内置 `MockSourceAdapter`（10 本示例书、50 章），**不访问真实站点**。
- 唯一键幂等：`crawl_book_map(source_id, external_book_id)`、`content_chapter(book_id, chapter_no)`。
- 任务状态 `PENDING → RUNNING → SUCCESS/FAILED`，管理端一键重放；全量任务重复执行 3 次零脏数据，每次执行写 `sys_job_log`。

### 积分一致性与权益闭环

- `reader_points_account` + `reader_points_log`，**流水是事实来源**；变更走单条原子条件更新（`balance = balance + delta`，扣减带 `balance >= |delta|`），并发在行锁上排队，**不做 CAS 重试**——RR 快照下「重读 version 再重试」读到的永远是本事务首个查询的快照，重试必然失败（实测 100 路并发 93 路以「账户繁忙」失败）。
- 签到：`(user_id, sign_date)` 唯一键防重，Redis Bitmap 只做月视图读加速（`BITFIELD GET` 一次取整月；位图与库不一致时回源回填，脏缓存删键，不返回幽灵已签日）。
- 兑换：`idempotencyKey` 必填，`uk_order_idem(user_id, idempotency_key)` 作并发仲裁点，撞键方 `SELECT ... FOR UPDATE` 回查 winner；同键并发死锁（S→X 锁升级）走整事务重试。库存、扣分、订单、权益同一事务，扣库存走 `stock = stock - 1` 条件更新。
- 权益：`reader_entitlement` 按 `(user, targetType, targetId)` 唯一，重复购买转**续期叠加**（在原到期日上加 `rv.points.entitlement-days`，默认 7 天）；章节/整书券不传 `targetId` 直接 `40000`，不静默白扣积分。
- 对账：`POST /api/admin/points/reconcile` 用一条 `LEFT JOIN + GROUP BY + HAVING` 聚合 SQL 检出差异（原为逐用户 N+1），`/reconcile/fix` 按流水求和改写余额并留 `RECONCILE_FIX` 流水；每日 03:10 定时巡检（错开采集 03:30）**只检测告警、不自动修正**。

### 前端设计系统（书评版）

- 把 Hallmark 的 Newsprint（报纸书评版）主题翻译到中文语境，形成双端锁定的设计基准。双端 `style.css` 共用一套 OKLCH 令牌——报纸米白 `--color-paper`、暖黑油墨 `--color-ink`、发丝线 `--color-rule`、砖红 `--color-accent`；**砖红是唯一信号色**（链接、当前态、主按钮、榜单第一名），禁止第二强调色、渐变光晕与悬浮投影。
- 版式：全站圆角 0（状态胶囊 `999px` 为唯一例外）；区块之间 2px 重墨线、行之间 1px 发丝线；容器上限 1200px，宽屏只长留白；列表即版面——书单/章节/评论走行式列表而非卡片海；数字用 `tabular-nums` 粗体大号。
- 字体三轨：标题 Zilla Slab + 宋体，正文 Spectral + 宋体（`justify` + 段首缩进），操作文字 Libre Franklin + 黑体（无衬线）；拉丁三族经 Google Fonts `display=swap` 引入，加载失败整栈回落 Georgia/宋体，不打包中文 web font。
- Element Plus 走变量对齐：覆盖 `--el-color-primary / --el-border-radius-base / --el-font-family` 等，再对 `el-table`（表头重墨线）、`el-button`（直角/描边）、`el-dialog`（纸面板）、`el-pagination` 做报纸化覆盖，后台不出现默认蓝与圆角。
- 夜间档（仅门户）：`html[data-theme="night"]` 的「夜版报纸」色式，选择存 `localStorage: bh-theme`，`index.html` 内联脚本在首屏渲染前恢复主题，避免夜读用户先闪一屏白纸。
- 阅读器：`/read` 路由下报头与页脚整体不渲染，只剩正文纸面（栏宽 38em、17px / 行距 2.1 / 段首缩进 2em / 两端对齐）；纸面另有 纸张 / 护眼 / 夜间 三档，与全站夜间档互不干扰。
- 可达性与手感：`:focus-visible` 焦点环、`prefers-reduced-motion` 全局回退、动效只动 `opacity/transform`（0.15–0.2s）；浅色正文对比度 6.03:1、夜版 5.24:1（AA 正文达标）；危险操作确认框关闭自动聚焦（`src/utils/confirm.ts`），回车不会误触发删除。
- 口径统一：门户数字收敛到 `src/utils/format.ts`（≥1 万折「x.xw」，其余千分位）；商品 `configJson` 的 note 安全解析，脏数据不渲染 JSON 原文；后台看板 ECharts 用色由设计 token 换算成 rgb，不写死十六进制。

---

## 📡 主要接口

<details>
<summary><b>门户接口</b>（点击展开）</summary>

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/portal/home` | 首页聚合（整包 60s 缓存；IP 60 req/s） |
| GET | `/api/portal/books` | 书库分页/分类/排序 |
| GET | `/api/portal/books/{id}` | 书详情（限流） |
| GET | `/api/portal/books/{id}/chapters` | 目录 |
| GET | `/api/portal/books/{id}/cover` | 动态 SVG 封面 |
| GET | `/api/portal/chapters/{id}` | 章节正文（限流、缓存、VIP 校验） |
| GET | `/api/portal/rankings` | 总榜 / 7d / 30d（IP 100 req/s，`type` 归一化分桶；Redis 不可用回落库） |
| GET/POST/DELETE | `/api/portal/bookshelf` | 书架 |
| GET/PUT | `/api/portal/read-record` | 阅读进度 |
| POST | `/api/portal/ratings/{bookId}` | 评分 |
| GET/POST/DELETE | `/api/portal/comments` | 评论线程 / 发表 / 删除（楼中楼） |
| POST/DELETE | `/api/portal/comments/{id}/like` | 点赞防重 / 取消点赞 |
| GET/PUT | `/api/portal/notifications` | 站内信列表 / 未读数 / 已读 |
| POST | `/api/portal/sign-in` | 签到 |
| GET | `/api/portal/sign-in/month` | 月签到 |
| GET | `/api/portal/points/*` | 积分账户/流水/商品/订单 |
| POST | `/api/portal/points/exchange` | 积分兑换（`idempotencyKey` 必填；虚拟券需 `targetId`） |

</details>

<details>
<summary><b>管理后台接口</b>（点击展开）</summary>

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/login` | 登录 |
| GET | `/api/admin/menus` | 动态菜单 |
| GET | `/api/admin/dashboard/*` | 运营看板 |
| GET/POST/PUT/DELETE | `/api/admin/books` | 书籍管理 |
| PUT | `/api/admin/books/{id}/publish` | 上下架 |
| GET/POST/PUT/DELETE | `/api/admin/chapters` | 章节（列表支持 `bookId` + `status` 过滤，如待复核 `PENDING_REVIEW`） |
| PUT | `/api/admin/chapters/{id}/publish` | 发布（仅草稿可发） |
| PUT | `/api/admin/chapters/{id}/review` | 章节复核（通过 / 驳回） |
| GET/PUT/DELETE | `/api/admin/comments` | 评论治理（列表附用户昵称与所属书名；隐藏 / 恢复 / 删除） |
| GET/POST/PUT/DELETE | `/api/admin/sensitive-words` | 敏感词库（含批量导入、启停） |
| GET | `/api/admin/audit-logs` | 审核历史 |
| GET | `/api/admin/content-security/stats` | 内容安全看板 |
| GET/POST/PUT/DELETE | `/api/admin/authors` | 作者 |
| GET/POST/PUT/DELETE | `/api/admin/categories` | 分类 |
| GET/POST/PUT/DELETE | `/api/admin/crawl/sources` | 书源管理 |
| POST | `/api/admin/crawl/tasks/trigger` | 触发同步 |
| POST | `/api/admin/crawl/tasks/{id}/retry` | 失败重放 |
| GET/POST/PUT/DELETE | `/api/admin/points/goods` | 积分商品 |
| GET | `/api/admin/points/orders` | 兑换订单 |
| POST | `/api/admin/points/reconcile` | 积分对账（差异清单） |
| POST | `/api/admin/points/reconcile/fix` | 一键修正（按流水改写余额，留 `RECONCILE_FIX` 流水） |

</details>

完整 OpenAPI 见 `http://localhost:18080/swagger-ui.html`。

---

## ✅ 验证

```bash
# 后端测试（H2 内存库，不需要 MySQL/Redis/Rabbit）——当前 96 用例
mvn -B test

# 双端前端构建（各自目录执行）
cd web-admin && npm run build
cd web-portal && npm run build

# 健康检查
curl http://localhost:18080/actuator/health

# Playwright 浏览器验收
$env:RV_ADMIN_URL='http://localhost:8081'
$env:RV_PORTAL_URL='http://localhost:8082'
$env:RV_API_URL='http://localhost:18080'
node tools/e2e/verify.mjs

# 积分链路专项（付费墙 / 兑换幂等 / 对账）
node tools/e2e/verify-points.mjs
```

实测数据、接口验证与构建记录见 [docs/verification.md](docs/verification.md)；内容安全链路与测试 seam 的判断性规则见 [docs/coding-standards.md](docs/coding-standards.md)。CI（`.github/workflows/ci.yml`）在每次推送与 PR 上跑 `mvn -B test` 与两端前端构建。

热榜的口径由两层测试钉住：纯函数 seam（名次编排、榜单 key 与版本 key 同源、窗口起点）×3 类，HTTP seam `RankingFallbackApiTest`（测试 profile 关闭 Redis，强制走降级查询：按累计访问量倒序、下架书不出榜、窗口分数取自日表求和）。

下列截图由 `tools/e2e` 的两支 Playwright 脚本直接产出（真实登录、真实接口、真实积分扣减），重跑脚本即覆盖同名文件，不需要手工截图。

| 截图 | 说明 |
|---|---|
| ![管理后台](docs/screenshots/admin-dashboard.png) | 数据看板（编辑部晨会） |
| ![书籍管理](docs/screenshots/admin-books.png) | 书籍 CRUD 与动态封面 |
| ![门户首页](docs/screenshots/portal-home.png) | 头版：今日热门 + 阅读榜 |
| ![书详情](docs/screenshots/portal-book-detail.png) | 书评版书页与目录 |
| ![阅读器](docs/screenshots/portal-reader.png) | 纯正文纸面（报头页脚不渲染） |
| ![个人中心](docs/screenshots/portal-profile.png) | 读者卡、签到日历、积分商城 |
| ![付费墙](docs/screenshots/e2e-points/portal-paywall-logged.png) | VIP 章节付费墙（无权益拦截） |
| ![解锁后](docs/screenshots/e2e-points/portal-reader-unlocked.png) | 兑换权益后就地解锁 |

---

## 📚 文档

- [项目实施计划（解析 + 8 周路线）](docs/ReadVerse-项目实施计划.md)
- [编码标准（判断性规则）](docs/coding-standards.md)
- [积分链路优化（SPEC / 设计 / 变更说明）](docs/积分链路优化/变更说明-积分链路优化.md)
- [热榜与热门阅读优化（设计 / SPEC / TICKETS）](docs/热榜模块优化/热榜与热门阅读优化设计.md)
- [Docker Desktop 部署说明](docs/docker-deployment.md)
- [无 Docker 时的本地备用启动](docs/local-start.md)
- [验收记录](docs/verification.md)

---

> 所有书籍/章节内容均为内置示例文本，不抓取真实站点；项目仅用于技术学习与作品展示。
