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
