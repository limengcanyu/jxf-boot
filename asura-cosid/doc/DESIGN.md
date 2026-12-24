# asura-cosid 设计文档

> 状态：设计定稿（1.6.5 周期）。实现、测试、验收的结果记在本文件末尾与 `MODULE_REVIEW.md`。
> 一句话目标：**在这个仓库里把"分布式 ID"这一件事讲清楚，并且是能在 Boot 4.2 + Java 25 上真跑起来的版本。**

## 1. 目标

1. 演示两类主流发号策略在同一个应用里共存：
   - **SnowflakeId**（时间戳 + 机器位 + 序列）——本地生成、无网络 IO、趋势递增；
   - **SegmentId**（号段/segment）——从中心存储一次领一段，本地分配，单调递增。
2. 演示"分布式 ID 交给前端"这件容易被忽略的事：63 位 `long` 超过 JS 的
   `Number.MAX_SAFE_INTEGER`（2^53-1），直接返回数字会让前端静默丢精度。本模块所有对外
   接口都同时提供 `long` 与字符串两种视图。
3. 演示机器位（machineId / workerId）**不再靠人工配置**：由中心存储租用 + 续租 + 回收。
4. 把踩过的坑写下来（Boot 4 兼容性、表结构、时钟回拨、epoch 选型），别人复制配置时不必重踩。

## 2. 非目标

- 不追求"把 cosid 所有特性演示一遍"（不做 Zookeeper / Mongo / Remote 存储、不做 cosid-server、
  不做 `@CosId` 字段自动填充与 MyBatis 集成）。一个技术点一个模块，本模块只讲发号。
- 不封装成 starter。仓库里 `asura-custom-starter` 已经演示"怎么写 starter"，
  这里要演示的是"怎么用"，多一层封装反而看不清 cosid 自己的配置。
- 不做压测。并发正确性用并发唯一性用例证明，吞吐数字留给真实项目。

## 3. 为什么用 cosid，而不是自己写一个 Snowflake

自己写一个 60 行的 Snowflake 并不难，难的是它周边那些"上线才会疼"的部分：

| 问题 | 自己写的常见状态 | cosid 的做法 |
| :--- | :--- | :--- |
| 机器位从哪来 | 配置文件里写死 `workerId: 1`，扩副本时撞号 | 从中心存储**租用槽位**，带 TTL 与续租，实例挂掉后槽位可回收 |
| 时钟回拨 | 抛异常让调用方傻眼，或直接不管 | `ClockSyncSnowflakeId` 等时钟追上来再发；启动期回拨用槽位里记的 `lastTimestamp` 兜 |
| 位分配调整 | 改常量、改代码 | 配置 `time-bits / node-bits / seq-bits`，还提供 JS 安全的预设 |
| 号段模式的表 | 自己设计、自己处理并发 | `cosid-store-jdbc` 自带 schema（`cosid_range` / `cosid_slot` / `cosid_namespace`） |
| 给前端的字符串形态 | 各处自己 `String.valueOf` | codec 链：`radix` / `prefix` / `friendly` 组合 |

结论：选 cosid。它在这个问题上已经踩完了我们正要踩的坑。

## 4. 版本前置（这是本模块的第一条坑）

cosid 5.x 的官方前置条件写得非常明确：

> CosId 5 needs **Java 21** or later. With Spring Boot it needs **Boot 4.1.2** or later；Boot 4.0.x is not supported.

本仓库：Java **25**、Spring Boot **4.2.1** —— 满足。但这个条件很新（4.1.2 是 2026 年底的版本），
意味着**网上大量 cosid 教程里的依赖坐标和配置写法都是 4.x 的，直接抄会失败**：

- 4.x：`cosid-spring-boot-starter` + `cosid-spring-redis` / `cosid-jdbc`，配置是
  `cosid.namespace` / `cosid.snowflake.*` / `cosid.segment.*`；
- 5.x：只有一个 starter，存储拆成 `cosid-store-jdbc` / `-redis` / `-mongo` / `-zookeeper` / `-remote`，
  配置改成 `cosid.stores.<name>` + `cosid.machine.leased` + `cosid.generators.<name>`。

本模块按 5.x 写。5.1.2 的 `cosid-spring-boot-autoconfigure` 编译时依赖 `spring-boot-autoconfigure 4.2.1`，
与本仓库的 Boot 版本正好对齐——这不是巧合，是选这个版本的理由。

## 5. 两种策略，各自的位置

| | SnowflakeId（`default`） | SegmentId（`order`） |
| :--- | :--- | :--- |
| 生成位置 | 纯本地，零 IO | 本地分配，段用尽时一次 IO |
| 依赖 | 本地时钟 + 启动时租一次槽位 | 中心存储必须可用 |
| 单调性 | 单实例严格递增，全局趋势递增 | 单实例严格递增，全局趋势递增（段越大越乱序） |
| 适合 | 订单号、消息 ID、任何要"看起来按时间有序"的地方 | 只要唯一、不要求时间语义的地方（流水号、批次号） |
| 不适合 | 时钟不可信的环境（容器被频繁暂停/迁移） | 中心存储成为单点又不可接受时 |

