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
java -jar asura-http-client/target/asura-http-client-1.6.10-SNAPSHOT.jar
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
| `/okhttp/post/test/three` | POST | 裸文本流（上限 1 MiB，超了 413） |
| `/okhttp/post/test/four` | POST | 多文件上传（`fileName` 字段） |
| `/resource/classpath?location=client/ds.crt` | GET | `ClassPathResource` 读取 |
| `/resource/loader?location=classpath:client/ds.crt` | GET | `ResourceLoader` 按前缀读取，只放行 `classpath:` 与 `file:`（`file:` 同样受限在 `asura.resource.root` 之下） |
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

**超时不能省。** `RestTemplateConfig` 原来是 `new RestTemplateBuilder().build()`，读超时是"无限等"：下游 TCP 连上但一个字节不吐时，调用线程一直挂在 `socketRead0`，线程池被逐个占满，日志里什么都没有（请求还没返回）。现在连接 3 秒、读 10 秒，并且抽成 `RestTemplateConfig.build(connect, read)`，方便快慢接口各用一套。

**读资源不能静默截断。** `ResourceService.read` 原来 `readNBytes(1 MiB)` 就算了：超过 1 MiB 的文件被截断，调用方拿到 HTTP 200 和一段"看起来完整"的内容。现在多读 1 个字节判超限，超了直接 400。

**`ResourceLoader` 不能把 location 原样交给它。** 它对任意前缀都认：`file:/etc/passwd` 一条请求就绕开了
`/resource/file` 的根目录牢笼，`http://169.254.169.254/...` 则是标准 SSRF（服务端替调用方访问内网）。
现在做协议白名单：裸路径与 `classpath:` 走 classloader，`file:` 剥掉前缀后复用同一套越界 + 软链接检查，
其它前缀直接 400。

**裸流端点必须有长度上限。** `/okhttp/post/test/three` 原来 `is.transferTo(buffer)` 把请求体原样堆进内存，
容器不会因为"很大"提前拒绝：一个 2 GB 的 POST 就能把堆吃穿。multipart 端点反而有 Spring 的
`max-request-size` 兜着，裸流是最容易被漏掉的那个。现在多读 1 个字节判超限，超了 413。

**越界检查要按真实路径。** 只做 `normalize()` + `startsWith(root)`，挡得住 `../../etc/passwd`，挡不住 `root/link -> /etc/passwd` 的软链接。现在再查一遍 `toRealPath()`；用 `NOFOLLOW_LINKS` 判存在性，成环/失效的链接会走到"无法解析真实路径"的 400，而不是被 `exists()` 的 `false` 静默放过。

**OkHttp 单例不再用双重检查锁。** `httpClient` / `httpsClient` 没有 `volatile` 时，DCL 是坏的：别的线程可能看到"引用已赋值、对象没构造完"的半成品。改成 `synchronized` 方法——初始化只发生一次，之后只是一次空判断，和一次网络往返比起来锁开销可以忽略。

**"校验证书"的客户端不能做成无键单例。** `httpClient` / `httpsClient` 只有一个，是因为它们不带参数；
而 CA 是调用方传进来的：不同业务访问不同服务端，各用各的证书。原来也是
`if (verifyCaHttpsClient == null) init(...)`，于是第二张证书被静默丢掉、
拿第一张 CA 去验链——调用方声明"只信任 other-ca"，实际信任集合是 ds.crt，
该失败的握手成功、该成功的握手全失败（`unable to find valid certification path`）。
现在按证书内容的 SHA-256 分桶缓存：同一张证书复用（连接池一份），换一张就是另一个客户端。
参数校验放在查缓存之前，缓存建好后传 `null` 一样报错。

