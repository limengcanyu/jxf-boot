# Asura Boot 项目架构文档

## 1. 项目概述

Asura Boot 是一个基于 Spring Boot 4 的多模块工程模板，主干分支为 `spring-boot-4.x`，当前包含 **75 个子模块**，覆盖依赖管理、Web 接口、数据访问、缓存、消息队列、工作流、可观测性、AI 集成等方向。

每个技术点一个模块、模块内自带可运行的启动类与示例代码，既是技术选型参考，也可作为新项目脚手架的取材来源。

## 2. 模块分类

### 2.1 依赖与构建（pom 打包）

| 模块名称 | 作用 | 打包方式 |
| :--- | :--- | :--- |
| `asura-bom` | 对外发布的版本清单，版本管理继承自根 pom（根 pom 同时管住仓库内全部模块坐标，含三个 `-deps` 的 `<type>pom</type>`） | pom |
| `asura-webmvc-deps` | 聚合 Spring WebMVC 相关依赖 | pom |
| `asura-webflux-deps` | 聚合 Spring WebFlux 依赖（只放 compile 依赖：pom 类型依赖传不出 `test` scope，`reactor-test` 由使用方自引） | pom |
| `asura-mybatis-plus-deps` | 聚合 MyBatis-Plus 依赖（starter + extension + jsqlparser），接入 MP 的模块只引这一个 | pom |

### 2.2 公共基础

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-common` | 仅两个 ID 库（ulid-creator、java-uuid-generator） | 动态列表格的数据载体与三个纯函数（取列 / 表头 / 数据行）、`HttpUtils.encodeUtf8`、有序 ID 工具 `UlidGenerator`（Crockford Base32，可反解时间）与 `UuidV7Utils`（48 位毫秒时间戳 + 随机位，生成即有序） |
| `asura-basic` | Spring 基础能力 | 三组演示共用一个启动类：自定义注解 + 审计切面（枚举类型、慢调用告警）、四种 AOP 通知与 `@Order` 顺序、两层参数校验（含分组语义）与统一异常出口（端口 8174） |
| `asura-configuration-processor` | Spring Boot 配置元数据 | `spring-boot-configuration-processor` 生成 `spring-configuration-metadata.json`（须在 pom 的 `annotationProcessorPaths` 里显式追加）；record 属性 + 线程池参数可验证（端口 8152） |
| `asura-auto-configuration` | `spring-boot-autoconfigure` | 自定义自动配置示例：`AutoConfiguration.imports` 注册 + record 属性 + `@ConditionalOnProperty`/`@ConditionalOnMissingBean`；自动配置包刻意放在启动类扫描范围外（端口 8151） |
| `asura-custom-starter` | `spring-boot-autoconfigure` | 可复用 starter 骨架：`@AutoConfiguration` + record 配置 + `acme.enabled` 开关 + 配置元数据，只依赖 autoconfigure 不引 web |
| `asura-custom-starter-test` | 引用 `asura-custom-starter` | starter 的使用方示例：`ObjectProvider` 取可选 Bean、`ProblemDetail` 错误体、开关关闭返回 503（端口 8092） |

### 2.3 Web 与接口层

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-restful` | Spring MVC、springdoc | RESTful 接口规范：统一响应体、统一异常出口（400/404/405/415/500）、`PageSupport` 分页越界返回空列表、`@JsonFormat` 修 `LocalDateTime`；文档换掉 knife4j（4.5.0 与 springdoc 3.x 不兼容导致 `/v3/api-docs` 500）改用官方 springdoc；另有文件上传（单/多文件、防路径穿越、部分失败返 207）与有序 ID 示例端点 `/example/id/*`（端口 8141，context-path `/api`） |
| `asura-knife4j` | Knife4j 5.0.0（OpenAPI 3，Boot 4 专用 starter）、springdoc 3.3.1 | 演示 knife4j 在 Boot 4 上怎么真正用起来：4.5.0 按 springdoc 2.x 编译、`knife4j.enable=true` 必 `NoSuchMethodError`；5.0.0 起官方有 `knife4j-openapi3-boot4-spring-boot-starter`（对齐 springdoc 3.3.0），据此换 artifact 并把增强打开；UI 也从 Vue2 重写成 Next.js（`webjars/knife4j/5/_next/**`）；同 url 四 method、五种参数绑定、`@ApiResponses`/`@Schema` 用法各一例（端口 8177） |
| `asura-http-client` | RestTemplate、OkHttp 5 | HTTP 调用示例：单一启动类同开 HTTPS 9527 + 明文 8082；`Resource` 三种读法与路径穿越拦截；`TestRestTemplate` 集成验证（端口 9527/8082） |
| `asura-sse` | Spring MVC SSE | 订单状态推送：连接注册、心跳保活、发送失败即注销、Last-Event-ID 断线补发（端口 8103） |
| `asura-ssl` | HttpsUrlConnection、RestTemplate | 单向 TLS：服务端自签 p12 + 客户端独立信任库校验、可选并行明文端口；反向断言证明证书校验未被绕过（端口 8146） |
| `asura-i18n` | `MessageSource`、Micrometer | `I18nEnum` 文案按 `?lang=` → `Accept-Language` → `en` 取；占位符、异常提示、`@Async`/`@Scheduled` 线程都跟随语言（端口 8164） |
| `asura-jackson` | Jackson 2.x（应用层）+ Jackson 3（HTTP 层） | 两套 JSON 栈的分工与对齐：`ObjectMapper` 供应用代码注入、`JsonMapperBuilderCustomizer` 改 HTTP 层；`spring.jackson.date-format` 只管 `java.util.Date`，不给 JSR-310 配格式时两条链路差一个 `T` 且互相不认对方的输出；多态 `type` 与泛型 `TypeReference`、异常消息裁剪（端口 8184） |
| `asura-webflux` | Spring WebFlux | **响应式服务端范例**：SSE 流式推送 + 每订阅者独立背压（丢弃可观测）+ `Mono.zip` 并行聚合与超时降级 + 阻塞调用 `boundedElastic` 隔离（端口 8130） |
| `asura-graphql` | Spring GraphQL 2.1（MVC） | schema 驱动 + 双向 `@BatchMapping` 解 N+1、分页上限、错误扩展码，端口 8100 |

