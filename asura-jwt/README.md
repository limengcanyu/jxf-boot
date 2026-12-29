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
| `utils/JJwtHsUtils` | HS256：`creatJWS(Claims[, ttl])`、`creatJWS(TokenEntity[, ttl[, secret]])`、`readJWS(String[, secret])`、`getSecretKey([secret])`（签发写 `iss`、验签校验 `iss`；带 `secret` 的重载供生产注入密钥） |
| `utils/JJwtRsaUtils` | RS256：`genRsaKey([keySize])` 返回公私钥、`getRSAPublicKey/getRSAPrivateKey`、`creatJWS(priKey, entity[, ttl])`、`readJWS(pubKey, jws)` |
| `utils/JwtUtils` | 老式 jjwt 写法（`createJWT` / `parseJWT`），保留作对照，密钥派生已改为复用 `JJwtHsUtils` |
| `exception/JwtKeyException` | 密钥材料不可用（空、Base64 非法、不是 RSA 密钥），继承 `IllegalStateException` 而非 `JwtException` |

`JJwtHsUtils` 与 `JJwtRsaUtils` 是新写法（jjwt 0.13 的 `Jwts.SIG.HS256` / `verifyWith(...)`），
`JwtUtils` 是旧写法（`SignatureAlgorithm.HS256` + `signWith(key, alg)`）。两种都能跑，新代码用前两个。

## 3. 关键实现说明（也是九个坑）

1. **密钥不要 Base64 解码**。`Keys.hmacShaKeyFor(SECRET_KEY.getBytes(UTF_8))` 直接吃 UTF-8 字节；
   用 `Decoders.BASE64` 解一个普通字符串，长度不满足分组要求时会抛 `IllegalArgumentException`。
   HS256 要求密钥至少 32 字节，`JwtConst.SECRET_KEY` 的长度刚好够——改成短字符串就会启动即炸。
2. **`setClaims` 必须在标准声明之前**。jjwt 的 builder 是覆盖语义：先 `setSubject` 再 `setClaims`，
   `sub` 会被整块替换掉。`JwtUtils.createJWT` 里那行注释讲的就是这件事。
3. **解析失败不吞异常**。`readJWS` 直接抛 `JwtException`（签名不合法、过期、格式错），
   由调用方决定返回 401 还是 400。返回 `null` 会让调用方漏判，最终变成 NPE 或"匿名用户"。
4. **不要在源码里放私钥，也不要给 `SecureRandom` 传固定种子**。早先 `JJwtRsaUtils` 里写死过一份 4096 位示例私钥，
   `genRsaKey()` 还拿 `SECRET_KEY` 当随机种子——在 SHA1PRNG 这类实现上，同一种子必然产出同一对密钥，
   于是"代码公开"等于"签发权公开"。现在私钥常量已删除，`genRsaKey()` 用系统熵池生成并把公私钥<b>返回</b>
   （以前只打 debug 日志，等于拿不到）；密钥从配置中心或 KMS 取。
5. **不写 `exp` 的令牌等于长期凭证**。早先 `creatJWS(TokenEntity)` 只放四个业务 claim，既无 `iat` 也无 `exp`，
   而 `JwtConst.JWT_TTL` 在模块里无人引用——常量是摆设、令牌永不过期。现在默认按 `JWT_TTL` 写 `iat/exp`，
   要永不过期必须显式调 `creatJWS(entity, null)`。
   **同一个坑在 `creatJWS(Claims)` 上又躺了一轮**：这个重载当时只补 `iss` 和签名，既不写 `iat` 也不写 `exp`，
   于是同一个类的两条签发路径行为相反——用 `TokenEntity` 签的是 1 小时，用 `Claims` 签的是永不过期。
   而它一条测试都没有，全靠读代码才发现。现在两个重载一致：没有 `exp` 就按默认 TTL 补，调用方自带的
   `iat/exp` 原样保留（`creatJWS(claims, null)` 才表示"这一张不要 `exp`"）。
