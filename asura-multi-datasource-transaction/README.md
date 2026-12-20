# asura-multi-datasource-transaction

跨 MySQL 与 MongoDB 的事务示例：一个方法里同时写关系库和文档库，任一失败两边都回滚。

## 1. 这个模块解决什么问题

- Spring 有多个事务管理器时，`@Transactional` 到底走哪一个；
- 怎么用一个 `@MultiTransactional` 注解把两个管理器一起开、一起提交、一起回滚；
- 为什么"异常被 catch 掉了"等于事务没回滚（本模块原代码就踩了这个坑）；
- 跨库事务在测试里怎么写（MySQL 容器 + Mongo 副本集容器同时起）。

## 2. 运行前提

能开事务的 MongoDB **必须是副本集或分片集群**，单机 standalone 一开事务就报
`Transaction numbers are only allowed on a replica set member or mongos`。

```bash
docker run -d --name asura-md-mysql -p 13306:3306 \
  -e MYSQL_ROOT_PASSWORD=asura -e MYSQL_DATABASE=asura_test -e TZ=Asia/Shanghai mysql:8.4

docker run -d --name asura-md-mongo -p 27017:27017 mongo:7 --replSet rs0 --bind_ip_all
docker exec asura-md-mongo mongosh --quiet --eval 'rs.initiate()'

docker exec -i asura-md-mysql mysql -uroot -pasura asura_test \
  < asura-multi-datasource-transaction/src/main/resources/db/schema-mysql.sql
```

`-e TZ=Asia/Shanghai` 别省：MySQL 容器默认 `SYSTEM` 时区是 UTC，
`create_time` 的 `CURRENT_TIMESTAMP` 会按 UTC 落库，查出来比本地时间早 8 小时。

然后：

```bash
mvn -pl asura-multi-datasource-transaction -am clean package -DskipTests=true
DB_URL='jdbc:mysql://127.0.0.1:13306/asura_test?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=Asia/Shanghai' \
DB_USERNAME=root DB_PASSWORD=asura \
MONGO_URI='mongodb://127.0.0.1:27017/asura_test?directConnection=true' \
java -jar asura-multi-datasource-transaction/target/asura-multi-datasource-transaction-1.4.0-SNAPSHOT.jar
```