### 2.4 数据访问与 ORM

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-database-samples` | JdbcClient / JPA / jOOQ / R2DBC | 同一套 CRUD 四种实现，profile 切换，连真实 MySQL 8.4（同一实例多库隔离，端口 8112） |
| `asura-mybatis-plus` | MyBatis-Plus 3.5.19、MySQL 8 | MP 完整用法：分页 + 乐观锁 + 逻辑删除 + 自动填充 + 联表 XML 分页 + SQL 审计拦截器；domain 零 ORM 依赖，无 WHERE 更新被拦（端口 8107） |
| `asura-mybatis-plus-deps` | MyBatis-Plus 3.5.19 | MP 依赖聚合：starter + extension + jsqlparser；不含驱动、代码生成器与 join（下游模块按需自加） |
| `asura-mybatis-plus-druid-dynamic-datasource` | Druid、dynamic-datasource、MySQL 8 | 多租户按库隔离（一个实例、每租户一个 database）：请求头选库、`@DS` 优先级、运行时可开/删租户库、未知租户 404、Druid 池指标（端口 8108） |
| `asura-mybatis-plus-druid-multi-datasource` | Druid、MySQL 8 | 固定多数据源：三个物理库、注解选库、事务内不切库、跨库写靠补偿（端口 8109） |
| `asura-mybatis-plus-sharding-jdbc` | ShardingSphere 5.5.3、Druid、MySQL 8 | MP 跑在分库分表上：2 库 × 2 表（同实例两个 database）、user_id 定库 / order_id 定表、雪花 id 由分片层生成回填、无分库键查询广播、分页与 count 归并、全表 update 被拦（端口 8110） |
| `asura-shardingsphere` | ShardingSphere 5.5.3、Druid | 五套规则一套代码：只分表 / 只分库 / 分库分表 / 读写分离 / 字段加密，切 profile 即换规格；规则 YAML 与物理池分离装配、广播表、`!SINGLE` 兜底、逻辑库名可配置（端口 8111） |
| `asura-postgresql` | PostgreSQL + MyBatis-Plus | 多租户、逻辑删除、乐观锁、jsonb、幂等导入、事务、Flyway 迁移（端口 8094） |
| `asura-multi-datasource-transaction` | JDBC、MP、MongoDB | 跨 MySQL + MongoDB 的跨库事务：两个事务管理器、`@MultiTransactional` 切面统一开启/逆序提交/全量回滚（非 2PC，端口 8145） |
| `asura-flaw` | MyBatis-Plus | 典型 CRUD 结构，附 `SQLInjectionUtils` 注入检测（端口 8140） |
| `asura-ddd-structure` | MyBatis-Plus 3.5、MySQL 8 | DDD 分层：user/order/inventory 三上下文，domain 零框架依赖、跨上下文只走 api、乐观锁 + problem+json（端口 8106） |
| `asura-modulith-structure` | Spring Modulith 2.2、JdbcClient、MySQL 8 | 下单→扣库存→回写状态：user/order/inventory 三模块 + OPEN shared 内核，事件发布注册表保证不丢（端口 8105） |
| `asura-batch` | Spring Batch 6.1、MySQL 8（Testcontainers） | chunk / tasklet 流水线 / 单 tasklet 三种形态，HTTP 触发，执行记录落 `BATCH_*` 表（端口 8071） |

### 2.5 NoSQL

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-mongodb` | Spring Data MongoDB | 文档建模、Decimal128 金额、分页、聚合统计、乐观锁、副本集事务（端口 8093，与 `asura-redisson` 共用） |
| `asura-elasticsearch` | Spring Data Elasticsearch 6.x | 索引建模（Text/Keyword）、仓库 + NativeQuery、高亮搜索、过滤排序分页、聚合统计（端口 8097） |
| `asura-neo4j` | Spring Data Neo4j 8 | 图数据建模：三种关系方向（OUTGOING/INCOMING）、三层链式关系、派生查询；集成测试用 Testcontainers 起真实 Neo4j 5（端口 8193，无 REST 接口） |

