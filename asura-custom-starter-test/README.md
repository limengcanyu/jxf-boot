# asura-custom-starter-test

`asura-custom-starter` 的**使用方示例**。全部代码加起来不到 200 行，重点不是业务，
而是"引入一个 starter 之后，使用方应该怎么写、能看到什么、关掉开关会怎样"。

## 1. 演示什么

| 关注点 | 这里的做法 | 反例（改造前） |
| --- | --- | --- |
| 取能力 Bean | `ObjectProvider<AcmeService>` | `@Resource` 字段注入，开关一关就起不来 |
| 暴露能力 | `POST /api/acme/sign` 返回算法名+签名+原文长度 | `GET /print` 返回 `acmeService.print()` |
| 错误响应 | RFC 9457 `ProblemDetail`，业务码分开（400/503） | 无异常处理，全 500 |
| 配置可见性 | `GET /api/acme/info` 只说 apiKey 是否配置，base-url 去掉 `user:pass@` | 直接把配置打印出来 |
| 包结构 | `web` / `web.dto` / `exception` | 控制器、异常、DTO 全塞在启动类里 |
| 端口 | 8092（避开 8080 admin、8091 arthas） | 8080，和 admin 冲突 |

## 2. 目录结构

```
src/main/java/org/asura/custom/starter/test/
├── AsuraCustomStarterTestApplication.java   # 只有 @SpringBootApplication
├── web/
│   ├── AcmeController.java                  # ObjectProvider 取 Bean，三点端点
│   ├── ApiExceptionHandler.java             # ProblemDetail 统一错误体
│   └── dto/{SignRequest,SignResponse,AcmeInfoResponse,LocationCheckResponse}
└── exception/{ApiException,AcmeDisabledException}
src/main/resources/application.yml
```

## 3. 启动

```bash
mvn -B -pl asura-custom-starter-test -am -DskipTests clean package
java -jar asura-custom-starter-test/target/asura-custom-starter-test-1.6.11-SNAPSHOT.jar
```

实测启动 `2.727 seconds`，`Tomcat started on port 8092 (http)`。

## 4. 接口

```
GET  /api/acme/info                         当前生效配置（不含密钥明文）
POST /api/acme/sign     {"payload":"..."}   HMAC-SHA256 签名
GET  /api/acme/location?host=...            同源校验结果
GET  /actuator/configprops                  确认 acme.* 已被绑定
```

```bash
curl -s localhost:8092/api/acme/info
# {"enabled":true,"baseUrl":"https://acme.example.com","checkLocation":true,"loginTimeout":"2000ms","apiKeyConfigured":true}

curl -s -X POST localhost:8092/api/acme/sign -H 'Content-Type: application/json' -d '{"payload":"payload=order-1"}'
# {"algorithm":"HmacSHA256","signature":"4a5c64dfa7559595eea6eba5322ba33c67f5a553e5d1109f3cd8be0430d40434","payloadLength":15}

python3 -c "import hmac,hashlib;print(hmac.new(b'demo-secret',b'payload=order-1',hashlib.sha256).hexdigest())"
# 4a5c64dfa7559595eea6eba5322ba33c67f5a553e5d1109f3cd8be0430d40434   ← 与接口返回一致

curl -s "localhost:8092/api/acme/location?host=api.acme.example.com"   # {"host":"api.acme.example.com","allowed":true}
curl -s "localhost:8092/api/acme/location?host=evil.com"               # {"host":"evil.com","allowed":false}

curl -s -X POST localhost:8092/api/acme/sign -H 'Content-Type: application/json' -d '{}'
# 400 application/problem+json
# {"title":"请求不合法","status":400,"detail":"payload 不能为空","type":"about:blank","instance":"/api/acme/sign"}
```

关掉开关：

```bash
java -jar ...jar --server.port=8093 --acme.enabled=false
curl -s localhost:8093/api/acme/info
# {"enabled":false,...}                     ← 配置仍可读
curl -s -o /dev/null -w '%{http_code}' -X POST localhost:8093/api/acme/sign \
     -H 'Content-Type: application/json' -d '{"payload":"hello"}'
# 503
# {"title":"依赖服务不可用","status":503,"detail":"acme 能力未启用（acme.enabled=false）",...}
```

## 5. 关键写法

- **`ObjectProvider<AcmeService>` 而不是 `@Autowired`**：开关关掉时 Bean 不存在，`ObjectProvider.getIfAvailable()`
  返回 `null`，控制器可以自己决定"降级"还是"报 503"。直接注入则启动就失败，开关形同虚设。
- **`AcmeProperties` 可以放心直接注入**：starter 把开关放在 `@Bean` 方法上，属性类无条件注册。
- **错误用 `ProblemDetail`**：Spring 6.1+ 原生，客户端和网关按标准字段（`status`/`detail`/`title`/`type`/`instance`）读。
  title 是中文常量表，不是 `getReasonPhrase()` 的英文。
- **业务异常带状态码**：`ApiException(status, message)`，`AcmeDisabledException` 固定 503 ——
  "能力没开"是服务不可用，不是内部错误，用 500 会让调用方去查日志。
- **本模块不 import starter 的内部实现**：只用 `AcmeService` + `AcmeProperties`，其余包不碰。

## 6. 错误信封：一个服务只能有一种"错"的形状

