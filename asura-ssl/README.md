# asura-ssl

Spring Boot 的 HTTPS 示例：服务端挂自签证书，客户端用独立信任库校验，同一个进程还能再开一个明文端口。

## 1. 这个模块解决什么问题

- `server.ssl.*` 怎么配，`keystore.p12` 从哪来；
- 客户端怎么信任一张自签证书——**用信任库，而不是"信任所有证书"**；
- 一个进程同时监听 http 与 https 怎么写，而且端口要能关掉；
- 为什么"跳过证书校验"的写法在生产里等于没有 HTTPS。

## 2. 运行前提

仓库里已经带了 `keystore.p12`（服务端私钥 + 证书）与 `truststore.p12`（只有证书），
口令都是 `changeit`（Java 生态的通用演示口令，只为本地开箱即跑），可以直接跑：

```bash
mvn -pl asura-ssl -am clean package -DskipTests=true
java -jar asura-ssl/target/asura-ssl-1.6.10-SNAPSHOT.jar
```

要重新生成（证书 10 年有效，`CN=localhost`，SAN 含 `localhost` 与 `127.0.0.1`）：

```bash
cd asura-ssl/src/main/resources
keytool -genkeypair -alias asura-ssl -keyalg RSA -keysize 2048 -validity 3650 \
  -dname "CN=localhost,OU=asura,O=asura,L=Shanghai,ST=Shanghai,C=CN" \
  -ext "SAN=dns:localhost,ip:127.0.0.1" \
  -keystore keystore.p12 -storetype PKCS12 -storepass changeit -keypass changeit

keytool -exportcert -alias asura-ssl -keystore keystore.p12 -storepass changeit \
  -storetype PKCS12 -file asura-ssl.cer
keytool -importcert -alias asura-ssl -file asura-ssl.cer \
  -keystore truststore.p12 -storetype PKCS12 -storepass changeit -noprompt
```

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `https://localhost:8146/echo` | 返回 `hello ssl` |
| `GET` | `http://localhost:18080/echo` | 只有设置 `HTTP_PORT=18080` 时才存在 |

## 4. 类的分工

| 类 | 职责 |
| --- | --- |
| `configure/SslConfig` | 从 `truststore.p12` 建 `SSLContext`，只信任那一张证书 |
| `configure/HttpsClientRequestFactory` | 把 `SSLContext` 交给 `RestTemplate` 的底层 `HttpsURLConnection` |
| `configure/RestConfig` | 出站 `RestTemplate`，带连接/读取超时 |
| `configure/SslConfigure` | 额外挂一个明文 HTTP connector（端口可配、0 表示关闭），并把两个 connector 的 `redirectPort` 对齐到 HTTPS 端口 |

## 5. 关键实现说明

**"信任所有证书"是反面教材。** 原 `HttpsClientRequestFactory` 的 `TrustManager` 是个空实现：

```java
public void checkServerTrusted(X509Certificate[] certs, String authType) {
    // 什么都不做，任何证书都算通过
}
```

配上 `setHostnameVerifier` 只比较 `getPeerHost()`，等于把 HTTPS 退化成一坨"加密但不认证"的流量——
中间人随便签一张证书都能解密。现在改成加载真正的信任库，代价只是客户端多一个 `truststore.p12`。

**强制 `TLSv1` 会让握手直接失败。** 原实现每次建 socket 都 `setEnabledProtocols(new String[]{"TLSv1"})`，
而 JDK 从 8u292 起就把 `TLSv1` 放进了 `jdk.tls.disabledAlgorithms`。这段代码只有在"服务器也支持 TLSv1
且客户端没更新过 JDK"的环境里才偶尔能跑。已删除。

**`catch (Exception e) { e.printStackTrace(); }` 把错误变成了静默。** 原实现在 `prepareConnection` 里
包了一整层 try-catch，异常吞掉后连接还是照常发出，只是没配上 SSL 工厂。现在方法直接
`throws IOException`，配置错了就立刻报出来。

**keystore 与 truststore 必须分开。** keystore 里有私钥，只该留在服务端；客户端只需要对方的证书。
用同一个 p12 兼作两者在本地能跑，但等于把私钥分发给所有调用方。

**`server.ssl.*` 在自定义 `ServletWebServerFactory` 上仍然生效。** `SslConfigure` 自己 `new` 了
`TomcatServletWebServerFactory`，但 Boot 的 `WebServerFactoryCustomizerBeanPostProcessor` 会拦截
所有 `ServletWebServerFactory` bean 并应用 `server.*` 配置，所以不用手工重设证书路径。

**HTTP 端口写死 8080 会撞车。** 原实现无条件 `connector.setPort(8080)`，而 8080 是 `asura-admin` 的端口，
两个模块不能同时起，也没办法只跑 HTTPS。现在由 `asura.ssl.http-port` 控制，默认 `0` 不挂 connector。