### 2.6 缓存与分布式

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-redis` | Spring Data Redis | 注解缓存、cache-aside（防穿透/击穿）、Lua 限流、幂等、排行榜、失效广播（端口 8091，与 `asura-arthas` 共用） |
| `asura-redis-jedis` | Jedis | 把 Redis 驱动从 Lettuce 换成 Jedis：只改 pom、业务不动；Lua 原子计数与固定窗口限流、对象缓存（端口 8133） |
| `asura-redis-reactive` | Spring Data Redis 4（Reactive） | 响应式栈对照版：序列化上下文四件套（漏 hashKey/hashValue 只在真发 HSET 时才炸）、Hash 会话 + ZSet 活跃榜 + Value 缓存旁路的 `Mono`/`Flux` 写法、有顺序依赖的写用 `then` 串、`Mono.zip` 合并多往返、阻塞回源走 `boundedElastic`（端口 8131） |
| `asura-redisson` | Redisson 4.8 | 分布式锁（模板 + 注解 + 看门狗）、令牌桶限流、`RMapCache`、分布式任务、远程服务（端口 8093，与 `asura-mongodb` 共用） |
| `asura-redisson-interface` | 无依赖（仅 JDK） | Redisson 远程服务共享契约：`HelloService` + 类型化 DTO（record 自校验），调用方只依赖它、不引入服务端实现 |
| `asura-caffeine` | Caffeine 3.3 | 四个缓存空间各自策略（`SimpleCacheManager` 逐个建）、`@Cacheable`/`@CachePut`/`@CacheEvict`、原生 `Cache#get(key,loader)` 单飞、命中率监控（端口 8178） |
| `asura-cosid` | CosId 5.1.2（starter + store-jdbc / store-redis）、MySQL 8.4、Redis 7 | 分布式 ID：雪花号（租约机器号，槽位按 TTL 租用、到期回收，重启不重号）+ 号段号（一次领 step 个，本地分配）；同一个号的两个视图（long + base62 文本）由同一 codec 编码，不是两次取号；存储可切（`jdbc` 默认 / `redis` profile，切了就不需要 MySQL）（端口 8192） |
| `asura-hazelcast` | Hazelcast 5.7 | 分布式计数器：`IMap.merge` 原子自增、双节点 `tcp-ip` 组集群（A 写 B 读、`member` 区分节点）、`/api/cluster` 看成员数（端口：单机 8180，双节点 8181 + 8182，集群间 5701/5702） |