6. **密钥坏了和令牌坏了不是一回事**。`getRSAPublicKey/getRSAPrivateKey` 以前吞掉异常返回 `null`，
   调用方一路传到 jjwt 才炸出 "Key may not be null"；鉴权过滤器很容易把它当成"令牌无效"，
   于是公钥配错变成了所有人静默匿名。现在抛 `JwtKeyException`（`IllegalStateException` 子类）：
   令牌非法仍是 `JwtException` → 401，密钥不可用是 `JwtKeyException` → 500 + 告警。

7. **为 null 的业务 claim 会从令牌里消失，不会报错**。`claim(name, null)` 在 jjwt 里是"删掉这个 claim"，
   不是"写一个 null 进去"。所以 `TokenEntity.builder().build()` 签出来的令牌只有 `iat/exp` 两个声明：
   验签通过、`get("user_id")` 返回 null，下游一路 `userId = null` 才可能炸在业务里。
   现在签发入口用 `TokenEntity#requireUserId()` 拦住唯一必须的 `userId`；`tenantId/companyId/loginUUID`
   允许为空（多租户边界缺失是业务选择），但为 null 时同样不会出现在令牌里，读回来是 null。
8. **`ttl <= 0` 签出来的是一张当场过期的令牌**。`now.plus(负值)` 得到的 `exp` 在过去，
   `now.plus(Duration.ZERO)` 得到的 `exp == iat`——签发不报错、落库不报错，只有之后每次解析
   都抛 `ExpiredJwtException`。这多半是单位写错（想写 15 分钟却给了 `Duration.ofMillis(15)`）。
   现在 `TokenTtl.requireValid` 统一把关：`ttl` 必须 ≥ 1 秒，只有显式传 `null` 才表示永不过期。
   还要知道 JWT 的 `exp` 是<b>秒级</b>的 NumericDate：1 秒有效期的令牌实际只能活 0~1 秒，
   别把它当成"至少一秒"的承诺。
9. **签发时写 issuer、解析时却不校验，等于没写**。`JwtUtils.parseJWT(String)` 只看签名：
   多服务共用同一个 `SECRET_KEY` 时，别的服务（或拿到密钥的人）签的令牌一样能过。
   现在提供 `parseJWT(jwt, expectedIssuer)`（内部 `requireIssuer`），`expectedIssuer` 为空直接拒绝，
   免得被当成"跳过校验"用。
   **这条曾经只做在旧写法上**：`JJwtHsUtils` / `JJwtRsaUtils` 签出来的令牌压根没有 `iss`，
   于是 README 推荐的 `parseJWT(jwt, JwtConst.ISSUER)` 对它们必然抛 `MissingClaimException`
   ——模块自己签的令牌走不通模块自己推荐的验证路径。现在两个新工具签发时统一写 `iss = JwtConst.ISSUER`
   （`creatJWS(Claims)` 会覆盖调用方自带的 `iss`），`readJWS` 同步 `requireIssuer`：
   同一把密钥、`iss` 不同的令牌一律拒。要接受外部签发人，用 `parseJWT(jwt, issuer)` 显式给出期望值。同理，早先 `JwtUtils` 硬编码了 `uid=123456 / user_name=admin / nick_name`
   三条示例 claim——<b>每一个</b>用它签出来的令牌都声称自己是 admin，接进真实系统后按 `user_name`
   判权限的地方会对所有令牌放行；这三条已删除，业务声明由调用方给。

10. **HS256 的密钥不能只放在源码里**。`JwtConst.SECRET_KEY` 是模块的示例密钥，写在源码中，
    任何拿到代码的人都能签出一样的令牌——这与坑 4 批评的"私钥进源码"是同一类问题，只是当时只修了 RSA 侧。
    现在所有签发/验签方法都有带 `secret` 参数的重载（`getSecretKey(String)` / `creatJWS(entity, ttl, secret)` /
    `readJWS(token, secret)`），生产从配置中心或环境变量注入；无参重载保留示例与测试用途。
    密钥按 UTF-8 取字节，不足 32 字节在签发前就抛 `IllegalArgumentException`，
    不要等到 jjwt 抛 `WeakKeyException` 才去猜是不是配置填短了。

