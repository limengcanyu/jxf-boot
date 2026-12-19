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
java -jar asura-ssl/target/asura-ssl-1.4.0-SNAPSHOT.jar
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
| `configure/RestConfig` | 出站 `RestTemplate` |
| `configure/SslConfigure` | 额外挂一个明文 HTTP connector，端口可配、0 表示关闭 |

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

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8146` | HTTPS 端口，原 8443 |
| `server.ssl.key-store` | `classpath:keystore.p12` | |
| `server.ssl.key-store-password` | `${SSL_KEYSTORE_PASSWORD:changeit}` | 原为明文 `123456` |
| `server.ssl.key-alias` | `asura-ssl` | 原为 `tomcat` |
| `asura.ssl.trust-store` | `classpath:truststore.p12` | 客户端信任库 |
| `asura.ssl.trust-store-password` | `${SSL_TRUSTSTORE_PASSWORD:changeit}` | |
| `asura.ssl.http-port` | `${HTTP_PORT:0}` | 0 表示不挂明文 connector |

## 7. 测试

```bash
mvn -B -pl asura-ssl -am test                  # 11 条纯单元
mvn -B -pl asura-ssl -am -Dtest='*IT' test     # 2 条集成，真起 Tomcat 做 TLS 握手
```

11 条单元 + 2 条集成，单测行覆盖 **34/34 = 100%**（分支 4/4）：

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `configure/SslConfigureTest` | 2 | 纯单元 | `http-port=0` 不挂 connector、配置了端口时挂一个且端口/scheme 正确 |
| `configure/SslConfigTest` | 3 | 纯单元 | 用 `truststore.p12` 造出 TLS 上下文、启用的协议里没有 TLSv1/SSLv3；口令错、信任库缺失都必须抛 `IOException` |
| `configure/HttpsClientRequestFactoryTest` | 2 | 纯单元 | HTTPS 连接装上传进来的 socket factory 且 HostnameVerifier 保持默认；明文连接原样走父类（分支两条都踩到） |
| `configure/RestConfigTest` | 1 | 纯单元 | `RestTemplate` 用的是 `HttpsClientRequestFactory`，且它持有的正是注入进来的 `SSLContext` |
| `AsuraSslApplicationTest` | 3 | 纯单元 | 启动类同时是控制器、`/echo` 返回明文、`main` 原样委托 |
| `HttpsEchoIT` | 2 | 集成 | 用信任库访问自签 HTTPS 返回 200；JDK 默认信任库握手必须失败 |

第二条集成测试是**反向断言**：它证明"证书校验没有被关掉"。只有正向的 200 是不够的——
原实现那种"信任一切"的写法同样能拿到 200。

单元测试守的是**同一类回退**：`SslConfigTest` 断言口令错误时炸掉（而不是返回一个空上下文），
`RestConfigTest` 断言 `RestTemplate` 内部那个 `SSLContext` 就是注入的那个（默认 `RestTemplate`
也能发 HTTPS，只断言"bean 不是 null"根本发现不了回退）。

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
- **Boot 4 的 logback 不注册 `%pid`。** 原 `application.properties` 里自定义了
  `logging.pattern.console` 并带 `%clr`/`%pid`/`%wEx`，启动就会报
  "no conversion supplier registered for conversion word [pid]"。已删除，用 Boot 默认 pattern。