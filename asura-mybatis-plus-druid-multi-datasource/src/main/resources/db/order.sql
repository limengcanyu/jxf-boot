-- 幂等：表已存在时不动它，种子数据靠 uk_t_order_order_no /
-- uk_t_order_item_order_product 去重（订单行原来没有唯一键，INSERT IGNORE 会一次比一次多）。
-- 需要"清空重建"时打开 asura.datasource.reset-on-startup=true，由 DataSourceInitializer 按
-- Database.ORDER.tables() 的顺序先 DROP。
CREATE TABLE IF NOT EXISTS t_order (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    order_no   VARCHAR(64)   NOT NULL,
    user_id    BIGINT        NOT NULL,
    company_id BIGINT        NOT NULL,
    amount     DECIMAL(12,2) NOT NULL,
    status     VARCHAR(16)   NOT NULL,
    created_at TIMESTAMP     NOT NULL,
    version    INT           NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uk_t_order_order_no UNIQUE (order_no)
);

CREATE TABLE IF NOT EXISTS t_order_item (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    order_id     BIGINT        NOT NULL,
    product_name VARCHAR(128)  NOT NULL,
    quantity     INT           NOT NULL,
    price        DECIMAL(12,2) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_t_order_item_order_product UNIQUE (order_id, product_name)
);

INSERT IGNORE INTO t_order (order_no, user_id, company_id, amount, status, created_at, version)
VALUES ('SO-20260101-0001', 1, 1, 259.00, 'CREATED', CURRENT_TIMESTAMP, 0);

INSERT IGNORE INTO t_order_item (order_id, product_name, quantity, price) VALUES
    (1, '机械键盘', 1, 199.00),
    (1, '鼠标垫',   2,  30.00);
