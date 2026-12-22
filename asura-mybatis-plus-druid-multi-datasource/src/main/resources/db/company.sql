-- 幂等：表已存在时不动它，种子数据靠唯一键去重。
-- 需要"清空重建"时打开 asura.datasource.reset-on-startup=true，由 DataSourceInitializer 先 DROP。
CREATE TABLE IF NOT EXISTS t_company (
    id   BIGINT      NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) NOT NULL,
    name VARCHAR(128) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_t_company_code UNIQUE (code)
);

INSERT IGNORE INTO t_company (code, name) VALUES
    ('C001', '成都光影科技有限公司'),
    ('C002', '上海云栈信息技术有限公司');
