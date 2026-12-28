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

16. 框架自己抛的 4xx 是中文还是英文？跑 `./scripts/check-framework-titles.sh --strict`：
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

## 7. 反模式

- `@SpringBootTest` + 空 `contextLoads`：只证明能启动，成本是每次构建起一遍容器。
- 硬编码本机端口/账号：换台机器就红。
- 用 `Thread.sleep` 等异步结果：慢且偶发失败。
- 只断言正常路径：异常分支恰恰是生产最容易出问题的地方。
- 为了让测试过而放宽断言：测试失去意义，比没有测试更危险。
- **只测 service 层就认为"接口测过了"**：`asura-camunda` 8 条 IT 全绿时，密码编码器用错、`/error` 未放行
  导致所有错误响应变 302、缺参返回 500 这三个问题一个都没暴露——它们全在 HTTP 层，而 IT 直接注入 service
  调方法，不经过 Tomcat。涉及安全链的模块，要么 `webEnvironment = RANDOM_PORT` 发真请求，
  要么按 `MODULE_REVIEW` 4.12 的清单 `java -jar` 起服务逐条 curl。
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
- `asura-arthas`：已整改完成（第二轮 1.3.0；第六轮 4.6.120 补中文出口与浮点截断），9 个单元类 46 条
  （行覆盖 147/147 = 100%、分支 66/66 = 100%、方法 43/43）+ 1 个 IT 14 条，
  可作为"被诊断服务"的参考样例：
  单元测试只测能算错的地方（折扣三档的 2/3/4/5 件边界、跨行累计件数、`percentOff` 向上取整、拒绝路径、
  配了演示延迟金额不变）；web 层三块各自单独测：入参 DTO → `OrderLine` 的分不换算、响应的分与元各就各位、
  错误体的 400/500/字段平铺。`MethodArgumentNotValidException` 用 `BeanPropertyBindingResult`
  + 手搓 `FieldError` + `MethodParameter` 直接构造，不启 Spring 也能验证字段错误平铺；
  `QuoteApiIT` 在 `properties` 里用 `spring.autoconfigure.exclude` 排掉 `ArthasConfiguration` 与
  `ArthasEndPointAutoConfiguration`——starter 没有 `arthas.enabled` 开关，不排除的话测试 JVM 也会 attach agent，
  既慢又没有断言价值。关键用例是 `exposesDiagnosticsStateWithoutTunnelServer`（钉住"默认不连外部地址"）。
  **DTO 用基本类型收"0 是合法值"的字段是个静默错价陷阱**：`long unitPriceCents` 缺字段时被 Jackson 填 0、
  `@PositiveOrZero` 放行，接口 200 返回一份 0 元报价。改 `Long` + `@NotNull` 后请求少给价变 400
  `lines[0].unitPriceCents`；同理集合元素的 `null` 要靠 `List<@NotNull @Valid X>` 才拦得住——级联校验会跳过
  `null` 元素，`{"lines":[null]}` 会一路 NPE 成 500。金额乘法一律 `Math.multiplyExact`/`addExact`，
  裸乘溢出会回绕成一个"看着正常"的错价。另外这个模块有 `@ExceptionHandler(Exception.class)` 兜底，
  但 404/405/415 仍由 `ResponseEntityExceptionHandler` 自带的更具体处理器命中，`QuoteApiIT` 里各钉了一条断言。
  第六轮补上更隐蔽的第三条：**`Long` 也挡不住"给小数"**——Jackson 默认 `ACCEPT_FLOAT_AS_INT=true` 在类型转换阶段
  就把 `19.99` 截成 `19`、`-0.5` 截成 `0`（正好绕过 `@PositiveOrZero`，200 回一份 0 元报价）、`1.9` 件截成 1 件，
  校验根本没机会跑。只能在配置层关掉（`spring.jackson.deserialization.accept-float-as-int: false`），
  IT 里钉三条：`19.99` / `-0.5` / `1.9` 都必须 400 且报出 `lines[0].unitPriceCents`。
  同轮把错误出口统一成中文：覆写 `handleExceptionInternal`（404/405/406/415）与 `handleHttpMessageNotReadable`
  （JSON 语法/字段类型），断言要落到 `title` 是中文、而不只是状态码对；406 还要断言
  `Content-Type: application/problem+json` 且 body 非空——不显式设类型就是空 406。
- `asura-batch`：已整改完成（第二轮 1.3.0 修语义，第六轮 4.6.122 修错误出口，第七轮 4.6.167 修执行快照），
  16 个单元类 70 条 + 5 个 IT 类 24 条
  （IT 跑在 Testcontainers MySQL 上），合并口径行覆盖 **398/400 = 99.5%**、分支 **113/115 = 98.3%**、
  方法 102/102、类 27/27；剩下 2 行是 `BatchJobExplorerFactoryBean` 里
  "父方法没声明 throws、子方法又要调抛受检异常的方法"逼出来的 catch，父类的 `DataSource` 断言在它之前就失败，
  永远进不去——这类行如实记录，不为了让数字变 100% 去伪造一个假数据源。可作为"批处理"的参考样例：
  tasklet 单测用 `ChunkContexts.forStep(...)` 造一个 `StepExecution` 就够（tasklet 只认 `ExecutionContext`），不起 Spring；
  IT 统一继承 `AbstractMySQLIntegrationTest`，共用一个容器和一个库（`asura_test`），靠 `@BeforeEach` 删表隔离，
  `JobApiIT` 走 RANDOM_PORT 真发 HTTP。三条值得记住的：
  ①**`setDatabaseType("HSQL")` 换库时必须跟着改**。数据源换 MySQL 而方言还是 `HSQL` 时，启动不报错，
  第一次 `launch` 才抛 `Column count doesn't match value count at row 1`——`BATCH_*_SEQ` 的取号语句按方言拼，
  方言错了拼出来的列数就对不上。这类"配置与方言绑定"的默认值，换库清单里必须单列一条。
  ②**Spring Batch 自带的建表脚本不能直接拿来跑在 `sql.init.mode=always` 下**。原脚本是裸 `CREATE TABLE`，
  第二次启动就 `Table already exists`；把它复制成 `db/batch-schema.sql`、逐条加 `IF NOT EXISTS` 才幂等。
  代价是升级 Spring Batch 时要 diff 一次，所以文件头写了来源和改动。
  ③**内存库时代的"每个 IT 一个独立库名"是假隔离**。换成一个共享容器后，`person` 表的数据会在四个 IT 之间串，
  `findAll()` 断言"只剩两行"随时会红。改成 `@BeforeEach DELETE FROM person` 才是真隔离。
  关键用例是
  `skipsBadRowAndKeepsGoing`（`FlatFileItemReader` 把 mapper 异常包成 `FlatFileParseException`，只跳过
  `IllegalArgumentException` 时 job 直接 FAILED）与 `runsThreeStepsAndPromotesTotalToJobScope`
  （删掉 `ExecutionContextPromotionListener`，job 级就读不到 `total`）。
  第二轮补的是"数字与配置"这类安静出错的点：④`toUpperCase()` 不带 `Locale.ROOT`，土耳其语下
  `i` 变大写成 `İ`，同一份 CSV 在不同机器上导入出不同姓名（`upperCaseDoesNotDependOnDefaultLocale`
  把默认 locale 切到 `tr-TR` 才能复现）；⑤`Integer.parseInt(x) * 2` 溢出后是负数而非异常，
  1073741824 会安静变成 -2147483648，改用 `Math.multiplyExact` 让它变成一次 step FAILED；
  ⑥`SummarizeTasklet` 的 `count` 与 `total` 口径必须一致，否则文件里一个空白行就能让两个数字互相矛盾；
  ⑦`BatchProperties` 用 record 紧凑构造器把 `chunk-size<1`、负的 `skip-limit`/`generate-count` 挡在绑定阶段
  （`chunk(0)` 会在启动上下文时抛，报错点离配置文件很远）。
  第三轮（4.6.122）补的是"错误出口"这一类：⑧**catch 住框架异常再包业务异常时，`detail` 不能直接拼
  `exception.getMessage()`**。`JobService` 原来这么做，409 就回了"中文前缀 + A job instance already exists
  ... identifying parameters={JobParameter{name='runId', ...}}"，连框架内部对象的 `toString` 都漏了出去；
  按异常类型写四种中文原因，`JobApiIT` 断言 `detail` 不含 `identifying parameters` / `JobParameter{`。
  ⑨框架出口（404/405/406/415、路径变量类型不对、坏 JSON）要真发 HTTP 断言，不要只单测 handler：
  `handleExceptionInternal` 只有在真实 dispatch 里才会被 `handleTypeMismatch` 等父类方法转调，
  单测直接调它是自证。

- `asura-graphql`：已整改完成（第三轮 1.3.0；4.6.143 修"`__typename` 绕过深度限制"；
  4.6.166 补 `path`、补解析/校验错误码、开 CORS），
  可作为"GraphQL"的参考样例。97 条单元（行 254/254、分支 114/114、方法 87/87、类 23/23 全覆盖）+ 22 条
  `GraphQlApiIT`（RANDOM_PORT + 原生 `HttpClient`，不用 `GraphQlTester`——spring-graphql 2.1.0 已移除
  `GraphQlTester.create(GraphQlSource)`）。关键手法是把 N+1 变成可断言的数字：`stats` 暴露批量/单条调用次数，
  `batchesAuthorBooks`/`batchesBookAuthors` 断言**执行前后差值等于 1**，换成 `@SchemaMapping` 会变成 3 而红；
  所有计数断言都用差值而非绝对值，避免方法执行顺序导致的偶发红。
  这一轮还说明**安全类判据要按"全部满足"写，不能按"存在即可"写**：深度限制给自省查询留了宽松档，
  判定写成"顶层含有 `__` 元字段"，而 `__typename` 也是元字段、客户端每次请求都会自动加，
  于是"9 层业务查询 + `__typename`"直接用 20 层预算跑完（实测返回几十 KB）。
  修成"顶层每一个选择都是元字段"才算自省，同一份查询重新被拦。测这种事必须走真端口发原始文档：
  `isIntrospection` 的单测只能证明"我判对了字符串"，证明不了"引擎真的拒绝了这条请求"。
  补测时确认的三条"这一层特有的坑"：①**解析器单元测试断言的是调用次数，不是数据**——
  `@BatchMapping` 退化后返回的 `Map` 内容完全一样，只有 `verify(service).booksByAuthorIds(List.of(...))`
  加 `verifyNoMoreInteractions` 能抓住；②**空列表 ≠ null**：`Author.books` 是 `[Book!]!`，
  没书的作者映射成 `null` 会让整个 `data` 变 `null`，客户端只看到"cannot return null for non-nullable field"，
  所以"无书作者 → `List.of()`"必须单独一条；③**`protected` 的异常翻译方法用子类提权来测**，
  表层的 `resolveException(环境, 异常)` 要造 `DataFetchingEnvironment`，而实现根本不读它，
  为不读的参数造 mock 只会把测试绑在 Spring GraphQL 的内部分发逻辑上。
  第二轮补的是两处**生产环境才会炸的语义问题**：①分页偏移用 `int` 算，`page=2147483647`、`size=20` 时
  溢出成负数，`subList` 抛 `IndexOutOfBoundsException`，被报成 `INTERNAL_ERROR`——纯参数问题看起来像服务端 bug，
  改 `long` 后自然返回空页；②schema 自引用（`Author.books → Book.author → ...`）却没有查询深度上限，
  一句 12 层的递归查询就能打穿，注册 `MaxQueryDepthInstrumentation(8)` 由 Boot 装到 `GraphQlSource` 上，
  静态检查在 DataFetcher 之前中止。踩坑：Boot 自己也会注册 `graphQlObservationInstrumentation`，
  测试里按类型注入单个 `Instrumentation` 会 `NoUniqueBeanDefinitionException`，要断言"集合中存在这一条"。
  第三轮（4.6.166）补的是**错误响应里客户端真正依赖的两个字段**：①`path`——`GraphQLError.newError()`
  只给 message 和空 `locations`，客户端拿不到"是哪个字段错了"，Apollo 的 `errorPolicy:"all"` 靠 path
  把错误并回 `data`，没有它只能整条响应丢弃；换 `GraphqlErrorBuilder.newError(environment)` 后
  `"path":["book"]`、`"locations":[{"line":1,"column":3}]` 都有了。②**解析/校验阶段的错误没有 `code`**——
  未知字段、漏必填参数、类型不符、语法错这四类根本不进 DataFetcher，`DataFetcherExceptionResolver`
  拦不到，响应里只有 `classification: ValidationError`；补在 `WebGraphQlInterceptor` 里
  （`GRAPHQL_VALIDATION_FAILED` / `GRAPHQL_PARSE_FAILED`）。顺带发现 `/graphql` 一个 CORS 头都不回，
  前端在 5173、后端在 8100 时浏览器直接拦，服务端日志干净——补 `GraphQlCorsConfig`。
  三条都可以用 `curl -D-` 与 `curl -s` 在真端口上验，单测只负责"判据对不对、已有码有没有被覆盖"。
- `asura-custom-starter` + `asura-custom-starter-test`：已整改完成（starter 侧第五轮 4.6.177，使用方侧第四轮 4.6.108），
  可作为"starter 与其使用方"成对写测试的参考样例。
  starter 侧 22 条单元（行 40/42、分支 38/38 = 100%、方法 13/13、类 3/3；未覆盖的 2 行是 `HmacSHA256` 的
  `GeneralSecurityException` catch，实际不可达），其中 `AcmeAutoConfigurationTest` 用 `ApplicationContextRunner`
  只建最小上下文（不启动应用、不绑端口），断言"条件成立时装了什么"——默认装配、`acme.enabled=false` 只关能力不动属性、
  使用方自定义 Bean 时让位、非法配置启动失败并点名属性；`AcmeServiceTest` 的签名期望值由 Python `hmac` 独立算出。
  **属性类要按"形状"测**：`AcmePropertiesTest` 里展示地址那组把带端口/带路径/带查询串/纯裸地址四种形状都走了一遍，
  顺手把三个三元表达式的两个分支都覆盖上——只测一种地址会留下半分之一的空分支。
  使用方侧 15 条单元 + 12 条 IT（行 74/77，漏的 3 行是启动类 `main`；方法 23/25、类 8/9、分支 21/29）。
  `AcmeDisabledIT` 的关键用例是 `contextStartsWithoutAcmeServiceButKeepsProperties`
  （钉住"开关关掉应用仍能起来"）与 `signReturnsServiceUnavailable`（503 而非 500）。
  第四轮补的两类断言：①`ApiExceptionHandlerTest` 直接调 `handleExceptionInternal` 造 404/405/415/406
  与 `HttpMessageNotReadableException`（其他模块拿不到真 415，这里可以）——这个模块有带 `@RequestBody` 的 POST，
  所以 `ErrorEnvelopeIT` 能走全链路把 415 和"报文不可读"真打出来；
  ②每条信封断言都额外检查 `trace` 字段不存在，因为改前这五类请求全落容器 `/error`、body 里带整条堆栈
  （而当时 7 条 IT 全绿——**只测 2xx 的 `@SpringBootTest` 证明不了"错的时候长什么样"**）。
- `asura-pulsar`：已整改完成（第四轮补错误信封），87 条单元（行 266/272 = 97.79%，剩 2 行是 `main`、
  4 行是 JaCoCo 对"抛异常的调用"的归因假象）+ 17 条 `*IT`，可作为"消息中间件 + Testcontainers"的参考样例。
  （`apachepulsar/pulsar:3.3.2` standalone，容器基类在 `asura-test` 的 `AbstractPulsarIntegrationTest`，
  镜像约 440MB、首次启动 30~60 秒，故容器是 JVM 级单例）。三个值得复用的手法：①**topic 名带随机后缀**
  （`@DynamicPropertySource` 注册 `asura.pulsar.order-topic`），本地反复跑不会读到上一次的位点；
  ②**计数断言一律用差值**（`billing.droppedCount() - before`），同一 Spring 上下文里的其他 IT 会让计数增长；
  ③**检查死信用 `PulsarAdmin.getStats` + `peekMessages`，不要另起消费者**——订阅不存在的 topic 会让 broker
  把 schema 登记成消费者声明的类型，之后投递端换 schema 就被拒。关键用例是
  `shouldNotMarkFailedEventAsAccepted` / `shouldRetryFailedEventOnRedelivery`，钉住"业务失败不能被记为已处理"。
  还有两个这轮补测时才发现值得钉住的点：④**注解属性要单独断言**——`@PulsarListener` 的
  `subscriptionType` 写成 Exclusive 会把"可扩容"变成"第二个实例抢不到订阅"，`ackMode` 从 `RECORD`
  改回默认 `BATCH` 会让一批里第 3 条失败导致前 2 条一起重投，两者都不编译报错、不启动失败，
  只能读注解值（注意 `subscriptionType()` 返回的是数组）；⑤**发送语义用 mock 的 `SendMessageBuilder` 钉**——
  topic 来自配置、schema 必须是 JSON 而非 BYTES、消息 key 是订单号，三条都属于"发出去没报错、
  下游收不到或收错"的静默故障。
- `asura-rocketmq`：已整改完成（第五轮语义审计 + 4.6.134 浮点截断），128 条纯单元（行覆盖 379/379 = 100%、
  分支 108/108、方法 112/112、类 30/30）+ 17 条 `*IT`；可作为"双容器 + 固定端口"与"**用 mock 的 producer/consumer
  钉住发送语义**"的参考样例。（`apache/rocketmq:5.3.1`，容器基类在 `asura-test` 的
  `AbstractRocketMqIntegrationTest`）。五个值得复用的手法：①**broker 用 `FixedHostPortGenericContainer`
  固定 10911**——`brokerIP1` 写的是 `127.0.0.1`，宿主端口必须真映射到容器 10911；用
  `withCreateContainerCmdModifier` 里 `new HostConfig()` 覆盖会丢掉 Testcontainers 的网络配置，
  容器能起但不在自建网络里，症状是发送报 `No route info for this topic`（不是连接失败，很容易误判成
  topic 没建）；②**启动前用 `mqadmin updateTopic` 预建 topic**，否则消费者启动时拉不到路由，
  要等一个 rebalance 周期（约 20 秒）才开始消费，每个用例凭空慢半分钟；③**延迟消息的断言要
  "先断不出现、再等到出现"**，只断言最终出现无法区分"延迟生效"和"根本没延迟"；④**消费者装配用
  包级工厂 + 匿名子类**：原来两条用例直接 `new DefaultMQPushConsumer().start()` 并断言"必须抛异常"，
  结论取决于本机有没有起 broker（没 broker 时绿、有 broker 时红），改成 override `createConsumer`
  返回 mock、断言 `setNamesrvAddr` / `subscribe` / `registerMessageListener` / `start` 全被调到，
  既与环境无关，也把 `start()` 之后的日志行带进了覆盖；⑤**两个幂等键分开钉**：时间线按 `sequence`
  （`shouldRejectTraceAfterTerminal`、`duplicateAfterTerminalCountsAsDuplicateOnly`），
  告警收件箱按 `msgId`（`shouldIgnoreRedeliveredMsgId` 与 `shouldKeepDifferentMsgIdsOfSameWaybill`
  成对存在，防止"去重过头把两次真实故障吞成一次"）。
  另外记一条环境约束：**应用和 IT 不能同时跑**，两者同 consumer group，集群消费会把消息分给另一个实例，
  IT 端表现为"等 30 秒也没消费到"，看着像代码坏了（本轮在 8125 上实测时就踩到了）。
  关键用例是 `shouldConsumeInOrderAndPinToSameQueue`（同运单 8 条的 queueId 集合大小为 1，且序号
  `containsExactly(1..8)`）与 `shouldDeliverReminderOnlyAfterDelay`（发出后立即不可见，
  且 `deliveryDelayMillis >= 9s`）。
  单测侧值得复用的四点：①**只有 `SEND_OK` 才算发送成功**——`FLUSH_DISK_TIMEOUT` 这类状态码以前被当成功，
  调用方完全不知道消息可能丢，这条断言（`nonSendOkIsFailure`）比任何接口用例都值钱；
  ②**顺序消费者的返回值是两个坑**：业务失败返回 `SUCCESS` 等于吞消息、毒消息返回 `SUSPEND` 会堵死整条队列，
  `ParcelTraceListenerTest` 把四条分支各钉一遍；③**`DefaultMQProducer.send` 有 12 个重载**，
  `any(), any()` 会同时匹配返回 void 与返回 `SendResult` 的两个三参版本，必须写全
  `any(Message.class), any(MessageQueueSelector.class), any(Object.class)`；`SendResult` 也没有四参构造器
  （`(SendStatus, msgId, offsetMsgId, MessageQueue, offset)`），漏一个 id 断言会拿到 null；
  ④**消费者 `start()` 在 namesrv 不可达时真会抛**，断言"能看出连的哪个 namesrv"必须遍历整条 cause 链。
- `asura-jwt`：已整改完成（第四轮，1.6.0），68 条纯单元（行 126/128、分支 28/28、方法 30/30、类 9/9）
  + 2 条集成（无容器，`@SpringBootTest` 真起上下文），可作为**加密/签名工具类**的参考样例。
  第一轮铺测试时记录的关键点仍然有效：①常量类里的 `static final` 字面量会被 javac 内联，
  测试"读过"并不会触发静态初始化，覆盖静态块必须碰非编译期常量（`JWT_ID`）；
  ②`ttl=0` 签出的令牌永远解析不过，核对 claims 只能从 `ExpiredJwtException.getClaims()` 里取；
  ③安全向的断言值得写：换密钥签的令牌抛 `SignatureException`、RS256 令牌送进 HS256 解析器被拒（算法混淆防护）。
  第二轮（覆盖率已满，转语义审计）修的是**密钥与有效期**这三件最要命的事：
  ①`genRsaKey()` 用 `new SecureRandom(SECRET_KEY.getBytes())` 固定种子——SHA1PRNG 下必得同一对密钥，
  代码公开即签发权公开；改为无参构造，并把生成的公私钥**返回**（以前只打 debug 日志，等于拿不到），
  同时删掉源码里写死的那份 4096 位示例私钥、给 `genRsaKey(int)` 加 2048 位下限；
  ②`creatJWS(TokenEntity)`（HS/RS 两套）只放四个业务 claim，既无 `iat` 也无 `exp`，签出来是永不过期的令牌，
  而 `JwtConst.JWT_TTL` 全模块无人引用——默认改为写 `iat/exp`，永不过期必须显式传 `null`；
  ③`getRSAPublicKey/getRSAPrivateKey` 吞异常返回 null，调用方不判空就一路传到 jjwt 炸 "Key may not be null"，
  鉴权过滤器还会把"公钥配错"当成"令牌无效"静默降级成匿名。新增 `JwtKeyException`（继承 `IllegalStateException`）
  与之区分：令牌非法仍是 `JwtException` → 401，密钥不可用是 `JwtKeyException` → 500 + 告警；
  日志与异常消息只留密钥长度与前缀，绝不输出密钥本体（原来私钥会整段进 ERROR 日志）。
  测试侧新增：默认带 `iat/exp` 且差值等于 `JWT_TTL`（HS/RS 各一条）、`null` ttl 不写 `exp`、
  已过期抛 `ExpiredJwtException`、空/空白密钥与 EC 密钥误用、两次生成密钥不同、`genRsaKey()` 默认 4096 位、
  低于 2048 位拒绝；同时清掉 `describe()` 里一条永远走不到的空值分支（死代码只会污染覆盖率）。
  第三轮的教训是**用户态数据要签出来再拆开看**（本模块没有 Controller，探针写成独立 Java 程序，
  用 `target/classes` + 本地仓库的 jjwt/jackson/slf4j jar 拼 classpath，因为 `dependency:build-classpath` 离线不可用）：
  ①`TokenEntity.builder().build()` 签出来的令牌只有 `iat/exp`——jjwt 的 `claim(name, null)` 是"删掉这个 claim"，
  四个业务字段全消失、验签照样通过；现在 `TokenEntity#requireUserId()` 拦住唯一必需的 `userId`；
  ②`ttl=0` / 负值签出的是当场过期的令牌，签发端不报错，而原测试正好把 `-5s` 当合法输入钉住了缺陷；
  现在 `TokenTtl.requireValid` 要求 ≥1 秒，`null` 才是"永不过期"的显式选择；
  ③`JwtUtils` 硬编码 `uid=123456/user_name=admin/nick_name`——每个令牌都声称自己是 admin，已删除；
  并补 `parseJWT(jwt, expectedIssuer)`，签发时写的 issuer 终于能被校验。
  另外记一条：JWT 的 `exp` 是秒级 NumericDate，`ttl=1s` 实际只能活 0~1 秒，探针签完立刻读就吃过
  `ExpiredJwtException: expired 188 milliseconds ago`——断言"能签发"可以，断言"1 秒后还能用"必然不稳。
  第四轮盯的是**两套 API 之间的一致性**：`JwtUtils` 签发时写 `iss=rock` 且提供 `parseJWT(jwt, issuer)`，
  而文档主推的新写法 `JJwtHsUtils` / `JJwtRsaUtils` 签出来的令牌**没有 `iss`**——用推荐路径去验自己的令牌
  必然抛 `MissingClaimException`（实测 payload 只有 `tenant_id/user_id/iat/exp`）。
  修法是让签发与验签对称：三个签发入口统一写 `iss = JwtConst.ISSUER`（`creatJWS(Claims)` 覆盖调用方自带的 iss），
  两个 `readJWS` 同步 `requireIssuer`，于是"同一把密钥、iss 不同的令牌"再也进不来。
  这类缺陷的探测方法是**把模块公开的每条路径两两交叉跑一遍**，只看单条路径的测试永远发现不了。
- `asura-common`：已整改完成（第三轮 4.6.176），`DynamicFieldObjectRespVOTest`（15 条）+ `HttpUtilsTest`（4 条）
  + `UlidGeneratorTest`（17 条）+ `UuidV7UtilsTest`（9 条），全绿 0.4 秒，
  可作为**公共库纯函数**的参考样例：`null` 入参、空集合、返回列表可变性、重复键合并规则、编码边界
  （中文、空格、保留字符、`null`）各有一条；库模块不需要 `*IT`，也就没有容器和端口。
  **测试写法上有一条值得抄**：同一个非法输入要同时喂给"校验器"和"解析器"两个入口，断言两边结论一致
  （`assertFalse(isValid(bad))` 紧跟 `assertThrows(..., parse(bad))`）——只测校验器，永远发现不了解析入口绕过它。
- `asura-webmvc-deps`（`asura-webflux-deps` / `asura-mybatis-plus-deps` 同理）：**没有代码，也没有单测**，
  验证方式是"仓库外的探针工程 + 脚本守卫"，可作为**聚合 POM 类模块**的参考样例：
  ①不要在仓库内写个空测试凑数——`packaging=pom` 的模块连 `src/test` 都没有意义；
  ②真正的验证是照 README 抄一个最小 pom，然后 `mvn dependency:resolve`（**不是 `mvn validate`**，
  后者不解析 artifact，状态码全绿但依赖其实拿不到），两条错都靠它抓出来：
  漏 `<type>pom</type>` 报 `Could not find artifact ...:jar`，漏 `<version>` 报 version is missing；
  ③`dependencyManagement` 按 `groupId:artifactId:type` 匹配，管理条目是 `pom` 而使用方写 `jar`（或不写）
  就匹配不上，版本照样缺——这一条最容易想当然；
  ④这类"约定"要用脚本钉住而不是靠记：`./scripts/check-bom-coverage.sh` 随 `verify` 跑，
  删掉任意一条管理条目就报错（负向测过）。
- `asura-auto-configuration`：已整改完成（第三轮 4.6.175），`OtherAutoConfigurationTest`（8 条，`ApplicationContextRunner`）
  + `AutoConfigurationRegistrationTest`（4 条，真起上下文），可作为**自动配置**的参考样例：
  条件注解能证明"条件写对了"，证明不了"注册文件写对了"——后者要么读 `AutoConfiguration.imports`，
  要么用只有 `@EnableAutoConfiguration` 的空配置起一次上下文；自动配置类还要放在启动类扫描范围外，
  否则组件扫描会替它兜底，测试永远绿。
  **测试测不到的那一半是打包**：`mvn` 出来的 jar 要是 fat jar，类进 `BOOT-INF/classes/`，
  依赖方启动会 `Unable to read meta-data`。这条只能在 `mvn package` 之后拿 jar 当 `-cp` 跑探针验，
  所以 pom 里的 `<classifier>exec</classifier>` 是"没有测试守着"的约定，改 pom 要手动复验一次。
- `asura-configuration-processor`：已整改完成（第五轮 4.6.178），`PropertiesBindingTest`（4 条）+ `AsyncTaskConfigTest`（3 条）
  + `AsyncTaskPropertiesTest`（7 条）+ `ConfigurationMetadataTest`（4 条），全绿 1.9 秒，可作为**编译期产物**的参考样例：
  元数据没生成时编译和启动都不报错，只有读一眼 `META-INF/spring-configuration-metadata.json`
  才知道 processor 跑没跑——这类"静默失效"的东西必须有一条测试盯着。
- `asura-consul`：已整改完成，`AsuraConsulIT`（6 条集成，`AbstractConsulIntegrationTest` 起
  `hashicorp/consul:1.20`），可作为**配置中心**的参考样例：配置是否真从 Consul 来、
  改 KV 后是否真的热更新、服务是否真的注册到 catalog，三件事各有一条断言——本地默认值和
  "看起来刷新了"都骗得过纯单元测试。测试侧两个坑：`@DynamicPropertySource` 注入的属性对
  `spring.config.import` 不可见（须 `System.setProperty`）；`ConsulContainer` 不要追加
  `withConsulCommand`，默认已带 `agent -dev`。
- `asura-logstash`：已整改完成（第二轮 4.6.173），34 条单元（`LogstashEncoderTest` 3 + `LogstashControllerTest` 14 +
  `LogstashHealthIndicatorTest` 7 + `ApiExceptionHandlerTest` 8 + `AsuraLogstashApplicationTest` 2，
  行覆盖 116/116 = 100%、分支 51/52、方法 24/24、类 6/6）+ 5 条集成。可作**日志通道**的参考样例：编码格式用纯单元测（字段名对不对），
  "真发出去"用 `ServerSocket` 起个假 Logstash 收一行 JSON 来测——不必装 Logstash 容器。
  这类中间件地址配错时会静默失效（appender 报 `No destination was configured` 后完全不通，
  应用照常启动），只有端到端发一次才看得见。
- `asura-log`：已整改完成，53 条纯单元（167/167 行、68/68 分支、44/44 方法、9/9 类，全 100%）+ 9 条 `RequestMonitorIT`，可作为
  **指标与日志内容**的参考样例。关键点：①指标用 `SimpleMeterRegistry` 直接断言数值单位
  （602ms 必须是 0.602 秒，不是 602）；②"日志里到底写了什么"用 logback `ListAppender` 抓日志行来断言
  （状态码对不对、密码有没有出现），这两类问题错的时候接口一样返回 200，只看返回值永远测不出来；
  ③拦截器要覆盖"异步二次 `preHandle` 不重复计数"和"异常时 `response.getStatus()` 仍是 200 按 500 记"，
  以及 `finally` 里减活跃数——指标记录自己抛异常时也必须减；④`WebConfig.addInterceptors` 的注册结果
  没有公开读接口（`getInterceptors()` 是 protected），只能用 `ReflectionTestUtils` 读 `registrations`
  字段断言 `/**` 与 `/actuator/**`、`/error` 的排除，Spring 升级后失败优先怀疑框架改名。
  第五轮修的是**脱敏名单的 key 变体**与**上游 traceId 的输入校验**：名单里有 `password`，但真实 key
  可能是 `password[]`（`FormData` 默认形态）、`user.password`（Spring 嵌套属性）、`loginPwd`（带前缀驼峰），
  实测一次只盖住一个。教训是**安全名单要拿真实请求跑一遍再定**，编造一个"标准 key"去测等于自证清白；
  同理 `X-Trace-Id` 会被写进每一条日志，不能"非空就沿用"，要按字符集和长度过滤。
  这类"列举型防护"的测试写法：把每个变体都放**同一个 Map** 里一次断言，比一条测试一个变体更容易发现漏网。
- `asura-monitor`：已整改完成（第三轮 4.6.174），`ProdExposureIT`(3) + `DemoEndpointsIT`(7)，全在 `verify`
  阶段（本模块没有能脱离 Spring 测的东西）。可作**配置差异**的参考样例：同一份代码用
  `@SpringBootTest(properties = "spring.profiles.active=prod")` 起第二个上下文，
  直接断言"prod 下 `/actuator/env` 是 404、dev 下是 200"——这类"某个 profile 千万别开"的约定，
  靠 review 记不住，靠一条断言才守得住。
- `asura-admin`：已整改完成，`AdminServerSecurityIT`(5) + `AdminClientRegistrationIT`(6)，全在
  `verify` 阶段。可作**跨上下文联调**的参考样例：同一个 JVM 里用 `SpringApplicationBuilder`
  起两个上下文（监控端随机端口 + 被监控端指过去），再从一端的接口断言另一端的表现。
  这个模块的两种故障——被监控端拿错启动类跑（自己也是监控端）、被监控端被默认登录页挡住
  （注册 UP 但只有一个端点）——单上下文测试全都测不出来，只有两边都真起来才暴露。
- `asura-deploy`：已整改完成（第五轮 4.6.179），`DeployProfilesIT`(4)，全在 `verify` 阶段。可作**同一份代码跑多套
  profile** 的参考样例：一个测试里用 `SpringApplicationBuilder` 起独立上下文，断言接口回显的字段跟着变。
  不用 `@SpringBootTest` + `@ActiveProfiles` 是因为一个类只能配一个 profile。
  镜像与 K8s 清单不在 IT 里测——它们依赖 Docker daemon 和 registry，CI 上不一定有。
  **第五轮新增的教训**：前两条测试传的是 `--spring.profiles.active=dev|prd`，而容器里注入的是
  `-e PROFILE=prd`——后者要先经过 `application.properties` 里的 `${PROFILE:dev}` 占位符，
  命令行那条路直接写 `spring.profiles.active`，**完全绕开了占位符**。于是把占位符键名拼错
  （`${PROFILE_X:dev}`）所有测试依旧全绿，容器里却永远停在 `dev`。补两条走环境变量
  （`System.setProperty("PROFILE", ...)` 模拟），一条验真能切到 `prd`、一条验传了不存在的名字
  应用照起且 `env` 回落 `unknown`。改坏占位符后只有这两条会红——测试必须能红才算测到。
- `asura-i18n`：已整改完成（第四轮起 85 条单元 / 14 条集成），`MessageBundleTest`(5) + `LangParameterLocaleResolverTest`(17)
  + `I18nResponseHeaderFilterTest`(4) 单元，`I18nEndpointsIT`(14) 集成。可作**资源文件本身也要测**、
  **语言解析规则**与**响应头语义**的参考样例：
  properties 直接按 UTF-8 读出来断言 key 集合一致、不含问号——这三份文件坏掉的时候，
  接口照样返回 200，只是内容是 `??`，启动校验也是绿的；语言优先级用 `MockHttpServletRequest`
  覆盖参数/请求头/`q=0`/默认值，比起服务 curl 更准。
  第五轮补的是**响应头**：同一个 URL 会按 `Accept-Language` 返回不同语言，但改前只有 `Content-Type`——
  没有 `Vary: Accept-Language`、也没有 `Content-Language`，浏览器缓存 / `proxy_cache` / CDN 那一层
  会把中文响应发给英文客户端。这类缺陷只能在「中间有缓存」时出现，直连复现不了，所以断言必须写进 IT：
  200 和 404 两条出口都查这两个头（404 走 `@ExceptionHandler`，`postHandle` 不执行，只有 Filter 能覆盖）。