**两个 connector 的 `redirectPort` 都必须指向真正的 HTTPS 端口。** Tomcat 的 `Connector` 默认
`redirectPort = 443`，而 Boot 只负责把 `server.ssl.*` 应用上去，从不改这个值。于是 HTTPS 跑在 8146 时，
一旦应用里出现"必须走安全通道"的约束（Spring Security 的 `requiresSecure()`、web.xml 的
`transport-guarantee=CONFIDENTIAL`），Tomcat 会把明文请求重定向到 `https://host:443`——那里没有监听，
浏览器只显示"拒绝连接"，从日志里完全看不出是端口没对齐。现在主 connector 走
`addConnectorCustomizers(c -> c.setRedirectPort(server.port))`，附加的明文 connector 在创建时自己设一次
（它是直接塞进 Tomcat service 的，不保证经过 factory 的 customizer）。`server.port` 为 `0`
（随机端口）时不设，保留 Tomcat 默认值——把 0 写进 `redirectPort` 只会换来一个更怪的失败。

**出站 RestTemplate 必须带超时。** `SimpleClientHttpRequestFactory` 的两个超时默认都是 0，
在 `HttpURLConnection` 里就是"无限等"：对端接受了 TCP 连接却不回响应（负载高、被墙、忘配 keep-alive），
调用线程会一直挂在那儿，线程池占满之后整个应用一起不可用。这个模块就是教人怎么调 HTTPS 的，
抄走的第一件事就是发请求，所以默认值按 `asura.ssl.connect-timeout=3s` / `read-timeout=10s` 给上。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8146` | HTTPS 端口，原 8443 |
| `server.ssl.key-store` | `classpath:keystore.p12` | |
| `server.ssl.key-store-password` | `${SSL_KEYSTORE_PASSWORD:changeit}` | 原为明文 `123456` |
| `server.ssl.key-alias` | `asura-ssl` | 原为 `tomcat` |
| `asura.ssl.trust-store` | `classpath:truststore.p12` | 客户端信任库 |
| `asura.ssl.trust-store-password` | `${SSL_TRUSTSTORE_PASSWORD:changeit}` | |
| `asura.ssl.trust-store-type` | `${SSL_TRUSTSTORE_TYPE:PKCS12}` | 原为硬编码 `PKCS12`，换 JKS 信任库会在启动期报 not found |
| `asura.ssl.http-port` | `${HTTP_PORT:0}` | 0 表示不挂明文 connector |
| `asura.ssl.connect-timeout` | `${SSL_CONNECT_TIMEOUT:3s}` | 出站连接超时；`SimpleClientHttpRequestFactory` 默认 0 = 无限等 |
| `asura.ssl.read-timeout` | `${SSL_READ_TIMEOUT:10s}` | 出站读取超时，同上 |

## 7. 测试

```bash
mvn -B -o -pl asura-ssl -Dtest='!*IT' verify -Pcoverage   # 17 条纯单元 + 覆盖率
mvn -B -o -pl asura-ssl -Dtest='*IT' test                  # 4 条集成，真起 Tomcat 做 TLS 握手
```

17 条单元 + 4 条集成，单测行覆盖 **42/42 = 100%**（分支 8/8、方法 13/13、类 5/5）：

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `configure/SslConfigureTest` | 4 | 纯单元 | `http-port=0` 不挂 connector、配置了端口时挂一个且端口/scheme/redirectPort 正确、主 connector 的 redirectPort 被 customizer 从 443 改成 HTTPS 端口、`server.port=0` 时不碰 redirectPort |
| `configure/SslConfigTest` | 5 | 纯单元 | 用 `truststore.p12` 造出 TLS 上下文、启用的协议里没有 TLSv1/SSLv3；口令错、信任库缺失、信任库格式写成都必须抛异常；`type=JKS` 时也能读到同一张证书（JDK 9 起 JKS 实现是 DualFormat，见第 11 节） |
| `configure/HttpsClientRequestFactoryTest` | 2 | 纯单元 | HTTPS 连接装上传进来的 socket factory 且 HostnameVerifier 保持默认；明文连接原样走父类（分支两条都踩到） |
| `configure/RestConfigTest` | 2 | 纯单元 | `RestTemplate` 用的是 `HttpsClientRequestFactory` 且持有注入的 `SSLContext`；**读超时真的生效**——真起一个只 `accept` 不回包的 server，1 秒超时的请求必须抛 `ResourceAccessException`（根因 `SocketTimeoutException`）且在 5 秒内返回 |
| `AsuraSslApplicationTest` | 3 | 纯单元 | 启动类同时是控制器、`/echo` 返回明文、`main` 原样委托 |
| `HttpsEchoIT` | 2 | 集成 | 用信任库访问自签 HTTPS 返回 200；JDK 默认信任库握手必须失败 |
| `ConnectorRedirectIT` | 2 | 集成 | 两个 connector 的 `redirectPort` 都等于真正的 HTTPS 端口；两个端口都能走到同一个 `/echo` |

第二条集成测试是**反向断言**：它证明"证书校验没有被关掉"。只有正向的 200 是不够的——
原实现那种"信任一切"的写法同样能拿到 200。

单元测试守的是**同一类回退**：`SslConfigTest` 断言口令错误时炸掉（而不是返回一个空上下文），
`RestConfigTest` 断言 `RestTemplate` 内部那个 `SSLContext` 就是注入的那个（默认 `RestTemplate`
也能发 HTTPS，只断言"bean 不是 null"根本发现不了回退）。

`ConnectorRedirectIT` 的端口不是写死的：两个端口各自用 `ServerSocket(0)` 现取空闲端口，
再用 `@DynamicPropertySource` 在上下文创建前注入 `server.port` 与 `asura.ssl.http-port`。
不能留 `server.port=0`——那样 `SslConfigure` 从配置里读到的 HTTPS 端口是 0，`redirectPort` 也就没法对齐，
测试会变成"断言 443 恰好等于 443"的自证。

## 8. 踩过的坑

- **`@SpringBootTest` 默认 `webEnvironment = MOCK`，不起服务器。** 原测试在这个环境下请求
  `https://localhost:8443/echo`，结果只能是 `Connection refused`。测 HTTPS 必须
  `webEnvironment = RANDOM_PORT`，并用 `@LocalServerPort` 拿到随机端口。
