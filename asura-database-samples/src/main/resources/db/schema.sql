-- 四种实现共用这一份表结构
DROP TABLE IF EXISTS sys_user;

CREATE TABLE sys_user
(
    id    BIGINT      NOT NULL PRIMARY KEY,
    name  VARCHAR(30) NOT NULL,
    age   INT         NOT NULL,
    email VARCHAR(120) NOT NULL,
    CONSTRAINT uk_sys_user_email UNIQUE (email)
);
