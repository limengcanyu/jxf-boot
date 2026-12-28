# asura-custom-starter

一个**可复用 starter 的完整骨架**，业务逻辑故意做小（HMAC 签名 + 同源校验），
把篇幅留给 starter 真正容易写错的地方：自动配置怎么注册、配置怎么绑定和校验、
开关怎么设计、条件装配怎么写、元数据怎么生成、依赖边界怎么划。

## 1. 演示什么

| 关注点 | 这里的做法 | 反例（改造前） |
| --- | --- | --- |
| 自动配置注册 | `@AutoConfiguration` + `META-INF/spring/...AutoConfiguration.imports` | `@Configuration` 裸类，靠组件扫描 |
| 配置绑定 | `record AcmeProperties` + `@DefaultValue` | Lombok `@Data` 可变 POJO |
| 配置校验 | 紧凑构造器里校验，抛带属性名的 `IllegalArgumentException` | 无校验，非法值到运行期才炸 |
| 能力开关 | `acme.enabled`，加在 `@Bean` 方法上 | 无开关，想关只能改代码 |
| 允许覆盖 | `@ConditionalOnMissingBean` | 直接注册，使用方无法替换 |
| 依赖边界 | 只依赖 `spring-boot-autoconfigure` | 依赖 `asura-webmvc-deps`（把整个 Servlet 栈塞给使用者） |
| 配置元数据 | 两个 annotation processor + `additional-spring-configuration-metadata.json` | 无 |
| 能力本身 | `sign(payload)` 返回确定的 HMAC-SHA256 十六进制 | `print()` 返回 `this.toString()` |

## 2. 目录结构

```
src/main/java/org/asura/custom/starter/
├── autoconfigure/
│   ├── AcmeAutoConfiguration.java   # @AutoConfiguration + 条件装配
│   └── AcmeProperties.java          # record + @DefaultValue + 构造校验
└── service/
    └── AcmeService.java             # 无状态能力：sign / locationAllowed / describe
src/main/resources/META-INF/
├── spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
└── additional-spring-configuration-metadata.json
```

## 3. 被使用方引入

```xml
<dependency>
    <groupId>org.asura.custom.starter</groupId>
    <artifactId>asura-custom-starter</artifactId>
    <version>${project.version}</version>
</dependency>
```

```yaml
acme:
  enabled: true
  base-url: https://acme.example.com
  api-key: ${ACME_API_KEY}     # 生产从环境变量/密钥管理注入，不要写进仓库
  check-location: true
  login-timeout: 2s
```

不配 `acme.enabled` 也能用（`matchIfMissing = true`）。

## 4. 能力与配置

`AcmeService`：

| 方法 | 语义 |
| --- | --- |
| `sign(String payload)` | HMAC-SHA256，返回小写 hex；`api-key` 未配置时抛 `IllegalStateException` |
| `locationAllowed(String host)` | `check-location=false` 一律放行；`true` 时只放行同源与子域（大小写不敏感） |
| `describe()` | 只读摘要，说明 apiKey 是否配置，不回显密钥，base-url 也不带凭据 |
| `baseUrl()` / `loginTimeout()` / `checkLocation()` | 原样暴露生效配置（`baseUrl()` 含 userInfo，给真正发请求用） |
| `displayBaseUrl()` | 脱敏后的地址，去掉 userInfo，给日志和接口响应用 |

| 属性 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `acme.enabled` | boolean | `true` | 关掉后 `AcmeService` 不装配，`AcmeProperties` 仍可注入。**不进属性类**，只由条件注解读 |
| `acme.base-url` | URI | `https://acme.example.com` | 必须是带 host 的**绝对**地址（`//evil.com` 这种只有 host 没有 scheme 的一律拒） |
| `acme.api-key` | String | 空 | 未配置时 `sign` 明确报错，不签空密钥 |
| `acme.check-location` | boolean | `true` | 同源校验开关 |
| `acme.login-timeout` | Duration | `3s` | 必须大于 0 |

## 5. 关键写法

- **配置用 record**：绑一次就不该改；不可变对象天然线程安全，也不会出现"运行中被别的 Bean 改了配置"。
- **校验放紧凑构造器，不引 Bean Validation**：`@Validated` 要靠 `spring-boot-starter-validation`（会把 Hibernate Validator 强加给使用者）。starter 的依赖越少，使用方的版本冲突越少。
- **开关加在 `@Bean` 方法上，不加在类上**：加在类上的话 `@EnableConfigurationProperties` 会被一起跳过，`AcmeProperties` 随之消失（见第 6 节实测）。
- **`@DefaultValue` 而不是构造器兜底**：默认值写在注解上才能被元数据和 `configprops` 一致地反映出来。
- **使用方必须用 `ObjectProvider` 取能力 Bean**：开关关掉后 Bean 不存在，直接 `@Autowired` 会把"关功能"变成"起不来"。
- **开关不进属性类**：`acme.enabled` 只由 `@ConditionalOnProperty` 读原始属性判断。原来的 record 里还有个同名字段，
  但没有任何生产代码读它——两处"真值"迟早对不上（属性里写着 `true`、Bean 却没装配）。
- **展示与使用用两个方法**：`baseUrl()` 保留完整地址（含可能存在的 `user:pass@`），
  `displayBaseUrl()` 去掉 userInfo。日志和 `/api/acme/info` 一律走后者——凭据写进 URL 在真实部署里很常见，
  而 `URI.toString()` 会把它原样吐出来。