端口 8145（原来写 8080，与 `asura-admin` 冲突）。

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/platform-salary-item?itemCode=&itemName=` | 写一条薪资项，正常提交；`itemCode` 空或超 20 字符、`itemName` 超 200 字符 → `400`；编码重复 → `409` |
| `GET` | `/platform-salary-item/{itemCode}` | 查询，查不到返回 404 |
| `POST` | `/platform-salary-item/rollback?itemCode=&itemName=` | 写入后抛异常，用于观察回滚 |
| `POST` | `/platform-salary-item/rename?itemCode=&itemName=` | 改名；编码不存在 → `404` |
| `POST` | `/platform-salary-item/rename/rollback?itemCode=&itemName=` | 改名后抛异常，用于观察更新回滚 |
| `POST` | `/platform-salary-item/mysql?itemCode=` | 只写 MySQL |
| `POST` | `/platform-salary-item/mongo` | 只写 MongoDB |
| `POST` | `/platform-salary-item/aggregate?itemCode=&failAfter=` | 跨库写，`failAfter=true` 时两边回滚 |

## 4. 类的分工

| 类 | 职责 |
| --- | --- |
| `annotation/MultiTransactional` | 标记方法需要哪几个事务管理器 |
| `aop/MultiTransactionAop` | 按注解名单依次开启，逆序提交，任一失败全部回滚 |
| `config/DataSourceConfig` | `dataSourceTransactionManager`（`@Primary`）+ `mongoTransactionManager` |
| `service/PlatformSalaryItemService` | 薪资项的增改查，`@Transactional` |
| `service/MysqlService` | 只写 MySQL |
| `service/MongoService` | 只写 MongoDB |
| `service/AggregateService` | 跨两个库的聚合写入，本模块的核心示例 |
| `exception/ResourceNotFoundException` | "这条数据不存在"，HTTP 层据此回 404 |
| `controller/ApiExceptionHandler` | 业务异常 → 状态码：404 / 400 / 409 |

## 5. 关键实现说明

**异常被 catch 掉，`@Transactional` 就是摆设。** 原 `addItem()` 是这样写的：

```java
@Transactional(rollbackFor = Exception.class)
public boolean addItem() throws Exception {
    try {
        save(item);
        throw new Exception();
    } catch (Exception e) {
        e.printStackTrace();   // 异常在这里被吞掉
    }
    return true;               // Spring 看到的是"正常返回"，于是照常提交
}
```

方法把异常吃掉了，Spring 认为调用成功，回滚从来没生效过。现在失败路径直接把异常抛出去，
`createAndFail` / `renameAndFail` 两个方法专门用来在测试和冒烟里验证这一点。

**跨库的"聚合写入"原来永远走失败分支。** 原 `AggregateService` 在方法末尾硬编码
`throw new Exception()`，成功路径根本不存在。现在改成 `aggregate(itemCode, failAfter)`，
`failAfter` 由调用方传，两种结局都能演示也能断言。

**手动 `getTransaction`/`commit` 会破坏事务传播。** 原 `MysqlService` 自己从管理器里拿事务并提交，
一旦外层已经有事务，内层这次 `commit` 会把外层一起提交掉。改用 `@Transactional`（默认 `REQUIRED`），
嵌套时自动参与外层。

**`@MapperScan` 包名是作者旧项目包。** 原来写 `com.spring.boot.multi.datasource.transaction.dao.mapper`，
扫出来是空的，`PlatformSalaryItemMapper` 从未注册成 bean，启动必报
`No qualifying bean of type PlatformSalaryItemMapper`。已改为 `org.asura.multi.datasource.transaction.dao.mapper`。

**配置里曾有别人的内网地址和明文口令。** 原 `spring.datasource.url` 指向 `192.168.81.129:3306`、
口令 `.PassW0rd,321` 直接写在版本库里，还套了一层 `jdbc:p6spy:` 前缀但没有任何 p6spy 配置。
现在全部改成 `${DB_URL}` / `${MONGO_URI}` 占位符，默认值指向本机；p6spy、代码生成器
（`mybatis-plus-generator` / `velocity` / `freemarker`）这几个没用上的依赖一并删掉。

**没启用的插件 bean 已删除。** `MybatisPlusConfig` 里声明了租户、SQL 规范、防全表删除三个插件，
但 `addInnerInterceptor` 全被注释掉了——bean 建出来没人用，还容易让人误以为租户隔离已生效。
租户插件的 `ignoreTable()` 恒返回 `false`，而表里没有 `tenant_id` 列，谁打开注释谁炸。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8145` | |
| `spring.datasource.url` | `${DB_URL:jdbc:mysql://localhost:3306/artanis?...}` | |
| `spring.datasource.username` | `${DB_USERNAME:root}` | |
| `spring.datasource.password` | `${DB_PASSWORD:}`（空） | 不再有明文口令 |
| `spring.mongodb.uri` | `${MONGO_URI:mongodb://localhost:27017/artanis}` | Boot 4 前缀是 `spring.mongodb.*`，不是 `spring.data.mongodb.*` |

注意 `spring.datasource.password` 默认是**空串**，本机 Docker 起的 MySQL 要传 `DB_PASSWORD`，
否则启动成功、第一次查询才报 `Access denied`。

## 7. 测试