- `asura-netty`：已整改完成，61 条纯单元（行覆盖 191/193 = 98.97%、分支 44/44 = 100%，仅 `main` 未测）
  + 7 条集成（`NettyRoundTripIT` 19023 走应用内客户端、`NettyFramingIT` 19025 用裸 `Socket` 造粘包/拆包），
  可作为**用 `EmbeddedChannel` 测 Netty pipeline**、**用裸 `Socket` 测 TCP 帧边界** 与
  **连接生命周期（复用/重连/必关）** 的参考样例。关键点：①`EmbeddedChannel` 不能直接吃
  `ChannelInitializer`——要 `new EmbeddedChannel()` 后 `mock(SocketChannel.class)`，让 `pipeline()`
  返回真实 pipeline，再直接调 `initChannel`，否则 pipeline 里只剩 tail、断言拿到空列表；
  ②Netty 4.2 的 `checkException()` 返回 `void`（4.1 是泛型），用 `assertThatCode(channel::checkException)`；
  `readInbound()/readOutbound()` 是 `<T> T`，直接喂 `assertThat` 会撞重载歧义，先落成 `Object`；
  ③连接管理靠 mock `Channel` 钉语义：`Attribute.set` 是 void（用 `doAnswer`），`thenReturn(helper())`
  里再 stubbing 会 `UnfinishedStubbing`（用 `mock(ChannelFuture.class, invocation -> ...)`）；
  ④**回包后不关连接**是这个模块最容易复发的问题——临时连接的 `/netty/send` 靠调用方关、
  长连接保持，测试里"连发两条只有一次 connect"就是这条规则的守卫；
  ⑤应用启动测试必须用 `.run("--netty.server.port=...")` 而不是 `.properties(...)`，
  后者优先级低于 `application.yml`，会静默回落 8023 撞上本机实例；
  ⑥**`StringDecoder` 不是帧解码器**：粘包时 Jackson 只解析第一条、其余静默丢弃
  （`FAIL_ON_TRAILING_TOKENS` 默认 `false`），拆包时两段各记一条 warn 后消息消失，
  而 loopback 小报文几乎总是一包到、示例照样"能跑"。两端都要 `LineBasedFrameDecoder` + `LineEncoder`；
  ⑦这类行为**只能用裸 `Socket` 在真端口上复现**，应用内客户端一问一答、天然不会把两条消息挤进同一个 TCP 段；
  读侧要按字节累积再整体解码，逐字节 `(char)` 强转会劈开 UTF-8 多字节序列（"张三"变成 `å¼ ä¸`）。
- `asura-code-executor`：已整改完成（第四轮 1.4.0，第十一轮 4.6.136 补防御分支，第十二轮 4.6.168 修超时输出/类名解析/args），
  **109 条单元**（行覆盖 328/330 = 99.4%、分支 134/136、方法 72/72、类 13/13）
  + `ExecuteEndpointIT`(14) + `ExecuteDisabledIT`(2) 集成。
  4.6.136 把原来记成"要注入故障才走得到"的 18 行逐个分诊：**一半可达**，靠放开
  `capture`/`readLimited`/`toolPath`/`deleteQuietly`/`scrub`/`respond`/`declaredMediaType` 到包级，
  用桩 `Process`（waitFor 抛中断 / 立即返回 / 永不返回）和桩 `InputStream`（先吐一段再抛 / 卡 N 秒）打进去；
  死分支两处删掉（`getResult().isEmpty()`、`indexOf("\nProblem stacktrace")`）。
  剩 2 行 2 分支全是环境不可达：`main` 的 JRE 兜底会 `System.exit(1)`、`isJdkEnvironment()` 的 null 侧。
  第四轮补的是**"HTTP 200 + body code 400"这类自相矛盾**：同一个接口，缺 `javaCode` 是 HTTP 400（框架分支），
  源码为空却是 HTTP 200（controller 早退），前端按状态码分支会把失败当成功——现在 controller 返回
  `ResponseEntity`，body 的 `code` 直接当状态码，一条规矩取代两套。同一轮还发现错误体没写
  `Content-Type` 时会被 `Accept` 卡死（`Accept: application/xml` 打 404/405 是**空 body**、
  `Accept: text/html` 是 Whitelabel HTML 页），于是错误分支写死 `application/json`、
  **成功分支故意不写**（写了会跳过内容协商，客户端就永远拿不到 406）。第二轮：
  第二轮补的是**异常出口**：真端口实测缺 `javaCode`、`PUT`、非 multipart 打 `/upload`、multipart 没带 `file` 四种都是 `code=500`，现在分别落 400/405/400/400；
  坑在于 **`MaxUploadSizeExceededException` 继承 `MultipartException`**，413 的分支必须与 400 一起注册，否则上传超限会被报成「请求格式不对」。可作**必须真跑外部进程 + 开关关闭态**的参考样例：
  子进程那几条断言不能 mock——编译要真 `javac`、超时要真 `destroyForcibly`、截断要真过管道，mock 掉 `ProcessBuilder` 只能证明"调用了 start"；`Thread.currentThread().isAlive()` 和随后再打一次接口，才证明被杀的是子进程而不是 JVM。`ExecuteDisabledIT` 用默认配置断言`/code` 返回 **404**，这一条同时钉住了"开关真的生效"和"兜底异常处理器没把 `NoResourceFoundException` 吞成 500"——整改前这里正是 500。
  补测时发现的两个"看着能测其实测不了"的点，别再试第二次：①**进程内改 `java.io.tmpdir` 无效**——
  JDK 的 `TempFileHelper` 在初始化时就把 tmpdir 缓存了，改属性之后 `Files.createTempDirectory` 照样成功，
  所以"删临时目录时 `dir == null` 的早退分支"构造不出来（顺带说明：这类分支只能靠代码复核，别硬凑用例）；
  ②**"打断时刚好停在运行阶段"是竞态**，写出来就是本模块历史上那个负载敏感 flaky 的翻版，
  覆盖 4 行防御代码换来偶发红灯不划算。另一条值得保留的单测手法：`main` 里那个 JRE 兜底分支会执行
  `System.exit(1)`，不能测；能测的是另一半——用 `mockStatic(SpringApplication.class)` 钉住
  "探到 JDK 之后确实调了 `SpringApplication.run(主类, args)`"，然后断言传进去的参数和类都对。
- `asura-fastexcel`：已整改完成（第四轮 1.4.0，第十一轮 4.6.136 清零分支），**102 条纯单元**
  （行覆盖 500/502、分支 **158/158 = 100%**、方法 **100/100**、类 18/18）+ 18 条集成（`ExcelImportIT` 15 + `ExportIT` 3）。
  4.6.136 补的是 `FastFieldSetter` 的 Object target / 超 long 范围 / clearCache 后的重新赋值 / 构造器，
  以及 listener 里"VO 映射指向表头没声明的列"（断言按空处理，不是 NPE）；`initClassFields` 的两处死防御
  （`superClass != null`、`superFieldNames != null`）合并掉。剩 2 行是 `getFieldValue` 里
  `catch (IllegalAccessException)`——`setAccessible(true)` 之后不可能抛，但 `Field#get` 声明了检查异常，删不掉。
  第四轮补的是**错误信封本身发不出去**这类问题：处理器原来返回 `Map`，错误响应自己还要过一遍内容协商，
  实测 `Accept: application/xml` 打 405 是 405 + **空 body**、`Accept: text/html` 打未知路径是
  Boot 的 **Whitelabel HTML 页**、合法上传 + `Accept: application/xml` 直接 500；现在统一返回
  `ResponseEntity<byte[]>` + 显式 `application/json`（字节数组不参与协商），并新增 406 分支。
  同一轮还把"拿 JSON 打导入接口"的 400 改成 415（RFC 9110：请求体格式不被接受是 415，
  只有真是 multipart 但 body 解析不了才 400），并删掉了回显给调用方的英文原文
  `Current request is not a multipart request`。第三轮补的是**上传请求本身的错误语义**：
  真端口实测"非 multipart 调导入接口""multipart 里没带 file""PUT 打到 POST 接口"三种都是 500，
  现在分别落 400/400/405；注意 `MultipartException` 与 `MissingServletRequestPartException` 是两种异常，
  而 `MaxUploadSizeExceededException` 是 `MultipartException` 的子类，413 那条不能丢。第二轮补的是**"文件坏/格错"时的语义**：
  ①截断/损坏的 xlsx 原来落进兜底变 500「服务器内部错误」，现在 `ExcelAnalysisException` 单独接住 → 400；
  ②`Long.parseLong("1.0")` 抛的 `NumberFormatException` 被当成"给用户看的消息"原样回显
  （`For input string: "1.0"`），既不说哪一格又泄露 JDK 措辞——现在按 `BigDecimal` 解析，
  收 `1.0`/`1,000`、拒 `1.5`，报错带"第几行 [列头] 字段名 值"；③POI 的 `UnsupportedFileFormatException`
  也继承 `IllegalArgumentException`，按父类型回显会把英文 OOXML 内部消息端给用户，所以新增
  `ExcelImportException` 只让自家错误回显；④表头为空的列不再生成 `动态列[]` 明细，有数据时直接报列号。
  可作为**"文件进、文件出"端到端**的参考样例。关键点：
  ①宽表拆窄表的核心是监听器——"表头缺固定列整份拒掉"和"空单元格不生成明细"这两条必须单独钉住，
  前者漏了每行该字段都是空、用户以为导入成功，后者漏了每行挂一串 null 明细、行数翻几倍；
  ②监听器的 `AnalysisContext` 可以直接 `mock`，`ReadRowHolder` 用真实构造器 `new ReadRowHolder(rowIndex,
  RowTypeEnum.DATA, null, null)`，不必起 FastExcel；③行号要断言成"Excel 里看得见的行号"
  （`rowIndex + 1`），报"第 1 行"时用户看到的是表头；④导出要连响应头一起断言（xlsx 正式 MIME、
  `filename` 与 `filename*` 双写），并把产出读回来核对两个 sheet 的表头与行数——只断言 200 的话，
  导出一个空文件同样能过；⑤VO 的四张映射表（head→indexName、indexName→head、indexName→index、
  fieldName→indexName）要断言**互逆且值域对齐**，漏一行代码解析时那一列永远读到空字符串而接口照样 200。
  测试用的 xlsx 不当二进制夹具提交：`XlsxFixtures` 用 FastExcel 现场写字节流再上传、读回来也用同一个库，
  改一列只要改一行 `List.of(...)`；`ExcelImportIT` 用 `properties = "asura.fastexcel.max-rows=100"`
  起独立上下文，在不改主配置的前提下钉住"超限必须拒绝而不是静默截断"。
- `asura-basic`：已整改完成，61 条单元（行 179/179、分支 22/22、方法 76/76 全 100%，见 4.6.79；4.6.134 补浮点截断；
  4.6.150 补参数空值与 406） + `AuditAspectIT`(3) + `AspectOrderIT`(3) + `ValidationEndpointIT`(15) 集成。可作**"产出就是日志"**的参考样例：
  审计切面与 AOP 演示的价值全在日志里，接口返回 200 什么也证明不了（整改前四个切面都是 debug，
  请求照样 200，日志 0 条）。用 `OutputCaptureExtension` + `CapturedOutput` 直接断言
  "哪条日志先出现、谁在谁前面"，`@Order` 是否真的生效一目了然。
  第三轮语义审计（4.6.79）补的两条口径：**405/415 必须显式接**（不接就落 `Exception` 兜底成 500），
  以及 **`@Pointcut` 表达式要拿去 `AspectJProxyFactory` 解析一次**（写错的表达式不会编译失败，
  只会安静地不生效，接口照回 200）。
  `BeanValidatorTest` 则钉住分组语义的两个反直觉点：不传 groups 走 Default 组、
  只传自定义组时 Default 组的 `@NotNull` 会被整体跳过——这两条都是写实现时踩出来的，
  不写断言下次改代码还会踩。
  第七轮（4.6.150）补的三条口径：**`@RequestParam` 的 `required=true` 只保证参数 key 存在，
  `?tenantId=` 这种空串照样进方法**（改前三个参数全空也 200，等于一次跨租户、无月份的薪资计算）； 
  **controller 参数约束在 Framework 6.1+ 抛 `HandlerMethodValidationException`**，
  只接 `ConstraintViolationException` 会漏成 500；**406 处理器返回 `ApiResult` 仍是空 body**，
  因为写响应时又要按 `Accept` 协商一次，必须预渲染 `byte[]` + 显式 `Content-Type`。
  这三条的共同点是"加约束/加处理器看起来都对，但落地的响应是 500 或空"——所以每条都配一条真端口的 IT，
  用 curl 能复现、用单测也能钉住。
- `asura-guava`：已整改完成（1.3.0 + 第四轮 4.6.107 错误信封），29 条单元（行 121/121 = 100%，方法 34/34，类 8/8，分支 30/36）+ 6 条 IT（MockMvc + 真端口裸 `HttpClient`）。
  本轮的核心缺陷是"同一模块内两条限流链路对'被拒'给出相反答案"：`/limit/manual` 拿不到令牌时 `return "当前排队人数较多，请稍后再试！"`（HTTP 200），
  而 `/limit/annotated` 给 429；40 并发实测 38 个 200，网关和埋点全记成成功。IT 里原来还写着 `manualEndpointAlwaysReturns200`，
  把缺陷钉成了契约——**测试里出现"永远 200 / 永远不抛"这种断言名，往往就是缺陷本身**。
  另三处：advice 改 `extends ResponseEntityExceptionHandler` 收 404/405/415/406（原来落容器 `/error` 带整条 `trace`）；
  429 体从自定义 `{"code","message"}` 改成 problem+json；`StringHttpMessageConverter` 收窄成 `text/plain`
  （`Accept: application/xml` 原来得到 `200 + application/xml + 纯文本`），**收窄时不能加 `MediaType.ALL` 兜底**，
  `isCompatibleWith` 双向，通配会让 xml 也"兼容"。
  复现坑：限流器配了等待时间（500ms）且令牌再生周期恰好也是 500ms 时，**串行压测永远打不满**——必须并发打（20 并发约 4 个 200、16 个 429），
  否则"改完还是全 200"会被误判成修复失败。
  三处真问题：① 切面用 `((MethodSignature) joinPoint.getSignature()).getMethod()` 读注解，CGLIB 下没问题，
  但换成 JDK 动态代理（有接口，或 `proxyTargetClass=false`）拿到的就是**接口方法**，注解在实现类上读不到 →
  切面直接 `proceed()`、**静默不限流**；改为先 `AopUtils.getMostSpecificMethod(method, target.getClass())`。
  单测用"接口方法签名 + 实现类实例"精确复现这个形态，不需要真的造代理。② `RateLimitExceededException` 不带
  任何速率信息，handler 里 `Retry-After` 写死 `"1"`；0.5 个/秒的桶让调用方 1 秒后重试还是被拒。改成异常携带
  `retryAfterSeconds = ceil(1/permitsPerSecond)`（最少 1），handler 取它设头。③ `@GuavaLimiter` 参数没有任何校验，
  `permitsPerSecond = 0` 要等第一波流量走到 `RateLimiter.create(0)` 才抛 `IllegalArgumentException`，
  HTTP 层表现为 500，看着像服务有 bug。新增 `GuavaLimiterValidator`（`SmartInitializingSingleton`）在启动时扫
  所有 `@RestController`，`permitsPerSecond <= 0` / `timeout < 0` 直接让容器起不来并指出 `bean#method`。
  坑：`@Retention(RUNTIME)` 的注解在 JDK 代理上"看不见"这件事没有任何编译期或启动期信号，
  只能靠"方法解析到实现类"这一行代码；别把它当成 Spring 的自动行为。
- `asura-postgresql`：已整改完成（第七轮），117 条单元（行 251/251 = 100%，分支 73/73 = 100%）+ 29 条 IT
  （Testcontainers `postgres:18-alpine` + Flyway，真库不是内存库）。第三轮把 404/405/415 显式接住：
  本模块兜底里那条 `instanceof ErrorResponse && is4xxClientError()` 一直保住了状态码，但 `title`/`detail`
  是 Spring 的英文原话（`Not Found` / `No static resource no-such.`），与业务错误的 `{"title":"资源不存在"}`
  中英混排——**"状态码对"骗过了所有只断言状态码的测试**。现在三条各有一个中文 handler；
  新增 `HttpErrorShapeIT`（5 条，真起 Tomcat）断言 body 里的中文 title 与具体值；
  `scripts/check-exception-exits.sh` 同步加了第 4 条放行规则（兜底按 `ErrorResponse` 转发 4xx 不算缺口）。四处真问题：① `@Valid @RequestBody List<T>`
  **不校验元素**——Bean Validation 只校验 List 自身，里面的 `@NotBlank`/`@Size` 一个都不跑，
  空名称（空串不算 null）会静默入库，超长名称撞列宽变 500；改成 `List<@Valid T>` 后抛的是
  `HandlerMethodValidationException`（Spring 7 内建方法校验），与 `@RequestBody` 字段校验的
  `MethodArgumentNotValidException` 是两个不同入口。② 兜底 `@ExceptionHandler(Exception.class)`
  把 MVC 自己的 4xx 全洗成 500（405 方法不支持、404 静态资源、方法参数校验失败都中招），
  客户端看到"服务端故障"、监控里全是假告警；改为先判 `instanceof ErrorResponse && is4xxClientError()`
  按原状态码返回。③ `name like concat('%', #{keyword}, '%')` 没转义：搜索框输入一个 `%` 即全表，
  `_` 匹配任意单字符，都不会报错只会返回错结果；新增 `utils/LikePatterns.escape`（`\`→`\\`、
  `%`→`\%`、`_`→`\_`，反斜杠必须第一个换），XML 配 `escape '\\'`，IT 用"名字里真带 % 的公司"验证
  搜 `%` 只命中它。④ `X-Tenant-Id` 直接进 `tenant_id varchar(32)` 无人校验：超长撞列宽 500、
  带空格/引号能入库却永远匹配不到；`TenantFilter` 改为只放行 `[A-Za-z0-9_-]{1,32}`（先 trim），
  非法直接 400 problem+json 且不进业务链。另加 `DataIntegrityViolationException` → 400（列宽/非空/外键）、
  `asura.data.page-max-limit` 加 `@Min(1)` + `@Validated`（配 0 会让分页永远返回空且无报错）。
  坑：Spring 7 把 `HandlerMethodValidationException#getAllValidationResults()` 改成了
  `getParameterValidationResults()`，`ParameterValidationResult` 也从 `web.method.support` 移到
  `validation.method` 包——照 Spring 6 的写法直接编译失败。
  第七轮再修两处「能跑但语义错」：① 更新接口只留 `@Size(max)`，`PUT {"name":""}` 返回 200 把必填字段清成空串，
  创建时的 `@NotBlank` 被整条绕过；下游不是"一个字段变空"——行业统计凭空多一个 `"industry":""` 分组，
  两家都改空名后第二家撞 `uk_company_tenant_name` 报 409「同名记录已存在」，运维看到"重名"而非"被清空"。
  改法：`@Pattern(regexp="(?s).*\\S.*")`，对 null 放行（表示不改）、对空串与纯空白拒绝；
  测试要点是**三个输入一起钉**——`""`、`"   "`、`{"name":null}`，前两个 400、最后一个 200 且原名不变，
  只测 `""` 会漏掉"null 被 @NotBlank 误伤"这个反向回归。② jsonb 列没有 schema 约束，库里可能有
  `'"abc"'`/`'[1,2]'`/`'123'`，`AddressTypeHandler` 直接 `readValue` 抛 `MismatchedInputException` →
  整行 `ResultMapException` → **一页 10 条里混 1 条坏地址，整页 500**；改为解析失败按"没有地址"降级（warn 带截断后的原值），
  公司其余字段照常可读。IT 用 `JdbcTemplate` 直接 `update ... = '"abc"'::jsonb` 造脏，断言"同页另一家照常返回、
  坏的那家 address 为 null"——只测单条详情看不出"整页被拖垮"这个问题。
- `asura-flaw`：已整改完成（1.3.0），25 条单元（行 39/39 = 100%，分支 2/2 = 100%）+ 5 条 IT（Testcontainers mysql:8.4）。
  这是"反面教材"模块，基线 18 条、行 35/35 已经满，所以这轮不是补覆盖率，而是把"文档说了、代码没做"的地方补齐：
  README 第 4 节第 3 条写着"LIKE 通配符必须转义并显式写 ESCAPE"，实际代码是 `like concat('%', #{userId}, '%')`，
  用户输入一个 `%` 就能匹配全表。新增 `utils/LikePatterns`（只转义、不删除），service 层透传前过一遍，
  mapper 补 `escape '\\'`，并用 IT 钉住"搜 `%` 只命中真的含 `%` 的那行"。这正是本模块自身的论点——
  `#{}` 只保证值不进 SQL 结构，挡不住通配符的语义问题。
  另外三条：① 删掉空壳 `ExampleTableController`（`@RestController` + `@RequestMapping` 但零端点，
  README 里还得专门解释"它没有端点"，等于留了个假象）；② `ExampleTableServiceImpl` 里 `@Resource` 又注入了一份
  和父类 `baseMapper` 同样的 mapper，删掉字段直接用 `baseMapper`；③ 错例 `SQLInjectionUtils` 补两条证据——
  `replaceAll("||", "")` 是**空操作**（正则里两个空分支，匹配零宽空串），而同一函数里的 `&&` 却真能删掉；
  `null` 入参直接 NPE。README 第 1 节表格同步加了这两行。
  踩坑：`escape '\\'` 在 XML 里必须写两个反斜杠（MySQL 字符串字面量解析后才是单个转义符），写一个会让 MySQL
  把反斜杠和后面的引号配成转义序列、语法错误——这个错只有连真库才暴露，单测和 H2 都发现不了；
  另外 `@DisplayName` 里嵌半角双引号会在**编译期**断掉，引用一律用「」。
- `asura-completablefuture`：已整改完成（第四轮语义审计，1.4.0），41 条单元（行 167/167 = 100%，分支 40/40 = 100%）+ 6 条 IT。
  第四轮补的是"调用方写错"那半边：路径参数类型不对（`/api/products/abc`、20 位溢出）原来只有一句英文
  `Bad Request`，不说哪个参数；404/405 落到 Spring 默认响应。`AsyncExceptionHandler` 加了
  `MethodArgumentTypeMismatchException`（点名参数 + 收到的值 + 期望类型）与 404/405/415/406 四条，
  `IT` 里改为断 `code` 与"参数 id 需要 Long 类型"，并断言 `timestamp`/`path` 不出现。
  基线本来就 100%（25 条），这一轮的价值是顺着"取消语义"挖出三处真缺陷：① `anyOf` 只在 `await(winner)` 上等，
  超时取消的是那个没人跑的 winner，真正在跑的候选任务继续空转到自己结束——与类注释"超时立即 cancel"直接矛盾，
  改为等待失败时 `cancelAll(futures)`；② `serial` 写成 `supply(first).thenCompose(...)`，`cancel` 组合 future
  不会向上游传播，正在跑的那一段同样收不到中断，改为两段各自 `await`、第二段用剩余预算（顺带修掉"每段各算一份超时"
  导致总耗时翻倍）；③ `supply` 先判 `isCancelled()` 再 `runner.set(...)`，cancel 落在两步之间时 `whenComplete`
  拿不到线程引用、不补 `interrupt`，任务一路跑到底——把登记线程提到判取消之前。
  测试用"睡到被中断为止 + latch"确认中断真的打到了线程上，不用 `Thread.sleep` 断言时序；`serial` 那条还顺带把
  "总耗时 < 1.5s"钉住，防止超时预算退化成按段累计。
  另外补了失败出口：`AsyncExceptionHandler`（`@RestControllerAdvice`）把 `AsyncTimeoutException` 映成 504、
  `AsyncTaskException` 映成 502，响应体 `AsyncErrorResponse(code, message)`；此前这两类异常直接冒成 500，
  把下游故障算到聚合服务头上，调用方也没法按状态码决定重试还是降级。
- `asura-mybatis-plus-sharding-jdbc`：已整改完成（1.3.0 起；1.4.0 第四轮语义审计后 **111 条单元 + 33 条 IT**；
  第七轮横切审计后 **113 条单元 + 34 条 IT**；4.6.135 清掉最后 14 个分支缺口后 **126 条单元 + 34 条 IT**，
  行 414/414、分支 126/126、方法 142/142、类 27/27 全 100%），
  126 条单元（行 414/414 = 100%，方法 142/142 = 100%，类 27/27，分支 126/126）+ 34 条 IT
  （Testcontainers mysql:8.4，真实分片 + 真实 HTTP）。`WebApiTest` 16 条覆盖「缺 `userId`/`userId=abc`/坏 JSON/`PUT`
  都是 4xx 而不是 500」与 `size>200` 的 400；`ApiExceptionHandlerTest` 24 条覆盖各出口分支（含 415/406、
  分片键越界、金额溢出、绑定结果无字段错误时的兜底文案）；`HttpEnvelopeIT` 14 条是信封端到端口径；
  `ConcurrentOrderNoIT` 2 条钉「6 并发同单号只许 201/409，且重复写完之后再发必须 409」。
  这一轮的意义不在补数量，而在把"必须有真库才能走"的两条路径搬进单测：`PhysicalDataSourceRegistry` 原来
  只在 `*IT` 里走过"建池成功 → 建表成功"，单测覆盖停在补偿分支。做法是把建池动作与建表动作都提成参数
  （`create(properties, poolFactory, schemaInitializer)`，公开的 `create(properties)` 传默认实现），单测塞 mock 池子 +
  空建表实现就能断言"两个池都建了、都执行过 schema、没有多余 close"，再塞一个抛异常的建表实现断言
  "半成品池子全关掉"；真连库仍由 `*IT` 负责。`build()` 因此从 private 放宽到 package-private。
  同时补了 `Order.create` 的 null 入参、`PageResult` 的 `size < 1`、`countRows` 的表名注入拒绝、空物理库配置。
  三条真问题：① `initSchema` 只 catch `SQLException`，而 `ScriptUtils` 把执行期错误包成 `ScriptException`（RuntimeException），
  建表 SQL 写错时启动日志丢掉"哪个物理库"的上下文 → 两种都 catch；② `countRows` 把 `table` 裸拼进 SQL，
  调用方目前只传常量但方法本身是 public → 加标识符白名单（表名注入）；③ `ShardingProperties.databaseName`
  是从 `asura-shardingsphere` 抄过来的死开关——那边装配时拿它替换规则文件里的 `databaseName`，这边没抄替换逻辑，
  主代码从没读过 → 直接删属性（含 `application.yaml` 那一行），逻辑库名只在 `sharding-rules.yaml` 里写。
  两条把构建挂死的坑（都是本轮实测）：Druid `maxWait=-1` + `breakAfterAcquireFailure=false`，单测里让它连死端口会
  **无限重试并挂住**（不是超时失败），要么 `initialSize=0` 且 `minIdle=0`，要么用不存在的驱动名让它立即抛；
  `ScriptUtils` 靠 `getMoreResults()`/`getUpdateCount()` 判断结果集，mock 的 `int` 默认 0（≠ -1），不打桩就死循环。
  另外 `timeout 900 mvn ...` 在 macOS 上直接 EXIT=127（没有 GNU coreutils），别用它兜底。
- `asura-mybatis-plus-druid-dynamic-datasource`：已整改完成（第四轮 4.6.99 错误信封），89 条单元（行 364/364 = 100%，分支 79/80，方法 127/127，类 37/37）+ 22 条 IT（真 MySQL 8.4，多租户多库）。
  本轮两处真缺陷：① `TenantAdminService.list()` 逐个租户查人数，任一库连不上就整张运维列表 500——而这张列表的用途正是
  "看哪个租户坏了"；改成逐租户兜异常，该行 `userCount` 退化成 -1（与 `PoolSnapshot.unavailable()` 同约定）+ WARN，池指标照常返回。
  ② `TenantFilter.shouldNotFilter` 用裸 `path.startsWith("/druid")` / `("/actuator")`，`/druidx`、`/actuator-admin` 这类业务路由
  会被一起放过；被跳过的路径不做租户解析 → `TenantContext` 为空 → 查询静默落 primary 库。改成按路径段匹配
  （`equals(prefix) || startsWith(prefix + "/")`），并在测试里枚举 `/druid`、`/actuator` 精确路径与两个"只是前缀相似"的路径。
  覆盖率的两个小坑：给 `request.getRequestURI()` 加 `if (path == null) return false` 会凭空多出 1 行 + 2 个分支
  （servlet 契约保证非 null），去掉才对得上 100%；路径判断写成 `List.stream().anyMatch(...)` 时，只测 `/druid/index.html`
  测不到 `equals(prefix)` 那条分支，必须同时喂 `/druid` 和 `/actuator` 两个精确值。
  基线 68 条、行 277/277、分支 53/56：缺的 3 条分支一处是 `SELECT COUNT(*)` 后那句永远不成立的 `existing != null`，
  另两处是 `TenantRegistry.unwrap` / `closeQuietly` 里"数据源没被 ItemDataSource 包过"的兜底。
  补测时确认了 dynamic-datasource 4.6.0 的 `addDataSource` 是原样放进 map、由 creator 负责包 `ItemDataSource`，
  所以单测里要手工 `new ItemDataSource(...)` 才能覆盖"池指标穿透到真 Druid"这条主路径。
  三处真缺陷：① `TenantSchema` 的"先 COUNT 再插种子"在双实例冷启动下会撞 `uk_t_user_username`，
  异常从 `ApplicationRunner` 冒出去导致**启动失败**；改成逐条 INSERT 容忍唯一键。② `register` 的 `exists` 与 `addDataSource`
  是 check-then-act，并发开同名租户会互相覆盖池子、回滚还会摘掉别人刚注册的库；改成 `synchronized` 并注明多进程仍需外部锁。
  ③ `TenantAdminService.register` 开库成功后统计失败会留下"接口 500 但库里有租户"的半成品；现在回滚并 `addSuppressed`。
  踩坑：`SQLIntegrityConstraintViolationException(23000)` 在数据源没有产品名时被翻成 `DataIntegrityViolationException`，
  mock 里要把 `DatabaseMetaData.getDatabaseProductName()` 设成 `MySQL` 并给 vendorCode 1062，才会翻成 `DuplicateKeyException`。
- `asura-mybatis-plus-druid-multi-datasource`：已整改完成（第三轮，1.4.0，2026-12-21；第八轮补幂等建表与列宽校验，1.6.0，2026-12-22），123 条单元
  （行 481/481 = 100%，分支 108/108 = 100%，方法 184/184）+ 35 条 IT（三个真 MySQL 8.4 容器）。
  **第八轮（重启清库 + 列宽精度）**：真机 8109 + 临时 MySQL 8.4 探针实测出两处"能跑但会丢数据/会误报故障"的缺陷。
  ①建单成功、`orderCount` 从 0 变 1，重启应用后订单只剩种子单、计数回 0——三份 `db/*.sql` 写死 `DROP TABLE IF EXISTS`
  且 `DataSourceInitializer` 作为 `ApplicationRunner` 每次启动都跑。改法：脚本改幂等（`CREATE TABLE IF NOT EXISTS` +
  `INSERT IGNORE`），DROP 收进 `asura.datasource.reset-on-startup`（默认 false，IT 显式 true）；
  `t_order_item` 补 `uk_t_order_item_order_product`，否则种子每次多插一遍（2 行变 4 行）。
  ②`orderNo` 65 字符、`productName` 129 字符、`price` 超 `DECIMAL(12,2)`、合计超精度，实测全部 **500**（MySQL 的
  Data too long / Out of range 冒到兜底），现由 `@Size` / `@Digits` 在 DTO 层拦成 400，领域层 `Order` / `OrderItem` 同口径兜底。
  断言点：`DataSourceInitializerIT.keepsExistingDataByDefault`（插一行 → 不清库重跑 → 行还在）、
  `DataSourceInitializerIT.isIdempotent`（跑两遍订单行仍是 2）、`OrderApiIT.rejectsValuesWiderThanColumns`（四类输入全 400 且不含「服务内部错误」）。
  **第七轮（唯一键归一化）**：`" SO-1 "` 与 `"SO-1"` 在 MySQL 眼里是两个单号，同一张单能下两遍、
  `orderCount` +2，`uk_t_order_order_no` 全程不报错——归一化放进 `CreateOrderCommand` 紧凑构造器
  （`orderNo = orderNo.trim()` 后回写），断言点选 `OrderPlacementIT.whitespaceCannotBypassOrderNoUniqueness`
  （第二次必须 409 且用户订单数不变，即补偿也没被触发）。
  **第三轮（异常出口）**：真端口 8109 + 真 MySQL 8.4 探针实测——`GET /api/nope` 与
  `POST /api/orders` 带 `text/plain` 都返回 **500「服务内部错误」**（`NoResourceFoundException` /
  `HttpMediaTypeNotSupportedException` 同属 `ServletException`，落进 `Exception` 兜底）；另外所有
  `ProblemDetail` 的 `title` 是框架填的英文 reason phrase（`Not Found` / `Method Not Allowed`），
  与中文 `detail` 混排。现补 404/415 两条出口、405 的 detail 点名方法与支持列表，并把 title 统一按状态码
  走中文映射（未列举的 4xx 回落「请求失败」、5xx 回落「服务内部错误」）。IT 侧给 `HttpApi` 加了
  `exchange(method, path, contentType, body)`，否则 405/415 根本伸不进去。
  第一轮把覆盖从 92.65% 补到 100%，并在补 null 入参时逼出三个真缺陷（`Order.create` 实参先于校验求值、补偿覆盖原始异常、唯一索引冲突没翻成 409）。
  本轮基线也是全满（107 条、行 430/430、分支 80/80），增量全部来自语义审计：
  ①**切面 order 抢了 `ExposeInvocationInterceptor` 的位置（已修）**：`DataSourceAspect` 用 `Ordered.HIGHEST_PRECEDENCE`，
  与 Spring 占用的 `+1` 重合。本模块因为注解靠反射取、不绑 advice 形参，侥幸没炸，但同一仓库里另一个模块就是这么炸的；
  改成 `HIGHEST_PRECEDENCE + 10`，并加断言把"必须大于 HIGHEST_PRECEDENCE、远小于 LOWEST_PRECEDENCE"钉住。
  ②**Saga 补偿把"没命中行"当成成功（真实缺陷，已修）**：`decrementOrderCount` 是 `void`，`update ... where id = ?` 影响 0 行时静默返回，
  用户行在"加计数"和"补偿"之间被删掉就出现账不平却无人知晓。现在返回 `boolean`，`compensate()` 在 `false` 时 WARN；
  与"补偿抛异常"（挂 suppressed）分开处理。③**自调用让 `@UseDataSource` 静默失效（已修）**：`cancel()` 里 `this.require(id)`
  不过代理，能跑对全靠外层注解；抽私有 `loadOrThrow()` 把"内层不切库"写成显式约定。
- `asura-mybatis-plus`：已整改完成（第二轮，1.3.0），126 条单元（行 454/454 = 100%，分支 92/92 = 100%，方法 200/200）+ 14 条 IT（真 MySQL 容器）。
  第一轮已把覆盖从 21.51% 补到 100%，本轮基线也是全满（119 条、行 437/437、分支 88/88），所以增量全部来自语义审计：
  ①**审计写失败连坐业务（真实缺陷，已修）**：拦截点在 `proceed()` 之后，`t_audit_log` 不可写时异常继续上抛，
  事务内整体回滚、事务外"数据已写成功却返回 500"；现在 `catch + log.error` 跳过留痕，并补"审计 insert 抛异常、业务仍返回"的单测。
  ②**`sql_text` 按 char 硬截断会切断代理对（真实缺陷，已修）**：切在 emoji 中间落 `utf8mb4` 报 `Incorrect string value`，
  与 ①叠加就是"业务成功、整笔回滚"；改为按 `Character.isHighSurrogate` 退一格，用例用 999 个 ASCII + 一个表情钉住边界。
  ③**`LIKE` 关键字不转义（真实缺陷，已修）**：搜 `100%` 退化成匹配全表，`total` 也跟着变成全表行数；`escapeLike` 先转反斜杠再转 `%`/`_`。
  ④**更新成功但回读为空会变 500（已修）**：两次查询之间被物理删掉时，原来的 `orElseThrow()` 抛 `NoSuchElementException`，
  现在更新路径转 409、插入路径抛 `IllegalStateException`。⑤`UserConverter` 把库里的未知 `status` 包成带 id 的异常
  （原来只有裸的 `No enum constant`，`NULL` 直接 NPE）。⑥`RECORDING` 的"保存/恢复外层值"是死分支：`shouldAudit`
  已经保证进 `record()` 时标记必为空，恢复分支永远走不到，留着只会让覆盖率停在 99%——改回 `remove()` 并把不变量写进注释。
