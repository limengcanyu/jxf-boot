# asura-batch

**三种作业形态各写一遍**：chunk 模式（CSV → 转换 → 批量写库，带跳过策略）、tasklet 流水线（三步、用文件传数据、用
`ExecutionContext` 传计数）、单 tasklet（清理临时文件）。三个 job 都通过 HTTP 触发，执行记录落进 Spring Batch 的
`BATCH_*` 元数据表，可以按 id 查回来。

端口 `8071`，业务表和批处理元数据表（`BATCH_*`）都在**真实 MySQL 8**（库 `asura_batch`）里，执行历史重启不丢。
早先这套跑在内嵌 HSQLDB 上，进程一退记录全清——"执行记录要能查"这件事在内存库里等于没做到。

这个模块要回答的不是"Spring Batch 怎么配"，而是**批处理里那几件容易做错的事，到底错在哪**：

- job 用 GET 触发，浏览器预取和爬虫会真的把它跑一遍；
- `JobParameters` 每次随机，重复触发就把同一批数据导入两遍，而且看不出来；
- 跳过策略写了 `skip(IllegalArgumentException.class)`，脏行却仍然让整个 job FAILED；
- step 之间把中间结果放进静态字段或单例，重启和并发就错；
- 跑完之后除了日志什么都没有，`/executions` 查到的记录还只有一条。

## 1. 它演示了什么

| job | 形态 | 做什么 | 实测 |
| --- | --- | --- | --- |
| `importPersonJob` | chunk（`chunk-size=3`） | 读 `sample-data.csv` → 姓名转大写 → 写 `person` 表；`faultTolerant().skip(...)` + `SkipListener` | 读 5 / 写 5 / 跳过 0，COMPLETED |
| `numberPipelineJob` | 三个 tasklet 串联 | 生成 1..10 → 每行乘 2 → 求和；`ExecutionContext` 传计数，`total` 提升到 job 级 | COMPLETED，`total=110` |
| `cleanupJob` | 单 tasklet | 只删工作目录下的 `*.tmp`，其余保留，删除数记进 step 上下文 | COMPLETED，删 1 个、三个流水线文件留着 |

配套钉住的四件事，都在 IT 里：

- **`runId` 是幂等键**：同 job + 同 `runId` 第二次启动返回 409；换一个 `runId` 就再导一遍，`person` 表变 10 行。
  守住"不重复导入"的是调用方每次传同一个 `runId`，不是 Spring Batch。
- **跳过策略要写对异常类型**：`FlatFileItemReader` 会把 `FieldSetMapper` 抛的 `IllegalArgumentException`
  包装成 `FlatFileParseException`，只声明前者不生效。用例 `skipsBadRowAndKeepsGoing` 钉的就是这条。
- **step 级上下文活不过 step**：`total` 只有被 `ExecutionContextPromotionListener` 提升到 job 级，
  才能在 job 结束后从 `JobExecution` 里读回来。
- **执行记录必须落库**：默认装配出来的是内存版 `JobRepository`，`/executions` 只返回一条、`executionId` 恒为 0。
  本模块显式接 `JdbcJobRepositoryFactoryBean`，`BATCH_*` 表跟着建出来。

## 2. 目录结构

