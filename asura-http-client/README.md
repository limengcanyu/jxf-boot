# asura-http-client

Spring Boot 4 下使用 **RestTemplate**（官方同步客户端）与 **OkHttp**（第三方同步客户端）访问 HTTP/HTTPS 服务的示例模块，同时演示 Spring `Resource` 的三种读法，以及一个应用同时监听 HTTPS 与明文 HTTP 两个端口。

## 1. 这个模块解决什么问题

- 客户端怎么发 GET/POST（查询参数、JSON body、表单、裸流、多文件上传）；
- 服务端用自签证书时，客户端怎么访问（`OkHttpClientUtil` 提供"校验证书"和"不校验证书"两个实例）；
- 打成的 jar 里怎么读资源（`ClassPathResource` 能读，`new File(...)` 不能）；
- 一个 Servlet 应用怎么在 HTTPS 主端口之外再挂一个明文端口，方便本地联调。

## 2. 快速启动

```bash
mvn -pl asura-http-client -am clean package -DskipTests=true
java -jar asura-http-client/target/asura-http-client-1.2.0-SNAPSHOT.jar
```

启动后同时监听两个端口：

| 端口 | 协议 | 说明 |
| --- | --- | --- |
| 9527 | HTTPS | 主端口，证书是仓库自带的演示自签证书 `server/dsstore.p12` |
| 8082 | HTTP | 附加明文端口，方便 `curl` 直接调；由 `asura.http.enabled` 控制 |

用 `curl` 走 HTTPS 需要 `-k`（证书自签）：

```bash
curl -sk "https://localhost:9527/template/getRequestParam?id=9"
```

## 3. 端点清单

| 端点 | 方法 | 说明 |
| --- | --- | --- |
| `/template/getRequestParam?id=1` | GET | 查询参数绑定 |
| `/template/getRequestParamBody?id=1` | POST | 查询参数 + JSON body 同时绑定 |
| `/okhttp/get/test?name=xx` | GET | 返回随机填充的 `User` |
| `/okhttp/post/test/one` | POST | JSON body → `User` |
| `/okhttp/post/test/two` | POST | 表单参数 |
| `/okhttp/post/test/three` | POST | 裸文本流 |
| `/okhttp/post/test/four` | POST | 多文件上传（`fileName` 字段） |
| `/resource/classpath?location=client/ds.crt` | GET | `ClassPathResource` 读取 |
| `/resource/loader?location=classpath:client/ds.crt` | GET | `ResourceLoader` 按前缀读取 |
| `/resource/file?path=pom.xml` | GET | `FileSystemResource` 读取，限定在 `asura.resource.root` 之下 |

## 4. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `9527` | HTTPS 主端口 |
| `server.ssl.key-store` | `classpath:server/dsstore.p12` | 演示用自签证书库 |
| `server.ssl.key-store-password` | `${SSL_KEYSTORE_PASSWORD:changeit}` | 演示库口令（`changeit`），可用环境变量覆盖，生产必须替换证书 |
| `server.ssl.key-alias` | `asura-demo` | 演示证书别名，`keytool -exportcert` 可从库中导出 `client/ds.crt` |
| `asura.http.enabled` | `true` | 是否再开一个明文端口 |
| `asura.http.port` | `8082` | 明文端口，避开 asura-admin 占用的 8080 |
| `asura.resource.root` | `.`（工作目录） | `/resource/file` 的允许读取根目录 |

## 5. 关键实现说明

**单一启动类。** 合并前模块里有两个 `@SpringBootApplication`（okhttp 与 restTemplate 各一个），都抢 9527，起一个另一个绑定失败；测试也只能靠"测试类所在包向上找配置类"勉强各找各的，非常脆弱。现在只有一个 `org.asura.AsuraHttpClientApplication`。

**双端口。** 在 `ServletWebServerFactory` 上 `addAdditionalConnectors` 追加一个明文 `Connector`，配置由 `asura.http.*` 驱动，而不是把端口号写死在启动类字段里。

**资源读取的三种方式。** 都用 `Resource` 抽象，差别在于对"jar 包内资源"的支持：

