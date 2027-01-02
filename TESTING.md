# Asura Boot 测试范式

## 1. 定位

这份文档规定**改到哪个模块才补哪个模块的测试**，不做全仓一次性铺开。

理由很直接：绝大多数模块虽然有测试文件，但大多只是 `contextLoads` 的空壳，要么需要本机起 Redis/MySQL 才能过，要么因为示例代码用了过时 API 而直接报错。先把规则定下来，后续每优化一个模块，顺手把它的测试改成合规形态，比一次性大改更稳。

## 2. 两类测试与命名

| 类型 | 命名 | 运行方式 | 允许依赖 |
| :--- | :--- | :--- | :--- |
| 单元测试 | `*Test` | `mvn test` | 不允许任何外部依赖：不启 Spring、不连数据库、不起容器 |
| 集成测试 | `*IT` | `mvn verify -Pintegration` | 允许启用 Spring 上下文、Testcontainers、真实中间件 |

父 POM 已按此约定配置：surefire 默认排除 `**/*IT.java`，`integration` profile 用 failsafe 执行它们。

**这条约定有个容易踩的后果**：`maven-failsafe-plugin` 只声明在 `integration` profile 里，
所以**不加 `-Pintegration` 时 failsafe 根本不执行**。此时 `mvn verify -Dtest='*IT'` 会让 surefire
把 `*IT` 跑起来（因为 `-Dtest` 覆盖了它自己的 exclude），日志一片绿，但 `target/failsafe-reports/`
一个字节都不更新。`check-doc-numbers.sh` 拿不到新报告，就会一直标"报告可能过期"——
不是文档错，是报告没跟上。刷新报告的正确姿势：

```bash
mvn -B -o -Pintegration -pl <模块>[,<模块>] verify          # 单测 + IT 全跑
mvn -B -o -Pintegration -pl <模块> -Dsurefire.skip=true \
    -Dit.test='<XxxIT>' verify                              # 只跑指定 IT
```

判断标准：如果一条测试需要 6379 端口活着才能过，它就不是单元测试，改名成 `*IT`。

## 3. 三种写法

**纯单元测试**：对象自己 new，依赖用 Mockito 或手写假实现。用于工具类、算法、转换逻辑、JSON/加解密这类无状态代码。

**集成测试**：`@SpringBootTest` 起真实上下文，中间件用 Testcontainers 提供。用于验证自动配置生效、模板类用法、数据访问映射。

**行为测试**：也是集成测试，但断言的是业务结果而不是"上下文启动成功"。流程类模块（camunda、flowable、statemachine、liteflow）必须用这种。

## 4. 已验证的写法（以 `asura-camunda` 为样板）

`asura-camunda` 的 `LeaveApprovalFlowIT`（service 层）、`OrderProcessIT` 与 `HttpApiIT`（HTTP 层）是当前最完整的例子，可复用的手法有六条：

1. **异步不 sleep**。异步节点（`asyncBefore`、定时器）在测试里关掉执行器：`camunda.bpm.job-execution.enabled=false`，然后用 `managementService.executeJob(id)` 显式触发。断言落在"作业队列已空"上，不用 `Thread.sleep` 赌时间。
2. **业务键即幂等键**。每个用例用 UUID 造 `businessKey`，重复提交两次断言返回同一实例、库里只有一条。这比断言"没有抛异常"有意义得多。
3. **查历史表验证轨迹**。流程结束后查 `HistoricActivityInstance`，断言经过了预期的节点（如 `manager-approve`、`director-approve`、`error-notify`），能抓出"流程跑完了但走错分支"这类问题。
4. **错误分支要单独测**。`notifyFail=true` 让下游失败，验证 `BpmnError` 被错误边界接住、流程正常收尾而不是卡在重试队列。异常路径不测，等于只测了一半。
5. **外加一层 HTTP 测试，别把"service 层过了"当成"接口过了"**。`HttpApiIT` 用 `webEnvironment = RANDOM_PORT`
   真起 Tomcat，9 条覆盖认证 401、未知路径 404、缺参/类型错/坏 JSON 400、幂等、5 天全链路。三个要点：
   ① 用 JDK `HttpClient` 并设 `Redirect.NEVER`——默认跟随重定向会把"401 被改写成 302 跳登录页"这类 bug
   静默吃掉，测试反而变绿；② 每个 IT 类用自己的 MySQL 库（`it_camunda_*`），并配 `reuseForks=false`——
   Camunda 的"表是否存在"探测带 JVM 级缓存，同 JVM 连第二个库会误判已建表；③ 流程末尾 `asyncBefore` 的通知节点仍用 `ManagementService.executeJob`
   推进，这是唯一不走 HTTP 的地方。
6. **并发收益要用"延迟差"钉住，别只断言结果对不对**。`asura-completablefuture` 的三路下游延迟固定为
   80/100/60ms，串行 240ms、并行约 110ms，所以断言 `costMillis < 240`——把 `parallel` 换成三次顺序调用，
   结果字段一模一样、功能"看起来正常"，但这条会立刻红。这是"实现方式"能否被测试守住的典型例子：
   没有固定延迟差就只能靠 `Thread.sleep` 赌，那种测试不可信。

## 5. 中间件模块的约定

- **容器基类放在 `asura-test`**（以 `test` scope 引入）。当前已提供 `AbstractRedisIntegrationTest`、`AbstractPostgresIntegrationTest`、`AbstractMySQLIntegrationTest`、`AbstractMongoIntegrationTest`（副本集）、`AbstractMySQLMongoIntegrationTest`（两个库同时起，给跨库事务用）、`AbstractRabbitIntegrationTest`、`AbstractElasticsearchIntegrationTest`、`AbstractNeo4jIntegrationTest`、`AbstractPulsarIntegrationTest`、`AbstractRocketMqIntegrationTest`。Kafka 不用容器，见下条的例外说明。
- **ES 客户端有两个坐标，必须同版本；镜像版本对齐的是"它们共同的大版本"**（4.6.181 实锤）：
  `co.elastic.clients:elasticsearch-java` 是高层 API，`co.elastic.clients:elasticsearch-rest5-client` 是传输层。
  后者由 `spring-boot-elasticsearch` 传递引入、版本只由 Boot BOM 决定，前者如果被根 pom 单独提到更高版本
  （实测曾经是 9.5.7 vs 9.5.6），编译和启动都不报，**第一次真正发请求才 `NoSuchMethodError`**。
  所以根 pom 一律不管这两个坐标，`scripts/check-bom-coverage.sh` 的第 5 项就是拦这个。
  排查手法：`mvn -pl asura-elasticsearch -am dependency:tree | grep -iE "elasticsearch-java|rest5-client"`，
  两行版本号必须一模一样。
- **ES 的容器不用 `testcontainers-elasticsearch` 模块**：它就是 `GenericContainer` 的薄封装。在基类里起官方镜像（`discovery.type=single-node` + 关 security），并通过 `@DynamicPropertySource` 注入 `spring.elasticsearch.uris`。镜像大版本要和客户端对齐（本项目客户端 9.x，镜像也用 9.x）。
- **ES 容器必须给够堆、并关掉磁盘水位**（4.6.100 实锤）：`ES_JAVA_OPTS=-Xms1g -Xmx1g`（512m 时 ES 9 起得来，
  但索引建出来后分片永远不 active）；`-Ecluster.routing.allocation.disk.threshold_enabled=false`
  （Docker Desktop 虚拟盘常年 95%+，到 flood 水位就拒绝分配分片，索引直接 red）。症状都是
  `primary shard is not active Timeout: [1m]`，看着像应用 bug，其实是环境。另外 `docker run <es-image> -E...`
  不生效（entrypoint 把 `-E` 当可执行文件），命令要写成 `<es-image> elasticsearch -E...`，
  Testcontainers 里对应 `.withCommand("elasticsearch", "-E...")`。
- **容器必须 JVM 级单例，且不要加 `@Container`**。加了 `@Container` 是"每个测试类启动一次、类结束就停"，而 Spring 的 `ApplicationContext` 是按配置缓存的——第二个测试类会复用指向已停止容器的旧上下文，报 `Connection reset`。基类里用静态字段手动 `start()`，由 Ryuk 在 JVM 退出时回收。
- 连接信息不写死：基类用 `@DynamicPropertySource` 注入 host/port，禁止在测试里硬编码 `localhost:6379`。
- Docker 不可用时自动跳过：基类上的 `@Testcontainers(disabledWithoutDocker = true)` 已处理，子类只需 `extends`。
- **跑完必须销毁测试容器（固定步骤）**。每一轮 IT 结束执行
  `docker rm -fv $(docker ps -aq --filter "label=org.testcontainers=true")`，只清带 Testcontainers
  标签的容器，绝不碰 `asura-mysql`、`yc-*`、`yichen-*` 等业务容器。中途 kill 构建会留下孤儿容器，
  占满 Docker 内存与 InnoDB AIO，症状是后面的 MySQL 容器起不来（`io_setup() failed with EAGAIN`）。
  同一症状的预防手段是多容器模块在基座里加 `.withCommand("mysqld", "--innodb-use-native-aio=0")`。
  **`-v` 不能漏**（4.6.293 实锤）：Testcontainers 给容器挂的是匿名卷，`docker rm -f` 只删容器、
  卷会留下。日积月累把 Docker 虚拟盘的 58.4G 占满，接着所有容器起不来，容器日志里是
  `posix_fallocate ... error number 28` / `No space left on device` / `The table 'time_zone_transition' is full`，
  而外层只看到"启动超时/容器为 null"。一次清理就回收了 20.8G（166 个孤儿卷）。

  这件事已经收成一个脚本：**`./scripts/clean-testcontainers.sh`**（`--dry-run` 只看不清）。
  它做两件事，边界写死在代码里：容器只认 `label=org.testcontainers=true` 且带 `-v`；
  卷只清**匿名**卷——名字是 64 位十六进制且 `dangling=true`（当前没有任何容器在用）。
  具名卷哪怕悬空也不动（可能是自己的数据卷）。实测一次回收 3.43G / 37 个（`60 卷 → 23 卷，可回收 0B`）。
  `it-check.sh`、`release-check.sh`、`healthcheck.sh --with-it` 的收尾都改成调它，不再各写一遍。
- **容器启动超时要显式给，别用子类默认值**（4.6.294 实锤）：`PulsarContainer` 默认只等 30 秒，
  而 standalone 要起 broker + bookkeeper + zookeeper；同机还有别的构建与容器在抢 CPU 时，
  刚好卡在 30.60 秒超时 → `Wait strategy failed. Container is removed`，再被 `ContainerSupport`
  的兜底吞成"容器为 null"，看着像断言写错。ES / RocketMQ 早就是 `Duration.ofMinutes(3)`，Pulsar 同样处理。
- 默认不开 integration profile。需要中间件的测试不能拖慢日常 `mvn test`。
- **缓存类测试要确认写入是同步的**。Spring Data Redis 4.2 的 `RedisCacheWriter` 默认异步写，
  `clear()`/`evict()`/`put()` 提交后台任务就返回：`clear()` 之后立刻 `KEYS` 还能查到条目，1 秒后才空。
  症状是"回源次数差一"的偶发红灯，单跑绿、整套跑红。本项目在 `RedisConfig` 里用
  `RedisCacheWriter.create(factory, c -> c.immediateWrites(true))` 关掉了；
  测试侧在 `@BeforeEach` 清完缓存后加一条"不得有残留"的断言，开关被误删时当场报出来。
  同一条对生产也成立：`@CacheEvict` 之后紧接着读会读到旧值。
- **Kafka 是唯一例外：用 `@EmbeddedKafka` 而不是 Testcontainers**。spring-kafka-test 自带进程内 KRaft broker，毫秒级启动、不依赖 Docker，比拉一个容器更划算。代价是必须在发消息前等分区分配完成，否则用例会偶发超时：
  ```java
  @Autowired KafkaListenerEndpointRegistry registry;

  @BeforeEach
  void waitUntilListenersAssigned() {
      ContainerTestUtils.waitForAssignment(registry.getListenerContainer("orderEventsListener"), 3);
  }
  ```
  配套要求：监听器写显式 `id`（`@KafkaListener(id = "orderEventsListener", ...)`），否则容器 id 是自动生成的、测试拿不到；topic 只在一处声明（应用自己的 `TopicBuilder` 配置），不要在 `@EmbeddedKafka(topics = ...)` 里再写一遍，否则两边分区数不一致会静默用错配置。
- **macOS + Docker Desktop 上 `localhost` 会先把容器探丢（4.6.133 实锤）**。症状：容器确实起来了、
  `docker ps` 里 Up，但 Testcontainers 的端口等待策略探 `localhost:<port>` 一律 `Connection refused`，
  等满 3 分钟后容器被回收，Spring 接着连同一个地址、再拒一次，报出来的地址像"随机端口没人监听"。
  根因是 `localhost` 优先解析成 IPv6 `::1`，而 Docker Desktop 的端口只发布在 `127.0.0.1`。
  跑 IT 前加一行：`export TESTCONTAINERS_HOST_OVERRIDE=127.0.0.1`。
  判断顺序固定成三步，别急着改代码：①手动 `docker run` 同一镜像同一组环境变量，`curl` 通不通；
  ②通 → 是 host 解析或等待策略，加 override；③不通 → 才是镜像/参数/资源问题。
  `asura-elasticsearch` 19 条 IT 就是这样从"全红"到"全绿"的，代码一行没动。

## 6. 改动一个模块时的检查清单

1. 这个模块的逻辑是否值得测？纯演示、依赖外部不可控系统的（arthas、skywalking、kubernetes）可以只标"示例，无自动化测试"。
2. 有没有 `contextLoads` 空壳？有就替换成真实断言，或直接删掉。
3. 新增测试是 `*Test` 还是 `*IT`？按是否依赖外部环境判断，不要为了跑得快把集成逻辑塞进单元测试。
4. 断言是否落在业务结果上（状态、数量、历史轨迹），而不是"没抛异常"。
5. 异步/定时/重试路径是否覆盖？至少在一条用例里显式触发。
6. 失败路径是否覆盖？错误码、边界事件、回滚语义。
7. **改的是"默认值/开关"这类横切配置吗？** 是就不要只改被点名的那一个模块——
   同一个默认值在几十个模块里生效，`grep` 一遍、批量补配置、全仓跑一遍单测，看哪几家挂。
   挂的那几家是"原本有一条依赖默认值的断言"的信号，要逐条判断是新行为更对还是旧断言更对。
7. 测试能否在干净环境重复跑？不依赖执行顺序、不依赖上一次留下的数据。
8. 包结构是否合规？跑 `./scripts/check-module-structure.sh <module>`，必须输出"合规"（见 `ARCHITECTURE.md` 第 4.1 节）。
9. 端口改了吗？改了就跑 `./scripts/check-doc-ports.sh`，它会比对代码里的 `server.port` 与 `ARCHITECTURE.md`
   模块表的标注，两个方向都查（缺标注 / 标注过期）。端口是全仓最容易漂的信息，靠人记必然漏。
10. 挪过包吗？挪完跑 `./scripts/check-skeleton-packages.sh --strict`（禁止 `support`/`common`/`api`）
   与包路径一致性检查。挪包的连带影响有三处：测试类与被测主类同包可见性（不跟着走就编译失败）、
   `package` 声明与目录不一致（编译不报错，最难发现）、测试辅助类失去归属（统一进 `testsupport`）。
   这两条已随 `verify` 自动执行（根 pom 的 `structure-check-*` profile），`mvn install`
   跑通即代表检查通过；只改文档时用 `-Dstructure.check.skip=true` 跳过。
11. 加了新模块吗？跑 `./scripts/check-bom-coverage.sh`：每个 `asura-*` 模块都必须在根 pom 的
   `<dependencyManagement>` 里有一条（`asura-bom` 只是根 pom 的导出物，根 pom 管不到的坐标，
   对外 import 了 BOM 照样报 `dependencies.dependency.version is missing`），`<type>` 要和 packaging 对齐
   （pom 打包写成 jar，使用方就去找 `.jar` 然后失败），模块 pom 里引用内部坐标不许硬编码 `<version>`。
   这条也随 `verify` 自动执行，脚本本身带负向用例：删掉任意一条管理条目必须报错。
12. 加测试吗？跑 `./scripts/check-empty-tests.sh`：`@Test` 方法体里除注释外一个语句都没有就报
   （不限于方法名叫 `contextLoads`）。这条也随 `verify` 自动执行，理由见第 7 节第一条反模式。
13. 写过 `@ExceptionHandler(Exception.class)` 吗？跑 `./scripts/check-exception-exits.sh --strict`：
   凡是拿 `Exception` 兜底的 handler，都必须「继承 `ResponseEntityExceptionHandler`」或「显式接住
   `NoResourceFoundException` / `HttpRequestMethodNotSupportedException` /
   `HttpMediaTypeNotSupportedException`」这三条，否则 404/405/415 全被抬成 500。
   存量缺口登记在 `scripts/exception-exits-baseline.txt`，修好一个删一行（棘轮，只减不增）。
   这条是静态扫描、不进 `verify`（不会替人改代码，跑红了要看具体 handler）。

14. 同一个接口的错误响应是不是同一套形状？跑 `./scripts/check-error-envelope.sh --strict`：
   13 号脚本只查"4xx 会不会被洗成 500"，查不出另一半——handler 只接了业务异常，
   框架自己抛的 404/405/415 落到 Spring 默认响应 `{timestamp,status,error,path}`，`error` 还是英文
   `Not Found`。于是同一接口 400 一套信封、404 另一套，前端按 `error` 判类型要维护两套映射。
   判定：每个 `@RestControllerAdvice` 要么继承 `ResponseEntityExceptionHandler`，
   要么显式接住 `NoResourceFoundException` / 405 / 415 三条；另报告"没写 `@Order`"的（风险提示，不计入缺口）。
   405 与 415 两对类名都算数：MVC 是 `HttpRequestMethodNotSupportedException` /
   `HttpMediaTypeNotSupportedException`，WebFlux 是 `MethodNotAllowedException` /
   `UnsupportedMediaTypeStatusException`。**只认 MVC 那套会把所有 WebFlux 模块误报成缺口**
   （4.6.95 在 `asura-redis-reactive` 上实证，脚本已同步放宽）。
   存量登记在 `scripts/error-envelope-baseline.txt`（初建时 20 家），同样是棘轮，只减不增。
   配套的测试写法：形状断言要落在 `error` 码 + `message` 内容，并用
   `jsonPath("$.timestamp").doesNotExist()` 钉住"框架默认响应没有接管"，只断状态码的用例对它无能为力。

15. 控制器有没有自己拼响应、绕过信封？跑 `./scripts/check-controller-4xx.sh --strict`：
   14 号只扫 advice 的出口，控制器里 `ResponseEntity.notFound().build()` 出来的 404
   根本不经过 advice——状态码对、body 空、没有 `Content-Type`，前端按信封解析拿空串。
   `asura-ai` 4.6.112 实测了 5 处，全都是 `status().isNotFound()` 这种断言看不出来的。
   判定：`*Controller.java` 里出现 `notFound()/badRequest()/unprocessableEntity()` 后接 `.build()`，
   或 `.status(...).build()`，即算缺口。存量登记在 `scripts/controller-4xx-baseline.txt`
   （`asura-redis-jedis`、`asura-temporal`），棘轮只减不增。

16. 框架自己抛的 4xx 是中文还是英文？跑 `./scripts/check-framework-titles.sh`（默认就是严格模式，
    没有 `--strict`；现场排查才用 `--lenient`）：
   继承 `ResponseEntityExceptionHandler` 只覆写业务异常那几个方法时，404/405/406/415/参数类型错
   全走父类默认实现——父类只保证状态码，**不翻译文案**，于是同一个服务里业务错误是中文、
   框架错误是英文（`No static resource api/nope.`、`Failed to convert 'Last-Event-ID' with value: 'abc'`）。
   `asura-sse` 4.6.113 与 `asura-security` 4.6.114 都实测过，修法都是一处覆写 `handleExceptionInternal`。
   判定：`extends ResponseEntityExceptionHandler` 的类必须出现 `handleExceptionInternal`；
   存量登记在 `scripts/framework-titles-baseline.txt`（初建时 9 家），棘轮只减不增。
   验收要拿**已认证的令牌**去打 404/415：未认证时 `/api/**` 先被 401 拦下，永远看不到框架那层。

17. 关了某个 Jackson 的「宽容」开关吗？关完必须回头看一眼错误文案。
   `accept-float-as-int=false` 只负责让 `0.5` 变 400；至于 400 里写什么，是各家 handler 的事。
   4.6.134 扫的 6 家里 5 家把「小数给了整数字段」报成「请求体格式错误，请检查 JSON 结构」——
   JSON 语法完全正确，调用方会去数括号。判定：一条「类型错」与一条「语法错」必须是**两句不同的话**，
   两句共用一句就是缺口。顺带两条连带缺陷一起查：负数的 TTL/数量被下游拒绝后是不是 500 而不是 400；
   `0` 是不是被当成"不过期/不限量"静默接受。