- `asura-schedule`：已整改完成（第五轮 1.4.0 + 4.6.141），104 条单元（行 404/404、分支 133/133、方法 109/109、类 26/26 全部 100%）+ 18 条 IT（真 MySQL 容器）。暂停后 `nextFireTime` 为 `null` 是契约的一部分；`handleExceptionInternal` 兜住 400 缺参与 5xx，`titleOf` 不写不可达分支。cron 的时区从 `schedule.settlement.zone` 读（缺省 `Asia/Shanghai`），不跟 JVM 默认时区走。
  第四轮前半补语义层：`max-retry=0` 静默停摆、执行记录缺成功/失败数、配置无启动校验；
  后半补错误出口：业务异常是中文 `ProblemDetail`，框架 404/405/406/400 却由 Boot 自带处理给出英文
  `Not Found` / `Bad Request`（detail 还带 `No static resource api/nope.`），枚举取值不合法只回
  `Failed to convert 'status' with value: 'bogus'`、不说合法取值。
  基线 64 条、行 284/284、分支 72/74（只差 `BatchResult` 里两个参数的负值校验），补完即满。
  但覆盖率满不等于没问题：这个模块的真缺陷全在"注册任务"这一步，而且只在多副本部署时才会现形：
  ① `ensureRegistered` 是"`checkExists` 再 `addJob`"，两步不原子。两个节点同时冷启动时都看到"不存在"，
  后到的那个 `addJob` 抛 `ObjectAlreadyExistsException`（`SchedulerException` 子类）→ 被包成 `IllegalStateException`
  → `ApplicationRunner` 里抛出 → **节点启动失败**。滚动重启最容易撞上，单机复现不了。现在把它当成"别的实例注册过"按成功处理，
  `scheduleJob` 同理；
  ② 触发器"存在就跳过"意味着改 `schedule.settlement.cron` 再重启**不生效**，库里旧触发器一直按老节律跑，只能手工删。
  改成比较 `CronTrigger.getCronExpression()`，不一致就 `rescheduleJob`；一致时不动（每次都重排会把下次触发时间往后推）；
  非 `CronTrigger` 不碰（可能是别的组件换过实现）；
  ③ `JobExecutionRecorder.maxConcurrent()` 是全局计数器，注释却写着"同一 JobKey 的最大并发数"。第二个任务上线后两个任务各跑一次
  就会变成 2，`@DisallowConcurrentExecution` 的哨兵变成误报。改成 `onStart(jobName)` / `maxConcurrent(jobName)`，按任务分开算。
  测试侧新增：注册竞态（addJob / scheduleJob 各一条）、cron 变更重排 / 未变不动 / 非 CronTrigger 不碰三条、并发峰值按任务区分两条，
  以及 `BatchResult` 三个参数的负值校验（原来只测了第一个）。
  第三轮（行/分支已满，只做语义审计）修四处"能跑但规则错"：
  ① `settleOne` 只 catch 自家 `SettlementException`，下游超时/连接重置/`DataAccessException` 这类别的 `RuntimeException`
  会穿透 `processBatch`，一条记录就让整批剩余数据都不处理——与类注释"逐条兜异常"相反。改为兜到 `RuntimeException` 逐条记 `FAILED`；
  ② 失败状态本身落库失败（库挂了）时原来会二次抛出、打断整批。改为记日志跳过该条，记录保持原状态等下次触发重新捞起；
  ③ `auto-register=false` 只跳过"挂触发器"，JDBC JobStore 里残留的旧 cron 触发器重启后照跑，日志还写着"手动触发模式"。
  改为 `unscheduleJob` 并 warn——配置即真相；
  ④ 任务在、只是没挂触发器时 `pause/resume` 回 404「任务不存在」，运维会以为任务被删。拆出 `JobNotScheduledException` → 409 `任务未挂 cron 触发器`。
  另修两处小口径：`processBatch(负数)` 不再把 `Stream.limit` 的实现细节漏成 500；孤立 `onFinish`（缺配对 `onStart`）不再把并发计数减成 -1
  （那个负数会被 `clear()` 存成"并发峰值"，哨兵永久误报）。
  测试侧新增：非业务异常逐条失败不打断整批、失败状态落库失败只跳过该条、单轮条数为负、`auto-register=false` 摘残留触发器、
  任务在但没挂触发器时 409、孤立 `onFinish` 计数不为负、`JobNotScheduledException` → 409 `ProblemDetail`。
- `asura-statemachine`：已整改完成（第二轮 + 语义深化 1.3.0；第六轮 4.6.126 语义审计后 **73 条单元 + 14 条 IT**，
  行 307/307、分支 58/58、方法 97/97、类 20/20 全部 100%）。第六轮的缺陷不在覆盖率而在"等价值被判不等"：
  `" SM-001 "` 与 `"SM-001"` 各占一个索引键，客户端多打一个空格就下两单——`@NotBlank` 只管"值本身合不合法"，
  没有一条注解管"两次输入是否等价"。修法是在 service 入口 `normalise`（trim，全空白转 null）再判空再当键用；
  同时覆写 `handleExceptionInternal` 把 404/405/415/406 四条框架出口翻中文（本模块是 `framework-titles-baseline.txt`
  留到最后的一家），打开 `fail-on-unknown-properties` 让 `orderId`/拼错字段名显式 400 而不是静默丢弃。
  基线 46 条、行 203/205、分支 19/20，缺口只在 `main` 与 `allowedEvents` 里 `getSource() != null` 那条不可达分支。
  覆盖面本来已经不缺，这一轮的价值在并发：
  ① `DefaultStateMachineService` 按 machineId 缓存实例，两个请求拿到的是同一个 `StateMachine` 对象，`sendEvent` 没有串行化——
  8 线程同时 `PAY` 会**全部返回 200**，同一笔支付被记两次。`OrderStateMachineService` 现在用固定 64 个分段锁把
  "acquire → restore → sendEvent → persist"整段串起来；不用 `Map<orderId, Lock>` 是因为"没人排队才敢删条目"存在经典竞态，
  删早了会让两个线程各拿一把锁同时进入；
  ② `create` 是"先 `findByOrderNo` 再 `save`"，并发下两个请求都能查到"不存在"，落两张同号订单。仓储新增
  `saveIfOrderNoAbsent`（`putIfAbsent` 占位，对应真实库的唯一索引），并引入 `orderNo → orderId` 索引，顺带把 O(n) 全表扫变 O(1)；
  ③ `updateStatus` 原来是 `findById().map(o -> save(o.withStatus(...)))`——读整行写整行，并发期间别人改的 `remark` 会被写回旧值。
  改成 `storage.computeIfPresent`，只动状态与 `updatedAt`；
  ④ `allowedEvents` 用两处三元 + `!= null` 判断表达"转移可能没有源状态、也可能没有 trigger"，其中源状态那半边在当前转移表下不可达。
  换成 `Optional.ofNullable(getSource()).map(State::getId).filter(status::equals).isPresent()` 后语义更直白，分支也不再有死的那条。
  测试侧新增并发用例（8 线程同发 `PAY` 只准成功 1 次、8 线程同订单号只准落 1 单、仓储层 16 线程抢同一订单号只成功 1 次），
  以及 `findByOrderNo` 必须返回最新状态（防止索引留下过期快照）。
  第三轮再往下挖一层，覆盖已经 100% 之后补的是"语义与多实例"，三处：
  ⑤ **`persist` 只写目标状态会状态回退**。`updateStatus` 保证的只是"不覆盖其它字段"，不是"这次基于的状态没变过"：
  多实例下 A、B 都 restore 到 `CREATED`，A 付完款写 `PAID`，B 随后把 `CREATED→CANCELLED` 落地，已付款订单被打回 `CANCELLED`。
  restore 现在把读到的状态放进 `ExtendedState`，`persist` 取出做条件更新（新增 `updateStatusIfMatches`，等价
  `UPDATE ... WHERE status=?`），对不上抛 `StaleOrderStatusException`（409），不再静默覆盖；
  ⑥ **已付款订单不该有 `CANCEL` 出口**。"取消"和"退款"都通向终态，两条路并存时下游拿到 `CANCELLED` 分不清钱要不要退，
  删掉 `PAID→CANCELLED`，只保留 `CREATED→CANCELLED` 与 `PAID→REFUNDED`；
  ⑦ `create(orderNo=null)` 会在 `ConcurrentHashMap.putIfAbsent` 处 NPE（HTTP 层有 `@NotBlank`，public API 没有），服务端补空值校验。
- `asura-http-client`：已整改完成（第三轮，1.3.0），62 条单元（行 184/184 = 100%，分支 52/52 = 100%）
  + `HttpClientIT`(6) + `EndpointSafetyIT`(5)。
  基线 38 条、行 163/166、分支 33/40，缺口全在 DCL 的内层判空（单线程不可达）、`main`、以及几处判空分支。
  这一轮的重点是"配置错不报错、只在运行时表现异常"，靠真发请求验证，顺带挖出四个真缺陷：
  ① `RestTemplateConfig` 只有 `new RestTemplateBuilder().build()`，读超时"无限等"——下游半死不活时线程池被挂满且日志空白。
  现在连接 3s/读 10s，并抽出 `build(connect, read)` 让测试用 300ms 去撞一个延迟 2s 的桩；
  ② `ResourceService.read` 用 `readNBytes(1 MiB)`，超限文件被**静默截断**（HTTP 200 + 看起来完整的内容）。改为多读 1 字节判超限，超了 400；
  ③ 路径越界只按字面路径判，`root/link -> /etc/passwd` 这类软链接能直接读出根目录外的文件。补 `toRealPath()` 校验，
  并用 `NOFOLLOW_LINKS` 判存在性（跟随式 `exists` 会把成环/失效链接吞成 `false`）；
  ④ `OkHttpClientUtil` 用的是没加 `volatile` 的双重检查锁——JMM 下会漏出半构造的 `OkHttpClient`。改成 `synchronized` 方法，
  顺带把不可达的内层判空分支消掉；`requireSingleX509TrustManager` 抽成独立方法，用坏输入直接测那条防御分支。
  另外 `TemplateController` 的 `@RequestMapping` 不限方法（`DELETE` 也返回 200），改成 `@GetMapping` / `@PostMapping` 后 405。
  第三轮挖的是"输入就能打穿"的两处：① `/resource/loader?location=...` 把 location 原样交给 `ResourceLoader`，而它对前缀
  全认——`file:/etc/passwd` 一个请求就绕开了 `/resource/file` 的根目录牢笼，`http://169.254.169.254/...` 则是标准 SSRF；
  改为协议白名单（裸路径/`classpath:` 走 classloader，`file:` 剥前缀后复用同一套越界 + 软链接检查，其它 400）。
  ② `/okhttp/post/test/three` 用 `is.transferTo(buffer)` 把请求体全量堆进内存，multipart 有 `max-request-size` 兜着，
  裸流什么都没有——2 GB 的 POST 就能吃穿堆；改为 `readNBytes(上限+1)` 判超限，超了 413。
  测试侧的教训：**`InputStream` 参数在 standalone MockMvc 里绑不进去**，413 是否真的落到 HTTP 上只能在真容器里断言，
  所以新增 `EndpointSafetyIT`（`RANDOM_PORT` + `asura.http.enabled=false`，顺带验证附加端口能关）。
  测试侧新增 `HttpClientIT`（WireMock standalone，无传递依赖、不需要 Docker）：HTTP GET、自签 HTTPS（并用默认客户端反向断言必然失败，
  否则桩服务没走握手的假绿）、OkHttp/RestTemplate 读超时真掐断、4xx 映射。根 POM 的 dependencyManagement 加了 `wiremock-standalone`。
  顺手修掉 `OkHttpClientUtilTest` 里 `assertEquals(100, count + 100)` 这种恒等式断言，改成反射读连接池私有字段。
- `asura-common`：已整改完成（第三轮 4.6.176），45 条单元（行 91/91 = 100%，分支 38/38 = 100%，方法 24/24，类 4/4）。
  第三轮两处：①`parse` / `parseInstant` 绕过自家的 `isValid` 直接 `Ulid.from`——含 `I/L/O/U` 的 26 位串
  `isValid` 判非法、`parse` 却给出**公元 3120 年**（`Ulid.from` 对这种输入不抛异常），三个解析入口统一走 `requireValid`；
  ②`generate` 越界只抛第三方的 `Invalid time value`，既没说边界、也没带实际值，包装成带范围与原始 cause 的消息。
  下面是第二轮记录。
  基线 28 条、行 77/78、分支 27/30，三个缺口都是"输入形状"（空列表、列表里的 `null` 行、零件号为 `null` 的明细），
  补完就满了。真正的收获是这一轮逼出来的**三个真缺陷**：
  ① `UuidV7Utils.generate()` 每次 `new` 一个 `TimeBasedEpochGenerator`——单调递增靠实例内的
  `_lastTimestamp`/`_lastEntropy`，实例一换序号就退回随机，实测 2000 次连续生成 **1010 次相邻倒序**，
  "UUID v7 生成即有序、适合做主键"有一半是假的。改成 `private static final` 复用（生成器内部自带锁）；
  ② `parseTimestamp` 只在 javadoc 里要求"必须是 v7"，代码静默把 v4 的前 48 位当时间戳，实测解析出
  `218215636768815`（约公元 8885 年）。现在先 `isVersion7` 校验，不符合抛 `IllegalArgumentException`；
  ③ 同一包里两个"这串合法吗"口径相反：`UlidGenerator.isValid(null)` 返回 `false`，而
  `UuidV7Utils.isValidV7String(null)` 漏出 NPE（`UUID.fromString` 抛 NPE，原代码只 catch `IllegalArgumentException`）。
  现在都返回 `false`；`isVersion7(UUID)` 是"已解析对象"的口径，`null` 改用 `requireNonNull(uuid, "uuid")`。
  另外把 ULID 正则改成 `CASE_INSENSITIVE`：Crockford Base32 解码大小写等价、`Ulid.from` 也收小写，
  只认大写会让 `parse(小写)` 能跑而 `isValid(小写)` 说非法，别的系统吐小写 ULID 时合法数据被判成脏数据。
  `consecutiveIdsAreMonotonic`（2000 次严格递增且不重复）与 `parseTimestampRejectsNonV7` 是回归用例。
  下游 `asura-fastexcel` / `asura-log` / `asura-restful` 全量复测通过（84 条）。
- `asura-redisson-interface`：已整改完成（第五轮 4.6.180，第二轮起 1.3.0），22 条单元（行 14/14 = 100%，分支 16/16 = 100%）。
  三个源文件里两个是 record，覆盖本来就 88.9%，缺的是 `HelloReply` 从未被构造。所以这一轮不是补行覆盖，
  而是补**"契约能不能跨进程活下来"**：`DtoJsonTest` 用与服务端 `RedissonConfig` 完全相同的 mapper 设置
  跑 JSON 往返，把 `Instant` 的坑两侧都钉住——正确设置下输出 ISO-8601 字符串且往返相等；
  裸 `ObjectMapper` 则直接抛 `InvalidDefinitionException`（顺手修了两处注释：实际是**序列化阶段**就抛，
  不是"写成浮点秒数等反序列化失败"）。另外钉住"非法入参从 JSON 反序列化时同样被拒"——
  校验写在 record 紧凑构造器里，两端跑同一份判断，手写报文塞不进 `repeat=100000`。
  `HelloServiceContractTest` 守形状：必须是接口、不能有 default/static 方法（它们在客户端本地执行，
  调用方以为通了其实一次网络都没走）、方法签名固定、不声明 checked 异常、DTO 无 setter 且字段类型在白名单内。
  为跑 codec 往返，pom 里加了 **test scope** 的 `redisson-spring-boot-starter`（与asura-redisson 同版本，
  由根 POM 管理），不影响"调用方只依赖接口"这一点。
  **第五轮补的是"校验不对称"**：`repeat` 有 1~10 的上限（防 CPU），`name` 却完全没有——实测
  `new HelloRequest("x".repeat(1_000_000), 10)` 通过，而这个 DTO 要进 Redis 队列再回显到 `HelloReply.text`，
  一次请求就能搞出 10MB 响应；带 `\n`/NUL 的 name 也通过，服务端打日志就是两行。
  现在长度上限 64、拒绝 `Character.isISOControl`，且**长度在 `strip` 之后量**（顺序错了 "64 字 + 首尾空格" 会被误判超长）。
  这类"同一类风险只防了一半"的缺陷，只有把每个参数都当外部输入试一遍才看得见——`repeat` 的测试一直是绿的。
- `asura-test`：已整改完成（第二轮，1.3.0；第四轮补 IT，4.6.137），20 条单元（`Wait`/`ContainerSupport` 均 100%）
  + `ContainerBaseStartupIT` 9 条（11 个基类逐个真起，约 100 秒）。覆盖率**必须说口径**：
  只跑单元是行 8.9%（分子只有 `Wait`+`ContainerSupport`，分母是 11 个基类的静态启动块），
  单元+IT 是行 74.8%、类 14/14，剩下 65 行全在"容器起不来"的软失败侧。
  所以这一轮做的不是"刷行覆盖"，而是把**唯一值得单测的两段逻辑抽出来**：
  11 份重复的 `try/catch(RuntimeException) → null + error 日志` 与 11 份
  `容器 == null ? 本地地址 : 容器地址` 合并成 `ContainerSupport.tryStart/trySupply/valueOr`，
  然后给这三者写 8 条单测（含"工厂返回 null 也要兜底""容器缺失时连 lambda 都不调，否则 `REDIS.getHost()` 立刻 NPE"）。
  契约测试同时加了两条源码级检查：容器启动必须走 `ContainerSupport`、基类里不许再出现裸 catch 与手写三元回落，
  以及不许注册 Boot 4 已改名的 `spring.data.mongodb` 前缀（写了不报错，只是静默连默认地址）。
  另外补了一条 `ContainerBaseStartupIT`：软失败语义的副作用是"真失败也返回 null"，那时所有继承方 IT 只会跳过、
  构建依旧全绿——这条 IT 真起 redis 与 rabbit，断言容器非 null 且端口有映射，专门防这种静默退化。
- `asura-rabbitmq`：已整改完成（第三轮，1.4.0，2026-12-21；第八轮补配置下界与发布失败回滚，1.6.0，2026-12-22），
  82 条单元（行覆盖 207/207 = 100%，分支 48/48 = 100%，方法 85/85 = 100%）+ 4 个 IT 共 7 条。
  **第八轮（配置下界 + 发布失败回滚 + 空白广播）**：真机 8095 + 临时 `rabbitmq:4-management` 探针实测四处语义错。
  ①`--asura.rabbit.publish-timeout=0s` 时 broker 完全健康，下单与广播却全 503「等待 broker 确认超时」——
  `getFuture().get(0, MILLISECONDS)` 在发出前就抛 `TimeoutException`；现在 `AsuraRabbitProperties` 紧凑构造器
  要求 > 0，实测配 0 直接 `APPLICATION FAILED TO START`，原因里带当前值与后果。
  ②`POST /api/orders` 在 broker 不可用时 503，但订单已 `orders.put` 进内存、客户端又拿不到 id → 永远停在 CREATED
  的孤儿单，重试再造一张；现在 `catch` 里先 `remove(id)` 再抛（实测停 broker 后日志出现「订单发送失败，已回滚」）。
  ③`POST /api/notices?message=`（空串）与 `%20%20`（空白）都曾 202，空消息被 fanout 投进两个队列；现在 400。
  ④`markStockConfirmed/markStockFailed` 命中不到订单时静默、监听器照打「已确认」，日志与事实相反；改成返回
  `boolean` + 未命中 WARN。断言点：`AsuraRabbitPropertiesTest.rejectsNonPositiveTimeout`（含 0/负数/null 三路）、
  `OrderServiceTest.createRollsBackWhenPublishFails`（从 payload 抓 orderId 再断言 404）、
  `OrderControllerWebTest.blankBroadcastIsBadRequest`、`StockResultListenerTest.missingOrderIsWarnedButMessageStillMarked`。第三轮补的是**框架异常出口**：真端口测出 `GET /orders`（漏 `/api` 前缀）
  与 `POST /api/orders` 带 `text/plain` 都回 500，原因是 `NoResourceFoundException` /
  `HttpMediaTypeNotSupportedException` 同属 `ServletException`，只留 `Exception` 兜底就被吞。现补 404/415 两条出口、
  405 的 detail 改中文并列出支持方法，`ApiExceptionHandlerTest` 7→11、`OrderControllerWebTest` 7→10
  （MockMvc 断言落在响应体，不只断言状态码）。
  另修了 IT 侧的一个真问题：`AbstractRabbitIntegrationTest` 原样"容器 started 就往下跑"，实测容器启动后退出时
  四个 IT 只刷 94 行 `Connection refused`，看不到根因；现在基类自己先做一次真实 AMQP 连接探测，
  容器中途退出就把它的容器日志抛出来。
  第一轮（1.3.0）的 70 条单元（行 181/181、分支 34/34）保留在上述基础上。
  整改前 98.89% 剩下的两处不是"漏测"，是**两个真判断从未被验证**：
  `isProcessed` 里 `at != null && at.isAfter(now - TTL)` 的后半段（记录已过期但清理还没跑）与
  `purgeIfNeeded` 里 `lastPurge.compareAndSet(last, now)` 失败的一侧（另一个线程抢先清过了）。
  前者是**丢消息级别的语义**：24 小时后的重投消息如果还按"重复"直接 ack，等于静默丢；
  补了一条"过期但未清理 → 不算重复、也不许被查询顺手删掉"。
  后者在单线程里**不可能触发**，靠 mock 或并发循环去"骗"都是给不存在的场景写测试，
  所以把清理改成 `synchronized` + 普通 `long lastPurge`——语义完全相同（同一时刻只有一个线程扫表），
  但少了一个不可达分支，也让 `lastPurge` 从 `AtomicLong` 变回原始类型、测试里少一层包装。
  另外补了启动类的 `main` 委托（`same(args)`）和"十分钟内不重复扫表"。
- `asura-deploy`：已整改完成（第五轮 4.6.179，第二轮起 1.3.0），12 条单元（行覆盖 8/8 = 100%，无分支）+ `DeployProfilesIT`(4)。
  这是**"测文件"而不是"测代码"**的样本：应用代码只有 8 行可执行语句，天然 100%，出事的地方全在配置。
  端口与 profile 在四处各写一遍——`application.properties` 的 `${SERVER_PORT:8160}`、JKube 注入的
  `SERVER_PORT`/`PROFILE`、Service 的 `port`/`targetPort`、以及 `<finalName>` 与 `entryPoint` 里那段
  `maven/asura-deploy-${project.version}.jar`。这四处没有任何编译期约束，不一致时**都不会构建失败**：
  镜像照打、Pod 照起，然后 Service 指向没人监听的端口，或者 `java -jar` 直接 `Unable to access jarfile`。
  `DeployConfigConsistencyTest` 用 DOM 直接读 pom 与三份 properties 把它们钉在一起。
  另外 `HelloControllerTest` 用 `AnnotationConfigApplicationContext` 手搓两个 bean 的上下文，
  钉住 `${env.current:unknown}` 的默认值——删掉默认值后不传 profile 直接 `java -jar` 就起不来，
  而这个错误只有在"手动跑一次镜像"时才会暴露。
  **"两条路的环境变量"也要钉住**：Jib 走 `docker run -e`，K8s 走 pom 的 `<resources><env>`，
  同一个镜像两份清单没人保证同步——`TZ` 曾只写在 README 的 `docker run` 里，上 K8s 后时间戳
  从 `+08:00` 变 `Z`。现在 `DeployConfigConsistencyTest.jkubeEnvMatchesProperties` 断言 `<env>` 里
  有 `TZ=Asia/Shanghai`，这类"构建期不会失败的错位"只能靠读文件断言。
- `asura-jackson`：已整改完成（第四轮语义审计，1.4.0），60 条单元（行覆盖 147/147，分支 34/34，方法 44/44）+ `JacksonWiringIT`(2)。
  第三轮是语义审计，重点是**反序列化的静默修正**：`2026-02-31` 原来在两条链路上都被"就近修正"——
  `LocalDate`/`LocalDateTime` 变 2 月 28 日（`ResolverStyle.SMART` 夹取），`java.util.Date` 变成 3 月 3 日
  （`SimpleDateFormat` 默认 lenient 滚动），同一份报文两个日期、都返回 200。改用
  `DateTimeConstants.strict()`（`uuuu` + `STRICT`）与自定义 `Date` 序列化器后，两条链路一律 400。
  那条"未覆盖的 2 行"第四轮已消掉：不是 `return` 不可达，而是该行的**收尾指令**不可达——
  `handleUnexpectedToken` 必抛，`return` 位置的 `checkcast`/`areturn` 永远执行不到，JaCoCo 就把整行记成未覆盖。
  改成自己 `throw MismatchedInputException`（文案也顺势中文化、不再带 `java.util.Date` 类型名）后，
  这条分支成了普通可覆盖分支，覆盖率到 100%。第四轮的主题则是**错误信封统一**，见下方详细条目。
  整改前的问题不在"少测了几条"，而在**错误分支根本走不到**：`readableReason` 里
  `cause == null ? null : cause.getMessage()` 的 null 一侧是死代码——`getMostSpecificCause()` 按
  `NestedExceptionUtils` 的语义永不返回 null（没有 cause 时返回异常自身），于是顺手把这一支删成
  `e.getMostSpecificCause().getMessage()`，分支总数从 10 降到 9 而不是靠 mock 去"骗"满。
  真正补的是三条兜底：根因 message 为 null、全空白、以及**剥掉 `at [Source: ...]` 后什么都不剩**——
  最后一种按代码会返回「报文格式不合法」，如果没有这条断言，`cleaned.isEmpty()` 的 false 一侧会以
  返回空串的形式漏到线上。测试断言的写法也跟着改了：不写"等于这句话"，而写"不含 `at [Source:`、
  `line:`、`column:`、方法签名"，因为这些正是从 400 响应里原样漏出去过的东西。
  `AsuraJacksonApplicationTest` 用 `same(args)` 钉住 `main` 是**原样透传**而不是 `new String[]{}`。
- `asura-hutool`：已整改完成（第四轮，1.4.0），47 条单元（行覆盖 96/96 = 100%，分支 46/46 = 100%），无 `*IT`（HTTP 层由 MockMvc 覆盖，无外部依赖）。
  第三轮盯的是"带格式就算严格"这个误判：`DateUtil.parse(v, "yyyy-MM-dd")` **只匹配开头**，
  `"2026-12-07xyz"`、`"2026-12-07 10:30:00"`、`"2026-1-5"` 全被安静接受（时间被丢弃）→ 先加形状正则；
  `DateUnit.DAY` 是毫秒差 ÷ 86400000，美东 `2026-03-08 → 03-09` 答 0（正确 1）→ 改 `ChronoUnit.DAYS` 走 `LocalDate`；
  少传 `@RequestParam` 抛 `MissingServletRequestParameterException`，400 但 body 换成 Spring 默认结构 → 单独给 handler。
  这一轮补的是**构造期校验的边界**：只测 `too-short` 密钥时，`!=16 && !=24 && !=32` 里 24/32 两个放行分支
  完全没走过（把 `&&` 写成 `||` 照样"短密钥被拒"，感受不到区别），补了 24/32 字节密钥的加解密往返；
  另外补 `aes-key`/`order-no-prefix` 为 **null**（不是空白）、`maskIdCard(null)` 三条，
  以及启动类的 `@EnableConfigurationProperties` 存在性 + `main` 委托。
- `asura-sse`：已整改完成（第四轮 1.3.0 + 第五轮 4.6.113/4.6.115 + 第十轮 4.6.165），91 条单元（行覆盖 342/342 = 100%，分支 104/104 = 100%，方法 108/108、类 28/28）+ 20 条集成（无容器，随机端口 + JDK `HttpClient` 读真流）。第五轮补的是"框架 4xx 也走中文信封"：`ApiExceptionHandlerTest` 4→13 覆盖 `handleExceptionInternal` 六类分支与通用兜底，`SseApiIT` 9→10 用真 MockMvc 断言 404/405/415 三条中文。
  第十轮两处"能跑但语义错"，都是**测试早就钉住了错的行为**：
  ①`SseBroadcasterTest` 里有两条用例直接 `replay(connection, 0L)` 来构造"补发全部"——
  而 `EventReplayBuffer.hasGap(<=0)` 早就返回 false（注释写着"首次连接不要补发"），`replay()` 却没有同步短路，
  `after(0)` 把缓冲里最多 `replayBufferSize` 条历史全推回去。`EventSource` polyfill 初始化 `lastEventId=0`
  并原样塞进请求头，订单页一进来就把"已支付"弹 N 次。补 `if (lastEventId <= 0) return 0;`，
  两条旧用例改成先把水位推到 1 再断言。教训：**同一件事在两层各写一遍判断，两层口径必须由用例对着钉**。
  ②`SseConfigTest.corsAppliesToEventEndpointsOnly` 把"只给 `/api/events/**` 开 CORS"当契约钉住了。
  实测跨域页面能收推送、点"改状态"按钮调 `POST /api/orders/x/status` 却没有任何 `Access-Control-*` 头，
  浏览器直接拦——收得通、发不出去，而 curl 测一切正常。CORS 是横切关注点，映射改 `/api/**`，
  `SseApiIT` 加一条同时断言 orders 与 events 的 `Access-Control-Allow-Origin`。
  本轮修两处语义缺陷：**推出去的只是事件、状态没落地**（`updatedAt` 每次查询现算 `Instant.now()`、`remark` 查不到 → 改存 `OrderState(status, remark, updatedAt)`，`computeIfPresent` 一并消掉检查与写入的窗口）、
  **客户端 `Last-Event-ID` 超前时静默不提示**（服务重启后序号归零 / 跨节点重连，`after(id)` 返回空、客户端以为没漏 → `EventReplayBuffer.isAhead` + 同一条 `replay-gap`）。
  第一轮补 `SseBroadcaster` 两个"出错才走"的分支（补发时通道已断返回 0；type 为 null/空白不写 `event:` 空行）；
  本轮修三处语义缺陷：**写失败只摘表不结束异步请求**（`timeout=0` 时死连接永不释放，改 `completeWithError`）、
  **补发缺口不告知**（缓冲淘汰后只补剩下的，客户端以为没丢过 → 新增 `replay-gap` 事件，且不带 `id`）、
  **`heartbeat-interval<=0` 让应用起不来**（`scheduleAtFixedRate` 抛 `IllegalArgumentException` 炸 `@PostConstruct`）。
- `asura-consul`：已整改完成（第三轮，1.3.0；第四轮补一条抖动用例，4.6.138），12 条单元（行覆盖 6/6 = 100%，无分支）+ 6 条集成（Testcontainers 起 `hashicorp/consul:1.20`）。
  第二轮补的是**配置类"静默失效"**：`application.yml` 用 SnakeYAML 读原文再断言 ——
  `spring.config.import` 必须是 `consul:`（写成 `consul:localhost:8500` 之后 `spring.cloud.consul.host/port` 全线不生效）、
  KV 路径由 `prefixes`+`default-context`+`data-key` 拼出、`instance-id` 带 `${random.uuid}`
  （否则多实例互相覆盖）。这些配错都不报错，只能靠断言拦。configController 侧钉住
  "没注值时为 null、兜底在 `@Value` 默认值"与 `@RefreshScope` 存在性。
  第三轮修两处**服务发现的语义缺陷**：① service check 默认打 `/actuator/health`，而该端点聚合了
  consul 自己的健康指标 —— Consul 一抖动所有实例同时 critical、发现列表被清空（自我引用回路），
  改打 `/actuator/health/readiness` 并打开 `management.endpoint.health.probes.enabled`（否则 404，
  实例永远 critical，比原配置更糟）；② 缺 `health-check-critical-timeout`，`instance-id` 又是随机 UUID，
  `kill -9`/断电后死实例永久留在 catalog 里被发现客户端选中，补 `1m`。
  IT 新增 `instanceIsPassingTheHealthCheck`：注册成功 ≠ 能被发现，`/v1/health/service/...?passing=true`
  首跑直接红（注册后第一次检查要等 10s），加 `Wait.until(40s)` 才稳 —— 这类断言必须带等待。
  踩坑：Consul 1.20 的 `/v1/agent/services`、`/v1/agent/checks`、`/v1/health/service` **都不回显**
  检查的 `HTTP` 与 `DeregisterCriticalServiceAfter`，所以"检查打哪、超时多久"只能在单测里读 yml 断言。
- `asura-disruptor`：已整改完成（第三轮 1.3.0 起步、第四轮补错误信封、第五轮补入环上限），41 条单元（行 146/146、分支 43/43、方法 49/49、类 17/17 全 100%）+ 10 条集成（无容器，`RANDOM_PORT` 起真 Tomcat）。
  第五轮补的是**入环前的长度上限**：真端口实测一条 5MB 的 payload 直接拿到 202。上一轮只做到"消费完放手"，在
  被覆盖之前每个槽仍然持着最后一条 payload，而长度原本没有上限——1024 槽 × 5MB 就是 5GB，堆是被正常请求吃掉的。
  现在 `MAX_PAYLOAD_LENGTH = 64KB`、`MAX_TYPE_LENGTH = 64`，校验放在 `incrementAndGet()` 之前（被拒的请求不消耗
  id，否则 id 跳号像"丢了消息"）；429 同时补上 `Retry-After: 1`，调用方不用猜退避间隔。
  这个模块的教训是：**上限要按"环大小 × 单条大小"算**，单条 5MB 听着不离谱，乘上槽数就离谱。
  第四轮补的是错误出口：`{error,message}` 只管了 429/400 三条，框架 404/405/415 落到 Spring 默认
  `{timestamp,status,error,path}`（`error` 是英文），406 干脆是空 body。现在六类出口同一套信封，
  406 返 `byte[]` 让协商不再失败。
  第三轮盯的是**环里对象复用的"放手"**：事件字段由 translator 每条覆盖，但没覆盖之前每个槽一直持着上一条
  `payload`——1024 槽 × 1MB 就是最多 1GB 常驻，消费完 full GC 也不回收（实测不清 206MB / 清了 5MB）。
  修法是在 `onEvent` 的 `finally` 里 `setPayload(null)`，不能 `reset()`：异常日志要靠 id/type 定位坏消息。
  另外缺请求体/坏 JSON 抛 `HttpMessageNotReadableException`，400 但 body 是 Spring 默认结构，补了 handler。
  这一轮补的是**并发与日志分支**：`ProducerType.SINGLE` 配错时单线程发布一切正常，
  只有多请求线程同时写环才暴露——所以 `DisruptorEndpointsIT` 用 8 线程并发发 200 条，
  核对"发出多少、消费多少、id 有没有重复"；单元侧补齐三种等待策略的映射（Disruptor 4.0 没有
  `getWaitStrategy()`，反射问私有方法）、`isTraceEnabled()` 两支、`LoggingExceptionHandler` 的三个回调。
