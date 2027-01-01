# Asura Boot 项目上下文（新会话快速参考）

## 项目基础信息

- **仓库 / 项目名**：`jxf-boot`（对外 artifact 前缀 `asura-`，根 POM `artifactId` 为 `asura-boot`）
- **分支**：`spring-boot-4.x`
- **父 POM**：Spring Boot **4.2.1**（Spring Framework 7）
- **Java**：25；Maven 3.9+
- **版本**：`1.6.11-SNAPSHOT`（上一版发布为 tag `v1.6.10`）
- **模块数**：75 个子模块（根 POM 里 75 个 `<module>`，含 `asura-bom`），全仓共 76 个 `pom.xml`
- **定位**：多模块示例仓库，一个技术点一个模块；多数是可独立启动的应用（各占一个端口），少数是纯库或依赖聚合包

## 核心依赖管理模块

- `asura-bom`：对外发布的版本清单，继承根 POM，不被根 POM `import`
- `asura-webmvc-deps` / `asura-webflux-deps` / `asura-mybatis-plus-deps`：依赖聚合（`pom` 打包）
- `asura-common`：全仓共用工具与约定
- `asura-test`：共享测试基类，`Abstract*IntegrationTest` 在这里，容器配置也从这里来
- `asura-custom-starter` / `asura-custom-starter-test`：自定义 starter 的写法样例（含 `imports` 注册校验）

## 模块分类概览

完整表格（含每个模块的端口与依赖）见 `ARCHITECTURE.md` 第 2 节，这里只给分组：

- **依赖与构建**：`asura-bom`、`asura-webmvc-deps`、`asura-webflux-deps`、`asura-mybatis-plus-deps`
- **公共基础**：`asura-common`、`asura-basic`、`asura-configuration-processor`、`asura-auto-configuration`、`asura-custom-starter`、`asura-custom-starter-test`、`asura-test`
- **Web 与接口层**：`asura-restful`、`asura-knife4j`、`asura-http-client`、`asura-sse`、`asura-ssl`、`asura-i18n`、`asura-jackson`、`asura-webflux`、`asura-graphql`
- **数据访问与 ORM**：`asura-database-samples`、`asura-mybatis-plus`、`asura-mybatis-plus-druid-dynamic-datasource`、`asura-mybatis-plus-druid-multi-datasource`、`asura-mybatis-plus-sharding-jdbc`、`asura-shardingsphere`、`asura-postgresql`、`asura-multi-datasource-transaction`、`asura-flaw`（反面教材，故意留错例）、`asura-ddd-structure`、`asura-modulith-structure`、`asura-batch`
- **NoSQL**：`asura-mongodb`、`asura-elasticsearch`、`asura-neo4j`
- **缓存与分布式**：`asura-redis`、`asura-redis-jedis`、`asura-redis-reactive`、`asura-redisson`、`asura-redisson-interface`、`asura-caffeine`、`asura-hazelcast`、`asura-cosid`
- **消息队列**：`asura-kafka`（含 Streams）、`asura-rocketmq`、`asura-pulsar`、`asura-rabbitmq`
- **工作流与调度**：`asura-flowable`、`asura-camunda`、`asura-liteflow`、`asura-statemachine`、`asura-schedule`、`asura-temporal`
- **安全**：`asura-security`、`asura-jwt`
- **可观测性**：`asura-admin`、`asura-monitor`、`asura-log`、`asura-logstash`、`asura-skywalking`、`asura-arthas`
- **容错与限流**：`asura-resilience`
- **并发与高性能**：`asura-netty`、`asura-disruptor`、`asura-async`、`asura-completablefuture`、`asura-code-executor`
- **工具与数据处理**：`asura-guava`、`asura-hutool`、`asura-tree`、`asura-fastexcel`
- **AI 集成**：`asura-ai`、`asura-ai-alibaba`
- **部署与运维**：`asura-deploy`
- **其它**：`asura-consul`

## 关键路径