18. 断言 `ProblemDetail` 的自定义属性（`field`、`errors`）吗？只能在真端口断言。
   `standaloneSetup` 拼的 MockMvc 没有 Boot 的 `ProblemDetailJacksonMixin`，`$.field` 恒为空；
   同理 `spring.jackson.*` 一律不生效（4.6.134 里同一个 `1.9` 在单测返回 200、在真端口返回 400）。

19. 动过 `spring.jackson.*` 这类 mapper 级开关吗？动完必须跑 IT，单测绿了不算数。
   单测里 `new ObjectMapper()` / `new TraceCodec(new ObjectMapper())` 用的是 Jackson 默认值，
   与容器读 yml 之后那份配置是两套。4.6.134 就是：`fail-on-unknown-properties: true` 打开后，
   `ParcelTrace` 的 `isTerminal()` / `isAlerting()` 被当属性写出、record 只认 5 个组件，
   消息「自己发、自己收不了」，RocketMQ 反复重投，IT 六条各自等满 30 秒超时——
   单测 128 条全绿，因为它们用的是关着开关的裸 mapper。
   判据：会被 `writeValue` + `readValue` 同一个类的链路（消息、缓存）里，凡有
   `public boolean isXxx()` 派生方法，都该标 `@JsonIgnore`（或类上 `@JsonIgnoreProperties`）。

## 6.5 分层跑：全量只在必要的时候

1.6.8 发版的实测账：一次完整 `release-check.sh --with-mutation` 是 **82 分钟**（全仓 install 含 1089 条 IT
占 34 分钟），那天前两轮又被 `SseHeartbeat` 偶发与 PIT `MEMORY_ERROR` 各打回一次（104 分 + 41 分），
一天里 **3.7 小时全花在"整跑"上**。而当天 80% 的改动是"只动一个模块"——整跑不会多给一条信息，
只把反馈周期从 2 分钟拉到 80 分钟。所以定一条口径：**按改动范围选闸门，全量是例外不是默认。**

### 三档，按改动范围选

| 档 | 什么时候 | 跑什么 | 成本 |
| :--- | :--- | :--- | :--- |
| 单模块 | 只动了某个模块的主代码/测试/README | `mvn -pl <模块> -Dtest='!*IT' -Dstructure.check.skip=true test` → 同模块加 `-Pcoverage verify` → `./scripts/it-check.sh <模块>` → `./scripts/mutation-check.sh <模块>` → `./scripts/healthcheck.sh <模块>` | 2~12 分钟 |
| 跨模块 | 动了根 pom / BOM、横切默认值与开关、公共 starter、`scripts/`、被多个模块调用的链 | 单模块那套逐模块跑 + `./scripts/healthcheck.sh --all` + 全仓 `mvn -DskipTests install` | 15~40 分钟 |
| 全量 | 只有四种：① 打 tag 发版；② 改 CI workflow 或发版脚本本身；③ 依赖大版本升级；④ 距上次全绿已隔多轮改动且本次要对外交付 | `./scripts/release-check.sh`（发版再加 `--with-mutation --with-deps`） | 约 2 小时（1.6.9 实测 125 分 02 秒，含启动冒烟与变异） |

"这次算不算必要"就问三条：**改了根 pom 吗？改了横切默认值吗？这次要对外承诺吗？**
三条全"没有"，就停在单模块档。

### 固定顺序：先便宜后贵

`静态检查 → 单测 → 覆盖率 → IT → 变异 → 全量`。**哪一层红了就停**，不要"顺便把后面也跑跑"——
后面的层只会在前面的错误上再叠 30 分钟，且失败点被埋在后面更难读。

### 三件不许做的事

1. 迭代途中跑完整 `release-check.sh` 求"心里踏实"：不发版就是白扔 80 分钟。
2. 用全仓 `mvn install` 代替 `-pl <模块>`：一次 30+ 分钟，而单模块通常 1~3 分钟。
3. 前台跑长任务：这台机器上 30 分钟的工具超时会把 PIT / failsafe 杀成孤儿进程和孤儿容器，
   后面还得先清容器再重跑（见第 5 节与第 10 节"三层与资源约束"）。

### 什么时候**不许**省 IT 和变异

- 必跑 IT：动了 `spring.jackson.*` 一类 mapper 级开关、构造器注入、SQL/装配/端口、Testcontainers 配置
  （判据见第 6 节第 19 条：单测里是裸 `ObjectMapper`，与容器读 yml 后那份配置是两套）。
- 必跑变异：改了被测逻辑或断言。只改文档、注释、README 时不跑。

### 发版当天怎么把"白跑 80 分钟"的概率压到最低

先 `./scripts/release-check.sh --skip-it`（约 25 分钟，只跑单测 + 体检 + 覆盖率），绿了再上完整模式。
两条命令的口径同源，`--skip-it` 能提前抓到的编译错、单测红、覆盖率跌破，不必等到 80 分钟那轮才暴露。

### 这道口径有脚本兜着，不靠自觉

完整模式必须先确认：交互终端里要输入 `yes`；非交互环境（脚本、Agent、CI 里跑）必须显式加 `--yes`
或设 `RELEASE_CHECK_FORCE=1`，否则**在构建开始前就退出码 2 返回**并打印"如果你只改了一个模块，
去跑单模块四道闸"。`--skip-it` 属迭代档，不需要确认。

这个闸门本身是"没开始构建就退"——拒绝的成本是 0 秒，误跑的成本是 80 分钟，所以宁可多问一句。

## 7. 反模式

- `@SpringBootTest` + 空 `contextLoads`：只证明能启动，成本是每次构建起一遍容器。
- 硬编码本机端口/账号：换台机器就红。
- 用 `Thread.sleep` 等异步结果：慢且偶发失败。
- 只断言正常路径：异常分支恰恰是生产最容易出问题的地方。
- 为了让测试过而放宽断言：测试失去意义，比没有测试更危险。
- **只测 service 层就认为"接口测过了"**：`asura-camunda` 8 条 IT 全绿时，密码编码器用错、`/error` 未放行
  导致所有错误响应变 302、缺参返回 500 这三个问题一个都没暴露——它们全在 HTTP 层，而 IT 直接注入 service
  调方法，不经过 Tomcat。涉及安全链的模块，要么 `webEnvironment = RANDOM_PORT` 发真请求，
  要么按 `MODULE_REVIEW` 4.12 的清单（归档卷）`java -jar` 起服务逐条 curl。
- **把"框架默认值会帮我兜住"当成防御写进测试**。`asura-ai`/`asura-mongodb`/`asura-elasticsearch` 三条用例
  原本都发 `{"id":"forged-id"}` 断言 200/201、再断言实体里 `id` 是 null——靠的是 Jackson 2 那个
  `FAIL_ON_UNKNOWN_PROPERTIES=true` 的默认值。Boot 4 换成 Jackson 3 后默认值翻成 `false`，
  防线当场变成"静默接受"，而三条测试一条都没红（因为它们的断言还是成立的）。
  改成显式配置 + 400 点名之后，测试才真的在验证"客户端知道自己错了"。
  同一个版本还翻了另一个默认值：`FAIL_ON_TRAILING_TOKENS` 从 `false` 变 `true`。粘包报文在 Jackson 2 下
  "静默只解析第一条"，在 Jackson 3 下抛 `MismatchedInputException`。看起来"变好了"，但对自定义协议栈来说
  失败模式只是从"静默丢"变成"报错后照样整帧丢"，帧解码器该写还得写（4.6.186）。
  **升级大版本时，默认值翻转要逐个 `isEnabled()` 实测**，别背 Jackson 2 的默认值。
- **判断"这个依赖到底谁在用"，别靠 grep，靠 `dependency:analyze`**。全仓一条命令：
  `mvn -o dependency:analyze -DignoreNonCompile=true`，输出分"Used undeclared（用了却没声明，靠传递活着）"
  和"Unused declared（声明了没人用）"两栏。前者在 BOM 一动就会消失，后者是纯粹的负担。
  `-DignoreNonCompile=true` 只看 compile/runtime/provided，更适合判断生产代码的真实依赖；
  报"某个坐标 70 个模块 unused"这种大面积命中时，先怀疑**根 pom 的 `<dependencies>`**——那是继承，不是声明（4.6.183）。
- **`instanceof` 一个 Jackson 异常类，等于把这段代码钉死在 Jackson 2**。Boot 4 的 HTTP 层跑 Jackson 3，
  `HttpMessageNotReadableException` 的 cause 是 `tools.jackson.databind.exc.MismatchedInputException`，
  和 Jackson 2 的 `com.fasterxml.jackson.databind.JsonMappingException` 同名同义、**类型不兼容**。
  `asura-elasticsearch` 的 `readableReason` 里那个 `instanceof JsonMappingException` 因此永不命中，
  `"price":"abc"` 只回一句「字段类型不匹配」，Jackson 说的"收到 abc、期望 Double"全丢了（4.6.182）。
  修法是按类名认 + 反射调 `getOriginalMessage()`，和 `unknownFieldOf` 同一套路。
  测这条必须发**结构合法、值类型错**的请求体：`@JsonCreator` 抛的 `IllegalArgumentException` 走另一条分支，测不到它。
- **"两套 JSON 栈"这类问题，只有断言类型才看得出来**。Boot 4.2 的 ES 自动配置只给 Jackson 2 的
  `JacksonJsonpMapper`，想换 `Jackson3JsonpMapper` 必须自己声明 `JsonpMapper` bean。bean 没生效时
  读写全都正常，所有功能用例一条都不会红——所以 `ProductSearchIT` 里专门留了一条
  `assertThat(jsonpMapper).isInstanceOf(Jackson3JsonpMapper.class)`（4.6.187）。
  同理，任何"换掉框架默认实现"的改动，都要有一条断言"换的那个真的在跑"。
- **消息消费失败分两条路，只有一条能被 `DefaultErrorHandler` 接住**。反序列化失败发生在 `poll()` 阶段，
  抛的是 `RecordDeserializationException`，异常根本没进监听器；容器对它的处理是 seek 回原 offset，
  **一条坏报文能把整个分区卡死**（`asura-kafka` 实测：同一条 offset 反复刷，后面的好消息永远轮不到）。
  所以"坏报文之后的好消息还能消费"这条用例（`partitionIsNotStuckAfterBadPayload`）才是真正的回归测试，
  只测"坏报文进了死信"发现不了卡死——坏消息照样进 DLT，只是分区从此不再前进。
  配套三件事一起做：consumer 换 `ErrorHandlingDeserializer` + `spring.deserializer.value.delegate.class`；
  `addNotRetryableExceptions(DeserializationException.class)`；死信消费者换 `StringDeserializer`
  （继续用 `JsonDeserializer` 会再炸一次、被转投成 `<dlt>-dlt`，一层层加后缀）。
- **服务注册类模块的 IT，注册地址必须是"容器能回连到的宿主"**。Consul/Nacos 这类注册中心跑在容器里时会主动回连
  实例的健康检查 URL。IT 里如果让它探测本机网卡（得到 `192.168.x.x`），macOS/Windows 的 Docker Desktop 里
  容器访问宿主局域网 IP 是不通的（`curl` 直接 000，`host.docker.internal` 才 200），于是注册成功、
  端口也对，但 `/v1/health/service?passing=true` 永远为空、`/actuator/health` 一直 `DOWN`。
  修法是在测试基类里设 `spring.cloud.consul.discovery.hostname=host.docker.internal`
  （键名是 `hostname`，不是 `host`，写错静默无效）。生产注册真实地址，这条只属于测试环境（4.6.190）。
- **测试代码自己也会把中间件打到限流**。`HttpClient.newHttpClient()` 每个请求都新建一个连接池且从不 close，
  Consul 侧连接一路堆积，最后回 `429 Your IP is issuing too many concurrent connections`——正文不是 JSON，
  下一步 `readValue` 抛 `Unrecognized token 'Your'`，看着像 JSON 解析问题。两条一起改：客户端提成静态常量复用；
  封装方法里检查状态码，非 2xx 直接抛"状态码 + URL + body"，别让错误信息停在"解析失败"（4.6.190）。
- **"上游没有新版本，只能等"这句话要先反编译再信**。文档里长期写着"spring-kafka 只有 Jackson 2 版序列化器"，
  实际 `spring-kafka-4.2.0.jar` 的 `support/serializer/` 里同时有 `JsonSerializer`（Jackson 2）和
  `JacksonJsonSerializer`（Jackson 3，内部 `tools.jackson` 的 `JsonMapper`），配置键一模一样。
  判据永远是 `unzip -l` + `javap -p` 看类型签名，不是记忆、不是文档、也不是"上次谁说的"。
  换实现这类改动同样只有断言类型才测得出来（4.6.189）。
  两个测试侧的坑：①`kafkaTemplate.send(topic, key, "{\"orderId\":")` 造不出"坏 JSON"——
  `JsonSerializer` 会把这串字符再包一层引号，落到 topic 上是合法 JSON 字符串，要发原始字节就得另开
  `KafkaProducer` + `ByteArraySerializer`；②死信里 `byte[]` 被 `JsonSerializer` 编成 base64
  （`{"orderId":` → `"IntcIm9yZGVySWRcIjoi"`），看不出原文，得给 recoverer 按类型注册
  `byte[].class → ByteArraySerializer` 的模板，并断言 `dead.payload()` 等于原文（4.6.188）。
- **给 Redisson 的 `JsonJackson3Codec` 传自定义 `ObjectMapper`，等于关掉了 default typing**。
  `JsonJackson3Codec(ObjectMapper)` 只把 mapper 存下来，不做 `activateDefaultTyping`；远程服务的参数放在 `Object[]` 里，
  没有类型信息，服务端读成 `LinkedHashMap`，方法一调用就炸。表现是**客户端 ACK 超时、服务端一行 `Can't process the remote service request`**，
  四条 IT 一起红。正确用法是无参构造（它自己 build 带 typing 的 mapper），要改时间格式也只能在它建的 mapper 上想办法，
  别换 mapper。Jackson 3 已内建 `java.time`，`Instant` 默认就是 ISO 字符串，本来也不需要再配（4.6.185）。
- **用裸 `ObjectMapper` 测编解码往返**：它测的是"Jackson 默认配置下能往返"，不是"这个服务能往返"。
  `fail-on-unknown-properties`、`accept-float-as-int`、命名策略这些都在 yml 里，`new ObjectMapper()`
  一个都读不到。编解码测试的 mapper 要与容器口径一致（`JsonMapper.builder().enable(...).build()`），
  否则测试通过的每一天，生产都在重投消息。
- **关掉一个宽容开关，就以为"错误已经处理好了"**。`accept-float-as-int=false` 把 `{"status":0.5}`
  从"静默截成 0"变成 400，状态码对了；但五家的 body 还是「请检查 JSON 结构」——问题不在 JSON，
  在字段类型。开关只决定"拒不拒"，文案决定"调用方下一步做什么"，两件事都要验。
- **凭 Boot 3 的记忆写 IT 的 import**：`TestRestTemplate` 在 Boot 4 是
  `org.springframework.boot.resttestclient.TestRestTemplate` + `@AutoConfigureTestRestTemplate`，
  模块 pom 要额外引 `spring-boot-resttestclient`。§8 里已有三处记过这件事，仍然在 4.6.134
  踩了第二次（`asura-redis-jedis` 直接编译失败）——写之前 `grep` 一个现成 IT 抄 import，比记更可靠。
- **看到"这半支不可能走到"就直接删分支**。`JavaCodeValidator` 的
  `name.equals(forbidden) || name.endsWith("." + forbidden)` 看第一眼像死的——`name` 是"作用域.方法"，
  怎么可能等于 `"System.exit"`，偏偏短名调用算出来就是 `"System.exit"`。删掉 `equals` 之后
  `System.exit`/`Files.write` 全部漏拦，四条既有用例当场红、一条 controller 用例 NPE。删除前先跑一遍，
  比读代码可靠；确实不可达的（解析成功必有 `getResult()`、`Object#getSuperclass()` 为 null 但上游已挡）
  才删，并在 `MODULE_REVIEW` 里留一条"为什么它不可达"。
- **示例数据里的 BCrypt 密文不验证就当它对应注释里的密码**：hash 不可读，`{bcrypt}$2a$...` 写错、或者
  编码器不认 `{id}` 前缀，症状都是"密码怎么试都登不上"，而单元测试通常不覆盖登录。加一条"用示例账号
  真发一次 Basic Auth 请求"，比事后排查一晚上便宜。

## 8. 各模块测试现状（逐模块）

逐模块笔记（99 条，含 `asura-poi`、`asura-thrift` 等已删除模块：谁测够了、缺口在哪、哪个坑是怎么发现的）已迁到 `docs/testing/MODULE-NOTES.md`。
那是**冻结的历史笔记**，不再追加、不再修订——它只是"当时怎么想的"的存档，不是当前数字的来源。

数字不用记，也不用在这里抄第二份。唯一来源是各模块 `README.md` 的 `单元测试 N 条` / `集成测试 N 条`
与 `scripts/coverage-baseline.txt`，一条命令看全仓：

```bash
./scripts/check-doc-numbers.sh --tsv            # 模块 | 单测 | IT | 文档写没写条数 | 有没有 IT
./scripts/coverage-summary.sh --check-baseline  # 覆盖率现值 vs 基线，谁跌了
```

要抄一段写法，按顺序读这三个样板（正文在前面的章节，笔记在存档里）：

| 样板 | 学什么 | 位置 |
| --- | --- | --- |
| `asura-camunda` | 装配类怎么测：起容器 + 断言自动配置真的生效 | 本文件第 4 节 |
| `asura-arthas` | "被诊断服务"型怎么测：排掉 starter 自己的 auto-configuration 再断言状态 | `docs/testing/MODULE-NOTES.md` |
| `asura-netty` | 出口异常怎么测：400/500 统一错误体、资源路径的空/空白/带斜杠 | `docs/testing/MODULE-NOTES.md` |

## 9. 覆盖率：口径、脚本与门槛

### 为什么单独做

做这套机制的时候，909 条单测挂在 75 个模块上，但"哪里测够了、哪里只有几条浅层用例"此前只能靠翻文档猜。
覆盖率把这件事变成一个可以排序的数字，也是唯一能在 CI 里防"新增代码没人测"的机制。

### 两个口径，差别很大

同一个仓库、同一批测试，因为 `-Pintegration` 加不加，数字差一倍：

| 口径 | 命令 | 行覆盖 | 分支覆盖 | 方法覆盖 | 有报告的模块 |
| :--- | :--- | ---: | ---: | ---: | ---: |
| 只跑单测 | `mvn -B verify -Pcoverage` | 32.58%<br>(4458/13683) | 44.23% | 30.05% | 64 |
| 单测 + 集成测试 | `mvn -B verify -Pcoverage -Pintegration` | **76.43%**<br>(11080/14497) | 61.83% | 78.59% | 71 |

这个差距本身是结论：**本仓库的验证重心在集成测试，不在单测**。多数中间件模块的主代码
（连接、自动配置、模板封装）只在真实容器里才会被执行，单测口径下它们是 0%——
`asura-elasticsearch` 过去几乎全是 `*IT`，单测口径只有 86.27%，1.3.0 已补到 100%（做法见下），
第二轮又把分支从 46/50 补到 76/76；
`asura-temporal`、`asura-ddd-structure`、`asura-modulith-structure`、`asura-security`、`asura-flowable`
在 1.3.0 都已从低位补到 100%。所以：

- **不要拿单测口径的数字评价模块质量**，它衡量的是"不依赖外部世界的部分被覆盖了多少"。
- 门槛与趋势判断用全量口径（含 IT）。CI 的 `full` job 就是全量。

### 怎么跑

```bash
mvn -B verify -Pcoverage                    # 单测口径，快，日常自查
mvn -B verify -Pcoverage -Pintegration      # 全量口径，要 Docker，约 1 小时
./scripts/coverage-summary.sh               # 汇总：全局 + 按行覆盖率升序列出所有模块
```

覆盖率默认不采：JaCoCo agent 会让测试慢 10% 左右，而改一个模块时没人看这个数。
`-Pcoverage` 才开，CI 的 `full` job 固定带着它。

脚本参数：