位分配用默认的 41/10/12：41 位毫秒时间戳 ≈ 69 年，10 位机器 = 1024 个副本，12 位序列 = 单机 409.6 万 ID/秒。
`epoch` 用库里统一约定的 `2024-01-01T00:00:00Z`（写成 ISO-8601 让 cosid 自己换算，
比手算毫秒数少一次算错的机会）。

## 6. 五个关键决策

**D1：机器位用"租用（leased）"，不用手工配置。**
`cosid.machine.leased.store = db` 表示槽位从 JDBC 存储租，默认 10 位槽、TTL 30 秒、每 TTL/3 续租一次。
实例正常关闭会释放槽位并把 `lastTimestamp` 留在 `cosid_slot` 表里，下一个拿到该槽的实例从这里起算，
所以**重启也不会发重号**——这一点是本模块 IT 要钉住的核心行为。手工 `machineId` 只在单副本时成立，
一旦扩副本就是定时炸弹。

**D2：给前端的数字必须是字符串。**
Snowflake 的 63 位 `long` 超过 JS 安全整数范围，`JSON.parse` 之后末几位会被抹平（不是报错，是**静默错**）。
本模块 `GET /api/ids/snowflake` 返回 `{"id": 123..., "text": "..."}`，两者都给出，调用方按场景选；
`GET /api/ids/snowflake/text` 只返回字符串，演示"前端专用"的形态。

**D3：codec 用 `radix 62 / width 11`，不用 `friendly`。**
`friendly` 形态是 `{timestamp}-{machineId}-{sequence}`，人类可读但会把内部结构暴露给外部
（谁能反推你的机器数量和时间）。base62 定长 11 位足够短、不透明、可排序性保留。

**D4：号段 `step` 取 100，不取大值。**
段越大，多实例之间越乱序（各实例持有不同段）。演示场景 step=100，一次 IO 换 100 个号，
`lookahead`（默认 1s）保证快用完时提前预取，调用方看不到 IO 抖动。

**D5：生产不靠 `initSchema`。**
`options.initSchema: true` 只是让 demo 开箱能跑，它会在启动时建三张表并处理版本差异（加列/加索引）。
生产应该在发布流程里跑 `doc/schema-mysql.sql`（从 cosid 的 `schema-mysql.sql` 原样取来），
应用账号只给 DML 权限。这也是本模块把 schema 抄一份进仓库的原因：**表结构是契约，不该只存在于 jar 里**。

## 7. 表结构（cosid 5 的 JDBC 存储）

三张表，职责很清晰：

| 表 | 作用 | 关键列 |
| :--- | :--- | :--- |
| `cosid_range` | 号段。每个 key 一行，记下一个可用值 | `range_key`（PK，形如 `namespace/name`）、`next_value`、`sealed` |
| `cosid_slot` | 机器槽位。`namespace + slot` 唯一 | `owner_key`（谁持有）、`incarnation`、`expires_at`、`floor_ms` / `ceiling_ms` / `next_floor_ms`（时间窗，防回拨） |
| `cosid_namespace` | 命名空间的槽位上限与容忍度 | `slot_limit`、`tolerance_ms`、`slot_offset` |

两个设计细节值得记住：

1. **key 用二进制排序规则**（`utf8mb4_0900_bin`，NO PAD），`Order`、`order`、`order ` 是三个不同的 key。
   换成默认的 `utf8mb4_0900_ai_ci` 就会出现"两个业务共用一个号段"，而且很难查。
2. **`cosid_slot` 只增不删**（cosid 的设计决定 D23），槽位靠 `expires_at` 过期回收。
   运维上不要写"清理历史槽位"的定时任务。

## 8. 对外接口

| 方法 | 路径 | 说明 |
| :--- | :--- | :--- |
| GET | `/api/ids/snowflake` | 单个 Snowflake，返回 `id`（long）+ `text`（base62 11 位） |
| GET | `/api/ids/snowflake/batch?count=N` | 批量，`count` 限 1~1000，返回 long 与 text 两个数组 |
| GET | `/api/ids/snowflake/text` | 只返回字符串（"给前端"的形态） |
| GET | `/api/ids/order` | 号段 ID，返回 `id` + `text`（`O-` 前缀 + 6 位补零） |
| GET | `/api/ids/machine` | 当前实例的槽位信息（槽号、命名空间、TTL 内剩余时间），排障用 |
| GET | `/api/ids/strategies` | 两种策略的静态说明（位分配、适用场景），给前端/文档看 |

错误语义沿用仓库约定：`count` 越界 → 400 且错误体形状与其它模块一致；存储不可用 → 503 + `errorCode`。

## 9. 配置（dev 默认连本地 MySQL，IT 由 Testcontainers 覆盖）

```yaml
cosid:
  namespace: asura-cosid
  stores:
    db:
      type: jdbc
      timeout: 2s
      options:
        initSchema: true     # 仅 demo；生产跑 doc/schema-mysql.sql
  machine:
    leased:
      store: db
  generators:
    default:
      strategy: snowflake
      epoch: 2024-01-01T00:00:00Z
      codec:
        - radix: { radix: 62, width: 11, pad-start: true }
    order:
      strategy: segment
      store: db
      step: 100
      codec:
        - radix: { radix: 10, width: 6, pad-start: true }
        - prefix: "O-"
```

