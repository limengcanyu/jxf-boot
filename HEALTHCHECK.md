# 模块体检总表

生成时间：2026-12-23 13:33　|　生成命令：`./scripts/healthcheck-report.sh`

本表是 `scripts/healthcheck.sh` 的持久化快照。判定标准固定为 13 项，全仓一次跑完约 50 秒（纯文本扫描，不起容器）。

## 一、13 项体检

| # | 检查项 | 脚本 | 作用 |
| :-- | :--- | :--- | :--- |
| 1 | 包结构 | `check-module-structure.sh` | controller/service/mapper 等骨架包是否合规 |
| 2 | 端口标注 | `check-doc-ports.sh` | 代码端口与 ARCHITECTURE.md 模块表是否一致 |
| 3 | BOM 覆盖 | `check-bom-coverage.sh` | 每个模块都在 dependencyManagement 里且 type 匹配 |
| 4 | 空壳测试 | `check-empty-tests.sh` | 没有只断言 true 的 @Test |
| 5 | 异常出口 | `check-exception-exits.sh` | 4xx 不会被 Exception 兜底洗成 500 |
| 6 | 错误信封 | `check-error-envelope.sh` | 4xx 响应体形状统一 |
| 7 | 控制器 4xx | `check-controller-4xx.sh` | 控制器里没有绕过 advice 的 ResponseEntity.build() |
| 8 | 框架文案 | `check-framework-titles.sh` | 框架异常不把英文原文回给客户端 |
| 9 | 骨架包 | `check-skeleton-packages.sh` | 没有明令禁止的包名 |
| 10 | Jackson 代际 | `check-jackson2-residue.sh` | 没有 Jackson 2 的 import / 依赖声明 |
| 11 | H2 残留 | `check-h2-residue.sh` | 没有 H2 依赖、jdbc:h2 连接串 |
| 12 | 文档数字 | `check-doc-numbers.sh` | README 写的测试条数与报告一致 |
| 13 | 测试卫生 | `check-test-hygiene.sh` | 没有 @MockBean、方法内新建 HTTP 客户端 |

## 二、当前基线

```
PASS 13 / FAIL 0
```

三项带 baseline 棘轮：Jackson 代际（asura-tree 已登记理由）、测试卫生（9 处存量）、文档数字（全仓模式只提示，单模块模式才判定）。

## 三、模块总表