| 参数 | 作用 |
| :--- | :--- |
| `--top N` | 只看最差的 N 个模块 |
| `--min-lines N` | 忽略代码行数少于 N 的模块（避免几十行的小模块刷屏） |
| `--fail-under N` | 全局行覆盖率低于 N% 时退出码为 1，CI 用这个卡门槛 |
| `--check-baseline` | 与 `scripts/coverage-baseline.txt` 逐模块比对，任一模块跌破 0.5 点退出码为 1 |
| `--write-baseline` | 合并写基线：只更新本次有报告的模块，保留其它模块旧值 |
| `--reset-baseline` | 丢弃旧基线，完全按本次报告重写（口径变更时用） |
| `--tolerance N` | 比对容差，默认 0.5 点 |
| `--verbose` | 额外打印分支覆盖率与方法覆盖率两列 |

测试 JVM 的堆上限统一在根 POM 的属性 `<argLine>-Xmx2g</argLine>`，surefire 与 failsafe 都默认读这个属性；
JaCoCo 的 `prepare-agent` 会把 `-javaagent` **拼在这个值前面**，所以不要在插件配置里再写一份 `argLine`
（`jacoco` 没有 `argLine` 参数，写了也不生效，只会让人以为堆上限设过了）。要临时放大只在命令行传
`-DargLine="-Xmx4g"`，它会覆盖属性值。实测 `asura-shardingsphere` 45 条 IT 在 2g 下全绿。

### 门槛规则

两道门槛同时生效：**全局行覆盖率 ≥ 75%**（防整体崩盘）和**逐模块不跌破基线**
（防单模块退化被全局均值稀释）。前者在 CI 与 `release-check.sh` 里都卡，后者在
`release-check.sh` 与 CI 的 `full` job 里都卡。

现值和门槛都在 `MODULE_REVIEW` 4.25 节记账（归档卷）。规则两条：

1. **只许抬，不许降**。门槛低于现值 1~2 个点即可，留出执行顺序带来的抖动余量，
   不要卡在现值上——那会让 CI 变成抽奖。
2. **抬门槛前先把薄弱的补上**，而不是先改数字。`asura-ai` 已从 20.44% 补到 100%（1.3.0），
   `asura-test` 是唯一需要**双口径**的模块：只跑单元 8.9%（分子只有 `Wait`+`ContainerSupport`），
   单元+IT（`-Pintegration -Pcoverage verify`）行 74.8%、类 14/14——剩下 65 行是"容器起不来"才走的分支。
   它就是测试支撑库，可执行行几乎都在"起容器+注入属性"里，别拿单口径的数字当待办。
   当前低于 60% 的只剩
   `asura-batch`（已换真实库并完成第二轮）。`asura-camunda` 已从 19.93%、`asura-temporal` 已从 44.37%、
   `asura-resilience` 已从 19.61% 补到 98.04%（剩余 2 行为不可达的 `InterruptedException` 分支）（1.3.0）。

### 加了覆盖率之后暴露的第一个问题：时间敏感测试

全量第一次跑，`asura-guava` 的 `GuavaRateLimiterRegistryTest.isolatesDifferentKeys` 红了：
`Expecting value to be false but was true`。单独跑五轮全绿。

原因不在插桩本身，在于用例的判据是**"两次调用间隔小于 1 秒"**——令牌桶速率是 1 个/秒，
用例传 `timeout=0` 期望第二次立刻被拒。而插桩让这个类首次调用要触发 Guava 与 JaCoCo 的类加载，
实测整类耗时 1.0~1.4 秒，令牌在这期间再生，断言就翻了。去掉插桩时它也已经跑到 1.01 秒，
**本来就踩在边界上**，插桩只是压垮它的最后一根稻草。

修法不是放宽断言，而是换判据：期望被拒的调用传 `timeout = 100ms`，
判据从"调用足够快"变成"100 毫秒内等不到令牌"。令牌周期是 1 秒，量级差 10 倍，
与机器快慢无关，语义仍是"限流生效"。修后带插桩连跑五轮全绿，类耗时不变（1.0~1.4 秒），
证明判据不再依赖耗时。

**第二条同类问题**：修完 guava 推上 CI，`asura-resilience` 的
`ResilienceApiIT.rateLimiterRejectsWithTooManyRequestsInsteadOfInternalError` 红了：
`expected: <429 TOO_MANY_REQUESTS> but was: <200 OK>`（run 48970363515）。
它连发 5 次请求断言第 4 次被拒，而限流配置是"3 次/秒"——判据依赖"5 次 HTTP 请求在 1 秒内发完"。
本机（插桩后）跑得动，2 核 runner 跑不动，第 4 次到达时窗口已刷新。

修法同样不放宽断言：在该测试的 `@SpringBootTest(properties = ...)` 里把
`limitRefreshPeriod` 覆盖成 `10s`，判据变成"10 秒内超过 3 次"，与机器快慢无关；
主代码 `application-resilience4j.yml` 里的示例配置不动。修后带插桩本地连跑 3 轮全绿。

**这两条要推广**：任何以"连续 N 次调用足够快"为前提的断言都不可靠。写这类测试时，
要么让判据依赖**量级差**（100ms vs 1s、10s vs 1s），要么让窗口长到不可能被机器速度突破。
判断方法很小：把该用例的 `Time elapsed` 和它的时间窗口比一下——超过窗口的 1/10 就该改。

### 加覆盖率之前，先问三条

1. 这个模块的测试是单测还是 `*IT`？纯 IT 的模块在单测口径下永远是 0%，别拿那个数字当质量问题。
2. 有没有时间敏感用例？插桩会慢 10%~40%，慢机器上更明显，先把窗口拉够再打开覆盖率。
3. 门槛是护栏还是目标？护栏设"现值 -1~2 个点"，目标写在 `MODULE_REVIEW` 里（历史目标在归档卷），两者不要混。

## 9.5 变异测试：覆盖率之后的那一问

### 覆盖率挡不住什么

行覆盖率记录的是"这一行**执行过**"。它不记录"这一行的结果被**检查过**"。两件事在真实项目里差得很远：

- 删掉一个测试类，另一个测试顺着同一条调用链把同样的行跑一遍 → 覆盖率不掉（4.6.238 实验 A 实测）
- 把 `assertEquals(3, list.size())` 改成 `assertNotNull(list)` → 覆盖率不掉
- 把 `count < 1` 写成 `count <= 1` → 覆盖率不掉，分支两侧都被走过，只是走错了一侧

第三种最阴：测试永远绿，边界正好错一格。`asura-cosid` 就是这样——100% 行覆盖率，
但 `batch(1)` 会抛异常、`batch(1000)` 会抛异常，没有任何测试说得出来。

### 它怎么工作

把编译后的字节码故意改坏，然后跑测试：

| 改动 | 测试反应 | 含义 |
| :--- | :--- | :--- |
| `<` 改成 `<=` | 红 | KILLED：有断言在管这个边界 |
| `return x` 改成 `return null` | 红 | KILLED：有断言在检查返回值 |
| 删掉一次方法调用 | 绿 | SURVIVED：**这一行被执行了，但没人看结果** |

存活变异不是"覆盖率漏洞"，是"断言漏洞"。补法也完全不同：不是加测试把行跑到，而是加断言把结果钉住。

### 怎么跑

```bash
./scripts/mutation-check.sh asura-cosid          # 一个模块，约 40 秒
./scripts/mutation-check.sh --all                # 白名单 67 个模块，约 30 分钟（本机 4 线程）
./scripts/mutation-check.sh --all --shard 1/3    # 只跑第 1 片（CI 就这么拆）
./scripts/mutation-check.sh asura-tree --show 20 # 多列几处存活变异
./scripts/mutation-check.sh --all --write-baseline  # 抬高棘轮（只在确认提升后做）
```

结果长这样：

```
▶ asura-tree（org.asura.tree.*）
  变异得分 98.3%　killed 116/118　存活 2　未测到 0　PASS
    TreeBuilder.build:95　NegateConditionalsMutator　negated conditional
  Total  : 56 seconds
```

脚本默认给 Maven 加 `-o`（本地依赖都在 `~/.m2`，省掉每次查远端）。CI 的 runner 是空仓库，
本地能跑的两个前提在 runner 上都不成立，所以 `.github/workflows/ci.yml` 里是两步：

1. `mvn -DskipTests -Dmaven.test.skip=true install` —— 脚本对每个模块用 `-pl <模块>` 单跑、不带 `-am`，
   上游 SNAPSHOT 依赖必须先在本地仓库里，否则 `-o` 下第一个模块就 `ProjectBuildingException`（实测 2 秒失败）；
2. `MAVEN_OFFLINE= ./scripts/mutation-check.sh --all --shard <i/3> --threads 4` —— pitest 插件不在 `install`
   的 goal 链上，空仓库里必须能在线解析，变量清空即不加 `-o`；runner 核少，显式给 4 线程。

**为什么要分片**：白名单涨到 67 个模块后，runner 上单机串行跑不完 60 分钟，job 被 `timeout-minutes`
掐成 `cancelled`（run 51772212790）。注意这个结论长得像"被新提交挤掉"，实际是超时——看到 `cancelled`
先看是不是撞了 timeout。现在 `mutation` 是 3 片矩阵（`--shard 1/3`…`3/3`，按白名单顺序轮转分配，
避免连续切片把重的模块堆在一片），`fail-fast: false` 让三片都跑完再下结论，每片约 25 分钟。

**分片覆盖由体检第 21 项守着（4.6.338）**。分片这套机制有三处"测试全绿也发现不了"的漏洞：
matrix 里加了片却忘了凑齐（`1/4`、`2/4`、`3/4` 少一片）、某片手写错分母（`1/3` 配 `2/4`）、
`MUTATION_MODULES` 与 `mutation-baseline.txt` 只动了一边。前两种的后果是**某一片模块从此不跑变异测试，
而所有 job 都是绿的**；后一种的后果是"该模块得分掉下来没人知道"或"基线留一条永远不跑的死条目"。
`scripts/check-mutation-shards.sh` 把 ci.yml 的 `matrix.shard` 与白名单一起读，复刻轮转算式，
要求并集等于白名单全集、分母一致、分子恰好是 1..n，并要求白名单与变异基线是同一集合。
它不跑 Maven，秒级完成。

每行存活变异都直接给到 `类.方法:行号`，照着补断言即可。

### 十一条硬规矩

0. **口径是"纯单测"，IT 不参与，也不该参与**。根 pom 里 pitest 配了 `excludedTestClasses` 为
   `**.*IT`，surefire 也 exclude 了 `**/*IT.java`——后者才是真正生效的那条（pitest-maven 会继承
   当前模块 surefire 的 excludes，所以命令行传 `-DexcludedTestClasses=` 也放不进来）。
   实测（4.6.289）：带 `-Pintegration -DtargetTests='...Test,...IT'` 跑 `asura-batch`，
   仍然是 `Sending 20 test classes`、`Calculated coverage in 4 seconds`，IT 一个没进。
   代价也解释了为什么不该进：每个变异都要重启一次 Spring 上下文 + 一个 Testcontainers MySQL，
   `asura-batch` 162 个变异就是 162 次容器起停，而 JDBC 层只多保护 4 个变异。
   **判据**：看到 `NO_COVERAGE` 先问"这行是不是只有真库/真中间件才跑得到"——是就归 IT，
   并在文档里写清它被哪条 IT 断言住，不要为了消灭数字去改排除规则。

1. **只进白名单模块**。PIT 会把每个变异都重跑一遍测试，有 Spring 上下文启动的模块一分钟起步。
   白名单现在 67 个（`scripts/mutation-check.sh` 的 `MUTATION_MODULES`，字母序）：
   `asura-ai` / `asura-ai-alibaba` / `asura-arthas` / `asura-async` / `asura-auto-configuration` / `asura-basic` / `asura-batch` /
   `asura-caffeine` / `asura-camunda` / `asura-code-executor` / `asura-common` / `asura-completablefuture` /
   `asura-configuration-processor` / `asura-cosid` / `asura-custom-starter` / `asura-custom-starter-test` /
   `asura-database-samples` / `asura-ddd-structure` / `asura-disruptor` / `asura-elasticsearch` / `asura-fastexcel` / `asura-flaw` / `asura-flowable` /
   `asura-graphql` / `asura-guava` / `asura-hazelcast` / `asura-http-client` /
   `asura-hutool` / `asura-i18n` / `asura-jackson` / `asura-jwt` / `asura-kafka` / `asura-knife4j` / `asura-liteflow` / `asura-log` /
   `asura-logstash` / `asura-modulith-structure` / `asura-mongodb` / `asura-monitor` /
   `asura-multi-datasource-transaction` / `asura-mybatis-plus` /
   `asura-mybatis-plus-druid-dynamic-datasource` / `asura-mybatis-plus-druid-multi-datasource` /
   `asura-mybatis-plus-sharding-jdbc` /
   `asura-neo4j` / `asura-netty` / `asura-postgresql` / `asura-pulsar` /
   `asura-rabbitmq` / `asura-redis` / `asura-redis-jedis` / `asura-redis-reactive` / `asura-redisson` /
   `asura-redisson-interface` / `asura-resilience` / `asura-restful` / `asura-rocketmq` / `asura-schedule` / `asura-security` /
   `asura-shardingsphere` / `asura-skywalking` / `asura-sse` /
   `asura-ssl` / `asura-statemachine` / `asura-temporal` / `asura-tree` / `asura-webflux`
   ——纯单测、有真实断言。`--all` 67 个模块、8400 多个变异，Intel Mac 实测约 30 分钟
   （40 个模块约 780 秒；带 Spring 上下文的 async / caffeine / jackson / resilience 各需 30-50 秒）。
   加新模块前先单跑一次看耗时，超过 2 分钟的不进。
2. **探针必须一个模块一个模块跑**。`--keep-going` 一次跑四个模块时，PIT 的 minion 与四个
   Maven 进程抢 CPU/内存，会出现大量**假存活**（实测同一份代码：四模块并发报 `asura-postgresql`
   84.1%（21 个存活）、`asura-skywalking` 82.1%（25 个存活），单模块重跑是 97.7%（3 个）与
   97.9%（3 个），而那 3 条早就登记在等价表里）。并发只适合对已达标模块做例行复查，
   判断"要不要补断言"必须单跑。看到存活数突然翻几倍，先怀疑并发，别急着写测试。
3. **口径是 killed / (全部变异 − NO_COVERAGE)**，与 PIT 的 "Test strength" 一致。
   "代码没被测到"归覆盖率管，"测到了却没断言住"归它管，两个分母不能混。
4. **等价变异必须登记**。有些字节码改动在语义上与原文完全一致（`HashMap` 初始容量乘 2 改除 2、
   `>` 改 `>=` 而结果只用于比较），任何测试都杀不掉——除非去读实现细节，那就变成脆弱测试。
   这类登记在 `scripts/mutation-equivalents.txt`，逐条写理由。登记不是豁免扣分，是解释。

   登记时要分清两种「杀不掉」：**语义等价**（改法真的不改变行为）与 **PIT 漏选测试**
   （改法会改变行为、现有测试也真能红，但 PIT 判它存活）。后者的代表是
   `asura-graphql` 的 `DepthLimitInstrumentation.beginExecuteOperation:73`：
   人工把 `return limiter.beginExecuteOperation(...)` 改成 `return null`，
   `abortsDeepQueryWithCode` 与 `introspectionBypassesStrictLimit` 两条真执行用例立刻变红，
   而同批 141 个变异里其余 139 个都能正常选中并杀死，只有这一个被判存活。
   想绕开 PIT 用直接单调用例钉住返回值也走不通：`MaxQueryDepthInstrumentation` 要求
   `ExecutionContext` 的 schema / document / executionInput / coercedVariables / graphQLContext
   全部非空，还要拿到对应类型的 `InstrumentationState`，单测里凑不出这套上下文。
   这类条目在理由里必须写明「人工变异可红、PIT 未选到该测试」，并注明改动这行要补一次真执行验收 ——
   否则下一个人会把「PIT 说存活」误读成「这行没人测」。

   **登记必须参与判定，不能只数条数**。`mutation-check.sh` 现在把这次的全部存活变异逐条与
   `mutation-equivalents.txt` 按「模块 + `类.方法:行号`」精确比对，命中的按**已杀死**计入分子
   （分母不变，所以换口径只会让分数持平或升高，历史基线仍然可比），并打印两行：
   「其中 N 条已登记等价，达标口径 X%」与「存活 N 条：这几条是登记过的等价变异，另外 M 条才是真要补断言的行」。
   此前脚本只用 `grep -c` 数了个条数当提示、判定照旧拿裸分数比基线，于是登记过的等价存活
   照样把分数压穿基线：同一次提交本地 `asura-ai-alibaba` 349/362（96.4%，等于基线）过，
   CI 上 348/362（96.1%）挂（main run `53256214426`），而 CI 里 `--show 5` 打出来的 5 条
   全是 `Calculator::skipSpaces` 这种已登记的等价变异——人看到「已登记」还是红，只会学会忽略红灯
   或者去调基线。登记条目本身由体检第 25 项 `check-mutation-equivalents.sh` 核：
   格式、理由 ≥ 20 字、模块在变异白名单里、`类.方法:行号` 在源码里真实存在
   （代码缩了行号过期就报，逼着登记跟着代码走），以及判定链没退回「只打印条数」。
5. **装配类断言要按 Spring 的真实生命周期来**。手工 `new` 或 `builder()` 构造出来的 bean
   没有走过容器那一步 `afterPropertiesSet()`，直接断言很容易把「测试没初始化」误判成「代码有缺陷」。
   本轮 `asura-redis` 踩的就是这个：`RedisCacheManager.builder(writer).withInitialCacheConfigurations(perCache)`
   的 per-cache TTL，在没调 `initializeCaches()` 时 `getCache("orders")` 拿到的是默认 30 分钟
   （反射看 `initialCacheConfiguration` 里 orders 明明在，`getCacheConfigurations()` 却是空的），
   调完 `initializeCaches()` 立刻变成配置的 5 分钟——配置没错，是测试少了容器那一步。
   排查顺序固定为：先反射确认配置真的进了对象，再补上初始化调用看行为是否变化，
   两步一对比就能分清是装配问题还是代码问题。

6. **并发与时序相关的变异要用状态摆出确定的交错，不能靠线程抢占**。`asura-http-client` 的双重检查锁
   （`getHttpsClient` 里第二道 `return raced`）就是这么在 CI 上翻车的：本机 16 线程抢锁能命中第二道检查、
   得分 98.6%，2 核 runner 上线程基本串行，等锁的线程根本没机会走到第二道，改成 `return null` 也就存活，
   得分掉到 97.3% 被棘轮判 FAIL（run `51727258826`）。
   现在的写法不靠运气：主线程先 `synchronized` 住同一把锁 → 起线程 → 轮询到它 `Thread.State.BLOCKED`
   （能卡在锁上，说明外层查询已确认未命中）→ 主线程在锁内（可重入）把缓存填上 → 放锁，
   等锁的线程进同步块时必定命中第二道检查。人工把 `return raced` 改成 `return null`，这条用例必红。
   凡是"靠多线程碰概率才盖到"的分支，都按这个思路改写；改不动就如实登记为 PIT 漏选，不要留运气。
   **计时型断言同理，要把信号放大到噪声盖不住**。`asura-redis-reactive` 的 `ProfileService.loadSlowly`
   用 `LockSupport.parkNanos(20ms)` 演示"回源很慢"，原用例只回源一次、断言 `elapsed >= 20ms`；
   runner 上首次调用的冷加载类、JIT、建 boundedElastic 调度器的开销就能超过 20ms，删掉 `parkNanos`
   照样绿（run `51736287013`，99.5% < 基线 100.0% 判 FAIL）。现在改成连续回源 10 个不同 userId、
   断言总耗时 `>= 150ms`：真 park 时下限 200ms，变异后只剩 10 次框架开销，差一个数量级。
   一条经验：**单次计时断言的下限必须比该代码路径的框架开销高一个数量级**，否则就改成多轮累计。
   累计计时还要躲开第二个坑：**首轮不能算进去**。`asura-webflux` 实测首次 `inspect` 的冷启动
   （建 `boundedElastic` 调度器、类加载、JIT）一轮就要 400ms 左右，把它算进 10 轮里，
   删掉 `parkNanos` 也轻松越过门槛；正确写法是先空跑一次热身、再计时。
   但"多轮累计 + 热身"只解决"跑得太快"，解决不了"机器比本机慢"：同一个 `asura-webflux` 用例
   在 runner 上 10 轮仍实测 486ms（远超 240ms 门槛），删掉 `parkNanos` 照样越过门槛。
   最终定版是**同机对照法**——同一台机器上跑两遍、只看差值：用包级构造器造一个 0ms 延迟的机房
   `z-1`，两边各热身一次、各跑 20 轮，断言 `parkedMillis - baseMillis >= 400`。
   真阻塞时差值下限是 20×30=600ms（实测 600 上下），删掉 `parkNanos` 时实测 3ms vs 3ms、差值 0。
   机器快慢、CI 抖动、框架本底都被这一次减法消掉，是本仓库计时断言的**首选写法**；
   只有在拿不出"同形状但不该慢"的对照物时，才退回到"放大一个数量级 + 多轮累计 + 热身"。
   另外，**输入顺序由 JVM 随机决定时会造出随机变异**：`Map.of` 的迭代顺序按 JVM 随机加盐，
   `asura-webflux` 的 `RoomCatalog.all()` 排序比较器被换成恒等比较后，只要那次加盐碰巧排成升序，
   断言就抓不到，得分在 98.3% 与 97.8% 之间来回跳。凡是"证明某段排序/筛选真的生效"的用例，
   都要喂一张顺序已知的输入（`LinkedHashMap` 手排倒序），不能指望现成的 `Map.of` 帮你摆出反例。

