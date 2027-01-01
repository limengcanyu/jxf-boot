# jxf-boot

[![CI](https://github.com/limengcanyu/jxf-boot/actions/workflows/ci.yml/badge.svg?branch=spring-boot-4.x)](https://github.com/limengcanyu/jxf-boot/actions/workflows/ci.yml)
[![release](https://img.shields.io/badge/release-v1.6.9-blue)](https://github.com/limengcanyu/jxf-boot/releases/tag/v1.6.9)

Spring Boot 4 多模块示例仓库：**一个技术点一个模块**（当前子模块数与分组见 `PROJECT_CONTEXT.md`）。绝大多数是能直接启动的独立应用，各起各的端口、互不依赖；少数是纯库或依赖聚合包（`asura-bom`、`asura-common`、`asura-webmvc-deps`、`asura-webflux-deps`、`asura-custom-starter`、`asura-mybatis-plus-deps`、`asura-redisson-interface`、`asura-test`），只被别的模块引用。要对比的东西（两套 JSON 栈、三种消息中间件、四种缓存）就各开一个模块。

- Java **25**，Maven 3.9+，Spring Boot **4.2.1**，版本 `1.6.11-SNAPSHOT`（上一版发布为 tag `v1.6.10`）
- 一个反直觉的点先说明：Boot 4 的 **HTTP 层用 Jackson 3（`tools.jackson`）**，而应用代码里手写的 `ObjectMapper` 仍是 Jackson 2（`com.fasterxml.jackson`），两套互不影响。要对齐它们的格式，见 `asura-jackson`。

## 从哪份文档看起

| 文档 | 回答什么问题 |
| --- | --- |
| `AGENTS.md` | **AI 编码工具与新人入口**：先读哪几份、命令怎么敲、红线、改完怎么算完 |
| `ARCHITECTURE.md` | 仓库怎么组织的：模块分节（基础 / 中间件 / 数据访问 / AI …）、各自的端口与依赖 |
| `MODULE_REVIEW.md` | 每个模块**改了什么、为什么改、实测结果**：第 1–3 节是判定标准与六步流程，第 5 节是全局决策，第 4 节只留归档索引；`4.6.313` 起的新条目追加在本文件 |
| `docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md` | 上面那份的**归档卷**：4.1–4.6.312 的全部逐模块记录，原样迁出、只读 |
| `TESTING.md` | 测试怎么写：单元 / 集成 / 行为三类怎么选，各模块可抄的样例，以及反模式 |
| `docs/testing/MODULE-NOTES.md` | 冻结的逐模块测试笔记（99 条，含已删除模块；口径与坑），从 `TESTING.md` 第 8 节迁出，只读 |
| `PROJECT_CONTEXT.md` | 新会话快速参考：版本、模块分组、快速命令、三条全局硬约束、已废弃的旧设计 |
| `docs/reference/MAVEN-TEST-JVM-ARGS.md` | 测试 JVM 的参数归谁管：`-Xmx` / `argLine` / JaCoCo `propertyName` 的归属、生效链与静默失效反例 |

每个模块都有自己的 `README.md`。可启动模块 8~9 节：这个模块解决什么问题 / 运行 / 接口 / 类与约定 / 关键实现说明 / 配置项 / 测试 / 踩过的坑；纯库与依赖聚合包 3~5 节（解决什么问题 / 怎么用 / 里面有什么 / 踩过的坑）——它们没有“运行”和“接口”可写。

## 第一次构建

根 pom 自带全部依赖版本管理（Spring Cloud、Spring Cloud Alibaba、各中间件客户端都在
`<dependencyManagement>` 里），**clone 下来直接就能构建，不需要先装任何东西**：

```bash
mvn -B -DskipTests verify     # 全仓编译 + 四项结构检查
```

`asura-bom` 是对外发布的版本清单，它继承根 pom、不再反向被根 pom `import`——
这个方向不能反：父 `import` 子时，子必须先存在于本地或远程仓库，否则任何人 clone
之后连"读根 pom"这一步都过不了。细节见 `ARCHITECTURE.md` 第 3 节。

## 跑一个模块

```bash
# 1) 把依赖装进本地仓库（-am 会带上被依赖的模块；前提是上面那步已经做过）
mvn -pl asura-jackson -am install -DskipTests

# 2) 之后单独启动；有 devtools 的模块改完代码自动重启
mvn -pl asura-jackson spring-boot:run

# 3) 或者打包后直接跑，不依赖本地仓库状态
mvn -pl asura-jackson -am clean package
java -jar asura-jackson/target/asura-jackson-1.6.11-SNAPSHOT.jar
```

`-am` 的意思是"把这个模块依赖的兄弟模块一起构建"。它**只能配 `install` / `package` 这类生命周期命令**：

```bash
mvn -pl asura-jackson -am spring-boot:run   # ← 会失败
# [ERROR] Failed to execute goal ...:run on project asura-boot:
#         Unable to find a suitable main class, please add a 'mainClass' property
```

原因是 `-am` 把根聚合 pom（`asura-boot`）也拉进了执行范围，而聚合 pom 没有 `main` 方法。要跑单个模块，必须先 `install`、再把 `spring-boot:run` 单独对它执行。

带 `dev` profile 的模块（如 `asura-code-executor`）用 `--spring.profiles.active=dev` 打开演示能力。

## 端口

**同时只能起一个占同一端口的模块**，所以每个模块都有自己的端口号，没有全局规律，按批次往后加（当前最大 8193）。

```bash
# 查全仓端口分配
grep -rnE "^\s*port:|server\.port" asura-*/src/main/resources/application*
```

几个要点：

- **8080 全仓无人占用**。最后迁走的一批：`asura-camunda` 8186、`asura-completablefuture` 8187、`asura-guava` 8188、`asura-jwt` 8189、`asura-neo4j` 8193。8080 起不来，多半是本机别的项目占着。
- **8081** 常被本机 Docker 占用，**6379** 常被本地 Redis 容器占用，新模块别挑这两个。
- 命令捞出来的 5672 / 6379 之类可能是中间件端口（RabbitMQ / Redis），不是 Web 端口；`port: ${SERVER_PORT:81xx}` 里冒号后面才是默认值。
- **有三对模块共用一个端口**（早期分配，不会同时启动）：`8091`（`asura-arthas` / `asura-redis`）、`8093`（`asura-mongodb` / `asura-redisson`）、`8100`（`asura-graphql` / `asura-liteflow`）。非要同时跑，用 `--server.port=` 临时覆盖。
- 新建模块取号从 **8194** 起，并在模块 README 里写明端口。

## 测试

```bash
mvn -B -pl <module> -am test                       # 单元测试，秒级
mvn -B -pl <module> -am verify -Pintegration       # 集成测试（Testcontainers 起中间件）
mvn -B -fae -Dmaven.test.failure.ignore=true test  # 全仓，8 分钟左右
mvn -B verify -Pcoverage -Pintegration             # 全量 + 覆盖率，约 1 小时
./scripts/coverage-summary.sh                      # 覆盖率汇总：全局数字 + 按模块排序
```

`verify` 阶段还会自动跑四个结构检查（骨架包黑名单、文档端口对账、BOM 覆盖、空壳测试），在 macOS / Linux 上默认生效，
只改文档时用 `-Dstructure.check.skip=true` 跳过。

这三件事在 GitHub Actions 上也跑（`.github/workflows/ci.yml`）：

| Job | 内容 | 触发 |
| :--- | :--- | :--- |
| `deps` | 依赖最新版巡检（只读 Central，不拦构建，结果进 job summary） | 定时 + 手动 |
| `structure` | 全仓静态体检（含根 pom 的四项结构检查 + 脚本自检），纯文本扫描约 30 秒 | 每次 push / PR |
| `mutation` | 变异测试按白名单拆 3 片（`--shard 1/3`…`3/3`），卡断言强度基线；分片覆盖与白名单/基线一致性由体检第 21 项 `check-mutation-shards.sh` 守着 | 每次 push / PR |
| `full` | 全量 `verify -Pintegration -Pcoverage`（单测 + Testcontainers 集成 + 覆盖率门槛）+ 文档测试条数核对（`check-doc-numbers.sh --strict --require-reports`）+ 启动冒烟（41 个模块 `java -jar` 真起一次），失败时上传报告 | 每次 push / PR |

CI 用 ubuntu runner：它有原生 Docker，Testcontainers 的集成测试能真跑；本地 macOS 上
`-Pintegration` 也能跑，但需要 Docker Desktop 在运行。

当前基线：全仓行覆盖率 **99.65%**（含 IT，18609/18674 行）/ **99.58%**（仅单测）；
逐模块的测试条数不在这里写死（每轮都在涨），看各模块 `README.md`，或用
`./scripts/check-doc-numbers.sh --tsv` 一次看全仓。覆盖率为什么有两个口径、门槛怎么抬，见 `TESTING.md` 第 9 节。
全仓命令带 `-fae` 时 `BUILD SUCCESS` 不代表全绿，要另查：

```bash
grep -E "Tests run:.*(Failures: [1-9]|Errors: [1-9])" <log>
```

## 约定

- 包结构由 `./scripts/check-module-structure.sh <module>` 检查：`*Exception` 进 `exception`、`*Request/*Response/*Dto/*VO` 进 `dto`、`*Converter` 进 `converter`。
- 新增或整改模块照 `MODULE_REVIEW.md` 第 3 节的六步走：审计 → 跑基线 → 修问题 → 功能优化 → 类结构优化 → 收口三份文档。

## 踩坑：JVM 参数要写在 `-jar` 前面

```bash
# 对：-D / -Xmx 都在 -jar 之前，JVM 才会读
java -Xmx1024m -Dserver.port=9000 -jar target/app.jar
java -Dspring.profiles.active=dev -jar target/app.jar

# 错：-jar 之后的东西是「程序参数」，JVM 不看，端口不会变
java -jar -Dserver.port=9000 target/app.jar
```

`-jar` 之后的所有 token 都传给 `main(String[])`，所以 `-Dserver.port=9000` 只会变成 `args[0]`，Spring Boot 也不会把它当配置（它只认 `--name=value` 这种双横线形式）。

如果参数位置正确、端口却仍是默认值，多半是被 profile 里的 `server.port` 或更靠前的配置文件盖住了——Spring Boot 的配置优先级是「命令行 > 环境变量 > `application-{profile}.yaml` > `application.yaml`」，命令行是最高的，位置对了就一定生效。

Windows PowerShell 下还有一层：某些版本会把 `-Dserver.port=9000` 拆开传，症状是 JVM 报 `Unrecognized option`。这时整段加引号即可：

```powershell
java -Xmx1024m "-Dserver.port=9000" -jar target/app.jar
```