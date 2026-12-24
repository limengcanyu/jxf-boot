-- asura-cosid 的生产 DDL（MySQL 8.4+）。
--
-- 来自 cosid-store-jdbc 5.1.2 的 me/ahoo/cosid/store/jdbc/schema-mysql.sql，逐字保留，
-- 只加了本文件自己的说明：**不要手改表名/列名**，cosid 的 SQL 是按这三张表硬编的，
-- 改一个列名就得改 options.rangeTable/slotTable/namespaceTable 之外的全部语句，升级会炸。
--
-- 什么时候用它：
--   - 生产：执行一次本文件，然后把 application.yaml 里 stores.db.options.initSchema 设成 false（设计文档 D5）。
--   - demo/IT：initSchema: true 即可，cosid 会跑同一份 DDL，不必手工灌。
--
-- 三个文件里最该看懂的两处：
--   1. 键列用 utf8mb4_0900_bin（二进制、NO PAD）：`Order`、`order`、`order ` 是三个不同的 key。
--      utf8mb4_general_ci 会把它们判成同一个，号段直接被别的租户吃掉。
--   2. 键与槽位只增不删（设计文档 D23）：cosid_slot 的行是机器号的"户口"，删了就等于把历史
--      发出过的机器号让给别人，重启后可能撞上还没过期的旧号。
--
create table if not exists cosid_range
(
    range_key  varchar(255) character set utf8mb4 collate utf8mb4_0900_bin not null primary key,
    next_value bigint       not null,
    sealed     boolean      not null default false
) engine = InnoDB;

create table if not exists cosid_slot
(
    namespace      varchar(100) character set utf8mb4 collate utf8mb4_0900_bin not null,
    slot           integer      not null,
    owner_key      varchar(255) character set utf8mb4 collate utf8mb4_0900_bin,
    incarnation    char(36),
    last_owner_key varchar(255) character set utf8mb4 collate utf8mb4_0900_bin,
    fence          bigint       not null default 0,
    expires_at     bigint       not null default 0,
    floor_ms       bigint       not null default 0,
    ceiling_ms     bigint       not null default 0,
    next_floor_ms  bigint       not null default 0,
    primary key (namespace, slot),
    index cosid_slot_last_owner_key (namespace, last_owner_key)
) engine = InnoDB;

create table if not exists cosid_namespace
(
    namespace    varchar(100) character set utf8mb4 collate utf8mb4_0900_bin not null primary key,
    slot_limit   integer      not null,
    tolerance_ms bigint       not null,
    slot_offset  integer      not null default 0
) engine = InnoDB;
