DROP TABLE IF EXISTS t_audit_log;
DROP TABLE IF EXISTS t_address;
DROP TABLE IF EXISTS t_user;

CREATE TABLE t_user (
    id         BIGINT       NOT NULL PRIMARY KEY,
    username   VARCHAR(32)  NOT NULL,
    age        INT          NOT NULL,
    email      VARCHAR(128) NOT NULL,
    status     VARCHAR(16)  NOT NULL,
    version    BIGINT       NOT NULL,
    deleted    TINYINT      NOT NULL DEFAULT 0,
    created_at TIMESTAMP    NOT NULL,
    updated_at TIMESTAMP    NOT NULL,
    CONSTRAINT uk_user_username UNIQUE (username)
);

CREATE TABLE t_address (
    id         BIGINT       NOT NULL PRIMARY KEY,
    user_id    BIGINT       NOT NULL,
    receiver   VARCHAR(32)  NOT NULL,
    phone      VARCHAR(20)  NOT NULL,
    detail     VARCHAR(200) NOT NULL,
    created_at TIMESTAMP    NOT NULL,
    updated_at TIMESTAMP    NOT NULL
);
CREATE INDEX idx_address_user_id ON t_address (user_id);

CREATE TABLE t_audit_log (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    operator_id   VARCHAR(32),
    operator_name VARCHAR(32),
    table_name    VARCHAR(64)  NOT NULL,
    command_type  VARCHAR(16)  NOT NULL,
    sql_text      VARCHAR(1000) NOT NULL,
    occurred_at   TIMESTAMP    NOT NULL
);