- **`keytool -delete` 之后再 `-genkeypair` 同一文件容易把库写坏**（`Integrity check failed`）。
  重建证书库时直接删文件重来，别在旧文件上反复增删。
- **证书的 `CN` 不等于主机名会导致握手失败。** 原来那张证书是 `CN=rock`、没有 SAN，用 `localhost`
  访问必然 hostname 校验不过；要么访问 `https://rock:8443`，要么重签一张带 SAN 的证书。
- **`curl -k` 能通过不代表配置正确。** 它跳过校验，任何证书都行；验证信任链要用
  `curl --cacert <导出的 PEM>`，退出码 60 才是"默认信任库不认这张证书"的正常表现。
- **明文请求打到 HTTPS 端口返回 400**，不是 404 也不是连接失败：TLS 握手在 HTTP 解析之前就失败了，
  Tomcat 会回一个 `Bad Request, This is not a SSL socket`。看到 400 不要以为路由配错了。
- **`Connector` 的 `redirectPort` 默认是 443，Boot 不会改。** 见第 5 节。这条在只跑 HTTPS（且端口就是 443）
  的环境里永远显现不出来，一旦换成 8146 就成了"重定向到一个没人监听的端口"。
- **附加 connector 不保证经过 `TomcatServletWebServerFactory` 的 connector customizer。** 主 connector 是
  factory 自己创建的，customizer 一定生效；用 `addAdditionalConnectors` 塞进去的不会。所以
  `httpConnector()` 里要把 `redirectPort` 再设一次，两边都设才是对齐的。
- **`server.port=0` 时不要把 `redirectPort` 设成 0。** Spring 的随机端口是在 `getWebServer()` 里才分配的，
  配置注入阶段拿到的还是 0，写进 `redirectPort` 只会换来一个更奇怪的失败（或被 Tomcat 忽略）。
  这种情况下保留默认值，并在测试里用 `@DynamicPropertySource` 给一个真实端口来验证对齐。
- **Spring 7 的 `SimpleClientHttpRequestFactory` 没有超时 getter。** 想断言"超时设上了"只能从行为上验：
  起一个 `ServerSocket` 接住连接就不说话，请求必须在配置的时间内抛 `SocketTimeoutException`。
  断言 `getConnectTimeout()` 的办法在 Spring 6/7 之间反复变过，别依赖。
- **别指望"用 JKS 去读 PKCS12 文件"能报错。** JDK 9 起 `KeyStore.getInstance("JKS")` 拿到的是
  `DualFormatJKS`，它同时认 JKS 与 PKCS12 两种编码，读 PKCS12 文件照样成功。所以"信任库格式配错"只有
  写成真正不存在的名字（如 `BOGUS`）才会抛 `KeyStoreException`——写测试时先按这个事实设计断言，
  不然会得到一条永远红的用例。
- **信任库格式原先硬编码 `PKCS12`。** 用户换 JKS 信任库会在启动期报 "not found"，看起来像文件损坏。
  现在由 `asura.ssl.trust-store-type` 控制，与 keystore 侧的 `server.ssl.key-store-type` 对齐。
- **Boot 4 的 logback 不注册 `%pid`。** 原 `application.properties` 里自定义了
  `logging.pattern.console` 并带 `%clr`/`%pid`/`%wEx`，启动就会报
  "no conversion supplier registered for conversion word [pid]"。已删除，用 Boot 默认 pattern。