- `ClassPathResource`：走 classloader，jar 内可读——最通用；
- `ResourceLoader`：按 `classpath:` / `file:` / `http:` 前缀分发，需要动态协议时用；
- `FileSystemResource`：只能读磁盘真实文件，打 jar 后 classpath 里的文件取不到绝对路径，所以本模块把它限制在 `asura.resource.root` 之下，并拦截 `../` 穿越（实测返回 400）。

## 6. 实测结果

`curl` 直连的两条端口与端口穿越拦截都验过：

| 请求 | 结果 |
| --- | --- |
| `GET http://localhost:8082/template/getRequestParam?id=7` | `{"tenant_id":"tenant_000001","company_id":"company_000001","company_name":"公司000001","id":7}` |
| `GET http://localhost:8082/okhttp/get/test?name=测试` | `{"name":"测试","age":47,"gender":"女","motto":"蚂蚁牙黑！"}` |
| `GET http://localhost:8082/resource/classpath` | `-----BEGIN CERTIFICATE----- MIIDozCCAoug...` |
| `GET http://localhost:8082/resource/file?path=pom.xml` | `<?xml version="1.0" encoding="UTF-8"?>...` |
| `GET http://localhost:8082/resource/file?path=../../etc/hosts` | `400 {"error":"路径越界，只允许读取 .../jxf-boot 之下的文件"}` |
| `GET https://localhost:9527/template/getRequestParam?id=9` | `{... "id":9}` |

启动耗时 4.99 秒，Tomcat 日志明确输出 `ports 9527 (https), 8082 (http)`。

## 7. 测试

```bash
mvn -B -pl asura-http-client -am test
```

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `ResourceServiceTest` | 7 | 纯单元 | 三种读取方式、路径穿越拦截、缺失资源、空参数、根目录规范化 |
| `OkHttpClientUtilTest` | 5 | 纯单元 | HTTP/HTTPS 客户端单例、超时、连接池、SSL 工厂替换 |
| `FileTest` | 5 | 纯单元 | `ClassPathResource` / `FileSystemResource` / `InputStreamResource` / `ResourceLoader` 读同一份证书 |
| `RestTemplateTest` | 3 | 集成 | `TestRestTemplate` 真打本应用的 `/template/*`（GET 查询参数、POST body、`postForEntity`） |

`RestTemplateTest` 是 Boot 4 迁移的重点：`TestRestTemplate` 从 `org.springframework.boot.test.web.client` 搬到了 `org.springframework.boot.resttestclient`，并且必须同时加 `@AutoConfigureTestRestTemplate` 与 `webEnvironment = RANDOM_PORT` 才会注册 bean，缺一个就报 `No qualifying bean of type TestRestTemplate`。另外因为应用默认开 HTTPS + 自签证书，测试里用 `properties = "server.ssl.enabled=false"` 走明文，否则 `TestRestTemplate` 会因 PKIX 校验失败。

## 8. 踩过的坑

- **`TestRestTemplate` 三个条件缺一不可**：依赖 `spring-boot-resttestclient` + `@AutoConfigureTestRestTemplate` + `RANDOM_PORT`。只加依赖不加注解，bean 依然不存在。
- **测试跑 HTTPS 自签服务会 PKIX 失败**，不是证书配错，是客户端默认信任库不接受。测试里关掉 SSL，或给 `TestRestTemplate` 配 `TrustAllTlsRequestFactory`。
- **`FileSystemResource` 读 classpath 资源**在 IDE 里能跑、打成 jar 后失败，因为文件不再以独立文件存在。要读 jar 内资源只能用 `ClassPathResource` / `getResourceAsStream`。
- **`ResourceUtils.getFile("classpath:...")`** 是同类陷阱，jar 内直接抛 `FileNotFoundException`，本模块已把它从代码里去掉。
- **两个 `@SpringBootApplication` 共存**不会在编译期报错，只在运行时争端口、在测试期让 `@SpringBootTest` 找错配置类，属于隐蔽缺陷。
- **`random.nextInt(1)` 恒为 0**，原代码"性别"永远返回"男"、"座右铭"永远取不到第三条，已改为 `nextInt(数组长度)`。
