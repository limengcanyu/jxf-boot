-- 建表脚本。注意两点：
--   1. 不要写成 flaw.example_table：库名由连接串决定，写死库名在测试容器（asura_test）里会直接失败；
--   2. 列必须与 ExampleTableMapper.xml 的 select 列表一致——原来少了 password 列，
--      mapper 却 select password，运行时是 Unknown column，而不是"查不到数据"。
create table if not exists example_table
(
    id        int auto_increment primary key,
    user_id   varchar(20)    null,
    password  varchar(64)    null,
    zh_name   varchar(20)    null,
    age       tinyint        null,
    address   varchar(100)   null
);