- `asura-i18n`：已整改完成（第四轮，1.4.0，2026-12-21），81 条单元（行覆盖 232/232 = 100%，分支 64/64 = 100%，
  方法 85/85，类 16/16）+ 13 条集成（无容器，直接跑 Spring Boot 上下文）。
  **第四轮（异常出口）**：真端口 8164 测出两个"跑得通但语义错"——①`GET /nope` 返回 **500「系统繁忙」**
  （`NoResourceFoundException` 继承 `ServletException`，落进 `Exception` 兜底），应为 404；
  ②`GET /enum-exception` 抛的是 `BusinessException(CommonErrorEnum.PARAM_ERROR)`，语义上是参数错（400），
  实测却是 **500 + code 500**，因为 `BusinessException` 的单参构造器写死了 `DEFAULT_CODE = 500`。
  改法没有停在"给控制器换个构造器"：把状态码上收到枚举（`I18nEnum#httpStatus()` 默认 500，
  `CommonErrorEnum` 逐条标注 400/404/405/415/500），`GlobalExceptionHandler` 与 `BusinessException` 都读同一处，
  顺带把硬编码中文的 405 文案（`Accept-Language: en` 也回中文）改成走资源文案。
  415 在本模块**真端口打不出来**（没有接收请求体的接口，会先被判 405），只由单测钉住形状，README 已注明。
  第三轮（1.3.0）的结论保留：`"-".split("-")` 返回空数组导致 `?lang=-` 抛 AIOOBE、`Accept-Language` 不看 `q` 权重、
  裸 `Result` 让 HTTP 状态恒为 200。
  **第三轮是"覆盖率满之后才看得见"的语义审计**：基线本来就是 100%，所以这一轮全部是"跑得通但语义错"的缺陷。
  ①`"-".split("-")` 返回**空数组**（不是 `[""]`），`split("-")[0]` 在 `?lang=-` 上抛 AIOOBE → 500；
  ②`Accept-Language` 只看书写顺序不看 `q`，`en;q=0.1,zh-CN;q=0.9` 返回 en，与客户端偏好相反；
  ③`@ExceptionHandler` 返回裸 `Result` 时 HTTP 状态恒为 200，类注释承诺的 400/405 一个都没落地。
  这三条的共性：**接口都能返回 200 和一段合法 JSON**，所以覆盖率和冒烟测试永远是绿的——只有把
  "HTTP 响应行"和"RFC 语义"当作断言对象才抓得到。第三轮第二段保留原第二轮结论：
  这一轮是**补缺口**而非从零补测：基线已到 210/212 行、54/56 分支，只剩三处——`main` 的两行、
  `isCodeValid` 里「文案全问号 / 空白」的分支、`parseAcceptLanguage` 空白头分支。每处都配了能说明问题的断言，
  不是为了让数字好看：`main` 用 `mockStatic(SpringApplication)` + `same(args)` 钉住启动参数被透传；
  `isCodeValid` 用固定返回文本的 `MessageSource` 构造「空白 / 全问号 / 半问号」三种资源文件形态
  （第三种必须判为**有效**，否则正常文案里的问号会被误伤）。
- `asura-admin`：已整改完成（第二轮，1.3.0），20 条单元（行覆盖 35/35 = 100%，本模块无分支）+ 8 条集成（无容器，两个进程/RANDOM_PORT）。
  可作**"安全配置怎么测"**的参考样例：SecurityFilterChain 是声明式配置，最容易写成"能登录就行"，
  但真正会出事的是四处细节，每条都要单独钉——①匿名读 `/instances` 是 **401 而不是 302**
  （配了 `formLogin` 之后浏览器类请求会被重定向到登录页，测试客户端跟一圈拿到 200 的登录页，
  看起来"匿名也能访问"；请求必须带 `Accept: application/json`）；②`POST /instances` 必须免 CSRF，
  否则被监控端带自己的凭据注册时直接 403，实例永远不上线；③静态资源必须放行，
  登录页自己也要加载 js/css；④子路径 `/instances/xxx` 不能绕过 `anyRequest().authenticated()`。
  被监控端那条 `permitAll` 链更隐蔽：注册成功、状态显示 UP，但控制台只有一个 `health` 端点——
  因为 `/actuator` 索引是 401，所以断言必须落在"**未认证**也能读 `/actuator/metrics`"上。
  另外两个启动类的 `main` 用 `mockConstruction(SpringApplication.class)` 验，
  重点是 `setAdditionalProfiles("server"/"client")` 这一句：少了它 yml 里的端口与暴露策略全不生效。
  第三轮（4.6.170）把"安全配置怎么测"又往前推了一层，24 条单元（行 47/47 = 100%，无分支、方法 19/19、类 7/7）+ 11 条集成。
  这轮的三条断言值得抄：①**CSRF token 必须真的写进 cookie**——`csrfTokenIsPublishedInCookie` 直接读响应的
  `Set-Cookie`，因为 Spring Security 6 起 token 延迟加载，只换 `CookieCsrfTokenRepository` 而没人调 `getToken()` 时，
  配置看着对、cookie 一个没有，前端 axios 读不到、所有写操作 403；配套 `writeWithoutTokenIsForbidden`(403) 与
  `writeWithCookieTokenPasses`(200) 把"必须有 token"和"有 token 就放行"分开钉。
  ②**"匿名能读"必须反向断言**——上一轮那条 `permitAll` 的断言（未认证也能读 `/actuator/metrics`）这轮被翻过来，
  因为它钉住的是一个真漏洞：匿名 `POST /actuator/loggers` 实测返回 204、日志级别真被改了。改成匿名 401 / 带凭据 200 两条。
  ③**SSRF 用"注册一个内网实例"来测**——`registeringInternalAddressIsBlocked` 直接 `POST /instances` 带
  `healthUrl: http://10.0.0.1/actuator/health`，断言 5xx 且列表仍为空；这个开关默认是 false，
  不写这条就永远发现不了"谁拿到控制台账号谁就能让服务端去请求云元数据"。
  最值钱的一条是集成里的 `consoleCanChangeLogLevel`：`java.net.http.HttpClient` 先 GET 首页取
  `Set-Cookie` 里的 `XSRF-TOKEN`，再带 `Cookie` + `X-XSRF-TOKEN` POST loggers，断言 204 并回读 DEBUG——
  "能打开首页"和"按钮点得动"是两件事，只有这条链能把两者区分开。
- `asura-monitor`：已整改完成（第三轮 4.6.174），17 条单元（行覆盖 43/43 = 100%，本模块无分支，方法 13/13，类 6/6）+ 10 条集成（无容器，两个 profile 起两个上下文）。
  可作**"指标与健康检查怎么测"**的参考样例：这个模块最容易写成"端点能打开就算过"，但真正会出错的是
  ①**tag 拼错**（`type=company` 写成 `type=Company` 后 Prometheus 查询全部落空，接口照常 200）——
  用 `SimpleMeterRegistry` 真注册再按 `tag("type","company")` 取计数器，mock `MeterRegistry` 验不出来；
  ②**uptime 算错**（原来用 `Instant.EPOCH` 减，出来是 Unix 时间戳 `1796894886s`）——断言 `\d+s` 且秒数在 60 以内；
  ③**info 塞成字符串**（`"asura-monitor, dev/prod"` 也能"有内容"，但监控系统读不到字段）——断言 `module` 是嵌套 `Map`；
  ④**DTO 里偷偷回来一个 `password`**——用 `getRecordComponents()` 钉死字段集合，比断言 JSON 里没有 `password` 更难绕过。
  另外 `main()` 也补了：`mockStatic(SpringApplication.class)` 验委托，避免为了 2 行代码去真起一个服务。
  ⑤（第三轮新增）**"指标存在"和"指标能定位问题"是两回事**。上一轮只断言了 tag 拼对，没断言**该不该有 tag**——
  counter 有 `type`、timer 却没有，`asura.monitor.query.duration` 把两个接口混成一个，P99 是叠加值。
  补断言时发现真实口径该是"两个接口各一个 timer"，于是 `getMeters()` 从 3 变 4、测试跟着改。
  ⑥（第三轮新增）**验直方图不能用 `SimpleMeterRegistry`**。它只记 count/total/max，不产 bucket，
  `takeSnapshot().histogramCounts()` 恒空——要换成 `PrometheusMeterRegistry(PrometheusConfig.DEFAULT)`
  看 `scrape()` 文本里有没有 `_bucket`。这类"注册表能力差异"只能靠真用它才暴露。
  ⑦（第三轮新增）**写死的信息字段迟早骗人**。`/actuator/info` 里 `"profiles": "dev（全暴露）/ prod（只暴露需要的）"`
  不管跑哪个 profile 都长这样，排障时毫无价值；注入 `Environment`（测试用 `MockEnvironment`）后
  `activeProfiles` 才是运行时真值，断言也从"包含 dev 和 prod 两个字"变成 `List.of("prod")` 精确匹配。
- `asura-ai-alibaba`：已整改完成（第四轮，1.3.0；4.6.272 补变异断言），182 条单元（行 677/677 = 100%，分支 346/346 = 100%，方法 162/162）+ 10 条集成（无容器，靠不可达 Redis 端口模拟外部依赖缺失）。
  第三轮基线本来就是满格（161 条、659/659、336/336），所以是纯语义审计，四处真缺陷：
  ① `ChatServiceImpl` 把请求里的 `model` / `temperature` / `maxTokens` 只回显进响应、从不下发给模型，
  调用方以为换了模型、限了输出，实际还是 starter 默认值；现在用 `ChatOptions.builder()` 显式下发。
  ② `AgentController` 的两个 POST 入口把 `null` conversationId 原样透出去（`/api/ai/chat` 早就修过这条），
  客户端拿不到 ID 续聊；现在为空就生成并回填。
  ③ `AgentServiceImpl.formatNumber` 对任何整数值强转 `long`，超范围时静默饱和成 `Long.MAX_VALUE`，
  `1e21` 会输出一个错得离谱的"精确整数"；改成"转过去再转回来还是原值"才用整数形式。
  ④ `MemoryServiceImpl.save` 只挡 `null` 不挡空白，模型回空串会在下一轮提示词里多一行 `assistant: `。
  踩坑：Spring AI 2.x 的 `options()` 签名从 `options(T extends ChatOptions)` 换成 `options(B extends ChatOptions.Builder<?>)`，
  按 1.x 写法编译报"推论变量具有不兼容的上限"，看不出是版本变化；`ArgumentCaptor` 取 `Builder` 要 raw 类型再 `.build()`；
  `thenReturn(response(...))` 里若 helper 自己 `when()` 会抛 `UnfinishedStubbingException`，先算出来再打桩；
  改测试时把 `@Test` 从原方法上带走了（新加的方法占了它），覆盖率和条数都会悄悄少一条——`Tests run` 数字对不上要先查注解。
  可作**"依赖外部 API Key 的模块怎么测"**的参考样例：整个模块的价值在"没 Key 时到底发生什么"，
  所以断言必须钉在降级行为上，而不是"接口有返回"。关键点：①`ResilientStore` 的三态（Redis 成功 / Redis 抛异常 → **永久**降级 / 纯内存）
  用 mock 的 `StringRedisTemplate` + `RedisConnection.ping()` 全部走到，其中"抛异常之后数据还能落回内存"必须验，
  否则降级只是一句空话；②`ChatServiceImpl` 的 `prompt().system().user().call().chatResponse()` 五段链全用 mock 接起来，
  单独钉住"Builder 创建失败时回落 `ChatModel`""两者都失败 → 503 而不是 500"——因为 `ObjectProvider.getIfAvailable()`
  在 bean 创建失败时是抛异常，这条 500 只在真实启动里出现；③`ImageController`/`SpeechController` 只测 501 是测不全的，
  异常从 mock 里抛出时 JaCoCo 的探针在 `return` 之后，代码行仍显示未覆盖，必须再补一条"service 正常返回、响应原样透出"。
  主代码两处改动都是删不可达分支：`VectorStoreServiceImpl.normalize()` 的 `cleaned.isEmpty()` 三元、
  `AgentServiceImpl.extractExpression()` 的 `length() <= 1` 判断（正则最短匹配就是 `1+1`）、
  `ResilientStore.fallback()` 的 `type == REDIS` 复检（调用点只在 `catch` 里，进 catch 时必然是 REDIS）。
- `asura-mongodb`：已整改完成（第八轮 4.6.133 复验，1.4.0），99 条单元（行 282/282、分支 114/114、
  方法 86/86、类 13/13、指令 1270/1270，**全 100%**）+ 31 条集成（Testcontainers `mongo:7` **单节点副本集**）。
  **4.6.133（横切：未知字段）**：`fail-on-unknown-properties` 打开后，`ProductControllerTest` 里那条
  「发 `{"version":9,"createdAt":"1999-..."}` 断言 201、靠 `setVersion(null)` 兜住」的用例直接变红——
  现在入口就 400 并点名 `id`，服务层那道兜底保留给内部调用方。`HttpEnvelopeIT` 同步改成验 400 + 库里没落库。
  **第八轮（实体当入参 · 第 2 家）**：`POST /mongo/products` 收 `@RequestBody Product`，`id` 被 `setId(null)`
  挡住了，但 `version` 没人管——`@Version` 的语义是"非空 = 已存在的文档"，`{"version":9}` 会让 save 走 update
  路径、而 id 已清成 null 定位不到，**一个字段就把创建打成 500**，回的还是「请稍后重试」；`createdAt` 能直接
  写成 1999 年；`"  键盘  "` 原样落库（`name` 是 `@Indexed`，空格版与不带空格是两个值）。
  改成 `dto/CreateProductRequest` 白名单 + `@NotBlank/@Size/@DecimalMin/@Min`，service 层再清
  `version`/`createdAt` 并 trim（内部调用没有 DTO 这层）；`@Valid` 上线后必须补
  `MethodArgumentNotValidException` 的出口，否则框架回英文 `Invalid request content`。
  同时补了 `server.port`（原来没配，起在 8080，文档却写 8093）和 `check-doc-ports.sh` 的
  「文档有端口、代码没配置」方向——这个盲区让缺配置的模块一路绿灯。
  第四轮补的两条范式：①`HttpEnvelopeIT` 真打端口验错误信封，必须打**两个变体**（`Accept: text/html`、`Accept: application/xml`）——只跑 MockMvc 看不出 406 是空 body；②`ConcurrentTransferIT` 8 线程打同一对文档，断言失败**只能是** `OptimisticLockingFailureException` / `DataIntegrityViolationException` 且总量守恒——**事务写冲突在 Mongo 上被翻译成后者，只写乐观锁处理器等于没写**（改前 12 并发 10 个 500）。
  可作**"存储形态怎么测"**的参考样例：金额是不是 Decimal128、有没有多写 `_class`，用仓储查回来永远是"对的"，
  必须查原始 BSON（`mongoTemplate.getCollection("product").find().first()`）或者直接拿 `MappingMongoConverter.write(product, new Document())` 看产出。
  关键点：①自己 new `MongoMappingContext` 必须补 `setSimpleTypeHolder(conversions.getSimpleTypeHolder())`，
  否则 `Instant` 会被当实体解析，报 "Cannot create PersistentEntity for 'java.time.Instant'"；②事务只能在副本集上验，
  单节点 standalone 直接报 "Transaction numbers are only allowed on a replica set member"；
  ③Spring Data 5 把 `MongoTransactionManager` 的字段从 `dbFactory` 改名 `databaseFactory`，按老名字取会报找不到字段。
  第二轮补的是**"注解写了、库里有吗"**这一类：④`@Indexed`/`@CompoundIndex` 在 Spring Data MongoDB 5.x **默认不生效**——
  `MongoMappingContext` 构造器把 `autoIndexCreation` 置为 `false`（`javap` 可见 `iconst_0`），Boot 的
  `spring.data.mongodb.auto-index-creation` 不配就是 `null`、不覆盖；必须在 yml 里显式开，并用
  `ProductIndexIT` 向数据库要 `getIndexInfo()` 列表来验证（单测里手搭的 context 永远不会报这个问题）；
  ⑤`search(category, minPrice)` 两个条件是"与"：分类为空时早期实现直接 `findAll`，把 `minPrice` 静默吞掉，
  `?minPrice=500` 返回全部商品——补 `findByPriceGreaterThanEqual` 派生查询，并加 IT 在真库上确认过滤生效；
  ⑥聚合的集合名要从实体推导（`aggregate(agg, Product.class, Document.class)`），硬编码 `"product"` 在改
  `@Document(collection)` 后只会静默返回空；⑦库存转移补三条边界：源=目标拒绝、`Math.addExact` 防溢出
  （负库存会让"库存不足"检查永久失效）、新建时拒绝负库存与非正价格。
  第三轮补的是**"HTTP 能通、状态码全错"**这一类，只能在真实端口上逐条 curl 才看得见：⑧价格 0、负库存、数量 0、源=目标、
  转移源/目标不存在、库存不足这 7 条业务错误**全部回 500**（Spring 默认 `{timestamp,status,error,path}` 体），
  客户端会把"我传错了"当成"服务挂了"去重试——改成两个带 `@ResponseStatus` 的领域异常（404/409）
  加一个 `@RestControllerAdvice`（`ApiExceptionHandler`）出口，单测按"每个 handler 一条"补齐，
  其中 500 兜底必须断言 detail 里**不含**异常原文；⑨12 并发各转移 1 件时有 9 个回 500 但数据是对的
  （总量守恒、版本号自增）——`@Version` 冲突是正常并发结果，映射成 **409 + 提示重读重试**，
  这条只有真并发压得出来，`@Transactional` 单测里永远是单线程；⑩创建接口回 200（应为 201）、
  缺 `name` 能落成 `name: null` 的脏文档（`Product` 是可变 POJO，校验只能放 service），各补一条。
  yml 还有一个坑：`spring.mvc.problemdetails.enabled` 必须并进**同一个** `spring:` 块，写第二个根级 `spring:`
  会把 `mongodb.uri` 整块覆盖掉，表现为连默认 27017 超时。
- `asura-redisson`：已整改完成（第二轮，1.3.0），86 条单元（本轮 +9，行覆盖 259/259 = 100%，分支 82/82，方法 83/83）+ 15 条集成（Testcontainers `redis:7-alpine`）。
  第一轮的三条仍是根基：①`RedissonConfigTest` 直接验"`Instant` 写成 ISO 字符串"——Jackson 2 时代是
  `new JsonJacksonCodec()` 内部裸 ObjectMapper、没装 `JavaTimeModule` 就写不进时间；4.6.185 迁到 Jackson 3 的
  `JsonJackson3Codec()` 后改为"不装模块也必须输出 ISO 字符串"，并补了"别传自定义 mapper"这条死路；②切面的 key 为空/为 `null` 都要退化成 `类名#方法名`，
  解析出空白 key 必须立刻失败；③`TaskWorkerRegistrar` 的 worker 线程必须是守护线程，否则测试 JVM 不退出。
  第二轮补的是"看起来在保护你、其实没保护"的四处：①`@DistributedLock` 声明了 `@Target(TYPE)` 但切点是 `@annotation`，
  标在类上静默不加锁——收窄成 `METHOD` 后用 `DistributedLockContractTest` 反射钉住；②`RemoteServiceRegistrar` 缺 `@PreDestroy`，
  实例下线后 Redis 残留服务记录、调用打到死实例只表现为超时——补 `deregister` 并断言 Redis 挂掉时不抛；③远端异常无 message 时
  `TaskResult.error` 直接是 `null`，调用方分不清成功与否——兜底成异常类名；④`asura.task.workers<=0` 与 `asura.lock.wait-time` 为负
  都只在更深处炸（`nThreads <= 0` / 静默变成"只试一次"）——全部前置到绑定/构造期拒绝。
  反编译 `redisson-4.9.0` 验证过两条别猜的语义：`waitTime<=0` 不是"无限等待"而是**只尝试一次**；`leaseTime<=0`（含 0）都退化成
  看门狗续期，所以配 0 与配 -1 等价。
- `asura-logstash`：已整改完成（第二轮 4.6.173），34 条单元（行覆盖 116/116 = 100%，分支 51/52，方法 24/24，类 6/6，
  其中 `LogstashControllerTest` 真起 Tomcat）+ 5 条集成（无容器）。
  可作**"日志链路怎么测"**的参考样例：`LogstashAppenderIT` 用 `ServerSocket` 冒充 Logstash 收一行 JSON，
  `LogstashProfileIT` 断言 dev 不挂 LOGSTASH、prd 挂上且真能发出去。
  关键点：①appender 地址写错时会静默失效（应用照常启动、日志一条不通），只有真发一次才查得出来；
  ②级别用 switch 覆盖全部枚举常量也会留一条不可达分支，把"怎么打"放进枚举常量（`Logger::trace` 之类）后既没有死分支也不怕漏加。
  ③（第二轮新增）**"接口说打了"和"真的打了"是两件事**。`/printLog?level=trace` 在 root 为 INFO 时返回 `written:0`——
  上一版只测了五个级别都能返回 200，测不出"一条都没打"。凡是"执行了但没有效果"的接口，返回值里必须有可断言的
  实际结果（这里 `written`），否则绿的是 HTTP 状态码，坏的是功能本身。
  ④（第二轮新增）**健康检查要能"坏"才有价值**。`LogstashHealthIndicatorTest` 的四个 DOWN 用例全部用真 appender 造
  （端口不通、未 start、类型不对、连上后再断），不 mock 连接状态——mock 出来的"连不上"永远测不出阈值和文案，
  而健康检查最容易犯的错就是恒 UP。顺带记两个 API 事实：`LogstashTcpSocketAppender.getConnectedDestination()`
  返回 `Optional`，是唯一可靠的"当前是否真连着"的判断；`Health.getDetails()` 里的值要按 `Object` 断言。
  ⑤（第二轮新增）**同一份 advice 要分两条路测**：HTTP 层能触发的（404/405/406）走 `TestRestTemplate`，
  只能直接构造异常的（415、未知 4xx、5xx）同包直接调 `protected handleExceptionInternal`。
  只写 HTTP 测试会漏掉 415 与 5xx，只写直调测试则发现不了"`problem+json` 没设、响应体被写成空"。
- `asura-configuration-processor`：已整改完成（第五轮 4.6.178），32 条纯单元（行覆盖 56/56 = 100%，分支 20/20）+ 7 条集成（真 Tomcat + `TestRestTemplate`）。
  可作**"带注解处理器的模块怎么测"**的参考样例：`ConfigurationMetadataTest` 直接读编译期生成的
  `META-INF/spring-configuration-metadata.json` 做断言——元数据没生成时编译和启动都不报错，只有读这个文件才知道 processor 跑没跑。
  关键点：①`TaskController` 的三条失败路径（中断/执行异常/超时）只能 mock `Future.get` 让它抛，真线程池造不出来；
  ②中断分支要断言中断标记被返还，否则下一个请求会莫名中断；③`/task/run` 只允许带超时的 `get`，无参 `get` 会把请求线程挂死；
  ④（第五轮新增）**线程池参数的校验要自己写**：`ThreadPoolTaskExecutor` 对 `queueCapacity < 0` 不报错，
  静默换成 `SynchronousQueue`（队列消失），另外三个越界值抛的是 `maximumPoolSize must be positive`
  这种英文、不提键名。所以校验放在属性类紧凑构造器里，测试用 `ApplicationContextRunner` 逐条验"配错了启动就失败、
  消息里既有键名又有实际值"，并单独留一条 `queue-capacity=0` 证明它不是非法值；
  ⑤（第五轮新增）**注册 `Executor` 会顶掉 Boot 的 `applicationTaskExecutor`**（条件是
  `@ConditionalOnMissingBean(Executor.class)`），`spring.task.execution.*` 随之全部失效。
  这不是缺陷但必须钉住，否则只测"我的池参数对"永远发现不了"用户配置的那份参数没人读"。
- `asura-auto-configuration`：已整改完成（第三轮 4.6.175），23 条纯单元（行覆盖 27/27 = 100%，分支 10/10，方法 12/12，类 5/5）+ 7 条集成（真 Tomcat + `TestRestTemplate`，开关打开/关闭各一次）。
  可作**"自动配置怎么测"**的参考样例：注册文件（`AutoConfiguration.imports` 而非 `spring.factories`）、
  `ApplicationContextRunner` 的条件与绑定、以及"完整应用 + 真 HTTP"三层都覆盖。
  关键点：①启动类只扫 `app` 包，自动配置类在 `other` 包——组件扫描帮不上忙，能装配上就只能是注册文件生效；
  ②`asura.other.enabled=false` 时控制器用 `ObjectProvider` 返回 503 而不是启动失败，这条路径必须有 IT 守着；
  ③Boot 4 的 `TestRestTemplate` 需要同时引 `spring-boot-restclient` 与 `spring-boot-resttestclient`；
  ④（第三轮新增）**"属性类里有开关字段"是个陷阱**：`OtherProperties` 原来声明了 `enabled`，但条件注解读的是原始属性，
  这个字段从没被用过——测试里却拿它断言"属性与配置一致"，等于给一处死代码盖章。现在用
  `getRecordComponents()` 钉死"只有 greeting"，并补一条"配置里多写 `enabled` 也不影响绑定"，两头都堵上；
  ⑤（第三轮新增）**接口返回 `String.valueOf(record)` 会把实现细节变成契约**，断言不能只写 `contains("greeting=Hi")`，
  要断言 Content-Type 是 JSON 且响应体精确等于 `{"greeting":"Hi"}`；
  ⑥（第三轮新增）**`trim()` 与 `isBlank()` 口径不一致**：判空认为全角空格是空白，`trim()` 却去不掉 `U+3000`，
  于是"看着是空名字"和"拼出来的字符串"对不上。一条 `"\u3000asura\u3000"` 的用例就把 `strip()` 的必要性钉住了。
- `asura-flaw`：已整改完成，18 条纯单元（行覆盖 35/35 = 100%，无分支）+ 4 条集成（Testcontainers `mysql:8.4`）。
  这是**反面教材模块**，`SQLInjectionUtils` 是故意保留的错例，不要"修好"它；测试的作用是把它的失效点钉死。
  关键点：①`ExampleTableFlowIT` 用同一条输入做对照——`getListByUserId("1' OR '1'='1")` 返回空列表而 `service.list()` 有两行，
  "`#{}` 是数据、`${}` 是语法"这件事只有连真库才证得出来；②整改前 pom 里没有 `mysql-connector-j`/`p6spy`，
  而配置写的是 `P6SpyDriver` + `jdbc:p6spy:mysql://`，应用根本起不来；③建表脚本缺 `password` 列而 mapper 却 select 它，
  运行时报 Unknown column——这类"列不齐"只有真库执行才会暴露。
- `asura-restful`：已整改完成（四轮 + 4.6.110 + 4.6.134 浮点截断 + 4.6.153 空白值/排序白名单/错误体），
  115 条纯单元（行覆盖 434/434 = 100%，分支 132/132，方法 111/111，类 18/18）+ 20 条集成
  （无容器，`RANDOM_PORT` + 真实 HTTP；其中 `UploadLimitIT` 2 条单独把 `max-file-size` 压到 1KB）。
  4.6.153 补的三条口径：①**"字段有长度下限"不等于"字段有内容"**——`@Size(min = 3)` 对 `"   "` 返回 true，
  更新接口实测能把用户名改成三个空格；`@Email` 对空串返回 true，能把邮箱清空、并让下一个清空的人收到"邮箱已被注册"。
  更新语义是"null 表示不改"，所以约束必须挑"对 null 放行"的（`@Pattern` / `@Size(min = 1)`），
  **不能顺手加 `@NotBlank`**——那样连"只改昵称"都会 400，必须以一条"只传昵称仍 200"的用例钉住。
  ②**白名单的 `default` 分支不能静默兜底**：未知 `sortBy` 回落 `createdAt`，接口 200、排序没生效，
  只有翻页才发现；改后断言异常类型与文案里列出的可选值（`contains("不支持的排序字段: unknown")`）。
  ③**错误信封的 `Content-Type` 要真端口才能验**：`Accept: application/xml` 下 406/404/405 全是零字节，
  单测直接调 handler 看到的是"body 完好"，只有 IT 断言 `getContentType()` + body 内容同时成立才暴露。
  第五轮补的口径：**校验类测试要断言 key，不能只断言 message 存在**。原来 `handlesConstraintViolations`
  断的是 `containsEntry("listUsers.page", …)`，把"错误 key 带方法名前缀"钉成了契约（而另一条校验路径给的是
  `page`）；现在改断 `page`，并加 `bothValidationPathsUseTheSameKeyShape` 同时走
  `ConstraintViolationException` 与 `HandlerMethodValidationException`、断言 `keySet` 完全相等，
  `AsuraRestfulIT.invalidPagingParamsAreKeyedByParameterName` 再从真 `@Validated` AOP 路径验一遍。
  第三轮盯的是并发语义：`updateUser` 多字段更新的原子性、`createUser` 查重与写入的原子性、`updateOrder` 状态机"读-判-写"的原子性。
  并发测试的写法可作参考：`CountDownLatch` 放闸 + 固定线程池，断言写成"不变量"（同名只能成功一次、最终已支付时不得有取消成功），而不是断言某一次的具体结果。
  `FileUploadControllerTest` 用 `@TempDir` + `MockMultipartFile`，可作为"文件 IO 与文件名安全测试"的参考样例，
  `AsuraRestfulIT`(14) 集成。可作**"用例之间不许有顺序依赖"**的参考样例：
  整改前两个 controller 测试用 `@TestMethodOrder` + `static String createdUserId` 串成一条链，
  单跑第 2 条直接 404，而且第 6 条把 `HTTP 200 + body code 204` 这个自相矛盾的行为写进了断言。
  现在每条用例 `@BeforeEach` 自建独享数据（用户名带 UUID 后缀避开唯一约束），顺序随意、可单跑。
  `PageSupportTest` 把分页的每个边界单独钉住——越界、末页不满、`page=Integer.MAX_VALUE` 溢出、
  `page<1`——这类纯函数边界用集成测试撞太慢，且撞不全。
  `AsuraRestfulIT` 只测 MockMvc 测不到的：`/v3/api-docs` 能不能生成（整改前 500 `NoSuchMethodError`）、
  `createdAt` 的实际字面量格式、404/405/415 的真实状态码、`page=0`/`size=101` 的 400（参数约束走的是
  `HandlerMethodValidationException`，与 `@RequestBody` 的校验完全不是一条路）、非法状态流转与空 `status` 的 400、actuator 是否被收紧。
  第二轮（语义审计）补的四个缺陷：`PageSupport.slice` 的 `size<=0` 会让 `subList` 抛异常、订单状态机缺转移白名单
  （待支付能跳到已完成、已发货能退回待支付）、`updateOrder(id, null)` 在 `Map.of().containsKey(null)` 处 NPE、
  同字段多条校验消息用 `put` 互相覆盖。
  坑：`TestRestTemplate` 默认的 `SimpleClientHttpRequestFactory` 不支持 PATCH，IT 里改用 JDK `HttpClient`，
  根地址取 `restTemplate.getRootUri()`（已含 `/api`）；Framework 7 把 `HandlerMethodValidationException`
  的 `getAllValidationResults()` 拆成了 `getParameterValidationResults()` + `getCrossParameterValidationResults()`。
  ⑥**异常出口要按 handler 逐个点名**。`GlobalExceptionHandler` 的 404/405/415 分支由 Spring 在进 controller
  之前拦截，MockMvc 也只在特定构造下才走到；直接 `new NoResourceFoundException(HttpMethod.GET, "/nope", "/nope")`
  调方法，才能把"状态码与 body 里的 code 必须一致"这条约定逐个钉住——顺手发现了 `//nope` 的拼接缺陷。
  ⑦**"排除自己"不要塞进复合条件**。`equals(x) && !id.equals(excludeId)` 的第二种组合基本构造不出来
  （自己不可能有别人的 id），于是分支覆盖永远差一格。改成 `filter` 掉自己再 `anyMatch`，语义清楚、也无需造怪数据。
  ⑧**服务层单测直接 `new`，别为了测状态机去发 HTTP**。订单状态机的四条拒绝规则、订单号跨天归零
  （`ReflectionTestUtils.setField(service, "sequenceDate", 昨天)`）在接口层要么撞不到、要么要等一天。
  第四轮（约定与边界）又补了三条经验：
  ⑨**框架抛的异常要按"具体类"接，`Exception` 兜底会把 4xx 变成 500**。上传超限是 `MaxUploadSizeExceededException`（→413）、
  缺 `file` 部件是 `MissingServletRequestPartException`（→400，不是名字更像的 `MissingServletRequestParameterException`）、
  请求不是合法 multipart 是 `MultipartException`（→400）。三个都不接就全是"系统内部错误"，
  而客户端看到 500 只会原样重试。`getMaxUploadSize()` 还可能是 `-1`（请求体超 `max-request-size`），提示里要分支。
  ⑩**413 这种"服务端先拒绝、连接被切断"的路径，用共享 `TestRestTemplate` 测不出来**：它的 JDK HttpClient 发 multipart
  走 chunked，客户端只拿到 `I/O error ... chunked transfer encoding, state: READING_LENGTH`。改为
  `new RestTemplate(new SimpleClientHttpRequestFactory())`（缓冲后带定长 `Content-Length`）+ 单独一个把
  `max-file-size` 压到 1KB 的 IT 类，4KB 文件就能稳定拿到 413，不必真造 11MB 请求体；`RestTemplate` 把 4xx 当异常抛，
  要用 `catch (HttpStatusCodeException)` 取 body。另注意 Framework 7 里 413 的枚举叫 `CONTENT_TOO_LARGE`，
  断言里比枚举而不是比 `PAYLOAD_TOO_LARGE`。
  ⑪**"约定"要落在入口和出口，不能只写在 service 里**。`existsByEmail` 用 `equals` 导致 `Alice@Example.com` 与
  `alice@example.com` 注册成两个账号（用户名仍敏感，是有意保留的，写进 JavaDoc 防止被"顺手统一"）；
  `totalAmount` 只有 `@DecimalMin` 导致 `9.999` 与 21 位整数都能落库，补 `@Digits(integer=12, fraction=2)` 对齐 `DECIMAL(14,2)`；
  `sortDir` 的 `@Pattern` 只收小写而 service 写着 `equalsIgnoreCase`，两头口径不一致——这类"两处各写一遍"的规则，
  测试要在接口层和 service 层各钉一条。
- `asura-skywalking`：已整改完成（第九轮收口，行 278/278 = 100%，分支 78/78，方法 79/79，类 17/17，106 条纯单元）+ 9 条集成（无容器，RANDOM_PORT 真容器）。
  可作**"测降级路径"**与**"给不可达分支写清理由"**的参考样例：
  这个模块的正常路径（链路真的采到）在本机跑不出来——agent 9.8 的 Spring MVC 插件只到 5.x，
  Boot 4 上实测是 `NOT_INSTRUMENTED`。所以测试全部围绕"没采到时怎么办"：
  `TraceIdsTest` 钉住 `TraceContext.traceId()` 无 agent 时返回**空串而不是 null**、
  `Ignored_Trace` 不能当 traceId 对外暴露，以及 `ActiveSpan`/`SupplierWrapper` 在 no-op 状态下不抛异常。
  `statusIsAgentMissingWithoutAgent` 用 `Assumptions.assumeTrue` 跳过而非失败——
  同一套测试在挂了 agent 的 CI 里也能跑，这是"环境相关断言"的正确写法。
  `AsuraSkywalkingIT` 遍历四个路径断言每个响应都带 `X-Trace-Id` 且值不为空、不为 `Ignored_Trace`。
  补测时新增的两条经验：①三种链路状态可以用 `mockStatic(TraceContext)` 全造出来
  （`Ignored_Trace` → `NOT_INSTRUMENTED`、真实 id → `TRACED`、空白串/占位符 `N/A` → `AGENT_MISSING`、`spanId` 抛异常 → `-1`），
  否则 surefire 里永远只走到 `AGENT_MISSING` 一种；②**"补不上的覆盖率"要先当成 bug 的形状来审**——
  本轮那 9 行「只能改主代码才到得了」的分支，改完发现全是语义缺陷：`supplyAsync` 在 try 之外导致线程池拒绝
  走兜底「系统内部错误」，`catch (CompletionException | RejectedExecutionException)` 后才统一成「异步任务执行失败」；
  失败演示接口的任务体提成字段 `failingTask` 后，成功分支从"死代码"变成可验证行为。
  同批修的三处语义错：邮箱查重 `equals` → `trim()+equalsIgnoreCase`（`Case@X.com` 与 `case@x.com` 能各注册一次），
  `UserUpdateRequest.username` 补 `@Pattern("(?s).*\\S.*")`（`PUT {"username":"   "}` 曾把用户名刷成空白，
  而创建路径有 `@NotBlank` 拦着——两条路径口径必须一致），分页关键词 `isEmpty` → `isBlank`
  （`username=" "` 曾被当成"搜一个空格"返回恒空）。