```
asura-batch/src/main/java/org/asura/batch/
├── AsuraBatchApplication.java
├── config/
│   ├── BatchConfiguration.java          三个 job + 五个 step + reader/processor/writer/listener
│   ├── BatchProperties.java             work-dir / input-file / chunk-size / skip-limit / generate-count
│   ├── BatchRepositoryConfiguration.java JobRepository + JobExplorer 接 JDBC
│   └── BatchJobExplorerFactoryBean.java  修补 explorer 的 DAO 装配（见第 6 节第 6 条）
├── domain/
│   ├── Person.java                      record + 构造校验
│   └── repository/PersonRepository.java find/count 契约
├── infrastructure/jdbc/JdbcPersonRepository.java
├── job/
│   ├── person/                          读 CSV 那一路：processor、skip listener、job 结束汇总
│   ├── pipeline/                        三个 tasklet + WorkFiles（共用文件名）
│   └── cleanup/                         WorkDirCleanupTasklet
├── service/JobService.java              启动与查询，把 4 个 Batch 受检异常翻成 HTTP 语义
├── service/dto/LaunchCommand.java
├── exception/                           ApiException 家族（404 / 409）
└── web/                                 JobController、PersonController、ApiExceptionHandler + dto

src/main/resources/
├── application.yaml                     端口 8071、job.enabled=false、两个 schema 脚本、asura.batch.*
├── db/schema.sql                        业务表 person（MySQL，幂等）
├── db/batch-schema.sql                  Spring Batch 元数据表（schema-mysql.sql 副本 + IF NOT EXISTS）
└── sample-data.csv                      5 行 3 列
```

## 3. 触发方式与 `runId`

```bash
# 由服务端生成 runId
curl -X POST localhost:8071/api/jobs/importPersonJob/launch

# 自己指定：同一个 runId 就是"同一次运行"，重复启动会被拒绝
curl -X POST localhost:8071/api/jobs/importPersonJob/launch \
     -H 'Content-Type: application/json' -d '{"runId":"order-2026-12-09"}'
```

`spring.batch.job.enabled=false`，所以启动时不会自动跑任何 job。三个 job 全部走 HTTP。

`runId` 的字符集限定为 `[A-Za-z0-9_-]{1,64}`，在 `LaunchCommand` 的构造里校验，HTTP 层同时用 `@Pattern` 挡一遍。
不卡的话，带空格的 `runId` 会被拼进 identifying parameters，"同一次运行"就变成两次。

## 4. 启动与接口

```bash
# 先起一个 MySQL（本机已有就跳过；库 asura_batch 不存在会自动建）
docker run -d --name asura-batch-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4

mvn -pl asura-batch -am -DskipTests package
java -jar asura-batch/target/asura-batch-1.6.10-SNAPSHOT.jar
```

默认连 `127.0.0.1:3306/asura_batch`，账号 `root` / `PassW0rd321`；换库改 `DB_URL` / `DB_USERNAME` / `DB_PASSWORD`。

