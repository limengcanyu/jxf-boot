-- 订单表。
-- 注意：原脚本写了 MySQL 专有的 `ON UPDATE CURRENT_TIMESTAMP`，H2（dev profile 的默认库）直接报语法错误，
-- 应用从来没起成功过。这里只保留两边都支持的写法：DATETIME 在 H2 2.x 里也已被移除，统一用 TIMESTAMP；
-- update_time 由 OrderService 显式维护。
DROP TABLE IF EXISTS order_info;

CREATE TABLE order_info (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_id    VARCHAR(64)   NOT NULL UNIQUE,
    amount      DECIMAL(10,2) NOT NULL,
    status      VARCHAR(32)   NOT NULL,
    reason      VARCHAR(255),
    create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_order_id ON order_info (order_id);
CREATE INDEX idx_status ON order_info (status);