## 6. 实测踩过的坑

1. **父 POM 声明 `annotationProcessorPaths` 后，classpath 上的 processor 全部失效。**
   根 `pom.xml` 为 lombok 声明了 `annotationProcessorPaths`，一旦声明，`spring-boot-configuration-processor`
   即使作为 optional 依赖躺在 classpath 上也不会运行 —— 打出来的 jar 里没有 `spring-configuration-metadata.json`
   也没有 `spring-autoconfigure-metadata.properties`。必须在本模块显式追加。
2. **`annotationProcessorPaths` 的 `<path>` 省略 `<version>` 会拿到错误的版本。**
   试过省略，报错是 `Could not find artifact org.springframework.boot:spring-boot-configuration-processor:jar:1.18.48`
   —— 它复制了同一列表里 lombok 的版本。只能在根 POM 定义 `<spring-boot.version>` 属性并显式引用。
3. **`@ConditionalOnProperty` 写在类上会连带干掉配置属性类。**
   demo 用 `--acme.enabled=false` 启动时报：
   `Parameter 1 of constructor in ...AcmeController required a bean of type '...AcmeProperties' that could not be found.`
   开关从此移到 `@Bean` 方法上，`AcmeProperties` 永远注册。
4. **starter 不能依赖 `asura-webmvc-deps`**：那是个 `pom` 类型的依赖包，会把 `spring-boot-starter-web` 强加给
   每一个只想用签名能力的使用方。改造后本模块只依赖 `spring-boot-autoconfigure`。
5. **不要把 `toString()` 当接口**：原 `AcmeService.print()` 返回 `this.toString()`，字段一改返回值就变，
   既不能对外承诺，也没法写稳定断言。
6. **只判 `getHost()` 不等于"绝对地址"。** `URI.create("//evil.com")` 有 host、没有 scheme，`isAbsolute()` 是
   `false`——它是网络路径引用。原来校验只判 host，于是 `acme.base-url=//evil.com` 能正常启动，
   `baseUrl()` 返回 `//evil.com`，而报错文案写着"必须是绝对地址"。现在 `getHost() != null && isAbsolute()` 一起判，
   失败消息带上实际值。
7. **`URI.toString()` 会把 `user:pass@` 原样带出来。** `https://user:pass@host` 是合法的 base-url，
   但如果直接把它写进 `/api/acme/info` 或 `describe()` 的日志，等于把 basic auth 凭据贴在响应和日志里。
   实测脱敏前后：`info` 的 `baseUrl` 从 `https://user:pass@acme.example.com` 变成 `https://acme.example.com`，
   启动日志里 `user:pass` 出现 0 次。`/actuator/configprops` 那边 Boot 4 默认 `show-values=never`，值全是 `******`。

## 7. 测试

单元测试 24 条，全部不起 Spring Boot 应用；行覆盖 43/43 = 100%，分支 38/38 = 100%，方法 14/14，类 3/3。
`sign()` 里 `GeneralSecurityException` 的 catch 原本永远执行不到（`HmacSHA256` 是 JCA 必备算法），
所以把"建 Mac"抽成受保护的 `newMac()`，测试用子类覆盖它抛 `NoSuchAlgorithmException`，
断言包装后的 `IllegalStateException` 带原因、带 cause——防御分支留着，但不再是"没人验证的代码"。

- `AcmePropertiesTest`（11）：`base-url` 缺 host、缺 scheme（`//evil.com`）、为 null、`login-timeout` 非正数与 null、
  `api-key` 空白、展示地址去掉 userInfo（带端口/路径/查询串/纯裸地址四种形状）、属性类里没有 `enabled` 字段。
- `AcmeServiceTest`（8）：签名确定性（期望值由 Python `hmac` 独立算出，不是从实现里抄的）、
  无 key 报错、null payload、算法不可用时包成带原因的 `IllegalStateException`、同源五分支（同源/大小写/子域/外部域/后缀伪装 `acme.example.com.evil.com`）、
  关闭开关后一律放行、`describe` 不泄露密钥且不带凭据。
- `AcmeAutoConfigurationTest`（4）：默认装配、`acme.enabled=false` 只关能力不动属性、使用方自定义 Bean 时让位、
  非法配置启动失败并点名属性。

`AcmeAutoConfigurationTest` 用 `ApplicationContextRunner` 而不是 `@SpringBootTest`：它只建最小的
`AnnotationConfigApplicationContext`，不启动应用、不绑端口，断言的是"条件成立时装了什么"——这正是 starter 唯一该保证的东西。

```bash
mvn -B -pl asura-custom-starter -am test
```

## 8. 上生产前要补的

- `api-key` 必须来自密钥管理（Vault/KMS/环境变量），并支持轮换（现在是启动时绑定一次）。
- 需要"同源 + 白名单"这类更复杂的判定时，把 `locationAllowed` 抽成策略接口，用 `@ConditionalOnMissingBean` 让使用方替换。
- 有多个 starter 时用 `@AutoConfiguration(before = ..., after = ...)` 明确顺序，别依赖类名排序。
- `additional-spring-configuration-metadata.json` 里的 `defaultValue` 与 `@DefaultValue` 是两份手写数据，
  改一处忘了另一处只会让 IDE 提示不准；模块多起来之后值得用测试比对。
- 想支持 `@ConfigurationProperties` 的 relaxed binding 全形态，需要补 `ACME_API_KEY` 这类环境变量映射的说明文档。