```
Started AsuraBatchApplication in 3.56 seconds
```

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/jobs` | 已注册的 job 名，按名字排序 |
| POST | `/api/jobs/{name}/launch` | 触发一次；body 可省略 |
| GET | `/api/jobs/{name}/executions` | 该 job 的执行记录，按 `executionId` 倒序，最多 20 条 |
| GET | `/api/jobs/executions/{id}` | 单条执行详情（含各 step 累加的读写跳过、job + step 两级失败原因、job 级 `ExecutionContext`、带时区的时间戳） |
| GET | `/api/persons` | 导入结果 |

一轮实测（这一组命令按顺序跑）：

```
GET  /api/jobs                        → [{"name":"cleanupJob"},{"name":"importPersonJob"},{"name":"numberPipelineJob"}]
POST /api/jobs/importPersonJob/launch → executionId=0 status=COMPLETED read=5 write=5 skip=0
GET  /api/persons                     → JILL/24 JOE/31 JUSTIN/19 JANE/45 JOHN/38（全大写）
POST 同 runId 再启动                   → 409
POST /api/jobs/numberPipelineJob/launch → executionId=1 COMPLETED，summary.txt = count=10 / total=110
POST /api/jobs/cleanupJob/launch      → executionId=2 COMPLETED，a.tmp 消失、三个产物文件还在
GET  /api/jobs/importPersonJob/executions → 1 条（executionId=0）
GET  /api/jobs/executions/0           → 200，字段与列表一致
POST /api/jobs/nope/launch            → 404 {"title":"资源不存在","detail":"job 不存在：nope"}
POST runId=bad id!                    → 400，body 里带 {"runId":"runId 只能是字母、数字、下划线、短横线，长度 1~64"}
GET  /api/jobs/executions/99          → 404 {"title":"资源不存在","detail":"执行记录不存在：99"}
```

### 执行快照要能回答三个问题

`executionId` + `status` 只说明"跑了、成了/挂了"。真正被问到的是另外三件事，缺一个就得去翻日志或读磁盘：

```json
{
  "executionId": 28,
  "jobName": "numberPipelineJob",
  "runId": "probe-p1",
  "status": "COMPLETED",
  "exitCode": "COMPLETED",
  "startTime": "2026-12-23T07:49:16.422817+08:00",
  "endTime": "2026-12-23T07:49:16.908345+08:00",
  "readCount": 0, "writeCount": 0, "skipCount": 0,
  "failures": [],
  "jobContext": { "total": 110 }
}
```

1. **跑出了什么** → `jobContext`。tasklet 形态不读不写，`readCount`/`writeCount` 恒为 0，
   结果只在 `ExecutionContext` 里；`total` 靠 `ExecutionContextPromotionListener` 从 step 提到 job 级，
   不吐出来这个 listener 就是白做的（客户端只能去读 `summary.txt`）。框架写的 `batch.version` 被滤掉。
2. **为什么失败** → `failures`。取 `getAllFailureExceptions()`（job + step 两级），不是 `getFailureExceptions()`。
   六行全脏的导入原来返回 `status=FAILED, skipCount=5, failures=[]`——原因（`SkipLimitExceededException`）
   记在 step 级，job 级列表是空的：

   ```json
   { "status": "FAILED", "skipCount": 5,
     "failures": ["SkipLimitExceededException: Skip limit of '5' exceeded"] }
   ```

3. **什么时候跑的** → 时间戳带偏移。Batch 内部存 `LocalDateTime`，直接序列化成
   `2026-12-23T07:49:16.422817` 没有时区，客户端 `new Date(...)` 会按自己时区解析，
   UTC 容器里跑的任务在本地看起来差 8 小时。现在输出 `+08:00`（跟随进程时区）。

失败原因只给"类型 + 消息"，没有 message 的写成 `(无消息)`，不输出 `X: null`；堆栈留在日志里。

### 错误出口一律中文

`title` 曾经直接取 `HttpStatus.getReasonPhrase()`，于是中文 `detail` 配英文 `title`（`Not Found` / `Conflict`）；
框架自己抛的 404/405/415/406 连 `detail` 都是英文原话。现在三类出口（`ApiException` 家族、字段校验、框架 4xx）统一：

```
POST 同 runId 再启动                → 409 {"title":"请求冲突","detail":"job 无法启动：importPersonJob，同参数（runId=x）的运行已完成，如需重跑请换一个 runId"}
POST /api/jobs/nope/launch          → 404 {"title":"资源不存在","detail":"job 不存在：nope"}
GET  /api/nope                      → 404 {"title":"资源不存在","detail":"资源不存在：/api/nope"}
DELETE /api/jobs                    → 405 {"title":"请求方法不支持","detail":"请求方法不支持：DELETE"}
POST 带 text/plain                  → 415 {"title":"Content-Type 不支持","detail":"Content-Type 不支持：text/plain;charset=UTF-8"}
Accept: application/xml             → 406 {"title":"无法满足 Accept","detail":"Accept 无法满足：该路径只提供 application/json"}
GET  /api/jobs/executions/abc       → 400 {"title":"请求参数不合法","detail":"参数 executionId 的值 [abc] 类型不合法"}
POST body `{bad`                    → 400 {"title":"请求体格式错误","detail":"请求体无法解析，请检查 JSON 格式与字段类型"}
POST runId="a b"                    → 400 {"title":"参数校验失败","detail":"请求参数校验失败","runId":"..."}
```

409 的 `detail` 尤其要注意：Spring Batch 拒绝启动时给的是一句英文（`A job instance already exists and is complete
for identifying parameters={JobParameter{name='runId', ...}}. If you want to run this job again, change the
parameters.`），直接拼进 `detail` 就是"中文前缀 + 英文正文 + 框架内部对象的 `toString`"。现在按异常类型翻译成四种中文原因
（已完成 / 仍在跑 / 不可重启 / 参数不合规），四种都对调用方有下一步可做。

上面的 `executionId` 从 **0** 起：`BATCH_*_SEQ` 的初值是 0，取号语句是 `ID = ID + 1`。客户端别把 0 当"未执行"。

## 5. 三种形态各自的关键写法

**chunk 模式**：参数映射用显式 lambda，不用 `BeanPropertyItemSqlParameterSourceProvider`——后者靠反射按属性名
取值，record 的访问器叫 `firstName()` 而不是 `getFirstName()`，依赖它"恰好支持 record"不如把映射写清楚。
reader 同理，`BeanWrapperFieldSetMapper` 要求无参构造，record 没有。

**tasklet 流水线**：三步之间不共享 Java 对象，只通过文件（数据）和 `ExecutionContext`（计数）通信。
计数键名定义在各自的 tasklet 上（`GenerateNumbersTasklet.COUNT_KEY` 等），避免两处字符串对不上。
取输入文件走 `BatchProperties.inputFile`，**没有用 `@StepScope` + `jobParameters` 绑定**——那个组合在
手工装配 step 时容易踩到代理问题，而本模块需要"测试时换一个 CSV"这种能力，配置项更直接。

**提升 job 级变量**：`summarizeNumbersStep` 上挂 `ExecutionContextPromotionListener`，只提升 `total` 一个键。
step 结束时不提升，这个键就随着 step 上下文一起没了。

## 6. 容易踩的坑（全部本轮实测）

1. **模块在 Boot 4 下根本启动不了**。报 `No qualifying bean of type 'org.springframework.jdbc.core.JdbcTemplate'`。
   原因：`spring-boot-starter-batch` 只带 `spring-batch-core` + `spring-jdbc` 类库，而 Boot 4 把
   `DataSourceAutoConfiguration` / `JdbcTemplateAutoConfiguration` 拆到了独立模块 `spring-boot-jdbc`，
   要由 `spring-boot-starter-jdbc` 引进来。加依赖后启动 14s 成功。
2. **包名 `job.import` 不合法**：`import` 是 Java 关键字，`package x.job.import;` 直接编译失败，改成 `job.person`。
3. **Boot 4 的 batch 配置项只剩两个**：`spring.batch.job.enabled` 和 `spring.batch.job.name`（从
   `spring-boot-batch` 的 `spring-configuration-metadata.json` 核实）。`spring.batch.jdbc.initialize-schema` 已不存在。
4. **默认装配出来的是内存仓库**：`ResourcelessJobRepository`，库里只有 `PERSON` 表、没有 `BATCH_*`，
   三次不同 `runId` 的启动返回的 `executionId` 全是 1，`/executions` 只返回 1 条。这是"id 看起来写错了"的真因。
5. **`setDatabaseType` 必须和数据源方言一致**：`'HSQLDB'` 不被接受，HSQLDB 的正确值是 `"HSQL"`；
   MySQL 用 `"MYSQL"`。写错不会在启动时报错，而是在**第一次启动 job** 时抛
   `Column count doesn't match value count at row 1`——`BATCH_*_SEQ` 的取号语句是按方言拼的，
   方言错了拼出来的列数对不上。这条是换 MySQL 时实测踩到的。
