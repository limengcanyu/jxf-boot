# Asura Boot 项目架构文档

## 1. 项目概述

Asura Boot 是一个基于 Spring Boot 4 的多模块工程模板，主干分支为 `spring-boot-4.x`，当前包含 **82 个子模块**，覆盖依赖管理、Web 接口、数据访问、缓存、消息队列、工作流、可观测性、AI 集成等方向。

每个技术点一个模块、模块内自带可运行的启动类与示例代码，既是技术选型参考，也可作为新项目脚手架的取材来源。

## 2. 模块分类

### 2.1 依赖与构建（pom 打包）

| 模块名称 | 作用 | 打包方式 |
| :--- | :--- | :--- |
| `asura-bom` | 统一管理全部第三方依赖版本，import 各类官方 BOM | pom |
| `asura-webmvc-deps` | 聚合 Spring WebMVC 相关依赖 | pom |
| `asura-webflux-deps` | 聚合 Spring WebFlux / Reactor 相关依赖 | pom |
| `asura-mybatis-plus-deps` | 聚合 MyBatis-Plus 全家桶（含动态数据源、代码生成） | pom |

### 2.2 公共基础

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-common` | 无外部依赖 | 公共类：`HttpUtils`、`User`、`DynamicFieldObject` |
| `asura-basic` | Spring 基础能力 | 自定义注解、AOP 切面、参数校验（三个启动类，profile 切换） |
| `asura-configuration-processor` | Spring Boot 配置元数据 | 自定义 `@ConfigurationProperties` 的 IDE 提示生成 |
| `asura-auto-configuration` | `spring-boot-autoconfigure` | 自定义自动配置类示例 |
| `asura-custom-starter` | `spring-boot-autoconfigure` | 自定义 starter（`AcmeProperties`/`AcmeService`） |
| `asura-custom-starter-test` | 引用 `asura-custom-starter` | 验证自定义 starter 生效 |
| `asura-example` | TLog、Knife4j | 通用示例：文件上传、UUIDv7、ULID、日志切面 |

### 2.3 Web 与接口层

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-restful` | Spring MVC、Knife4j | RESTful 接口规范、统一响应、接口文档与 MockMvc 测试 |
| `asura-knife4j` | Knife4j（OpenAPI 3） | 接口文档集成与分组配置 |
| `asura-http-client` | RestTemplate、OkHttp 5 | HTTP 调用示例，含 HTTPS 证书校验/跳过校验测试 |
| `asura-sse` | Spring MVC SSE | Server-Sent Events 会话管理与消息推送 |
| `asura-ssl` | HttpsUrlConnection、RestTemplate | 单向/双向 SSL、自定义 `SSLContext` |
| `asura-i18n` | `MessageSource` | 国际化配置、`I18nEnum` 与业务异常消息 |
| `asura-jackson` | Jackson 2.x | 序列化/反序列化定制、参数名模块 |
| `asura-webflux` | Spring WebFlux | 响应式 Web 示例 |
| `asura-graphql` | Spring GraphQL（WebFlux） | GraphQL 查询示例 |

### 2.4 数据访问与 ORM

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-database-samples` | JDBC / JPA / jOOQ / R2DBC | 数据访问方式合集，按 profile 切换，默认 H2 可直接启动 |
| `asura-mybatis-plus` | MyBatis-Plus 3.5.19 | MP 基础用法、`FastAutoGenerator` 代码生成 |
| `asura-mybatis-plus-deps` | MyBatis-Plus 全家桶 | 依赖聚合 POM |
| `asura-mybatis-plus-druid-dynamic-datasource` | Druid、dynamic-datasource | 动态数据源切换 |
| `asura-mybatis-plus-druid-multi-datasource` | Druid | 多数据源配置与事务边界 |
| `asura-mybatis-plus-sharding-jdbc` | ShardingSphere JDBC | MP + 分库分表（轻量示例） |
| `asura-shardingsphere` | ShardingSphere 5.5 | 分库分表、读写分离、分布式序列完整示例 |
| `asura-postgresql` | PostgreSQL 驱动、MP | PostgreSQL 数据类型与 CRUD |
| `asura-multi-datasource-transaction` | JDBC、MP | 多数据源下的本地事务与分布式事务边界 |
| `asura-flaw` | MyBatis-Plus | 典型 CRUD 结构，附 `SQLInjectionUtils` 注入检测 |
| `asura-ddd-structure` | JDBC、MP | DDD 分层目录结构（domain/application/infrastructure） |
| `asura-modulith-structure` | Spring Modulith 2.2、OpenFeign | 模块化单体结构、模块边界校验与事件 |
| `asura-batch` | Spring Batch 6 | 批处理 Job/Step/Reader/Writer、HSQLDB 元数据 |

### 2.5 NoSQL

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-mongodb` | Spring Data MongoDB | 文档 CRUD、聚合、GridFS、EasyExcel 导出 |
| `asura-elasticsearch` | Spring Data Elasticsearch | 索引管理、复杂查询、分页聚合 |
| `asura-neo4j` | Spring Data Neo4j、OGM | 图数据建模与遍历查询 |