7. **只断"不太慢/不太贵"这种上界，挡不住"提前失败"**。`asura-completablefuture` 的 `serial` 两段共用
   一份超时预算，`deadline = System.nanoTime() + timeout.toNanos()` 被 `MathMutator` 改成减法后，
   剩余预算算成负数、被 `Math.max(1L, …)` 夹到 1ns，第二段立刻超时——反而更快，于是
   "总耗时 < 1500ms"这条上界断言照样绿，得分从 100.0% 掉到 98.5% 被判 FAIL（run `51748005511`）。
   现在的做法是去读**异常里携带的业务量**：超时消息就是 `serial 超时：<Duration>`，解析出 Duration
   断言它在 100~400ms（第一段睡 150ms、总预算 400ms，剩下应在 250ms 上下；变异后是
   `PT0.000000001S`）。判据是"语义量对不对"，不是"快不快"，跟机器快慢无关。
   推论：凡是"预算/剩余额度/截止时间"这类算术，断言要落在最终暴露出来的时长、额度或消息上，
   并且同时约束下界与上界。

8. **PIT 报「基线有测试不过」时，先怀疑测试自己的抖动，别急着改主代码**。`asura-netty` 的探针
   直接失败，报 `1 tests did not pass without mutation when calculating line coverage`，而同一份代码
   单独跑 surefire 74 条全绿——差别只在 PIT 并行 8 个 minion。根因是 `AsuraNettyApplicationTest`
   先 `freePort()` 拿端口、再交给 Netty bind，两步之间的空窗被别的 minion 抢走（这类「先探测再占用」
   的写法天然有 TOCTOU）。修法是让测试自己容纳抖动：撞了端口就换一个重试 3 次，而不是把端口写死或
   `@Disabled`。判断顺序固定为：**单独 surefire 跑一遍 → 全绿就去看并行度/端口/时钟/固定 sleep**，
   只有单跑也红才动主代码。
   后续把这条口径**铺满了全仓三处「先探后绑」**（4.6.297）：`AsuraNettyApplicationTest` 与
   `NettyServerBootstrapTest` 的两个用例都换成"只在撞端口时换端口重试 5 次"（`withFreePort`），
   `ConnectorRedirectIT` 则把两个端口从类初始化挪进 `@DynamicPropertySource`——它的端口是上下文启动参数，
   整段重试要重建 Spring 上下文，代价不对等，只能把"取端口 → Tomcat bind"的空窗压到最小。
   **重试不会把真回归变绿**：端口没生效、channel 没起、close 没释放端口，五次都是同样的失败，
   最后仍把异常抛出去；能被重试救活的只有"端口刚好被抢"这一种。
   同一类错误还有第二种长相：**把"时间已经过去"当成真值**。`asura-arthas` 的
   `DiagnosticsControllerTest` 用 `isGreaterThan(0)` 钉 `uptimeSeconds()`，赌的是"这个测试类跑起来时
   JVM 已经活过 1 秒"。机器快的时候整个类跑在前 1 秒内，真值本来就是 0 → **本地必红、CI 必绿**（4.6.299）。
   修法不是 `Thread.sleep`，是给生产类开**时钟接缝**：`DiagnosticsController` 多一个
   `LongSupplier uptimeMillis` 包级私有构造器，生产走 `ManagementFactory`，测试注入 0/999/1000/1500/86400000
   毫秒五档，把"除以 1000"和"不是常量"一起钉死；另留一个用例断言生产构造器落在真 JVM uptime 的
   `[before, after]` 区间内。开两个构造器后必须给 Spring 用的那个补 `@Autowired`，否则
   `No default constructor found` 只在 IT 里炸——**只跑单测看不见，动装配就一定跑 IT**。
9. **PIT 自己崩了才重试，分数不达标不重试**。这两件事长得像、处理方式相反：前者（`PluginExecutionException`、
   `MINION` 崩溃、`Killed`、`OutOfMemory`、`did not pass without mutation`）是环境问题，重试一次有意义，
   `mutation-check.sh` 会**降到 1 线程**重试——runner 只有 2-4 核，4 个 minion 各起一个 Spring 上下文时最先
   炸的是内存；后者（`98.1% < 99.39%`）是真实的断言漏洞，重试一万次也是同一个分数，必须去补断言。
   还有一种**软失败**要单独认：PIT 退出码 0、但个别变异体状态是 `MEMORY_ERROR`/`RUN_ERROR`（minion 分到的堆
   不够）。它既不是 KILLED 也不是 SURVIVED，会凭空把分数拉低 0.3 个点，看起来像"断言退步"——
   4.6.319 实测同一份代码连跑三次得 349/348/348，只有 MEMORY_ERROR 的条数在变。`mutation-check.sh`
   现在把这类状态单独解析出来，一旦出现就**降 1 线程重跑一次**；单线程下仍有就直接打出条数并说明
   "这部分不是断言问题"，不让它伪装成断言退步。
   另外 `cancelled` 也不等于"被新提交挤掉"：`concurrency: cancel-in-progress: true` 会产生这个结论，
   `timeout-minutes` 撞上限也是这个结论——先看 job 的 `started_at` 到结束是不是整 60 分钟。
10. **动了装配、SQL/DDL、配置绑定，必须跑一次该模块的 IT**：`./scripts/it-check.sh <模块>`。

   判据是"单测口径根本看不到这类坏法"：`-Dtest='!*IT'` 不启动 Spring 上下文，
   所以"bean 装不装得起来"、"这条 SQL 在真库上过不过"、"新加的配置项绑得上吗"三条它一条也覆盖不到。

   4.6.288 是现成的例子：给 `JavaSourceRunner` 加了个测试用的第二构造器，118 条单测全绿、
   PIT 98.7% 照旧 PASS，但 Spring 失去"唯一构造器"依据，容器里 `ExecuteEndpointIT` 14 条全 ERROR。
   4.6.290 把这一步做成一条命令：Docker 不可用直接退 2（不让它静默跳过）、
   跑完把每个模块的条数/失败/跳过摊开、`skipped > 0` 判失败、收尾只清 `org.testcontainers=true` 的容器。

### 与覆盖率的关系

两者是**串联**的，不是替代：

| 层 | 回答的问题 | 门槛 |
| :--- | :--- | :--- |
| 单测全绿 | 现有行为对不对 | 必须 0 失败 |
| 覆盖率基线 | 有没有代码从来没被跑到 | 模块级 71 个不跌破（`coverage-baseline.txt`） |
| 变异基线 | 跑到的代码有没有被断言住 | 白名单不跌破（`mutation-baseline.txt`） |

顺序也重要：覆盖率低的时候先补覆盖率（连"跑到"都没做到），覆盖率满之后再补变异（这时候只剩"没断言住"）。

### 反向验收（证明它会红）

把 `batchAcceptsBothBoundaries` 里两处边界调用整个删掉（覆盖率**仍然 100%**，因为别处也调过 `batch`）：

| 环节 | 结果 |
| :--- | :--- |
| 单测 | 全绿，`BUILD SUCCESS` |
| 覆盖率 | 100.00%，一点没掉 |
| 变异得分 | 100.0% → **94.4%**（34/36），两个存活变异点名 `IdGeneratorService.batch:63` |
| 棘轮 | 基线 100.0 → 本次 94.4，判 FAIL，退出码 1 |

这一组对比就是它存在的理由：**覆盖率对"删掉边界断言"完全没有反应，变异测试一眼看出并指出行号。**

### 各模块收口当天的实测

**权威数字在 `scripts/mutation-baseline.txt`**；下表是各模块收口（写那条 `MODULE_REVIEW` 条目）当天的快照。
变异总数会随"后来又补了测试/改了主代码"而变，所以表里的数与基线文件不一致属正常，判断是否退化看基线。

