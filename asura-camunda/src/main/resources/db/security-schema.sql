-- Spring Security 用户表（生产环境同样应由迁移脚本管理）
CREATE TABLE IF NOT EXISTS users (
    username VARCHAR(64) PRIMARY KEY,
    password VARCHAR(120) NOT NULL,
    enabled  BOOLEAN     NOT NULL
);

CREATE TABLE IF NOT EXISTS authorities (
    username  VARCHAR(64) NOT NULL,
    authority VARCHAR(64) NOT NULL,
    CONSTRAINT fk_authorities_user FOREIGN KEY (username) REFERENCES users (username)
);