- 父 POM：`pom.xml`
- BOM：`asura-bom/pom.xml`
- 架构与端口表：`ARCHITECTURE.md`
- 逐模块整改记录（改了什么、为什么、实测结果）：`MODULE_REVIEW.md`（新条目；4.6.313 之前的历史在 `docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md`）
- 测试范式与各模块测试现状：`TESTING.md`

## 引用父 POM 的写法

```xml
<parent>
    <groupId>io.github.jiangxingfeng</groupId>
    <artifactId>asura-boot</artifactId>
    <version>1.6.9</version>
</parent>
```

## 快速命令

```bash
# 全仓编译 + 四项结构检查（不跑测试）
mvn -B -DskipTests verify

# 编译单个模块，连带被依赖模块
mvn -B -pl asura-restful -am -DskipTests package

# 单元测试（*Test，surefire）
mvn -B -pl asura-restful -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试（*IT，failsafe + Testcontainers）
# 注意：不要写成 -Dtest='*IT' 再带 -Pintegration——surefire 与 failsafe 会各跑一遍（TESTING 第 2 节）
mvn -B -pl asura-restful -am -Pintegration -Dsurefire.skip=true -DskipITs=false verify
# 只跑某个 IT 类：在上面基础上加 -Dit.test='XxxIT'

# 启动某个模块
java -jar asura-restful/target/asura-restful-1.6.11-SNAPSHOT.jar

# 打出来的 jar 到底起不起得来（21 个不依赖外部服务的模块，约 4 分钟）
./scripts/smoke-start.sh

# 发版前的一键回归（全仓单测 + 集成测试 + 覆盖率门槛 + 体检 + 启动冒烟 + 清容器）
./scripts/release-check.sh
```

## 发版流程（顺序固定，不许省步）

1. `./scripts/release-check.sh --yes --with-deps --with-mutation` 跑通（失败就别往下走）。
2. 批量改版本：76 个 pom 的 `<版本>-SNAPSHOT` → `<版本>`、58 份 md 里的 `-<版本>-SNAPSHOT.jar` → `-<版本>.jar`、
   `README.md` 与 `PROJECT_CONTEXT.md` 的版本行。
3. `mvn -B install -DskipTests` 确认发布版能打包，然后 commit + `git tag -a v<版本>`。
4. 反向切下一个 `<下一版>-SNAPSHOT`（含文档版本行），再 install 一次，commit。
5. push 分支 + tag，`git checkout main && git merge --no-ff <分支> && git push`。

第 1 步是新增的硬要求：1.6.5 发版时只跑了 `install -DskipTests`，一条测试都没跑就打了 tag——
发版是唯一一次"对外承诺质量"的动作，不能是回归最弱的一步。commit message 里贴
`release-check.sh` 的结论行，不要只写版本号。

## 三条全局硬约束

1. **包结构**：模块内只允许 `config / controller / service / service.impl / dto / entity / mapper / repository / exception / util` 这类包名；
   `support`、`common`、`api`、`utils` 被 `./scripts/check-skeleton-packages.sh` 禁止。
2. **端口一致**：每个可启动模块的端口必须同时出现在代码与 `ARCHITECTURE.md` 模块表里，由 `./scripts/check-doc-ports.sh` 双向核对。
3. **模块结构**：`./scripts/check-module-structure.sh <module>` 检查目录骨架是否符合约定。

## 已废弃的旧设计（不要照着写）

- `asura-example` 已拆分删除，代码按技术点分到了 `asura-basic`、`asura-restful` 等模块。
- 已经不存在、也不用再找的模块：`asura-jpa`、`asura-jooq`、`asura-cassandra`、`asura-actuator`、`asura-prometheus`、
  `asura-activiti`、`asura-quartz`、`asura-xxl-job`、`asura-sentinel`、`asura-resilience4j`、`asura-kubernetes`、
  `asura-poi`、`asura-thrift`、`asura-kafka-streams`、`asura-tomcat`、`asura-web-basics`、`asura-rate-limit`。
  对应能力分别由 `asura-monitor`、`asura-flowable`、`asura-schedule`、`asura-resilience`、`asura-kafka`、
  `asura-fastexcel`、`asura-basic` 承担，删除原因见归档卷 `docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md` 4.5。