### 2.6 缓存与分布式

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-redis` | Spring Data Redis | `RedisTemplate` 基本读写 |
| `asura-redis-jedis` | Jedis、Redis OM | Jedis 客户端与 Redis OM 对象映射 |
| `asura-redis-reactive` | Reactive Redis | 响应式 Redis 操作 |
| `asura-redisson` | Redisson 4.8 | 分布式锁（`RLock`）、信号量、分布式集合、远程服务 |
| `asura-redisson-interface` | 无依赖 | Redisson 远程服务共享接口 |
| `asura-caffeine` | Caffeine 3.3 | 本地缓存、`@Cacheable` 集成 |
| `asura-hazelcast` | Hazelcast | 集群缓存与分布式 Map/Queue |

### 2.7 消息队列

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-kafka` | spring-kafka 4.x | 生产者/消费者、`KafkaTemplate`、嵌入式 KRaft 测试 |
| `asura-kafka-streams` | Kafka Streams | 流式聚合示例 |
| `asura-rocketmq` | rocketmq-client 5.5 | 生产/消费、顺序消息、事务消息（示例以测试代码为主） |
| `asura-pulsar` | Spring Pulsar | Pulsar 生产消费示例 |
| `asura-rabbitmq-producer` | Spring AMQP 4.x | `RabbitTemplate`、交换机/队列声明、监听器 |

### 2.8 工作流与调度

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-flowable` | Flowable 8 | BPMN 流程部署、任务流转 |
| `asura-camunda` | Camunda 7.24 | 流程引擎、Webapp、REST API |
| `asura-liteflow` | LiteFlow | 规则/组件编排 |
| `asura-statemachine` | Spring StateMachine 4 | 订单状态机 |
| `asura-schedule` | Spring Quartz | Quartz 定时任务；XXL-Job 侧仅占位（未引入 `xxl-job-core`） |
| `asura-temporal` | Temporal SDK 1.41 | 工作流定义、Activity、Worker |

### 2.9 安全

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-security` | Spring Security 7 | 登录认证、权限模型、MP 用户表 |
| `asura-jwt` | JJWT 0.13、java-jwt、jwks-rsa | JWT 签发/校验、JWKS 公钥校验 |
| `asura-admin` | Spring Boot Admin 4.1.6 | 监控端（8080）与被监控端（8081），profile 切换 |

### 2.10 可观测性

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-monitor` | Actuator、Micrometer、Prometheus | 健康检查、指标暴露与 Prometheus 注册表 |
| `asura-log` | Micrometer、Logback | 请求耗时指标、慢请求告警、敏感数据脱敏 |
| `asura-logstash` | logstash-logback-encoder | JSON 日志输出到 Logstash |
| `asura-skywalking` | SkyWalking Toolkit | 链路埋点与 TraceId 日志 |
| `asura-arthas` | Arthas Spring Boot Starter | 线上诊断接入 |

### 2.11 容错与限流

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-resilience` | Sentinel、Resilience4j 2.x | 限流、熔断、降级、隔离（每类一个启动类，profile 切换） |
| `asura-rate-limit` | 自研 | 令牌桶限流实现与压测对照 |

### 2.12 并发与高性能

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-netty` | Netty 4.2 | 服务端/客户端、编解码、心跳 |
| `asura-disruptor` | LMAX Disruptor | 无锁队列生产消费 |
| `asura-akka` | Akka 2.8 | Actor、Cluster、Sharding、Akka HTTP |
| `asura-async` | `@Async`、TransmittableThreadLocal | 异步任务与线程上下文透传 |
| `asura-completablefuture` | JDK 并发 | 组合式异步、最快返回、聚合 |
| `asura-code-executor` | Eclipse JDT、JavaParser、SpotBugs | 运行期编译并执行 Java 代码片段 |

### 2.13 工具与数据处理

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-guava` | Guava 33.8 | 集合、缓存、限流器 |
| `asura-hutool` | Hutool 5.8 | 工具库接入 |
| `asura-tree` | 无外部依赖 | 树结构查询、路径计算、VO 生成 |
| `asura-poi` | Apache POI 6 | Excel 读写 |
| `asura-fastexcel` | FastExcel 1.3 | 大数据量 Excel 导出 |
| `asura-tomcat` | 内嵌 Tomcat | Filter/Interceptor/RequestWrapper 定制，附汇率抓取示例 |

### 2.14 AI 集成

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-ai` | Spring AI 2.1 | Agent、ChatClient、工具调用、向量检索、JWT 鉴权 |
| `asura-ai-alibaba` | Spring AI Alibaba 2.1（DashScope） | 通义千问接入、对话与工具调用 |

### 2.15 部署与运维

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-deploy` | jib-maven-plugin、k8s-maven-plugin | 容器镜像构建（jib）与 K8s 资源生成（jkube） |
| `asura-kubernetes` | fabric8 / client-java | Kubernetes API 客户端接入 |
| `asura-consul` | Spring Cloud Consul | 服务注册与配置中心 |

