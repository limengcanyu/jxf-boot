DROP TABLE IF EXISTS t_company;

CREATE TABLE t_company (
    id   BIGINT      NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) NOT NULL,
    name VARCHAR(128) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_t_company_code UNIQUE (code)
);

INSERT INTO t_company (code, name) VALUES
    ('C001', '成都光影科技有限公司'),
    ('C002', '上海云栈信息技术有限公司');