**端点要绑死 HTTP 方法。** `TemplateController` 原来用不带 method 的 `@RequestMapping`，`DELETE /template/getRequestParam` 也返回 200。现在 `@GetMapping` / `@PostMapping`，方法不对是 405。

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
mvn -B -pl asura-http-client -am test                                  # 73 条单元
mvn -B -pl asura-http-client -am verify -Pintegration -DskipITs=false   # + 11 条集成
```

行覆盖 **211/211 = 100%**、分支 **54/54 = 100%**、方法 **56/56**（`verify -Pcoverage` 读 `target/site/jacoco/jacoco.xml`）。

最后 4 行是两个"正常 JRE 上不可能发生"的兜底，靠**抽接缝**才测到，不是靠读代码看着对：

- `fingerprint` 的 `catch (NoSuchAlgorithmException)`：把取 SHA-256 的动作抽成包内可见的 `newSha256Digest()`，
  测试用 `mockStatic(..., CALLS_REAL_METHODS)` 让它抛异常，验证包成 `IllegalStateException("SHA-256 not available")`
  且原始异常留成 cause——JRE 被裁剪时才可能走到这里，排查时最需要的就是 cause。
- `buildVerifyCaClient` 的 `catch (IOException | NoSuchAlgorithmException | KeyStoreException | KeyManagementException)`：
  把"建 TLS 上下文"抽成 `newTlsContext(TrustManager)`，测试让它抛 `KeyManagementException`，
  验证包装文案"初始化校验 CA 的 SSLContext 失败"与 cause。

两条接缝都只是为了"让 catch 能被当成行为来断言"；正常路径一行没动，客户端缓存键、SSL 工厂、超时照旧。

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `ResourceServiceTest` | 19 | 纯单元 | 三种读取方式、`../` 穿越、软链接越界、软链接指向根内（放行）、成环/失效链接、1 MiB 上限与边界、缺失资源、空参数、IO 失败映射、**`file:` 越界被同一套检查拦下**、**`http:`/`ftp:` 协议被拒**、**裸路径按 classpath 处理**、`classpath:` 仍可读 |
| `OkHttpClientUtilTest` | 19 | 纯单元 | 三个客户端的单例复用、超时、连接池参数（反射读 OkHttp 的私有字段）、SSL 工厂替换、空参数校验、`TrustManager` 结果校验、**换一张 CA 拿到另一个客户端**、**缓存建好后传 `null`/空证书/空白别名仍报错**、**等锁的线程复用别人刚建好的实例（用 `BLOCKED` 状态摆出确定的交错）**、**SHA-256 取不到与 TLS 上下文建不起来两条兜底的包装文案与 cause** |
| `JdControllerTest` | 10 | 纯单元 | 五种请求形态（查询参数、JSON、表单、裸流、多文件）、随机字段落在候选集内、缺参 400、**裸流超 1 MiB 抛 413**、**刚好 1 MiB 放行** |
| `TemplateControllerTest` | 5 | 纯单元 | GET 回显、缺参 400、**动词不匹配 405**、POST body 合并 |
| `ResourceControllerTest` | 5 | 纯单元 | 三端点路由与默认值、非法参数 400、缺参 400、超限 400 |
| `FileTest` | 5 | 纯单元 | 四种 `Resource` 读同一份证书 |
| `AsuraHttpClientApplicationTest` | 4 | 纯单元 | 明文端口开关与 scheme、默认值、`main` 委托给 `SpringApplication.run(本类)` |
| `RestTemplateConfigTest` | 3 | 纯单元 | 超时常量、构造出的模板带请求工厂与 JSON 转换器 |
| `RestTemplateTest` | 3 | 集成 | `TestRestTemplate` 真打本应用的 `/template/*` |
| `HttpClientIT` | 6 | 集成 | 真发请求：HTTP GET、**自签 HTTPS（并用默认客户端反向验证必然失败）**、OkHttp 读超时掐断、RestTemplate GET、RestTemplate 读超时、4xx → `HttpClientErrorException` |
| `EndpointSafetyIT` | 5 | 集成 | 真容器上验：裸流 1 MiB+1 → **413**、刚好 1 MiB → 200、`/resource/loader?location=file:/etc/hosts` → **400 路径越界**、`http:` 前缀 → **400 不支持的协议**、`classpath:` 仍 200（`asura.http.enabled=false` 顺带验证附加端口能关） |

`HttpClientIT` 用 WireMock 当桩服务（`org.wiremock:wiremock-standalone`，进程内 Jetty，不需要 Docker、不需要外网，自带一张自签证书正好对上本模块的场景）。用 standalone 版而不是 `org.wiremock:wiremock` 是为了零传递依赖，不把 Jetty 一整套塞进测试依赖树。

这个模块的测试价值集中在一句话：**配置错不报错，只在运行时表现异常**。所以"超时"必须靠一个故意慢 2 秒的桩服务真撞一次、断言 300ms 就放弃；"信任所有证书"必须真连一个自签 HTTPS 服务，同时用默认客户端连同一地址断言必然失败——否则桩服务根本没走握手，那条测试就是自欺欺人。

## 8. 踩过的坑

- **`TestRestTemplate` 三个条件缺一不可**：依赖 `spring-boot-resttestclient` + `@AutoConfigureTestRestTemplate` + `RANDOM_PORT`。只加依赖不加注解，bean 依然不存在。
- **测试跑 HTTPS 自签服务会 PKIX 失败**，不是证书配错，是客户端默认信任库不接受。测试里关掉 SSL，或给 `TestRestTemplate` 配 `TrustAllTlsRequestFactory`。
- **`FileSystemResource` 读 classpath 资源**在 IDE 里能跑、打成 jar 后失败，因为文件不再以独立文件存在。要读 jar 内资源只能用 `ClassPathResource` / `getResourceAsStream`。
- **`ResourceUtils.getFile("classpath:...")`** 是同类陷阱，jar 内直接抛 `FileNotFoundException`，本模块已把它从代码里去掉。
- **两个 `@SpringBootApplication` 共存**不会在编译期报错，只在运行时争端口、在测试期让 `@SpringBootTest` 找错配置类，属于隐蔽缺陷。
- **`random.nextInt(1)` 恒为 0**，原代码"性别"永远返回"男"、"座右铭"永远取不到第三条，已改为 `nextInt(数组长度)`。
- **双重检查锁必须有 `volatile`**。少了它，代码能跑、压测也可能过，但在多核 + JIT 重排下会漏出半构造实例。要么加 `volatile`，要么干脆用 `synchronized` 方法。
- **`Files.exists(path)` 会吞掉 ELOOP/ENOENT 返回 `false`**。想判断"这个符号链接条目本身存在吗"必须用 `Files.exists(path, LinkOption.NOFOLLOW_LINKS)`，否则成环、失效的链接会被当成"文件不存在"，报错方向完全错。
- **"按参数区分"的东西不能塞进无键单例**。`OkHttpClientUtil` 里 `verifyCaHttpsClient` 是静态单例，
  而 CA 是入参：第二张证书进来时 `if (x == null)` 直接跳过初始化、返回第一张证书建好的实例。
  这类 bug 不会抛异常，表现是"配了证书还是握手失败"，或者更糟——本该被拒的对端被放行。
  判据是"这个方法有没有参数参与构造"，有就必须以参数为键。
- **非 X509 / 空 null 元素不会在 `sslContext.init` 处报错，而是报一个完全无关的异常**，
  所以在交给 `SSLContext` 之前先校验 `TrustManager[]` 的形状（`requireSingleX509TrustManager`）。
- **Spring 7 的 Jackson 转换器改名了**：`MappingJackson2HttpMessageConverter` → `JacksonJsonHttpMessageConverter`。测试里按实现类写死会红在名字上，按"有 JSON 转换器"断言更稳。
- **`ResourceLoader.getResource(location)` 是"什么前缀都认"的**。它会把 `file:` 的绝对路径、`http:` 的远端地址
  一并接住，于是"根目录越界检查"和"SSRF 防护"两个都得在调用它之前做。只做 `normalize()+startsWith` 的
  `/resource/file` 是安全的，但只要旁边还有个把 location 直接透传的端点，整个牢笼就白建了。
- **裸流参数没有容器级大小限制**。multipart 有 `spring.servlet.multipart.max-request-size`，
  `InputStream` 参数什么都没有；`transferTo` 一下就是全量进堆。要么自己读固定长度，要么别暴露这种端点。
- **`ResponseStatusException` 在 standalone MockMvc 里能映射成状态码，但 `InputStream` 参数绑不进去**，
  所以"413 到底返回没返回"只能在真容器上断言（`EndpointSafetyIT`），单测直接调方法只够验异常类型。