| 模块 | 变异得分 | 变异数 | 说明 |
| :--- | --: | --: | :--- |
| `asura-cosid` | 100.0% | 36 | 补完边界断言后满分 |
| `asura-tree` | 98.3% | 118 | 2 个等价变异已登记 |
| `asura-common` | 100.0% | 52 | — |
| `asura-http-client` | 98.6% | 74 | 89.2% → 98.6%（静态单例不隔离造成 7 个假存活），1 个等价变异 |
| `asura-custom-starter-test` | 100.0% | 30 | 一次通过 |
| `asura-custom-starter` | 100.0% | 34 | 首跑 94.1%（2 个存活）：`@Bean acmeService` 返回 null 时 Spring 注册的是 NullBean，`hasSingleBean` 只看 BeanDefinition 的类型、照样绿——补一句真的 `getBean(...).baseUrl()` 才杀得掉；`AcmeService.checkLocation` 只测了 true，补 false 透出。100.0%，零等价。 |
| `asura-neo4j` | 100.0% | 5 | 类少、面窄，一次通过 |
| `asura-hutool` | 100.0% | 54 | 首跑 96.3%，补雪花节点 0/31 边界后满分 |
| `asura-log` | 96.6% | 88 | 首跑 93.2%，补 45 字符 IP、`.password`、5000 边界后 96.6%，3 个等价变异 |
| `asura-arthas` | 98.7% | 78 | 首跑 88.5%，补 uptime/detail/数量边界与一条计时断言后 98.7%，1 个等价变异 |
| `asura-redisson-interface` | 100.0% | 13 | 首跑 92.3%，补 repeat 边界 1/10 后满分 |
| `asura-basic` | 98.2% | 57 | 首跑 96.5%，补「异常分支耗时不得为负」后 98.2%，1 个等价变异（计时阈值碰不到恰好 1000） |
| `asura-batch` | 100.0% | 162 | 90.9% → 100.0%：给 15 个 `@Bean` 工厂补直接调用测试（mock `JobRepository` / `PlatformTransactionManager`，装配是纯函数）——`hasSingleBean` 挡不住 `return null`、`getStepNames()` 挡不住串错顺序；`BatchProperties` 三个下界端点（1/0/0 合法）；`BatchRepositoryConfiguration` 用 mock 数据源把 JobRepository 与 JobExplorer 真装一遍；`PersonImportJobListener` 的读/写/跳过汇总用 `ListAppender` 钉住；`BatchJobExplorerFactoryBean` 把 protected 扩展点暴露出来断 `jobInstanceDao` 真的注入了。4 个 NO_COVERAGE 全在 JDBC 层（`JdbcPersonRepository`、`personWriter` 的参数映射），要真库，归 IT。零等价。 |
| `asura-guava` | 100.0% | 43 | 首跑 97.7%，补「不写 key 各自成桶 / 同 key 跨方法共桶」后满分 |
| `asura-statemachine` | 100.0% | 121 | 首跑 97.5%，补兜底 detail 文案、响应头透传、`stateMachineService` 非 null 后满分 |
| `asura-sse` | 99.4% | 173 | 首跑 96.0%，补「超前 vs 缺口两条告警可区分」「心跳只为存活连接打日志」「线程是命名 daemon」「reset 真清空」后 99.4%，1 个等价变异（见下） |
| `asura-i18n` | 99.1% | 116 | 首跑 91.4%，补两个线程池的池参数（线程数/前缀/关闭等待）后 99.1%，1 个等价变异（`parse` 的分隔符下标） |
| `asura-flaw` | 100.0% | 17 | 一次通过（类少、面窄） |
| `asura-auto-configuration` | 100.0% | 11 | 一次通过 |
| `asura-configuration-processor` | 100.0% | 32 | 首跑 87.1%，补 `count` 的 1/20 合法边界、`core-pool-size=0`、关闭等待两项后满分（1 个 NO_COVERAGE 不计入分母） |
| `asura-disruptor` | 100.0% | 48 | 首跑 87.5%，补「入环事件字段齐全」「2 是最小合法环」「`messageRingBuffer` 是同一个对象」「默认异常处理器真的装上」后满分 |
| `asura-completablefuture` | 100.0% | 67 | 首跑 84.6%，补中断标记回填、各下游独立耗时、`costMillis` 量级、整体超时不被快任务提前放行后满分——过程中改了一处生产代码（见下） |
| `asura-jackson` | 98.0% | 49 | 首跑 91.8%，补「dateFormat 非 lenient」「customizer 不能返回 null 且真的装了 module」后 98.0%，1 个等价变异（dateFormat 时区被 mapper 覆盖） |
| `asura-resilience` | 100.0% | 51 | 首跑 94.1%，补「池线程是 daemon」「bulkhead 真的睡 500ms」「打断后中断标记回填」后满分 |
| `asura-caffeine` | 98.8% | 85 | 首跑 94.1%，补「clearCache 真的清空」「商品返回真实字段」「回源真的等 latencyMillis」后 98.8%，1 个等价变异（`sleep(0)`） |
| `asura-async` | 98.8% | 82 | 首跑 87.8%，补「校验失败带 title」「兜底 detail 带状态码」「下游延迟真的睡」「costMillis 量级」「关池等任务两项」「审计前先设租户」后 98.8%，1 个等价变异（默认 AbortPolicy） |
| `asura-monitor` | 100.0% | 7 | 一次通过（类少、面窄） |
| `asura-knife4j` | 100.0% | 49 | 首跑 98.0%，补 `OpenApiConfig` 的 title/version/description/contact/license/servers 断言后满分 |
| `asura-logstash` | 100.0% | 65 | 首跑 92.3%，补「`Retry-After` 透传」「接口不存在带 title」「count 1/1000 边界」「日志真进 appender（条数/首条文案/MDC）」后满分 |
| `asura-graphql` | 98.6% | 141 | 首跑 92.2%，补「inline 套娃 4 层仍算自省、6 层不算」「year 1000/2100」「size 1/20」「批量取书/取作者真过滤」「save 返回入参」「Bean 工厂非 null」后 98.6%，2 个存活（见下，其中一条是 PIT 测试选择问题） |
| `asura-ssl` | 92.0% | 25 | 首跑 88.0%，补「connectTimeout/readTimeout 真的写进工厂」后 92.0%，2 个等价变异（`setSecure(false)`/`setScheme("http")` 与 Tomcat `Connector` 默认值相同） |
| `asura-modulith-structure` | 100.0% | 92 | 首跑 94.5%，补「406 的 detail」「findById/findName 命中要返回行」「影响 0 行时不能打已确认/已拒绝」后满分（1 个 NO_COVERAGE 不计分母） |
| `asura-database-samples` | 100.0% | 157 | 首跑 93.0%，补「校验失败带 title/detail」「update 响应体」「delete 真的调到 service」「findByEmail 命中」「update 返回 1」「name 30 / age 0-150 / email 120 边界」「兜底 detail」后满分 |
| `asura-ddd-structure` | 100.0% | 358 | 首跑 88.0%（43 个存活），补「三个 Converter 每个 setter 都写对」「save 两分支返回值 + 既有行值故意不同」「四个状态迁移各自的前置检查」「库存三个变更入口都拒非正数」「reserve 恰好用满可用量」「地址四段文本各自校验」「0 元行/0 元商品合法」「时间戳非 null」后满分 |
| `asura-hazelcast` | 100.0% | 33 | 首跑 87.9%，4 个存活全在 `ApiExceptionHandler.handleExceptionInternal`：补「兜底分支的 detail 随 4xx/5xx 分开」「406 才写 problem+json、其它分支不准带这个头」「上游传入的响应头原样带出」后满分 |
| `asura-rabbitmq` | 98.9% | 92 | 首跑 92.4%，7 个存活 + 1 个 NO_COVERAGE：补 `IdempotencyStore` 的 24 小时 TTL、十分钟扫表间隔、`size`、`ReliablePublisher` 的 PERSISTENT/确认/nack/退回/异常/超时/中断七条路径、`RabbitTemplateConfig` 的 mandatory 与两处日志文案后 98.9%，1 个等价变异（扫表间隔的毫秒等号边界） |
| `asura-redis-jedis` | 95.0% | 80 | 首跑 85.0%，12 个存活：6 条是 `ApiExceptionHandler` 各分支缺 title、2 条是 `CounterService` 的 `ttl` 上界与 `limit` 下界（补齐「恰好等于上限要放行」「limit=1 合法」）、4 条是 `RedisConfig` 与 `ttl` 归零的等价变异（见 `mutation-equivalents.txt`） |
| `asura-redisson` | 100.0% | 126 | 首跑 95.2%，6 个存活：补「无参 tryLock 拿到锁返回 true」「reset 原样返回 Redis 的删除结果（false 场景）」「SumTask 那 20ms 模拟耗时真的执行」「remotePing 的 `clockSkewMillis` 落在毫秒级」后满分 |
| `asura-mongodb` | 99.4% | 159 | 首跑 95.6%，7 个存活：补「create 前把客户端 id 置空」「名称 200/分类 64/库存 0 的合法边界」「findByTag 原样带回仓储结果」「name 为 null 归一成 null 而非空串」后 99.4%，1 条等价（`unreadableDetail` 的 `sourceAt > 0`，真实 Jackson 报错不可能以位置尾巴开头） |
| `asura-postgresql` | 97.7% | 132 | 3 个存活全部是早前登记过的等价变异（`requireForUpdate` 的 `return null`、`TenantFilter` 的 `setCharacterEncoding`、`PaginationInnerInterceptor.setOverflow`），本轮直接进白名单 |
| `asura-skywalking` | 97.9% | 140 | 同上：`PageSupport.slice` 的两条边界与 `AsyncConfig.setKeepAliveSeconds(60)` 都已在等价表写明（线程池默认 keepAlive 就是 60 秒） |
| `asura-postgresql` | 97.7% | 132 | 首跑 84.1%，21 个存活：`CompanyService`/`EmployeeService` 的 11 个 setter 靠 `AtomicReference` 抓入参逐个断言、`CompanyController.importBatch` 补 address 字段与 `update` 响应体、`AddressTypeHandler.abbreviate` 用 Logback `ListAppender` 钉住「120 字符不截断 / 500 字符截断加省略号」后 97.7%，3 条等价（`requireForUpdate` 返回值无消费方、`setCharacterEncoding` 被外层 `CharacterEncodingFilter` 兜底、`setOverflow(false)` 与 MP 3.5.19 默认值一致） |
| `asura-skywalking` | 97.9% | 140 | 首跑 82.1%，25 个存活：`AsyncConfig` 的 12 个 setter/`initialize`/线程工厂逐个回读（真的造两个线程看命名与 daemon）、`MyUserServiceImpl` 的五处 `ActiveSpan.error`/两处 `tag` 用 `mockStatic` 钉住、更新必须刷新 `updatedAt`、异步 `InterruptedException` 必须把中断标记还给调用线程，剩 3 条等价（`PageSupport.slice` 两条边界实测改后 9 条全绿、`setKeepAliveSeconds(60)` 与 Spring 7 默认值一致） |
| `asura-multi-datasource-transaction` | 99.2% | 120 | 首跑 96.7%，4 个存活：提交阶段第二个管理器失败时日志「已提交 N 个」的计数（`committed++` 写成 `--` 会让运维以为什么都没提交）、`rename` 的两处 `requireLength`（超长编码/名称要在查库前拒），1 条等价（`readableReason` 的 `sourceAt > 0`，与 mongodb 同构） |
| `asura-redis` | 98.2% | 165 | 首跑 92.1%（13 个存活）：`RedisConfig` 三处装配（hashValue 只用 `isNotNull` 断言、按 cache 名覆盖的 TTL、`addMessageListener`）、`RateLimiterService` 的脚本 location/resultType 与 `current <= limit` 边界、`LeaderboardService.trim(0)`、`OrderRepository` 的延迟为 0、`CacheInvalidationListener` 的空 cacheName 各自补断言后 98.2%，3 条等价（`awaitRebuild` 两条：纳秒等号边界与「睡等变忙等」；`top` 的两条空列表） |
| `asura-mybatis-plus-druid-dynamic-datasource` | 98.7% | 153 | 首跑 94.8%（8 个存活）：`TenantRegistry.register` 只断言了池名/URL/用户名，漏掉 `setDriverClassName` 与 `setPassword`（Druid 会按 URL 猜驱动、口令为空，报错要到第一次 SQL 才出）；回滚与下线两处"关池"没验证（`removeDataSource` 自己也会关，实测 2 次 → 用 `atLeastOnce`）；`TenantSchema.initialize` 的 `DatabasePopulatorUtils.execute` 删掉后种子仍打给 mock（补"schema.sql 的 CREATE TABLE 真的下发了"）；`TenantContext.runWith` 的 `Runnable` 不执行也能过（补 `AtomicBoolean`）；`TenantUserConverter.toEntity` 的 `setId` 只测了 id 为 null 的新建（补带 id 往返）；415 的 `supported` 属性没断言。2 条等价：两处 `closeQuietly` 都是二次兜底，`removeDataSource` 已关过池 |
| `asura-security` | 100.0% | 168 | 首跑 91.6%（14 个存活）：三处 `ApiExceptionHandler` 的 `title`（用户不存在/登录失败/账号不可用）只断言了 `status`；`SecurityProblemWriter` 的 `forbidden` 的 `detail`+`instance`、`unauthorized` 无失败原因分支的 `detail` 没断言；`AuthFailure` 的 `detail` 只拿枚举自己的 `detail()` 互相比（同源变异一起变空），改成钉住两条文案原文；`AccountService.register` 只断言了 username/角色，漏掉 `setEmail`/`setFullName`（注册"成功"但资料丢一半）；`UserController.list` 只测了空表（返回 `Collections.emptyList` 的实现能骗过）；`JwtAuthenticationFilter` 没断言"无 Authorization 时请求真的被放行给下游"（把匿名请求全卡住也能过）与认证对象的 `WebAuthenticationDetails` |
| `asura-redis-reactive` | 100.0% | 192 | 首跑 93.8%（12 个存活）：10 处错误信封只断言了 `status` + `code` + `detail`，补 `title`（`onUnreadableRedisValue` / `onMethodNotAllowed` / `onUnsupportedMediaType` / `onNotAcceptable` / `onUnreadable` 两个分支 / `onNumberFormat` / `onInvalidArgument` / `onRedisCommandRejected` / `onUnexpected`）；`SessionService.find` 的 `filter(fields -> !fields.isEmpty())` 被改成恒真时，空 Hash 会走进 `fromHash` 抛异常再被 `isUnreadable` 接住，**结果同样是 404，但 `corruptSessionReads` 会凭空 +1**（监控上分不出"没登录"和"数据坏了"），补「不存在时脏读计数为 0」；`ProfileService.loadSlowly` 的 20ms `parkNanos` 删掉返回值不变，但它正是这个示例要证明的"回源很慢"，补耗时 ≥ 20ms 断言 |
| `asura-webflux` | 98.4% | 182 | 首跑 89.5%（19 个存活）：错误处理五处 `setTitle`/`setProperty`（`code`、`rejectedValue`）只断言了 `status` 与 `detail`，415/405/406/参数分支/请求体分支各自补标题断言；`SensorReading` 的 -50 与 200 两个闭区间端点、`RoomProfile` 的耗时 0、`RoomSummary.live/degraded` 恰等于阈值的边界、`WebfluxProperties` 的 `limit == default` 各补一条；`DiagnosisService` 补「真的阻塞了配置的 30ms」下界断言（只断言 `blockingMillis()==30` 时删掉 `parkNanos` 照样绿）。98.3%，3 条等价（采样抖动 `+`/`-` 同分布、`over == 0` 两种写法同为 0、告警流的 delay 减半/翻倍只差挂钟时间）。基线按**已登记等价的下限**取值：这条 delay 变异偶尔会被抖动“杀掉”（PIT 只要有任何测试报错就算 killed），得分会在 98.9%/98.4% 之间摆动，棘轮取低值才不会误判 |
| `asura-temporal` | 96.7% | 91 | 首跑 92.3%（7 个存活）：补「金额恰好等于风控阈值不再等审批」「风控放行必须落 `RISK_APPROVED`」「确认退款必须真的调用 `initiateRefund`（记录型活动）」「`describe` 恰好 200 字不截断」「`parseAmount("0")` 合法」后 96.7%，3 条登记（`describe` 的 `>=` 是真等价；`processOrder:71/89` 两处取反是 PIT 漏选测试，人工改完实测 2F+1E / 3F+1E 立刻红） |
| `asura-rocketmq` | 96.9% | 194 | 首跑 89.2%（21 个存活，是目前存活最多的一个）：`ApiExceptionHandler` 的 `onInvalidRequest` 只断言了 `detail`，漏掉 `title`，`fieldName` 的 `filter(name -> name != null && !name.isBlank())` 改成恒真时「路径里只有空白名」会回一个空格当字段名；`RocketMqProperties` 只测了 namesrv 与 trace-consumer-group 两个字段为空，producer-group / trace-topic / alert-consumer-group 三处 `requireText` 删掉照样绿，延迟级别也只测了 0 与 19，1 与 18 这两个闭区间端点没测；`RocketMqConfig` 的 `parcelProducer` 用 3000 做断言——那正是 `DefaultMQProducer` 的默认超时，`setSendMsgTimeout` 删掉也读得出 3000，且从没断言生产者真的 `start()` 过（改成断言 `ServiceState.RUNNING` 才杀得掉），告警消费者漏了 `setNamesrvAddr`；`ParcelTracePublisher` 的 `publishAlert`/`publishReminder` 只看了消息标签，没断言返回的回执；`ParcelTrace` 只测了 65 个字符超限，64 的合法边界没测；`TraceProjection.all()` 用两个哈希桶顺序恰好等于字典序的运单号测排序（`compareTo` 恒返 0 也能过），换成 `WB-1` 与 `a`（桶号 7 与 1，与字典序相反）才杀得掉，`clear` 漏清 `skippedOutOfOrder` 也没人管。96.9%，6 条等价（`outcome` 初始值本就是 DUPLICATE、`>` 的等号被上一分支拦住、`setRetryTimesWhenSendFailed(2)` 与默认值 2 相同、`delayLevel > 0` 的 0 在 broker 侧同样按立即投递、告警的 delayMs 与轨迹监听器的两行日志都只进日志） |
| `asura-liteflow` | 98.6% | 145 | 首跑 95.2%（7 个存活）：`ApiExceptionHandler` 的 `handlePaymentRejected` 只断言了 `singleLimit`、漏掉 `amount`（前端只知道限额、不知道被拒的是多少钱），框架兜底分支只断言 4xx/5xx 的两个 `title`，两条 `detail` 换个写也照样绿；`InsufficientStockException` 的 409 用它自己的 `getAvailable()` 当期望值（同源、恒返 0 也过）；`ValidateComponent` 只测了 100 件被拒，99 这个闭区间上界没测；`OrderContext.getOrderNo()` 从头到尾没人读——日志与审计全靠它把一次请求串起来，删掉返回空串也没人发现。98.6%，2 条等价（`place` 里算耗时的减法与除法都只拼进那行完成日志）。 |
| `asura-schedule` | 96.8% | 187 | 首跑 92.0%（15 个存活）：三个 Controller 方法只断言返回体、不验证真的把动作交给了下游（`admin.runOnce()`/`pause()`/`resume()` 与 `settlementService.reset()` 删掉，接口靠 mock 的 `status()`/`countByStatus()` 仍返回同样的 JSON）；`JobExecutionRecorder.clear()` 的两行都没被观察到——`maxRunning.clear()` 与随后的 `running.forEach` 重放（新增「clear 时还有任务在跑，峰值基线要按当前并发重建」），以及 `finish` 只减 1 而不是归零（新增「并发 2 → finish → 再两次 start = 3」）；`InMemorySettlementRepository.reset` 的 `store.clear()` 只测了同 id 覆盖（补一条种子外的新记录 S-99）；`processBatch` 的 `limit < 0` 只测了负数，0 这个合法边界没测；`batch-size` 只测 0 与负数拒绝，1 没测。96.8%，6 条等价（`if (!batch.isEmpty())` 与 DEAD 判定只差日志、`settleOne` 两处 `return markFailed(...)` 恒为 false、`maxRunning.clear()` 会被下一行 forEach 完全覆盖、`autoRegister` 两分支只差日志）。 |
| `asura-mybatis-plus-sharding-jdbc` | 99.1% | 211 | 首跑 92.9%（15 个存活）：`PhysicalDataSourceRegistry.build` 的八条建池 setter 全没被回读——那条"真建一个 Druid 池"的用例只断言了 `names()`，于是空 URL、空口令、默认 `maxActive=8` 都能过（补逐项回读，`maxActive` 用非默认的 7）；415 的 `supported` 与 406 的 `producible` 只钉了 `detail`、没钉属性；`handleUnexpected` 在 `ErrorResponse` 不带 instance 时补请求 URI 的分支没测；`readableReason` 的 `sourceIndex > 0` 边界（整条消息就以 ` at [Source:` 开头）没测，截成空串会退化成兜底文案；`PageResult` 的 `size < 1` 只测了 0 拒绝、`size=1` 合法没测；`ShardKeys.tableOf` 只测了 -1 与 null，0 没测；`CreateOrderRequest.toCommand()` 全模块无人调用（返回 null 也能过）。99.1%，2 条等价（`setInitialSize`/`setMinIdle` 的配置值与 Druid 默认值同为 0，非 0 会让单测裸连端口）。 |
| `asura-jwt` | 100.0% | 52 | 首跑 94.2%（3 个存活），补完零存活、零等价：`TokenTtl.requireValid` 与 `TokenEntity.requireUserId` 的 `return ttl;`/`return this;` 被换成 null 都测不出来——这两处只在签发路径里被间接调用、返回值全被调用方丢掉，于是「校验并透传」悄悄变成「校验完把值也丢了」（新建 `TokenTtlTest` 钉 `isSameAs`）；`getSecretKey` 的 `bytes.length < 32` 只有 9 字节的样本、没有 32/31 这对闭区间边界（补恰好 32 字节可签发可验签 + 31 字节拒 + 16 个汉字＝48 字节放行，证明按 UTF-8 字节而非字符数）；`describe` 的返回值被吞掉后异常消息只剩「不可用」（补长度与前缀断言）。 |
| `asura-flowable` | 99.1% | 229 | 首跑 96.5%（8 个存活）：`ProcessInstanceService.get` 两条 `return converter.toView(...)` 换成 null 测不出（测试只 `verify(converter)`、不管 return）；`ApiExceptionHandler` 的 `setTitle`（等价，`forStatusAndDetail` 已设同值）；`WorkflowTaskService.requireAssignee` 的 255 只测了 300 拒绝、没测恰好 255 合法；`PageResult.requireValid` 只有越界侧、没有 `page=1`/`size=1`/`size=100` 的合法端点；`ProcessDefinitionService.parse`（等价，返回值只用于校验、deploy 用原文部署）；`LeaveArchiveDelegate` 的 `applicant == null` 取反——转换结果只进日志，只能靠 logback `ListAppender` 抓日志断言 `applicant=1001`/`applicant=null`。 |
| `asura-camunda` | 98.2% | 276 | 首跑 89.1%（30 存活 + 1 未测到），是迄今单模块存活最多的一次，几乎全是同一类：19 个 Controller 方法（`suspend`/`activate`/`delete`/`claim`/`unclaim`/`delegate`/`resolve`/`complete`/`correlateMessage`/`broadcastSignal`/三个 `page`/`latest`/`startByMessage`…）测试只 `verify(service)` 不看返回的 `ApiResponse` → `return ApiResponse.ok()` 改成 `return null` 全绿；`SecurityConfig` 两条 `@Bean` 的 `return http.build()` 同理（@WebMvcTest 那套在 PIT 下不构成判据），改用 `RETURNS_SELF` mock + 捕获 `httpBasic` 回调验 `realm`；`getByBusinessKey` 只有查不到的那条（NO_COVERAGE，正常路径从没跑过）；`LeaveRequest` 的 applicant/leaveDays/reason 三个 getter 从没被读；`requireUserId`/`PageResult`/`assignee` 只测拒绝侧；`startByMessage` 的幂等判重要补 `never(processDefinitionKey(null))`。5 条等价（日志级别差异 2 条、返回值无人用 2 条、warn 分支 1 条）。 |
| `asura-code-executor` | 98.7% | 155 | 首跑 90.9%（15 存活），全是"值/顺序/清理"三类没钉住：`SystemUtils.getJvmArgs` 只断非 null（`return Collections.emptyList()` 也绿，补与 `RuntimeMXBean` 逐项相等）、`getSystemInfo` 的 `maxMemory()/1024/1024` 两个除法（补查 `Max Memory: <算出来的MB>MB`）；`JavaCodeValidator` 的 `ObjectCreationExpr` 的 `super.visit` 删掉后"嵌在 new 参数里的危险类型"整层看不见（补 `new ArrayList<>(new ProcessBuilder(..))`）；`JavaSourceRunner` 的 `deleteQuietly` 少了 `sort(reverseOrder())` 就按父→子删、撞"目录非空"后静默留垃圾（补嵌套树 + 跑完 `asura-code-*` 计数不变），`elapsedMs` 的减/除两个方向（补 `isBetween(1, 60_000)`，"是正数"拦不住加法与乘法），`readLimited` 的 `kept.length() < limit` 边界（补 limit 与 limit+1 的精确截断）；`statusOf` 的 `code < 400`（补 `400 → BAD_REQUEST`）、`declaredMediaType` 的 `semicolon < 0`（补以分号开头 → 空主类型）；两个"文件/文本正好等于 `maxSourceBytes`"的边界（`>` 改 `>=` 会误拒合法输入）。2 条等价（`isJdkEnvironment` 恒 true 在 JDK 环境不可区分、`validate` 的 300 字阈值构造不出正好 300 的解析消息）。 |
| `asura-fastexcel` | 100.0% | 210 | 首跑 97.6%（5 个存活），全是「缓存清得干不干净」只能看内部状态：`FastFieldSetter.batchSetFieldValues` 在循环前多调一次 `initClassFields(clazz)`，删掉毫无影响（下面每个字段都走 `getField()`，它自己会初始化）——直接从主代码删掉这行冗余；`clearCache` 的两处没有行为可观察：递归清父类的 `clearCache(clazz.getSuperclass())` 少一行、`FIELD_CACHE.keySet().removeIf(key -> key.startsWith(className + "#"))` 的谓词被换成 `true`，都只会让缓存少/多几条，重新赋值时都会自动补回来。补一条反射读 `FIELD_CACHE` 的用例，同时钉住「清 ChildVo 必须连 ParentVo 的条目一起清」和「别的类（TypedVo）的条目一个都不许动」；`GlobalExceptionHandler.declaredMediaType` 的 `semicolon < 0` 补「分号在 0 号位 → 空主类型」；`DynamicColumnSampleData.quantity` 删掉 `setQuantity` 后列还在、行还在、每格数量变 null，补逐格 `biw00x=<数量>` 对账。100.0%，零等价。 |
| `asura-elasticsearch` | 98.8% | 164 | 首跑 94.4%（9 个存活 + 2 个未测到）。**未测到 2 个都在「没人调过的方法」上**：`ElasticsearchJsonMapperConfig.jsonpMapper()` 是 `@Bean`，上下文起得来就算覆盖，`return null` 判存活——新建 `ElasticsearchJsonMapperConfigTest` 直接调工厂方法断 `isInstanceOf(Jackson3JsonpMapper)`；`originalJacksonMessage` 的 catch 里 `return null`（反射取原话失败）没人走过——补「简单名恰好是 `JsonMappingException` 但 `getOriginalMessage()` 自己抛」，注意异常类必须放在嵌套类里（处理器按 `getSimpleName()` 比对，外层前缀会让匹配失败）。9 个存活里 2 个最典型：`highlightQuery()` 返回 null 也测不出——原有用例只断 `highlights()` 被打平，补 `ArgumentCaptor<Query>` 断 `getHighlightQuery()` 里真有前后缀与 `name`/`description` 两个字段；`validateRange` 的 `minPrice > maxPrice` 只有传反的一侧，补「`minPrice == maxPrice` 放行」。`ProductController.index:41` 的 `tags == null ? List.of()` 取反在 `@WebMvcTest` 里判不出来（切片在 PIT minion 里不构成判据），补 `ProductControllerDirectTest` 直接调方法本体。其余：415 的 `supported` 属性没断、`readableReason` 的 `cut > 0` 补「消息本身就以 ` at [Source` 开头」、`defaultPageSize` 补 1 与 `MAX_PAGE_SIZE` 两个合法端点、Jackson 3 的 `MismatchedInputException` 补一条（否则 `DatabindException` 那半条名字比对取反也没人发现）。98.8%，2 条等价（`originalJacksonMessage` 两个 `!` 取反后只是换「由链上哪层提供原话」，同名方法返回值一致）。 |
| `asura-kafka` | 100.0% | 103 | 首跑 95.1%（5 个存活），全部是「断言只覆盖了 happy path 的邻居」：`handleUnreadableBody` 的 `setProperty("field", …)` 只在 MVC 用例里被断言过 detail（standalone 缺 ProblemDetail mixin，`field` 落进 properties 看不见），补一条直接调处理器、真跑 Jackson 3 解析拿 `UnrecognizedPropertyException`，断 `properties["field"]`；`readableReason` 的 `sourceAt > 0` 补「消息本身就以 ` at [Source` 开头」；`dltContainerFactory` 的 `removeIf` 谓词被换成 `true` 时，原来那句「没有 `spring.*` 键」照样绿——补断 `bootstrap.servers` 必须在；`OrderStatsTopology` 的 `quantity() > 0` 改 `>= 0` 在「同商品名 + 0 件」时累计值不变，补一条「0 件换个商品名」（会凭空建出「鼠标 = 0」的分组）；`OrderEventController.processed` 返回空列表曾经和 mock 的 `List.of()` 一样，补一条透传非空列表的用例。100.0%，零等价。 |
| `asura-netty` | 100.0% | 69 | 首跑 91.2%（7 个未杀掉，另有 1 次探针直接失败）：路由责任链的四个变异全在 `NameRouteHandler`——回包里的 `name` 来自请求，换哪个 handler 处理结果一模一样，所以「谁接的」只能直接问：补 `acceptInboundMessage` 的三条直接断言（自己的名字 true / 别人的名字 false / 兜底谁接都 true），`label()` 是私有方法、只进日志，用 Logback `ListAppender` 钉「具名打名字、兜底打兜底」；`NettyProperties.requirePort` 补 1 与 65535 两个合法端点 + 65536 越界；`NettyClientController.send` 的 `getCause() == null` 分支从没走过（连接被拒永远带根因），补一条 `new NettyTransportException(msg, null)` 断 502 回落到自己的 message。探针失败是**测试自身的抖动**：`AsuraNettyApplicationTest` 用 `freePort()` 拿端口再交给 Netty bind，PIT 并行 8 个 minion 时中间那段空窗会被人抢走，PIT 报 `1 tests did not pass without mutation`、而单独跑 surefire 74 条全绿——改成撞端口就换端口重试 3 次。100.0%，零等价。 |
| `asura-pulsar` | 100.0% | 121 | 首跑 95.9%（121 个变异，5 个存活），五条一个不落全是「校验/清理写了一半」：`BilledOrder.apply` 的 `signum() <= 0` 补 0 元（`>= 0` 放行会让订单带着 0 元总额进账，对账时「有单无金额」比直接拒收难查）；`BillingProjection.clear` 的 `dropped.set(0)` 与 `OrderEventPublisher.resetCounters` 的 `published.set(0)` 都是「清了但没人验」，补「先记一笔再清、断归零」；`PulsarTopics` 的四个 `requireText` 只测了头尾两个字段，补死信 topic 与审计订阅名各自为空。100.0%，零等价。 |
| `asura-shardingsphere` | 98.8% | 344 | 首跑 94.5%（19 个存活），成因与 `asura-mybatis-plus-sharding-jdbc` 同构：`PhysicalDataSourceRegistry.build` 的六条建池 setter 只被"建了池、`names()` 对得上"覆盖（补 driver/username/password/`maxActive=7` 逐项回读）；415 的 `supported`、406 的 `producible` 只钉了中文 detail、没钉 `properties`；`handleUnexpected` 在 `ErrorResponse` 不带 instance 时补请求 URI 的分支没测——`setInstance` 删掉后仍是 500 而不是带 instance 的 500；`readableReason` 的 `sourceIndex > 0` 边界（整条消息以 ` at [Source:` 开头，截成空串会退化成兜底文案）；`OrderService.require` 只测了 -1、没测 0（`<= 0` 的 `<=` 侧），`page` 与 `PageResult` 都只有越界侧、没有 `current=1`/`size=1` 的合法端点；`Order.create` 的 `amount.signum() <= 0` 只测了 -0.01、0.00 没测；`OrderConverter.toEntity` 的 `setCreatedAt` 删掉也不会报错（补 `getCreatedAt()` 断言）；`OrderController.delete` 只断言 204、不 verify 服务层调用，删空壳也能过；两个 `CreateXxxRequest.toCommand()` 全模块无人调用（返回 null 也绿，新建两个测试类）。98.8%，4 条等价（`setDriverClassName` 会被 Druid 按 url 反推补上同值、`setInitialSize`/`setMinIdle` 配置值与 Druid 默认同为 0、`PrimaryReadHint` 的 `setWriteRouteOnly` 在单分片规格下无对应规则且 `HintManager` 是静态单例无法注入验证）。 |
| `asura-mybatis-plus` | 100.0% | 251 | 首跑 94.4%（14 个存活），补完零存活零等价——第二个满分模块。成因集中在"断言只覆盖了默认值/正常侧"：`PhysicalDataSourceRegistry` 之外的 `AddressConverter.toEntity` 只断言 `id`/`userId` 与两个时间戳，`receiver`/`phone`/`detail` 三列删掉也绿（补逐列对账 + 已持久化地址的 id 透传）；`User.requireAge` 的 `1~150` 只有 0 reject 与 151 reject，两个端点 1／150 都没测；`User.hashCode` 返回常数能被 `hasSameHashCodeAs` 骗过（同 id 两个对象哈希本来就该相等，补"不同 id 哈希必须不同"）；`UserRepositoryImpl.save` 的更新分支返回值没人接（改成 null 也绿）；`AuditLogInterceptor.shouldAudit` 的 `type == INSERT||UPDATE||DELETE` 换成 `true` 测不出——`userSelectsAreNotAudited` 只 `verifyNoInteractions(auditLogMapper)`，而 `record()` 先把异常吞在 `getBoundSql`/`insert` 里，`auditLogMapper` 一次都不会被碰（补 `verify(provider, never()).getObject()`）；`UserSummaryRow.getId/getAge` 两个投影列没断言（补 id/age）；`UserEntity.getDeleted` 只测了 0，补 `deleted=1` 回读（新建 `UserEntityTest`）；`handleExceptionInternal` 的 `headers.putAll` 没测（补 405 的 `Allow` 透传）；`readableDetail` 的第三条兜底文案没人调用（补直接断言）。 |
| `asura-mybatis-plus-druid-multi-datasource` | 99.0% | 202 | 首跑 94.6%（11 个存活）：`Order` 的 `orderNo.length() > 64` 与 `amount.compareTo(MAX_AMOUNT) > 0` 都只有越界侧（补 64 字符 + 金额恰好 9999999999.99 都放行）；`OrderItem` 三处同理（补 128 字符、`price=0.00` 不是负数、恰好 10 位整数）；`OrderConverter.toEntity` 的 `setId` 没人看（补"已有主键必须透传"，否则取消订单会变成插入）；`DataSourceConfig.dataSource` 的 `setLenientFallback(false)` 删掉也绿——宽松回退一开，上下文里的库没配数据源就**悄悄落到主库**（补反射读 `lenientFallback=false`，该方法 protected 拿不到 getter）；`DataSourceAspect.resolveAnnotation` 的"先查最具体方法"只在 `setProxyTargetClass(true)` 下测过（method 与 specificMethod 是同一个），补「注解只标在实现类方法、代理是接口代理」的场景。2 条等价（`poll` 的 `HOLDER.remove()` 删掉后空栈仍然返回 null、`compensate` 的 `!decrementOrderCount()` 取反只差一条 warn 日志）。 |
| `asura-restful` | 96.7% | 183 | 首跑 91.8%（15 个存活）：`UserServiceImpl.hashPassword` 的返回值没人验（存储里改成空串也绿——账号建出来就有空密码；补"存储值＝SHA-256 十六进制、64 位、不等于明文"）；`updateUser` 的 `setPassword`/`setUpdatedAt` 两行删掉也绿（补改完密码确实是新哈希、`updatedAt` 不再等于 `createdAt`；通过反射读内存存储，密码不进响应体，只能从这里验）；`OrderServiceImpl.updateOrder` 的 `setUpdatedAt` 同理；`OrderController.deleteOrder` 只断言 200 + body.code（补"再查一次必须 404"，否则删接口退化成空壳）；`GlobalExceptionHandler.handleUploadTooLarge` 的 `limit > 0` 与 `parameterName` 的 `lastDot >= 0` 边界（补 `limit=0` 走简短提示、路径以点号开头仍取点后的名字）；`FileUploadController.safeName` 的 `slash >= 0`（补绝对路径 `/etc/passwd` 与 `\boot.ini`）；`OpenApiConfig.customOpenAPI` 返回 null 也能过（新建测试钉住标题/版本/server url）。6 条等价：`existsByUsername`/`existsByEmail` 的"排除自己"过滤各 2 条（调用点已先判新值≠旧值，排除逻辑冗余）、`PageSupport.slice` 两个边界（`size=0` 与 `from==size` 继续往下算得到的仍是空列表）。 |