```bash
mvn -B -pl asura-multi-datasource-transaction -am -Dtest='!*IT' \
    -Dsurefire.failIfNoSpecifiedTests=false verify -Pcoverage       # 纯单元，约 10 秒
mvn -B -pl asura-multi-datasource-transaction -am -Dtest='*IT' \
    -Dsurefire.failIfNoSpecifiedTests=false -DskipITs=false verify -Pintegration  # 集成，需要 Docker

# 跑完必须清掉测试容器（只清 testcontainers 标签，别动自己的库）
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

**行覆盖 192/192 = 100%，分支 50/50，方法 54/54，类 12/12，共 59 条单元测试。** 集成测试继承 `asura-test` 的 `AbstractMySQLMongoIntegrationTest`
（MySQL 8.4 + Mongo 7 副本集，JVM 级单例，Docker 不可用时跳过）。DDL 用 `@Sql` 执行
`db/schema-mysql.sql`，每个用例前 `delete from` + `dropCollection` 清场。

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `MultiTransactionAopTest` | 16 | 纯单元 | 全部提交、逆序提交、失败全回滚、第二个管理器取不到时回滚已开启的、未配置管理器时直接放过、回滚自身报错不覆盖业务异常、**提交阶段失败要回滚剩下的**、重复/空白/null 管理器名被拒、`@Order` 落在 `ExposeInvocationInterceptor` 之后、切点方法可调用、**外层已有事务时延迟提交 / 外层回滚时回滚 / 没有新事务时不注册回调 / 延迟提交失败只记日志** |
| `PlatformSalaryItemServiceTest` | 13 | 纯单元 | 回读而非返回入参、插入 0 行时不假装成功、失败路径异常必须冒出去、改名走 `updateById` 并保留 version、**乐观锁返回 false 必须报错**、编码不存在抛 `ResourceNotFoundException`、查询条件带编码、**itemCode/itemName 超长在入库前拒（含正好等于列宽的边界）**、**空编码拒、空名称放过** |
| `PlatformSalaryItemControllerTest` | 9 | 纯单元 | 各端点转发、两个 rollback 端点纯转发、异常不被 catch、`get` 命中 200 / 未命中 404 |
| `AggregateServiceTest` | 7 | 纯单元 | 跨库写的先后顺序、`failAfter` 抛异常、批量写 3 行 + 1 文档、**空数组在写任何库之前就被拒**、MysqlService 只碰 MySQL |
| `MongoServiceTest` | 3 | 纯单元 | 集合名、文档里的租户/公司/月份维度、`count` 查的集合 |
| `DataSourceConfigTest` | 3 | 纯单元 | 两个事务管理器包的是传入的数据源/工厂、分页按 MySQL 方言 + 乐观锁插件已挂 |
| `AsuraMultiDatasourceTransactionApplicationTest` | 1 | 纯单元 | `main` 把启动类交给 `SpringApplication.run` |
| `ApiExceptionHandlerTest` | 7 | 纯单元 | 404 / 400 / 409 / 其它完整性错误 400（带数据库原话）/ 无 message 时兜底 / 业务中途失败 500 且不回传内部细节 |
| `AsuraMultiDatasourceTransactionIT` | 9 | 集成 | 写入提交、写入回滚、改名回滚、只写 MySQL、只写 Mongo、跨库提交、跨库回滚、批量写、**外层已有 MySQL 事务时失败，Mongo 不留孤儿文档** |
| `PlatformSalaryItemApiIT` | 5 | 集成（MockMvc + 真库） | 正常创建回读默认值、改名不存在 404、itemCode 超长 400 且不落库、重复编码 409 且不覆盖原值、跨库写失败 500 且库里无残留 |

**单测与 IT 的分工**：事务是否真的两头一起回滚，只有 IT 能证（Mongo 事务依赖副本集）；
单测只盯"编排顺序"（哪个管理器先开、先提交）与"方法体自己干了什么"（异常有没有被吞、是否回读）。
补测时踩到一个覆盖率假象：`createAndFail` / `renameAndFail` 这类"只有一条转发语句、且必然抛异常"的方法，
方法尾指令永远执行不到，覆盖率会一直显示未覆盖——拆出一条"服务不抛时端点正常返回"的用例才算覆盖到位。

## 8. 踩过的坑

- **`@Primary` 决定默认管理器。** 不写 `transactionManager` 的 `@Transactional` 走 `@Primary` 那个；
  正因如此 `AggregateService` 内部调 `PlatformSalaryItemService.create()` 时，MySQL 事务按 `REQUIRED`
  参与切面已经开启的那个，不会新开一个。
- **Mongo 事务只在副本集可用**，`docker run mongo:7` 不加 `--replSet` + `rs.initiate()` 就报
  `Transaction numbers are only allowed on a replica set member or mongos`。
- **副本集初始化时 host 必须能从客户端解析。** 用端口映射（`-p 17017:27017`）却不改容器内端口，
  `rs.initiate` 会报 `No host described in new configuration ... maps to this node`；
  要么容器内也监听同一端口，要么连接串加 `directConnection=true`。
- **MySQL 容器默认 UTC**，`CURRENT_TIMESTAMP` 落的是 UTC 值，比本地早 8 小时。测试断言只用差值，
  不受影响；人肉看数据时容易误判。
- **返回 null 不是 404。** Controller 直接返回查询结果，查不到时是 `200` + 空 body，
  调用方没法区分"没有"和"出错"。改成 `ResponseEntity` 后才是 404。
- **`save()` 之后实体里仍是 `null`。** `create_time`、`version`、`is_active` 都是数据库默认值，
  不回读的话接口返回一串 `null`，看起来像没写进去。
- **提交阶段失败原来什么都不回滚。** `commitAll(started)` 写在 `try` 外面，只要有一个 `commit` 抛异常，
  循环就断了：已提交的回滚不了（没有 XA），**剩下的既没提交也没回滚**，`TransactionSynchronization`
  和连接一直挂在当前线程上，后续请求会复用这个脏事务。现在提交也在 `try` 里，deque 里剩下的
  （正好是还没提交的那些）由 `catch` 统一回滚，并且记一条 error 说明"已提交几个、剩余几个"。
- **`@Order(HIGHEST_PRECEDENCE)` 会让 `@annotation` 参数绑定直接炸。** 想给切面排最外层，
  写了 `HIGHEST_PRECEDENCE`，启动正常、纯单元全绿，一到集成测试就报
  `Required to bind 2 arguments, but only bound 1 (JoinPointMatch was NOT bound in invocation)`——
  Spring 的 `ExposeInvocationInterceptor` 占 `HIGHEST_PRECEDENCE + 1`，负责把当前 `MethodInvocation`
  放进线程变量，切面的注解参数绑定靠它取。抢到它前面就取不到。改成 `HIGHEST_PRECEDENCE + 10`。
- **`updateById` 的返回值不能不看。** 实体上有 `@Version`、插件也挂了，但 `UPDATE ... WHERE version = ?`
  影响 0 行时 MyBatis-Plus 只返回 `false`，不抛异常。原 `rename` 忽略返回值，并发改名"改失败了"
  和"改成功了"表现完全一样。现在返回 `false` 就抛 `OptimisticLockingFailureException` 并带上 version。
- **`saveItemData()` 传空数组只写 Mongo。** 循环 0 次，然后照样写一条 Mongo 记录——MySQL 一行没有，
  接口返回成功。等于造了半条数据。现在空数组（含 `null`）在写任何库之前就拒绝。
- **`@Inherited` 标在方法注解上是摆设。** 它只对类继承生效。`@Target(METHOD)` + 切点
  `@annotation` 已经决定了"只能标在方法上、标在类上不生效"，留着 `@Inherited` 只会误导。
- **外层还有事务时，本切面自己提交 Mongo = 孤儿文档。** 被 `@MultiTransactional` 标记的方法外面若套着
  `@Transactional`（默认走 MySQL 管理器），MySQL 那一侧是"参与"、Mongo 一定是"新建"。原实现照常提交，
  外层随后回滚 MySQL，结果就是 **MySQL 没行、Mongo 有文档**——实测能稳定复现（`ITEM_009`：
  `expected: <0> but was: <1>`）。现在切面在**开启任何事务之前**采样
  `TransactionSynchronizationManager.isActualTransactionActive()`，边界不在本层时把新建的事务注册到
  外层 `afterCompletion`：外层提交才补提交，外层回滚就跟着回滚，补提交失败只记 error（没有 XA，
  这是能拿到的最好结果），绝不静默留下半条数据。
- **`Double` 那类"能解析就放行"的问题这里换成"能存下就放行"。** `item_code varchar(20)`、
  `item_name varchar(200)`，超长时 MySQL 抛 `Data too long`，应用层是 500——客户端自己就能改的错误。
  现在在 service 入口按列宽校验（含"正好等于 20 要通过"的边界用例）。
- **`IllegalArgumentException` 一律 500 也是一种错。** 改名不存在的编码、编码超长、重复创建，原来全是 500。
  现在 `ApiExceptionHandler` 把它们分成 404 / 400 / 409；注意 `DuplicateKeyException` 是
  `DataIntegrityViolationException` 的子类，两个 handler 都要保留，否则重复创建会退化成 400。
- **管理器名写成重复的，会在提交时炸。** 同一个名字写两遍，同一个管理器开两次事务、提交两次，
  第二次 `commit` 抛 "Transaction is already completed"——一个配置笔误变成运行期异常。
  现在开启前就校验"非空白 + 不重复"，报错信息直接指向注解。