### 2.16 其它

| 模块名称 | 核心技术 | 内容 |
| :--- | :--- | :--- |
| `asura-thrift` | Apache Thrift | Thrift 服务端示例 |
| `asura-test` | 无 | 空模块，预留 |

## 3. 依赖管理架构

```
asura-boot (父 POM，parent = spring-boot-starter-parent 4.2.0)
    ├── asura-bom (统一版本管理，import Spring Cloud / Cloud Alibaba / Spring AI /
    │              Spring Modulith / Spring Boot Admin / springdoc / Testcontainers 等官方 BOM)
    │
    ├── asura-webmvc-deps   (WebMVC 依赖聚合)
    ├── asura-webflux-deps  (WebFlux 依赖聚合)
    ├── asura-mybatis-plus-deps (MyBatis-Plus 依赖聚合)
    │
    └── 业务模块 (asura-restful, asura-redis, ...)
            └── 以 asura-boot 为 parent，从 asura-bom 继承版本
```

## 4. 模块命名规范

| 后缀 | 含义 | 示例 |
| :--- | :--- | :--- |
| `-deps` | 依赖聚合 POM | `asura-webmvc-deps` |
| `-bom` | 版本管理 BOM | `asura-bom` |
| `-interface` | 跨模块共享接口 | `asura-redisson-interface` |
| `-producer` | 生产者侧示例 | `asura-rabbitmq-producer` |
| `-structure` | 工程结构示例 | `asura-ddd-structure` |
| `-samples` | 同一主题下多种实现合集 | `asura-database-samples` |

约定：**不再使用 `-demos`、`-server`、`-consumer` 这类后缀**。同一技术点下的多个示例合并到一个模块，用 profile 或不同启动类区分，不再拆成多个模块。

## 5. 核心技术栈版本

| 技术 | 版本 | 说明 |
| :--- | :--- | :--- |
| Java | 25 | 编译与运行基线 |
| Spring Boot | 4.2.0 | 基础框架（Spring Framework 7） |
| Spring Cloud | 2026.0.0 | 微服务基础 |
| Spring Cloud Alibaba | 2025.1.0.0 | Sentinel、Nacos 等 |
| Spring AI | 2.1.0 | AI 集成 |
| Spring AI Alibaba | 2.1.0.1 | DashScope 接入 |
| Spring Modulith | 2.2.0 | 模块化单体 |
| MyBatis-Plus | 3.5.19 | ORM（Boot 4 专用 starter） |
| Redisson | 4.8.0 | Redis 客户端与分布式锁 |
| Netty | 4.2.21.Final | 网络框架 |
| Spring Boot Admin | 4.1.6 | 应用监控 |
| springdoc-openapi | 3.2.1 | OpenAPI 3 文档 |
| Hutool | 5.8.48 | 工具库 |
| JJWT | 0.13.0 | JWT |

## 6. 构建与运行

```bash
# 全量构建（跳过测试）
mvn -B -DskipTests=true clean package

# 单模块构建（需带 -am 一并构建依赖模块）
mvn -B -pl asura-redis -am -DskipTests=true package

# 运行某个示例
java -jar asura-redis/target/asura-redis-1.0.0-SNAPSHOT.jar
```

注意两点：

- 跳过测试请写 `-DskipTests=true`，只写 `-DskipTests` 会传空串，测试照常执行。
- 不要加 `-T` 并行构建，仓库内的插件执行顺序会冲突（`Could not acquire lock(s)`）。

## 7. 扩展建议

### 7.1 添加新模块步骤

1. 在父 POM 的 `<modules>` 中按字母序插入新模块
2. 创建模块目录和 `pom.xml`，以 `asura-boot` 为 parent
3. 依赖优先从 `asura-bom` 取版本，不写死 `<version>`
4. 编写启动类与示例代码，配置放 `src/main/resources`
5. 如模块内有多个启动类，必须在 `spring-boot-maven-plugin` 中显式配置 `<mainClass>`

### 7.2 版本管理

- 所有第三方依赖版本统一在 `asura-bom` 中维护
- 升级 Boot / Cloud 大版本时，先改 `asura-bom`，再逐模块修编译
- 升级后跑一次全量 `clean package` 验证

### 7.3 待补示例的模块

以下模块目前只有启动类或极少代码（多为框架接入验证），需要示例时优先补这里：

`asura-arthas`、`asura-graphql`、`asura-hutool`、`asura-kubernetes`、`asura-poi`、`asura-pulsar`、`asura-rocketmq`（主代码仅启动类，示例在测试中）、`asura-test`、`asura-thrift`、`asura-webflux`