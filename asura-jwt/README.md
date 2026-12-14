# asura-jwt

JWT 签发与验签的工具库：HS256 对称签名、RS256 非对称签名各一套，claim 命名统一。

这个模块**不是**一个 Web 服务——没有 Controller。它带一个 `AsuraJwtApplication` 启动类，
作用只是"能跑起来、能被 Spring 上下文加载"，方便你在 IDE 里直接点运行。真正的用法是当依赖引：
`import org.asura.jwt.utils.JJwtHsUtils;`。

## 1. 这个模块解决什么问题

- 同一份 claim 结构，用两套签名方式签：HS256（一把密钥，签发方和验证方共享）和 RS256（私钥签、公钥验）；
- claim 名字统一成常量，避免一个模块写 `userId`、另一个写 `user_id`；
- 令牌签发与验签各只有两三个方法，不引 Security 过滤器链——需要"接口级鉴权"请看 `asura-security`。

## 2. 类与约定

| 类 | 职责 |
| --- | --- |
| `constant/JwtConst` | `SECRET_KEY`、`JWT_TTL`、`ISSUER`、`TOKEN_EXPIRE_TIME` 等常量 |
| `constant/TokenConst` | claim 名：`tenant_id` / `company_id` / `user_id` / `login_uuid` |
| `entity/TokenEntity` | 与上面四个 claim 一一对应的载体（Lombok `@Data @Builder`） |
| `utils/JJwtHsUtils` | HS256：`creatJWS(Claims)`、`creatJWS(TokenEntity)`、`readJWS(String)` |
| `utils/JJwtRsaUtils` | RS256：`genRsaKey()`、`getRSAPublicKey/getRSAPrivateKey`、`creatJWS(priKey, entity)`、`readJWS(pubKey, jws)` |
| `utils/JwtUtils` | 老式 jjwt 写法（`createJWT` / `parseJWT`），保留作对照，密钥派生已改为复用 `JJwtHsUtils` |

`JJwtHsUtils` 与 `JJwtRsaUtils` 是新写法（jjwt 0.13 的 `Jwts.SIG.HS256` / `verifyWith(...)`），
`JwtUtils` 是旧写法（`SignatureAlgorithm.HS256` + `signWith(key, alg)`）。两种都能跑，新代码用前两个。

## 3. 关键实现说明（也是四个坑）

1. **密钥不要 Base64 解码**。`Keys.hmacShaKeyFor(SECRET_KEY.getBytes(UTF_8))` 直接吃 UTF-8 字节；
   用 `Decoders.BASE64` 解一个普通字符串，长度不满足分组要求时会抛 `IllegalArgumentException`。
   HS256 要求密钥至少 32 字节，`JwtConst.SECRET_KEY` 的长度刚好够——改成短字符串就会启动即炸。
2. **`setClaims` 必须在标准声明之前**。jjwt 的 builder 是覆盖语义：先 `setSubject` 再 `setClaims`，
   `sub` 会被整块替换掉。`JwtUtils.createJWT` 里那行注释讲的就是这件事。
3. **解析失败不吞异常**。`readJWS` 直接抛 `JwtException`（签名不合法、过期、格式错），
   由调用方决定返回 401 还是 400。返回 `null` 会让调用方漏判，最终变成 NPE 或"匿名用户"。
4. **RSA 私钥目前写死在 `JJwtRsaUtils` 常量里**。这是 4096 位示例密钥，只为让测试能自洽。
   生产必须从配置中心或 KMS 取——把它当模板抄，别把写死密钥一起抄走。

另外 `JwtConst.JWT_ID` 是 `UUID.randomUUID()` 在类初始化时算一次，同一进程内恒定、重启就变。
它只是个示例 jti，不要拿它当分布式唯一 ID（那用 `asura-bom` 里的 cosid）。

## 4. 运行与测试

端口 **8189**（`application-dev.properties`，`SERVER_PORT` 可覆盖），`application.properties`
默认激活 dev。没有接口，起来只证明上下文能加载：

```bash
mvn -pl asura-jwt -am install -DskipTests
java -jar asura-jwt/target/asura-jwt-1.3.0-SNAPSHOT.jar
```

### 4.1 纯单元测试（40 条，秒级，不起容器）

```bash
mvn -pl asura-jwt -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
mvn -pl asura-jwt -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify -Pcoverage -o
```