另外 `JwtConst.JWT_ID` 是 `UUID.randomUUID()` 在类初始化时算一次，同一进程内恒定、重启就变。
它只是个示例 jti，不要拿它当分布式唯一 ID（那用 `asura-bom` 里的 cosid）。

## 4. 运行与测试

端口 **8189**（`application-dev.properties`，`SERVER_PORT` 可覆盖），`application.properties`
默认激活 dev。没有接口，起来只证明上下文能加载：

```bash
mvn -pl asura-jwt -am install -DskipTests
java -jar asura-jwt/target/asura-jwt-1.6.10-SNAPSHOT.jar
```

### 4.1 纯单元测试 86 条（秒级，不起容器）

```bash
mvn -pl asura-jwt -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
mvn -pl asura-jwt -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify -Pcoverage -o
```

行覆盖 **146/146 = 100%**（分支 44/44 = 100%、方法 35/35、类 9/9、指令 553/553）。
PIT 变异 **53/53 = 100%**（无等价变异），已进 `scripts/mutation-check.sh` 白名单。

最后 2 行是 `JJwtRsaUtils.generateKeyPair` 里 `NoSuchAlgorithmException` 的 catch——JDK 一定带 RSA 实现，
这条分支真机上走不到；它是 checked 异常，不写 catch 编译不过。原本 README 把它记成"只能靠 mock 静态方法硬造"，
现在照 `asura-http-client` 的做法抽了一道缝：把 `KeyPairGenerator.getInstance("RSA")` 提成包内可见的
`newRsaKeyPairGenerator()`，测试用 `mockStatic(JJwtRsaUtils.class, CALLS_REAL_METHODS)` 让它抛异常，
断言包成 `IllegalStateException("RSA 密钥生成失败")` 且原始异常留成 cause。正常路径零改动。

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `JJwtHsUtilsTest` | 28 | `TokenEntity` / `Claims` 往返、篡改抛异常、过期抛 `ExpiredJwtException`、换密钥签的令牌被 `SignatureException` 拒、RS256 令牌送到 HS256 解析器被拒、**签发带 `iss` 且旧写法 `parseJWT(jwt, issuer)` 能验**、**异 issuer / 缺 issuer 一律拒**、`creatJWS(Claims)` 覆盖调用方 `iss`、**默认补 `iat/exp` 且保留调用方自带值**、**`ttl=null` 不补 `exp`**、**自定义密钥与内置密钥互不认**、**密钥不足 32 字节在签发前拒绝**、**恰好 32 字节合法 / 31 字节拒 / 16 个汉字＝48 字节放行** |
| `JJwtHsTest` | 4 | JJWT 原生 HS256：签发后能读 header、篡改失败、换密钥失败、过期抛异常 |
| `JJwtRsaUtilsTest` | 9 | base64 私钥签发 + 公钥验签后四个字段一致、篡改抛异常、默认带 iat/exp、显式 null ttl 不写 exp、已过期令牌抛 `ExpiredJwtException`、**签发带 `iss`**、**签名正确但 `iss` 不对也要拒** |
| `JJwtRsaUtilsKeyMaterialTest` | 12 | 非法/空/EC 公钥私钥一律抛 `JwtKeyException` 且消息不含密钥本体、下游 `readJWS`/`creatJWS` 同样抛 `JwtKeyException`、合法密钥解析出同模数公私钥、`genRsaKey(2048)` 可用、两次生成密钥不同、`genRsaKey()` 默认 4096 位、低于 2048 位直接拒绝 |
| `JJwtRsaTest` | 2 | 现生成的密钥对做私签公验、篡改后验签失败 |
| `JwtUtilsTest` | 11 | 旧写法往返、过期抛异常、负 ttl 不写 `exp`、ttl=0 即签即过期、密钥派生与 `JJwtHsUtils` 一致（交叉验证）、**签发时 `issuer` 为空直接拒绝** |
| `JwtConstTest` | 4 | 静态初始化生成合法 UUID 作 jti、`SECRET_KEY` 与 `JWT_SECRET` 同串且 ≥32 字节、时间常量是毫秒且刷新令牌更长寿、私有构造器不可实例化 |
| `TokenConstTest` | 2 | 五个 claim 名字面量、类可实例化 |
| `TokenEntityTest` | 6 | builder 全字段、无参构造 + setter、`equals/hashCode/toString`、空实例字段为 null、**`requireUserId` 返回自身且拦 null/空白** |
| `TokenTtlTest` | 4 | 合法有效期原样透传（`isSameAs`）、`null`＝永不过期、1 秒闭区间下界 / 999ms 拒、0 与负数拒 |
| `AsuraJwtApplicationTest` | 3 | 带 `@SpringBootApplication`、构造器无副作用、`main` 把主类与 args 原样传给 `SpringApplication.run` |
| `JJwtRsaUtilsFailoverTest` | 1 | `newRsaKeyPairGenerator()` 抛 `NoSuchAlgorithmException` 时包成 `IllegalStateException`、文案「RSA 密钥生成失败」、cause 是原异常 |

