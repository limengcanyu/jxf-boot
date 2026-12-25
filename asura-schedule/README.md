# asura-schedule

Quartz 的示例：一个结算批处理任务，覆盖真实项目里最容易出事的四件事——
任务持久化（重启不丢）、禁止并发重入、失败重试有上限、运维能暂停/补跑。

- 端口：**8102**
- JobStore：**JDBC**（真实 MySQL 8.4，`QRTZ_*` 表真实存在）
- 入口：`GET /api/jobs`、`POST /api/jobs/{jobName}/run-once`、`GET /api/settlements/summary`

## 1. 目录结构

```
org.asura.schedule
├── AsuraScheduleApplication        启动类
├── config/
│   ├── ScheduleProperties          schedule.settlement.*（cron、时区、批量、重试上限）
│   └── QuartzJobConfig             ApplicationRunner 里幂等注册任务
├── domain/                         SettlementRecord（不可变 record）、SettlementStatus
├── persist/InMemorySettlementRepository  待结算数据（换库只换这个类）
├── service/
│   ├── SettlementService           批处理：逐条兜异常、失败计数、超限转 DEAD
│   ├── SettlementJobAdmin          注册/暂停/恢复/立即执行/状态查询
│   └── JobExecutionRecorder        最近执行记录 + 并发计数（供 API 与测试断言）
├── exception/                      SettlementException、JobNotRegisteredException
├── job/SettlementJob               @DisallowConcurrentExecution + @Async 无关的纯 Quartz Job
└── web/                            Controller + dto + ProblemDetail 处理器
```

`SettlementService` 是纯业务，完全不认识 Quartz——所以它能脱离调度框架单测（`SettlementServiceTest` 7 条不启 Spring）。
Job 只做三件事：记开始、调 service、在 `finally` 里记结果。

## 2. 启动

先起库（`application.yml` 默认连本机 3306 的 `asura_schedule`，账号 `root/PassW0rd321`）：

```bash
docker run -d --name asura-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
mvn -pl asura-schedule -am spring-boot:run
```

启动约 4 ~ 5 秒（含 Quartz 建表）。日志里能看到三行，缺一行就说明没生效：

```
已注册任务 job=asura.settlementJob
已挂载 cron 触发器 cron=0/2 * * * * ? 下次触发=Tue Dec 08 19:51:14 CST 2026
结算任务执行完成 job=settlementJob processed=5 succeeded=3 failed=2 trigger=settlementJobTrigger
```

`QRTZ_JOB_DETAILS`、`QRTZ_TRIGGERS`、`QRTZ_LOCKS` 这些表在 MySQL 里是真实存在的（`initialize-schema: always` 用
Quartz 官方的 `tables_mysql_innodb.sql` 自动建），不是 `RAMJobStore` 的内存结构。

## 3. 接口

### 任务状态

```bash
curl -s localhost:8102/api/jobs
```

```json
{"jobName":"settlementJob","cron":"0/2 * * * * ?","triggerState":"NORMAL",
 "nextFireTime":"2026-12-08T11:51:20Z","previousFireTime":"2026-12-08T11:51:18Z",
 "recentExecutions":3,
 "lastExecution":{"startedAt":"2026-12-08T11:51:18.008314Z","costMillis":147,
                  "processed":2,"succeeded":2,"failed":0,
                  "error":null,"workerThread":"asura-schedule_Worker-3"}}
```

`processed` 是"这轮取到几条"，`succeeded`/`failed` 才是"其中成了几条"。一批 5 条全失败时
记录长这样：`processed=5, succeeded=0, failed=5, error=null`——`error` 为 null 表示任务没抛异常，
不代表数据结算成功。盯 `failed` 才知道下游真的在干活。

`triggerState` 是 Quartz 自己的状态机：`NORMAL` 正常挂着、`PAUSED` 已暂停、`BLOCKED` 上一轮还在跑
（`@DisallowConcurrentExecution` 的直接表现）、`NONE` 没挂触发器、`COMPLETE` / `ERROR` 跑完或出错。

