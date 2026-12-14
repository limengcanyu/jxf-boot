-- 业务表：导入结果。
--
-- 早先是 "DROP TABLE IF EXISTS person" 配内嵌 HSQLDB：内存库每次启动都是干净的，无所谓。
-- 换到真实 MySQL 后这条 DROP 会在**每次启动时清空导入结果**，属于数据事故，
-- 所以改成幂等的 CREATE TABLE IF NOT EXISTS。
-- 集成测试需要干净起点时，自己在 @BeforeEach 里 DELETE。
CREATE TABLE IF NOT EXISTS person
(
    person_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
    first_name  VARCHAR(50) NOT NULL,
    last_name   VARCHAR(50) NOT NULL,
    age         INT         NOT NULL,
    imported_at TIMESTAMP   NOT NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;