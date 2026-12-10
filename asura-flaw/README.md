# asura-flaw

**反面教材模块**：演示"用黑名单过滤 SQL 关键字"为什么防不住注入，以及一个能跑的示例应该怎么做。

模块里的 `SQLInjectionUtils` 不是让人拿去用的工具，是**留作证据的错例**——它的每一条失效点都被
`SQLInjectionUtilsTest` 钉住了。改动它之前先看那个测试。

## 1. 这个模块演示什么

一个真实项目里常见的写法（把危险字符删掉）：

```java
q.replaceAll("%", "").replaceAll("and", "").replaceAll("&&", "")
 .replaceAll("or", "").replaceAll("\\|\\|", "").replaceAll("=", "")
```

看着像防护，实测下来：

| 输入 | 输出 | 结论 |
|---|---|---|
| `1 or 1=1` | `1  11` | 小写被吃掉，这条确实拦住了 |
| `1 OR 1=1` | `1 OR 11` | **大写原样保留，过滤完全失效** |
| `1 AND 1=1` | `1 AND 11` | 同上 |
| `admin' --` | `admin' --` | 引号、注释符都不在黑名单里，经典注入原样通过 |
| `a'or'b` | `a''b` | 引号还在，只少了一个 `or` |
| `sand` | `s` | **误伤**：正常单词被切成一个字母 |
| `100%` | `100` | LIKE 通配符被吃掉，用户搜 "100%" 反而搜不到 |

同一个函数既漏又误伤——这就是"黑名单永远是错的"的最短证明。

## 2. 目录结构

```
asura-flaw/src
├── main/java/org/asura/flaw
│   ├── AsuraFlawApplication
│   ├── utils/SQLInjectionUtils          错例本体（故意保留，别在生产里抄）
│   ├── dao/{entity,mapper}              MyBatis-Plus 实体与 BaseMapper
│   ├── service/ExampleTableService(+Impl)
│   ├── controller/ExampleTableController
│   └── config/MybatisPlusConfig
├── main/resources
│   ├── application.properties           端口 8140；库 flaw；凭据走 DB_USERNAME/DB_PASSWORD
│   ├── mapper/ExampleTableMapper.xml    LIKE 查询（演示 % 通配符）
│   ├── db/schema-mysql.sql              建表脚本
│   └── spy.properties                   p6spy：把真实 SQL 打出来
└── test/java/org/asura/flaw/utils
    └── SQLInjectionUtilsTest            6 条：钉住上面那张表
```

## 3. 怎么跑

需要真实 MySQL（这个模块的价值在于看 p6spy 打出的真实 SQL，H2 代替不了方言与 LIKE 语义）：

```bash
export DB_PASSWORD='你的密码'
mysql -uroot -p -e 'create database if not exists flaw'
mysql -uroot -p flaw < asura-flaw/src/main/resources/db/schema-mysql.sql

mvn -pl asura-flaw -am spring-boot:run
```

端口 **8140**（原 8080 与 `asura-admin` 撞了）。凭据不给默认值：没设 `DB_PASSWORD` 就连不上，
这是 `MODULE_REVIEW.md` 第 5 节第 3 条定的规矩——凭据类配置不提供默认值。

跑单元测试不需要 MySQL：

```bash
mvn -pl asura-flaw -am test
```

## 4. 正确做法

按危害从大到小，三条一起用：

1. **预编译参数绑定**（PreparedStatement / MyBatis `#{}`）：值永远不进 SQL 文本，拼不进语法结构。这一条能挡住九成。
2. **白名单校验**：入参该是数字就 `Integer.parseInt`，该是枚举就查表，该是固定长度 id 就正则限定。判"允许"比判"禁止"稳。
3. **LIKE 场景单独处理**：`%` 和 `_` 是业务语义的一部分，必须保留，只能转义用户输入里的通配符
   （`\%`、`\_`）并在 SQL 里显式写 `ESCAPE '\'`。反过来"把 % 删掉"就是把功能删掉。

## 5. 关键写法说明

**`SQLInjectionUtils` 故意不改。** 有人看到就想修好它——不要。它存在的意义就是被测试钉死成错例，
改成"更完善的过滤器"只会给人一种"黑名单可行"的错觉。真要动，把整个类删掉，用预编译替代。

**`application.properties` 里 `spring.datasource.type` 指 Hikari + p6spy 驱动。**
`driver-class-name=com.p6spy.engine.spy.P6SpyDriver` + `url=jdbc:p6spy:mysql://...`，
看到的 SQL 是**参数填好之后**的。排查"为什么这条 SQL 查不到数据"时，比任何日志都直接。

**`server.port` 从 8080 改到 8140。** 8080 是 `asura-admin` 监控端，之前两个模块都写 8080，
一起启动必有一个失败。

## 6. 实测踩过的坑

**测试代码编译不过，所以这个模块的测试从来没跑过。**
原来 `src/test/java/.../MybatisPlusCodeGenerator.java` 引用了 `com.baomidou.mybatisplus.generator.FastAutoGenerator`，
pom 里没有这个依赖，`mvn test` 在 **testCompile 阶段**就失败——不是测试红，是根本进不到测试。
那个类本身也不可用：硬编码了数据库密码、输出目录指向不存在的 `/spring-boot-hole`。已删除。

**原来的测试是 `@SpringBootTest` 连真 MySQL 打日志。** 断言为零，输出靠人眼看，没装 MySQL 就红。
已替换成纯单元的 `SQLInjectionUtilsTest`——`replaceIllegalCharacter` 是纯函数，不需要数据库也不需要 Spring。

## 7. 测试

`SQLInjectionUtilsTest` 6 条，覆盖第 1 节表格的每一行：小写被拦、大写逃逸、引号与注释通过、
误伤正常单词、吃掉 LIKE 通配符、重复 token 级联塌缩。

## 8. 上生产前要补的

- 这个模块只有主代码、没有 `*IT`。真要验证"预编译确实挡住了注入"，得对着 MySQL 跑一条
  `name = ?` 与 `name like %?%` 的对照用例——但那属于教学范围之外，真要写就写在业务模块里。
- `db/schema-mysql.sql` 的建表语句用的是 MySQL 方言（`ENGINE=InnoDB`、`utf8mb4`），
  换数据库要改。当前没有 Flyway/Liquibase 托管，靠人手动执行。