`nextFireTime` 只在**真会再触发**时才有值（`NORMAL` / `BLOCKED`）。`PAUSED` 后它是 `null`：
Quartz 暂停触发器时并不会把 `CronTrigger` 上算好的下次时间清掉，原样透出来会是一个
**已经过去的时刻**——运维看到 `PAUSED` + `nextFireTime=11:12:20`（而当下 11:12:29）只会判断
"任务卡住了/漏跑了"，跑去手工补跑，真因却是有人按了暂停。`BLOCKED` 保留时间是为了让监控知道
"只是这一轮挡住，下一轮还在"。

### 手动补跑 / 暂停 / 恢复

```bash
curl -X POST localhost:8102/api/jobs/settlementJob/run-once   # 202
curl -X POST localhost:8102/api/jobs/settlementJob/pause      # 200，triggerState 变 PAUSED
curl -X POST localhost:8102/api/jobs/settlementJob/resume     # 200，回到 NORMAL
```

`run-once` 返回 202：任务已提交给调度器，执行结果要去 `lastExecution` 里看。

### 结算单

```bash
curl -s 'localhost:8102/api/settlements?status=DEAD'
curl -s localhost:8102/api/settlements/summary
curl -X POST localhost:8102/api/settlements/reset   # 重置为种子数据，方便反复演示
```

种子数据 6 条，其中 `ORD-1004ERR`、`ORD-1005ERR` 两笔必然失败（模拟通道拒绝对账）。
`batch-size=5` 时跑三轮的结果：

```json
{"counts":{"PENDING":0,"DONE":4,"FAILED":0,"DEAD":2},"total":6}
```

第一轮取 5 条（成功 3、失败 2），第二轮取剩下 1 条成功 + 2 条失败的（成功 1、失败 2 → 转 DEAD），
第三轮没有可取的（返回空批次）。所以 4 条 DONE、2 条 DEAD、attempts 恰好 3。

### 错误响应

全部是 RFC 9457 `ProblemDetail`，`title` 与 `detail` 都是中文、`error` 不会是英文原因短语：

| 场景 | 状态码 | `title` | `detail` |
| :--- | :--- | :--- | :--- |
| 任务名不存在 | 404 | 任务不存在 | `任务未注册：nope` |
| 任务在、但没挂 cron 触发器时暂停/恢复 | 409 | 任务未挂 cron 触发器 | `任务未挂 cron 触发器：settlementJob` |
| 路径不存在 | 404 | 资源不存在 | `资源不存在：/api/nope` |
| 动词不对 | 405 | 请求方法不支持 | `请求方法不支持：DELETE，该路径支持：GET` |
| 枚举/类型参数取值不合法 | 400 | 参数取值不合法 | `参数 status 的取值不合法：bogus，只接受：PENDING, DONE, FAILED, DEAD`（另有 `parameter`、`rejectedValue` 两个字段） |
| `Accept` 满足不了 | 406 | 无法满足 Accept | `Accept 无法满足：该路径只提供 [application/json, application/*+json]` |
| `Content-Type` 不接受 | 415 | Content-Type 不支持 | 收到的类型 + 接受哪几种（本模块没有带请求体的接口，真端口打不出来，由单测钉形状） |
| 其余框架出口（缺必需请求参数、5xx 等） | 400 / 5xx | 请求参数不合法 / 请求与当前状态冲突 / 服务内部错误 / 请求处理失败 | `请求未能完成：HTTP 400`，**不带**异常消息与类名 |

`ApiExceptionHandler` 继承 `ResponseEntityExceptionHandler`，逐条覆写四种框架异常的标题与 detail，
再覆写 `handleExceptionInternal` 兜住剩下的出口（400 缺参、5xx）：标题统一换成中文，
detail 用 `请求未能完成：HTTP xxx` 而不是父类塞进来的 `ex.getMessage()`——后者是英文、还带类名与端口。
`titleOf` 里只列**真能走到**的状态码，404/405/406/415 各有专门覆写，给它们留 case 就是死分支。
不覆写时这些错误由 Boot 自带的 `ProblemDetailsExceptionHandler` 处理：形状相同但标题是英文
`Not Found` / `Bad Request`，detail 还会把 `No static resource api/nope.` 这种内部说法端出去——
同一份 API 一半中文一半英文，前端按 `title` 判断就得维护两套。类上加了
`@Order(HIGHEST_PRECEDENCE)`，否则两个 advice 同时认领这几条异常，优先级不定就时中时不中。

