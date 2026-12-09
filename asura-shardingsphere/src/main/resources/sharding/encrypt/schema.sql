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
    created_at TIMESTAMP NOT NULL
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
    -- 密文列必须带双引号按小写建：ShardingSphere 改写后的 SQL 写成 "mobile_cipher"（带引号小写），
    -- 而 H2 会把不加引号的标识符折成大写 MOBILE_CIPHER，两者对不上就 Column "mobile_cipher" not found
    "mobile_cipher" VARCHAR(256) NOT NULL
);
