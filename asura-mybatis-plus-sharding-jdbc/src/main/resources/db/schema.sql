-- 分片表的 DDL 必须在 ShardingSphere 建数据源之前、直接对物理库执行。
-- 原因：ShardingSphere 启动时要读物理元数据，表不存在直接 TableNotFoundException；
-- 而 CREATE TABLE 走逻辑表也会被路由改写，第一次建表反而容易踩坑。
-- MySQL 不支持 CREATE INDEX IF NOT EXISTS，索引改写成建表内联的 KEY。
CREATE TABLE IF NOT EXISTS t_order_0
(
    order_id   BIGINT         NOT NULL PRIMARY KEY,
    user_id    BIGINT         NOT NULL,
    order_no   VARCHAR(64)    NOT NULL,
    amount     DECIMAL(12, 2) NOT NULL,
    status     VARCHAR(16)    NOT NULL,
    created_at DATETIME(6)    NOT NULL,
    KEY idx_t_order_0_user (user_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

CREATE TABLE IF NOT EXISTS t_order_1
(
    order_id   BIGINT         NOT NULL PRIMARY KEY,
    user_id    BIGINT         NOT NULL,
    order_no   VARCHAR(64)    NOT NULL,
    amount     DECIMAL(12, 2) NOT NULL,
    status     VARCHAR(16)    NOT NULL,
    created_at DATETIME(6)    NOT NULL,
    KEY idx_t_order_1_user (user_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;