## 4. 容易踩的坑

1. **默认 JobStore 是 `RAMJobStore`，重启任务全丢**。`spring.quartz.job-store-type=jdbc` 才有持久化——
   也是集群的前提。但要注意 `initialize-schema: always` 只适合嵌入式库：MySQL/PG 上表已存在会启动失败，
   生产应设 `never`，用官方 `tables_*.sql` 走 Flyway/Liquibase 迁移。
2. **`@Scheduled` 与 Quartz 是两套东西**。`@Scheduled` 轻、但任务定义写在代码里、没有持久化、没法暂停、
   重启就重来；Quartz 换来的是任务可查、可暂停、可补跑、可集群。只跑一个 `@Scheduled(fixedRate)` 就够的场景，
   别硬上 Quartz（多 11 张表和一套调度器）。
3. **`@DisallowConcurrentExecution` 标在 Job 类上，不是配置文件里**。没有它，周期比执行时间短时，
   两个线程会同时改同一批数据。它还有个副作用很值得知道：执行期间该任务的**所有触发器**状态都是 `BLOCKED`，
   所以"查状态时看到 BLOCKED"不等于坏了。
4. **Job 实例由 Quartz 创建，不是 Spring bean**。Boot 用 `SpringBeanJobFactory` 做属性/setter 注入，
   `@Autowired` 字段或 setter 可以，**构造器注入不行**（会拿到 null 依赖再 NPE）。
   也正因为如此，Job 必须无状态：任何跨次执行的计数都要落库或放 `JobDataMap`。
5. **重试次数一定要持久化**。放 Job 字段里，进程一重启就归零，坏数据会被无限重试。
   本模块把 `attempts` 存在记录上，到 `max-retry` 转 `DEAD`，之后不再被 `findRetryable` 捞起。
   `max-retry` 的口径是"最多尝试几次"（默认 3 = 首次 + 两次重试），**不是"重试几次"**；
   配 0 合法，含义是"只跑一次、失败直接 DEAD"。
6. **misfire 策略要显式写**。默认是 `SMART_POLICY`，看着聪明实际行为依赖触发器类型；批处理建议
   `withMisfireHandlingInstructionDoNothing()`——错过就跳过。补跑往往比漏跑更危险：
   一停机两小时后恢复，补跑会把两小时的数据一次灌给下游。
7. **批量任务逐条兜异常，别让整批回滚**。一条坏数据抛出去，`processBatch` 后面的记录全不处理，
   看起来"任务失败了"，实际是"1 条坏数据卡住了 5 条好数据"。
   注意兜的**异常类型**：只 catch 自家 `SettlementException` 是不够的，下游超时、连接被重置、
   `DataAccessException` 都是别的 `RuntimeException`，照样能穿透整批。现在 `settleOne` 兜到 `RuntimeException`，
   每条单独记 `FAILED`；连"记失败"都落不了库时就记日志跳过该条，不把整批带下去。
8. **`triggerJob()` 与 cron 触发是两条路**。手动补跑创建的是一次性 `SimpleTrigger`（日志里是 `MT_xxx`），
   不影响 cron 的下次触发时间；但它同样受 `@DisallowConcurrentExecution` 约束，会排队。
9. **停机维护时要 `pause`，不是改 cron 再发版**。改 cron 意味着重新部署，而部署期间正在跑的任务会被硬砍。
   先 `pause`、等在跑的结束、再发版，是更安全的顺序。
10. **别把 `spring.quartz.properties` 写成 `quartz.properties` 文件**。两者都生效，但文件在 classpath 上时
    会覆盖 Boot 的配置项，排障时很容易"改了 yml 没反应"。
11. **"`checkExists` 之后再 `addJob`" 会把集群启动打挂**。这两步不是原子的：两个节点同时冷启动时都会看到"不存在"，
    后到的那个 `addJob` 抛 `ObjectAlreadyExistsException`——它是 `SchedulerException` 的子类，被包装成
    `IllegalStateException` 抛在 `ApplicationRunner` 里，**节点直接启动失败**（滚动重启时最容易撞上，而且只在多副本时复现）。
    `ensureRegistered` 现在把这个异常当成"别的实例已经注册过"，按成功处理；`scheduleJob` 同理。
