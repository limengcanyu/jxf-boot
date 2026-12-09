DROP TABLE IF EXISTS t_user;

CREATE TABLE t_user (
    id           BIGINT      NOT NULL AUTO_INCREMENT,
    username     VARCHAR(64) NOT NULL,
    display_name VARCHAR(64) NOT NULL,
    order_count  INT         NOT NULL DEFAULT 0,
    created_at   TIMESTAMP   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_t_user_username UNIQUE (username)
);

INSERT INTO t_user (username, display_name, order_count, created_at) VALUES
    ('alice', '爱丽丝', 0, CURRENT_TIMESTAMP),
    ('bob',   '鲍勃',   2, CURRENT_TIMESTAMP),
    ('carol', '卡罗尔', 0, CURRENT_TIMESTAMP);
