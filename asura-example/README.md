# asura-example

工程骨架示例模块：有序 ID 生成（UUID v7 / ULID）、文件上传、traceId 贯穿的请求日志切面、异步线程池，以及 Knife4j 在线文档。

## 1. 这个模块解决什么问题

- 主键用自增还是 UUID？如果要"无序 UUID 不友好"又想保留分布式唯一，v7 / ULID 怎么选、怎么反解时间；
- 一个请求从进来到出去的日志怎么串起来：MDC + `%X{traceId}`，以及上游已经带 traceId 时怎么透传；
- 文件上传怎么防路径穿越——`getOriginalFilename()` 拿到的东西**可能是** `../../etc/passwd`；
- 控制器出入参日志用 Spring AOP 切面怎么做，切点为什么要写全包名。

## 2. 运行前提

无外部依赖，直接跑：

```bash
mvn -pl asura-example -am clean package -DskipTests=true
java -jar asura-example/target/asura-example-1.0.0-SNAPSHOT.jar
```

默认 profile `example`，端口 `8144`。上传目录默认落在 `${java.io.tmpdir}/asura-uploads`。

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/example/hello` | 返回当前时间字符串，用来验证服务存活 + 观察 traceId |
| `GET` | `/example/id/uuid7` | 生成 UUID v7，返回 `id` / `version` / `generatedAt`（UTC） |
| `GET` | `/example/id/ulid` | 生成 ULID，返回 `id` / `generatedAt`（UTC） |
| `POST` | `/upload` | 单文件上传，字段名 `file` |
| `POST` | `/upload-multiple` | 多文件上传，字段名 `files`，部分失败返回 `207` |
| `GET` | `/doc.html`、`/v3/api-docs` | Knife4j / SpringDoc 在线文档 |

实测：

| 操作 | 结果 |
| --- | --- |
| `GET /example/hello` | `200`，响应头 `X-Trace-Id: 01M9F8ZGGDY61BXAGCJ9AVVDD2`，日志同一请求带同一个 traceId |
| 带 `X-Trace-Id: my-custom-trace-123` 请求 | 响应头原样回该值，日志里也是 `[my-custom-trace-123]`（网关透传场景） |
| `GET /example/id/uuid7` | `{"id":"01a25e7c-72b0-78e5-acc7-b3c25b3fba7e","version":7,"generatedAt":"2026-12-10T05:45:43.856Z"}` |
| `GET /example/id/ulid` | `{"id":"01M9F8ZGK7PHDKADY8939MM9W4","generatedAt":"2026-12-10T06:06:49.447Z"}` |
| `POST /upload`（`demo.txt`） | `200`，`文件上传成功，文件名: <uuid>_demo.txt` |
| `POST /upload`（filename=`../../etc/passwd`） | `200`，落盘名 `<uuid>_passwd`，**没有**逃出上传目录 |
| `POST /upload-multiple`（2 个正常文件） | `200`，`{"uploadedFiles":[..2 项..],"failedFiles":[]}` |
| `POST /upload`（空文件） | `400`，`请选择要上传的文件` |

## 4. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8144` | 原值 8091，与 `asura-arthas`、`asura-redis` 冲突 |
| `spring.application.name` | `asura-example` | 原值 `spring-boot-example` |
| `file.upload-dir` | `${java.io.tmpdir}/asura-uploads` | 原值硬编码 `/Users/rock/IdeaProjects`（编写者本机路径） |
| `spring.servlet.multipart.max-file-size` | `10MB` | 单文件上限 |
| `spring.servlet.multipart.max-request-size` | `100MB` | 单请求上限 |

## 5. 两种有序 ID

| | UUID v7 | ULID |
| --- | --- | --- |
| 长度 | 36 字符（含连字符） | 26 字符 |
| 时间精度 | 毫秒 | 毫秒 |
| 同毫秒内是否有序 | 否，`rand_a` 随机 | 否，默认随机 |
| 标准 | RFC 9562 | 社区标准（Crockford Base32） |
| 适用 | 想要标准 UUID 格式、能塞进 `uuid` 列 | 想要更短、URL 友好、可按字符串排序 |

**UUID v7 只保证按毫秒有序，不保证同毫秒内递增。** 测试里如果断言"两次生成的字符串字典序递增"，同一毫秒内跑就会随机失败——只能断言时间戳不倒退。