行覆盖 **92/94 = 97.87%**（分支 2/2）。未覆盖的 2 行是 `JJwtRsaUtils:36-37`——`genRsaKey()`
里 `KeyPairGenerator.getInstance("RSA")` 的 `NoSuchAlgorithmException` 分支，JDK 一定提供 RSA 实现，
写出来也只能靠 mock 静态方法骗过去，属于"永远走不到"的防御代码，不测。

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `JJwtHsUtilsTest` | 6 | `TokenEntity` / `Claims` 往返、篡改抛异常、过期抛 `ExpiredJwtException`、换密钥签的令牌被 `SignatureException` 拒、RS256 令牌送到 HS256 解析器被拒 |
| `JJwtHsTest` | 4 | JJWT 原生 HS256：签发后能读 header、篡改失败、换密钥失败、过期抛异常 |
| `JJwtRsaUtilsTest` | 2 | base64 私钥签发 + 公钥验签后四个字段一致、篡改抛异常 |
| `JJwtRsaUtilsKeyMaterialTest` | 7 | 非法公钥/私钥时 `getRSAXxxKey` 返回 null 且下游 `readJWS`/`creatJWS` 抛 `IllegalArgumentException`、合法密钥解析出同模数的公私钥、`genRsaKey()` 能生成 4096 位密钥对 |
| `JJwtRsaTest` | 2 | 现生成的密钥对做私签公验、篡改后验签失败 |
| `JwtUtilsTest` | 6 | 旧写法往返、过期抛异常、负 ttl 不写 `exp`、ttl=0 即签即过期、密钥派生与 `JJwtHsUtils` 一致（交叉验证） |
| `JwtConstTest` | 4 | 静态初始化生成合法 UUID 作 jti、`SECRET_KEY` 与 `JWT_SECRET` 同串且 ≥32 字节、时间常量是毫秒且刷新令牌更长寿、私有构造器不可实例化 |
| `TokenConstTest` | 2 | 五个 claim 名字面量、类可实例化 |
| `TokenEntityTest` | 4 | builder 全字段、无参构造 + setter、`equals/hashCode/toString`、空实例字段为 null |
| `AsuraJwtApplicationTest` | 3 | 带 `@SpringBootApplication`、构造器无副作用、`main` 把主类与 args 原样传给 `SpringApplication.run` |

### 4.2 集成测试（2 条，不启容器）

```bash
mvn -pl asura-jwt -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
```

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `AsuraJwtContextIT` | 2 | `@SpringBootTest(RANDOM_PORT)` 用真实 `application.properties` 启动，断言应用名与激活的 dev profile；启动后 HS256 令牌往返可用 |

模块没有任何外部依赖（无数据库、无 MQ、无 Redis），所以**不需要 Testcontainers**，跑完也不会有
`label=org.testcontainers=true` 的容器残留。

### 4.3 补测时踩到的三个点

1. **常量类的静态初始化容易被 JaCoCo 漏算**：`JwtConst` 里全是 `static final` 字面量，引用处被 javac
   内联，测试"读过 `SECRET_KEY`"并不会触发类初始化。要覆盖静态初始化块，必须碰一下非编译期常量
   （`JWT_ID`）；`jjwt` 相关的初始化错误全靠这行才测得出来。
2. **ttl=0 的令牌永远解析不过**：`createJWT(id, issuer, subject, 0)` 会把 `exp` 写成等于 `iat`，
   解析时直接 `ExpiredJwtException`。要核对 claims 只能从异常对象里 `getClaims()` 取，别指望正常返回。
3. **`getRSAPublicKey/getRSAPrivateKey` 吞异常返回 null**：传入"合法 Base64 但不是 RSA 密钥"
   的字符串，方法本身不抛；必须再断言下游 `readJWS`/`creatJWS` 抛 `IllegalArgumentException`，
   否则就等于在测一个"静默放行"的实现。

## 5. 与别的模块的边界

- 只做"签令牌 / 验令牌"，不做"拦截请求"。要做后者：`asura-security`（Security 过滤器链 + 示例账号）。
- 依赖 `asura-webmvc-deps` 只是为了让启动类带一个 Web 容器——工具类本身不依赖 Servlet API，
  想把它当纯库引的模块可以排除这条依赖。