| # | 模块 | 分组 | 类型 | 端口 | 单测 | 集成 | IT 文件 | IT 依赖 | 待办 |
| --: | :--- | :--- | :--- | --: | --: | --: | --: | :--- | :--- |
| 1 | `asura-admin` | P1 安全与数据一致性 | 应用 | 8158 | 24 | 11 | 2 | 嵌入式 | 测试卫生 1 处 |
| 2 | `asura-ai` | P4 其余模块 | 应用 | 8132 | 259 | 17 | 3 | 需 Docker | — |
| 3 | `asura-ai-alibaba` | P4 其余模块 | 应用 | 8176 | 167 | 10 | 1 | 嵌入式 | — |
| 4 | `asura-arthas` | P4 其余模块 | 应用 | 8091 | 46 | 14 | 1 | 嵌入式 | — |
| 5 | `asura-async` | P2 消息中间件 | 应用 | 8101 | 46 | 11 | 4 | 嵌入式 | — |
| 6 | `asura-auto-configuration` | P4 其余模块 | 应用 | 8151 | 23 | 7 | 2 | 嵌入式 | 数字待复核 |
| 7 | `asura-basic` | P4 其余模块 | 应用 | 8174 | 61 | 17 | 3 | 嵌入式 | 数字待复核 |
| 8 | `asura-batch` | P1 安全与数据一致性 | 应用 | 8071 | 70 | 23 | 5 | 需 Docker | — |
| 9 | `asura-bom` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |
| 10 | `asura-caffeine` | P4 其余模块 | 应用 | 8178 | 50 | 11 | 2 | 嵌入式 | — |
| 11 | `asura-camunda` | P4 其余模块 | 应用 | 8186 | 148 | 21 | 4 | 嵌入式 | — |
| 12 | `asura-code-executor` | P4 其余模块 | 应用 | 8170 | 109 | 14 | 2 | 嵌入式 | — |
| 13 | `asura-database-samples` | P1 安全与数据一致性 | 应用 | 8112 | 96 | 44 | 8 | 需 Docker | — |
| 14 | `asura-common` | P4 其余模块 | 库 | — | 45 | — | 0 | — | — |
| 15 | `asura-completablefuture` | P4 其余模块 | 应用 | 8187 | 41 | 6 | 1 | 嵌入式 | — |
| 16 | `asura-configuration-processor` | P4 其余模块 | 应用 | 8152 | 32 | 7 | 1 | 嵌入式 | 数字待复核 |
| 17 | `asura-consul` | P3 注册配置与 Web 出口 | 应用 | 8153 | 12 | 6 | 1 | 需 Docker | 数字待复核；测试卫生 1 处 |
| 18 | `asura-custom-starter` | P4 其余模块 | 库 | — | 22 | — | 0 | — | — |
| 19 | `asura-custom-starter-test` | P4 其余模块 | 应用 | 8092 | 15 | 7 | 3 | 嵌入式 | — |
| 20 | `asura-ddd-structure` | P4 其余模块 | 应用 | 8106 | 132 | 13 | 2 | 需 Docker | — |
| 21 | `asura-deploy` | P4 其余模块 | 应用 | 8160 | 12 | 4 | 1 | 嵌入式 | — |
| 22 | `asura-disruptor` | P2 消息中间件 | 应用 | 8179 | 41 | 9 | 1 | 嵌入式 | 数字待复核 |
| 23 | `asura-elasticsearch` | P4 其余模块 | 应用 | 8097 | 96 | 19 | 2 | 需 Docker | 数字待复核 |
| 24 | `asura-fastexcel` | P4 其余模块 | 应用 | 8173 | 98 | 18 | 2 | 嵌入式 | 数字待复核 |
| 25 | `asura-flaw` | P4 其余模块 | 应用 | 8140 | 25 | — | 1 | 需 Docker | — |
| 26 | `asura-flowable` | P4 其余模块 | 应用 | 8098 | 141 | 24 | 3 | 嵌入式 | — |
| 27 | `asura-graphql` | P3 注册配置与 Web 出口 | 应用 | 8100 | 97 | 22 | 1 | 嵌入式 | — |
| 28 | `asura-guava` | P4 其余模块 | 应用 | 8188 | 29 | — | 2 | 嵌入式 | — |
| 29 | `asura-hazelcast` | P4 其余模块 | 应用 | 8182 | 25 | 6 | 2 | 嵌入式 | — |
| 30 | `asura-hutool` | P4 其余模块 | 应用 | 8183 | 47 | — | 0 | — | — |
| 31 | `asura-http-client` | P3 注册配置与 Web 出口 | 应用 | 9527 | 62 | — | 2 | 嵌入式 | — |
| 32 | `asura-i18n` | P4 其余模块 | 应用 | 8164 | 85 | 13 | 1 | 嵌入式 | 数字待复核 |
| 33 | `asura-jackson` | P4 其余模块 | 应用 | 8184 | 60 | 2 | 1 | 嵌入式 | — |
| 34 | `asura-jwt` | P1 安全与数据一致性 | 应用 | 8189 | 77 | — | 1 | 嵌入式 | — |
| 35 | `asura-kafka` | P2 消息中间件 | 应用 | 8096 | 73 | 12 | 2 | 嵌入式 | 数字待复核；测试卫生 1 处 |
| 36 | `asura-knife4j` | P3 注册配置与 Web 出口 | 应用 | 8177 | 49 | 9 | 1 | 嵌入式 | — |
| 37 | `asura-liteflow` | P4 其余模块 | 应用 | 8100 | 84 | 18 | 4 | 嵌入式 | — |
| 38 | `asura-log` | P4 其余模块 | 应用 | 8155 | 53 | 9 | 1 | 嵌入式 | — |
| 39 | `asura-logstash` | P3 注册配置与 Web 出口 | 应用 | 8154 | 34 | 5 | 2 | 嵌入式 | 数字待复核 |
| 40 | `asura-modulith-structure` | P4 其余模块 | 应用 | 8105 | 76 | 15 | 4 | 需 Docker | — |
| 41 | `asura-monitor` | P3 注册配置与 Web 出口 | 应用 | 8156 | 17 | 10 | 2 | 嵌入式 | 数字待复核 |
| 42 | `asura-mongodb` | P4 其余模块 | 应用 | 8093 | 99 | 31 | 7 | 需 Docker | 数字待复核 |
| 43 | `asura-multi-datasource-transaction` | P1 安全与数据一致性 | 应用 | 8145 | 89 | 28 | 4 | 需 Docker | 数字待复核 |
| 44 | `asura-mybatis-plus` | P1 安全与数据一致性 | 应用 | 8107 | 141 | 19 | 2 | 需 Docker | — |
| 45 | `asura-mybatis-plus-deps` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |
| 46 | `asura-mybatis-plus-druid-dynamic-datasource` | P1 安全与数据一致性 | 应用 | 8108 | 89 | 22 | 5 | 需 Docker | — |
| 47 | `asura-mybatis-plus-druid-multi-datasource` | P1 安全与数据一致性 | 应用 | 8109 | 123 | 33 | 7 | 需 Docker | — |
| 48 | `asura-mybatis-plus-sharding-jdbc` | P1 安全与数据一致性 | 应用 | 8110 | 126 | 34 | 6 | 需 Docker | — |
| 49 | `asura-neo4j` | P4 其余模块 | 应用 | 8193 | 30 | 9 | 1 | 需 Docker | — |
| 50 | `asura-netty` | P3 注册配置与 Web 出口 | 应用 | 8023 | 62 | 7 | 2 | 嵌入式 | — |
| 51 | `asura-postgresql` | P1 安全与数据一致性 | 应用 | 8094 | 112 | 27 | 5 | 需 Docker | 数字待复核 |
| 52 | `asura-pulsar` | P2 消息中间件 | 应用 | 8120 | 87 | 10 | 5 | 需 Docker | — |
| 53 | `asura-rabbitmq` | P2 消息中间件 | 应用 | 5672 | 82 | 7 | 4 | 需 Docker | 数字待复核 |
| 54 | `asura-redis` | P4 其余模块 | 应用 | 8091 | 94 | — | 6 | 需 Docker | — |
| 55 | `asura-redis-jedis` | P4 其余模块 | 应用 | 6379 | 53 | 16 | 2 | 需 Docker | 数字待复核 |
| 56 | `asura-redis-reactive` | P4 其余模块 | 应用 | 8131 | 112 | 26 | 1 | 需 Docker | — |
| 57 | `asura-redisson` | P4 其余模块 | 应用 | 8093 | 86 | 4 | 5 | 需 Docker | 集成条数 15→4 |
| 58 | `asura-redisson-interface` | P4 其余模块 | 库 | — | 22 | — | 0 | — | — |
| 59 | `asura-resilience` | P4 其余模块 | 应用 | 8142 | 42 | 18 | 4 | 嵌入式 | 数字待复核 |
| 60 | `asura-restful` | P3 注册配置与 Web 出口 | 应用 | 8141 | 115 | 16 | 2 | 嵌入式 | 数字待复核；测试卫生 1 处 |
| 61 | `asura-rocketmq` | P2 消息中间件 | 应用 | 8125 | 128 | 17 | 4 | 需 Docker | — |
| 62 | `asura-schedule` | P4 其余模块 | 应用 | 8102 | 104 | 18 | 6 | 需 Docker | — |
| 63 | `asura-security` | P1 安全与数据一致性 | 应用 | 8104 | 108 | 26 | 4 | 需 Docker | — |
| 64 | `asura-shardingsphere` | P1 安全与数据一致性 | 应用 | 8111 | 193 | 44 | 9 | 需 Docker | — |
| 65 | `asura-skywalking` | P4 其余模块 | 应用 | 8175 | 97 | 9 | 1 | 嵌入式 | — |
| 66 | `asura-sse` | P3 注册配置与 Web 出口 | 应用 | 8103 | 91 | 18 | 2 | 嵌入式 | 数字待复核；测试卫生 2 处 |
| 67 | `asura-ssl` | P1 安全与数据一致性 | 应用 | 8146 | 16 | 4 | 2 | 嵌入式 | — |
| 68 | `asura-statemachine` | P4 其余模块 | 应用 | 8099 | 73 | 14 | 1 | 嵌入式 | — |
| 69 | `asura-temporal` | P4 其余模块 | 应用 | 8143 | 62 | 10 | 1 | 需 Docker | — |
| 70 | `asura-test` | P4 其余模块 | 库 | — | 20 | 9 | 1 | 需 Docker | 数字待复核；测试卫生 1 处 |
| 71 | `asura-tree` | P4 其余模块 | 应用 | 8185 | 60 | 5 | 1 | 嵌入式 | Jackson2 已登记 |
| 72 | `asura-webflux` | P3 注册配置与 Web 出口 | 应用 | 8130 | 102 | 21 | 1 | 嵌入式 | — |
| 73 | `asura-webflux-deps` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |
| 74 | `asura-webmvc-deps` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |

> 单测/集成列是**报告里的实际条数**，不是 README 写的。标"—"表示该模块还没有可信报告（未跑或已过期），P1~P4 闭环时会重新生成。

## 四、执行顺序

每轮只处理一个模块，走完「体检 → 设计（仅改行为时）→ TDD → 测试 → 验收 → 提交」，跑完 IT 立即清理 `label=org.testcontainers=true` 的容器。

### P1 安全与数据一致性

`asura-security`　`asura-jwt`　`asura-ssl`　`asura-admin`　`asura-multi-datasource-transaction`　`asura-mybatis-plus`　`asura-mybatis-plus-druid-dynamic-datasource`　`asura-mybatis-plus-druid-multi-datasource`　`asura-mybatis-plus-sharding-jdbc`　`asura-shardingsphere`　`asura-batch`　`asura-postgresql`　`asura-database-samples`

### P2 消息中间件

`asura-kafka`　`asura-rocketmq`　`asura-pulsar`　`asura-rabbitmq`　`asura-disruptor`　`asura-async`

### P3 注册配置与 Web 出口

`asura-consul`　`asura-restful`　`asura-webflux`　`asura-sse`　`asura-graphql`　`asura-http-client`　`asura-knife4j`　`asura-netty`　`asura-monitor`　`asura-logstash`