| `asura-ai` | 99.0% | 488 | 首跑 90.8%（45 个存活，是继 `asura-camunda` 之后存活第二多的一次）：`AuthServiceImpl.changePassword` 的新密码长度只测了 5 位被拒、恰好 6 位没测，`setUpdatedAt` 删掉也绿（补 6 位放行 + 改完 `updatedAt` 必须晚于 `createdAt`），`register` 的返回值没人接（改成 null 也绿，补 `isSameAs`），`requireMaxLength` 只有 101 的越界侧、没有恰好 100/255 的合法端点；`DocumentServiceImpl.uploadDocument` 的 `setUpdatedAt` 与 `advancedSearch` 的返回值（恒返回空列表也能过）各一条；`DocumentProcessingServiceImpl` 的 `split` 三处边界（正文恰好 400 字时不能回头找换行、换行正好落在半块 200 位时不切、`while (start < length)`），以及 `processPdfFile` 返回空列表也能过——原来拿空白页测「不抛异常」，而空白页解析出来本来就是空列表；`CategoryServiceImpl` 的 `buildTree` 递归删掉只测两层看不出来（补三层树）、根节点不排序也绿（补根层排序）、`updateCategory` 的 `setDescription`、以及兄弟节点比较器里「两边都没填返回 0」「左边没填返回 1」两句——只测 2~3 个兄弟时 TimSort 走二分插入，两句写反了结果一样，补 40 个兄弟让归并真的发生；`RAGServiceImpl` 的历史不排序（只断言「能答出来」）、日志摘要 `abbreviate` 的 30 字边界与返回空串（只能靠 logback `ListAppender` 抓 `问答完成` 那行）；`KeywordMatchingVectorStore` 的打分口径（整串 10 分 / 词 1 分 / 二元组 1 分、空片段不加分、`询A` 半汉字不算二元组）只能反射调 `countKeywordMatches` 逐项钉住，排序则用两个内容互换的库证明与哈希桶顺序无关，`add` 的计数只进日志；`JwtAuthenticationFilter` 两个分支的 `setDetails`、测试 Token 分支的 `doFilter`、开关打开时的启动警告（日志）；`PageResponse.requireValidPage` 的 `size=1` 与 `size=200` 两个合法端点；`JwtTokenProvider.validateSecret` 恰好 32 字节；`OperationLogServiceImpl.getAllLogs` 不校验分页参数；`AdminController.getLogsByUser` 返回 null 也 200；`ConversationMemory.getId` 返回空串。5 条等价（`isTokenInvalidated`/`logout` 的毫秒级等号无法确定性构造、`split` 的 `while <=` 多跑一轮不产出块、`split` 的 `Math.max` 第二个参数永远不生效、`getJwtFromRequest` 的 null→空串被 `hasText` 拦住）。另注：`SecurityConfig` 三个 `@Bean` 的 `return null` 在 PIT 下只被 `AsuraAiAgentApplicationTest` 覆盖（`@WebMvcTest` 的上下文装配不构成判据），单开一个不启 Spring 的 `SecurityBeansTest` 直接调方法本体才钉得住。 |

| `asura-ai-alibaba` | 96.4% | 362 | 首跑 89.8%（37 个存活，全部是「只在存储里/只在返回值里」的断言缺口）：`Calculator` 六处 `skipSpaces()` 删掉五处都绿——只有 `parseUnary` 开头那处是必需的（`2 * - 3` 少了它就当成「缺少数字」），其余被 `parseTerm` 循环／`parsePrimary`／`parseNumber` 兜住，实测五处一起删仍全绿，登记等价；`TextVectorizer.vectorize` 的符号位三处（`&`→`|`、`>>`→`<<`、`== 0` 取反）与 `+=`→`-=` 一条都没杀，原因是测试只验「模长为 1」没验「落哪个桶、取什么符号」——补 4 维定长断言（`asura` 落 2 号位取正、`vector` 落 3 号位取负）；`isCjk` 两端边界靠单个字杀不掉（CJK 也满足 `isLetterOrDigit`，被排除后走英文分支产出同一个单字 token），改用两个字才看得出「单字+二字组」的差别；`vectorize` 的零向量分支没有 `hasSize` 断言（`i <= dimension` 多一个 0 元素、`i >= dimension` 空列表、`return result` 换空列表三种变异都能过）；`CosineSimilarity` 的 `dot / (sqrt*sqrt)` 在单位向量上乘除等价，补非单位长度（`[3,4]` 与 `[4,3]` 得 24/25）；`VectorStoreServiceImpl` 的删除/清空只验 `search` 看不见半截删除（id 索引没了本来就不会读文档），改为直接看底层存储的文档键与 id 集合；命中判据 `score > 0` 的开区间补「全零向量文档不算命中」；`AgentServiceImpl` 的等长候选（`1+1` 与 `2+2`）与噪声词回退（「搜索 杭州西湖」必须回 `杭州西湖` 而不是原串）、命中编号（`i - 1` 时 `-1. [` 里仍含 `1. [`，要连行首锚定）各补一条；`MemoryServiceImpl.getHistory` 的 `limit <= 0` 用 mock 盯 `rangeList` 一次都不许发生；`ChatController.chatWithMemory` 的返回值没人接；`EmbeddingServiceImpl` 此前完全没有测试类，`storeEmbeddings` 不写库也能「成功」（返回值自己算、日志自己打），补 `verify(addDocuments)`；`AiProperties.Vector(0)` 边界；`AiConfig.resilientStore` 是 `@Bean`，`return null` 在 PIT 下只被上下文加载覆盖，新建 `AiConfigTest` 直接调工厂方法并断言存储介质。13 条等价（`Calculator` 五处冗余 `skipSpaces`、`ResilientStore.ping` 的 `return true` no-op、`rangeList` 两个空列表边界、`search` 两个边界、`clear` 两个清理动作互为兜底、`tokenize` 空白提前返回）。 |

**还没做的**：白名单 67 个模块（占 75 个模块的 89%）。扩白名单是下一步，
判断标准是"这个模块的测试是否纯单测、是否已经 100% 行覆盖"——不满足的模块先补覆盖率，
补变异测试没有意义（NO_COVERAGE 的变异本来就不该算进分母）。

**三个模块被明确挡在白名单外**：`asura-deploy`、`asura-consul` 与 `asura-admin`。

前两个是"薄壳模块"：`src/main/java` 里只有一个 Controller 加一个被 `excludedClasses` 排除掉的
`*Application`，跑出来变异基数是 1 个。一个变异的"100%"没有任何统计意义——它只能告诉你那唯一一行的
断言在不在，不能代表模块质量，写进基线反而会让人误以为这两个模块已经被守住了。这类"薄壳模块"要守住的
是接线本身（配置能起、端点能通），那属于 IT 的活，不是变异测试的活。

`asura-admin` 是另一类，它跑出 6 个变异（91 行 `src/main/java`，绝大多数是被 `excludedClasses` 排除的
`*Application`），基数同样撑不起"模块质量"这个结论；更关键的是它唯一的存活
`ClientSecurityConfig.clientFilterChain:34`（改成 `return null`）**人工改会红**：`ClientSecurityConfigTest`
5 条里 1 条失败，返回 null 后 Spring Security 走默认链，匿名 `GET /actuator/loggers` 变成 200。
这是典型的"PIT 漏选测试"而不是语义等价（该类是 `@SpringBootTest` + `@AutoConfigureMockMvc`，
PIT 下测试选择出问题）。它没有进白名单的真正理由和白名单标准一致：**这个模块的测试不是纯单测**，
跑一次变异要起完整 Spring 上下文，收益（6 个变异）与耗时不成比例。等它的测试按 TESTING.md 的口径
拆出纯单测部分，再单独评估。

**`asura-batch` 已进白名单（4.6.285）——原来的"天花板 85%"是没给装配补测试得出的结论**。
首跑 90.9% 时 42 个没杀掉的位置被归成"纯单测过不去"，其中 15 个其实是 `BatchConfiguration` 的
`@Bean` 工厂方法：工厂是纯函数，喂 mock 的 `JobRepository` / `PlatformTransactionManager` 就能直接调，
不需要起 Spring、不需要真库。补完这些装配契约测试（外加 `BatchProperties` 三个下界端点、
`BatchRepositoryConfiguration` 用 mock 数据源真装一遍、`PersonImportJobListener` 的汇总日志、
`BatchJobExplorerFactoryBean` 的 `jobInstanceDao` 注入）之后到 100.0%，只剩 4 个 NO_COVERAGE 落在
JDBC 层（`JdbcPersonRepository` 的 `findAll`/`count`、`personWriter` 的参数映射 lambda），
那部分本来就该由真库 IT 覆盖。教训：**"纯单测口径天花板"这个判断本身要先被检验一次**——
把"装配"当成不可测，多半只是没给工厂方法喂 mock。

**这一批学到的一条新东西：变异"存活"有时不是你漏测，而是框架已经把这件事做了。**
`asura-sse` 的 `SseBroadcaster.lambda$connect$1:78`（超时回调里的 `emitter.complete()`）怎么补都杀不掉，
最后 `javap` 看出原因：Spring 7 的 `ResponseBodyEmitter$DefaultCallback.run()` 在调用注册的回调**之前**
就把 `complete` 字段置成了 true，所以单测里读这个字段，删不删那行都一样。显式 `complete()` 真正多做的是
`handler.complete()`（结束异步请求），而单测里 emitter 没有 handler。这类"只在真实容器里才有语义"的行，
正确处置是登记进 `mutation-equivalents.txt` 并注明**验收要走 IT**，而不是硬造一条只能读实现字段的脆弱测试。

**第三种情况（这一批真正值钱的发现）：变异测试会把生产代码的语义缺陷翻出来。**
`asura-completablefuture` 的 `parallel()` 原本这么写：`CompletableFuture.allOf(futures).get(timeout)` 之后
`catch` 里 `cancelAll`。看起来"任一失败就取消其余"，但 `allOf` 返回的 future 只有在**全部** future 完成时才完成
——用 `/tmp/DebugAllOf2.java` 在 JDK 25 上实测确认：`fail 完成? true` 而 `all 完成? false`，`get()` 一直阻塞到超时。
也就是说一个下游 10 毫秒就报错，`parallel()` 仍要陪跑最慢的那个下游，那句 `cancelAll` 是安慰剂。

端到端跑出来的症状是"失败用例要等 7 秒才返回"，一开始被当成测试写得不好；补断言补不掉，因为缺陷在生产代码里。
改成自建 `CompletableFuture<Void> allDone` + `AtomicInteger remaining` 聚合（全成功才 `complete`，
任一失败立刻 `completeExceptionally`）之后，`AsyncOrchestratorTest` 整类从 10.4s 降到 1.4s。
这件事的教训是：**变异存活先分三类**——测漏了、等价变异、生产代码真有问题。第三类不修，补多少断言都是把一个错误的行为钉死。

### 一个必须提前排除的坑：测试之间共享静态状态

`asura-http-client` 第一次跑出 89.2%（8 个存活），手工把 `initHttpClient()` 那行注释掉，
`mvn test` 当场 4 条 NPE——说明断言是有的，是 PIT 那边"没跑到"。

原因是 PIT 按"哪条测试覆盖了这个变异所在的块"来决定跑谁（`testsInOrder` 只有一条），
而这条测试之所以"覆盖"到初始化块，只是因为它恰好第一个调用了 `getHttpClient()`。
静态字段一旦被填过，后续测试和后续变异体的测试都直接走缓存分支，初始化那几行根本不再执行——
于是"把初始化删掉"这个变异轻轻松松活下来。

修法不是补断言，是**每个测试前把静态状态清干净**（`@BeforeEach` 反射置空单例字段 + 清缓存）。
改完 8 个存活降到 1 个，剩下的那个是真等价变异。

由此得出一条进白名单的前置条件：**被测类持有静态单例/静态缓存的，测试必须在 `@BeforeEach`
里重置**，否则变异测试的结论不可信——它报的"存活"可能是假的，报的"被杀"也可能是别的测试顺手杀的。

## 10. 模块体检：25 项与一条命令

### 为什么要有这一层

前面九节的规则都很具体，但散在九个脚本里。每轮改完一个模块要手工拼 9 条 `bash` + 2 条 `mvn`，
**漏一条就不会发现**。4.6.190 的 `HttpClient` 连接泄漏就是这么漏的——它不在任何一条命令的覆盖范围里，
是改 consul IT 时顺手撞见的。质量不能取决于"这一轮有没有想起来查"。

### 25 项

| # | 检查项 | 脚本 | 失败意味着 |
| --: | :--- | :--- | :--- |
| 1 | 包结构 | `check-module-structure.sh` | 骨架包不合规（controller/service/mapper 混放） |
| 2 | 端口标注 | `check-doc-ports.sh` | 代码端口与 `ARCHITECTURE.md` 模块表不一致 |
| 3 | BOM 覆盖 | `check-bom-coverage.sh` | 模块没进 `dependencyManagement`，或 `type` 与 packaging 不匹配 |
| 4 | 空壳测试 | `check-empty-tests.sh` | 存在只断言 `true` 的 `@Test` |
| 5 | 异常出口 | `check-exception-exits.sh` | 4xx 会被 `Exception` 兜底洗成 500 |
| 6 | 错误信封 | `check-error-envelope.sh` | 4xx 响应体形状不统一 |
| 7 | 控制器 4xx | `check-controller-4xx.sh` | 控制器里 `ResponseEntity.notFound().build()` 绕过 advice |
| 8 | 框架文案 | `check-framework-titles.sh` | 框架英文原文被回给客户端 |
| 9 | 骨架包 | `check-skeleton-packages.sh` | 出现明令禁止的包名 |
| 10 | Jackson 代际 | `check-jackson2-residue.sh` | main 里还有 Jackson 2 的 `import`/依赖 |
| 11 | H2 残留 | `check-h2-residue.sh` | 出现 H2 依赖或 `jdbc:h2` 连接串 |
| 12 | 文档数字 | `check-doc-numbers.sh` | README 写的测试条数与报告不符（CI 侧另有一条：`--require-reports` 不许"没报告"冒充"一致"，见下） |
| 13 | 版本一致 | `check-version-consistency.sh` | 模块 pom 父版本或文档里的版本字面量 ≠ 根 pom 版本 |
| 14 | 测试卫生 | `check-test-hygiene.sh` | `@MockBean`/`@SpyBean`，或方法内新建 HTTP 客户端 |
| 15 | 配置键消费 | `check-config-keys.sh` | yml 里的 `asura.*` 叶子键在 main 代码里没人读 |
| 16 | 基线对齐 | `check-baseline-modules.sh` | 基线里的模块名已不存在（棘轮静默失效），或有代码的模块没覆盖率基线 |
| 17 | 脚本参数 | `check-doc-script-args.sh` | 文档、`healthcheck.sh` / `release-check.sh` / `it-check.sh` / `ci.yml` 里给脚本传了它不认的参数（bash 不校验未知参数：命令照常跑完、退出码 0，闸门其实没打开） |
| 18 | 测试可发现 | `check-test-discovery.sh` | 测试类名不在 surefire/failsafe 拾取范围内，写了永远不跑 |
| 19 | 守门完整性 | `check-guardrail-integrity.sh` | 脚本没接入口 / 体检项只加了一边 / ci.yml 引用了不存在的脚本 |
| 20 | 冒烟覆盖 | `check-smoke-coverage.sh` | 有 main 类的模块既不在 `smoke-baseline.txt` 也没在 `smoke-exempt.txt` 写明原因（"打出来的 jar 起不起得来"无人验证） |
| 21 | 变异分片 | `check-mutation-shards.sh` | CI 的变异分片漏片/分母不一致（某片模块从此不跑变异测试，而所有 job 都绿），或白名单与 `mutation-baseline.txt` 集合脱节 |
| 22 | 发版闸门 | `check-release-gate.sh` | `release-check.sh` 某步漏了 `else record FAIL`（失败时表格少一行、仍判通过）、`record PASS` 写在 if 外、步骤编号断号、注释里的项数/模块数与实物不符 |
| 23 | 跳过测试 | `check-skipped-tests.sh` | 单测被 `@Disabled` / `Assumptions.assumeTrue` 跳过：报告里是 `skipped` 不是 `failure`，Maven 照样 SUCCESS、测试条数照算，断言一次都没跑（IT 侧另有 `check-it-not-skipped.sh`） |
| 24 | 清理范围 | `check-container-cleanup-scope.sh` | 清理脚本里的 filter 写错——去掉 `label=org.testcontainers=true`、改成 `--filter name=` 前缀、或图省事 `docker system prune`——会删掉用户自己的容器/卷（`asura-mysql` / `yc-*` / `yichen-*`），不可逆，且与测试是否通过无关 |
| 25 | 等价登记 | `check-mutation-equivalents.sh` | `mutation-equivalents.txt` 里的等价变异只被"数条数"、没进判定：这些杀不掉的存活把分数压到基线以下，同一提交本地过、CI 红；或登记指向的方法/行号已不存在、理由写成 `TODO`（=没有登记） |

