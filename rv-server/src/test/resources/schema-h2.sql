-- 集成测试用精简 schema（H2 MODE=MySQL）。
-- 只建被测试路径真实读写的表；生产 DDL 的唯一事实源仍是 rv-server/src/main/resources/schema.sql。
-- 刻意避开 MySQL 专用语法（ENGINE / COLLATE / ON UPDATE CURRENT_TIMESTAMP），否则 H2 无法执行。
-- 表列必须覆盖对应实体映射的全部字段，否则 MyBatis-Plus 的 selectById 会报 Column not found。

CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL,
    password VARCHAR(100) DEFAULT NULL,
    nickname VARCHAR(50) DEFAULT NULL,
    avatar VARCHAR(500) DEFAULT NULL,
    email VARCHAR(100) DEFAULT NULL,
    phone VARCHAR(20) DEFAULT NULL,
    status INT NOT NULL DEFAULT 1,
    last_login_time TIMESTAMP DEFAULT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id)
);

-- 作者与分类：书籍详情/卡片组装时按 ID 反查展示名（缺表会让 /portal/books/{id} 直接 500）。
-- 用例不必预置行——查不到时组装器会兜底「未知作者 / 未分类」，但表必须存在。

CREATE TABLE IF NOT EXISTS content_author (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    avatar VARCHAR(500) DEFAULT NULL,
    intro VARCHAR(1000) DEFAULT NULL,
    status VARCHAR(20) DEFAULT NULL,
    audit_remark VARCHAR(500) DEFAULT NULL,
    book_count INT NOT NULL DEFAULT 0,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS content_category (
    id BIGINT NOT NULL AUTO_INCREMENT,
    parent_id BIGINT NOT NULL DEFAULT 0,
    name VARCHAR(50) NOT NULL,
    code VARCHAR(50) NOT NULL,
    sort INT NOT NULL DEFAULT 0,
    icon VARCHAR(50) DEFAULT NULL,
    status INT NOT NULL DEFAULT 1,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_category_code UNIQUE (code)
);

CREATE TABLE IF NOT EXISTS content_book (
    id BIGINT NOT NULL AUTO_INCREMENT,
    title VARCHAR(200) NOT NULL,
    subtitle VARCHAR(200) DEFAULT NULL,
    author_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    cover_url VARCHAR(500) DEFAULT NULL,
    intro VARCHAR(2000) DEFAULT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    score DECIMAL(3, 2) NOT NULL DEFAULT 0.00,
    rating_count INT NOT NULL DEFAULT 0,
    visit_count BIGINT NOT NULL DEFAULT 0,
    word_count INT NOT NULL DEFAULT 0,
    chapter_count INT NOT NULL DEFAULT 0,
    is_vip BOOLEAN NOT NULL DEFAULT FALSE,
    publish_time TIMESTAMP DEFAULT NULL,
    last_chapter_id BIGINT DEFAULT NULL,
    last_chapter_title VARCHAR(200) DEFAULT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS content_chapter (
    id BIGINT NOT NULL AUTO_INCREMENT,
    book_id BIGINT NOT NULL,
    chapter_no INT NOT NULL,
    title VARCHAR(200) DEFAULT NULL,
    word_count INT NOT NULL DEFAULT 0,
    content TEXT DEFAULT NULL,
    is_vip BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    publish_time TIMESTAMP DEFAULT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS book_comment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL,
    chapter_id BIGINT DEFAULT NULL,
    parent_id BIGINT NOT NULL DEFAULT 0,
    root_id BIGINT NOT NULL DEFAULT 0,
    content VARCHAR(1000) NOT NULL,
    like_count INT NOT NULL DEFAULT 0,
    status INT NOT NULL DEFAULT 1,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    deleted INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS content_audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    biz_type VARCHAR(20) NOT NULL,
    biz_id BIGINT NOT NULL,
    action VARCHAR(30) NOT NULL,
    operator_id BIGINT NOT NULL,
    -- 与生产 schema.sql 严格一致：NOT NULL + VARCHAR(20)，避免测试在 NULL 上通过而生产拒绝
    from_status VARCHAR(20) NOT NULL,
    to_status VARCHAR(20) NOT NULL,
    remark VARCHAR(500) DEFAULT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS content_sensitive_word (
    id BIGINT NOT NULL AUTO_INCREMENT,
    word VARCHAR(100) NOT NULL,
    enabled INT NOT NULL DEFAULT 1,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    -- 生产有 uk_word 唯一键：测试库缺失会让"重复导入"类缺陷漏网
    CONSTRAINT uk_word UNIQUE (word)
);

-- ===== 积分域（生产 schema.sql:258-340）=====
-- 唯一键是兑换幂等 / 签到防重 / 权益续期的并发仲裁点，缺失会让相关缺陷在测试里漏网。

CREATE TABLE IF NOT EXISTS reader_points_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    balance INT NOT NULL DEFAULT 0,
    total_earned INT NOT NULL DEFAULT 0,
    total_spent INT NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 0,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_points_account UNIQUE (user_id)
);

CREATE TABLE IF NOT EXISTS reader_points_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    change_amount INT NOT NULL,
    balance_after INT NOT NULL,
    biz_type VARCHAR(30) NOT NULL,
    -- 允许为 NULL：对账修正流水（RECONCILE_FIX）依赖"NULL 不参与去重"才能多次修正
    biz_id BIGINT DEFAULT NULL,
    remark VARCHAR(255) DEFAULT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_points_biz UNIQUE (biz_type, biz_id, user_id)
);

CREATE TABLE IF NOT EXISTS reader_sign_in (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    sign_date DATE NOT NULL,
    continuous_days INT NOT NULL DEFAULT 1,
    reward_points INT NOT NULL DEFAULT 0,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_sign_in UNIQUE (user_id, sign_date)
);

CREATE TABLE IF NOT EXISTS points_goods (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(100) NOT NULL,
    type VARCHAR(30) NOT NULL,
    points_price INT NOT NULL,
    stock INT NOT NULL DEFAULT 0,
    status INT NOT NULL DEFAULT 1,
    config_json VARCHAR(1000) DEFAULT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

CREATE TABLE IF NOT EXISTS points_exchange_order (
    id BIGINT NOT NULL AUTO_INCREMENT,
    order_no VARCHAR(50) NOT NULL,
    user_id BIGINT NOT NULL,
    goods_id BIGINT NOT NULL,
    points_cost INT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'SUCCESS',
    coupon_code VARCHAR(50) DEFAULT NULL,
    idempotency_key VARCHAR(64) DEFAULT NULL,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_order_no UNIQUE (order_no),
    CONSTRAINT uk_order_idem UNIQUE (user_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS reader_entitlement (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    target_type VARCHAR(20) NOT NULL,
    target_id BIGINT NOT NULL,
    source VARCHAR(30) NOT NULL,
    expire_time TIMESTAMP DEFAULT NULL,
    status INT NOT NULL DEFAULT 1,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_entitlement UNIQUE (user_id, target_type, target_id)
);

-- ===== 通知链路（对账告警验收需要真实写入通知）=====
-- 缺这三张表时，对账任务的通知异常会被 try-catch 吞成日志，测试假绿。

CREATE TABLE IF NOT EXISTS sys_role (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(50) NOT NULL,
    description VARCHAR(255) DEFAULT NULL,
    status INT NOT NULL DEFAULT 1,
    sort INT NOT NULL DEFAULT 0,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_role_code UNIQUE (code)
);

CREATE TABLE IF NOT EXISTS sys_user_role (
    id BIGINT NOT NULL AUTO_INCREMENT,
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_user_role UNIQUE (user_id, role_id)
);

CREATE TABLE IF NOT EXISTS sys_notify (
    id BIGINT NOT NULL AUTO_INCREMENT,
    receiver_id BIGINT NOT NULL,
    type VARCHAR(50) NOT NULL,
    title VARCHAR(100) NOT NULL,
    content VARCHAR(1000) NOT NULL,
    biz_id BIGINT DEFAULT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

-- ===== 按日详情页点击事实 =====
-- 与 stat_daily_* 不同，这张表由详情页链路**直写**（不经事件、不被 EventPublisher mock 绕过），
-- 所以测试库必须真实建表：缺表时 upsert 抛错会被详情页的 catch 吞掉，测试全绿但一条事实都没写。

CREATE TABLE IF NOT EXISTS stat_book_click_daily (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stat_date DATE NOT NULL,
    book_id BIGINT NOT NULL,
    click_count INT NOT NULL DEFAULT 0,
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    CONSTRAINT uk_stat_click UNIQUE (stat_date, book_id)
);