12. **改 `cron` 再重启是不生效的**。注册逻辑若写成"触发器已存在就跳过"，库里那条旧触发器会一直按老节律跑，
    配置形同虚设，只能手工删触发器。现在会比较 `CronTrigger.getCronExpression()` 与配置，不一致就 `rescheduleJob`；
    一致时不动——每次重启都重排会把下一次触发时间往后推。
13. **`auto-register=false` 必须把库里残留的触发器摘掉**。触发器在 JDBC JobStore 里跨重启存在，
    只跳过"挂触发器"这一步的话，把开关改成 false 重启后旧 cron 仍在跑，日志却写着"手动触发模式"——
    配置与实际相反，是最难查的那种错。`ensureRegistered` 现在会 `unscheduleJob` 并 warn。
14. **"没触发器"有两种，别都回 404**。任务真丢了（补注册）和任务在、只是没上闹钟（改配置或重新挂）
    是两件事：前者 404，后者 409 `任务未挂 cron 触发器`。混成一个码会把运维往错的方向引。
15. **暂停后 Quartz 仍留着 `nextFireTime`，别原样透出去**。`pauseTrigger` 只改触发器状态，
   `CronTrigger.getNextFireTime()` 还是暂停那一刻算出的时刻，而查状态时它往往已经过去了。
   接口若照抄，调用方拿到的是"PAUSED + 一个过去的下次触发时间"，看起来像任务漏跑了。
   现在 `status()` 只在 `NORMAL` / `BLOCKED` 时给时间，其余（`PAUSED` / `COMPLETE` / `ERROR` / `NONE`）一律 `null`。
   顺带一个容易踩的语义：暂停的是 **cron 触发器**，不是 Job，所以 `run-once` 在暂停态下照样能立刻跑一次
   （手动补跑不该被"暂停自动调度"挡住）。
16. **"配错了"和"跑得很欢"长得一样，必须启动即校验**。`batch-size: 0` 会让 `findRetryable(limit=0)`
    永远返回空：任务每 2 秒正常触发、`triggerState` 是 `NORMAL`、`processed` 恒为 0、不报错，
    数据一条不动。`max-retry: 0` 曾经更离谱——老实现写的是 `attempts < maxRetry`，`0 < 0` 为假，
    记录停在 `PENDING` 永远不被取，实测跑 30 秒 15 轮全空转。现在两条路都堵了：`retryable`
    把上限夹到最小 1（0 = 只跑一次），`Settlement` 的 compact constructor 直接拒绝
    `batch-size < 1`、`max-retry < 0`、空 cron / job-name、负 `per-record-millis`，启动就失败。
17. **cron 默认跟 JVM 时区走，换镜像就是 8 小时偏移**。`CronScheduleBuilder.cronSchedule(...)` 不传时区时
    用的是 `TimeZone.getDefault()`：开发机是 `Asia/Shanghai`，`0 0 3 * * ?` 就是凌晨 3 点；
    同一份配置跑在官方 `eclipse-temurin` 镜像里（默认 UTC）就变成北京时间上午 11 点。
    这个过程不报错、`/job/status` 也看不出异常，只有对业务时间敏感的人才会发现。
    实测：`-Duser.timezone=UTC` 起同一个 jar，触发器时区从 `Asia/Shanghai` 变成 `UTC`，
    `nextFireTime` 也从 `03:00 CST` 变成 `03:00 UTC`。现在 cron 的时区从 `schedule.settlement.zone` 读，
    缺省 `Asia/Shanghai`，非法时区启动就抛。
18. **别给 `@ConfigurationProperties` 的 record 加第二个构造器**。这一轮加"方便测试"的 6 参重载后，
    Boot 的 `BeanUtils.getResolvableConstructor` 解析不出唯一构造器，`Settlement` 绑定结果变成 `null`，
    整个 `ScheduleProperties` 静默回落到 `new ScheduleProperties(null)` 的默认值——
    表现是 YAML 里配的 `cron`、`auto-register` 全部不生效，`QuartzJobStoreIT` 和 `ScheduleApiIT` 一起红，
    但启动日志里没有任何错误。record 保持单一构造器（`@ConstructorBinding` 时代留下的直觉在这里是错的）。

