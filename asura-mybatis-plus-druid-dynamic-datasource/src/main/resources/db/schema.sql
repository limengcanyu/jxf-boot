CREATE TABLE IF NOT EXISTS t_user
(
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    username     VARCHAR(64)  NOT NULL,
    display_name VARCHAR(64)  NOT NULL,
    tenant_tag   VARCHAR(32)  NOT NULL,
    created_at   TIMESTAMP    NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_t_user_username ON t_user (username);