### 9.1 存储可替换（D6，已用 IT 验证，不只是"设计上可以"）

配置拆成三份，存储只在 profile 文件里出现：

| 文件 | 内容 |
| :--- | :--- |
| `application.yaml` | 端口、数据源、namespace、两个生成器的策略与 codec（**不含 store**） |
| `application-jdbc.yaml` | 默认 profile：`stores.db` + `machine.leased.store=db` + `order.store=db` |
| `application-redis.yaml` | redis profile：`stores.redis` + `machine.leased.store=redis` + `order.store=redis` |

为什么不把两套 store 都塞进 `application.yaml` 再用条件开关：
cosid 的 `stores` 是 Map，声明了不代表使用，但**被引用的 jdbc store 会在启动时执行 `initSchema`**——
只要它还挂在 `machine.leased.store` 上，redis profile 就仍然需要 MySQL，"不依赖 MySQL"这句话就成空话。
把引用关系搬进 profile 文件，才做到"切 profile = 切存储"。

三条必须记住的差异：

1. `uri` 是裸连接串（`redis://host:port`），不是 `spring.data.redis.*`；redis store 自带 lettuce，
   不复用 Spring 的 `RedisConnectionFactory`。IT 里用占位符 `redis://${spring.data.redis.host}:${spring.data.redis.port}`
   接 Testcontainers 注入的属性——绑定时解析，不需要在测试里手拼字符串。
2. Redis 没有"预建 1024 个槽位行"这回事，`/api/ids/machine` 语义不变但分配顺序与 JDBC 不同，
   所以 IT **不断言槽号具体值**，只断言"有槽、区间合理、namespace 正确"。
3. 切存储不迁数据：号段值存在存储里，jdbc→redis 等于换号源，号段号从 1 重新开始。

验证方式（`RedisStoreEndpointsIT`，6 条）：真起 `redis:7-alpine`，同时把 `spring.datasource.url`
指到 `127.0.0.1:1`（必然连不上）。如果 cosid 在 redis profile 下还引用 DataSource，
`initSchema` 会失败、上下文起不来；能启动并正常发号，就证明"换存储只改配置"成立。

## 10. 验收标准

一个组件做完要过四关，缺一条都算没做完：

1. **设计**：本文件定稿（含非目标与已知风险）。
2. **开发**：模块能独立启动（端口 8192），六个接口按上表工作；`mvn -pl asura-cosid -am install` 通过。
3. **测试**：
   - 单测覆盖不依赖数据库的部分（参数校验、响应组装、codec 形态、策略说明）；
   - IT 用 Testcontainers MySQL，至少钉住四条行为：
     a. 并发发 2000 个 Snowflake，**无重复**、且时间戳部分可解析；
     b. 号段 ID 在同一实例内**严格递增**；
     c. 同一命名空间内**第二个上下文**启动时拿到不同的槽位（`cosid_slot` 里至少两行有 owner）；
     d. 重启后不断号：先在库里写入 `next_value`，新上下文起的号段从该值之后开始。
4. **验收**：`./scripts/healthcheck.sh asura-cosid --with-it` 全 PASS；README 里的测试条数与
   `target/*-reports` 一致（`check-doc-numbers.sh` 无提示）；`ARCHITECTURE.md` 模块表与端口表更新；
   全仓 `install` 与单测回归通过。

## 11. 已知风险与不做的取舍

| 风险 | 说明 | 本模块怎么处理 |
| :--- | :--- | :--- |
| 时钟回拨 | Snowflake 依赖本地时钟。运行期回拨 cosid 会等时钟追上；**启动期**回拨靠槽位里的 `lastTimestamp` 判断 | 用 `leased` 槽位（SQL 里存了时间窗），并在 IT 里验证"重启不重号" |
| 槽位 TTL 与长 GC | TTL 30 秒、每 10 秒续租。STW 超过 TTL 时槽位可能被别人租走，导致两实例同槽 | 用 `tolerance_ms`（命名空间级容忍度）+ 生产建议调大 TTL；本模块只演示默认值 |
| epoch 选错 | epoch 定在"未来"会让时间戳为负 | epoch 固定 2024-01-01，写在配置里且进版本控制，不做成环境变量 |
| 号段乱序 | 多实例各持一段，全局不严格有序 | 文档写明"趋势递增"，需要严格有序的业务改用 Snowflake 或单实例发号 |
| MySQL 特定 | schema 用了 `utf8mb4_0900_bin`，MySQL 8.0+ 才有 | 镜像与本地库都要求 8.4（仓库统一的 MySQL 版本） |

明确不做：Redis 号段与 Redis 槽位（需要再起一个容器、收益只是演示另一种存储）、
`cosid80`（80 位文本 ID，与"给前端字符串"这个结论重复）、Zookeeper 存储（本仓库没有 ZK 场景）。