`ApiExceptionHandler` 继承 `ResponseEntityExceptionHandler` 并标 `@Order(HIGHEST_PRECEDENCE)`，
所以两条路都进同一套 problem+json：

| 请求 | 状态码 | 响应 |
| --- | --- | --- |
| `GET /api/nope` | 404 | `{"title":"资源不存在","instance":"/api/nope"}` |
| `PUT /api/acme/info` | 405 | `{"title":"请求方法不支持","detail":"该接口只支持 GET，收到 PUT"}` + `Allow: GET` |
| `POST /api/acme/sign` 发 `text/plain` | 415 | `{"title":"请求体类型不支持","detail":"…收到 text/plain"}` |
| `GET /api/acme/info` 带 `Accept: application/xml` | 406 | `{"title":"响应类型不可接受","detail":"…application/json…"}` |
| `POST /api/acme/sign` 发 `{oops` | 400 | `{"title":"请求不合法","detail":"请求体不是合法 JSON，请检查字段名与引号"}` |
| 任何未预期异常 | 500 | `{"title":"服务内部错误","detail":"服务内部错误"}`（原始 message 只进日志） |

三条硬约束：

1. **不继承父类就一定会漏 404/405/415。** 只写业务异常分支的 advice，框架异常仍然走容器 `/error`，
   回 `{"timestamp","error","trace":"…整条堆栈…"}`——同一个服务两种形状。
2. **解析器的原文不能回给调用方。** `HttpMessageNotReadableException.getMessage()` 带报文片段和字节偏移，
   `trace` 带包名类名，属于典型信息泄漏。`server.error.include-message/include-stacktrace: never` 是兜底。
3. **`ProblemDetail` 的 title 默认英文。** `forStatus/forStatusAndDetail` 用 `getReasonPhrase()`，
   面向调用方的契约里不该出现 `"Bad Request"`。

## 7. 实测踩过的坑

1. **`--acme.enabled=false` 直接把应用打挂**：
   `Parameter 1 of constructor in ...AcmeController required a bean of type '...AcmeProperties' that could not be found.`
   原因是 starter 原本把 `@ConditionalOnProperty` 加在自动配置类上，`@EnableConfigurationProperties` 被一起跳过。
   修法在 starter 侧（开关下移到 `@Bean` 方法），使用方的 `ObjectProvider` 也保留作为第二道保险。
2. **`application.properties` 里写的是 `acme.checkLocation` / `acme.loginTimeout`**：驼峰虽然能被宽松绑定接住，
   但和 `@ConfigurationProperties` 的 kebab-case 约定不一致，迁移到 `.yml` 后改成 `check-location` / `login-timeout`。
3. **原端口 8080 与 asura-admin 冲突**：改到 8092。
4. **`configprops` 里看到的是 `******`**：Boot 默认脱敏敏感值，属正常现象，不是没绑定。
   同理，`/api/acme/info` 里的 `baseUrl` 也做了脱敏：`acme.base-url=https://user:pass@acme.example.com`
   起服务后返回的是 `https://acme.example.com`，启动日志里 `user:pass` 出现 0 次。
5. **在 `application.yml` 末尾另起一个 `server:` 写 `server.error.*` 会直接启动失败**（重复键），
   必须并进已有的 `server:` 块。
6. **`getSupportedMethods()` 在 Spring 7 返回 `String[]` 而不是 `Set<HttpMethod>`**，拼 detail 时要先转 `List`。

## 8. 测试

单元 15 条（行 74/77、方法 23/25、类 8/9、分支 21/29；漏的 3 行是启动类 `main`）：

- `ApiExceptionHandlerTest`（10）：业务异常保留自己的状态码、开关关掉 503、参数错 400、
  未预期异常 500 且不吐 message、404/405/415/406/报文不可读 五个框架出口的标题与 detail。
- `AcmeControllerTest`（5）：生效配置可见、开关关掉抛 `AcmeDisabledException`（不是 NPE）、
  签名算法/摘要/长度、同源四分支、payload 校验发生在取服务之前。

集成 12 条，四个类，都是 `@SpringBootTest(RANDOM_PORT)` + 原生 `HttpClient`：

- `AcmeApiIT`（4）：生效配置可见且不含密钥明文、签名与 Python 独立算出的值相等、空 payload 400、
  同源三分支（子域放行 / 外部域拒绝 / 后缀伪装拒绝）。
- `AcmeDisabledIT`（3）：`acme.enabled=false` 时容器能起来且 `AcmeService` 不存在、`info` 仍报配置、
  `sign` 返回 503 + ProblemDetail。
- `ErrorEnvelopeIT`（5）：404 / 405（带 `Allow`）/ 415 / 报文不可读 400 / 业务 400，
  每条都断言 `Content-Type: application/problem+json` 且 body 里**没有 `trace`**。

```bash
mvn -B -pl asura-custom-starter-test -am verify -Pintegration
```

```bash
mvn -B -pl asura-custom-starter-test -am verify -Pintegration
```

## 9. 上生产前要补的

- `application.yml` 里的 `api-key: demo-secret` 必须换成 `${ACME_API_KEY}` 或密钥管理注入。
- 需要鉴权：现在接口裸奔，只是演示装配，真实服务要挂 Security。
- 需要超时/重试：`login-timeout` 目前只是被绑定和展示，没有真正作用到 HTTP 客户端。
- 需要观测：加 `micrometer` 计数（签名调用量/失败量），现在只有 actuator 的 `health`/`configprops`。