6. **`JdbcJobExplorerFactoryBean` 装出来的 DAO 少一层依赖**：`getJobExecution(id)` 抛
   `NullPointerException: ... "this.jobInstanceDao" is null`（`JdbcJobExecutionDao:335`），而列表接口正常。
   父类的 `createJobExecutionDao()` 是 protected 扩展点，`BatchJobExplorerFactoryBean` 拿到 DAO 后
   补上 `setJobInstanceDao(...)` 就通了。所以现象是"列表能查、单条 500"，别去怀疑 `id` 传错。
7. **元数据表要自己初始化**：`spring.sql.init.schema-locations` 指向以 Spring Batch 自带脚本为底稿的
   `db/batch-schema.sql`（原脚本在 `spring-batch-core` jar 内，MySQL 用 `schema-mysql.sql`）。
   底稿要改成 `CREATE TABLE IF NOT EXISTS`：`sql.init.mode=always` 每次启动都执行，原脚本重复建表直接报
   `Table already exists`。
   加完 `BATCH_JOB_INSTANCE` / `BATCH_JOB_EXECUTION` / `BATCH_JOB_EXECUTION_PARAMS` /
   `BATCH_STEP_EXECUTION` / `BATCH_STEP_EXECUTION_CONTEXT` 全部建出，`executionId` 才会递增。
