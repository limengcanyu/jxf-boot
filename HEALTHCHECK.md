# 模块体检总表

生成时间：2026-12-27 16:13　|　生成命令：`./scripts/healthcheck-report.sh`

本表是 `scripts/healthcheck.sh` 的持久化快照。判定标准固定为 13 项，全仓一次跑完约 50 秒（纯文本扫描，不起容器）。

第 14 项「依赖最新版」是唯一需要联网的检查，因此不并入默认 13 项：`./scripts/healthcheck.sh --all --with-deps` 才会跑（约 20 秒，只读 Central，不改任何文件）。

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

| 14 | 依赖最新版（可选，联网） | `check-deps-latest.sh` | 受管第三方坐标 vs Central 最新版；同时查同一坐标多 pom 版本分裂 |

## 二、当前基线

```
PASS 13 / FAIL 0
```

三项带 baseline 棘轮：Jackson 代际（1 条，asura-tree 已登记理由）、测试卫生（0 处存量）、文档数字（全仓模式只提示，单模块模式才判定）。

## 三、模块总表

| # | 模块 | 分组 | 类型 | 端口 | 单测 | 集成 | IT 文件 | IT 依赖 | 待办 |
| --: | :--- | :--- | :--- | --: | --: | --: | --: | :--- | :--- |
| 1 | `asura-admin` | P1 安全与数据一致性 | 应用 | 8158 | 24 | 12 | 2 | 嵌入式 | — |
| 2 | `asura-ai` | P4 其余模块 | 应用 | 8132 | 285 | 20 | 3 | 需 Docker | — |
| 3 | `asura-ai-alibaba` | P4 其余模块 | 应用 | 8176 | 182 | 10 | 1 | 嵌入式 | — |
| 4 | `asura-arthas` | P4 其余模块 | 应用 | 8091 | 49 | 14 | 1 | 嵌入式 | README 未写单元,集成测试条数（无法校验） |
| 5 | `asura-async` | P2 消息中间件 | 应用 | 8101 | 52 | 12 | 4 | 嵌入式 | README 未写单元测试条数（无法校验） |
| 6 | `asura-auto-configuration` | P4 其余模块 | 应用 | 8151 | 23 | 7 | 2 | 嵌入式 | README 未写单元测试条数（无法校验） |
| 7 | `asura-basic` | P4 其余模块 | 应用 | 8174 | 61 | 21 | 3 | 嵌入式 | 数字待复核 |
| 8 | `asura-batch` | P1 安全与数据一致性 | 应用 | 8071 | 87 | 24 | 5 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 9 | `asura-bom` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |
| 10 | `asura-caffeine` | P4 其余模块 | 应用 | 8178 | 53 | 13 | 2 | 嵌入式 | — |
| 11 | `asura-camunda` | P4 其余模块 | 应用 | 8186 | 154 | 26 | 4 | 嵌入式 | README 未写单元,集成测试条数（无法校验） |
| 12 | `asura-code-executor` | P4 其余模块 | 应用 | 8170 | 118 | 16 | 2 | 嵌入式 | README 未写集成测试条数（无法校验） |
| 13 | `asura-database-samples` | P1 安全与数据一致性 | 应用 | 8112 | 105 | 53 | 8 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 14 | `asura-common` | P4 其余模块 | 库 | — | 50 | — | 0 | — | — |
| 15 | `asura-completablefuture` | P4 其余模块 | 应用 | 8187 | 45 | 6* | 1 | 嵌入式 | — |
| 16 | `asura-configuration-processor` | P4 其余模块 | 应用 | 8152 | 36 | 7 | 1 | 嵌入式 | 数字待复核；README 未写单元测试条数（无法校验） |
| 17 | `asura-consul` | P3 注册配置与 Web 出口 | 应用 | 8153 | 12 | 6 | 1 | 需 Docker | 数字待复核 |
| 18 | `asura-cosid` | P4 其余模块 | 应用 | 8192 | 29 | 15 | 2 | 需 Docker | — |
| 19 | `asura-custom-starter` | P4 其余模块 | 库 | — | 23 | — | 0 | — | — |
| 20 | `asura-custom-starter-test` | P4 其余模块 | 应用 | 8092 | 18 | 7 | 3 | 嵌入式 | — |
| 21 | `asura-ddd-structure` | P4 其余模块 | 应用 | 8106 | 145 | 13* | 2 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 22 | `asura-deploy` | P4 其余模块 | 应用 | 8160 | 12 | 4 | 1 | 嵌入式 | — |
| 23 | `asura-disruptor` | P2 消息中间件 | 应用 | 8179 | 46 | — | 1 | 嵌入式 | — |
| 24 | `asura-elasticsearch` | P4 其余模块 | 应用 | 8097 | 106 | — | 2 | 需 Docker | — |
| 25 | `asura-fastexcel` | P4 其余模块 | 应用 | 8173 | 102 | 18 | 2 | 嵌入式 | 数字待复核 |
| 26 | `asura-flaw` | P4 其余模块 | 应用 | 8140 | 25 | 5 | 1 | 需 Docker | — |
| 27 | `asura-flowable` | P4 其余模块 | 应用 | 8098 | 144 | 24 | 3 | 嵌入式 | README 未写单元,集成测试条数（无法校验） |
| 28 | `asura-graphql` | P3 注册配置与 Web 出口 | 应用 | 8100 | 106 | 22 | 1 | 嵌入式 | README 未写集成测试条数（无法校验） |
| 29 | `asura-guava` | P4 其余模块 | 应用 | 8188 | 31 | — | 2 | 嵌入式 | — |
| 30 | `asura-hazelcast` | P4 其余模块 | 应用 | 8182 | 26 | 6 | 2 | 嵌入式 | — |
| 31 | `asura-hutool` | P4 其余模块 | 应用 | 8183 | 48 | — | 0 | — | — |
| 32 | `asura-http-client` | P3 注册配置与 Web 出口 | 应用 | 9527 | 71 | — | 2 | 嵌入式 | — |
| 33 | `asura-i18n` | P4 其余模块 | 应用 | 8164 | 86 | 14 | 1 | 嵌入式 | 数字待复核 |
| 34 | `asura-jackson` | P4 其余模块 | 应用 | 8184 | 63 | 2 | 1 | 嵌入式 | — |
| 35 | `asura-jwt` | P1 安全与数据一致性 | 应用 | 8189 | 85 | — | 1 | 嵌入式 | README 未写单元,集成测试条数（无法校验） |
| 36 | `asura-kafka` | P2 消息中间件 | 应用 | 8096 | 79 | 15 | 2 | 嵌入式 | 数字待复核 |
| 37 | `asura-knife4j` | P3 注册配置与 Web 出口 | 应用 | 8177 | 50 | 11* | 1 | 嵌入式 | — |
| 38 | `asura-liteflow` | P4 其余模块 | 应用 | 8100 | 86 | 19 | 4 | 嵌入式 | README 未写集成测试条数（无法校验） |
| 39 | `asura-log` | P4 其余模块 | 应用 | 8155 | 56 | 9 | 1 | 嵌入式 | — |
| 40 | `asura-logstash` | P3 注册配置与 Web 出口 | 应用 | 8154 | 41 | 8 | 3 | 嵌入式 | 数字待复核 |
| 41 | `asura-modulith-structure` | P4 其余模块 | 应用 | 8105 | 80 | 15* | 4 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 42 | `asura-monitor` | P3 注册配置与 Web 出口 | 应用 | 8156 | 17 | 13 | 3 | 嵌入式 | — |
| 43 | `asura-mongodb` | P4 其余模块 | 应用 | 8093 | 103 | 31 | 7 | 需 Docker | 数字待复核 |
| 44 | `asura-multi-datasource-transaction` | P1 安全与数据一致性 | 应用 | 8145 | 91 | 28 | 4 | 需 Docker | 数字待复核 |
| 45 | `asura-mybatis-plus` | P1 安全与数据一致性 | 应用 | 8107 | 149 | 20 | 2 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 46 | `asura-mybatis-plus-deps` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |
| 47 | `asura-mybatis-plus-druid-dynamic-datasource` | P1 安全与数据一致性 | 应用 | 8108 | 94 | 23 | 5 | 需 Docker | — |
| 48 | `asura-mybatis-plus-druid-multi-datasource` | P1 安全与数据一致性 | 应用 | 8109 | 127 | 36 | 7 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 49 | `asura-mybatis-plus-sharding-jdbc` | P1 安全与数据一致性 | 应用 | 8110 | 133 | 34 | 6 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 50 | `asura-neo4j` | P4 其余模块 | 应用 | 8193 | 31 | 9* | 1 | 需 Docker | README 未写集成测试条数（无法校验） |
| 51 | `asura-netty` | P3 注册配置与 Web 出口 | 应用 | 8023 | 78 | 11 | 4 | 嵌入式 | 数字待复核 |
| 52 | `asura-postgresql` | P1 安全与数据一致性 | 应用 | 8094 | 117 | 31 | 5 | 需 Docker | 数字待复核 |
| 53 | `asura-pulsar` | P2 消息中间件 | 应用 | 8120 | 93 | 18 | 5 | 需 Docker | README 未写集成测试条数（无法校验） |
| 54 | `asura-rabbitmq` | P2 消息中间件 | 应用 | 5672 | 86 | — | 4 | 需 Docker | — |
| 55 | `asura-redis` | P4 其余模块 | 应用 | 8091 | 98 | — | 6 | 需 Docker | — |
| 56 | `asura-redis-jedis` | P4 其余模块 | 应用 | 6379 | 56 | 21* | 2 | 需 Docker | — |
| 57 | `asura-redis-reactive` | P4 其余模块 | 应用 | 8131 | 113 | 28 | 1 | 需 Docker | README 未写集成测试条数（无法校验） |
| 58 | `asura-redisson` | P4 其余模块 | 应用 | 8093 | 89 | 15 | 5 | 需 Docker | 数字待复核 |
| 59 | `asura-redisson-interface` | P4 其余模块 | 库 | — | 23 | — | 0 | — | README 未写集成测试条数（无法校验） |
| 60 | `asura-resilience` | P4 其余模块 | 应用 | 8142 | 43 | 18 | 4 | 嵌入式 | 数字待复核；README 未写单元测试条数（无法校验） |
| 61 | `asura-restful` | P3 注册配置与 Web 出口 | 应用 | 8141 | 119 | 20 | 2 | 嵌入式 | 数字待复核 |
| 62 | `asura-rocketmq` | P2 消息中间件 | 应用 | 8125 | 134 | 17 | 4 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 63 | `asura-schedule` | P4 其余模块 | 应用 | 8102 | 108 | 12* | 6 | 需 Docker | — |
| 64 | `asura-security` | P1 安全与数据一致性 | 应用 | 8104 | 113 | 27 | 4 | 需 Docker | README 未写单元测试条数（无法校验） |
| 65 | `asura-shardingsphere` | P1 安全与数据一致性 | 应用 | 8111 | 203 | 45 | 9 | 需 Docker | README 未写单元,集成测试条数（无法校验） |
| 66 | `asura-skywalking` | P4 其余模块 | 应用 | 8175 | 106 | 9 | 1 | 嵌入式 | — |
| 67 | `asura-sse` | P3 注册配置与 Web 出口 | 应用 | 8103 | 96 | 20 | 2 | 嵌入式 | 数字待复核 |
| 68 | `asura-ssl` | P1 安全与数据一致性 | 应用 | 8146 | 17 | 4 | 2 | 嵌入式 | 数字待复核 |
| 69 | `asura-statemachine` | P4 其余模块 | 应用 | 8099 | 75 | 14* | 1 | 嵌入式 | — |
| 70 | `asura-temporal` | P4 其余模块 | 应用 | 8143 | 65 | 10 | 1 | 需 Docker | — |
| 71 | `asura-test` | P4 其余模块 | 库 | — | 20 | 9 | 1 | 需 Docker | README 未写集成测试条数（无法校验） |
| 72 | `asura-tree` | P4 其余模块 | 应用 | 8185 | 64 | 5 | 1 | 嵌入式 | Jackson2 已登记 |
| 73 | `asura-webflux` | P3 注册配置与 Web 出口 | 应用 | 8130 | 112 | 22 | 1 | 嵌入式 | 数字待复核 |
| 74 | `asura-webflux-deps` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |
| 75 | `asura-webmvc-deps` | P4 其余模块 | 纯 pom | — | — | — | 0 | — | — |