### 2.7 消息队列

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-kafka` | spring-kafka 4.x + Kafka Streams | 声明式建 topic、可靠发送（`acks=all` + 幂等）、手动提交位移、消费失败两条路径分开处理（业务异常 → `DefaultErrorHandler`；反序列化失败 → `ErrorHandlingDeserializer` + `DeserializationException` 不重试，否则一条坏报文会 seek 卡死整个分区）、死信 payload 保留原文（`byte[]` 走 `ByteArraySerializer`，不被编成 base64）、死信消费者独立容器（`StringDeserializer`，防止 `<dlt>-dlt` 死信风暴）、Streams 聚合（合并原 `asura-kafka-streams`）（端口 8096） |
| `asura-rocketmq` | rocketmq-client 5.5 | **顺序与分流范例**：按运单固定队列的顺序发送 + `MessageListenerOrderly` 顺序消费、单 topic 三 tag 过滤、延迟消息（端口 8125） |
| `asura-pulsar` | Spring Pulsar | **多订阅与消费语义范例**：一个 topic 两个订阅（Shared/Exclusive）、幂等折叠、原生死信（端口 8120） |
| `asura-rabbitmq` | Spring AMQP 4.x | durable 拓扑 + 死信队列、可靠发送（confirm/return）、JSON 转换器、消费幂等、重试与死信、fanout 广播（端口 8095） |

### 2.8 工作流与调度

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-flowable` | Flowable 8、MySQL 8 | BPMN 部署与审批流转（请假审批：经理 → HR → 归档）、JavaDelegate/ExecutionListener、历史轨迹与流程图片（真实 MySQL，IT 用 Testcontainers，端口 8098） |
| `asura-camunda` | Camunda 7.24、MySQL 8 | 流程引擎、Webapp、REST API；请假审批与订单履约两条 BPMN，业务表与流程实例同事务双写、按 `businessKey` 幂等、`BpmnError` 落错误边界、引擎级审计插件（真实 MySQL，IT 用 Testcontainers，端口 8186） |
| `asura-liteflow` | LiteFlow 2.16 | 规则/组件编排（下单链路：串行 + IF 分支 + WHEN 并行 + rollback 补偿，端口 8100） |
| `asura-statemachine` | Spring StateMachine 4 | 订单状态机（创建→支付→发货→送达→完成，含取消/退款；可执行事件由转移表推导，端口 8099） |
| `asura-schedule` | Spring Quartz、MySQL 8 | 结算批处理：JDBC JobStore（真实 MySQL，IT 用 Testcontainers）、禁止重入、失败重试转 DEAD、暂停/补跑（端口 8102） |
| `asura-temporal` | Temporal SDK 1.41、MySQL 8 | 订单工作流：小额直付、大额人工风控、支付失败转退款确认；Signal 推进、Query 读状态（端口 8143） |

### 2.9 安全

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-security` | Spring Security 7、MySQL 8 | JWT 登录（HS512 + issuer 校验）、URL 级与方法级双重鉴权、401/403 分开返回 problem+json（端口 8104） |
| `asura-jwt` | JJWT 0.13、java-jwt、jwks-rsa | JWT 签发/校验、JWKS 公钥校验；HS256 与 RS256 各一套工具类，claim 名走常量（端口 8189，`dev` profile） |
| `asura-admin` | Spring Boot Admin 4.2.0 | 监控端与被监控端一个模块打两个 jar（端口：监控端 8158 走 HTTP Basic，被监控端 8159） |

### 2.10 可观测性

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-monitor` | Actuator、Micrometer、Prometheus | 端点暴露策略（`dev` 全开 20 个 / `prod` 只留 `health,info,metrics,prometheus`）、自定义 `HealthIndicator` 与 `InfoContributor`、业务指标（端口 8156） |
| `asura-log` | Micrometer、Logback | 请求耗时指标（`http.request.*`）、慢请求事件告警、按 key 脱敏的请求日志、**traceId 贯穿**（`TraceIdFilter`：无上游时生成 ULID、有 `X-Trace-Id` 则沿用、finally 清 MDC）；`request.monitor.*` 配置（端口 8155） |
| `asura-logstash` | logstash-logback-encoder | JSON 日志输出到 Logstash（TCP）；`dev` 只打控制台，`prd` 才发 Logstash，MDC 的 `traceId` 作为顶层字段（端口 8154） |
| `asura-skywalking` | SkyWalking Toolkit 9.8 | 接入方式（`-javaagent`）+ 埋点 API（`@Trace`/`ActiveSpan`/`Wrapper`）+ `TraceIds` 三态自检（`AGENT_MISSING`/`NOT_INSTRUMENTED`/`TRACED`）与 `X-Trace-Id` 响应头。**agent 9.8 的 Spring MVC 插件只到 5.x，Boot 4 上自动埋点不生效，实测状态为 `NOT_INSTRUMENTED`**（端口 8175） |
| `asura-arthas` | Arthas Spring Boot Starter 4.3.6 | 被诊断对象 + `sc/tt/trace/stack/thread` 命令清单，agent 只绑 `127.0.0.1`（端口 8091，与 `asura-redis` 共用；Arthas agent 3658 / 8563） |

