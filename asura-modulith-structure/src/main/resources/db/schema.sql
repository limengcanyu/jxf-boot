-- 用户模块
CREATE TABLE IF NOT EXISTS app_user (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    username     VARCHAR(32) NOT NULL UNIQUE,
    display_name VARCHAR(64) NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 库存模块
CREATE TABLE IF NOT EXISTS product (
    id    BIGINT AUTO_INCREMENT PRIMARY KEY,
    name  VARCHAR(64) NOT NULL,
    stock INT         NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 订单模块
CREATE TABLE IF NOT EXISTS orders (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id       BIGINT      NOT NULL,
    product_id    BIGINT      NOT NULL,
    quantity      INT         NOT NULL,
    status        VARCHAR(16) NOT NULL,
    reject_reason VARCHAR(200),
    created_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 说明：MySQL 的方言（AUTO_INCREMENT / TIMESTAMP DEFAULT CURRENT_TIMESTAMP）与 H2 的 MODE=MySQL
-- 基本一致，这里显式指定 InnoDB 与 utf8mb4，避免建表落成 MyISAM 或 latin1