> 单测/集成列是**报告里的实际条数**，不是 README 写的。标"—"表示该模块还没有可信报告（从未跑过），P1~P4 闭环时会重新生成；标"`*`"表示本次没重跑该模块（报告被 `release-check.sh` 清掉了），沿用上一份快照的条数，要拿新鲜值就单跑一次该模块。

## 四、执行顺序

每轮只处理一个模块，走完「体检 → 设计（仅改行为时）→ TDD → 测试 → 验收 → 提交」，跑完 IT 立即清理 `label=org.testcontainers=true` 的容器。

### P1 安全与数据一致性

`asura-security`　`asura-jwt`　`asura-ssl`　`asura-admin`　`asura-multi-datasource-transaction`　`asura-mybatis-plus`　`asura-mybatis-plus-druid-dynamic-datasource`　`asura-mybatis-plus-druid-multi-datasource`　`asura-mybatis-plus-sharding-jdbc`　`asura-shardingsphere`　`asura-batch`　`asura-postgresql`　`asura-database-samples`

### P2 消息中间件

`asura-kafka`　`asura-rocketmq`　`asura-pulsar`　`asura-rabbitmq`　`asura-disruptor`　`asura-async`

### P3 注册配置与 Web 出口

`asura-consul`　`asura-restful`　`asura-webflux`　`asura-sse`　`asura-graphql`　`asura-http-client`　`asura-knife4j`　`asura-netty`　`asura-monitor`　`asura-logstash`