- `asura-ai-alibaba`：已整改完成，`CalculatorTest`(11) + `TextVectorizerTest`(8) + `MemoryServiceImplTest`(7) +
  `VectorStoreServiceImplTest`(8) + `AgentServiceImplTest`(7) + `ChatServiceImplTest`(1) + `AiApiTest`(13) 单元，
  `AsuraAiAlibabaIT`(9) 集成。可作**"测降级路径 + 测外部 Key 缺失"**的参考样例：
  `VectorStoreServiceImplTest` 钉住"分数必须按相似度降序、不相关的必须被过滤"——
  整改前 query 参数被直接丢弃、向量是 `Math.random()` 生成的，遍历全表也能"返回结果"，
  只断言"有返回"永远发现不了。`AsuraAiAlibabaIT` 钉住"没有 API Key 时应用能起来、
  对话类接口是 503 而不是 500"，因为 `ObjectProvider.getIfAvailable()` 在 bean 创建失败时抛异常而非返回 null，
  这个 500 只会出现在真实启动里。两个测试类都加 `@ActiveProfiles("local")`，
  否则 CI 上没有 Key 时整个套件起不来。
- `asura-knife4j`：已整改完成（第五轮语义审计），49 条纯单元（行覆盖 133/133，分支 12/12，方法 65/65，类 10/10）+ 9 条集成（无容器，RANDOM_PORT 真容器）。两个可复用的手法：①**文档断言钉到参数位置与 required/default**——`jsonPath("$['paths']['/api/test/query'].get.parameters[0].in")` 这类断言能抓到"参数名对但位置错"（`@Parameter` 挂错、隐式绑定不进文档）；②**错误出口要断响应体非空**——406 只断言状态码会漏掉"协商失败写不出体"，`assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON)` 才能钉住 handler 必须显式指定 Content-Type。关键用例是 `formDocumentedAsUrlEncodedBody`（`@ModelAttribute` 不加说明会变成 `in: query` 的 `request` 参数，按文档填必然 400）。
  第三轮补的是**坏输入的一致性**：报文 `"workExperiences": null` 与不写同义（归一成空列表，别再让 `isEmpty()` NPE 成 500）；
  `MethodArgumentTypeMismatchException` / `MissingServletRequestParameterException` 各自有 400 出口
  （`?page=abc`、`/api/test/path/abc` 原来都是 500）。这两个异常都不是 `MethodArgumentNotValidException`，
  没有专门 handler 就会掉进 `Exception` 兜底；`requiredType` 为 null 的分支用 `MethodArgumentTypeMismatchException` 构造出来覆盖，别记成不可达。
  可作**"给文档端点本身写测试"**与**"异常出口纯单测"**的参考样例：`sameUrlIsSplitByHttpMethod` 断言的不是
  "`/api/methods/profile` 这个路径存在"，而是"这个路径下 `get`/`post`/`put`/`delete` 四个键都在"。
  只断言路径存在的话，退回成单个不带 method 的 `@RequestMapping` 也能过——而那正是整改前的状态，
  一个 url 只挂一个方法，"同 url 多 method"的演示是空的。异常出口侧的关键点：①`GlobalExceptionHandler`
  的七个 handler 全部纯单测覆盖，每条同时断言"HTTP 状态"和"信封 code"，两者分别由 `ResponseEntity.status`
  与 `ApiResult.fail` 写入，改一处忘另一处时状态码和业务码会互相矛盾；②`HttpMessageNotReadableException`
  没有单参构造器（必须 `(String, HttpInputMessage)` 成对），`MethodArgumentNotValidException` 可用
  `BeanPropertyBindingResult` + 手搓 `FieldError` + `new MethodParameter(带 1 个参数的方法, 0)` 纯单测造出，
  空 bindingResult 正好覆盖"无字段错误"的兜底文案；③`PersonRequest.workExperiences` 默认值必须是空列表而非 null，
  控制器里的 `getWorkExperiences().isEmpty()` 依赖这一点，测试把这个契约钉住。
  另一条边界：`/doc.html` 与 `/webjars/**` 是静态资源，在 DispatcherServlet 映射之外，
  MockMvc 下必然 404，只能在 `RANDOM_PORT` 的 IT 里断言；`docHtmlResourcesReachable` 还会从
  `doc.html` 里正则抠出真实带 hash 的 `webjars/js/app.*.js` 再请求一次，
  用来区分"静态页在"和"静态页引用的资源也在"。
- `asura-caffeine`：已整改完成，50 条纯单元（行覆盖 212/212 = 100%，分支 40/40、方法 76/76）+ 13 条集成（无容器）：6 条注解式缓存 + 7 条 `HttpErrorShapeIT`。后者是真起端口验 404/405/415/400——框架异常会不会被自己的 `@ExceptionHandler(Exception.class)` 吞成 500，只有真端口测得出（直接 new handler 的单测测不到这一层）。
  关键点：①**`@Cacheable` 默认 `sync = false` 就是击穿**——20 线程同时打一个冷 key 会回源 20 次，
  同一模块用原生 `cache.get(key, loader)` 演示的单飞在注解路径上并不成立，必须显式 `sync = true`；
  ②`sync = true` 不能与 `unless` 并用，所以"查不到"要抛异常而不是返回 null（本模块正是这么做的）；
  ③配置的两个 `if`（write / access）写反了单测看不出来，要断到 `cache.getNativeCache().policy()`
  上的 `expireAfterWrite()` / `expireAfterAccess()` 才抓得住；
  ④`CacheStats.hitRate()` 零请求时返回 1.0，监控里必须自己判 `requestCount == 0`。
  第三轮语义审计补了 12 条：`BizDataControllerTest` 8 → 13（缺 `userId` 400 不是 500、脏字段被拒且不写缓存、
  手动写缓存 key 与 body 不一致 400、坏 JSON/类型错 400、未知路径 404 与方法不支持 405 的统一形状），
  并新增 `GlobalExceptionHandlerTest` 7 条逐条钉住每个出口。`CacheAnnotationIT` 由"返回 null"改为
  "抛 404 且不写缓存"——`@Cacheable` 抛异常本来就不会产生缓存写入，"空值不缓存"从此是结构性的。
  第八轮（4.6.151）补的两条口径：**错误响应不设 `Content-Type` 时，`Accept` 不兼容会把 404 退化成
  500 + 0 字节**（Spring 写 body 前再协商一次，失败后 `sendError(500)`，服务端日志里是
  `Failure in @ExceptionHandler`）——`body()` 统一 `contentType(application/json)` 才修掉；
  **406 自己那条也必须返回 `byte[]`**，返回 `ResponseEntity<ApiErrorResponse>` 结果一样是 500。
  另外兜底 500 原来没有 `log.error`，类上也没有 `@Slf4j`：响应里唯一的线索被拿掉了，服务端一条日志都没有，
  这条用 `OutputCaptureExtension` 钉住（单测即可，不需要 Spring 上下文）。
  测试类分布：`CaffeineCacheConfigTest`(4) + `UserRepositoryTest`(3) + `GoodsRepositoryTest`(2) +
  `UserCacheServiceTest`(6) + `CacheMonitorControllerTest`(4) + `BizDataControllerTest`(8) +
  `AsuraCaffeineApplicationTest`(3)，`CacheAnnotationIT`(5) 集成。
  可作**"缓存类测试别被常量骗过去"**的参考样例：
  ①**`CacheStats.hitRate()` 在零请求时返回 1.0**，不是 0、不是 NaN。监控测试必须在"一次请求都没有"的
  缓存上断言，否则永远发现不了"刚启动显示 100% 命中"这个误导。构造这个前提只能手工 `new` 一个
  `CacheManager`——走 `@SpringBootTest` 的话上下文被别的测试类复用，缓存里早就有数据了。
  ②**`unless = "#result == null"` 要根据"存不存在查不到的情况"来测**。原仓储用 `computeIfAbsent`
  给任何 id 都造用户，于是这条 unless 从没生效过、也测不出来。先用 `store.get()` 让"查不到"真实存在，
  再断言"同一个不存在的 id 查两次，回源计数是 2"——停在 1 就说明空值被缓存了。
  ③**共享上下文的缓存测试必须先重置**。`@BeforeEach` 里清缓存 + 归零 `loadCount` + 恢复被
  `@CacheEvict` 删掉的数据，三件事缺一不可，否则断言成立与否取决于用例执行顺序。
  ④**接口层的 404 要用 MockMvc 测**，`@SpringBootTest(webEnvironment = NONE)` 测不到
  "空 body + 200 还是 404"这种差异——而这正是整改前的问题所在。
  ⑤**`recordStats` 是开关，要用测试钉住**：关掉后 `requestCount` 必须为 0，否则"监控里全是 0"
  会被误判成"没流量"。
  ⑥**"非本实现"的分支只能手工造**。`CacheMonitorController` 里 `instanceof CaffeineCache` 的假分支，
  `CaffeineCacheConfig` 永远产不出来——得往 `SimpleCacheManager` 里塞一个 `ConcurrentMapCache` 才走得到。
  ⑦**中断类用例不要"睡一会儿再 interrupt"**。时机不可控，快慢机上时中时不中；改成子线程里先
  `Thread.currentThread().interrupt()` 再调被测方法，`Thread.sleep` 一进入就抛，`catch` 稳定命中，
  再断言"数据照常返回且 `isInterrupted()` 仍为 true"。
- `asura-disruptor`：已整改完成（41 条单元 + 10 条集成），错误出口这半边另有 `GlobalExceptionHandlerTest`(8)
  与 `DisruptorEndpointsIT` 新增的四条真 Tomcat 断言（404 断"没有 `timestamp`/`path`"、406 断"body 不为空"）。
  下面这些是第三轮的口径，`MessageProcessingTest`(3) + `DisruptorConfigTest`(3) +
  `DisruptorPipelineTest`(3) + `DisruptorControllerTest`(7) 单元，共 16 条。
  可作**"并发/时序类测试怎么写才不 flaky"**的参考样例：
  ①**别对"第几次被拒"做假设**。原用例是"buffer 4、发 4 条、第 5 条必被拒"，它隐含"消费者一个字都没取走"
  这个前提——消费者可能在两次 publish 之间取走第一条、让一个槽提前释放，慢机器上就偶发失败。
  现在是一路发到抛异常为止，只断言"确实被拒了，且被拒前写入不超过环容量"。
  ②**"异常后链路不中断"要单独测**。Disruptor 默认的 `FatalExceptionHandler` 会让消费者线程直接退出，
  之后消息全堆积且接口看不出来。用例让第 3 条消息抛异常，断言 4/5/6 仍被消费——
  只测"正常路径全消费"发现不了这个默认行为。
  ③**429 走真机很难构造**（1024 的环、消费又是纯计数，压不满）。把断言拆成两半：
  `bufferFullMapsTo429` 直接调 handler 验证映射规则，`rejectsWhenFull` 用 buffer 4 验证缓冲区真的会满。
  这比写一个"并发压测然后期待 429"的用例稳定得多。
  ④**配置校验值得测**：环大小非 2 的幂不会抛异常，只会让 `sequence & (size-1)` 取到错的槽，
  表现为偶发丢消息。`DisruptorConfigTest` 直接调 `messageDisruptor(...)` 断言启动失败，
  不需要起 Spring。
- `asura-hutool`：已整改完成，`HutoolDemoServiceTest`(20) 纯单元 + `HutoolDemoControllerTest`(17)
  接口 + `GlobalExceptionHandlerTest`(6) 出口形状，共 43 条（另有 `AsuraHutoolApplicationTest` 4 条），合计 47。
  ⑤（第四轮新增）**406 的 body 会是空的，只有真发一次 Accept 才看得见**。
  `curl -H 'Accept: text/plain' /api/hutool/summary` 整改前回 `406` 且响应体为空：错误响应的媒体类型是
  `application/json`，客户端又声明只收 `text/plain`，协商二次失败，框架干脆什么都不写。断言要落在
  `content().string(containsString(...))` 上——只断言状态码 406 的用例对这种缺陷是瞎的。
  ⑥（第四轮新增）**"没拦 Exception"不等于"只拦 400"**。这个 handler 只接 IAE 与漏参时，
  脚本判它没有缺口（4xx 不会被洗成 500），但 404/405 实际落到了 Spring 默认响应，
  与 400 是两套形状、`error` 还是英文。判定标准要加一条：**同一接口的所有错误必须是同一形状**，
  并用 `jsonPath("$.timestamp").doesNotExist()` 钉住，防止哪天又被框架默认响应接管。
  可作**"第三方工具库不报错但答案是错的"**的参考样例：
  ①**验证「脏输入被静默修正」要先探边界再写断言**。`DateUtil.parse("2026-13-45")` 不带格式时
  不抛异常，返回 2027-02-14；带格式参数才抛 `DateException`。这类行为不能靠读文档确定，
  值得先用 jshell 或一个 `main` 方法把 `2026-13-45`、`2026-02-30`、`abc`、`""`、`" 2026-12-01"`、
  `"2026-1-1"` 全试一遍，再决定断言写"抛异常"还是"返回某个值"。同模块的
  `rejectsMaskingInvalidMobile` 也是这么来的（`mobilePhone("123")` 返回 `"123"`）。
  ②**异常类型要单独确认**，不要假设它是 `IllegalArgumentException`。`DateException`、
  `CryptoException` 都是 `RuntimeException` 的直接子类，全局 handler 按 IAE 拦不住 → 变成 500。
  所以接口测试里必须有一条 `expect(status().isBadRequest())` 钉住"这是 4xx 不是 5xx"。
  ③**脱敏失败也不能漏原值**。`maskRejectsInvalidMobile` 除了断言 400，还断言响应体
  `not(containsString("123"))`——否则错误消息里带出原值，脱敏就白做了。
  ④**正确性边界和容错边界是两回事**。同一个身份证号：`/mask` 用形状校验（脏数据也要遮），
  `/validate?type=citizen-id` 用 `isCitizenId`（算校验位，脏数据判 false）。
  测试要分别覆盖，并说明"`...1234` 能遮但不能过校验"这个差异，否则后人会以为其中一个是 bug。
  ⑤**启动期校验用 `new Service(props)` 直接测**，不需要起容器：把 `aes-key` 设成过短、
  `worker-id` 设成 32，断言抛 `IllegalStateException` 且消息里有配置项名。
- `asura-jackson`：已整改完成，`JacksonConfigTest`(19) + `JacksonHttpLayerTest`(22) +
  `GlobalExceptionHandlerTest`(16) + `AsuraJacksonApplicationTest`(3) 单元，`JacksonWiringIT`(2) 集成，共 60 条。
  ⑥**框架 4xx 要逐个断"形状"，不能只断状态码**。整改前 `JacksonHttpLayerTest` 里那条 404 用例只有
  `status().isNotFound()`——它绿灯了整整三轮，而实际响应是 Spring 默认的
  `{timestamp,status,error:"Not Found",path}`，与同接口 400 的 `{error,message}` 完全两套。
  现在四条都断 `jsonPath("$.error").value("not-found")` 之类的**判别码**，再加
  `jsonPath("$.timestamp").doesNotExist()`：默认响应一回来它必挂。
  同时补上 406——`/mapper/person` 只产出 `text/plain`，客户端只收 JSON 时错误响应自身协商失败、
  body 为空，所以 handler 返回 `byte[]`，用例断言 body 里能读到 `not-acceptable` 与 `text/plain`。
  可作**"同一份数据两条链路，测试要断言它们相等"**的参考样例：
  ①**"两套栈是否一致"要用逐字符相等断言**，不能各测各的。`assertThat(viaHttp).isEqualTo(viaMapper)`
  一条顶十条——任何一边改了格式它都会挂，而分别断言"包含 `2026-12-07 10:30:00`"的话，
  两边一起退化成 ISO 也发现不了（本模块整改前就是这样）。
  ②**再加一条"输出能回灌给输入"的用例**：把 `/mapper/person` 的响应当 body POST 给 `/http/person`，
  断言 200。这条比逐字符相等更贴近真实故障——上游就是拿序列化结果当报文发过来的。
  ③**反向断言比正向断言更值钱**。`rawClassLosesGenericType`（`ApiResult.class` → `data` 是
  `LinkedHashMap`）、`plainWriteDropsTypeField`（直接 `writeValueAsString(list)` 丢了 `type`）
  钉住的都是"做了会错"的做法。这类断言平时看不出价值，等有人"顺手简化"掉
  `writerFor(TypeReference)` 时立刻生效。
  ④**错误消息要断言"不含什么"**。`emptyBodyGivesReadableError` 除了断言 400 和"请求体不能为空"，
  还断言 body 里 `doesNotContain("org.asura")`、`doesNotContain("echoPerson")`——
  否则 Jackson 默认消息里的完整方法签名会静默存在，测试全绿但实现细节一直在外泄。
  同理坏 JSON 那条断 `doesNotContain("byte offset")`。
  ⑤**配置带来的输入限制要写成断言并加注释**。`dateRejectsIsoInput` 断言标准 ISO 输入返回 400，
  注释里写明"这是 `spring.jackson.date-format` 的代价"——不写就会有人当成 bug "修"掉，
  一改就把线上报文的兼容性破坏掉。
  ⑥**"同一份非法输入两边结果不同"是最值得搜的缺陷形状**。第三轮把
  `2026-02-31 10:30:00` 分别喂给 `localDateTime` 与 `date`，断言两者都拒绝——改之前一个是
  `2026-02-28`、一个是 `2026-03-03`，都返回 200。写测试时**先把两个结果打印出来对比**，
  比逐个字段猜"这里会不会有问题"有效得多。
- `asura-tree`：已整改完成，60 条纯单元（行覆盖 194/194 = 100%，分支 144/144，方法 42/42，类 9/9）+
  5 条集成（纯内存结构、无需容器，但错误形状必须真端口才能验）。
  测试类分布：`TreeBuilderTest`(14) + `TreeQueryServiceTest`(12) + `TreeControllerTest`(12) +
  `GlobalExceptionHandlerTest`(16) + `TreeNodeTest`(2) + `AsuraTreeApplicationTest`(3) + `TreeErrorShapeIT`(5)。
  ③（第四轮新增）**同一个接口不能有两套错误形状**。整改前 400 回 `{error, message}`，
  404/405/415 却是 Spring 默认的 `{timestamp, status, error, path}` 且 `error` 为英文 `Not Found`——
  前端得为"哪种错误"写两个分支。四条出口收进同一个 advice、类上加 `@Order(HIGHEST_PRECEDENCE)`
  之后形状才统一；`timestamp` / `path` 用 `jsonPath(...).doesNotExist()` 钉住，防止哪天又被框架默认响应接管。
  ④（第四轮新增）**Jackson 的英文诊断不要原样透给调用方**。`Unexpected character ('b' (code 98))`、
  `(token JsonToken.START_ARRAY)` 这类文本既不是中文也没给调用方可行动作，按根因是否来自 Jackson
  统一换一句话；判定要按包名前缀（`tools.jackson.` 与 `com.fasterxml.jackson.`）走，因为 Boot 4 已换成
  Jackson 3 而 classpath 上 Jackson 2 还活着，写死任一个都会漏。
  可作**"测试先证明 bug 存在、再改代码"**的参考样例：
  ①**先写红再写绿，别先改代码再补测试**。剪枝丢子树那个 bug 是先用 `root01 > plan01(plan) > file01(file)`
  查 `type=file` 出一条断言"应返回 1 个节点"，跑出 `Expected size: 1 but was: 0` 才确认的。
  反过来先改代码、发现测试"正好过了"，就永远不知道原实现到底错在哪、哪个输入触发它。
  ②**断言要照实际行为写，不能照"我以为"写**。本轮 3 条接口测试第一次全红，原因不是代码错，而是三条断言都是猜的：
  `null` body 期望 200 实际 400（`@RequestBody` 是 `required=true`）；`{"folderId":123}` 期望 400 实际 200
  （Jackson 默认把数字强转成字符串）；`root01.children` 期望 3 实际 1（层级看错，3 个孙子挂在 `folder01` 下）。
  处理原则：语义问题是改代码（`isFolder` 那处），行为约定问题是改断言并在注释里写清"这是谁的默认值"，
  **绝不为了迁就断言去动全局配置**——`ALLOW_COERCION_OF_SCALARS` 一收紧，整个仓库的接口行为都变了。
  ③**排序断言要落在"可解释的顺序"上**。本模块用 `Collator(CHINA)` 按中文名排，实测是
  `模版01(m) → 文件01(w) → 文件夹0101(w)`，和按 id、按拼音全拼、按码点序的结果都不同。
  断言时顺手在注释里写下"为什么是这个顺序"，否则下一个人只会认为这条断言莫名其妙，
  改排序时直接删掉它。
  ④**派生方法会被静默序列化**。`TreeNode.isFolder()` 只是 `type == "folder"` 的便捷判断，
  却让响应多出一个 `folder` 字段。整改后删掉该方法，并加一条断言钉住节点字段集合恰好是
  `id/name/type/parentId/children` 五个——`jsonPath("$[2].keys()")` 或者比 JSON 字符串都行。
  这类"多出来的字段"没人报 bug，但会变成前端不敢删的兼容包袱。
  ⑤**同一份 handler 要在多个模块复用同一套断言**。tree 与 jackson 的 `GlobalExceptionHandler` 逻辑一致，
  两边都断 `doesNotContain("org.asura")` / `doesNotContain("byte offset")` / `doesNotContain("query(")`，
  并断言空 body 归一成"请求体不能为空"。抽公共断言之前先在两处各写一遍，等真的第三次出现再抽。
  ⑥**比较器的"两个方向"要分别射，否则分支覆盖永远差一格**。`TreeBuilder` 排 `null` 名称时
  `leftName == null ? 1 : -1` 的 `1` 只在"缺名节点作左操作数"时才走到；只放一条
  `[null, 甲]` 的输入，`List.sort` 只会以 `(甲, null)` 调比较器，另一边永远空着。补一条反过来放的数据即可。
  ⑦**走不到的分支是死代码，删掉比 `exclude` 诚实**。`compareId` 里判 `id` 为 `null` 的分支，
  在 `build` 入口校验过 `id` 非空白之后永远不成立；这类分支留在代码里，只会让人以为"这里可能为 null"，
  实际上把不变量读错了。删掉并在 javadoc 里写明"能走到排序的节点 id 已校验"，比加 `@Generated` 干净。
  ⑧（第五轮新增）**`Error` 不是 `Exception`，"有兜底"是假象**。深链爆栈时抛的是 `StackOverflowError`，
  任何 `@ExceptionHandler(Exception.class)` 都接不到，请求线程直接消失、日志里只有一行 `StackOverflowError`。
  测这类问题不能只看"接口返回了什么"，要断言**抛的是哪种类型**：`deepChainFailsFastWithoutStackOverflow`
  断言 `IllegalArgumentException`，如果哪天有人把上限去掉，这条会变成 `StackOverflowError` 而失败。
  另注意 `assertThatThrownBy` 对 `Error` 同样有效，不必特意用 `catch (Throwable)`。
  ⑨（第五轮新增）**能直接调 handler 的测试，看不见"框架再把响应写一遍"**。
  `GlobalExceptionHandlerTest` 里四条出口的 `ResponseEntity` 都有 body，看着完美；真起端口才发现
  `Accept: application/xml` 时 `Content-Length: 0`。一条 `@SpringBootTest(RANDOM_PORT)` 的 IT 才能钉住：
  断言 `getContentType()` 与 body 内容同时非空。反过来，只有 IT 也漏——IT 断言不了"handler 的文案"，两者都要留。
  ⑩（第五轮新增）**覆盖率的"最后三个分支"往往藏在缓存命中路径**。`checkDepth` 加了 `depthOf` 记忆化后，
  `continue`（节点已算过）与 `value > deepest` 的假分支都不会在"父在前、子在后"的顺序数据里出现；
  只有把扁平列表写成子在前、父在后（`n1→n0, n2→n1, n0→null`）才会走到。这类分支不用专门造怪异数据，
  现实中"从数据库 `select` 出来不保证顺序"就是这个形状。
- `asura-hazelcast`：已整改完成（第二轮 4.6.172），25 条单元（`CounterServiceTest` 6 + `CounterControllerTest` 9 +
  `AsuraHazelcastApplicationTest` 3 + `AsuraHazelcastNodeApplicationsTest` 4 + `ApiExceptionHandlerTest` 3，
  行覆盖 84/84 = 100%、分支 17/18、方法 32/32、类 9/9）+
  `HazelcastContextIT`(3) + `ClusterShareIT`(3) 集成。可作**"测分布式语义、别让假分布式变假绿"**的参考样例：
  ①**最危险的是"每个用例都绿"**。单机配置下两个进程各自是独立集群，所有接口返回 200、日志全正常，
  漏掉的只有"B 读不到 A 写的值"——而没有任何用例跨节点读，就永远发现不了。所以必须有 `ClusterShareIT`：
  两个实例、A 写、B 读，断言值相同但 `member` 不同；单机 `size=1` 这个状态本身也要断言，它是"没连上"的唯一信号。
  ②**测试不能抢应用的端口**。`Hazelcast.newHazelcastInstance()` 无参调用会去抢默认 5701，开发机上和真在跑的实例
  必然冲突，表现为"谁先跑谁成功、后跑的失败"。单元测试用 67xx、集群测试用 68xx，都配随机集群名并关掉组播与
  TCP-IP 发现，才与真机隔离。
  ③**集群组建是异步的，禁止 `Thread.sleep` 后直接断言**。先轮询 `getMembers().size() == 2` 再往下走；
  IT 里用的是 `awaitTrue(condition, timeout)` 这种带超时的轮询，超时抛 `AssertionError` 而不是让断言随机失败。
  ④**原子性要用并发数字钉住**：两个节点各 `merge` 100 次、结果必须是 200。只测"能加一"的话，
  把 `merge` 换成 `get` + `set` 也照样绿，而那正是丢计数的写法。
  ⑤**405 是刻意断言的**：整改前 `@RequestMapping` 不带 method，GET 打到自增接口会真的把计数加一。
  `methodIsDeclared` 断言 405，钉的是"方法上声明了 method"这件事，不是"路径存在"。
  ⑥**多入口模块的测试必须指定 `classes`**：模块里有 3 个 `@SpringBootApplication`（主类 + 模拟两个节点），
  不写 `@SpringBootTest(classes = AsuraHazelcastApplication.class)` 就报
  "Found multiple @SpringBootConfiguration annotated classes"。
  ⑦（第二轮新增）**"删一个不存在的东西"必须单独断言**。`reset` 从 `set(name, 0L)` 改成 `computeIfPresent` 之前，
  `resetKeepsKeyAlive` 这条用例一直是绿的——它只测"已存在的 key 清零后仍是 0"，而 `set` 对已存在的 key 行为完全正确。
  漏的是"DELETE 一个从没出现过的名字会把快照污染成 `{"ghost":0}`"，只有 `resetDoesNotCreateMissingCounter`
  同时断言 `containsKey == false` 和 `snapshot() 不含该 key` 才能钉住。**幂等性要用"不存在"这一侧去测**，
  测"存在"那一侧永远测不出多写。
  ⑧（第二轮新增）**异常处理器要按"真实异常的父类"去测，别信类名**。`HazelcastInstanceNotActiveException`
  听名字像 `HazelcastException` 的子类，实际 `extends IllegalStateException`，第一版 `@ExceptionHandler(HazelcastException.class)`
  在单测里直接穿成 `ServletException`（提示信息是 500 而不是 503）。写 advice 的测试时，异常实例必须是
  **运行时真的会抛出来的那个类型**，而不是"看起来属于这一族"的类型。
  ⑨（第二轮新增）**没有 `@RequestBody` 的接口，HTTP 层打不出 415**。这个模块所有接口都不收 body，
  415 分支只能通过直接调 `handleExceptionInternal(...)` 覆盖；同包测试可以直接访问 `protected` 方法，
  不需要反射。同一份 handler 因此有两类测试：`MockMvc` 测"真的走 HTTP 的 404/405/406"，
  直接调测"HTTP 打不出来的 415 与兜底分支"。
  ⑦**删资源文件后跑测试前必须 `clean`**：`target/classes` 里残留的 `application-dev.properties`
  会把 `server.port` 覆盖回 8080，表现为一个跟代码毫无关系的"端口被占"。
  ⑧**双节点启动类用 `mockConstruction(SpringApplication.class)` 测**：真跑会去抢 5701/5702，
  与开发机上真在跑的实例冲突；拦下来断言 `setAdditionalProfiles("a1"/"a2")` 与 `run(args)`，
  既不必起服务，又顺手守住"别改回 `System.setProperty("spring.profiles.active", ...)`"——后者是 JVM 全局属性，
  同 JVM 里跑两个节点会互相覆盖。
- `asura-guava`：已整改完成，14 条单元（行覆盖 43/43 = 100%，分支 8/8）+ `GuavaLimitFlowIT`（2 条，MockMvc，无容器），
  可作为**"时间敏感的限流用例怎么写得确定"**的参考样例：①断言"被限流"不能靠"连打几次总会打空"——
  速率 2 个/秒、最多等 500ms 时，再生周期恰好等于等待上限，连打十几次仍然次次放行；
  单测用 `ReflectionTestUtils.setField` 换成一个 `RateLimiter.create(0.0001)` 的实例（且先空取一次用掉
  Guava `SmoothBursty` 白给的第一个令牌）才真正进得了拒绝分支；②IT 里则用"最多循环 N 次、一旦 429 就停，
  期间每次断言 200"的写法，既不依赖机器速度，也不放过"永远 200"的错误实现。
- `asura-redis`：已整改完成（第二轮，1.3.0），94 条单元（`RedisKeysTest` 9 / `AsuraRedisPropertiesTest` 11 / `RedisConfigTest` 5 /
  `CacheInvalidationListenerTest` 4 / `OrderRepositoryTest` 6 / `CacheAsideServiceTest` 11 / `IdempotencyServiceTest` 8 /
  `LeaderboardServiceTest` 8 / `RateLimiterServiceTest` 8 / `CacheInvalidationPublisherTest` 3 / `OrderQueryServiceTest` 3 /
  `RedisDemoControllerTest` 16 / 启动类，行 341/341、分支 116/116、方法 90/90）+ 6 个 `*IT`（17 条，`redis:7-alpine`），
  可作为容器基座范式的参考样例。三条值得抄的经验：①**缓存策略的分支要按"错了会怎样"写断言**——
  空值标记必须走短 TTL（写回 30 分钟等于把不存在的订单钉死半小时），锁被占用时必须"等待后复用"而不是"重复回源"；
  ②**超时降级不要用 `Duration.ZERO` 测**——循环体一次都不进，等于没测 sleep 与尾部兜底，用 30ms 让它真等一轮；
  ③Mockito 对 `void` 方法只能用 `doThrow(...).when(mock).method(...)`，`when(...)` 形式编译期就报"不允许使用空类型"。
  第二轮补的是**"时长和分数这类数值参数的边界"**：④限流窗口写亚毫秒（`Duration.ofNanos(500_000)`）能过 `isZero/isNegative`
  校验，但 `toMillis()` 截断成 0，脚本里 `PEXPIRE key 0` 直接把计数器删掉——每次请求都从 1 开始，限流静默失效；
  现在按 `toMillis() > 0` 校验，单测断言"脚本一次都没发出去"。⑤`default-ttl`/`null-marker-ttl`/`rebuild-lock-ttl`/
  `caches.<name>`/幂等 TTL 统一在 setter 上按毫秒校验：0 在 Redis 侧是 `SET PX 0` 报错或"写进去立刻过期"，
  错误信息都不指向 YAML 那一行。⑥`LeaderboardService.trim(keep < 0)` 会把 `removeRange(0, -(keep+1))` 变成
  `removeRange(0, 0)`——只删最低的一条，越清理越少且不报错；`increment` 的 NaN/Infinity 让 Redis 回
  "resulting score is not a number"，同样不指向入参。⑦`RedisKeys` 与前缀规范化原本两处实现，慢慢分叉后
  "配置能启动、key 带空格"，现在属性类直接委托 `RedisKeys`。
- `asura-redis-jedis`：已整改完成（本轮 4.6.155 收的是"下界校验漏了入口"与"404 零字节"），
  53 条单元（`CacheServiceTest` 6 / `CounterServiceTest` 13 / `RedisControllerTest` 11 /
  `RedisConfigTest` 4 / `CounterKeyTest` 4 / `ApiExceptionHandlerTest` 14 / 启动类，行 155/155、分支 38/38 全 100%）
  + `RedisDemoIT` 9 条 + `HttpErrorShapeIT` 12 条（`redis:7-alpine`）。
  **校验要落在所有入口，不能只落在记得的那个**：`/cache` 的 `ttlSeconds <= 0` 早就挡了，
  `/counter` 的同一个参数漏了一轮，结果 `?ttlSeconds=0` 是 200 + `value=1`——Lua 里 `INCR` 刚写、
  `EXPIRE 0` 当场删 key，计数永远从 1 开始，客户端每次看到的都是"自增成功"。
  **Redis 的上界也会变成 500**：`EXPIRE` 内部按毫秒判上限，超了回 `ERR invalid expire time`，
  兜底处理器把它翻成"服务器内部错误"；按 `Long.MAX_VALUE / 1000` 在校验层拦掉。
  **`limit=0` 不是"不限流"而是"永远拒绝"**：固定窗口内第 1 次就超限，接口恒 429。
  **写进 Redis 的 `null` 等于没写**：`{"value":null}` 存成字面量 `null`，读回来 `Optional.ofNullable` 判成未命中，
  写 200 / 读 404，`keys` 里还看得见这个 key——排查时最容易被误导的一种。
  **`ResponseEntity.notFound().build()` 是零字节 404**（`check-controller-4xx.sh` 盯着这个形状）：
  改成抛 `CacheMissException` 交给 advice，模块同时从 `controller-4xx-baseline.txt` 移除。
  4.6.134 补齐它缺失的错误出口：此前一条 `@ExceptionHandler` 都没有，`ttlSeconds:1.9` 走 Boot 默认错误页
  并把整条堆栈写进 `trace`、`-5` 打到 Redis 变 500、`0` 被当成"不过期"静默永久缓存。
  两个参考样例：①**Lua 与 TTL 必须跑真 Redis**——mock 能证明调用了 `execute`，证明不了脚本语法和过期时间；
  ②**"调用形状"也能单测**——KEYS 带没带前缀、ARGV 是秒还是毫秒、脚本 `getResultType` 是不是 `Long`、
  四个序列化位置各是什么类型，这些 mock 下全能钉住，而且错了在真 Redis 上一样错。