`check-doc-numbers.sh` 认两种语序：`N 条单元` / `单元测试 N 条`（集成同理）。README 里出现
"单元测试""集成测试"字样但写不出可解析条数的，行内标 `⚠…没写数字，无法校验`，并在结论后
单列清单——**不许静默跳过**：4.6.298 之前只有 31 个模块真被核对，44 个整模块跳过，
跳过的一堆里就埋着 `asura-completablefuture 41/45`、`asura-redis 94/98`、`asura-schedule 107/108` 三处漂移。
纯 POM 模块（无 `src/*/java`）不计缺口。判定前先 `rm -rf <模块>/target/surefire-reports` 再重跑，
孤儿 XML（删了测试类没清 `target/`）会让目录看起来"有报告"，但数字不是本轮的。

它同时校验**体检项数**这组数字（4.6.329）：真值不写死，而是数 `healthcheck.sh` 全仓分支里
真正会跑的 `run_check` 条数（`--with-deps` 那条不计），再与 `TESTING.md` / `AGENTS.md` /
`HEALTHCHECK.md` 里的 12 处"N 项"口径逐一比对。加一项检查却忘了改文档，会被逐处点名：

```
- TESTING.md:998 怎么跑：全仓写 13 项，healthcheck.sh 实际 14 项
```

`healthcheck.sh` 自己也已经不写死项数——表头只写"全仓静态体检"，汇总行打印
`PASS 16 / FAIL 0（共 16 项）`，项数即实际记录条数；`healthcheck-report.sh` 从实跑输出里取
`共 N 项`，不再自己维护一份。这条链上原来有 5 处副本（脚本头注释、脚本输出、`TESTING.md`、
`AGENTS.md`、生成物），4.6.328 加第 13 项时全靠手改。

`check-config-keys.sh` 管的是另一类静默失效：**Spring Boot 对 `@ConfigurationProperties` 的未知键
默认忽略**（要显式 `ignoreUnknownFields = false` 才启动报错）。把 `asura.lock.lease-time-seconds`
写成 `asura.lock.lease-time-second`，应用照常启动、测试照常全绿、配置永远不生效。
判定只查本仓库自己的命名空间 `asura.*`（`spring.*`/`logging.*` 归框架），且**只查叶子键**——
`asura.task` 这种父级只是分组容器，Spring 眼里它本身不是配置项。一个键算"有消费者"要满足其一：
出现在 `${键}` / `${键:默认值}` 占位符里、以 `"键"` 字面量被引用、或命中某个
`@ConfigurationProperties(prefix=...)`。**不算**的情况专门踩过：键名出现在异常文案里
（`"asura.task.workers 必须大于 0"`）曾被当成"有人读"，那样把消费者删掉也发现不了。
脚本还带自检：`asura.*` 键少于 10 个、或扫不到任何 main java，一律报错——否则 yml 路径一变，
脚本会永远"全部通过"。

`check-doc-script-args.sh`（4.6.333）管的是"命令是假的"：本次就抓到第 16 条那句写着
`check-framework-titles.sh --strict`，而那个脚本只认 `--lenient`（默认就是严格模式）。
bash **不校验未知参数**——`--strict` 落在 `$1` 上没人看，命令照常跑完、退出码 0，
人却以为"严格模式跑过了"。判定：文档里的 `scripts/<名字>.sh` 必须存在，其后 `--flag`
必须在该脚本正文里出现过（带值参数只看 flag 名）。自检两条：脚本清单少于 10 个、
或解析到的调用点少于 50 处，一律报错——否则正文读取路径一变就会"全部通过"。

4.6.340 把同一套判据扩到了**脚本之间与 CI**：`healthcheck.sh`（含 `run_check "名称" <脚本>
--flag` 这种不带路径的登记行）、`healthcheck-report.sh`、`release-check.sh`、`it-check.sh`、
`ci.yml`。这几处本身就是闸门，传错参数同样是"静默偏离"——体检项看起来在跑、实际跑的是
另一个模式；发版某步看起来在守、实际什么都没守。这一侧自检下限 25 处调用。修法二选一：
把调用改成脚本真正认的参数，或脚本补上这个参数并写清语义。

`check-test-discovery.sh`（4.6.334）管的是"测试根本没跑"：Maven 决定跑不跑一个测试类，
只看**文件名**匹不匹配插件配置的 includes/excludes，与类里写了什么无关。根 pom 把 surefire 的
excludes 显式设成 `**/*IT.java`，failsafe（`integration` profile）的 includes 显式设成
`**/*IT.java`——这是**覆盖**默认值，failsafe 默认还认 `IT*.java` 和 `*ITCase.java`，覆盖之后不认了。
所以 `OrderSpec.java`（带 `@Test`）或 `ITFoo.java` 这种名字，编译通过、`Tests run:` 总数不变、
四个 job 全绿、覆盖率基线也不掉——报告里连它的名字都没有。
判定不复刻硬编码：从根 pom 解析 surefire includes/excludes 与 failsafe includes（模块自己声明了
就按模块的），再逐个测试源文件按 Maven 通配规则匹配。自检两条：根 pom 解析不到插件、
或扫到的测试源文件少于 500 个，一律报错。

`check-guardrail-integrity.sh`（4.6.335）收口的是"守门器自己"：前面十几项校验代码/文档/测试，
而体检器本身靠三条人工约定活着——每个 `scripts/*.sh` 都要被某个入口（`healthcheck` / `release-check` /
`it-check` / `ci.yml` / 其它脚本）调用；`healthcheck.sh` 的全仓分支与单模块分支要跑同一批项；
`ci.yml` 里 `run:` 引用的脚本要存在。漏掉的后果不是变红，而是**看起来更绿**：脚本写了永不执行、
`healthcheck.sh <模块>` 少跑一项却照样 `PASS n / FAIL 0`。
判定时把 `[全仓项]` 标签与 `NO_TEST` 变体归一后比较两个分支的项集合，唯一例外是"依赖最新版"
（只挂在 `--with-deps` 下）。自检三条：脚本少于 10 个、分支解析出的项少于 5 个、`ci.yml` 里
找不到任何脚本引用，一律报错——分支解析本身取"`run_check` 条数最多的那个 `if [[ -z "$MODULE" ]]` 块"，
因为文件里有多个同名块（第一个只打印标题），这一点 4.6.329 踩过。


`check-doc-numbers.sh --require-reports`（4.6.336）补的是上面第 12 项**在 CI 上的空转**：
`structure` job 跑 `healthcheck.sh --all` 时是干净 checkout，一个 `target/` 都没有，
75 个模块全部落到"未跑测试"的 SKIP 分支，结论仍打印"文档数字与实际测试条数一致"、退出码 0
——看着在守，实际比对过 0 条数字，而 CI 是唯一对 push/PR 强制的门禁。
现在 `full` job 在 `verify` 之后加了一步 `./scripts/check-doc-numbers.sh --strict --require-reports`：
有测试源码、README 写了条数、却拿不到 surefire 报告的模块，逐条判失败；全仓一个可用报告都没有时
还会单独报一条"测试条数维度整段空转"。本地平常不带这个开关（没跑测试不该红），
判断口径仍是"报告有才比对"。

`./scripts/healthcheck.sh --all`，`文档数字` 会把所有还写着旧项数的句子逐条点名 →
照单改成新数字 → `AGENTS.md` 两处 → `healthcheck-report.sh` **跑两遍**。
之所以要两遍：`HEALTHCHECK.md` 是生成物，却又被这项检查覆盖，项数刚变时第一遍是拿着旧数字去判
（结果是 `PASS 14 / FAIL 1`），第二遍才稳定；两遍是幂等的，多跑一次没有副作用。

模块数也被同一支脚本管（`4.6.310` 起）：根 POM 的 `<module>` 数是唯一口径，`N 个子模块` 与
`全部 N 个模块` 两种写法会被逐个对账；`N 个 pom.xml` 单独对全仓 pom 文件数（含根，比子模块多 1）。
只认"明确断言总数"的写法——"黑名单 71 个模块""其中 74 个模块"这类子集/历史口径不算漂移，
否则检查器自己会天天误报。模块数是全仓常量、不依赖报告新旧，所以 `--strict` 下**即便是全仓扫描也判失败**；
测试条数在全仓扫描时仍只作线索（报告可能陈旧）。

同一支脚本还管 `MODULE_REVIEW.md` 的条目编号唯一性（`4.6.311` 起，`4.6.313` 起连 `docs/history/` 归档卷一起扫）：
`### 4.6.N` 重号会让
"编号只增不改"这条纪律失效——引用"见 4.6.252"时读者不知道看哪条。历史遗留的补号允许 `4.6.252a`
这种形式，但同号同后缀只许出现一次；重号与模块数一样是全仓常量，`--strict` 下即便全仓扫描也判失败。

已知缺口（4.6.219 登记，4.6.226 起迁移中）：Boot 4.2 已把 `org.springframework.boot.resttestclient.TestRestTemplate` 与
`@AutoConfigureTestRestTemplate` 标为 `@Deprecated(forRemoval = true)`——编译时 8 条警告/模块。
替代品是 spring-test 7 的 `RestTestClient`（`org.springframework.test.web.servlet.client.RestTestClient`）。
**从 4.6.226 起新写 IT 一律用 `RestTestClient`，不再新增 `TestRestTemplate`**；存量按模块分批迁移，
每批跑通该模块的 IT 再提交，不在一个模块里混两套。

标准写法（三件套）：

```java
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class XxxIT {
    @LocalServerPort private int port;
    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }
}
```

断言写进链上，不要事后取值：

```java
Map<String, Object> body = client.get().uri("/aop/compute?tenantId=t1")
        .exchange()
        .expectStatus().isEqualTo(400)          // 这才是断言；getStatusCode() 只是取值
        .expectBody(new ParameterizedTypeReference<Map<String, Object>>() {})
        .returnResult().getResponseBody();
assertThat(body.get("msg")).isEqualTo("缺少必填参数：companyId");
```

多用例文件（一条用例一次请求）抽两个私有 helper（`get(uri, expectedStatus)` / `postJson(uri, body, expectedStatus)`），
调用点回到一行；单用例的 IT 直接链式写，别包 helper。

与 `TestRestTemplate` 的差异，迁移时会撞上的：

1. `.uri(String, Object...)` 走模板变量、只编码一次，`?name={name}` 可以照搬；但手工 encode 过的串再交给它会被二次编码。
2. 没有 `getForEntity`/`postForEntity`：`post` 是 `.post().uri(..).contentType(..).body(..)`；不带 `contentType` 时
   `body(String)` 按 `text/plain` 发，415 那条用例仍成立。
3. `expectStatus()` 失败抛 `AssertionError` 并带上实际响应体，比 `assertEquals` 好排查；代价是"看状态码"必须写在链上。
4. 自己 new 的 client 没有 `TestRestTemplate` 的 cookie/会话复用语义，需要会话的用例自己带 header 或 cookie。
5. 406/405/413/畸形 multipart 这类低层语义原来靠裸 `java.net.http.HttpClient` 绕开模板的"内容协商掩盖"，
   迁移时先确认 `RestTestClient` 没把语义抹平，抹平了就继续用裸客户端（先例 `asura-guava/HttpEnvelopeIT`）。
6. 表单与 multipart 都能直接过：`contentType(APPLICATION_FORM_URLENCODED).body(MultiValueMap<String,String>)`、
   `contentType(MULTIPART_FORM_DATA).body(MultiValueMap<String,Object>)`（文件用 `ByteArrayResource` 重写 `getFilename()`），
   默认转换器里有 form 转换器，不需要额外配。`asura-code-executor` 的 14 条用例就是这么过的。
7. 要"先拿结果再断言"（比如统一判信封形状）就用 `EntityExchangeResult<T>` 代替 `ResponseEntity`：
   `getStatus()` / `getResponseHeaders()` / `getResponseBody()` 一一对应。
8. 链式类型会断：`client.method(HttpMethod)` 返回 `RequestBodySpec`，而 `body(Object)` 返回的是
   `RequestHeadersSpec<?>`，之后不能再点 `contentType`。写 `raw(method, path, contentType, body, accept)` 这类 helper 时，
   把中间态声明成 `RestTestClient.RequestBodySpec`，最后一步 `body` 的返回值接成 `RequestHeadersSpec<?>` 再 `exchange()`。
   注意 helper 里 body 可为 null（"连 Content-Type 都不带"的用例），要写成
   `RequestHeadersSpec<?> ready = body == null ? spec : spec.body(body);`，否则会发出空字符串体、把 415 变成 400。
   `accept` 用 `spec.accept(MediaType.parseMediaType(accept))`，不要手搓 header。

进度：4.6.226 **全仓已清零**——33 个测试类 / 225 条（31 个 IT 共 207 条 + 2 个 `*Test` 共 18 条），`grep -rn "resttestclient.TestRestTemplate"` 结果为 0。分布：`asura-netty`（3 个 / 8 条）、`asura-basic`（3 个 / 21 条）、
`asura-monitor`（3 个 / 13 条）、`asura-code-executor`（2 个 / 16 条）、`asura-auto-configuration`（2 个 / 7 条）、
`asura-admin`（2 个 / 12 条）、`asura-configuration-processor`（1 个 / 7 条）、`asura-deploy`（1 个 / 4 条）、
`asura-resilience`（2 个 / 8 条）、`asura-restful`（2 个 / 20 条）、`asura-i18n`（1 个 / 14 条）、
`asura-log`（1 个 / 9 条）、`asura-fastexcel`（2 个 / 18 条）、`asura-ai-alibaba`（1 个 / 10 条）、
`asura-caffeine`（1 个 / 7 条）、`asura-tree`（1 个 / 5 条）、`asura-knife4j`（1 个 / 11 条）、
`asura-logstash`（`LogstashHealthGroupsIT` 3 条 + `LogstashControllerTest` 15 条）、`asura-skywalking`（1 个 / 9 条）、
`asura-http-client`（`RestTemplateTest` 3 条）。
剩余清单与"哪几个不该迁"的判定见归档卷 4.6.226（`docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md`）。

两条只有迁到 `asura-restful`/`asura-resilience` 才会撞上的：

- **context-path 不会自动带上**。`restTemplate.getRootUri()` 以前帮忙拼了 `server.servlet.context-path`，
  `RestTestClient` 只认你给的 baseUrl。有 context-path 的应用要写成
  `bindToServer().baseUrl("http://localhost:" + port + "/api")`，否则每条请求都打到 `/` 上、全成 404。
- **413 仍然测不出来**，原因没变：`RestTestClient` 底层也是 JDK HttpClient，multipart 走 chunked，
  服务端读到上限就断连，客户端只看到 I/O error。要验 `MaxUploadSizeExceededException` 的 413，
  继续用 `RestTemplate` + `SimpleClientHttpRequestFactory`（定长 Content-Length）——被弃用的是
  `TestRestTemplate` 那层封装，`RestTemplate` 本身没弃用。`asura-restful/UploadLimitIT` 就是这么留的，
  只把"取根地址"从前置 bean 换成 `@LocalServerPort`。

需要 Basic 认证的用例（`asura-admin`）：`RestTestClient` 没有"构造时带用户名口令"的重载，
用 `.defaultHeader("Authorization", "Basic " + Base64...)` 预置，等价且更好读；只有"错口令"这类用例
才需要按不同凭据另建一个客户端。自己起上下文（非 `@SpringBootTest`）的用例可以不绑 baseUrl，直接打绝对 URL。

已知缺口：脚本只认 `N 条单元` / `N 条集成` 的语序；写成 `单元 N 条` 的 README 会被判"没有可校验的数字"而静默跳过（`asura-webflux` 就因此长期没被发现 102 条对不上 105 条）。轮到某个模块时顺手把 README 改成前者，让它真正进入校验。

`check-version-consistency.sh` 的真值只有一个：**根 pom 的 `<version>`**。它查三处：
每个模块 pom 的 `<parent><version>`（模块自己声明 `<version>` 时也一并查）、文档里
`asura-xxx-<版本>(-exec|-client)?.jar` 的版本段、以及 `版本 \`x.y.z\`` 这种"当前版本"声明；
另外任何 `x.y.z-SNAPSHOT` 字面量都必须等于当前版本（本仓库只维护一个 SNAPSHOT 线）。
`MODULE_REVIEW.md`、`docs/history/**`、`docs/testing/MODULE-NOTES.md` 是历史记录，整文件跳过；
`tag \`v1.6.9\`` 这种"上一版发布"的写法按片段遮掉，不整行放过（否则同一行里的"当前版本"就查不到了）。

它抓的是两类真实事故，都是**测试全绿也发现不了**的：

- 发版批量改 jar 名时，`-1.6.0-exec.jar`、`-1.6.0-client.jar` 这种**带 classifier 的写法**没被覆盖：
  `asura-auto-configuration/README.md` 把 `-1.6.0-exec.jar` 留到 1.6.11-SNAPSHOT，
  `asura-admin/README.md` 把 `-1.6.0-client.jar` 留到 1.6.11-SNAPSHOT，照抄命令的人 `java -jar` 直接找不到文件。
- 模块 pom 的 `<parent><version>` 漏改：构建时按父版本解析，报错信息指向"找不到 parent"，
  与版本号本身没关系，排查成本远高于一条检查。

第 10~12 项与第 14 项是 4.6.191 新增的，第 13 项是 4.6.328 新增的，第 15 项是 4.6.330 新增的，第 16 项是 4.6.331 新增的。它们的共同点是：**测试全绿也发现不了**。
Jackson 2 与 3 序列化普通 POJO 的输出一致；H2 兼容模式能跑通大部分 SQL；
文档数字没人会去数；测试里漏连接池的代价在中间件那边（429），不在断言这边。

### 怎么跑

```bash
./scripts/healthcheck.sh                        # 全仓 25 项，30~50 秒，不起容器
./scripts/healthcheck.sh asura-kafka            # 该模块 25 项 + 单测 + 覆盖率
./scripts/healthcheck.sh asura-kafka --with-it  # 再加 IT，结束后自动清容器
./scripts/healthcheck.sh asura-kafka --no-test  # 只跑静态
./scripts/it-check.sh asura-kafka               # 只跑该模块的 IT（改完装配/SQL/配置随手验）
./scripts/healthcheck-report.sh                 # 重新生成 HEALTHCHECK.md
```

单模块模式会先删掉该模块的 `surefire-reports` / `failsafe-reports` 再跑，
因为 surefire 不清理已删除测试类的旧 XML，不删的话"实际条数"是错的。

### 四个新检查项的三个设计约束

1. **检查器必须先自证**。`check-doc-numbers.sh` 第一版报出"10 处文档不一致"，
   逐个核对发现大部分是脚本自己的 bug：孤儿 XML、`-Dtest='*IT'` 时 IT 报告混进
   `surefire-reports`、嵌套类 `Outer$Inner` 反查不到源文件。修完只剩真实问题。
   **一个批量生产假工单的检查器，比没有检查器更糟**——它会消耗掉对体检结果的信任。
2. **artifactId 不能单独用**。Jackson 3 的坐标是 `tools.jackson.core:jackson-databind`，
   artifactId 与 Jackson 2 完全同名，只看 artifactId 会把已迁移的模块误报成残留。
3. **棘轮优于豁免**。`asura-tree` 确实需要 Jackson 2 的异常类（验证 `GlobalExceptionHandler`
   两代兼容分支），9 处方法内 HTTP 客户端也确实各有理由。这些登记进
   `scripts/jackson2-baseline.txt` 与 `scripts/test-hygiene-baseline.txt`，
   修好一个删一行，只减不增；新增的一律直接修，不许往 baseline 里加。