### 4.2 集成测试 2 条（不启容器）

```bash
mvn -pl asura-jwt -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
```

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `AsuraJwtContextIT` | 2 | `@SpringBootTest(RANDOM_PORT)` 用真实 `application.properties` 启动，断言应用名与激活的 dev profile；启动后 HS256 令牌往返可用 |

模块没有任何外部依赖（无数据库、无 MQ、无 Redis），所以**不需要 Testcontainers**，跑完也不会有
`label=org.testcontainers=true` 的容器残留。

### 4.3 补测时踩到的四个点

1. **常量类的静态初始化容易被 JaCoCo 漏算**：`JwtConst` 里全是 `static final` 字面量，引用处被 javac
   内联，测试"读过 `SECRET_KEY`"并不会触发类初始化。要覆盖静态初始化块，必须碰一下非编译期常量
   （`JWT_ID`）；`jjwt` 相关的初始化错误全靠这行才测得出来。
2. **ttl=0 的令牌永远解析不过**：`createJWT(id, issuer, subject, 0)` 会把 `exp` 写成等于 `iat`，
   解析时直接 `ExpiredJwtException`。要核对 claims 只能从异常对象里 `getClaims()` 取，别指望正常返回。
3. **JWT 的 `exp` 是秒级 NumericDate，不是毫秒**：`Date` 序列化时被截断到整秒，
   所以 `ttl=1s` 的令牌实际寿命是 0~1 秒（取决于签发瞬间的毫秒数）。探针里签完立刻读，
   就撞上过 `ExpiredJwtException: expired 188 milliseconds ago`。断言"1 秒 ttl 能签发"可以，
   断言"1 秒后还能用"就是自找不稳定——要验证有效期，用 30 秒这种量级。
4. **密钥不可用要断言"类型"而不只是"抛了异常"**：传入"合法 Base64 但不是 RSA 密钥"的串，
   以前方法静默返回 null、下游抛 `IllegalArgumentException`；现在统一抛 `JwtKeyException`。
   测试要钉住两点——异常类型是 `JwtKeyException`（不是 `JwtException`），且消息里<b>不含</b>密钥原文。

## 5. 与别的模块的边界

- 只做"签令牌 / 验令牌"，不做"拦截请求"。要做后者：`asura-security`（Security 过滤器链 + 示例账号）。
- 依赖 `asura-webmvc-deps` 只是为了让启动类带一个 Web 容器——工具类本身不依赖 Servlet API，
  想把它当纯库引的模块可以排除这条依赖。