- `asura-ssl`：已整改完成（第二轮 4.6.171），14 条纯单元（行覆盖 42/42 = 100%，分支 8/8、方法 13/13、类 5/5）+
  `HttpsEchoIT`(2) + `ConnectorRedirectIT`(2)（`RANDOM_PORT` / `DEFINED_PORT` 真起 Tomcat），
  可作为**反向断言**的参考样例：除了"配了信任库能通"，还要断言"默认信任库必须握手失败"——
  只有正向 200 的话，"信任所有证书"的写法同样能过。单元侧守的是同一类回退：
  `SslConfigTest` 要求口令错/信任库缺失时抛 `IOException`（不是给个空上下文），
  `RestConfigTest` 用反射断言 `RestTemplate` 里那个 `SSLContext` 就是注入的那个
  ——默认 `RestTemplate` 也能发 HTTPS，只断言"bean 非 null"发现不了回退。
  另一条小坑：`SSLContext#getSocketFactory()` 每次调用返回**新实例**，断言要落在类型与
  "不是 JDK 默认那一份"上，`isSameAs` 必然失败。
  第二轮补的两条都属于"配置看着对、行为不对"：①**两个 connector 的 `redirectPort` 要指向真正的
  HTTPS 端口**——Tomcat 的 `Connector` 默认 `redirectPort=443`，Boot 从不为它做任何事；HTTPS 跑在 8146 时，
  一旦出现 `requiresSecure()`/`CONFIDENTIAL` 约束，Tomcat 把明文请求重定向到 `https://host:443`，
  那里没有监听，浏览器只显示"拒绝连接"。断言方式是在 IT 里从 `TomcatWebServer.getTomcat().getService()
  .findConnectors()` 取运行时 connector，断言 `getRedirectPort()` 等于主端口——这条只有真起 Tomcat 才测得到，
  `SslConfigureTest` 的纯单元只能验 customizer 把 443 改成了 8146。
  ②**出站 `RestTemplate` 必须有超时**——`SimpleClientHttpRequestFactory` 默认 0 = 无限等，
  对端接了连接不回包就把调用线程永久挂住。这条**没法用 getter 断言**（Spring 7 的工厂没有超时 getter），
  只能从行为验：单测里起一个 `ServerSocket` 只 `accept` 不说话，1s 超时的请求必须抛
  `ResourceAccessException`（根因 `SocketTimeoutException`）且在 5s 内返回，`@Timeout(20)` 兜住"没超时就挂死"。
  一个可复用的写法：`ConnectorRedirectIT` 的端口用 `ServerSocket(0)` 现取、经 `@DynamicPropertySource`
  注入 `server.port`，不能留 `server.port=0`——那样 `SslConfigure` 读到的端口是 0，`redirectPort` 对不齐，
  测试会退化成"断言 443 等于 443"的自证。
- `asura-rabbitmq`：已整改完成（第三轮起 82 条单元，含 404/405/415 出口与配置下界），`RabbitTopologyConfigTest`/`IdempotencyStoreTest`（6 条单元）+
  `OrderFlowIT`/`PublishFailureIT`/`DeadLetterIT`/`FanoutIT`（7 条集成，`rabbitmq:4-management`），
  可作为"失败路径也要测"的参考样例：死信、路由不到、消费幂等都各有断言。
- `asura-kafka`：已整改完成（第八轮 4.6.132 复验，1.4.0），**70 条单元** + **12 条集成**，
  单测行 200/200、分支 56/56、方法 58/58、类 16/16（全 100%）。
  **第八轮（未知字段 · 第 3 家）**：Jackson 3 把 `FAIL_ON_UNKNOWN_PROPERTIES` 的默认值从 true 改成 false，
  这家又没显式配过，于是 `POST {"itemNam":"键盘"}` 回 **202**、落一条 `itemName=null` 的事件，
  消费端 NPE 进死信——拼错一个字母全链路都"成功"。现在 yml 显式打开，`ApiExceptionHandler` 把
  `UnrecognizedPropertyException` 翻成 400 并把字段名放进 `field`（按类名 + 反射取，因为 Jackson 2/3
  的包不同、类型不兼容）。两个测试坑：standalone 的 MockMvc 没有 `spring.jackson.*` 配置与 `ProblemDetail`
  mixin，既测不出 400、`field` 也不会平铺，只能靠真端口 IT 验。第四轮补的两条：①**每个可能出现的 4xx 都要显式接住**——这家唯一没接的 415
  会穿过 advice 落到容器 `/error`，body 变成 `{timestamp,status,error,trace,message,path}` 且**带完整堆栈**
  （本机实测从 Spring 一路到 `Thread.run`），`ApiErrorSemanticsIT` 因此加了一条"415 的 body 里不能出现
  `org.springframework`/`at java.base`"的断言；②`Accept: application/xml` 打 4xx 必须有非空 body——用裸
  `HttpClient` 而不是 `RestClient`，后者会把 406 提前消化掉，测了个寂寞。
  更早的第二轮补的是**错误语义**：整改前只有一个 `@ExceptionHandler(Exception.class)`，
  空 body、坏 JSON、`quantity:"abc"`、未知路径、错误方法统统回 500；现在按"调用方该怎么办"分六类出口
  （503 可重试 / 400 改请求 / 404、405 改 URL 或方法 / 500 才是服务故障），并加了 `@Order(HIGHEST_PRECEDENCE)`
  防止被 Boot 的 `ProblemDetailsExceptionHandler` 顶掉。另一条只在真实 broker 停掉时才暴露的缺陷：
  `KafkaTemplate.send()` 在 broker 不可达时会**同步**抛 `org.springframework.kafka.KafkaException: Send failed`
  （先阻塞 `max.block.ms`，默认 60s），原来的 `catch (TimeoutException/ExecutionException)` 接不住，
  表现为"请求挂满一分钟 + 500"。现在 `max.block.ms` 压到 5s、异常转 `OrderEventPublishException`（→503），
  实测 5.1s 返回 503。
  两类资产可复用：`web/ApiErrorSemanticsIT`（`@SpringBootTest(RANDOM_PORT)` + `RestClient`，真端口断言
  400/404/405/202，专门抓"advice 优先级被顶掉"这类 `standaloneSetup` 看不见的问题）；
  `OrderStatsTopologyTest`（`TopologyTestDriver` 不起 broker，`KafkaErrorHandlingConfigTest`/`KafkaTopicConfigTest`
  用反射与直接调用钉住"配错也不报错"的配置）。原有资产：
  可作为"嵌入式 broker 范式"、"等分区分配"与**配置类怎么测**的参考样例：`DefaultErrorHandler`
  的 recoverer/backOff/commitRecovered 不是公开 API，用 `ReflectionTestUtils` 取 `failureTracker` 再断言；
  "某异常不重试"用 `removeClassification(...)` 返回 `FALSE` 验证，并同时断言未登记的异常为 `null`。
- `asura-elasticsearch`：已整改完成（第八轮 4.6.133 复验，第十五轮 4.6.280 补变异判据），**106 条单元**
  （`ProductMappingTest` 3 条只校验注解、`ProductSearchServiceTest` 34 条 mock 住 ES 客户端、
  `ProductControllerTest` 18、`ProductControllerDirectTest` 3（直接调方法本体，`@WebMvcTest` 在 PIT 下不构成判据）、
  `ApiExceptionHandlerTest` 34、`ProductSearchRequestTest` 3、`ProductIndexInitializerTest` 4、`ProductViewTest` 1、
  `AsuraElasticsearchPropertiesTest` 4、`ElasticsearchJsonMapperConfigTest` 1、启动类 1；行 283/283 全 100%）+
  `ProductSearchIT`（11 条）+ `HttpEnvelopeIT`（8 条，真打端口验框架 4xx 与业务错同形状），基类 `AbstractElasticsearchIntegrationTest`。
  错误信封的验收口径（4.6.100）：`Content-Type` 必须是 `application/problem+json`、标题是中文、
  `instance` 等于请求路径——只断言状态码会漏掉"框架英文信封"和"空 body"两种。两个参考样例：
  ①**mapping 契约测试**——索引名、Text/Keyword 分工、日期格式都用断言钉住，改错立刻红；
  ②**查询构造测试**——断言关键词落在 `must`、结构化条件落在 `filter`，而不是只看"查询被调用过"。
  注意 Mockito 的两个坑：`thenReturn(hitsOf())` 这种"参数里再 stubbing"会报 `UnfinishedStubbingException`；
  `client.search(Function, Class)` 的 lambda 在 mock 下不会被执行，要 `thenAnswer` 里手动 apply 才能断言请求体。
  ③（第二轮新增）**mock 出来的聚合对象要先说清"我是什么类型"**。`Aggregate` 是 co.elastic 的多态包装，
  业务代码里 `isSterms()` / `isAvg()` 决定走哪条分支；mock 不 stub 这两个方法就默认 false，
  于是断言"聚合读到了两个分类"会莫名其妙拿到空 map——不是逻辑错，是 mock 没把分支打开。
  ④**声明式 Repository 的方法一定要在 IT 里真跑一次**。`findByCategory`、`findByPriceBetween`、`@Query` 里的
  DSL 都是"接口里写着、编译期没人管"的东西：字段名写错、`?0` 占位符写错，单测全绿、上线才发现。
  `ProductSearchIT.repositoryMethodsActuallyWork` 就是为此存在，顺带把"区间是闭区间"也钉住了（`99` 必须命中）。
  ⑤（第三轮新增）**自定义 `@RestControllerAdvice` 不写 `@Order` 会被 Boot 顶掉**。Boot 的
  `ProblemDetailsExceptionHandler` 同样声明了 `MethodArgumentNotValidException` 与
  `HttpMessageNotReadableException`，而不写 `@Order` 的 advice 是 `LOWEST_PRECEDENCE`，
  结果是"校验失败返回 `Invalid request content.`、JSON 解析失败返回 `Failed to read request`"，
  自己写的字段级提示一次都没跑到，且没有任何启动期警告——这种"写对了却不生效"只能靠**真实端口 curl**发现。
  ⑥**同一个 400 不允许两种 JSON 形状**。整改前 `@Valid` 失败与 JSON 解析失败走 Spring 默认体
  `{timestamp,status,error,path}`，`minPrice>maxPrice` 走 `ProblemDetail`——前端没法定同一个错误字段。
  现在 `MethodArgumentNotValidException`→`errors` 映射、`HttpMessageNotReadableException`→可读原因
  （`JsonMappingException` 的 `at [Source: ...]` 要砍掉）、`RuntimeException` 兜底，全走 `ProblemDetail`。
  ⑦**primitive 字段 + `@NotNull` 的组合陷阱**：`record` 里写 `double price` 时，漏传字段会被 Jackson 按
  `Cannot map null into type double`（Boot 4 默认开 `FAIL_ON_NULL_FOR_PRIMITIVES`）拒掉，
  提示是解析错误、点不出字段名；改成 `Double` + `@NotNull` 才有"price: 价格不能为空"。
  ⑧**`Float.NaN` 的得分会被序列化成字符串**。按价格排序时 ES 不计算 `_score`，`getScore()` 返回 NaN，
  Jackson 写出 `"score":"NaN"`，而 DTO 声明的是 `float`——前端按数字解析即崩。归一成 `0f` 才是兑现文档。
  ⑨**同一次 `verify` 会把 `*IT` 跑两遍**：`-Dtest='*IT'` 会同时命中 surefire 与 failsafe，
  两次各起一个 ES 容器；第二次常因上一个容器还在收尾而连不上（`Connection refused`）。
  只跑本模块 IT 用 `-Dsurefire.skip=true -DskipITs=false -Pintegration`，一次即可。
- `asura-flowable`：已整改完成（第三轮），141 条单元（行 682/682 = 100%、分支 158/158 = 100%、方法 167/167 = 100%）+
  `FlowableProcessIT`（14 条行为）+ `ProcessApiIT`（10 条 HTTP，`@SpringBootTest` + `@AutoConfigureMockMvc` 全上下文），
  可作为"流程行为测试"与"不要用 `@WebMvcTest` 切片"的参考样例：真实 MySQL 由 Testcontainers 提供；
  断言落在轨迹（`HistoricActivityInstance`）、变量、实例状态上；HTTP 层只测状态码、错误码和错误体，
  切片测试缺 Jackson/引擎时会退化成 mock 自证。两个 IT 类共用一个库 `it_flowable` + `@DirtiesContext(AFTER_CLASS)`：
  一类一库时第二个上下文会重跑建库与 schema 探测，叠加两套引擎各 30 张 `ACT_*` 表，实测会把 MySQL 掐掉
  （`Communications link failure` → `Connection refused`）；`reuseForks=false` 只在 surefire 生效，管不了 IT。
  引擎异常要自己翻：`FlowableObjectNotFoundException`（查到了但已被别人处理）→ 404，
  其它 `FlowableException`（实例挂起时 `complete`/`claim`）→ 409 `TASK_NOT_OPERABLE`，
  只有 `FlowableTaskAlreadyClaimedException` 才是 409 `TASK_ALREADY_CLAIMED`；
  委派中的任务（`DelegationState.PENDING`）`complete` 前直接判 409 `TASK_DELEGATED`，交回走 `/resolve`，
  非委派任务 resolve 判 409 `TASK_NOT_DELEGATED`。
  三条只有真引擎/真事务才暴露、mock 永远测不绿的语义，都在 `FlowableProcessIT` 里：
  `failedCompleteRollsBackComment`（`@Transactional` 让 addComment 随 complete 一起回滚，否则留下孤儿意见）、
  `claimOnSuspendedInstanceIsNotAlreadyClaimed`（挂起实例下签收不是抢单冲突）、
  `delegatedTaskMustBeResolvedBeforeComplete`（委派 → 409 → resolve 回委派人 → 委派人完成，Flowable 8 拒绝完成 PENDING 任务）。
  未覆盖分支里最典型的是 `TaskQueryRequest.claimed()` 为 null 的情况：true/false 都测了，非空请求 + null 这个组合不会调用
  `taskAssigned`/`taskUnassigned`，漏了就缺一半分支。
- `asura-statemachine`：已整改完成，`OrderTest`/`OrderStatusTest`/`OrderViewTest`（23 条单元）+
  `ApiExceptionHandlerTest`（12 条，四条框架出口各一条 + 4xx/5xx 兜底 + 未知字段点名 + 反射取字段名的三种退化）+
  `OrderApiIT`（14 条 HTTP 行为），可作为"状态机回归测试"的参考样例：核心用例是 `stateSurvivesAcrossRequests`
  ——每个请求都会重新 `acquire` 状态机，若 `restore()` 是空实现，第二次 `PAY` 会被接受，这条立刻红；
  其余覆盖终态拒绝、`allowedEvents` 由转移表推导、未知事件 400、缺字段 400、首尾空白不能绕过订单号唯一性。
  这一轮新增的两条范式值得抄：`whitespaceCannotBypassOrderNoUniqueness`（先建 `NO-WS-x`，再用 `"  NO-WS-x  "`
  建，必须 409——去掉 trim 立刻红）、`unknownFieldIsRejected`（带 `orderNoX` 必须 400 且 `field=orderNoX`，
  关掉 `fail-on-unknown-properties` 就会变成 201，静默吞掉拼错的字段）。
- `asura-liteflow`：已整改完成，84 条单元（9 个节点各测“该留痕/不该留痕”、计价与券规则、库存仓储、
  支付网关、通知网关、审计出口、流程服务接缝、控制器、异常处理器、启动类，行覆盖 392/392 = 100%、分支 74/74、方法 117/117）+ `OrderFlowIT`（6 条链路行为）+
  `OrderApiIT`（11 条 HTTP，含未知字段 400 点名 `isVip`、类型不匹配带 `field`、框架 404/405/415/406 中文标题），
  可作为"编排框架行为测试"的参考样例：把规则下沉到 service 后规则可单测，
  链路只断言"跑了哪些节点、算出什么金额"；关键用例是 `paymentRejectedRollsBackStock`——
  支付被拒后断言库存回到原值、且下一单仍能扣，删掉 `rollback()` 立即红。
  节点单测的做法值得抄：节点取上下文走 LiteFlow 的 Slot，`spy(new XxxComponent(dep))` 之后
  `doReturn(context).when(component).getContextBean(OrderContext.class)`，就能脱离引擎直接调 `process()`；
  验的不是"跑通了"，而是"失败路径上**没有**留痕"（库存没扣成不能打已扣标记，否则回滚会凭空加库存）。
  第二轮补的是**补偿的边界**：`WHEN(notify, audit)` 排在 `payment` 之后，旁路节点任一抛异常都会让 LiteFlow
  逆序回滚——库存还回去、钱却收了，用户重试再扣一次库存再付一次款。两道闸：`NotifyComponent` 自己吞异常并
  `context.markBypassFailed("notify")`（旁路必须降级），`StockComponent.rollback()` 看到 `context.isPaid()` 拒绝回滚
  并 `log.error`（兜住以后往链尾加节点又忘吞异常）。新增 `NotificationGateway`（`demo.notify.fail` 开关）与
  `NotifyFailureIT`：开关打开时下单照样成功、库存保持已扣、`notify` 有留痕——让 `NotifyComponent` 不再吞异常，这条立即红。
  同轮补的第二个口子：`StockService.deduct` 对 0/负数直接拒——底层是 `available - quantity`，负数量会把库存加上去。
  第十二轮（4.6.169）补的是"降级只做了一半"和"有痕迹但看不见"：`WHEN(notify, audit)` 里只有 `notify` 吞异常，
  `audit` 一旦写不进审计表（真实现必然有这一天）就会让整链失败——`StockComponent.rollback()` 因 `paid=true`
  拒绝还库存，接口却 500；抽出 `AuditRecorder` 接口后这条可注入，`AuditComponentTest` 与新增的 `AuditFailureIT`
  （`@MockitoBean` 让 `record` 必抛）分别钉在单测和整链两层。另一半是 `bypassFailures` 只存在 `OrderContext` 里、
  请求一结束就没了：通知网关挂了照样 200、响应里一个字都没有，对账方看不出这张单要补发。
  现在 `PlaceOrderResult`/`PlaceOrderView` 都带 `bypassFailures`，`NotifyFailureIT` 断言 `["notify"]`、
  `AuditFailureIT` 断言 `["audit"]`。顺带统一金额 scale：`discountAmount` 没走折扣时是 `0`（`BigDecimal.ZERO`
  的 scale 0）而同响应的 `originalAmount` 是 `200.00`，`OrderContext.money()` 一律 `setScale(2, HALF_UP)`，
  `OrderContextTest.moneyAlwaysKeepsTwoDecimals` 与 `OrderApiIT` 的原始串断言各钉一次。
- `asura-async`：已整改完成（第六轮 4.6.121 补中文出口、503 的 `Retry-After` 与有界记录器；
  第七轮 4.6.149 补聚合总闸），46 条单元
  （行 194/194、分支 30/30、方法 64/64，全 100%；配置默认值、线程池参数、`AsyncConfigurer` 两个返回值、
  未捕获异常记录、下游模拟、聚合降级、聚合总闸、控制器与异常处理器）+ `AsyncBehaviorIT`（3 条行为）+
  `AsyncApiIT`（6 条 HTTP）+ `AsyncDegradeIT`（1 条降级）+ `AsyncOverallTimeoutIT`（1 条总闸），
  可作为"异步与线程池透传"的参考样例：
  并发、超时、异常这三种"偶尔才出问题"的场景全部可用 `Wait.until` 与计时断言钉住，不启容器、不用 sleep。
  关键用例是 `voidAsyncFailureIsRecorded`（`@Async void` 抛错后 recorder 里必须出现记录，
  删掉 `AsyncConfigurer` 立刻红）与 `TenantContextTest` 里"先 prime 线程再设租户 → 无装饰器读不到"
  （证明 TTL 只在提交时抓快照，不是全局可见）。
  第七轮补的是**总闸**：`orTimeout` 只给物流一路降级，customer/stock 是 `allOf(...).join()` 无限等——
  实测 customer 拖 3 秒接口就等 3.2 秒并返回 200，日志里没有任何告警。现在 `get(overallTimeout, MS)`
  到点抛 `AggregationTimeoutException` → 504。教训：**"某个下游有超时"不等于"这个请求有超时"**，
  局部超时管降级，总闸管这个请求还能不能按时给出答案；`AsyncOverallTimeoutIT` 用
  「customer 2s / 总闸 200ms → 504 且 1.5s 内返回」把两件事一起钉住，改前这条用例永远是绿的。
  **过载路径上有两个容易漏的契约**：①503 必须带 `Retry-After`——只回"请稍后重试"而不说多久，
  客户端只能立刻重试、正好再打满一次（实测 150 并发打满队列时约 1~2 秒排空，取 1 秒保守值）；
  `TaskRejectedException` 的处理方法要从返回 `ProblemDetail` 改成返回 `ResponseEntity` 才带得上头。
  ②失败记录器不能无界：下游全挂时它会连续刷屏，`CopyOnWriteArrayList` 全量累积等于给自己埋 OOM，
  改成"最近 100 条明细 + 总数计数器"，测试断言 150 次只留 100 条而计数仍是 150。
- `asura-completablefuture`：已整改完成（41 条纯单元，行覆盖 167/167 = 100%，分支 40/40）+
  `AggregationApiIT`（6 条 HTTP），可作为**"中断/取消/竞速这三类边界怎么写"**的参考样例：
  ①中断类用例统一"起线程跑、主线程 100ms 后 `interrupt`、`join` 后断言异常类型与 cause"，
  不靠 `Thread.sleep` 赌时序；②"提交后开跑前被取消"用一个单线程池 + 占位任务把第二个任务堵在队列里，
  `cancel(true)` 后再放行，断言业务代码一次都没被调用；③要覆盖"赢家已有人选"这条分支，
  得让两个 future 在注册回调前都已完成——用当场执行任务的 inline `ExecutorService` 才能确定性做到，
  换成真线程池就是抽奖。④**"参数转不过去"也要有人接**：`MethodArgumentTypeMismatchException` 不接时是 400，
  但正文只有英文 `Bad Request`，不说哪个参数错了；接住后 message 是
  "参数 id 需要 Long 类型，收到的是 abc"。20 位数字溢出走的也是这条出口（不是 500，也不是另一套形状）。
- `asura-schedule`：已整改完成（104 条单元、18 条 IT），可作为**"定时任务 + 错误信封"**的双料参考：
  错误出口这半边的要点是——**继承了 `ResponseEntityExceptionHandler` 还不够，标题要逐条覆写**：
  Boot 自带的 `ProblemDetailsExceptionHandler` 也继承它，且 `spring.mvc.problemdetails.enabled=true`
  时它一定在容器里；不覆写就一半中文一半英文，前端按 `title` 判断要维护两套。配套写法的三条：
  ①`@Order(HIGHEST_PRECEDENCE)` 定归属；②单测直接调 `protected` 覆写方法（测试与主代码同包即可），
  不需要起容器；③IT 里断 `title` 与 `detail` 的具体中文，**再加一条"不是英文标题"的反向断言**。
  枚举参数 400 要把合法取值列出来（`只接受：PENDING, DONE, FAILED, DEAD`），
  这是"错误信息能不能被调用方直接使用"的最低标准。
  另一半（Quartz 语义）：`QuartzJobStoreIT`（3 条存储契约，真 MySQL）+ `ScheduleJobIT`（3 条执行行为）+
  `ScheduleApiIT`（8 条 HTTP，含上面那几条错误形状）+ `ScheduleTriggerIT`（1 条 cron 自动触发），
  全部 IT 由 `AbstractScheduleIT` 起单例 `mysql:8.4`、一上下文一库（Quartz 建表会 DROP TABLE，共库会互踩），
  可作为"定时任务"的参考样例：**把时间变成可控输入**——用例里 cron 设成凌晨 3 点（测试期不会触发），
  全部用 `runOnce` 驱动；只有专门验证触发的那一条用 1 秒周期并 `Wait.until`。关键用例是
  `concurrentTriggersAreSerialized`（连续触发两次，`maxConcurrent` 必须为 1，删掉 `@DisallowConcurrentExecution` 立刻红）
  与 `jobIsPersistedInQuartzTables`（查 `QRTZ_JOB_DETAILS` 有行，证明不是 `RAMJobStore`）。
  时区这类"只在换机器后暴露"的缺陷要用绝对时刻断言：`CronTimeZoneIT` 把 zone 配成 `UTC`
  （与开发机 JVM 的 `Asia/Shanghai` 刻意不同），再拿 `CronExpression(UTC).getNextValidTimeAfter(next - 60s)`
  与 `trigger.getNextFireTime()` 比——只断"等于 JVM 默认值"在 UTC 机器上会假绿。
  另外：`cron` 每秒一轮的用例里，`resume()` 之后不能立刻断 `triggerState == NORMAL`，
  恢复瞬间常处在 `BLOCKED`，要先 `Wait.until` 等回 `NORMAL` 再断 `nextFireTime`（这条曾偶发红过）。
- `asura-sse`：已整改完成，`EventReplayBufferTest`/`ConnectionRegistryTest`（7 条单元）+
  `SseStreamIT`（5 条真连接）+ `SseApiIT`（8 条 HTTP），可作为"流式接口"的参考样例：
  用 `@SpringBootTest(webEnvironment = RANDOM_PORT)` 起真实容器，JDK `HttpClient` 读流，
  **读流放独立线程**（`SseTestClient` 的 reader），否则 `readLine()` 会把测试线程挂死；
  等待一律带超时断言。关键用例是 `replayMissedEventsOnReconnect`（断线后带 `Last-Event-ID` 重连，
  必须只补到错过的那条、不重复已收到的）。
- `asura-security`：已整改完成（第四轮 1.4.0 + 第五轮 4.6.114），108 条单元（行覆盖 332/332、分支 90/90） + 26 条 IT（`AuthIT` 8 / `AuthorizationIT` 11 /
  `SecurityFilterChainContextIT` 2 / `SecurityErrorResponseIT` 5），可作为"认证授权"的参考样例。
  第五轮补了两件：**用户名比较统一走 `AccountAccess.isSelf`（忽略大小写）**——
  库里的 `username` 是大小写不敏感的，Java 的 `equals` 不是，实测能绕过自锁保护（`PUT /api/admin/users/ADMIN/enabled` → 200，管理员把自己禁掉）；
  **框架 4xx 中文化**（`handleExceptionInternal`）。特征是"只在真实 MySQL 上出现、单测内存库全绿"，所以这类比较必须有 IT。
  以下为第四轮要点：
  **四个起上下文的测试全部跑在 Testcontainers 起的真实 MySQL 上**，共用一个库，
  所以种子数据必须幂等（`INSERT ... SELECT ... WHERE NOT EXISTS`）——内存库换进程就干净，真库不会。
  单元层**手工签一个 5 分钟前过期的令牌**验证过期分支（以前是负 TTL，`ttl` 加了最小值校验后走不通），不等真实时间；校验规则单独跑
  `Validation.buildDefaultValidatorFactory()`，不启 Spring。IT 用 `RANDOM_PORT` + JDK `HttpClient`
  走完整过滤器链（401/403 的差异只有经过容器才成立，MockMvc 不经过过滤器顺序处理）。
  装配那段最容易"编译过、运行错"的代码（`securityFilterChain(...)` 里十几个 builder 调用）
  由 `SecurityFilterChainAssemblyTest` 直接 `new HttpSecurity` build 出来钉住：不启 Spring、不连库，
  但真的把过滤器链装配了一遍。踩过的坑都在这条路上：Spring Security 7 的
  `AuthorizeHttpRequestsConfigurer` 会从容器里取 `PathPatternRequestMatcher.Builder`，
  用 mock 的 `ApplicationContext` 会一路 NPE，得给一个注册了该 bean 的 `GenericApplicationContext`。
  三个必测项：`wrongPasswordIsRejectedAsUnauthorizedWithoutLeakingUserExistence`（防用户名枚举，两种失败
  的 `detail` 必须逐字相同）、`authenticatedUserCannotReadAnotherProfile`（证明 `@EnableMethodSecurity`
  真的生效，删掉注解这条立刻变 200）、`expiredTokenIsUnauthorizedWithExpiredReason` 与
  `malformedTokenIsUnauthorizedWithInvalidTokenReason`（**title 必须不同**，前端据此选择刷新或重登）。
  第四轮的三个缺陷都是"启动不报错、跑起来业务结果错"，测法值得复用：①令牌缺 `exp` 会 NPE 变 500、缺 `sub` 会
  认证成空主体后一律 403 —— 两种畸形令牌都用 `HmacSHA512` 手工拼 payload（签名和 issuer 都对，只少一个声明），
  断言落在 401「凭据无效」；②`ttl: 15`（裸数字）被当 15 毫秒，登录能成功但半分钟后全 401 —— 现在
  `SecurityProperties` 的 compact constructor 校验 `ttl >= 1s`、`clockSkew <= 5min`，测试直接断言启动失败消息；
  ③`cors.allowed-origins: "*"` 与 `allowCredentials(true)` 冲突，Spring 启动照常、每个带 Origin 的请求 500 ——
  `Cors` 的 compact constructor 拒绝 `"*"`。这里有个覆盖率陷阱：给 `sub` 加 `isBlank()` 判定会让分支永远不覆盖，
  因为 JJWT 0.13 解析阶段就拒掉空白 `sub`，写了就是死代码；覆盖不到的 lambda（entry point / denied handler）
  只能靠 IT，不要为了 100% 硬造单测。
- `asura-modulith-structure`：已整改完成（第二轮 1.3.0；第五轮 4.6.119 补框架出口与 `Location`），76 条单元
  （行 248/248 = 100%、分支 56/56 = 100%、方法 81/81）+ `OrderFlowIT`（4 条）+ `OrderRejectedIT`（2 条）+
  两个仓储 IT（4 + 5 条，跑在 Testcontainers 起的真实 MySQL 上），可作为"模块化单体"的参考样例：
  架构测试是**纯单元测试**，`ApplicationModules.of(主类)` 做字节码分析、不启 Spring，成本几十毫秒；
  但只写 `verify()` 没用——它只查违规不查方向，`inventory` 反过来依赖 `order` 也能过，所以还要断言
  `getDependencies(...).containsModuleNamed("user")` 为真、`containsModuleNamed("inventory")` 为假。
  事件链路的 IT 用 `Wait.until` 轮询数据库等状态落地（**不要 `Thread.sleep`**，异步线程的调度不受控）；
  断言要同时覆盖三件事：订单状态、库存数量、`event_publication` 是否已清空（`completion-mode: delete`
  下清空即"全部投递成功"）。**业务失败（缺货、商品不存在、数量非法）必须用结果对象 + 结果事件表达，
  不能抛异常**：抛出去事件被标 `FAILED` 留在表里、订单永远 `PENDING`，补数据也不会自愈，还会污染同类
  其它用例对 `EVENT_PUBLICATION` 的断言（本轮就是这么暴露的）。`FAILED` 只应留给技术故障，所以
  `OrderFlowIT.missingProductRejectsOrderInsteadOfLeavingItPending` 断言的是"REJECTED + 原因含商品不存在 +
  零 FAILED 行"。仓储 IT 适合锁这种"条件少了就会反着来"的 SQL：
  `stock >= :quantity` 少了 `:quantity > 0`，负数下单会把库存加上去，mock 单测永远发现不了。
  这一轮补的是"出口层"：`handleExceptionInternal` 必须覆写，否则 404/405/406/415/路径参数类型错全是框架英文原话
  （`No static resource api/nope.`、`Method 'DELETE' is not supported.`）；`ModulithWebApiTest` 里对每条都要断言
  `title`/`detail` 是中文而非只断言状态码，406 还要断言 `Content-Type` 是 `application/problem+json`——
  不显式设就写不出体，状态码对了但一句话都没有。201/202 用 `ResponseEntity.created(...)/accepted().location(...)`
  带 `Location`，比 `@ResponseStatus` 多一个"新资源在哪"的契约，测试要断言头而不只是状态码。
- `asura-ddd-structure`：已整改完成（第二轮 1.3.0；第五轮 4.6.109 补错误语义与时间精度），132 条单元
  （行 747/747、分支 137/137、方法 308/308、类 60/60，全 100%）+ `OrderFlowIT`（7 条）+ `UserApiIT`（6 条，
  跑在 Testcontainers 起的真实 MySQL 上），可作为"分层聚合"的参考样例：领域测试直接 `new` 聚合，
  不启 Spring（这也是判断"分层是否真的分层"的最快办法——领域类一旦 `@Autowired` 就测不动了）；
  IT 走真实 HTTP，但**每条用例建自己的商品**（`k1`..`k7`）而不是用 `@TestMethodOrder` 串场，
  顺序打乱、单跑一条都成立。关键用例是 `shippingDeductsStockAndCompletingClosesOrder`
  （发货后 `quantity` 实减、`reservedQuantity` 归零，删掉 `confirmShipment` 立刻红）与
  `UserApiIT.disabledUserCannotPlaceOrder`（跨上下文校验生效）。参数校验失败时 `detail` 只是概括文案，
  逐字段原因在 `errors` 数组里，断言要落在 `errors` 上。
  第五轮补的口径：**同一个状态码的多个业务含义，必须各自断言标题**——
  `everyConflictSubtypeCarriesItsOwnTitle` 同时构造库存不足、账号占用、状态流转三个 409，
  断言三句标题互不相同（改前它们共用"当前状态不允许该操作"，库存不足被报成"订单状态不对"）；
  `frameworkClientErrorsUseChineseTitlesAndDetails` 直接调 `handleExceptionInternal` 造 404/405/415/406
  + 一条没列举到的兜底异常，钉住"框架错误也必须是中文"；`DomainTimeTest` 钉住 `DomainTime.now()`
  截断到毫秒——否则创建响应带微秒、读回被 `TIMESTAMP` 截到秒，同一字段两种形状。
- `asura-mybatis-plus`：已整改完成，`UserTest`（6 条）+ `AddressTest`（2 条）+ `PageResultTest`（2 条）+
  `UserCrudIT`（9 条真 HTTP）+ `MapperGuardIT`（3 条），可作为"框架插件怎么验"的参考样例。
  关键点在**不要只验业务终点，要验插件真的挂上了**：`MapperGuardIT.updateWithoutWhereIsBlocked` 直接调
  `Mapper.update(entity, Wrappers.<UserEntity>update())`，断到 `MybatisPlusException` 上——删掉配置里那行
  `BlockAttackInnerInterceptor` 立刻红；`logicalDeleteHidesRowButKeepsIt` 用 `JdbcClient` 绕过 MP 直查
  `deleted=1`，证明是"标记删除"而不是"真删"（只看 `findById` 为空会被真删蒙混过去）。
  该异常被 mybatis-spring 包成 `MyBatisSystemException`，断言要写 `hasRootCauseInstanceOf`。
  `UserCrudIT` 每条用例造自己的用户（`kate`..`rita`），涉及种子数据的断言一律带 `keyword` 过滤，
  不依赖执行顺序；两个 IT 类用独立 H2 库名（`mp_user_crud` / `mp_guard`）。
  校验失败的逐字段文案在 `errors` 数组里，`detail` 只是概括；自动填充要断言"请求没传时间但响应有值"。
- `asura-mybatis-plus-druid-dynamic-datasource`：已整改完成，`TenantContextTest`（5 条单元）+ `TenantUserTest`（1 条）+
  `TenantRoutingIT`（7 条）+ `TenantAdminIT`（6 条）+ `TenantLimitIT`（1 条）+ `HttpEnvelopeIT`（8 条），可作为"线程上下文类机制怎么验"的参考样例。
  错误信封（4.6.99）另有三条硬约束，写测试时照抄：①`HttpEnvelopeIT` 里每条框架错误都要带 `Accept: text/html`
  或 `Accept: application/xml` 再打一次——`Accept` 满足不了时错误体最容易变成空 body 或 Whitelabel 页；
  ②过滤器写在 MVC 之前的错误响应（如未知租户 404）要和 `@ControllerAdvice` 出来的字段集合逐字段比对，
  只断状态码会漏掉"两套信封"；③`web/ProblemsTest` 守着 `Problems` 工厂——`ProblemDetail.getType()` 与
  `getProperties()` 都可能为 `null`，手写流时不判空直接 NPE（过滤器那条路踩过）。
  关键用例不是"查到数据"而是"没串库"：`contextDoesNotLeakBetweenRequests` 先请求 tenant_a 再不带头，断言落回
  primary——Filter 少一个 `finally poll` 立刻红；`concurrentCallsStayInTheirOwnDatabase` 用 8 线程 20 个任务交替
  `callWith` 两个库，断言每条数据的 `tenantTag` 与任务自己的 key 一致；`dsAnnotationWinsOverRequestHeader`
  验证 `@DS` 通过 AOP push/poll 压过请求头。三个 IT 类用独立 H2 前缀（`it_route_*` / `it_admin_*` / `it_limit_*`），
  上限用例单列一类——它会把租户数顶到上限，混在一起会污染同上下文的其他用例。
  池指标断言要看 `pool.max=8`、`pool.idle>=1`：`getDataSources()` 给的是 `ItemDataSource` 包装，
  不对 `getRealDataSource()` 解包就永远拿到 `-1`。