### 三层与资源约束

| 层 | 内容 | 成本 | 起容器 |
| :--- | :--- | :--- | :--- |
| L1 | 25 项静态，全仓 | 30~50 秒 | 否 |
| L2 | 单模块单测 + 覆盖率 | 1~3 分钟 | 否 |
| L3 | 单模块 IT | 1~10 分钟 | 是 |

L3 一律按模块串行，**不一次跑全仓**：这台机器 30+ 容器就吃紧，中途 kill 构建会留下孤儿容器占满内存。
`--with-it` 在 IT 结束后立即清理：

```bash
./scripts/clean-testcontainers.sh          # 容器按 label 清（带 -v），再扫孤儿匿名卷
./scripts/clean-testcontainers.sh --dry-run    # 只看会清多少
```

只清 `label=org.testcontainers=true` 与"64 位十六进制名 + 无人引用"的匿名卷，不碰用户自己的容器
（`asura-mysql`、`asura-consul-probe`、`yichen-*`、`yc-*` 等）与具名卷。

### 单模块验收标准

1. `./scripts/healthcheck.sh <模块>` 25 项全 PASS；
2. 单测通过，分支覆盖率不低于 85%（低于时在 `MODULE_REVIEW` 写明理由）；
3. 该模块 IT 全绿，跑完 `docker ps -a --filter label=org.testcontainers=true` 为空；
4. 四份文档同步：模块 `README.md`、`TESTING.md`、`MODULE_REVIEW.md`、`ARCHITECTURE.md`；
5. 一个模块一个 commit，message 按缺陷分条。

## 11. 发版前的回归：`scripts/release-check.sh`

### 为什么单独一节

前十节都在讲"改一个模块怎么测"。发版是另一件事：**它是唯一一次对外的质量承诺**，
而 1.6.5 发版时只跑了 `mvn install -DskipTests`——5719 条单测、15 个模块的集成测试、
16 项静态体检，一条没跑就把 tag 打了。CI 会跑，但那是**推上去之后**，
如果 CI 红了，tag 已经在远端了。

### 八个步骤与各自的失败含义

| # | 步骤 | 命令 | 失败意味着 |
| --: | :--- | :--- | :--- |
| 1 | 脚本自检 | `check-script-safety.sh --strict` | `scripts/` 里有脚本语法错误，或写了 `$VAR（` 这种"裸变量紧贴全角字符"——`set -u` 下会被当成变量名的一部分，脚本静默炸在半路 |
| 2 | 全仓 install + 覆盖率 | `mvn -B -ntp -fae install -Pcoverage`（完整模式再加 `-Pintegration`） | 有模块编译不过或测试红；`-fae` 一次给全部清单 |
| 3 | 集成测试不许静默跳过 | `check-it-not-skipped.sh`（读 failsafe 报告的 `tests/skipped/failures/errors`） | **跳过不等于通过**：`disabledWithoutDocker=true` 让整类测试静默跳过、汇总行还是 SUCCESS；报告数为 0 同样判失败 |
| 4 | 覆盖率：全局 ≥ 75% **且** 无模块跌破基线 | `coverage-summary.sh --fail-under 75` + `--check-baseline` | 全局门槛挡不住单模块退化，见下节。`--skip-it` 模式也跑这条 |
| 5 | 全仓体检 | `healthcheck.sh --all [--with-deps]` | 结构/端口/BOM/H2 残留/错误信封/空壳测试/文档数字/版本一致/配置键消费/基线对齐/测试可发现/守门完整性/冒烟覆盖/变异分片/发版闸门/跳过测试/清理范围/等价登记 等 25 项；**CI 的 `structure` job 也跑这一条**（不带 `--with-deps`，依赖巡检是独立 job） |
| 6 | 启动冒烟（完整模式与 `--skip-it` 都跑；CI 的 `full` job 也跑） | `smoke-start.sh`：对 baseline 里 41 个模块逐个 `java -jar`，等到 `Started ... in N seconds` 再确认进程还活着 | 打包出来起不来：repackage、`Main-Class`/`Start-Class`、嵌套 jar 类加载、打进 jar 的 `application.yml`——这些单测和 IT 都走不到（见第 12 节） |
| 7 | 变异测试（仅 `--with-mutation`） | `mutation-check.sh --all` | 白名单模块的断言被写弱/被删，覆盖率看不出来（见 9.5 节），CI 上拆 3 片各约 25 分钟 |
| 8 | 清容器与孤儿卷 | `clean-testcontainers.sh`：容器按 label（带 `-v`）+ 匿名悬空卷 | 不清会占满 Docker 内存与虚拟盘，后面的容器起不来（`io_setup() failed with EAGAIN` / `error number 28`） |

第 3 步是发版闸门（扫全仓现存报告）；日常改一处用 `./scripts/it-check.sh <模块>` 顶上去，
它把同一套判据（Docker 不可用退 2、`skipped > 0` 判失败、收尾清容器）压成一条命令。

**闸门自身也归体检管（4.6.339）**。这张表的每一行都是 `if 命令; then record PASS …; else record FAIL …; fi`。
漏一个 `else`，那一步失败时汇总表只是少一行、`FAILED` 仍是 0，闸门照样打印"发版前回归通过"；
`record PASS` 直接写在 if 外面（第 0 步的 Java 原来就是这样），命令失败也显示 PASS。
第 22 项 `check-release-gate.sh` 静态核对：每条 `record PASS` 必须在 if 块内且同块有 `record FAIL`、
`step` 编号从 0 连续且每步至少一条 record、`record()` 必须置 `FAILED=1`、结尾必须 `exit $FAILED`，
同时把本页写的"24 项体检 / 41 个模块冒烟 / 67 个变异白名单"三个数字与实物对齐——
`release-check.sh` 头注释里长期写着"全仓体检 13 项""baseline 里 21 个模块"，没有任何检查发现过。

### 第 4 步为什么要两条：全局门槛 + 模块级基线

全仓行覆盖率 99.58%（仅单测口径），而门槛是 75%。这个门槛从 1.6.x 早期设下就没动过，
现在它是**装饰品**：把 `asura-admin` 的测试删掉一半，全仓还有 98.x%，照样过线。

所以第 4 步有两条断言：

| 断言 | 当前数字 | 挡什么 |
| :--- | :--- | :--- |
| 全局 ≥ 75% | 99.58%（单测，1.6.9 实测）/ 99.65%（含 IT，18609/18674 行） | 整体崩盘（删除大块测试、注释掉整个 IT 类） |
| 模块级无回退 | 71 个模块逐个记 | 单模块被稀释掉的退化 |

`scripts/coverage-baseline.txt` 就是那 71 行数字，格式
`模块<TAB>行覆盖率<TAB>代码行数`，带一段口径注释。规则四条：

1. **只许升不许降**：低于基线 0.5 点即失败（容差只给浮点抖动，不给真实退化留空间）。
2. **口径是"仅单测"**：`mvn -B verify -Pcoverage -Dtest='!*IT'`。
   为什么不用"单测 + IT"：IT 要 Docker、要容器、全仓约 2 小时，没人会在每次改动后跑；
   而基线是要天天用的地板，必须便宜到随手能跑。含 IT 的高值由全局 75% 门槛单独管。
   反过来也安全 —— 含 IT 的覆盖率只会比基线高，完整模式比对不会误报下跌。
3. **合并写，不整体重写**：`--write-baseline` 只更新"本次有报告"的模块，保留其它模块旧值。
   否则只跑 `-pl 某模块` 就重写基线，会把其余 70 个模块的基线悄悄删成 `N/A` ——
   看起来"没回退"，其实是没在查。要彻底重来用 `--reset-baseline`。
4. **不在基线里的模块只提示不失败**：新增模块第一次跑必然不在基线里，`NEW` 行提示去更新；
   `N/A` 行说明这次只跑了一部分模块，不是回退。

模块覆盖率本来就低的（0%、个位数）也在基线里。基线的作用不是"要求 90%"，而是
**"不许比昨天更差"** —— 对一个已有 71 个模块的仓库，这是唯一不会引发大规模返工的门槛。

**剩下那几个没到 100% 的模块，逐个看过，都不是缺口**（2026-12 复查）：

| 模块 | 分数 | 没覆盖到的是什么 |
| :--- | :--- | :--- |
| `asura-custom-starter` | 95.24% | `AcmeService.sign` 的 `catch (GeneralSecurityException)`：`Mac.getInstance("HmacSHA256")` 与 `init` 在 JDK 上不会抛这个异常（空 key 抛的是 `IllegalArgumentException`），没有接缝能制造，属于不可达的防御分支 |
| `asura-netty` | 97.50% | `AsuraNettyApplication.main`（起真进程）+ `NettyClientController` 的 `InterruptedException` / `ExecutionException` 两个出口——要构造这两种异常得给连接层加接缝，收益是把 97.5 变 100，代价是生产类多一个只为测试存在的注入点 |
| `asura-pulsar` | 97.82% | 不是缺口，是 **JaCoCo 的行归属**：`BilledOrder.nextStatus` 里四个 `: illegal(type)` 每个 4 条指令记成未覆盖，但同一份报告里 `illegal()` 方法体（第 61 行）覆盖 12 条指令、对应测试也确实在断言异常消息；PIT 对该模块 121 个变异零 `NO_COVERAGE`，也印证这几行真的跑到了 |
| `asura-batch` | 99.27% | `JdbcPersonRepository` 的 `findAll`/`count` 与 `personWriter` 的参数映射：要真库，归 `-Pintegration` 的 IT；PIT 口径（`-Dtest='!*IT'`）看不到它们，所以是 4 个 `NO_COVERAGE` |
| `asura-test` | 75.10% | 测试工具模块，本身就是被别的模块用的"辅助代码"，结构上不会全被执行 |

结论：行覆盖率这条线已经到底，**再往上要加的是接缝而不是测试**。判断标准固定在"这行到底有没有可能被执行"：
不可达的防御分支留着并在表里写清楚，比为了 100% 往生产类里塞测试专用构造器更划算。

### 这几道闸挡不住什么（别把它们当万灵药）

反向验收（归档卷 4.6.238）确认了它们会红，同时也确认了两条边界：

| 挡不住 | 为什么 | 现在靠什么 |
| :--- | :--- | :--- |
| 删掉测试类、但保留原有调用路径 | 行覆盖率记的是"执行过"不是"断言过"：删掉 `TreeQueryServiceTest` 后 `TreeControllerTest` 仍把该类的每一行跑了一遍，覆盖率停在 100.00% | 变异测试（第 9.5 节）：改的是**生产的字节码**而不是测试，删掉断言后变异立刻存活。白名单 67 个模块（75 个里除 4 个纯 POM 聚合、4 个明确排除的全都在），其余靠 code review |
| 断言被改弱（`assertThat(x).isEqualTo(1)` → 只要不为 null） | 同上，覆盖率不变，测试也照样绿 | 同上。变异测试对"弱断言"敏感，因为它改的是返回值/边界，弱断言挡不住 |
| 白名单之外模块的断言强度 | 变异测试要重跑每个变异对应的测试，Spring 上下文模块一分钟起步，全仓跑不现实 | 只对 3 个纯单测模块把关；扩白名单的标准写在 9.5 节 |

能挡住的是这三类，且都在真实退化形态下验过：**新增代码没有测试**（模块级基线 -
13 点，全局只掉 0.16 点）、**集成测试被跳过**（Maven 报绿、脚本报红）、**关卡脚本自己坏了**
（`$VAR（` 那类，脚本自检两秒抓出）。

### 第 3 步为什么不能省

`AbstractXxxIntegrationTest` 上的 `@Testcontainers(disabledWithoutDocker = true)` 是**必要**的：
没装 Docker 的人不应该连编译都过不去。但它的副作用是"测试没跑却显示成功"。
判定的活交给 `scripts/check-it-not-skipped.sh`，它判三件事：

| 情形 | 结果 | 为什么 |
| :--- | :--- | :--- |
| 一个 failsafe 报告都没有 | 失败 | failsafe 根本没执行：忘了 `-Pintegration`、`-DskipITs=true` 没关、或用 `-Dtest='*IT'` 让 surefire 代跑了（报告会落在 surefire 目录） |
| `skipped` 合计 > 0 | 失败 | 有 IT 被跳过：Docker 不可用、镜像没缓存、内存不足起不来容器——都是"测试没跑" |
| 报告里还有 failures / errors | 失败 | Maven 本该已经红了，这里再兜一次，防止 `-fae` + 日志滚动把某个模块的红遮掉 |

**CI 与本地必须用同一份判定**，所以它是独立脚本而不是两段内联 Python：`release-check.sh`
第 3 步调它，CI 的 `full` job 在 verify 之后也调它。以前这条只在 `release-check.sh` 里有，
CI 上即使整个 IT 全被跳过也只显示绿灯——这正是"只有发版那天才查"的老毛病。

**旧报告是新风险**：本地 `mvn install` 不做 `clean`，上一轮的 failsafe 报告会留在 `target/` 里。
那时"本轮某模块根本没跑 IT"和"跑了且全过"在报告里长得一模一样。所以完整模式在构建**之前**
先把所有 `target/failsafe-reports` 删掉，只统计本轮生成的；`--clean` 参数做同一件事，
单独用它时也一样。CI 是干净 checkout，天然没有这个问题。

这条规则和第 5 节的"容器必须 JVM 级单例"、"跑完必须销毁容器"是同一类：
**测试基础设施的失败不能被伪装成通过**。

### 用法

```bash
./scripts/release-check.sh               # 完整回归（要 Docker，约 65-95 分钟；要输入 yes 或加 --yes）
./scripts/release-check.sh --yes         # 完整回归且不再确认（非交互环境必须这样跑）
./scripts/release-check.sh --skip-it     # 只跑单测 + 体检 + 冒烟（无 Docker 时用，约 30 分钟）
./scripts/release-check.sh --with-deps   # 再跑依赖最新版巡检（联网）
./scripts/release-check.sh --offline     # 强制离线（依赖都在本地仓库时更快）
```

启动冒烟单跑（发版闸门之外也常用，改完 `pom.xml` 的打包配置、`application.yml`、
或新增一个可启动模块时）：

```bash
./scripts/smoke-start.sh                    # baseline 里全部模块，约 3 分钟
./scripts/smoke-start.sh asura-restful      # 只冒烟一个模块（不在 baseline 也行）
./scripts/smoke-start.sh --list             # 看 baseline 名单
```

完整模式为什么默认要确认，见第 6.5 节：不是发版就不该跑 80 分钟，脚本在构建开始前就拦。

结论行要贴进发版 commit message，例如：

```
release: 1.6.7

发版前回归：release-check.sh 全绿（单测 57xx、IT xxx 条 skipped=0、覆盖 98.x%、体检 PASS 13/FAIL 0）
```

不要只写版本号——半年后回看这条 commit，唯一想知道的就是"当时跑过什么"。

## 12. 启动冒烟：`java -jar` 到底起不起得来

### 它补的是哪一段

单测跑 `target/classes`，IT 跑 `target/test-classes`，两者都直接读源码树里的配置。
**只有 `java -jar` 会走到这几样**：`spring-boot-maven-plugin` 的 repackage 结果、
`Main-Class` / `Start-Class`、嵌套 jar（`BOOT-INF/lib`）的类加载、被打进 jar 的 `application.yml`。
它补的正是"测试全绿、jar 起不来"这种形态：在此之前没有任何检查点碰过产物本身。

`scripts/smoke-start.sh` 做的事很小：对名单里的每个模块起一次进程，等到
`Started <...> in <N> seconds`，再等 2 秒确认进程还活着，然后关掉。判据只有这两条，
因为再多就是 IT 的活了——**它验"起得来"，不验"对不对"**。

### baseline 的规矩

`scripts/smoke-baseline.txt` 一行一个模块，棘轮：**能进不能出**。

- 进一个 = 承诺"这个模块以后每次发版都能起得来"。前提是它**不依赖任何外部服务**：
  本机没起 MySQL / Redis / Kafka / Nacos / Consul 也能到 `Started`。
- 出一行 = 它开始依赖外部服务，或不再是可启动应用；两种情况都要在 `MODULE_REVIEW.md` 写原因。

现在名单 **41 个模块**，全部实测起得来（2.5~11 秒）。

### 进不去名单的，必须写明原因（4.6.337）

全仓有 **67 个模块带 `main` 方法或 `@SpringBootApplication`**。名单 41 个，剩下 26 个写在
`scripts/smoke-exempt.txt`，一行 `模块<TAB>原因码<TAB>实测症状`：

| 原因码 | 模块数 | 模块 |
| :--- | --: | :--- |
| `mysql` | 12 | `ai`、`batch`、`database-samples`、`ddd-structure`、`modulith-structure`、`mybatis-plus`、`mybatis-plus-druid-dynamic-datasource`、`mybatis-plus-druid-multi-datasource`、`mybatis-plus-sharding-jdbc`、`schedule`、`security`、`shardingsphere` |
| `redis` | 4 | `ai-alibaba`、`cosid`、`redis`、`redisson` |
| `postgresql` | 1 | `postgresql` |
| `mongo` | 1 | `mongodb` |
| `elasticsearch` | 1 | `elasticsearch` |
| `camunda` / `flowable` | 2 | 引擎启动要建自己的表 |
| `consul` | 1 | 配置中心在启动前就要连上 |
| `pulsar` / `rocketmq` | 2 | 启动即建 producer |
| `temporal` | 1 | Worker 启动即连 Frontend Service |
| `slow-start` | 1 | `kafka`：不建连也能起，但要等 Kafka admin 重试到超时（实测 46.6 秒）；CI 2 核接近 90 秒上限，为避免假红不入名单，需要时单独跑 |

这些模块真要冒烟，得先起依赖服务（Testcontainers 或 compose），那是 IT 的活，不掺到这里。

**为什么这份清单必须存在**：原先只有 baseline 一份手维护白名单，本文档说"不在名单的只有三类"，
可实测一数：41 个能直接起、26 个真缺服务，两者相加 67——**不多不少**。也就是说旧文档漏掉了
30 多个模块，"它们为什么不在名单里"从来没有答案。新加一个可启动模块（或某个库模块加了 `main`
变成应用）时没人会想到去动 baseline，"打出来的 jar 起不起得来"从此无人验证，一直到发版当天手试才暴露。

第 20 项体检 `check-smoke-coverage.sh` 就是守这个：**每个可启动模块必须二选一**（进 baseline，
或进 exempt 并写明原因码），且两份清单不许有交集、豁免必须仍然"值得豁免"（模块还在、还有
`main` 类、原因码在白名单里，写 `other` 糊不过去）。它不跑 jar，只核对名单，秒级完成；
真起进程仍是 `smoke-start.sh` 的事。

### 三个容易踩的坑（脚本里已经处理）

1. **挑错 jar**：每个模块的 `target/` 里都躺着 1.3.0 起历次版本的 jar。按 mtime 取最新那个，
   冒烟通过的可能是一个早就不存在的版本。脚本只认根 pom 当前 `version` 的产物。
2. **`<classifier>exec</classifier>`**：`asura-auto-configuration` 的主 jar 是纯库，fat jar 是
   `-exec.jar`。脚本按 `$m-$VERSION.jar` → `$m-$VERSION-exec.jar` 顺序找第一个带 `Main-Class` 的。
3. **端口**：一律 `--server.port=0` 让内核分配。40 多个应用各有固定端口，冒烟时撞端口是噪音不是缺陷。

### 用法

```bash
./scripts/smoke-start.sh                    # 名单里全部 41 个，本机约 6 分钟（CI 实测约 4 分钟）
./scripts/smoke-start.sh asura-restful      # 只冒一个（不在名单也行，用来验证"要外部服务"的模块）
./scripts/smoke-start.sh --list             # 打印名单
./scripts/smoke-start.sh --timeout 120      # 冷启动慢的机器加超时
```

失败时先看 `/tmp/asura-smoke-<模块>.log` 里 `Caused by:` 那一行——八成是"这个模块其实要外部服务"，
而不是代码坏了；确认是代码问题再按模块闭环修。

### 它和发版闸门、CI 的关系

两处都会跑，用的是同一份 baseline、同一个判据：

1. **CI 的 `full` job**（每次 push / PR）：排在覆盖率基线之后、上传报告之前。`verify` 已经把 jar 产出来了，
   这一步 CI 实测 2.5 分钟（runner 2 核，比本机还快），零额外构建成本。失败会写进 job summary，
   并让整轮变红——这是"测试全绿但包起不来"唯一能在合并前被发现的地方。
2. **`release-check.sh` 第 6 步**（`--skip-it` 模式也跑，因为 install 已经产出 jar）。
   发版结论行里会多一句"41 个模块全部起得来"，这句就是"打出去的 jar 真的能跑"的凭据。