8. **默认配置类没有 `jobExplorer()`**：`DefaultBatchConfiguration` 只提供 `jobRepository()` / `jobOperator()` /
   `getJobRegistry()` / `getTransactionManager()` 等，`JobExplorer` 必须自己定义。
9. **跳过策略写错异常类型等于没写**：见第 1 节。第一次跑 `PersonImportSkipIT` 时 job 直接 FAILED，
   日志是 `NonSkippableReadException` ← `FlatFileParseException` ← `IllegalArgumentException`。
10. **`JobExecution` 没有 `getJobId()`**：job 名要从 `execution.getJobInstance().getJobName()` 取。
11. **`toUpperCase()` 不带 `Locale` 会跟着机器变**。`PersonItemProcessor` 原来写的是无参 `toUpperCase()`：
    土耳其语环境里 `i` 的大写是 `İ`（带点），同一个 CSV 在不同机器上导入出不同的名字，而且只在某些
    locale 下复现。姓名、编码这类"归一化"一律用 `Locale.ROOT`。
12. **`int` 乘法溢出不会报错**。`ScaleNumbersTasklet` 原来写 `Integer.parseInt(line) * 2`：
    1073741824 会安静地变成 -2147483648，第二步"成功"、第三步求和"成功"，产物却是负数。
    批处理最怕这种不报错的错，改用 `Math.multiplyExact` 让它变成一次明确的 step FAILED。
13. **同一个文件里两处统计口径不一致**。`SummarizeTasklet` 原来 `count` 用原始行数、`total` 只算非空行：
    文件里一旦有空白行（被人工编辑、或上游换了实现没过滤），`count` 与 `total` 就对不上，
    读的人会以为"求和漏了"。统计前先把数据过滤成同一个列表。
14. **配置项要在绑定期校验，不要留给框架**。`chunk-size=0` 会让 `StepBuilder.chunk(0)` 在**启动上下文**时
    抛异常，报错点离配置文件很远；`generate-count` 为负会安静地生成空文件，下游把 0 当成正常结果。
    `BatchProperties` 用 record 紧凑构造器把它们都挡在绑定期。
15. **有些 `catch` 是签名逼出来的，别硬凑测试**。`BatchRepositoryConfiguration.jobRepository()` 与
    `BatchJobExplorerFactoryBean.createJobExecutionDao()` 都在包装受检异常：父方法没声明 `throws`，
    子方法偏要调一个会抛受检异常的方法。前者能覆盖（传 null DataSource 就会走到），后者走不到——
    父类的 `DataSource must not be null` 断言在它之前就失败了。这类行如实记在测试节的覆盖率说明里，
    比造一个假数据源去"点亮"它诚实。
16. **受检异常翻译成 HTTP 时，别把框架原话当 `detail` 拼进去**。`JobService` 原来把
    `exception.getMessage()` 直接交给 `JobLaunchConflictException`，409 的 `detail` 就成了
    "job 无法启动：importPersonJob，A job instance already exists and is complete for identifying
    parameters={JobParameter{name='runId', value=audit-1, ...}}. If you want to run this job again, change
    the parameters."——中文前缀 + 英文正文 + 框架内部对象的 `toString`。异常类型本来就能区分原因
    （已完成 / 仍在跑 / 不可重启 / 参数不合规），按类型写四种中文，每种都告诉调用方下一步做什么。
    判据：`detail` 里不出现 `identifying parameters`、`JobParameter{` 这类内部痕迹。