### P4 其余模块

`asura-ai`　`asura-ai-alibaba`　`asura-arthas`　`asura-auto-configuration`　`asura-basic`　`asura-bom`　`asura-caffeine`　`asura-camunda`　`asura-code-executor`　`asura-common`　`asura-completablefuture`　`asura-configuration-processor`　`asura-custom-starter`　`asura-custom-starter-test`　`asura-ddd-structure`　`asura-deploy`　`asura-elasticsearch`　`asura-fastexcel`　`asura-flaw`　`asura-flowable`　`asura-guava`　`asura-hazelcast`　`asura-hutool`　`asura-i18n`　`asura-jackson`　`asura-liteflow`　`asura-log`　`asura-modulith-structure`　`asura-mongodb`　`asura-mybatis-plus-deps`　`asura-neo4j`　`asura-redis`　`asura-redis-jedis`　`asura-redis-reactive`　`asura-redisson`　`asura-redisson-interface`　`asura-resilience`　`asura-schedule`　`asura-skywalking`　`asura-statemachine`　`asura-temporal`　`asura-test`　`asura-tree`　`asura-webflux-deps`　`asura-webmvc-deps`

## 五、单模块验收标准

1. `./scripts/healthcheck.sh <模块>` 13 项全 PASS
2. 单测通过，分支覆盖率不低于 85%（低于时在 MODULE_REVIEW 写明理由）
3. 该模块的 IT 全绿；跑完容器数归零
4. 四份文档同步：模块 README、TESTING.md、MODULE_REVIEW.md、ARCHITECTURE.md
5. 一个模块一个 commit，message 按缺陷分条
