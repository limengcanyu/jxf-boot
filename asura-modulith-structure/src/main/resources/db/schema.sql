-- 用户模块
CREATE TABLE IF NOT EXISTS app_user (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    username     VARCHAR(32) NOT NULL UNIQUE,
    display_name VARCHAR(64) NOT NULL
);

-- 库存模块
CREATE TABLE IF NOT EXISTS product (
    id    BIGINT AUTO_INCREMENT PRIMARY KEY,
    name  VARCHAR(64) NOT NULL,
    stock INT         NOT NULL
);

-- 订单模块
CREATE TABLE IF NOT EXISTS orders (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT      NOT NULL,
    product_id    BIGINT      NOT NULL,
    quantity      INT         NOT NULL,
    status        VARCHAR(16) NOT NULL,
    reject_reason VARCHAR(200),
    created_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);