- `asura-mybatis-plus-druid-multi-datasource`：已整改完成（第三轮起 123 条单元 / 35 条 IT），`DataSourceContextTest`（5 条单元）+
  `OrderItemTest`/`OrderTest`/`UserTest`（13 条）+ `MultiDataSourceRoutingIT`（5 条）+ `OrderPlacementIT`（5 条）+
  `OrderTransactionIT`（3 条）+ `OrderApiIT`（11 条），可作为"多数据源与事务边界怎么验"的参考样例。
  关键用例不是"切库后能查到"，而是**事务边界**：`switchingDataSourceInsideTransactionStillHitsTheBoundConnection`
  在 `@Transactional` 里 `runWith(ORDER, ...)` 写订单，断言异常信息里含 `t_order`——因为连接已经被默认库绑住，
  第二条 SQL 打在用户库上，表根本不存在；`theWholeTransactionRolledBackSoNothingWasWritten` 再断言整段回滚，
  证明"切库失败"不是"脏写"。跨库写用 `duplicateOrderNoRollsBackUserCounter` 验补偿：第二次下单先 +1 再 -1，
  计数净变化为 0；零副作用用 `unknownUserFailsBeforeAnyWrite`（校验在写之前）。
  `nestedServiceCallRestoresOuterDatabase` 是栈式上下文的回归点：外层 `runWith(COMPANY)` 里调用户库 service，
  返回后必须仍是 COMPANY——上下文用单值而不是栈就会红。
  四个 IT 类用独立 H2 库名（`it_route_*` / `it_place_*` / `it_tx_*` / `it_api_*`），可以单跑也可以一起跑。
  注意 advice 不要用 `@annotation(x)` 绑形参，Spring 7 下会抛 `JoinPointMatch was NOT bound`，
  改单形参 + `MethodSignature` 反射取注解。
- `asura-mybatis-plus-sharding-jdbc`：已整改完成，`OrderTest`（9 条单元）+ `PageResultTest`（3 条）+
  `OrderConverterTest`（3 条）+ `ShardingRoutingIT`（8 条）+ `OrderApiIT`（9 条）+ `ShardTransactionIT`（1 条）+
  `HttpEnvelopeIT`（14 条）+ `ConcurrentOrderNoIT`（2 条），
  可作为"分片行为怎么验"的参考样例。分片的不确定性决定了断言必须落在**行数差值和 SQL 落点**上，不能断言绝对值：
  三个 IT 共享一个 Spring 上下文和一份内存库，`before` 快照 + 差值才是可重复的。
  `insertLandsOnDatabaseByUserIdAndTableByOrderId` 用 userId 1..4 铺满 4 张物理表，断言每个库增量 2、合计 4；
  `snowflakeIdIsGeneratedByShardingLayerAndBackfilled` 断言返回 id 是 19 位——MP 侧用的是 `IdType.AUTO`，
  id 只能由分片层 keyGenerator 生成并经 generated keys 回填，这条过了就说明"MP 没越过分片层自己造主键"。
  `paginationMergesTotalFromAllShards` 把 `total` 与 `count()` 对齐，`countAggregatesEveryPhysicalTable` 再把
  `count()` 与四张物理表行数之和对齐，两跳才证明归并没错。
  `exceptionInsideLocalTransactionRollsBackEveryPhysicalDatabase` 验证事务边界：LOCAL 事务下跨库两写后抛异常，
  两个库行数都不变——但这只说明"异常能回滚"，提交阶段的两库先后 commit 仍是风险，注释里写清楚了没开 XA。
  坑：`BlockAttackInnerInterceptor` 抛的是 `MybatisSystemException` 包着 `MybatisPlusException`，
  文案为 `Failed to process, Error SQL: ...`，断言别去匹配 `Prohibition`（第一版就是这么红的）。
- `asura-shardingsphere`：已整改完成（1.4.0；第四轮语义审计后 **193 条单元 + 44 条 IT**），
  193 条单元（行 638/638 = 100%，方法 247/247 = 100%，类 51/51，分支 193/208）+ 8 个 IT 类 44 条
  （MySQL 8.4 + Testcontainers），可作为"同一份代码跑多套分片规则"的参考样例。客户端错误不许再变 500：
  `WebApiTest` + `ApiExceptionHandlerTest` 26 条钉住（分片路由失败/分片表路由失败/数值越界、415/406、
  绑定结果无字段错误、兜底不泄露消息）；`HttpEnvelopeIT` 16 条是信封的端到端口径
  （`Accept: xml` 打成功路径得 406 信封、打错误路径仍得错误信封）；`/api/orders/page?size=99999` 是 400；
  分库 profile 下 `userId=-1` 在服务层就被挡（`ShardingDatabaseRoutingIT`）而不是让它去拼 `ds_-1`。
  基线 120 条、行 476/499、分支 98/110、方法 222/227，缺口全在"必须连库"的地方：`PhysicalDataSourceRegistry.build`
  的成功路径、`initSchema` 的建表 / 回退 / 失败三条路、`listTables` 的 SQL 失败兜底、装配类两个 bean 方法。
  补测靠两个缝：`create(properties, poolFactory)`（生产传 `PhysicalDataSourceRegistry::build`）让单测塞 mock 池，
  `mockStatic(YamlShardingSphereDataSourceFactory)` 断言 `databaseName` 被配置覆盖。
  本轮三处真缺陷：① `initSchema` 只 `catch (SQLException)`，脚本里的 DDL 写错时 `ScriptUtils` 抛的是 `ScriptException`
  （RuntimeException），异常绕过包装直接冒到启动流程，日志里只剩一句语法错、看不出库名与脚本；
  ② `schemaLocation.replace(".sql", "-" + name + ".sql")` 会把路径里所有 `.sql` 都替换，目录名含 `.sql` 时生成不存在路径，
  而"脚本不存在"会静默回退到共享脚本 → 分库规格下两库都建了全套表；改成只替换结尾一段；
  ③ `PhysicalDataSourceRegistry.countRows` 把表名直接拼进 `SELECT COUNT(*) FROM`，方法又是 public，入口补
  `^[A-Za-z0-9_]{1,64}$` 白名单。另外 `PageResult.pages()` 里 `size == 0` 的分支在构造器已保证 `size >= 1` 之后永远不成立，删掉。
  踩坑：`DruidDataSource#getConnection()` 返回 `DruidPooledConnection`（协变），用 `java.sql.Connection` 打桩编译不过；
  Druid `initialSize=0` 时 `init()` 只校验参数不建连接，所以"建池参数落没落地"这条单测不需要真库；
  `ScriptUtils` 走 `getMoreResults()/getUpdateCount()` 判断结果集，mock 不打桩会死循环（`getUpdateCount()` 要 -1）。
  第三轮的教训是**覆盖率 100% 不等于结果对**：三个缺陷都只在「输入是好数据」时露头。① 连接串 `serverTimezone=UTC`
  配 `DATETIME(6)` 存本地时间，写入 10:43、读回 18:43，单测两侧各比各的值所以全绿；修法是
  `connectionTimeZone=LOCAL`，回归断言必须走真 HTTP（`POST` 拿到的 `createdAt` 与 `GET` 到的逐字相等 + 与
  `now()` 相差 < 5 分钟），这是本模块唯一能抓住它的位置。② 日期加密用年月日平移，`minusMonths` 月末截断
  导致 `2020-01-29` 往返成 `2020-01-30`（3000 个随机日期里 511 个错），原测试只用 `2024-01-01`；改成固定天数
  平移后补了月末/闰日参数化用例和「2024 全年逐日往返」。③ 整数加密用 `int` 算 `* 25 + 2022`，一亿就溢出成负数，
  现在全程 `long` + `Math.multiplyExact`，解密侧对不满足模数关系的密文直接抛错而不是静默返回错数。
  另外 `schema.sql` 是 `DROP TABLE IF EXISTS` 开头，**每次启动都清库**，探针数据重启就没了——别把它当持久化示例用。
  它的特殊之处是**一个模块里住着五种运行时形态**，所以每个 IT 类用 `@ActiveProfiles` 换规格名、用
  `@TestPropertySource` 换 H2 库名与 `asura.sharding.database-name`——只换 profile 不换库名会撞上下文缓存，
  七个测试类挤在同一个 JVM 里还会撞 ShardingSphere 的逻辑库名（memory repository 是静态单例，所以库名做成了配置项）。
  断言仍然落在**行数差值**上：`ShardCounts.snapshot` 取物理表行数快照，`delta` 精确匹配"库.表"、
  `deltaSum` 按片段累加——`delta("ds_0")` 这种单键查法在第一版里恒返回 0，和 sharding-jdbc 模块踩的是同一个坑。
  `ReadWriteSplittingRoutingIT` 是唯一"反着断言"的用例：把 `ds_read` 换成一个空库，写入成功、按 id 查询抛
  `ResourceNotFoundException`——写入后读不到，才排除掉"读写都打主库"的假象；同库两池的那个类只负责证明"写完读得到"。
  `EncryptColumnIT` 直接拿 `PhysicalDataSourceRegistry` 里的物理 `DataSource` 查 `"mobile_cipher"`，
  绕开 ShardingSphere 才看得到密文；走逻辑数据源永远只会拿到解密后的明文。
  两条实测坑：**雪花主键的末位不可控**（同一毫秒连续 4 条可能全落一张表，实测出现过 0:4），
  所以不能断言"两张物理表都非空"，只能断言"两表都存在且增量之和等于插入条数"；
  **分片键超出物理表范围**（`order_id = -1`）会算成 `t_order_-1` 并抛 `TableNotFoundException`，
  验"记录不存在"必须用范围内的 id。
- `asura-camunda`：已整改完成（第四轮），148 条单元 + 3 个 IT 类 26 条（MySQL 8.4/Testcontainers），
  行 660/660、分支 237/237、方法 191/191 全 100%，可作为"引擎类模块换真实库"的参考样例。
  第三轮只做一件事：404/405/415 三条出口。`@RestControllerAdvice` 上有 `basePackages = "…controller"`，
  于是"路径不存在""方法不支持"在 handler 映射阶段就失败、没有 handler 实例，advice 匹配不上——**状态码对、形状错**
  （`{timestamp,status,error,path}`），而 415 因为命中了某个真 controller 的入参解析，直接落进 `Exception` 兜底变成 500。
  修法：去掉 `basePackages` 限制 + `@Order(HIGHEST_PRECEDENCE)` + 三条显式 handler，全仓失败响应统一成 `{code,message,data}`。
  **教训**：这条 IT 原本只断言 `statusCode == 404`，所以形状错了两年没人发现；断言要落在响应体上。
  第二轮是纯语义审计 + 补分支：① `TaskView.processDefinitionKey` 里塞的是 `processDefinitionId`（`leaveApproval:3:0f7c1a`），
  接口返回的"key"带版本号和主键；改按实例 id 批量 `processDefinitionIdIn(...)` 取真 key。
  ② `resolveEngineError` 按 `task` + `does not exist` 匹配，而 Camunda 7.21 实际抛的是 `Cannot find task with id x` /
  `Cannot find execution with id x`，三条全落空 → 一律 500；按 jar 常量池里的真实文案改写并转小写比较。
  ③ 引擎对不存在的实例/定义是**静默成功**（`suspendProcessInstanceById("no-such")` 不抛不报、接口 200），
  `requireRunning` / `requireDefinition` / `requireDeployment` 先查再动，否则运维脚本会把假成功当成功。
  **这条只有 IT 能发现**——mock 的引擎不会"静默成功"。④ 并发重复提交撞唯一键抛 `DataIntegrityViolationException` → 500，
  改 `saveAndFlush` 提前炸并翻成 409（顺手用上了此前定义了却没人用的 `DUPLICATE_BUSINESS_KEY`）。
  ⑤ `offset` 的 `(page-1)*size` int 溢出成负数 → 负 `firstResult` → 500，改 long 算完夹到 `Integer.MAX_VALUE`。基座 `AbstractCamundaIT`
  用单例容器、静态块显式 `start()`（建库早于 `@DynamicPropertySource`），**三个 IT 类共用一个库 `it_camunda`**：
  Camunda 的表存在性探测不按库过滤，一容器多库时只有第一个上下文能建表，后两个必挂 `ACT_GE_PROPERTY doesn't exist`；
  改成一类一容器虽能绕过，但三套 MySQL 8.4 并行会把连接掐掉（`Communications link failure`），所以每个类用
  `@DirtiesContext(AFTER_CLASS)` 关上下文、只留一个。schema 属性名是 `camunda.bpm.database.schema-name`
  （不是 `schema`，写错静默忽略），且 `table-prefix` 必须是 `schema.` 前缀，否则启动即抛
  `When setting a schema the prefix has to be schema + '.'`。
  安全链单独用 `@WebMvcTest` + 探针控制器测：`/api/**` 未认证是 401 + `WWW-Authenticate`、缺角色 403、
  非 API 路径 302 `/login`、`/error` 放行；`@WebMvcTest` 不带 `@EnableWebSecurity`，切片里要自己加一个
  `@TestConfiguration @EnableWebSecurity`，否则 `HttpSecurity` 没有 bean、上下文起不来。
- `asura-database-samples`：已整改完成（第六轮 4.6.123 修"同一请求两种状态码"；4.6.142 修"JPA 的 insert 是 upsert"），
  96 条单元 + 6 个 IT 类 48 条（MySQL/Testcontainers），行 308/308、分支 77/77、方法 117/117、类 21/21 全 100%，
  可作为"同一套业务用例跑多种数据访问实现"的参考样例。
  它的手法是**用例只写一份**：`AbstractUserRepositoryIT` 放 6 条通用用例（种子可见 / 建读删 / 更新 / 重复 email 冲突 /
  不存在 404 / 主键重复必须抛 `DuplicateKeyException` 且原行不改），`JdbcEngineIT`、`JpaEngineIT`、`JooqEngineIT` 只写 `@DynamicPropertySource` 指向 `it_jdbc` / `it_jpa` / `it_jooq` 独立库就继承下来，
  行为跑偏的那套实现会单独红。响应式单独一套：`R2dbcEngineIT` 用 `StepVerifier` 断言信号序列，
  404 必须是 `onError(ResourceNotFoundException)` 而不是"先发空值再 complete"——这两种在调用方是两种 bug。
  契约测试必须覆盖"**写操作被悄悄做成另一种写操作**"这类缺陷：`JpaRepository.save()` 对主键非空的实体一律
  走 `merge`，于是 `insert` 退化成 UPDATE，主键重复时不报错、把原行覆盖掉。只有真库 + 真实现才能暴露
  （单测里 mock 的 `save` 只会验证被调用过）。断言要同时钉"抛了什么异常"和"原行没被改"——
  只钉异常时，一个"先覆盖再抛异常"的实现也能骗过测试。
  两条实测坑：**响应式用例不能用 `@Transactional` 回滚**（信号异步，事务边界跟不上），要在 `@BeforeEach` 里删自己造的行，
  否则 `expectNext(1L,2L,3L).verifyComplete()` 会被上一个用例的残留打破；
  **测试数据的长度要跟 DDL 对齐**，`it-<uuid>@example.com` 是 51 字符，`VARCHAR(50)` 上首跑就红 11 条，改列宽或缩短邮箱都行，
  但必须有一处明确约束。
  第六轮补的第三条：**多实现模块的用例要"同一请求打两套实现"来对照**。`UserApiIT`（jdbc）与 `ReactiveUserApiIT`
  （r2dbc）用同一组请求体，断言同一个状态码——31 字符的姓名在 JDBC 侧被翻成 `DataIntegrityViolationException`（409
  「请检查唯一字段」）、在 r2dbc-mysql 侧被 `ConnectionFactoryUtils` 翻成 `DataAccessResourceFailureException`（500），
  同一张表、同一个约束两个答案。修法是把长度挡进 `@Size` 与领域构造器，IT 钉住"两个 profile 都是 400"。
  只写一套实现的行为测试，这种差异永远发现不了；而它恰好是"多实现"模块最该证明的东西。
- **空壳测试已清零（`@SpringBootTest` + 空 `contextLoads`）**：全仓扫出 7 个，全部是脚手架生成的
  `Asura*ApplicationTests`，逐个核对后删除而非改写——所在模块都已有
  `@SpringBootTest(webEnvironment = RANDOM_PORT)` 的真 IT（`AsuraKnife4jIT`、`AsuraSkywalkingIT`、
  `AsuraRestfulIT`、`AspectOrderIT`/`AuditAspectIT`/`ValidationEndpointIT`、`ExportIT`/`ExcelImportIT`、
  `AsuraAiAlibabaIT`、camunda 的三个流程 IT），空壳只是把同一个上下文在 `test` 阶段再起一遍、不带任何断言。
  删掉的 7 个类：camunda、knife4j、skywalking、restful、basic、fastexcel、ai-alibaba 各一个。
  连带影响：这 7 个模块 `mvn test` 现在 0 条用例（camunda 的 test 阶段耗时从十几秒降到 2 秒），
  **验证命令是 `mvn -pl <module> verify -Pintegration`**，不要因为 `mvn test` 是绿的就以为改对了。
  口径已固化成 `scripts/check-empty-tests.sh --strict`（判据是"`@Test` 方法体里除注释外没有任何语句"，
  不看方法名），随 `verify` 自动执行；反向验证过：临时放回一个空 `contextLoads` 立刻红。
- `asura-webflux`：已整改完成（四轮补错误信封 + 第五轮 4.6.115 补 SSE 响应头 + 第六轮 4.6.154 补健康检查与
  `X-Max-Events`），可作为"响应式/背压"场景的参考样例。
  102 条单元（行覆盖 291/291 = 100%，分支 114/114，方法 95/95，类 20/20）+ 22 条 `StreamApiIT`
  （无容器，真起 Netty + `RANDOM_PORT`）。**"服务还在出数据"必须单独进健康检查**：采样循环死掉之后
  `/actuator/health` 仍是 `UP`、`/api/stats` 仍是 200，只有 `producerAlive=false`，探针看不到就等于
  K8s 永远不重启；`HealthIndicator` 只用 `producerAlive` 判 UP/DOWN，`dropped`/`productionFailures` 只做 detail
  （慢客户端丢包是设计内行为，不能拿它判死实例）。**`@Component` 显式命名要避开同包业务类的默认 bean 名**：
  `@Component("readingStream")` 与 `ReadingStream` 撞名，纯单测 102 条全绿、`StreamApiIT` 22 条全 error，
  而且真实原因（`ConflictingBeanDefinitionException`）藏在 `ApplicationContext failure threshold exceeded`
  之下，只能翻 `target/surefire-reports/*.txt` 里的第二个 `Caused by`。
  **包级方法（`@PostConstruct void start()`）的测试必须和生产类同包**，否则编译报"不是公共的"——
  `ReadingStreamHealthIndicatorTest` 因此从 `config` 包挪到 `service` 包，不必为此放宽方法可见性。
  **SSE 的验收要连同响应头一起看**：只有 `Content-Type` 不够，`Cache-Control: no-cache` 与
  `X-Accel-Buffering: no` 缺一个，中间缓存/Nginx 就敢把几十字节的帧攒成一批再发。
  这和"心跳间隔 vs `proxy_read_timeout`"是一对：一个管"连接别断"，一个管"帧别攒"。
  **WebFlux 的框架 4xx 要逐类接**：`NoResourceFoundException`（路径只在消息里，没有 getter）、
  `MethodNotAllowedException` / `UnsupportedMediaTypeStatusException` / `NotAcceptableStatusException`
  都在 `org.springframework.web.server` 下，和 MVC 的同名状态不是同一批类；
  `ResponseEntityExceptionHandler` 的覆写方法在这里一个都对不上，且必须加 `@Order(HIGHEST_PRECEDENCE)`，
  否则容器里的 `WebFluxResponseStatusExceptionHandler` 会抢先处理。
  `ServerWebInputException` 同时代表"参数类型错"和"坏 JSON"，只能用原因链里有没有
  `TypeMismatchException` / `NumberFormatException` 区分。
  IT 侧断言框架错误一律加 `doesNotContain("timestamp")`，否则"接住了"和"没接住"看起来都是 4xx；
  另外 **SSE 端点的错误用例 `Accept` 要写 `text/event-stream`**，写成 `application/json`
  会先撞上 406，测的就不是参数校验了（这一轮真栽过）。
  三个值得复用的手法：①**测背压要能"只请求 n 条然后停住"**，
  reactor-test 3.8 之后没有 `AssertSubscriber` 了，`BaseSubscriber.request(long)` 又是 `protected`，
  自己包一个 `RecordingSubscriber`（`requestMore(n)`）即可——`StepVerifier` 做不了这件事；零请求推 20 条、
  缓冲 8，断言 `dropped == 12`，再 `requestMore(1)` 断言拿到最早那条，才能证明丢的是尾巴不是开头；
  ②**降级分支要靠配置逼出来，不靠 sleep**：把某个机房的下游耗时配成超时阈值的 4 倍，`StepVerifier` 自然等到降级，
  删掉 `timeout` 那条用例立刻红；③**IT 里压参数换速度**：`@SpringBootTest(properties = "asura.webflux.interval-millis=10")`
  把采样从 100ms 压到 10ms，"推 10 条""上限 100 条"这类用例从十几秒降到一两秒。
  另外记一条实测：**本地环回用普通 `curl` 测不出背压丢弃**（Netty 写缓冲 + 客户端 recv 缓冲全吸收），
  要复现必须让接收端真停住（建连后一个字节都不读）。
  补测生产循环时又验证两条：④**跨线程收集必须用 `CopyOnWriteArrayList`**——`start()` 的生产循环在 parallel
  调度线程上，用例线程同时遍历普通 `ArrayList` 会偶发 `ConcurrentModificationException`（本机不复现、CI 偶发），
  而且断言前要先 `stop()`，"数据还在变"时任何条数结论都不成立；⑤**"这个分支构造不出来"要先证伪再留空**：
  这里曾写着 `directBestEffort` 的发送失败分支不可达（"停机后仍是 `FAIL_ZERO_SUBSCRIBER`"），
  第三轮实测是反的——`stop()` 调过 `tryEmitComplete()` 之后 `tryEmitNext` 返回 `FAIL_TERMINATED`，
  `stop()` + 两次 `publish` 就走到。留空之前先写一条用例跑一遍，比在文档里断言不可达可靠。
  另：**"截断"和"推完"在协议上必须能区分**——`?max=999999` 被截到 100 后流正常结束，客户端数到 100 条
  分不清是被砍还是本来就只有 100 条，所以补了 `X-Max-Events` 响应头（不传 `max` 时写默认值），
  单测断言三个分支（截断/显式/不传）+ IT 断言真端口下的值，缺一个都会退化成"只能靠数数猜"。
  第二轮（语义审计）补的三个缺陷：①`Flux.interval(...).subscribe(tick -> ...)` 的 `LambdaSubscriber`
  遇到 tick 内异常会**取消整条订阅**——一次抖动采样永久停摆，而 HTTP 全 200、actuator 全 UP；
  改成每轮 try/catch + `productionFailures` 计数，并把 `producerAlive`/`productionFailures` 加进 `/api/stats`
  （"静默停摆"唯一的外部信号）；②`?max=abc` 抛 `ServerWebInputException`，WebFlux 默认回没有 `code` 的
  RFC 9457 体，客户端按 code 分支会落空 → 补 handler 统一成 `INVALID_ARGUMENT`；
  ③`management.endpoint.health.show-details: always` 向匿名请求吐组件明细 → 改 `never`。
  测"循环没被杀掉"的手法：Mockito 让 `catalog.all()` 第一轮抛异常、之后返回正常列表，`awaitUntil` 收到数据
  即证明 interval 还在跑。

  第三轮（纵向语义审计，起真 Netty 逐条 curl）三个缺陷：①`@RequestParam(defaultValue = "0") int max`
  分不清"没传"和"传了 0"，`?max=0`/`?max=-3` 都按默认值推了 10 条 → 改 `Integer max`（`null` 才默认，`<= 0` 回 400）；
  ②`int timeout = (int) properties.downstreamTimeoutMillis()` 把 34 天的超时收窄成负数，`/api/rooms` 把三个机房
  全标成 `degradedExpected=true`，而 `/summary` 走 `long` 老实回 `LIVE`——**两个接口互相打脸、两个都 200**；
  改全程 `long` + 配置上限 1 小时（超了启动失败）；③`publish` 的 `FAIL_TERMINATED` 只打 debug 不看计数，
  加 `publishFailures` 进 `/api/stats`，成为第三种"静默不出数据"的观测点。
  这三条共同的测法：**同一件事从两个接口各取一次，断言两边自洽**（`degradedExpected` vs `source`、
  "要 0 条" vs "实际收到几条"），单看一个接口全是绿的。
- `asura-redis-reactive`：已整改完成（四轮，第四轮补错误信封），可作为"响应式客户端 + 共享容器"
  与**"WebFlux 模块怎么接框架 4xx"**的参考样例。103 条单元 + 25 条 `SessionApiIT`
  （继承 `asura-test` 的 `AbstractRedisIntegrationTest`，`redis:7-alpine` 容器是 JVM 级单例）。三个值得复用的手法：
  ①**共享容器时用带随机后缀的业务 id 隔离**，别在每个用例前 `FLUSHDB`——后者会让并行执行和"看现场"都变难；
  ②**"缓存写回了吗"用 `template.hasKey(key)` 断言**，不要拿两次调用的耗时差当证据，本地环回上耗时断言是噪声；
  ③**"清理干净了吗"断言 Redis 里的真实状态**（`ZSCORE` 为 null），而不是断言接口返回列表里看不到——
  只做过滤、不删条目时后者照样通过，测不出问题。
  另记一条实测：WebClient 的 `bodyValue(String)` **不会自动带 `Content-Type`**，期望 400 的用例会先撞上 415。