## 5. 测试

```bash
# 单元：107 条，不启 Spring、不连库
mvn -B -pl asura-schedule -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成：18 条（3 存储 + 3 执行行为 + 8 HTTP + 2 cron 自动触发/暂停语义 + 2 cron 时区）
# 真起 Spring、真连 Testcontainers 的 mysql:8.4、真建 QRTZ_* 表
mvn -B -pl asura-schedule -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

容器是一个 JVM 级单例（`testsupport/AbstractScheduleIT`），启动后建
`it_schedule_store` / `it_schedule_api` / `it_schedule_job` / `it_schedule_trigger` / `it_schedule_tz` 五个库，
每个 Spring 上下文一个——Quartz 建表脚本会 `DROP TABLE`，共库会让后启动的上下文把前一个的任务表删掉。
**跑完必须销毁测试容器**（只清 Testcontainers 标签，别碰自己的库）：

```bash
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

单元测试 107 条，覆盖到管理器的每条分支（任务/触发器不存在、Scheduler 异常翻译、
多实例同时注册的 `ObjectAlreadyExistsException`、cron 变更重排 / 未变不动 / 非 CronTrigger 不碰、
`auto-register=false` 摘残留触发器、任务在但没挂触发器时 409）、
`Job` 成功与失败两条路径、四个 DTO 转换、两个 Controller 的 HTTP 契约、`ScheduleProperties` 默认值与启动注册器、
`ApiExceptionHandler` 十四条出口（业务 404/409；框架 404/405/406/415；参数取值不合法，含"信息拿不到"的边界；
兜底出口的 400/409/422/500 四种标题，且钉住 detail 里不出现 `Required parameter` 与异常消息）。
`SettlementJobAdminTest`（25 条）里状态查询按 `TriggerState` 分开钉：`NORMAL` / `BLOCKED` 给下次时间，
`PAUSED` / `COMPLETE` / `ERROR` / 无触发器一律 `null`。
`SettlementServiceTest`（10 条）：坏数据不影响同批其它记录、失败累计到上限转 DEAD 且不再被捞起、
`batch-size` 生效、全部结算完后返回空批次、线程中断保留标志、reset 恢复种子、统计值非法拒绝、
下游抛非业务异常时逐条记失败不打断整批、失败状态也落不了库时只跳过该条、单轮条数为负直接拒绝。
`SettlementStatusTest`（5 条）钉住 `retryable` 的边界，含 `max-retry=0` 与负数（夹到 1 次）；
`SchedulePropertiesValidationTest`（6 条）逐项验证启动校验：`batch-size` 0/负、`max-retry` 负数、
空/`null` 的 job-name 与 cron、负 `per-record-millis`、非法 `zone` 都必须抛，`zone` 缺省是
`Asia/Shanghai`，默认值本身要能过校验。
`SettlementJobAdminTest` 里另有一条钉住"触发器带的是配置里的时区"：配 `zone=UTC` 时
`CronTrigger.getTimeZone()` 必须是 `UTC`——本机 JVM 是 `Asia/Shanghai`，读错了就会假绿。
- `QuartzJobStoreIT`（3 条）：`QRTZ_JOB_DETAILS` 里有行（证明不是 RAMJobStore）、
  `auto-register=false` 时只建任务不挂触发器、`SettlementJob` 上确实有 `@DisallowConcurrentExecution`。
- `ScheduleJobIT`（3 条）：`runOnce` 真的执行（线程名来自 `asura-schedule_Worker`）、
  **连续触发两次的 `maxConcurrent` 恒为 1**（删掉注解立刻变 2）、暂停后触发被拒、恢复后能跑。
- `ScheduleApiIT`（8 条）：状态字段齐全、`run-once` 202 后状态里出现执行记录、
  业务 404（`任务不存在`）、框架 404（`资源不存在`，且 detail 不含 `No static resource`）、
  405（`请求方法不支持` + 支持哪些方法）、400 枚举取值不合法（列出 `PENDING, DONE, FAILED, DEAD`）、
  暂停/恢复改变 `triggerState`、按状态过滤结算单。
  错误响应一律断 `title` 与 `detail` 的具体中文，不只断状态码——只断状态码时英文标题也能绿灯。