### 2.11 容错与限流

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-resilience` | Sentinel、Resilience4j 2.x | 限流/舱壁/熔断/重试/超时五件套：单一启动类 + profile 切换两套实现；拒绝时 429、熔断时 503（端口 8142） |

### 2.12 并发与高性能

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-netty` | Netty 4.2 | 服务端 + 客户端闭环：pipeline 责任链按 `name` 路由、临时/长连接两种发送、等回包不假成功（端口 8165，TCP 8023） |
| `asura-disruptor` | LMAX Disruptor 4.0 | 进程内内存队列：`ProducerType.MULTI` 多生产者、`tryPublishEvent` 满则 429 不卡请求线程、环大小 2 的幂启动校验、消费异常记日志后继续（端口 8179） |
| `asura-async` | `@Async`、TransmittableThreadLocal | 并行取数 + 超时降级、线程上下文透传、`void` 异步异常记录（端口 8101） |
| `asura-completablefuture` | JDK 并发（虚拟线程） | 组合式异步、最快返回、聚合；自定义执行器（`ArrayBlockingQueue` + `CallerRunsPolicy`）、超时与取消统一收口（端口 8187） |
| `asura-code-executor` | JavaParser、子进程（`javac`/`java`） | 提交源码 → AST 黑名单校验 → 子进程编译运行 → 回 stdout；超时强杀（编译与运行各自独立预算，`compile-timeout` 默认 30s 不占用 `timeout`）、输出按字符截断、默认关闭（端口 8170） |

### 2.13 工具与数据处理

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-guava` | Guava 33.8 | 集合、缓存、限流器（端口 8188） |
| `asura-hutool` | Hutool 5.8 | 发号（雪花，机器号可配）、脱敏、格式校验（类型白名单）、AES 字段加密（显式 ECB）、日期差；入参不合法的几种"Hutool 不报错但答案是错的"情况都在 service 收口（端口 8183） |
| `asura-tree` | 无外部依赖 | **扁平列表 ↔ 多根树**：逐个挂载建树（孤儿保留为根、重复 id 保留首个、父链步数上限检环）；`Collator(CHINA)` 中文名排序；组合条件剪枝，保留条件是"自身命中或有命中后代"——不按 `type == folder` 判断容器，否则 `plan`/`checklist` 这类带子节点但类型不是 folder 的节点会整枝丢子树；返回深拷贝（端口 8185） |
| `asura-fastexcel` | FastExcel 1.3（内含 POI 6） | **Excel 导入导出统一入口**：由 `ExcelFixedColumnAble` / `ExcelDynamicColumnAble` 声明列映射，SAX 流式解析 → JSR-380 逐行校验 → 结构化 JSON；行数上限 50000、错误回显上限 20 行；导出 xlsx 双 sheet 并给 `filename*` 中文文件名（端口 8173） |

### 2.14 AI 集成

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-ai` | Spring AI 2.1、MyBatis-Plus、MySQL 8（Testcontainers）、Tika | RAG 骨架：文档上传→解析排块→chunk 表与索引双写→检索拼提示词调模型；无 API key 时降级为"只回检索片段"，不接外部依赖也能启动；JWT 登录/登出（token 立即失效）、健康检查放行（端口 8132） |
| `asura-ai-alibaba` | Spring AI Alibaba 2.1（DashScope）、Redis | 通义千问对话 + 关键词路由工具调用（天气/计算器/向量检索）；向量检索走本地哈希向量 + 余弦相似度，不依赖模型；会话记忆与向量文档有 Redis 就持久化、连不上自动降级内存并在 `/api/health` 上报实际存储介质；向量、计算器、接口清单在无 Key 时照常可用，图像/语音固定 501 不回空壳（端口 8176） |

### 2.15 部署与运维

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-deploy` | jib-maven-plugin 3.5.1、kubernetes-maven-plugin 1.12.0 | 容器镜像构建与 K8s 清单生成，单一入口（端口 8160） |
| `asura-consul` | Spring Cloud Consul | 配置中心（KV 读配置 + watch 热更新）与服务注册；`spring.config.import` 只写 `consul:`，地址交给 `spring.cloud.consul.*`（端口 8153） |

### 2.16 其它

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-test` | Testcontainers 2.x | 测试基座：7 个中间件容器基类（Redis / PostgreSQL / MongoDB / Elasticsearch / RabbitMQ / Pulsar / RocketMQ，JVM 级单例 + 无 Docker 则跳过）+ `Wait` 轮询等待 |

## 3. 依赖管理架构

