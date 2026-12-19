-- 加密规格：t_customer 只有密文列 mobile_cipher，没有 mobile
DROP TABLE IF EXISTS t_order;
DROP TABLE IF EXISTS t_order_item;
DROP TABLE IF EXISTS t_address;
DROP TABLE IF EXISTS t_customer;

CREATE TABLE t_order (
    order_id   BIGINT PRIMARY KEY,
    user_id    BIGINT NOT NULL,
    order_no   VARCHAR(64) NOT NULL,
    amount     DECIMAL(12, 2) NOT NULL,
    status     VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL
);

CREATE TABLE t_order_item (
    order_item_id BIGINT PRIMARY KEY,
    order_id      BIGINT NOT NULL,
    user_id       BIGINT NOT NULL,
    product_name  VARCHAR(64) NOT NULL,
    quantity      INT NOT NULL
);

CREATE TABLE t_address (
    address_id BIGINT PRIMARY KEY,
    user_id    BIGINT NOT NULL,
    detail     VARCHAR(255) NOT NULL
);

CREATE TABLE t_customer (
    customer_id   BIGINT PRIMARY KEY,
    name          VARCHAR(64) NOT NULL,
    -- 列名必须和 ShardingSphere 改写后的标识符一致：MySQL 按声明原样保留小写，
    -- 而且方言用反引号，不需要 H2 时代那种双引号小写技巧
    mobile_cipher VARCHAR(256) NOT NULL
);
