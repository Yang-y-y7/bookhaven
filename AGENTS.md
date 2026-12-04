# ReadVerse · AGENTS.md

> 全栈阅读社区（Spring Boot 3 + Vue 3）。AI 助手在本仓库工作前必读本文件，遵守其中的模块职责、代码规范与禁止事项。本文件约束「怎么写」，具体需求描述约束「写什么」。

## 需求阶段规则

> 适用范围：需求梳理、需求探索、产出需求文档阶段。

1. **一轮一轮推进，禁止一次性抛出所有问题**：有任何不确定的需求或问题，与用户交互确认，**等用户回答后再继续追问**，一轮只推进一批最关键的问题；直到关键需求逐步清晰、没有阻塞性问题为止，再进入设计与开发。
2. **问题必须具体、可回答**：不提「你想要什么」这类空泛问题；尽量给出候选选项和倾向建议，让用户可以直接选择。
3. **每个问题必须说明「为什么问」**：简要指出该问题影响哪些设计决策（如模块划分、表结构、接口契约、缓存策略等）。
4. **优先级**：优先提出最影响系统架构与开发落地的问题，细节问题靠后。
5. **每轮结束时输出「当前需求快照」**：包含三部分——已确认结论、待确认清单、本轮新增结论，让用户随时掌握需求推进状态。

## 技术栈（版本为硬约束，禁止降级或替换）

| 层 | 选型 |
|---|---|
| 后端 | JDK 17、Spring Boot 3.5.16、Spring Security 6、MyBatis-Plus 3.5.18、SpringDoc OpenAPI 2.8 |
| 认证 | JJWT 0.12.6，Access 30min + Refresh 7d，Redis Token 白名单 |
| 缓存 | Caffeine 3.2（L1）+ Redis 7（L2） |
| 锁 / 布隆 | Redisson 3.52 + Redis Bitmap 自实现布隆过滤器 |
| 消息 | 本地事件总线（默认）；`rv.mq.enabled=true` 切换 RabbitMQ |
| 数据库 | MySQL 8.0，`schema.sql` 自动建表 + Java 种子数据 |
| 前端 | Vue 3.5 + Vite 5.4 + TypeScript + Element Plus 2.9 + Pinia |

注意：Spring Boot 3.x 使用 `jakarta.*` 而非 `javax.*`；不要引入 Lombok 之外的通用工具库（如 hutool）。

## 模块职责（新代码放对地方）

| 模块 | 职责 | 不放什么 |
|---|---|---|
| `rv-common` | 通用返回体 `R<T>` / `PageResult` / `ErrorCode` / `BizException` | 任何业务逻辑 |
| `rv-framework` | 技术组件：security(JWT/RBAC)、cache(两级缓存/布隆)、ratelimit、lock(Redisson)、mq(事件)、mybatis、web | 业务代码 |
| `rv-system` | 用户、角色、权限、菜单、通知、审核事件监听 | 阅读业务 |
| `rv-content` | 作者/分类/书籍/章节、阅读、评分、评论、排行榜、积分、统计 | 采集逻辑 |
| `rv-crawl` | 书源适配器（adapter）、同步任务状态机、重试/重放、作业日志、调度（job） | 门户接口 |
| `rv-server` | 启动入口、`schema.sql`、种子数据、文件上传、OpenAPI 配置 | 业务逻辑 |

前端：`web-admin` 管理后台 / `web-portal` 读者门户，均为独立 Vite 工程，互不依赖。
`deploy`（docker-compose + MySQL 初始化）、`docs`（计划与验证记录）、`tools/e2e`（Playwright 验收，不参与构建）。

## 后端规范

### 分层与分包

每个业务模块内统一包结构：`controller / dto / entity / event / mapper / service / vo`。
Controller 按受众分包，命名必须带前缀：

- `controller/admin/AdminXxxController` —— 管理端接口，需 RBAC 权限
- `controller/portal/PortalXxxController` —— 读者门户接口

### 统一返回与异常

