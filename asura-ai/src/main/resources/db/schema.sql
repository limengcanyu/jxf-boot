-- asura-ai 的表结构（MySQL 8）。
-- 早先这套脚本叫 schema-hsqldb.sql、跑在内存 HSQLDB 上，换真实库时踩到三处只有"真库"才会暴露的问题：
-- ① CLOB 是 HSQLDB 的类型，MySQL 8 不认 → 文本列统一 TEXT / LONGTEXT；
-- ② 最后一张表 conversation_memory 少了一个收尾的 ");"，HSQLDB 宽容、MySQL 直接报语法错误；
-- ③ operation_log 表压根没建，而 OperationLogMapper 一直在查它 → 真库上一查就 BadSqlGrammar。
-- 三处都已修掉，并显式声明 InnoDB + utf8mb4（外键要求 InnoDB）。

CREATE TABLE IF NOT EXISTS users (
    id         VARCHAR(36)  PRIMARY KEY,
    username   VARCHAR(100) NOT NULL UNIQUE,
    password   VARCHAR(255) NOT NULL,
    email      VARCHAR(255) NOT NULL UNIQUE,
    role       VARCHAR(20)  DEFAULT 'USER',
    created_at TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP    DEFAULT CURRENT_TIMESTAMP
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS document_categories (
    id          VARCHAR(36)  PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    parent_id   VARCHAR(36),
    description VARCHAR(500),
    sort_order  INT          DEFAULT 0,
    created_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_category_parent FOREIGN KEY (parent_id) REFERENCES document_categories (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS documents (
    id                VARCHAR(36)  PRIMARY KEY,
    filename          VARCHAR(255) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    title             VARCHAR(255),
    author            VARCHAR(100),
    file_type         VARCHAR(100) NOT NULL,
    file_size         BIGINT       NOT NULL,
    content           LONGTEXT,
    category_id       VARCHAR(36),
    created_at        TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_document_category FOREIGN KEY (category_id) REFERENCES document_categories (id),
    INDEX idx_documents_created_at (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS document_chunks (
    id          VARCHAR(36) PRIMARY KEY,
    document_id VARCHAR(36) NOT NULL,
    chunk_index INT         NOT NULL,
    content     TEXT        NOT NULL,
    metadata    TEXT,
    created_at  TIMESTAMP   DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_chunk_document FOREIGN KEY (document_id) REFERENCES documents (id),
    INDEX idx_chunks_document (document_id, chunk_index)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS conversation_memory (
    id              VARCHAR(36) PRIMARY KEY,
    conversation_id VARCHAR(36) NOT NULL,
    role            VARCHAR(20) NOT NULL,
    content         TEXT        NOT NULL,
    created_at      TIMESTAMP   DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_memory_conversation (conversation_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 审计日志：OperationLogMapper 的 selectByUserId / selectByOperation 依赖这张表和 timestamp 列。
-- 它之前只存在于实体里，脚本中漏了，等于"代码写了、库里没有"。
CREATE TABLE IF NOT EXISTS operation_log (
    id          BIGINT       AUTO_INCREMENT PRIMARY KEY,
    user_id     VARCHAR(36),
    username    VARCHAR(100),
    operation   VARCHAR(100) NOT NULL,
    target_type VARCHAR(50),
    target_id   VARCHAR(64),
    ip_address  VARCHAR(64),
    timestamp   TIMESTAMP    DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_operation_log_user (user_id),
    INDEX idx_operation_log_op (operation)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