- `asura-ai`：Web 切片 + 纯单元 + 集成三层，**259 条单测 / 行 1037、分支 343、方法 291 全中**
  （1.3.0 第一轮从 20.44% 补到 166 条、行 100% 但分支 214/235；第二轮纵向审计补到分支 100%；
  第三轮语义审计把 `GlobalExceptionHandlerTest` 从 5 条扩到 16 条，新增 `BusinessException` 区隔业务拒绝与服务故障；
  第七轮注册接口 DTO 化：`RegisterRequestTest` 8 条 + `AuthServiceImplTest` 16→22 + `GlobalExceptionHandlerTest` 17→22
  + `AuthControllerTest` 3→5），
  另有 `DocumentMapperIT` 9 条 + `PagingIT` 3 条 + `HttpErrorShapeIT` 8 条跑在 Testcontainers MySQL 上。
  **第七轮（实体当入参）**：`POST /api/auth/register` 收 `@RequestBody User`，于是请求体里的 `id` 会成为主键、
  `"   "` 能注册、`not-an-email` 能注册、120 字符用户名是 500。改用 `dto/RegisterRequest` 白名单 +
  `@NotBlank/@Size/@Email`，用户名与邮箱在紧凑构造器里 trim（唯一键眼里 `" alice "` ≠ `"alice"`），
  服务层再兜 trim + 列宽；重复注册与 `DuplicateKeyException` 统一 409。
  同字段多条 violation 由 `preferRootCause` 定死"不能为空优先"，否则 `details` 文案随遍历顺序漂移。
  七条值得记住的：
  ①**`@WebMvcTest` 会把 `Filter` 类型的 `@Component` 一起捞进容器**。`JwtAuthenticationFilter` 因此被加载，
  而它的依赖 `JwtTokenProvider` 不在切片里，整批用例报 `No qualifying bean`（不是断言失败，是上下文起不来）。
  处理是 `@MockitoBean` 掉 provider + `@AutoConfigureMockMvc(addFilters = false)`，认证本来也不是这一层的测试目标。
  ②**`MultipartFile` 不能用对象相等去 stub**。Spring 会把请求里的 part 重新包装，
  测试里造的实例和进 controller 的不是同一个，`when(service.uploadDocument(file, null))` 永远匹配不上、静默返回 null。
  必须用 `any()` / `isNull()` 匹配器。
  ③**切块这类纯函数单独测边界**，别指望端到端跑一遍。`DocumentChunkSplitTest` 直接断言"短文本一块 / 长文本带 80 字重叠 /
  优先在换行断 / 换行太靠前就不切"，这四条里有三条是端到端看不出来的。
  另外 `JwtAuthenticationFilterTest` 用 `MockHttpServletRequest` + `MockFilterChain` 验证"测试 token 开关默认关闭"，
  这类安全开关必须有测试兜住，否则一次误改就是生产漏洞。

  ④（1.3.0 换真实库时新增）**内存库会替你兜住 SQL 错误，所以"测试全绿"不等于"SQL 能跑"**。
  `asura-ai` 原来用 HSQLDB，mapper XML 里写的却是 MySQL 方言（`LIMIT #{offset}, #{size}`、`CONCAT('%',#{kw},'%')`），
  换到真实 MySQL 后一次暴露三处：`CLOB` 不是 MySQL 类型（改 `TEXT`/`LONGTEXT`）、
  建表脚本最后一张表少了收尾 `);`（HSQLDB 宽容、MySQL 直接语法错）、
  以及 `operation_log` 表压根没建而 `OperationLogMapper` 一直在查它（一查就 `BadSqlGrammar`）。
  口径固定：**mapper XML 用什么方言，测试就必须跑在什么库上**，H2/HSQLDB 只适合当"语法无关"的纯单元替身。
  ⑤**没有 keyword 过滤的分页查询，不能拿"全局最新 N 条"做断言**。`selectByPage` 只按 `created_at DESC` 排，
  单独跑绿、整类跑红——别的用例在 `@BeforeEach` 里造的数据插队了。修法是每个用例先插一个专属分类，
  再用 `categoryId` 把查询范围圈住；靠"用例之间互不干扰"的默契，在共享容器下迟早失效。
  ⑥（第二轮新增）**分页插件漏装，单测永远发现不了**。`asura-ai` 只依赖了 `asura-mybatis-plus-deps`（纯 pom），
  没有 `MybatisPlusInterceptor` bean，`selectPage` 于是"不拼 `LIMIT`、`total` 恒 0"——不报错、不抛异常，
  只是把整表查出来塞进 `Page`。这类缺陷只能靠两条腿：单测里直接断言拦截器链（`MybatisPlusConfigTest`
  查 `PaginationInnerInterceptor` 与 `DbType.MYSQL`），IT 里断言 `total` 与 `records.size()`（`PagingIT`）。
  同一条上也别忘 `Page` 是 1 基而 HTTP 接口一般 0 基，`new Page<>(page, size)` 会让第 0 页和第 1 页返回同一批数据。
  另外真库比内存库严：`operation_log.user_id` 是 `VARCHAR(36)`，测试里拿 `"it-" + UUID` 当 id 直接
  `Data too long`（39 字符），H2 不会拦。
  ⑦（第四轮新增）**"处理器逻辑对"与"框架异常能走到它"是两件事，中间必须有一层 IT**。
  `GlobalExceptionHandlerTest` 直接 `new` 处理器调方法，415 被兜底 `Exception` 吞成 500 时它照样全绿——
  这条缺陷就在覆盖率 100% 下面躲过了整轮审计，直到用 `text/plain` 真打一次登录接口才露头。
  `HttpErrorShapeIT` 因此用完整上下文 + MockMvc 把 415/405/404/401 四条出口一起钉住。
  两个写法坑：①**`@WithMockUser` 在显式挂 `SecurityContextRepository` 的链路上不生效**，
  `SecurityContextHolderFilter` 会用仓库里的空上下文覆盖它，期望 404 的用例变成 401；
  受保护路径要么真注册 + 真登录拿 token，要么这一层就别测鉴权后的路径。②**`Container started` 之后
  立刻 `Connection refused` 通常不是数据源配置错**：宿主上并行的其它构建/容器挤占内存时，
  `mysql:8.4` 会起得来又随即退出，整类 IT 报 `Communications link failure`；清容器单类重跑即绿。

  ⑧（第五轮新增）**"状态码对"不等于"形状对"，裸 404 会把信封撕开。** `GET /api/documents/{id}`、
  `/{id}/content`、`PUT /{id}`、`GET /api/categories/{id}`、`GET /api/admin/users/{id}` 原来都是
  `ResponseEntity.notFound().build()`：404 对、body 空、连 `Content-Type` 都没有，前端按 `{error,status}`
  解析拿到空串。`status().isNotFound()` 这种断言对此完全免疫——要 `jsonPath("$.status")` /
  `jsonPath("$.error")` 才算钉住。修法是统一抛 `ResourceNotFoundException` 由 advice 出信封，
  控制器里不再出现 `.build()` 造 4xx。
  ⑨（第五轮新增）**XML 的 `resultMap` 与 `SELECT` 列清单是另一份"表结构"，改 schema 时必须一起改。**
  `title`/`author` 两列加进 `schema.sql` 与种子数据后，`DocumentMapper.xml` 的四条 `SELECT` 和
  `BaseResultMap` 都没带它们：XML 路径（`GET /api/documents`、`GET /api/documents/search`）回 `null`，
  MyBatis-Plus 路径（`/all`、`POST /search`）回真值。**同一个端点族的两条路径给了两种形状**，
  只有 IT 在真库上把同一条数据从两条路径各查一次才看得出来（`DocumentMapperIT#pagedQueriesReturnTitleAndAuthor`）。
  ⑩（第五轮新增）**PATCH 语义的接口，"没传"必须是"不改"。** `updateDocument` 原来只写三个字段（`title` 传了当没收到）
  且无条件 `set`：`PUT {"title":"x"}` 返回 200，标题没变、`original_filename` 与 `file_type` 反被写成 `null`。
  断言要分两条：**传了的字段生效**、**没传的字段保持原值**——只测前者的话，后者被清零也照样绿。
  **第八轮（4.6.163 文档检索）**：`GET /api/documents/search?keyword=折扣` 返回 `total=0`，
  而刚上传的 `b.txt` 正文里就写着「折扣 100%」——因为搜索查的是 `documents.content`，
  上传路径却只写 `document_chunks.content`（`documents.content` 对新文档一直是 NULL）。
  同一个接口上还有第二个问题：`LIKE concat('%', ?, '%')` 没转义，`keyword=%` 与 `keyword=_` 都返回全部 7 条。
  修法：`original_filename LIKE … OR content LIKE … OR EXISTS (SELECT 1 FROM document_chunks c WHERE c.document_id = d.id AND c.content LIKE …)`
  （老数据只在 `documents.content`，新的只在 chunks，两个都得留），关键词统一过 `utils/LikePatterns.escape`
  （`\`→`\\` 先换，再 `%`→`\%`、`_`→`\_`；MySQL/PG 的 LIKE 默认 escape 就是反斜杠）。
  第三个问题在列表接口：`ORDER BY created_at DESC` 不唯一（`TIMESTAMP` 秒精度，批量上传常同秒），
  同秒 6 条 `size=2` 翻页实测 `pg-2/pg-3/pg-6` 重复出现、`a.txt`/`b.txt` 从未出现；
  三处排序补 `, id DESC` 后 6 条各出现一次。
  测试要点：①`DocumentMapperIT` 原来把正文写进 `documents.content` 造数据，等于**用老数据的形状测新路径**，
  所以"正文能搜到"一直是绿的；新用例必须复刻上传路径的写库形状（`content` 为 NULL + 一条 chunk）。
  ②通配符用例要断言"包含 A、不包含 B"，只断言"包含 A"的话，未转义时结果里 A 也在、用例照样绿。
  ③同秒分页用例用 `Set` 收集三页的 id 并断言 size=6，重复会立刻撞 `add` 失败——
  只比较"第一页第一条"发现不了问题。
  ④转义逻辑要单独测输出串的逐字节形状（`"\\%"` 还是 `"\\\%"`），这类函数差一个反斜杠结果完全不同，
  而端到端只看"命中/不命中"两个值。

- `asura-mybatis-plus`：15 条单元 + 13 条集成（`UserCrudIT` 10 + `MapperGuardIT` 3），真起端口跑完整
  Controller → Service → 仓储 → H2 链路。两条值得记住的：
  ①**要发非 ASCII 头值，JDK 的 `HttpClient` 帮不上忙**——它按规范校验头值，遇到中文直接
  `IllegalArgumentException: invalid header value`，连请求都出不去。`HttpApi` 因此兜不住这类用例，
  只能裸 `Socket` 手写请求头字节（`sendRawUtf8Header`），并加 `Connection: close` 让 `readAllBytes()` 能返回。
  这也说明"中文别放请求头"不是洁癖，是生态共识。
  ②**编码还原这类工具必须测"不该改的没改"**。只断言"`测试员` 还原成功"会漏掉一整类回归：
  换用默认的替换动作后，纯 ASCII 和 latin-1 值会被改成一串 `?` 而测试照样绿。
  `HeaderTextTest` 单独钉住"非法 UTF-8 原样返回"，用 `caf + (char) 0xE9` 这种不是合法 UTF-8 起始字节的输入。

- `asura-test`：测试基座本身，20 条单元（`WaitTest` 5 + `ContainerSupportTest` 8 + `ContainerBaseContractTest` 7）
  + 9 条 `ContainerBaseStartupIT`。四条值得记住的：
  ①**基类的容器必须是 JVM 级单例、不能加 `@Container`**。`@Container` 是"每个测试类起一份、类结束就停"，
  而 Spring 的 `ApplicationContext` 按配置缓存——第二个测试类复用旧上下文时，里面的端口指向已经停掉的容器，
  报出来的是一句莫名的 `Connection reset`。写成静态字段手动 `start()`，Ryuk 负责回收。
  ②**"没有 Docker 就跳过"要靠扩展，不能只靠 `try/catch` 兜底**。`startContainer()` 里 catch 住异常返回 null、
  属性退化到本地端口，只是让失败变成另一种失败（`Connection refused`）；真正让测试"跳过而不是红"的是
  `@Testcontainers(disabledWithoutDocker = true)`。两者都要有，且 catch 里必须留 `log.error`，
  否则"有 Docker 但镜像拉不下来"这条路径上没有任何线索。
  ③**基类的约定用反射守，不用真容器**。11 个基类的可执行行几乎都在"起容器 + 注入属性"里，
  单测跑一遍要拉 mongo/es/rocketmq/pulsar，几分钟起步，而这些行本来就被使用方的 IT 真实执行过。
  `ContainerBaseContractTest` 扫 `target/classes/org/asura/test/container` 下的 class 文件
  （`Class.forName(name, false, loader)`，**不初始化**，否则静态块直接 start 容器），断言五条约定：
  数量 11、`public abstract` 且命名 `Abstract*IntegrationTest`、`@Testcontainers(disabledWithoutDocker = true)`
  （组合基类用 `getAnnotation` 走继承）、字段不带 `@Container`、容器必须是静态单例（内部类封装也算）。
  校验过"守卫真的会红"：把 Redis 基类的 `disabledWithoutDocker` 改成 false，立刻报
  `AbstractRedisIntegrationTest 的 disabledWithoutDocker 必须是 true`。
  ④**软失败会把"真失败"吃干，必须有一条 IT 把 11 个基类逐个真起一遍。** `tryStart` 吞异常返回 null 的设计
  会让继承方 IT 全部"跳过"，`mvn verify` 依旧全绿——本轮就是靠 `ContainerBaseStartupIT` 才发现的：`asura-test`
  自己的 classpath 里没有任何 JDBC driver，`JdbcDatabaseContainer` 抛 `NoDriverFoundException` 被吞成 null，
  MySQL 基类实际上永远连本地 3306。写这条 IT 时又踩到两个反射坑：静态字段不参与继承（`AbstractMySQLMongoIntegrationTest`
  的 `MYSQL` 声明在父类，`getDeclaredField` 在子类上直接 `NoSuchFieldException`，要沿 `getSuperclass()` 往上找，
  且要触发**声明类**的 `<clinit>`）；Consul 端口映射成功 ≠ API 可用（agent 还要选一次 leader，探测必须轮询）。
    另记一条判断：`asura-kafka` 用 `@EmbeddedKafka`（进程内 KRaft）而不用容器，是刻意的——启动更快、不占 Docker，
  不该为了"七个基类统一步调"硬加一个 Kafka 基类。

- `asura-redisson` + `asura-redisson-interface`：远程服务的契约与实现分两个模块，测试也分两层——
  契约模块 10 条 DTO 单测（`HelloRequestTest`，校验规则在紧凑构造器里，客户端和服务端共用同一份），
  服务模块 87 条单元 + 4 条 `RemoteServiceIT`（真经 Redis 发出去、由注册的实例执行、结果编码回来）。
  第五轮（4.6.180）补的一条值得记：**校验要在拿远程代理之前**。`remoteHello()` 原来写
  `return remoteService().hello(new HelloRequest(name, repeat))`，Java 从左到右求值，先执行 `remoteService()`——
  参数非法时也已经碰过一次 `RedissonClient`。补"超长 name → 400"的测试时（故意不打桩 `redissonClient`）
  直接 NPE 才暴露出来，改成先构造 DTO 再取代理。
  最值得记的一条：**远程调用的失败模式是超时，不是报错**。DTO 里一个 `Instant` 字段没被 codec 支持，
  服务端抛 `InvalidDefinitionException`，但这个异常不回到调用方——客户端等 30 秒拿 `RemoteServiceTimeoutException`，
  之后连返回 `long` 的 `ping()` 都报 `No ACK response`。一次序列化失败废掉整条通道，日志里只有"超时"。
  所以远程服务契约必须有**覆盖 DTO 每个字段**的集成测试；只测"能调通"不够，要断言 `servedAt` 这类字段往返不丢。
  另一条：`@Value` 配的属性写在 YAML 里层级错了（本该顶层 `asura:`，写进 `spring:` 下），Spring 不报错，
  只是悄悄用默认值——断言里带一个"配置确实生效"的具体值，才能发现这类问题。
- `asura-http-client`：已整改完成，20 条测试（7 + 5 + 5 纯单元 + 3 集成），可作为"HTTP 客户端 + TestRestTemplate"的参考样例。
  关键点有三个：①Boot 4 的 `TestRestTemplate` 要用 `spring-boot-resttestclient` +
  `@AutoConfigureTestRestTemplate` + `webEnvironment = RANDOM_PORT` 三件套才注册 bean，缺一个就是
  `No qualifying bean of type TestRestTemplate`；②应用默认开 HTTPS + 自签证书，集成测试要加
  `properties = "server.ssl.enabled=false"`，否则 PKIX 直接失败；③`FileTest` 原来带 `@SpringBootTest`
  且硬编码作者本机 D 盘路径，改成 `@TempDir` 后变纯单元，耗时从 3.4s 降到 0.09s。
- `asura-resilience`：已整改完成（第二轮 1.3.0 + 第四轮 4.6.106 错误信封），42 条纯单元（行 158/158 = 100%，方法 58/58，类 15/15，分支 19/24）+ 18 条集成（无容器），可作为"保护策略 + 错误信封"的参考样例。
  本轮语义修正三条：① Sentinel 的 `blockHandler` 原来 `return "系统繁忙，请稍后再试！"`——注解方式下控制器照样回 **200**，
  网关/埋点/调用方全记成成功，与 resilience4j 那条链路的 429 自相矛盾；改成抛 `RateLimitedException`，由 advice 统一翻成 429 + `Retry-After`。
  ② advice 里只写业务异常分支时，404/405/415/406 会落容器 `/error`（带 `"trace"` 整堆栈）；改成 `extends ResponseEntityExceptionHandler`
  并覆写 `handleExceptionInternal`，标题换中文、补 `type=about:blank` 与 `instance`。
  ③ `StringHttpMessageConverter` 默认声称能产出 `application/xml`，`Accept: application/xml` 打返回 `String` 的端点会得到
  `200 + application/xml + 纯文本`；收窄成 `text/plain` 后变 406。**收窄时不能加 `MediaType.ALL` 兜底**——`isCompatibleWith` 是双向的，
  `*/*` 让 xml 也"兼容"，第一版就是这么写的、实测仍然 200，只能靠真打一次 `Accept: application/xml` 验证。
  测试侧的连带坑：错误响应变成 `application/problem+json` 后，`TestRestTemplate` 的 `String.class` 提取既可能抛
  "Error while extracting response"，也可能协商到 JSON 拿到带引号的 `"limiter3 result"`——IT 必须显式
  `Accept: text/plain, application/problem+json` 并用 `byte[]` 解码。
  这一轮修四处语义问题：**429 没发 `Retry-After` 头**（只有 body 的 `retryAfterSeconds`，网关/SDK 读的是头）；
  **fallback 读错实例名**（`circuitBreaker("circuitBreaker2")`、`retry("bulkheadA")` 都不存在，Registry 是 computeIfAbsent，
  静默造幽灵实例 → 日志永远 CLOSED/指标全 0）；**熔断端点靠 `new Random()` 决定成败**（不可复现、测试只能写"失败次数 0..40 之间"）
  且 fallback 只接 `CallNotPermittedException`、业务异常照样 500；**`@TimeLimiter` 任务跑在 `ForkJoinPool.commonPool()`**
  （并行度 = 核数-1，阻塞 3 秒会拖住整台 JVM 的 parallel stream）。顺带把限流端点从 `@RequestMapping` 收成 `@GetMapping`，
  HEAD/OPTIONS 不再消耗令牌。原来"不可达"的 `InterruptedException` 分支换池后变得可达可测，行覆盖从 98.04% 补到 100%。
  关键有四点：①被限流必须是 429、被熔断必须是 503，不能都冒成 500，`ResilienceApiIT` 直接断言状态码序列；
  ②resilience4j 的"配置契约"值得单测——`Resilience4jConfigIT` 从 `*Registry` 反查阈值，
  这类配置写错了运行时不会报错；③`TestRestTemplate` 在 Boot 4 需要同时引 `spring-boot-resttestclient`
  与 `spring-boot-restclient`，缺后者会报 `NoClassDefFoundError: RestTemplateBuilder`；
  ④**注解类行为单测测不到切面**：直接 `new` 出来的 controller 调 `@CircuitBreaker` 方法，异常会原样冒出、
  fallback 不触发，只能用"方法体本身的行为"做断言，切面效果交给 IT；fallback 是 `private`，
  断言兜底文案要 `ReflectionTestUtils.invokeMethod`。
- `asura-multi-datasource-transaction`：第四轮 4.6.103 错误信封复验完成，第七轮补唯一键归一化。
  **89 条纯单元**（4.6.135 清掉最后 9 个分支缺口后：行 278/278 = 100%、分支 90/90 = 100%、方法 70/70）+ **28 条集成**（9 条手工 IT + 8 条 MockMvc API IT +
  10 条真端口信封 IT + 1 条并发改名 IT，MySQL 8.4 + Mongo 7 副本集），可作为"跨库事务 + 多事务管理器 + 错误信封"
  的参考样例。
  **第七轮（唯一键归一化）**：`uk_platform_salary_item_code` 的入参是裸 `@RequestParam`，`" TR-1 "` 与 `TR-1`
  在 MySQL 眼里两个值——同一编码能建两条，而且因为 `rename`/`getByItemCode` 也拿原始入参查，
  带空格改名会 404 或改到影子记录。修法是 service 三个入口统一 `normalise`（写、改、查同一份归一化），
  `/aggregate` 回显跟着归一化值走；断言点 `whitespaceCannotBypassItemCodeUniqueness` +
  `renameAndGetMatchTrimmedCode`。
  第四轮补三条：①**乐观锁冲突必须是 409**——原来的 `OptimisticLockingFailureException` 没处理器，六并发改名
  实测 1×200 + 5×500，body 还带整条堆栈；`ConcurrentRenameIT` 用 10 线程 + `CountDownLatch` 同刻打真端口，
  断言"只能是 200 或 409、409 是 problem+json 且标题中文、最终 version 等于成功次数"，并且**最多重试三轮
  直到至少出现一次冲突**——一轮全串行执行掉的话，409 分支等于没验（假绿）；②**下游库不可达是 503 不是 500**：
  停掉 Mongo 容器打 `/aggregate`，MySQL 正确回滚但对外 500，换成 `DataAccessResourceFailureException → 503`；
  ③**业务 404 空 body 也是信封缺口**：`ResponseEntity.notFound().build()` 与 `{"error":...}` 两套形状并存时，
  客户端得写多套解析，改成抛异常走同一条出口，断言里必须带 `$.instance`。
  关键点：①**事务编排与事务语义分开测**——"哪个管理器先开、先提交、失败全回滚"可以用 mock 管理器在单测里断言，
  而"两边是不是真的都回滚了"只有真库 IT 能证（Mongo 事务依赖副本集）；②MyBatis-Plus 3.5.19 的
  `getOne(Wrapper)` 走的是 `mapper.selectOne(wrapper, true)` **两个参数**，单测里只 stub 一个参数会静默返回 null，
  看起来像"查不到"；③纯单测里 `lambdaQuery()` 需要先 `TableInfoHelper.initTableInfo(...)`，
  否则报 `can not find lambda cache for this entity`；④"只有一条转发语句且必然抛异常"的方法，
  方法尾指令永远执行不到，覆盖率会一直显示未覆盖，要单独拆一条"服务不抛时端点正常返回"的用例；
  ⑤**提交阶段也要在 try 里**：原来 `commitAll` 写在 try 外，任一 `commit` 抛异常时 deque 里剩下的事务
  既不提交也不回滚，连接和 `TransactionSynchronization` 会挂在当前线程上；现在提交失败会把"还没提交的"
  统一回滚，并 error 日志说明"已提交几个、剩余几个"；⑥**切面的 `@Order` 不能写 `HIGHEST_PRECEDENCE`**，
  Spring 的 `ExposeInvocationInterceptor` 占 `HIGHEST_PRECEDENCE + 1`，抢到它前面就取不到当前
  `MethodInvocation`，`@annotation` 参数绑定报 `Required to bind 2 arguments, but only bound 1`——
  纯单测看不出来，只有真代理的 IT 会炸；⑦**`updateById` 的返回值必须看**：`@Version` 冲突时它只返回
  `false` 不抛异常，"改失败"和"改成功"表现一致，要自己抛 `OptimisticLockingFailureException`。
  第三轮补三条：⑧**"外层还有事务"必须单独造一个调用方来测**——本切面的 Mongo 事务恒为新建，
  MySQL 那侧参与外层，外层回滚后 Mongo 已提交，就留下跨库孤儿文档。测法是在 IT 里加一个
  `@TestConfiguration` 包一层 `@Transactional`（默认 MySQL 管理器）的 `OuterTransactionCaller`，
  断言"MySQL 0 行 + Mongo 0 文档"，只测本切面自己的正常/回滚路径永远发现不了；
  切面里采样 `isActualTransactionActive()` 必须放在**开启任何事务之前**，否则自己开完就恒为 true；
  ⑨**MockMvc 不会把未处理异常翻成 500**，它直接抛 `ServletException`——所以"接口失败回 500"这种契约
  必须在 `@RestControllerAdvice` 里显式接住（本模块接 `IllegalStateException`），否则测试红、线上绿，
  两边行为不一致；⑩**Boot 4 的 `spring-boot-starter-test` 不再自带 `AutoConfigureMockMvc`**，
  模块要在 pom 里补 `spring-boot-webmvc-test`（test scope），否则 IT 编译期就报
  `程序包 org.springframework.boot.webmvc.test.autoconfigure 不存在`。
- `asura-temporal`：第三轮纵向审计完成（1.4.0），65 条纯单元（行 224/224 = 100%、分支 64/64 = 100%）
  + 10 条 `OrderApiIT`，可作为"工作流/长流程 + 不启外部服务测试"的参考样例。
  第三轮新增「覆盖率 100% 也会漏」的三条测法：①**"插库成功、工作流没起来"要用两段式断言**——
  先让 `newWorkflowStub(...).processOrder(...)` 抛 `StatusRuntimeException`（Temporal 不可用），断言 503；
  再把 `newUntypedWorkflowStub(id).describe()` 改成抛 `WorkflowNotFoundException`，重下同一单断言
  `202 + resumed=true` 且**金额取库里的值**（重试请求故意带不同金额），单靠"重复下单 → 409"一个用例永远发现不了；
  ②**金额精度要跨 `double` 与 `DECIMAL(10,2)` 两个世界验**：`88.555` 断言落库 `88.56`（旧实现按 88.555 扣款），
  超上限 `1e9` 断言 400 且不落库（旧实现 DECIMAL 溢出 → 500）；
  ③**SDK 的运行时异常要单独回放**：`WorkflowNotFoundException` 在 mock 里手造
  （`new WorkflowNotFoundException(WorkflowExecution, msg, null)`）比让真实 Temporal 返回 NOT_FOUND 稳定。
  关键点：①工作流语义用官方的 `TestWorkflowEnvironment`（进程内测试服务）跑，信号/查询/活动重试都是真实语义，
  **不需要 docker、不需要 7233 端口**，所以留在 `*Test`；②30 分钟超时这类分支用 `testEnv.sleep(Duration)`
  推进虚拟时间，真的等三十分钟是不可能的，但"没人审批 → RISK_TIMEOUT"恰恰是线上最常见的终态，必须测；
  ③落库那一段必须走真库（`OrderApiIT` + `@MockitoBean WorkflowClient`）：`UpdateWrapper` 手写列名和
  `@TableField("`status`")` 的反引号，参数名错一个字母时 mock 单测全绿、真库直接 500；
  ④"工作流内存状态"和"数据库状态"是两份，落库要走活动，且活动失败不能反过来改变工作流结论——
  测试里用一个只有 `recordStatus` 会抛的 `OrderActivity` 实现单独起环境，断言订单仍然是 `PAID`；
  ⑤启动类的 `main` 用 `mockConstruction(SpringApplication.class)`
  + `mockStatic(WorkerFactory.class)` 覆盖，顺手钉住"注册工作流与活动 + `factory.start()`"——
  少一行 `start()` 进程照样起、接口照样能调，只是所有工作流都没人消费。
- `asura-redis-reactive`：第六轮语义审计完成（userId 归一 + `loginAt` 类型，4.6.161）。113 条纯单元
  （行 331/331 = 100%，分支 142/142 = 100%，方法 96/96）+ 28 条 `SessionApiIT`（redis:7-alpine），
  可作为"响应式 Redis + WebFlux"的参考样例。
  **入库前先归一业务 id**：`" u2 "` 与 `"u2"` 各建一条会话、在 ZSet 里各占一个名次，
  分数语义是"累计登录次数"，于是同一个人看起来是两个用户——key 的唯一构造点（`SessionKeys`）与
  写入方（`login` 的 Hash/TTL/ZINCRBY）必须用同一个 trim 后的字符串；读取、登出、查名次也要归一，
  否则"写进去的是 A、读的是 B"。
  **同一份坏数据不能两个接口两种答案**：`loginAt` 是字符串时 `((Number) x)` 抛 `ClassCastException`，
  它不在"数据读不出来"的白名单里，于是 `GET /sessions/{id}` 是 500、`/sessions/{id}/raw` 是 200、
  `corruptSessionReads` 不动。凡是"反序列化成功但类型不对"的路径都要翻成白名单里的异常，
  让同一份坏数据在详情与原始视图上给出一致结论。
  **mock 的包装类型默认值是 `0` 不是 `null`**：`TypedTuple#getScore()` 返回 `Double`，
  不显式 `thenReturn(null)` 就测不到 `score == null` 那一支，分支覆盖会永远差一格。
  **advice 必须有 `Exception` 兜底**：驱动层抛的异常（Lettuce 的 `RedisCommandExecutionException`、JDBC 的
  `SQLException` 包装）不在业务包里，写分支时想不到，一漏就落到 `DefaultErrorWebExceptionHandler`，
  回的是带 `timestamp`/`path`/`trace` 的默认体；配 `server.error.include-message/include-stacktrace: never` 做第二层。
  `SessionApiIT#wrongTypeKeyFailsAsProblemDetailInsteadOfDefaultErrorBody` 就是这条的回归锚点
  （往会话 key 塞 String 冒充 Hash，断言 500 + `DATA_UNREADABLE` 且 body 里没有 `trace`）。
  **WebFlux 的错误信封和 MVC 是两套类**：404 走 `org.springframework.web.reactive.resource.NoResourceFoundException`
  （路径只在消息里，没有 getter）、405/415/406 走 `org.springframework.web.server` 下的
  `MethodNotAllowedException` / `UnsupportedMediaTypeStatusException` / `NotAcceptableStatusException`，
  继承 `ResponseEntityExceptionHandler` 覆写 MVC 那几个方法是接不到的。
  `ServerWebInputException` 同时代表"参数类型错"和"坏 JSON"，判据只能用原因链里有没有
  `TypeMismatchException` / `NumberFormatException`——用 `getMethodParameter() != null` 会把坏 JSON 误判成参数错。
  IT 侧断言框架错误一律加 `doesNotContain("timestamp")`，否则"接住了"和"没接住"看起来都是 4xx。
  关键点：①**幂等顺序要靠 `then` 串，不能 `flatMap`**——"写 Hash → 设 TTL → 加分"三步有依赖，
  `flatMap` 会并发；单测里把 mock 的每次调用记进 list，再断言顺序，是唯一能钉住它的办法；
  ②**"创建 publisher" ≠ "发送命令"**：`template.opsForZSet().incrementScore(...)` 在组装期就求值，
  分支不执行时只是没被订阅，所以 `verify(never())` 对响应式方法不成立，要断言真正有副作用的命令；
  ③`top(0)` 一类"非正数走默认值"的分支最容易绕过上限配置（原写法只对正数 `Math.min`，传 0 直接取 10 条），
  单测要同时覆盖 0、负数、超大值三种入参；④`thenReturn(helper())` 里 helper 自带 stubbing 会
  `UnfinishedStubbingException`，先建局部变量再 `thenReturn`；
  ⑤**"减 1 分当离榜开关"在累加语义下必然漏**：分数是累计登录次数，登录两次就是 2 分，登出一次减不到 0，
  人会永远留在榜上；改成一登出就 `ZREM`（幂等），并补 `logoutAfterRepeatedLoginStillLeavesRanking` 回归；
  ⑥**`Duration` 只判 `isNegative()/isZero()` 挡不住亚毫秒**，`toMillis()` 截断成 0 后 `PEXPIRE key 0`
  等于立刻删 key，校验要按毫秒判；
  ⑦**缓存读用 `ofType` 不用 `cast`**：脏类型 `cast` 抛 `ClassCastException` 变成永久 500，
  `ofType` 当作未命中回源并覆盖，能自愈；
  ⑧**"先 `HLEN` 再 `DEL`"是两次 RTT 且有竞态**，只用 `DEL` 的返回值判存在，并 `defaultIfEmpty(0L)`
  防止空结果静默返回 204。
  第三轮起真 Netty + 真 Redis，用 `curl` 和一个叫 `stats` 的 userId 找到四处"HTTP 全绿、结果错"的问题：
  ⑨**集合路径下的固定段会吃掉同名主键**：`/api/sessions/{userId}` 和 `/api/sessions/stats` 并存时
  Spring 常量段优先，`userId=stats` 的用户 201 之后永远 200 拿到别人的统计对象。单测直接调方法、
  不经路由表，所以抓不到；必须起真端口用一个"撞名字"的 id 走一遍。修法是把统计挪出集合路径（`/api/stats`）；
  ⑩**"读不出来的数据"要先分类再决定状态码**：同一个脏 Hash 在三种形态下分别落 500/500/400，
  其中 400「请求参数不合法」把库里的问题算到调用方头上。会话这种可再生数据统一翻 404（`onErrorResume`
  只认 `SerializationException`/`IllegalStateException`/`IllegalArgumentException`），
  **但连不上 Redis 必须原样冒出去**，否则一次 Redis 事故会伪装成"全员未登录"；
  ⑪**`Flux` 直出接口时错误发生在 200 之后**：ZSet 里一个裸成员就让客户端收到"200 + 半截数组"，
  日志是 `ServerHttpResponse already committed (200 OK)`。有界结果（榜单、在线列表）应 `collectList()`
  再返回，让错误落在首字节之前，才能变成 5xx + 专用 code（`DATA_UNREADABLE`）；
  ⑫**`defaultValue` 把"没传"和"传 0"压平**，`?top=0` 静默返回 10 条——与 `asura-webflux` 的 `?max=0`
  同款，两个模块统一成"`null` 才是没传，`<= 0` 报 400"；
  ⑬**造假数据要绕过序列化器**：`template` 会替你序列化，写不出"别人写的脏值"；
  用 `connectionFactory.getReactiveConnection().hashCommands().hSet(ByteBuffer…)` 直接写裸字节，
  并在 `finally` 里清掉 ZSet 成员（容器是 JVM 级单例，脏成员会让同类用例连带失败）；
  ⑭接口从 `Flux` 改 `Mono<List>` 后，客户端断言要换 `ParameterizedTypeReference<List<String>>`，
  `bodyToFlux(String.class)` 会把整个数组当成一个字符串元素。
- `asura-neo4j`：已整改完成，30 条纯单元（行覆盖 54/56 = 96.43%、分支 10/10，只剩 `main` 两行）+ 9 条集成
  （`neo4j:5.26`），可作为"图数据库实体 + 容器基类"的参考样例。
  关键点：①`@EnableNeo4jRepositories` 的包名写错不会报错，只表现为 `No qualifying bean`，
  而上下文照样能起（SDN 连接懒加载），极易误判成依赖缺失；②测试必须 `@BeforeEach` 清库 + 自造数据，
  原脚本靠执行顺序和库里已有 id（`findById(25L)`）才跑得通；③继承 `asura-test` 的
  `AbstractNeo4jIntegrationTest` 即可，容器是 JVM 级单例，无需在每个类里 `@Container`；
  ④`@Data` 会把 `id` 编进 `hashCode`，而 `@GeneratedValue` 在 `save` 时回填 `id`——
  实测 `save` 之后 `cities.contains(city)` 直接变 `false`，`HashSet` 里的元素"失踪"；
  修法是 `@EqualsAndHashCode(onlyExplicitlyIncluded = true)` 只让业务键参与比较；
  ⑤`@Relationship` 的 `INCOMING` 方向写反会静默落库成反向边（`(city)-[:LIVED_IN]->(actor)`），
  IT 里必须用 Cypher 断言真实方向，不能只断言"读回有值"；
  ⑥派生查询返回单值 + 重名 = 抛 `IncorrectResultSizeDataAccessException`（不是返回第一条），
  按名字查一律返回 `List`；
  ⑦无参构造器删不掉：SDN 读节点走"无参构造 + setter"，删了单测照样绿、只有容器测试会报实例化失败；
  ⑧`Node1:22-23`/`Node2:22-23` 这种空构造器不写 `new Node1()` 就永远是 0 覆盖，别误当成"不可测代码"。
- **已修的负载敏感 flaky**：`asura-code-executor` 的 `JavaSourceRunnerTest.killOnTimeout` 曾
  在整仓并行构建时偶发失败，报"编译超时（2 秒）"而用例断言的是"执行超时"。根因是
  `properties.timeout()` 同时被当作**编译超时**和**执行超时**：用例传 2 秒，机器满载时 `javac`
  冷启动就要 2 秒以上，还没进入执行阶段就被判成超时。单模块复跑全绿，所以它是"只在满载时现形"。
  修法：`CodeExecutorProperties` 新增 `compileTimeout`（默认 30s，与 `timeout` 各自独立兜底），
  `JavaSourceRunner.capture()` 增加第三个参数收"这一阶段的预算"，编译传 `compileTimeout`、
  运行传 `timeout`。**没有**在测试里放宽断言——放宽容差会让这条用例失去意义，而根因在代码里。
  钉住修法的两条用例：`compileBudgetIsIndependent`（运行 1s、编译 60s，程序瞬间结束必须成功）与
  `tinyCompileBudgetFailsAtCompileStage`（编译 1ms、运行 20s，必须死在编译阶段），
  后者若编译误用运行预算就会正常输出，立刻变红。
  顺带修掉一个文案问题：`toSeconds()` 会把 1ms 的配置显示成"编译超时（0 秒）"，看起来像没配置，
  改成 `formatLimit()`：不足 1 秒显示毫秒。真机实测 `--asura.code-executor.compile-timeout=1ms`
  → `编译超时（1 毫秒）`，`--asura.code-executor.timeout=2s` 跑 sleep 5s → `执行超时（2 秒）`、wall time 3.3s
  （差的 1.3 秒就是编译，没被算进运行预算）。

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

现值和门槛都在 `MODULE_REVIEW` 4.25 节记账。规则两条：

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
3. 门槛是护栏还是目标？护栏设"现值 -1~2 个点"，目标写在 `MODULE_REVIEW` 里，两者不要混。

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

### 现在的位置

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

## 10. 模块体检：13 项与一条命令

### 为什么要有这一层

前面九节的规则都很具体，但散在九个脚本里。每轮改完一个模块要手工拼 9 条 `bash` + 2 条 `mvn`，
**漏一条就不会发现**。4.6.190 的 `HttpClient` 连接泄漏就是这么漏的——它不在任何一条命令的覆盖范围里，
是改 consul IT 时顺手撞见的。质量不能取决于"这一轮有没有想起来查"。

### 13 项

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
| 12 | 文档数字 | `check-doc-numbers.sh` | README 写的测试条数与报告不符 |
| 13 | 测试卫生 | `check-test-hygiene.sh` | `@MockBean`/`@SpyBean`，或方法内新建 HTTP 客户端 |

`check-doc-numbers.sh` 认两种语序：`N 条单元` / `单元测试 N 条`（集成同理）。README 里出现
"单元测试""集成测试"字样但写不出可解析条数的，行内标 `⚠…没写数字，无法校验`，并在结论后
单列清单——**不许静默跳过**：4.6.298 之前只有 31 个模块真被核对，44 个整模块跳过，
跳过的一堆里就埋着 `asura-completablefuture 41/45`、`asura-redis 94/98`、`asura-schedule 107/108` 三处漂移。
纯 POM 模块（无 `src/*/java`）不计缺口。判定前先 `rm -rf <模块>/target/surefire-reports` 再重跑，
孤儿 XML（删了测试类没清 `target/`）会让目录看起来"有报告"，但数字不是本轮的。

模块数也被同一支脚本管（`4.6.310` 起）：根 POM 的 `<module>` 数是唯一口径，`N 个子模块` 与
`全部 N 个模块` 两种写法会被逐个对账；`N 个 pom.xml` 单独对全仓 pom 文件数（含根，比子模块多 1）。
只认"明确断言总数"的写法——"黑名单 71 个模块""其中 74 个模块"这类子集/历史口径不算漂移，
否则检查器自己会天天误报。模块数是全仓常量、不依赖报告新旧，所以 `--strict` 下**即便是全仓扫描也判失败**；
测试条数在全仓扫描时仍只作线索（报告可能陈旧）。

同一支脚本还管 `MODULE_REVIEW.md` 的条目编号唯一性（`4.6.311` 起）：`### 4.6.N` 重号会让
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
剩余清单与"哪几个不该迁"的判定见 `MODULE_REVIEW.md` 4.6.226。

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

第 10~13 项是 4.6.191 新增的。四项的共同点是：**测试全绿也发现不了**。
Jackson 2 与 3 序列化普通 POJO 的输出一致；H2 兼容模式能跑通大部分 SQL；
文档数字没人会去数；测试里漏连接池的代价在中间件那边（429），不在断言这边。

### 怎么跑

```bash
./scripts/healthcheck.sh                        # 全仓 13 项，50 秒，不起容器
./scripts/healthcheck.sh asura-kafka            # 该模块 13 项 + 单测 + 覆盖率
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
| L1 | 13 项静态，全仓 | 50 秒 | 否 |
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

1. `./scripts/healthcheck.sh <模块>` 13 项全 PASS；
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

### 七个步骤与各自的失败含义

| # | 步骤 | 命令 | 失败意味着 |
| --: | :--- | :--- | :--- |
| 1 | 脚本自检 | `check-script-safety.sh --strict` | `scripts/` 里有脚本语法错误，或写了 `$VAR（` 这种"裸变量紧贴全角字符"——`set -u` 下会被当成变量名的一部分，脚本静默炸在半路 |
| 2 | 全仓 install + 覆盖率 | `mvn -B -ntp -fae install -Pcoverage`（完整模式再加 `-Pintegration`） | 有模块编译不过或测试红；`-fae` 一次给全部清单 |
| 3 | 集成测试不许静默跳过 | `check-it-not-skipped.sh`（读 failsafe 报告的 `tests/skipped/failures/errors`） | **跳过不等于通过**：`disabledWithoutDocker=true` 让整类测试静默跳过、汇总行还是 SUCCESS；报告数为 0 同样判失败 |
| 4 | 覆盖率：全局 ≥ 75% **且** 无模块跌破基线 | `coverage-summary.sh --fail-under 75` + `--check-baseline` | 全局门槛挡不住单模块退化，见下节。`--skip-it` 模式也跑这条 |
| 5 | 全仓体检 | `healthcheck.sh --all [--with-deps]` | 结构/端口/BOM/H2 残留/错误信封/空壳测试/文档数字 等 13 项 |
| 6 | 变异测试（仅 `--with-mutation`） | `mutation-check.sh --all` | 白名单模块的断言被写弱/被删，覆盖率看不出来（见 9.5 节），CI 上拆 3 片各约 25 分钟 |
| 7 | 清容器与孤儿卷 | `clean-testcontainers.sh`：容器按 label（带 `-v`）+ 匿名悬空卷 | 不清会占满 Docker 内存与虚拟盘，后面的容器起不来（`io_setup() failed with EAGAIN` / `error number 28`） |

第 3 步是发版闸门（扫全仓现存报告）；日常改一处用 `./scripts/it-check.sh <模块>` 顶上去，
它把同一套判据（Docker 不可用退 2、`skipped > 0` 判失败、收尾清容器）压成一条命令。

### 第 4 步为什么要两条：全局门槛 + 模块级基线

全仓行覆盖率 99.20%（仅单测口径），而门槛是 75%。这个门槛从 1.6.x 早期设下就没动过，
现在它是**装饰品**：把 `asura-admin` 的测试删掉一半，全仓还有 98.x%，照样过线。

所以第 3 步有两条断言：

| 断言 | 当前数字 | 挡什么 |
| :--- | :--- | :--- |
| 全局 ≥ 75% | 99.20%（单测）/ 98.46%（含 IT） | 整体崩盘（删除大块测试、注释掉整个 IT 类） |
| 模块级无回退 | 71 个模块逐个记 | 单模块被稀释掉的退化 |

`scripts/coverage-baseline.txt` 就是那 71 行数字，格式
`模块<TAB>行覆盖率<TAB>代码行数`，带一段口径注释。规则四条：

1. **只许升不许降**：低于基线 0.5 点即失败（容差只给浮点抖动，不给真实退化留空间）。
2. **口径是"仅单测"**：`mvn -B verify -Pcoverage -Dtest='!*IT'`。
   为什么不用"单测 + IT"：IT 要 Docker、要容器、全仓 60-90 分钟，没人会在每次改动后跑；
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

反向验收（`MODULE_REVIEW` 4.6.238）确认了它们会红，同时也确认了两条边界：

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
./scripts/release-check.sh               # 完整回归（要 Docker，约 60-90 分钟）
./scripts/release-check.sh --skip-it     # 只跑单测 + 体检（无 Docker 时用，约 25 分钟）
./scripts/release-check.sh --with-deps   # 再跑依赖最新版巡检（联网）
./scripts/release-check.sh --offline     # 强制离线（依赖都在本地仓库时更快）
```

结论行要贴进发版 commit message，例如：

```
release: 1.6.7-SNAPSHOT

发版前回归：release-check.sh 全绿（单测 57xx、IT xxx 条 skipped=0、覆盖 98.x%、体检 PASS 13/FAIL 0）
```

不要只写版本号——半年后回看这条 commit，唯一想知道的就是"当时跑过什么"。