```
asura-boot (父 POM，parent = spring-boot-starter-parent 4.2.1)
    ├── <dependencyManagement>：全部第三方版本（Spring Cloud / Cloud Alibaba / Spring AI /
    │                          Spring Modulith / Spring Boot Admin / springdoc / Testcontainers 等）
    │
    ├── asura-bom           (对外发布的版本清单，继承本 pom，不重复声明版本)
    ├── asura-webmvc-deps   (WebMVC 依赖聚合)
    ├── asura-webflux-deps  (WebFlux 依赖聚合)
    ├── asura-mybatis-plus-deps (MyBatis-Plus 依赖聚合)
    │
    └── 业务模块 (asura-restful, asura-redis, ...)
            └── 以 asura-boot 为 parent，版本由父 pom 的 dependencyManagement 决定
```

**版本管理集中在根 pom，`asura-bom` 只是它的导出物。**
根 pom 的 `<dependencyManagement>` 除了第三方版本，还列了仓库内每个模块（`${project.version}`，
pom 打包的带 `<type>pom</type>`）——否则"导出物"导出不到自己：外部项目 `import` 了 BOM，
再声明 `asura-webmvc-deps` 仍然报 `dependencies.dependency.version is missing`。
仓库内模块因此不再写 `<version>`，切版本只改根 pom 一处；`check-bom-coverage.sh` 负责钉住这件事。

但"能集中管"不等于"都该集中管"。Boot BOM 已经管、而且**成对存在**的坐标不要在根 pom 里再覆盖一半：
Elasticsearch 客户端就是活例——`elasticsearch-java`（高层 API）和 `elasticsearch-rest5-client`（传输层）
必须同版本，后者由 `spring-boot-elasticsearch` 传递进来、版本只由 Boot BOM 决定；只把前者抬高，
编译和启动都不报，第一次真正发请求才 `NoSuchMethodError`（4.6.181）。所以这两个坐标**一律交给 Boot BOM**，
`check-bom-coverage.sh` 的第 5 项会拦下任何试图在根 pom 里管理它们的人。

**根 pom 的 `<dependencies>` 只放框架基座。** 父 pom 的 `<dependencies>` 会被每个子模块继承成真实依赖，
等于把库硬塞给全部 75 个模块和它们的消费者——历史上这里挂着 `fastjson2`、`feilong`、`xxl-tool`（全仓零使用）
和 `guava`、`hutool-all`、`commons-lang3`、Jackson 2（各只有一两个模块用），引入任一模块就是"两套 JSON 库 +
四个工具库"（4.6.183）。Jackson 2 的版本由 `com.fasterxml.jackson:jackson-bom` 统一决定（当前 2.23.1，
4.6.184 升过一次），不再逐坐标手写。现在只留 `spring-boot-starter-actuator/aspectj/validation/test`、`devtools`、`lombok`；


**Jackson 2 只剩两处，而且都不是"业务代码在用"。** Boot 4 的 HTTP 层是 Jackson 3（`tools.jackson`），仓库里剩下的
Jackson 2 用途可以归成两类：①**注解 jar**——Jackson 3 的 databind 仍依赖 `com.fasterxml.jackson.core:jackson-annotations` 2.x，
两代共用，不算"过时依赖"；②**演示模块** `asura-jackson`，专门演示"HTTP 走 3、非 HTTP 走 2"的分工。
原来记的"spring-kafka 没有 Jackson 3 版本可选"是**错的**：spring-kafka 4.x 早就提供了
`JacksonJsonSerializer`/`JacksonJsonDeserializer`/`JacksonJsonSerde`（内部用的是 `tools.jackson` 的 `JsonMapper`），
`spring.json.*` 那套配置键完全一样，4.6.189 已把 `asura-kafka` 切过去并删掉了模块里对 `jackson-databind` 的声明。
ES 客户端那条在 4.6.187 用自定义 `JsonpMapper` bean 解决。运行时 classpath 里仍会有 Jackson 2 的 databind——
`spring-web` 的 `MappingJackson2HttpMessageConverter` 需要它——但仓库代码不再主动用它。Redisson 这条链路已在 4.6.185 切到 `JsonJackson3Codec`，
它的自定义 `ObjectMapper` 也随之删除——Jackson 3 内建 `java.time`，`Instant` 默认就是 ISO 字符串。
`asura-netty` 的 `JsonUtils` 在 4.6.186 迁到 `JsonMapper.shared()`，迁移时要留意的不是 API 形态，
而是**默认值翻转**：`FAIL_ON_UNKNOWN_PROPERTIES` 由 `true` 变 `false`、`FAIL_ON_TRAILING_TOKENS` 由 `false` 变 `true`。