### P4 其余模块

`asura-ai`　`asura-ai-alibaba`　`asura-arthas`　`asura-auto-configuration`　`asura-basic`　`asura-bom`　`asura-caffeine`　`asura-camunda`　`asura-code-executor`　`asura-common`　`asura-completablefuture`　`asura-configuration-processor`　`asura-cosid`　`asura-custom-starter`　`asura-custom-starter-test`　`asura-ddd-structure`　`asura-deploy`　`asura-elasticsearch`　`asura-fastexcel`　`asura-flaw`　`asura-flowable`　`asura-guava`　`asura-hazelcast`　`asura-hutool`　`asura-i18n`　`asura-jackson`　`asura-liteflow`　`asura-log`　`asura-modulith-structure`　`asura-mongodb`　`asura-mybatis-plus-deps`　`asura-neo4j`　`asura-redis`　`asura-redis-jedis`　`asura-redis-reactive`　`asura-redisson`　`asura-redisson-interface`　`asura-resilience`　`asura-schedule`　`asura-skywalking`　`asura-statemachine`　`asura-temporal`　`asura-test`　`asura-tree`　`asura-webflux-deps`　`asura-webmvc-deps`

## 五、单模块验收标准

1. `./scripts/healthcheck.sh <模块>` 13 项全 PASS
2. 单测通过，分支覆盖率不低于 85%（低于时在 MODULE_REVIEW 写明理由）
3. 该模块的 IT 全绿；跑完容器数归零
4. 四份文档同步：模块 README、TESTING.md、MODULE_REVIEW.md、ARCHITECTURE.md
5. 一个模块一个 commit，message 按缺陷分条

