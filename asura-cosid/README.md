# asura-cosid

分布式 ID：**雪花号**与**号段号**两种策略，机器号不靠人工配置，重启不重号。
设计取舍写在 [doc/DESIGN.md](doc/DESIGN.md)，生产 DDL 在 [doc/schema-mysql.sql](doc/schema-mysql.sql)。

## 1. 这个模块解决什么问题

发号这件事看着简单，坑全在"多副本 + 重启"上：

- **手写 `machineId: 1` 的雪花**：单副本能跑，一扩到两个 Pod 就开始撞号，而且撞得很隐蔽——
  两个实例的 `(时间戳, 机器号, 序列号)` 全等，ID 完全一样，业务侧直到主键冲突才发现。
- **自己写"从 Redis 取一个自增当机器号"**：进程崩了不释放，机器号池迟早被占满；
  重启后拿新号，旧号上未落库的号段就成了空洞。
- **纯号段（DB 自增）**：每次取号一次 DB 往返，吞吐上不去；一次领一大段进程崩了又浪费一大截。

CosId 5 的做法是把这三件事拆开：**槽位从存储租、按 TTL 续租**（`cosid_slot`），
**号段从存储领、本地慢慢发**（`cosid_range`），两者都落在同一张 JDBC 存储里。
本模块就是把它接到 Spring Boot 4 上，并把"怎么用才对"固化成端点与测试。

## 2. 运行前提

MySQL 8.4+（表里用了 `utf8mb4_0900_bin`，8.0 之前没有这个排序规则）：

```bash
docker run -d --name asura-cosid-mysql -p 3306:3306 \
  -e MYSQL_ROOT_PASSWORD=PassW0rd321 -e MYSQL_DATABASE=asura mysql:8.4
```

`application-jdbc.yaml` 里 `stores.db.options.initSchema: true` 会在启动时建三张表——
demo 与测试用它可以，**生产要改成 false 并先跑 `doc/schema-mysql.sql`**（设计文档 D5）：
建表语句跟着 cosid 版本走，生产不该由应用在每次启动时去改 schema。

不想装 MySQL 也行，换 Redis profile（唯一前提变成一个 Redis）：

```bash
docker run -d --name asura-cosid-redis -p 6379:6379 redis:7-alpine
java -jar asura-cosid/target/asura-cosid-<版本>.jar --spring.profiles.active=redis
```

两个存储的差别与取舍见第 6 节"存储怎么选"。

## 3. 接口

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| GET | `/api/ids/snowflake` | 雪花号，返回 `id`（long）+ `text`（base62 × 11） |
| GET | `/api/ids/snowflake/batch?count=N` | 批量，`N` 取 1..1000，默认 10；返回 `ids` 与 `texts` 两个等长数组 |
| GET | `/api/ids/order` | 号段号，`text` 是 `O-` + 6 位补零 |
| GET | `/api/ids/machine` | 当前实例的槽位：槽号、namespace、剩余秒数、`floor`/`ceiling` |
| GET | `/api/ids/strategies` | 全部生成器的策略与存储画像 |

```bash
curl -s localhost:8192/api/ids/snowflake
# {"id":7264081844295831553,"text":"1mQ0vJ8tWk3"}
curl -s "localhost:8192/api/ids/snowflake/batch?count=3"
# {"ids":[7264081844295831554,...],"texts":["1mQ0vJ8tWk4",...]}
curl -s localhost:8192/api/ids/order
# {"id":101,"text":"O-000101"}
curl -s localhost:8192/api/ids/machine
# {"namespace":"asura-cosid","slot":3,"fence":1,"owner":"...","expiresAt":...,"remainingSeconds":21,"floor":0,"ceiling":4194303}
```

两处必须注意：

- **`id` 不要塞进 JS 的 `number`**。雪花号是 63 位，超过 `2^53`，前端 `JSON.parse` 后末几位会变。
  参与计算就直接用 `text`，或者让后端序列化成字符串（本项目保留 long，是因为它是内部号）。
- **`id` 与 `text` 指向同一个号**。它们由同一个 `StringIdGenerator` 的 `ids()` 与 `codec()` 产出，
  不是"取两次号"。这条有单测钉住（`IdGeneratorServiceTest#batchReturnsPairedIdsAndTexts`）。

## 4. 类与约定