- 返回体统一用 `R<T>`，分页用 `PageResult`，禁止裸返回 Map/List
- 业务异常抛 `BizException(ErrorCode.XXX)`，由框架层全局处理器兜底；新增错误码加到 `rv-common` 的 `ErrorCode`，不复用语义不符的旧码

### RBAC（管理端接口必须做）

- 管理端每个接口标注 `@PreAuthorize("hasAuthority('模块:资源:操作')")`
- 权限标识格式：`content:author:list` / `content:author:add` / `content:author:edit` / `content:author:delete`
- 新增权限标识需同步菜单/权限种子数据（rv-server），否则前端按钮级权限不生效

### 限流（门户高流量接口）

- 用 `@RateLimit` 注解（Redis Lua 令牌桶），示例：
  `@RateLimit(key = "'book:' + #id", permits = 200, windowSeconds = 1, dimension = "IP")`
- 书详情、章节内容等门户核心读接口默认接入；超出配额返回 429

### 缓存（防穿透三级防护）

- 读多写少的数据走 `TwoLevelCacheService`（Caffeine L1 + Redis L2，Cache-Aside，含空值缓存）
- 按 ID 查不存在的资源（书/章节）依赖 `BloomFilterService`（启动预热 + 每日重建 + 失效兜底）
- 写操作后主动失效相关缓存 key，不要只依赖 TTL

### 锁与一致性

- 聚合计算、榜单更新等并发敏感写操作用 `DistributedLock`（Redisson）
- 积分等资金类操作必须带幂等键，禁止「先扣后查」式裸写

### 事件总线

- 领域事件继承/使用 `DomainEvent`，通过 `EventPublisher` 发布；默认 `LocalEventPublisher`
- 监听器写法兼容本地与 RabbitMQ 双模式，不要在业务代码里直接依赖 AMQP 类
- 涉及 MQ 的开关一律走配置项，不写死

## 数据库规范

- 表结构改动只加列/加表，不修改、不删除已有列；DDL 写入 `rv-server` 的 `schema.sql`
- 实体用 MyBatis-Plus 注解，复杂查询才写 XML/Wrapper，禁止在 Service 里拼 SQL 字符串

## 前端规范

- Vue 3 `<script setup lang="ts">` Composition API，禁止 Options API
- API 调用统一放 `src/api/`，用 Pinia（`src/stores/`）管理登录态与共享状态
- 管理端页面放 `web-admin/src/views/{content,operation,points,system}/`，门户页面放 `web-portal/src/views/`（页面级 .vue 单文件）
- 按钮/菜单权限跟随后端动态菜单，不硬编码角色判断

## 构建与验证

```bash
# 后端（根目录）
mvn -q -DskipTests package          # 全量构建
mvn -q -pl rv-content -am package   # 只构建某模块及其依赖

# 前端（各自目录）
npm run dev      # admin: 5173 / portal: 5174
npm run build

# 一键 Docker 启动（Windows PowerShell）
powershell -ExecutionPolicy Bypass -File .\scripts\docker-start.ps1
```

- 改动后端后必须执行构建确认编译通过；改了什么模块就验证什么模块
- Swagger: `http://localhost:18080/swagger-ui.html`，可用于人工核对接口

## 禁止事项

1. 不得修改 `deploy/` 下 docker-compose 与初始化脚本，除非明确要求
2. 不得引入新的第三方依赖（后端 Maven / 前端 npm），确需引入先说明理由
3. 不得改动已有接口的请求/响应结构（前端依赖契约），只允许新增字段或新接口
4. 不得绕过 RBAC、限流、缓存三级防护直连 DB 写「捷径代码」
5. 不得硬编码密钥、密码、连接串；配置一律走 application.yml / 环境变量
6. 不得动 `tools/e2e` 下的 Playwright 脚本，除非在做验收相关任务

## 文档指引

- 项目计划与取舍：`docs/ReadVerse-项目实施计划.md`
- 验证记录：`docs/verification.md`
- 接口文档：Swagger UI（运行时）