方向必须是"父自身完整、子继承父"。反过来（根 pom `import` `asura-bom`）有两个死结：
子必须先存在于本地或远程仓库，否则 Maven 读根 pom 就报 `Non-resolvable import POM`——
clone 下来第一条命令都是死的；而如果 bom 同时又继承根 pom，解析直接成环。

换成现在这个结构后：clone 即可构建；`asura-bom` 的版本号跟着根 pom 走，
切版本不必再带 `-DprocessAllModules`。

## 4. 模块命名规范

| 后缀 | 含义 | 示例 |
| :--- | :--- | :--- |
| `-deps` | 依赖聚合 POM | `asura-webmvc-deps`、`asura-webflux-deps` |
| `-bom` | 版本管理 BOM | `asura-bom` |
| `-interface` | 跨模块共享接口 | `asura-redisson-interface` |
| `-structure` | 工程结构示例 | `asura-ddd-structure` |
| `-samples` | 同一主题下多种实现合集 | `asura-database-samples` |

约定：**不再使用 `-demos`、`-server`、`-consumer` 这类后缀**。同一技术点下的多个示例合并到一个模块，用 profile 或不同启动类区分，不再拆成多个模块。

### 4.1 模块内包结构（强制）

每个模块的包结构按职责归位，**不允许把不相干的类堆在 `support`、`common`、`service` 或根包**。
改完必须让 `./scripts/check-module-structure.sh <module>` 输出"合规"。

| 包 | 放什么 | 常见错误 |
| :--- | :--- | :--- |
| `config` | `@Configuration`、`@ConfigurationProperties`、topic/队列名等常量 | 把转换器、拦截器也塞这里 |
| `domain` | 领域对象、值对象、枚举 | 混入 Web 请求体 |
| `service` | 业务服务 | 把异常类平铺在 `service` 根下，或单设 `service.exception` |
| `exception` | 业务异常，**统一放模块根** | 分散到 `support.exception`、`service.exception` |
| `dto` / `web.dto` | 请求体、响应体、分页结果 | 请求体平铺在 `web` 根下 |
| `controller` / `web` | 控制器、`@RestControllerAdvice`（`web.exception`） | 目录叫 `api`、包声明却留在 `common` |
| `converter` | 类型转换器（`*Converter`） | 转换逻辑写进 `config` 或塞进实体 |
| `util` / `testsupport` | 无状态工具、测试辅助 | 二者混用 `util` 与 `utils`；工具类堆进 `support` |
| `tenant` / `lock` / `audit` / `connection` 等功能包 | 该功能自己的上下文、切面、异常、注册表 | —— |

三条硬规则（脚本自动判定）：`*Exception` 进 `*.exception` 或它自己的功能包；
`*Request`/`*Response`/`*Dto`/`*Command` 进 `*.dto`；`*Converter` 进 `*.converter`。

另有一条包名黑名单规则：**禁止 `support`、`common`、`api` 三个包**（`api` 只在该包内出现
`*Controller` 时报错——DDD 结构用 `api/` 放对外接口是正解，不误伤）。`asura-common` 自己的
根包 `org.asura.common` 是模块包根，不受此限。

```bash
./scripts/check-module-structure.sh                # 全仓（按文件名判包）
./scripts/check-module-structure.sh asura-kafka    # 单模块，0 违规才返回 0
./scripts/check-skeleton-packages.sh --strict      # 全仓（按包名判包），有命中返回 1
./scripts/check-bom-coverage.sh                    # 全仓（模块是否都被根 pom 管理、ES 客户端是否被越权覆盖），有缺口返回 1
./scripts/check-empty-tests.sh --strict           # 全仓（@Test 方法体为空），有命中返回 1
```

脚本分工：`check-module-structure.sh` 查"这个类有没有放进它该在的包"；
`check-skeleton-packages.sh` 查"这个包该不该存在"；`check-bom-coverage.sh` 查"这个模块的坐标有没有
被根 pom 管住"（顺带禁止模块 pom 里写死内部版本、禁止覆盖 Elasticsearch 客户端那两个坐标、
禁止把工具库塞进根 pom 的公共依赖）；`check-empty-tests.sh` 查"这条测试有没有断言"。
1.1.0 周期已把三项清零：黑名单 71 个模块 0 命中，空壳测试 320 个测试文件 0 命中。

**四个检查已接进 `verify`**：根 `pom.xml` 里 `structure-check-mac` / `structure-check-unix`
两个 profile 按操作系统自动激活，`check-skeleton-packages.sh --strict`、`check-doc-ports.sh`、
`check-bom-coverage.sh` 与 `check-empty-tests.sh --strict` 在根模块各跑一次
（`inherited=false`，不会 75 个模块各跑一遍）。
所以 `mvn verify`、`mvn install` 默认就会拦下这四类问题，不需要额外记命令。

