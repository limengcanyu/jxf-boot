# jxf-boot

Spring Boot 4 多模块示例仓库：**75 个模块，一个技术点一个模块**。绝大多数是能直接启动的独立应用，各起各的端口、互不依赖；少数是纯库（`asura-bom`、`asura-common`、`asura-jwt`、`asura-webmvc-deps` 这类），只被别的模块引用。要对比的东西（两套 JSON 栈、三种消息中间件、四种缓存）就各开一个模块。

- Java **25**，Maven 3.9+，Spring Boot **4.2.0**，版本 `1.0.0-SNAPSHOT`
- 一个反直觉的点先说明：Boot 4 的 **HTTP 层用 Jackson 3（`tools.jackson`）**，而应用代码里手写的 `ObjectMapper` 仍是 Jackson 2（`com.fasterxml.jackson`），两套互不影响。要对齐它们的格式，见 `asura-jackson`。

## 从哪份文档看起

| 文档 | 回答什么问题 |
| --- | --- |
| `ARCHITECTURE.md` | 仓库怎么组织的：模块分节（基础 / 中间件 / 数据访问 / AI …）、各自的端口与依赖 |
| `MODULE_REVIEW.md` | 每个模块**改了什么、为什么改、实测结果**：第 3 节是六步流程，第 4 节按批次逐模块记录，第 5 节是全局决策 |
| `TESTING.md` | 测试怎么写：单元 / 集成 / 行为三类怎么选，各模块可抄的样例，以及反模式 |

单个模块的说明在 `asura-xxx/README.md`，统一 8~9 节：这个模块解决什么问题 / 运行 / 接口 / 类与约定 / 关键实现说明 / 配置项 / 测试 / 踩过的坑。

## 跑一个模块

```bash
# 1) 第一次先把依赖装进本地仓库（-am 会带上被依赖的模块）
mvn -pl asura-jackson -am install -DskipTests

# 2) 之后单独启动；有 devtools 的模块改完代码自动重启
mvn -pl asura-jackson spring-boot:run

# 3) 或者打包后直接跑，不依赖本地仓库状态
mvn -pl asura-jackson -am clean package
java -jar asura-jackson/target/asura-jackson-1.0.0-SNAPSHOT.jar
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

**同时只能起一个占同一端口的模块**，所以绝大多数模块都改成了自己的端口，没有全局规律，按批次分配：

```bash
# 查全仓端口分配
grep -rE "^\s+port:" asura-*/src/main/resources/application*.y*ml
```

几个要点：

- **8080 现在没有模块使用**：最后两个（`asura-camunda` 8186、`asura-completablefuture` 8187）已迁走。8080 还起不来，多半是本机别的项目占着。
- **8081** 常被本机 Docker 占用，**6379** 常被本地 Redis 容器占用，新模块别挑这两个。
- 上面这条命令捞出来的 5672 / 6379 / 8120 之类是中间件端口（RabbitMQ / Redis / Pulsar），不是 Web 端口。

## 测试

```bash
mvn -B -pl <module> -am test                       # 单元测试，秒级
mvn -B -pl <module> -am verify -Pintegration       # 集成测试（Testcontainers 起中间件）
mvn -B -fae -Dmaven.test.failure.ignore=true test  # 全仓，8 分钟左右
```

当前基线：**187 个测试类 / 916 条用例**。全仓命令带 `-fae` 时 `BUILD SUCCESS` 不代表全绿，要另查：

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