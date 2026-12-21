DROP TABLE IF EXISTS t_order_item;
DROP TABLE IF EXISTS t_order;
DROP TABLE IF EXISTS t_inventory;
DROP TABLE IF EXISTS t_user;

CREATE TABLE t_user (
    id                 VARCHAR(36)  PRIMARY KEY,
    username           VARCHAR(32)  NOT NULL UNIQUE,
    email              VARCHAR(128) NOT NULL UNIQUE,
    phone_country_code VARCHAR(8)   NOT NULL,
    phone_number       VARCHAR(20)  NOT NULL,
    address_province   VARCHAR(64)  NOT NULL,
    address_city       VARCHAR(64)  NOT NULL,
    address_district   VARCHAR(64)  NOT NULL,
    address_detail     VARCHAR(200) NOT NULL,
    address_zip_code   VARCHAR(10)  NOT NULL,
    enabled            BOOLEAN      NOT NULL,
    version            BIGINT       NOT NULL,
    created_at         TIMESTAMP(3) NOT NULL,
    updated_at         TIMESTAMP(3) NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE t_inventory (
    id                VARCHAR(36)    PRIMARY KEY,
    product_id        VARCHAR(36)    NOT NULL UNIQUE,
    product_name      VARCHAR(128)   NOT NULL,
    unit_price        DECIMAL(18, 2) NOT NULL,
    quantity          INT            NOT NULL,
    reserved_quantity INT            NOT NULL,
    version           BIGINT         NOT NULL,
    created_at        TIMESTAMP(3)   NOT NULL,
    updated_at        TIMESTAMP(3)   NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE t_order (
    id                      VARCHAR(36)    PRIMARY KEY,
    user_id                 VARCHAR(36)    NOT NULL,
    shipping_province       VARCHAR(64)    NOT NULL,
    shipping_city           VARCHAR(64)    NOT NULL,
    shipping_district       VARCHAR(64)    NOT NULL,
    shipping_detail         VARCHAR(200)   NOT NULL,
    shipping_zip_code       VARCHAR(10)    NOT NULL,
    total_amount            DECIMAL(18, 2) NOT NULL,
    status                  VARCHAR(16)    NOT NULL,
    version                 BIGINT         NOT NULL,
    created_at              TIMESTAMP(3)   NOT NULL,
    updated_at              TIMESTAMP(3)   NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE t_order_item (
    id           VARCHAR(36)    PRIMARY KEY,
    order_id     VARCHAR(36)    NOT NULL,
    product_id   VARCHAR(36)    NOT NULL,
    product_name VARCHAR(128)   NOT NULL,
    unit_price   DECIMAL(18, 2) NOT NULL,
    quantity     INT            NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE INDEX idx_order_user_id ON t_order (user_id);
CREATE INDEX idx_order_status ON t_order (status);
CREATE INDEX idx_order_item_order_id ON t_order_item (order_id);