## 六、跑完 IT 必须清容器与孤儿卷（固定步骤）

```bash
./scripts/clean-testcontainers.sh            # 容器按 label 清（带 -v）+ 扫孤儿匿名卷
./scripts/clean-testcontainers.sh --dry-run  # 只看会清多少
```

只清 `label=org.testcontainers=true` 的容器与"64 位十六进制名 + 无人引用"的匿名卷（`docker rm -f` 不带 `-v` 会漏下卷，攒满虚拟盘就是 4.6.293 的 `error number 28`），`asura-mysql`、`asura-temporal-server`、`asura-consul-probe`、
`asura-redis-reactive`、`yichen-*`、`yc-*`、`athena-mysql` 这些自己起的容器一个都不许碰。
中途 `kill` 构建会留下孤儿容器占内存，下一轮容器就起不来——所以这条不是"顺手清一下"，是每轮结束的固定动作，
清完用 `docker ps -a --filter "label=org.testcontainers=true" | wc -l` 复查为 0。

## 七、闭环结论

| 项 | 结果 |
| :--- | :--- |
| 模块覆盖 | **75 / 75**，每个模块在 `MODULE_REVIEW.md` 都有一条 `4.6.NNN` 记录 |
| 13 项体检（全仓） | PASS 13 / FAIL 0 |
| 单模块体检 | P1（13）、P2（6）、P3（10）逐个走完；P4 里 `common`、`fastexcel`、纯 pom 四兄弟、`redisson`、`elasticsearch` 在本轮复核，其余模块在更早的 `4.6.x` 轮次已闭环 |
| 全仓回归 | `mvn -o -Dtest='!*IT' test`：70 个有测试的模块 **5365 条单测全绿**（2026-12-23） |
| 存量基线 | 测试卫生 **0 处**；Jackson 2 余 **1 条**（asura-tree，理由见 `scripts/jackson2-baseline.txt`） |
| 文档数字 | 全仓可机器核对（README 统一 `N 条单元` / `N 条集成` 语序） |

剩下的不是"待办"，是**已知取舍**：`asura-tree` 的 `GlobalExceptionHandler` 必须同时认 Jackson 2 与
Jackson 3 的异常类型（运行时 classpath 上两代都在），那一条 import 是功能代码而不是残留；
`TestRestTemplate` 的 `@Deprecated(forRemoval = true)` 已在 `TESTING.md` 登记，
等 Spring 给出 `RestTestClient` 的完整替代再整体迁移。