| 类 | 位置 | 职责 |
| :--- | :--- | :--- |
| `AsuraCosidApplication` | `org.asura.cosid` | 启动类，无额外配置 |
| `IdGeneratorService` | `org.asura.cosid.service` | 唯一取号出口：按名字取生成器、编码、批量、槽位快照 |
| `IdGeneratorController` | `org.asura.cosid.controller` | 五个 GET 端点，只做参数接收与转发 |
| `IdView` / `BatchIdView` / `SlotView` / `StrategyView` | `org.asura.cosid.controller.dto` | record，响应形状 |
| `ApiExceptionHandler` | `org.asura.cosid.web` | ProblemDetail 统一错误体（400/404/405/415 同一套中文） |

`default` 与 `order` 两个生成器名是**配置里的名字**，不是常量表：`IdGeneratorService` 按名取，
新增生成器只改 `application.yaml`，不动 Java 代码。

## 5. 关键实现说明

**为什么 `order` 用号段而不是第二个雪花。** 两个雪花生成器共用同一个机器号（同一个 namespace
下 `machine.leased` 只租一个槽）时，它们各自维护自己的序列号：同一毫秒内两个生成器都从 0 开始发，
`(时间戳, 机器号, 序列)` 就会撞。要么给 `order` 单独租一个 namespace/槽，要么换策略。
订单号本来就需要短、连续、可读，号段是更自然的选择——顺带把两种策略都演示到了。

**为什么用 `StringIdGenerator` 而不是注入 `IdGenerator` + 自己编码。** cosid 的 `StringIdGenerator`
是个 record：`ids()` 给号、`codec()` 编码同一个号。分开注入就得自己管 codec 从哪来，
而 codec 是配置出来的（`radix`/`prefix` 链），代码里重复一份必然漂移。

**为什么 `machineSlotIsLeasedInDatabase` 断言的是"恰好一行被租走"而不是"表里只有一行"。**
`cosid_slot` 会按 `slot_limit` 预建全部槽位行（默认 10 位 = 1024 行），
真正被占用的才有 `owner_key` 与未来的 `expires_at`。断言整表 1024 行 + 已租 1 行，
才能同时钉住"预建了槽位"和"只租了一个"。

## 6. 配置项

配置拆成三份，**存储只在 profile 文件里出现**：

| 文件 | 内容 |
| :--- | :--- |
| `application.yaml` | 端口、数据源、`cosid.namespace`、两个生成器的策略与 codec（不含 store） |
| `application-jdbc.yaml` | 默认 profile：`stores.db`（type=jdbc）+ 机器号与号段指向 `db` |
| `application-redis.yaml` | `--spring.profiles.active=redis`：`stores.redis`（type=redis）+ 机器号与号段指向 `redis` |

```yaml
# application.yaml（片段）：策略与编码是业务属性，两个 profile 共用
cosid:
  namespace: asura-cosid        # 隔离一套槽位与号段
  generators:
    default:
      strategy: snowflake
      epoch: 2024-01-01T00:00:00Z
      codec:
        - radix: { radix: 62, width: 11, pad-start: true }
    order:
      strategy: segment
      step: 100
      codec:
        - radix: { radix: 10, width: 6, pad-start: true }
        - prefix: "O-"
```

```yaml
# application-jdbc.yaml（默认 profile，片段）
cosid:
  stores:
    db:
      type: jdbc                # 复用 spring.datasource 的连接池
      timeout: 2s
      options:
        initSchema: true        # 生产改 false，先跑 doc/schema-mysql.sql
  machine:
    leased:
      store: db                 # 机器号从 db 租，TTL 到期回收
  generators:
    order:
      store: db
```

```yaml
# application-redis.yaml（片段）：换成 Redis，整个应用不再需要 MySQL
cosid:
  stores:
    redis:
      type: redis
      timeout: 2s
      options:
        uri: redis://${spring.data.redis.host:127.0.0.1}:${spring.data.redis.port:6379}
  machine:
    leased:
      store: redis
  generators:
    order:
      store: redis
```

两个 profile 共用同一份生成器配置（策略、`epoch`、codec 都在 `application.yaml`），
**换存储只动 store 那两行**——这一点由 `RedisStoreEndpointsIT` 钉住，不是"看起来可以"。

`epoch` 上线后**不能再改**：改一次等于把已发出的号重排，历史号全落在新纪元之前。

### 存储怎么选

| | JDBC（MySQL） | Redis |
| :--- | :--- | :--- |
| 依赖 | `cosid-store-jdbc` + `spring-boot-starter-jdbc` + MySQL 8.4+ | `cosid-store-redis`（自带 lettuce-core，自己建连接） |
| 建表 | 要（`initSchema` 或 `doc/schema-mysql.sql`） | 不要，key 首次用到时创建 |
| 槽位行 | 按 `slot_limit`（默认 1024）预建，被租的才有 owner | 没有"预建"概念，槽位 key 按需创建 |
| 适合 | 已经有 MySQL、想少一个中间件；要 SQL 视角排查（直接查 `cosid_slot`） | 号段/槽位往返量大、或本来就有 Redis；不想要 DDL |
| 代价 | 每次领号段一次 DB 往返（step 越大越省） | Redis 抗不住要上集群时，`uri`/`cluster`/`wait` 三个 option 得跟着调 |