17. **`JobExecution#getFailureExceptions()` 只有 job 级**。step 抛的异常记在
    `StepExecution#getFailureExceptions()` 上，两边是分开的。实测六行全脏、`skip-limit=5` 的导入：
    `status=FAILED`、`skipCount=5`、`failures=[]`——状态对了，原因一个字没有。
    框架另给了 `getAllFailureExceptions()`，但它只是"两边拼起来"，**顺序跟版本走**：Spring Batch 6 里
    step 级排在 job 级**之前**，4.x 相反（本模块升级到 6 之后 `mergesJobAndStepFailures` 直接红）。
    所以照样要两级都取，但合并顺序自己拼（job → step，按异常**实例**去重），别让接口契约跟着框架实现走。
18. **提升到 job 级的变量不会自动出现在响应里**。`ExecutionContextPromotionListener` 只负责"存进
    `BATCH_JOB_EXECUTION_CONTEXT.SHORT_CONTEXT`"（base64 的 Java 序列化流），接口不读就是不可见。
    tasklet 形态尤其坑：`readCount`/`writeCount`/`skipCount` 全 0，响应里一个业务数字都没有。
19. **`LocalDateTime` 序列化不带时区**。`{"startTime":"2026-12-23T07:49:16"}` 这个字符串在客户端
    被当成本地时间解析，跨时区就错；容器里跑（`TZ=UTC`）时和运维看到的差 8 小时。DTO 用
    `OffsetDateTime`（`LocalDateTime.atZone(ZoneId.systemDefault()).toOffsetDateTime()`），输出带 `+08:00`。

## 7. 测试

```bash
# 单元测试 91 条（不启 Spring、不建库）
mvn -pl asura-batch -am test
#   PersonTest 5 / PersonItemProcessorTest 3 / PersonSkipListenerTest 1
#   GenerateNumbersTaskletTest 2 / ScaleNumbersTaskletTest 3 / SummarizeTaskletTest 3
#   WorkDirCleanupTaskletTest 2 / JobServiceTest 6 / JobControllerTest 4 / LaunchCommandTest 4
#   JobExecutionResponseTest 15 / ApiExceptionHandlerTest 15 / ApiExceptionTest 3
#   BatchPropertiesTest 4 / BatchRepositoryConfigurationTest 2 / BatchJobExplorerFactoryBeanTest 2

# 集成测试 24 条（真起上下文、真跑 job、真发 HTTP）
mvn -pl asura-batch -am verify -Pcoverage,integration
#   PersonImportJobIT 4 / PersonImportSkipIT 1 / PersonImportSkipLimitIT 1 / PipelineJobIT 1 / JobApiIT 17
#
# 只跑单测（`verify -Pcoverage`，-Dtest='!*IT'）：行 398/412 = 96.60%、分支 127/127、方法 98/104
#   差的 14 行全是"要真连库才走得到"的：JdbcPersonRepository 的构造与两条查询（13 行）、
#   BatchConfiguration.personWriter 里那条参数映射 lambda（4 行）、启动类的隐式构造器（1 行）。
#   要为这 14 行在单测里 mock JdbcClient / 伪造 ResultSet，是拿假对象换数字，不做。
# 合并口径（单测 + IT，-Pcoverage,integration）：行 412/412、分支 127/127、方法 104/104、类 27/27 = 100%
#   —— 真库那 24 条 IT 会把这些行走到。基线文件按"仅单测"口径记 96.60。
# 单测口径能到的部分全靠两个接缝而不是伪造对象：
#   BatchJobExplorerFactoryBean 的 catch：测试子类重写 createJobInstanceDao() 让它抛，
#    再走一次 createJobExecutionDao()——不用去伪造"能过断言又建不出 DAO"的 DataSource
#   JobExecutionResponse 的 collect/isVisibleContextKey：直接喂 null 集合、null 元素、
#     null 键与 batch.* 键，这几种输入框架本身造不出来
```