- 只改文档、想跳过：`-Dstructure.check.skip=true`。
- Windows：`os family` 不是 mac/unix，两个 profile 都不激活，构建照旧。
- 注意 `-P` 关不掉条件激活的 profile，要跳过只能用上面那个属性。

**体检入口**：4.6.191 起，上述脚本与三项新的"测试绿了也发现不了"的检查
（Jackson 代际、H2 残留、文档数字、测试卫生）统一收到一条命令：

```bash
./scripts/healthcheck.sh                        # 全仓 13 项，约 50 秒，不起容器
./scripts/healthcheck.sh asura-kafka            # 单模块 13 项 + 单测 + 覆盖率
./scripts/healthcheck.sh asura-kafka --with-it  # 再加 IT，结束后自动清 testcontainers 容器
```

`--with-it` 只清 `label=org.testcontainers=true`，不碰用户自己的容器。
模块级总表在 `HEALTHCHECK.md`（`./scripts/healthcheck-report.sh` 可重新生成），
13 项的判据与 baseline 规则见 `TESTING.md` 第 10 节。

## 5. 核心技术栈版本

| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Java | 25 | 编译与运行基线 |
| Spring Boot | 4.2.1 | 基础框架（Spring Framework 7.1.1） |
| Spring Cloud | 2026.0.0 | 微服务基础 |
| Spring Cloud Alibaba | 2025.1.0.0 | Sentinel、Nacos 等 |
| Spring AI | 2.1.1 | AI 集成 |
| Spring AI Alibaba | 2.1.0.1 | DashScope 接入 |
| Spring Modulith | 2.2.0 | 模块化单体 |
| MyBatis-Plus | 3.5.19 | ORM（Boot 4 专用 starter） |
| Redisson | 4.9.0 | Redis 客户端与分布式锁 |
| Netty | 4.2.22.Final | 网络框架 |
| Spring Boot Admin | 4.2.0 | 应用监控 |
| springdoc-openapi | 3.3.1 | OpenAPI 3 文档 |
| Hutool | 5.8.48 | 工具库 |
| JJWT | 0.13.0 | JWT |

## 6. 构建与运行

**第一次构建不需要任何前置。** 根 pom 自带完整版本管理，`clone` 之后直接构建：

```bash
# 全量构建（跳过测试）
mvn -B -DskipTests=true clean package

# 单模块构建（需带 -am 一并构建依赖模块）
mvn -B -pl asura-redis -am -DskipTests=true package

# 运行某个示例
java -jar asura-redis/target/asura-redis-1.6.11-SNAPSHOT.jar
```

注意两点：

- 跳过测试请写 `-DskipTests=true`，只写 `-DskipTests` 会传空串，测试照常执行。
- 不要加 `-T` 并行构建，仓库内的插件执行顺序会冲突（`Could not acquire lock(s)`）。

## 7. 扩展建议

### 7.1 添加新模块步骤

1. 在父 POM 的 `<modules>` 中按字母序插入新模块
2. 创建模块目录和 `pom.xml`，以 `asura-boot` 为 parent
3. 依赖版本由根 pom 的 `<dependencyManagement>` 决定，模块里不写 `<version>`
4. 编写启动类与示例代码，配置放 `src/main/resources`
5. 如模块内有多个启动类，必须在 `spring-boot-maven-plugin` 中显式配置 `<mainClass>`

### 7.2 版本管理

- 所有第三方依赖版本统一在根 pom 的 `<dependencyManagement>` 里维护；`asura-bom` 继承它，不再单独维护一份
- 升级 Boot / Cloud 大版本时，先改根 pom 的版本管理，再逐模块修编译
- 升级后跑一次全量 `clean package` 验证

### 7.3 待补示例的模块

**当前无待补模块。** 4.5 已把审计出的 9 个空壳模块全部处置完毕：`asura-arthas`、`asura-custom-starter` +
`asura-custom-starter-test`、`asura-graphql`、`asura-pulsar`、`asura-rocketmq`、`asura-webflux` 补成可运行/生产级示例；
`asura-kubernetes`、`asura-poi`、`asura-thrift` 直接删除。逐模块的原状实测、重写方案与取舍理由见归档卷 4.5（`docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md`）。

新增模块若只有启动类、或只有"跑通框架"的空壳代码，请回到本清单登记，并按 `MODULE_REVIEW.md` 第 3 节六步流程整改。