**切换存储不会迁移已发出的号**：号段值存在存储里，从 jdbc 切到 redis 等于换了一套号源，
号段号会从 1 重新开始。要迁移得单独搬数据，别在生产低峰之外动手。

## 7. 测试

```bash
# 单测：28 条单元测试，不启 Spring、不连库
mvn -B -o -pl asura-cosid test

# IT：15 条集成测试（jdbc 9 + redis 6），Testcontainers 起 mysql:8.4 / redis:7-alpine，走真实 HTTP
export TESTCONTAINERS_HOST_OVERRIDE=127.0.0.1   # macOS 上必须，见 TESTING.md 第 5 节
mvn -B -o -Pintegration -pl asura-cosid -Dsurefire.skip=true -DskipITs=false verify

# 跑完清容器（固定步骤，只清 Testcontainers 的）
docker rm -f $(docker ps -a --filter "label=org.testcontainers=true" --format "{{.ID}}")
```

28 条单元测试分成四组：`IdGeneratorServiceTest`（7 条，生成器怎么用、槽位字段映射、
剩余秒数钳零）、`IdGeneratorControllerTest`（6 条，五个端点 → Service 的委托 + 没有槽位抛 404）、
`ApiExceptionHandlerTest`（12 条，业务 400/404/500 与框架 400/404/405/406/415/5xx 的三件套，
以及 405 的 `Allow` 头不能被吞）、`AsuraCosidApplicationTest`（3 条，注解在、构造器无副作用、
main 只委托 `SpringApplication.run`）。

这四组把模块的单测行覆盖率从 **46.84% 抬到 100.00%**（79 行、分支 8/8）。之前的缺口很清楚：
Controller 与错误出口是 0%——它们只在 IT 里被间接走到，而 IT 要 Docker；一台没有 Docker 的机器
跑 `mvn test` 时，这个模块的 HTTP 层与错误映射等于完全没有测试。

两个 IT 类：

- `IdEndpointsIT`（9 条，jdbc profile + MySQL 容器）：两个视图同号、单调递增、批量唯一且默认 10、
  越界/非数字走同一套 ProblemDetail、`O-` 前缀与补零、槽位真的落库（1024 预建 + 1 已租）、
  两个生成器的策略、404/405 也是中文信封。
- `RedisStoreEndpointsIT`（6 条，redis profile + Redis 容器）：同一批端点换成 Redis 跑，
  并且把 `spring.datasource.url` 故意指到 `127.0.0.1:1`——**能启动并取号，就说明 cosid 没碰 MySQL**。

## 8. 踩过的坑

- **5.x 与 4.x 的配置模型完全不同**。`cosid.snowflake.*` / `cosid.segment.*` 在 5.x 已删除，
  照 4.x 文档抄 yaml 不会报错，只会静默用默认值——表现是"我明明配了 epoch，发出来的号还是从 2020 算"。
- **`cosid-store-jdbc` 不建连接池**。它只依赖 `cosid-core`，`uses the context's DataSource`：
  没有 `spring-boot-starter-jdbc` 就没有 `DataSource` bean，启动直接失败。
- **`stores.db` 不必再写 url/username/password**。写了会走它自己的 `DriverManagerDataSource`，
  绕开 Hikari，池参数（`maximum-pool-size`）全部失效。
- **`cosid-slot` 的键列是 `utf8mb4_0900_bin`（NO PAD）**。手工建表时抄成 `utf8mb4_general_ci`，
  `Order` 与 `order` 会变成同一个 key，号段被另一个租户悄悄吃掉。
- **redis store 的 `uri` 是裸连接串**，不是 Spring 的 `spring.data.redis.*`。它自带 lettuce、自己建连接，
  写错（少 `://`、漏端口）报的是 lettuce 的 URI 解析异常，看不出跟配置有关。
- **两个 store 可以同时声明**（`stores` 是 Map），但只有被 `machine.leased.store` 与
  `generators.<name>.store` 引用的那个会被用到；jdbc store 一旦被引用就会执行 `initSchema`，
  所以"想只切一半"的写法（机器号留 jdbc、号段走 redis）会导致启动仍要连 MySQL。
- **cosid 5 要求 Java 21+、Boot 4.1.2+**，Boot 4.0.x 不支持（官方 D49）。本项目是 Java 25 + Boot 4.2.1，正好在支持区间。