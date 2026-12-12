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
java -jar asura-jwt/target/asura-jwt-1.0.0-SNAPSHOT.jar
```

测试 5 个类 14 条，全部是纯单元，秒级：

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `JJwtHsUtilsTest` | 4 | `TokenEntity` 往返四个业务字段、`Claims` 往返、篡改抛 `JwtException`、过期抛 `ExpiredJwtException` |
| `JJwtHsTest` | 4 | 签发后验签并能读 header、篡改失败、换一把密钥验签失败、过期抛异常 |
| `JJwtRsaUtilsTest` | 2 | base64 私钥签发 + 公钥验签后四个字段一致、篡改抛异常 |
| `JJwtRsaTest` | 2 | 现生成的密钥对做私签公验、篡改后验签失败 |
| `JwtUtilsTest` | 2 | 旧写法 `createJWT` / `parseJWT` 往返（含自定义声明）、过期抛异常 |

```bash
mvn -pl asura-jwt test
```

## 5. 与别的模块的边界

- 只做"签令牌 / 验令牌"，不做"拦截请求"。要做后者：`asura-security`（Security 过滤器链 + 示例账号）。
- 依赖 `asura-webmvc-deps` 只是为了让启动类带一个 Web 容器——工具类本身不依赖 Servlet API，
  想把它当纯库引的模块可以排除这条依赖。