两者都能从 ID 反解生成时间，接口里统一返回 UTC 的 `Instant`（`2026-12-10T06:06:49.447Z`），避免一个返回北京时间、一个返回 UTC 的口径混乱。

## 6. 关键实现说明

**为什么删掉了 tlog。** 原 `logback.xml` 用 `com.yomahub.tlog.core.enhance.logback.AspectLogbackEncoder` 做全链路日志。tlog 的 `AspectLogbackLayout` 继承的是 logback 1.4 的 `PatternLayoutBase`，而本项目跑 logback 1.6.6——该基类已经把 `defaultConverterMap` 字段换成了 `getDefaultConverterSupplierMap()` 抽象方法，加载时直接 `NoSuchFieldError: ... does not have member field 'defaultConverterMap'`，连带 `org.slf4j.MarkerFactory` 静态初始化失败，**整个 Spring 上下文起不来**。tlog 最新版就是 2.0.0，没有修复版本。

需求本身（同一请求的日志串起来）用 MDC 就够：`TraceIdFilter` 写 MDC，`logback-spring.xml` 用 `%X{traceId:--}` 取值。少一个依赖，也不会随 logback 升级再踩一次。

**`TraceIdFilter` 的两个细节。** 一是上游带了 `X-Trace-Id` 就沿用，不重新生成，否则跨服务串不起来；二是 `finally` 里必须 `MDC.remove`，Tomcat 线程是复用的，不清会把上一个请求的 traceId 带给下一个。

**上传必须清洗文件名。** `MultipartFile.getOriginalFilename()` 完全由客户端控制，直接 `resolve` 就会写到目录外。这里做两层：先按 `/` 和 `\` 都切一次取最后一段（macOS/Linux 上 `Paths.get().getFileName()` 不认识 `\`，会保留整串），再过滤控制字符和 `*?"<>|`，最后 `resolve` 后再校验 `startsWith(uploadRoot)`。

**切点必须写全包名。** 原 `LogAspect` 的切点是 `execution(* com.spring.boot.example..*(..))`——作者旧项目包名，而且 `@Component` 被注释掉了。两个问题叠加，切面从来没生效过。

## 7. 测试

```bash
mvn -B -pl asura-example -am test      # 22 条，纯单元，不启 Spring
```

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `UuidV7UtilsTest` | 5 | 版本位为 7、内嵌时间戳落在生成时间窗内、字符串往返、时间戳不倒退、拒绝非 v7 |
| `UlidGeneratorTest` | 6 | 26 字符、固定时间往返、不同时区同一时刻前 10 位一致、按指定时区解析、`parseInstant` 返回 UTC、拒绝非法字符 |
| `FileUploadControllerTest` | 8 | 路径穿越清洗、Windows 路径清洗、异常文件名归一、落盘在上传根内、单文件成功/空文件、多文件全成功/部分失败 207/空数组 400 |
| `ExampleControllerTest` | 3 | 时间格式可解析、UUID v7 与 `generatedAt` 一致、ULID 合法 |

上传测试用 `@TempDir` + `MockMultipartFile`，不写真实用户目录，也不依赖顺序。

## 8. 踩过的坑

- **第三方日志增强库与 logback 大版本强耦合**：tlog 2.0.0 在 logback 1.6 上必炸，报错信息还指向 `MarkerFactory`，很容易误判成日志配置写错。
- **`application---.properties` 这种文件名永远不会被加载**（Spring 只认 `application-<profile>.properties`），里面写的 `logging.pattern.console` 里还带 `%clr`、`%wEx` 和 `%pid`——Boot 4 的 logback 已不注册 `%pid`，写进生效配置会直接启动失败。
- **`logback.xml` 与 `logback-spring.xml` 不是一回事**：前者由 logback 自己加载，拿不到 Spring 的 profile 和 `springProperty`；后者才由 Boot 接管。
- **`Ulid.from("IIII...")` 不抛异常**：ulid-creator 对非法字母表字符是宽松的，只用 try/catch 做校验会把 `I/L/O/U` 这类字符判成合法，必须先按 Crockford Base32 正则过滤。
- **`Paths.get("C:\\Windows\\evil.txt").getFileName()` 在 macOS 上返回整串**，因为 `\` 在那里不是分隔符；跨平台处理客户端文件名不能只靠 `Path`。
- **`CallerRunsPolicy` 不等于"友好降级"**：队列满后由调用线程跑任务，如果调用线程是 Tomcat 工作线程，等于把线程池的背压转成了请求阻塞。
