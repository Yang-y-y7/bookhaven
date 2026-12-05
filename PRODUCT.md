# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

- **网文读者（核心用户）**：通过读者门户（web-portal）浏览、搜索、追更、阅读连载小说；管理书架、评分、评论、签到攒积分、看排行榜。阅读器与追更体验是核心旅程。
- **运营/管理员**：通过管理后台（web-admin）维护书籍/章节/作者/分类，审核评论与敏感词，管理示例书源与采集任务，运营积分商城与订单，管理用户/角色/权限（RBAC）。

## Product Purpose

ReadVerse（阅界）是一个在线阅读社区：读者浏览、搜索、阅读、评分、签到、攒积分；运营在后台维护内容与采集任务，管理员通过 RBAC 管理人与权限。以 Spring Boot 3 + Vue 3 全栈实现，兼具完整工程化实践（多级缓存、防穿透、限流、消息总线、采集管道、积分一致性）。成功标准：**计划长期真实运营，吸引真实读者使用**（求职演示是出发点，不是终点）。

## Positioning

以书源采集管道（rv-crawl：书源适配器 + 同步状态机 + 失败重放）持续聚合内容、并以积分闭环（签到/阅读行为 → 积分 → 兑换）驱动留存的轻量网文阅读社区；同时保持可审计的工程质量（三角色 RBAC、内容安全流水线、缓存三级防护）。

## Operating Context

- 双独立前端：web-portal（读者门户，Vite 5174）、web-admin（管理后台，Vite 5173），互不依赖
- 后端 18080，Swagger UI 核对接口；MySQL 8 + Redis 7 + RabbitMQ，Docker 一键启动（scripts/docker-start.ps1）
- 数据库由 schema.sql 自动建表 + Java 种子数据初始化
- tools/e2e：Playwright 验收脚本（不参与构建）
- CI：mvn -B test + 两端 npm run build

## Capabilities and Constraints

**已确认能力**：书城/书籍详情/阅读器/书架/评分/评论/排行榜/签到积分兑换；后台内容管理、采集任务状态机、敏感词机审、审核留痕、积分对账。

**硬约束（AGENTS.md）**：
- 技术栈版本锁定：JDK 17、Spring Boot 3.5.16、MyBatis-Plus 3.5.18、Vue 3.5 + Element Plus 2.9 + Pinia；禁止引入新第三方依赖
- 管理端接口必须 RBAC（`模块:资源:操作` 三段式）；门户高流量接口接 @RateLimit
- 读多写少走两级缓存（Caffeine+Redis），按 ID 查不存在资源走布隆过滤器；写后主动失效缓存
- 发表/发布内容必过 SensitiveWordService 机审
- 表结构只加列/加表；接口请求/响应结构不得修改（前端依赖契约），只允许新增
- 不绕过防护直连 DB 写捷径代码

**未决事实**：内容版权与合规口径（采集内容仅示例源演示还是长期依赖）；是否引入移动端（当前仅 web）。

## Brand Commitments

- 名称：读者端品牌「书港 BookHaven」（用户拍板保留）；仓库名与 `rv-*` 工程前缀仅为工程命名，不作为读者端品牌
- 前端风格（已拍板）：管理端用 Element Plus 默认风格；读者门户做轻量阅读主题（护眼、沉浸），不做重度定制

## Evidence on Hand

- docs/ReadVerse-项目实施计划.md（范围、架构、里程碑、风险登记册）
- AGENTS.md（模块职责、代码规范、禁止事项）
- docs/coding-standards.md（完成标准）、docs/verification.md（验证记录）
- 现有页面：门户 Home/BookList/BookDetail/Reader/Bookshelf/Rankings/Profile；后台 Dashboard/内容四页/运营两页/积分两页/系统两页
- 不得虚构：真实用户数、运营数据、评价、收录书目规模（当前仅种子数据与示例源）

## Product Principles

1. 读者旅程优先：找书 → 阅读 → 追更/留存的主链路体验高于管理侧复杂度。
2. 内容有源：一切书目内容经由采集管道或种子数据进入，管理端维护状态可审计。
3. 积分闭环驱动留存：签到与阅读行为转化为可兑换权益，规则一致可对账。
4. 工程约束即产品约束：缓存/限流/机审不是可选项，产品功能在这些防护内设计。
5. 双端分离：门户体验与后台效率互不妥协。