tasklet 的单测不需要 Spring：`ChunkContexts.forStep("...")` 造一个 `StepExecution` 就够，因为 tasklet 只通过
`chunkContext.getStepContext().getStepExecution().getExecutionContext()` 和框架交互。

四个 IT 统一继承 `asura-test` 的 `AbstractMySQLIntegrationTest`（Testcontainers `mysql:8.4`，JVM 级单例容器），
各自用不同的工作目录。容器只有一个、库只有一个（`asura_test`），所以 `person` 表要在 `@BeforeEach` 里 `DELETE`——
这正是内存库时代"每个 IT 一个独立库名"掩盖掉的问题：换成共享容器后，谁先跑谁影响谁。
跑完按固定步骤清容器：`docker rm -f $(docker ps -a --filter "label=org.testcontainers=true" --format "{{.ID}}")`。

`JobApiIT` 用 `webEnvironment = RANDOM_PORT` 起真容器、JDK `HttpClient` 打真实端口，不用 `@WebMvcTest`：
切片拿不到 Jackson 3 的序列化和 `ProblemDetail` 支持，错误体断言会退化成 mock 自证。

关键用例：

- `skipsBadRowAndKeepsGoing`：删掉 `skip(FlatFileParseException.class)`，job 立刻变 FAILED。
- `runsThreeStepsAndPromotesTotalToJobScope`：删掉 promotion listener，`total` 读不到；
  库里读到了但响应里没有也算失败（`response.jobContext()` 断言）。
- `reportsWhyTheJobFailed`：`failures` 换回 `getFailureExceptions()`，这条立刻红——原因只剩空数组。
- `mergesJobAndStepFailures` / `failuresAreDedupedByInstanceNotByMessage`：`failures` 直接用
  `getAllFailureExceptions()` 会红——顺序随框架版本变（6 里 step 在前），同一异常挂在两级时也会重复。
- `rejectsSameRunIdTwice` / `differentRunIdImportsAgain`：一对用例说明 `runId` 是幂等键、不是去重键。
- `returnsExecutionById` / `unknownExecutionIsNotFound`：钉住第 6 节第 6 条那个 NPE。

## 8. 上生产前要补的

- **建表脚本交给迁移工具**：现在靠 `spring.sql.init.mode=always` 每次启动跑幂等脚本，生产应换成
  Flyway/Liquibase 管版本（`db/batch-schema.sql` 升级 Spring Batch 时要跟着 diff 一次）。
- **`JobLauncher` 换异步**：现在同步执行，HTTP 请求会一直等到 job 结束。长 job 要换成
  `TaskExecutorJobLauncher`，接口改成"返回 executionId + 轮询查询"，否则容易触发网关超时。
- **`runId` 由业务生成**：示例里可以手填，生产里应该由业务单号/日期分片生成，才能保证"同一次运行"稳定。
- **并发与多实例**：同一 job 在多实例上同时触发，靠 `BATCH_JOB_EXECUTION` 的唯一约束只能兜住"同参数"，
  不同参数会并行跑。需要的话加上 `@DisallowConcurrentExecution` 那类思路的分区/加锁策略。
- **失败告警**：`/executions` 只提供查询，生产要接 `JobExecutionListener` 把 FAILED 推到告警通道。
- **执行记录列表要分页**：`/executions` 固定取最近 20 条且不告诉调用方"还有更早的"，
  跑几百次之后翻不到历史。生产加 `?page=&size=`（或游标），响应带 `total`。
- **大文件与分区**：现在单线程 chunk。百万行级别要拆 `Partitioner` + 多线程 step，或者先落中间表再批处理。
- **金额与数量类的算术一律显式溢出**：`Math.multiplyExact` / `Math.addExact` / `BigDecimal`，
  批处理跑一夜产出一个负数汇总，比当场 FAILED 贵得多。
- **`executionId` 从 0 起**：如果前端用它做"是否存在"的判断，记得 0 是合法 id。