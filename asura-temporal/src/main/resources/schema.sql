-- 订单表。
-- 早期版本这里是 DROP TABLE + CREATE TABLE，配 H2 内存库看着没问题；
-- 换成真实库后每次启动都会清空订单，所以改成 IF NOT EXISTS：
-- 表在就跳过，绝不删数据。索引写进 CREATE TABLE，避免重复执行时 "Duplicate key name"。
CREATE TABLE IF NOT EXISTS order_info (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id    VARCHAR(64)   NOT NULL UNIQUE,
    amount      DECIMAL(10,2) NOT NULL,
    status      VARCHAR(32)   NOT NULL,
    reason      VARCHAR(255),
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_order_id (order_id),
    INDEX idx_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