- `ScheduleTriggerIT`（2 条）：cron 每 1 秒真触发，不做任何手动干预——防的是"注册了任务但触发器没生效"，
  其它用手动触发的测试完全看不出来；另一条在**真 Quartz** 上暂停后断言 `nextFireTime` 为 `null`、
  `previousFireTime` 仍在，恢复后 `nextFireTime` 重新有值。单测只能钉"我给的是 null"，
  这条钉的是"框架在暂停态下确实会留陈旧时间"，哪天行为变了它先红。
  恢复后不能直接断 `triggerState == NORMAL`：cron 每秒一轮、单轮 60ms，恢复瞬间常常还在
  `BLOCKED`，得先 `Wait.until` 等它回到 `NORMAL` 再断 `nextFireTime`。
- `CronTimeZoneIT`（2 条）：zone 配成 `UTC`（故意与开发机 JVM 的 `Asia/Shanghai` 不同），
  断言触发器的时区是 `UTC`、`nextFireTime` 与 `CronExpression(UTC)` 算出来的时刻**完全相等**。
  只断"等于 JVM 默认值"在 UTC 机器上会假绿，所以断言的是绝对时刻。

异步等待一律 `Wait.until`，没有 `Thread.sleep` 赌时间；cron 设成凌晨 3 点（测试期不会自动触发），
只有那条专门验证触发的测试才用 1 秒周期。

## 6. 上生产前请自查

1. **表要先迁移再启动**。`QRTZ_*` 共 11 张表，`initialize-schema` 只适合示例/测试库；
   生产用 `tables_mysql.sql` / `tables_postgres.sql` 进版本库，升级 Quartz 大版本时核对表结构变更。
2. **集群要配齐四项**：`jobStore.isClustered=true`、`instanceId=AUTO`、`clusterCheckinInterval`（默认 7500ms）、
   以及数据库账号对 `QRTZ_LOCKS` 的写权限。少一项的表现是"两个节点同时跑同一个任务"，而不是启动报错。
3. **线程数按任务类型分池**。`threadPool.threadCount=4` 是 demo 值；短任务可以大，长任务（分钟级）
   要单独建 Scheduler，否则一个慢任务把线程占满，其它准点任务全部延迟。
4. **任务必须幂等**。Quartz 保证"至少执行一次"，不是"恰好一次"：misfire、节点重启、
   集群抢占都可能让同一周期跑两次。用业务唯一键或状态机兜底，别指望调度器。
5. **时钟要同步**。集群里节点时间差超过 `misfireThreshold` 会互相抢触发。用 NTP，
   并且把 `misfireThreshold` 设得比正常抖动大。
6. **时区写进配置，别依赖镜像默认值**。`schedule.settlement.zone` 明确写成业务时区（如 `Asia/Shanghai`），
   不要指望容器里 `TZ` 设对了——多数官方镜像是 UTC，且 JDK 缓存了启动时的默认时区，
   运行中改 `TZ` 也不生效。上线后核对一次：`/api/job/status` 的 `nextFireTime` 应该是本地时间，
   而不是差 8 小时的时刻。
7. **`JobExecutionRecorder` 只是内存快照**，重启即清空。生产要把执行结果写表（任务名、开始/结束、耗时、结果）
   并接指标告警；`processed=0` 连续多轮、`failed>0` 连续出现、`error` 持续非空，都是该告警的信号。
7. **长任务要能中断**。`@DisallowConcurrentExecution` 保证不重入，但一个卡死的任务会永远占着 `BLOCKED`。
   给下游调用设超时，必要时用 `scheduler.interrupt(jobKey)` 打断（Job 里要响应 `InterruptedException`）。
8. **选型**：单机定时 + 少量任务，`@Scheduled` 就够；需要可观测、可暂停、可集群，Quartz；
   需要分片、失败重试、可视化编排和跨语言执行器，上 XXL-JOB / PowerJob 这类调度中心。
   本模块原先还留了一个 XXL-JOB 的空壳启动类（无依赖、无示例），已删除——要接 XXL-JOB 是另一件事，
   需要 `xxl-job-core`、执行器注册与调度中心，不该混在 Quartz 示例里。