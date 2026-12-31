# asura-auto-configuration

自定义 Spring Boot 自动配置的最小可用示例：一个属性类、一个条件、一个 `@Bean`、一份注册文件。

## 1. 这个模块解决什么问题

自己写 starter 时，90% 的"不生效"都出在同一件事上——**注册文件写错了**。

这个模块原来的写法是 `META-INF/spring.factories` 里写 `EnableAutoConfiguration=...`。那是 Boot 2 的写法，Boot 3 起 `AutoConfigurationImportSelector` 不再读这个键，自动配置类**一个都不会加载**，而且不会有任何报错：应用照常启动，只是你的 Bean 不存在。

更隐蔽的是，本模块自己既能启动、又好像"能用"——因为 `@SpringBootApplication` 的组件扫描顺手把 `other` 包扫进来了。扫描和自动配置看起来都在工作，实际只有一个在工作。所以这个模块的包结构是刻意设计的：

```
org.asura.auto.configuration.app      ← 启动类 + Controller，扫描范围仅此包
org.asura.auto.configuration.other    ← 自动配置 + 属性 + Bean，扫描范围之外
```

`other` 包不在扫描范围内，`OtherGreeter` 还能被装配上，唯一的可能就是自动配置真的生效了。启动日志会直接把这件事打出来：

```
bean 总数 273，OtherGreeter 是否由自动配置装配：true
```

## 2. 运行前提

无外部依赖，只要 JDK 和 Maven。

```bash
mvn -pl asura-auto-configuration -am clean package -DskipTests=true
java -jar asura-auto-configuration/target/asura-auto-configuration-1.6.10-SNAPSHOT-exec.jar
```

端口 8151。注意是 **`-exec.jar`**——这个模块同时是一个能被别人依赖的自动配置库，
主 artifact `...-SNAPSHOT.jar` 保持普通 jar，可执行包用 `exec` classifier 单独出一个。原因见 §5。

参数可以照常追加：

```bash
java -jar ...-exec.jar --asura.other.enabled=false --server.port=8152
```

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/other/greet?name=asura` | 返回 `Hi, asura`；无参返回 `Hi, world` |
| `GET` | `/other/properties` | 返回当前生效的属性（JSON），开关关闭时 503 |

```bash
curl "http://localhost:8151/other/greet?name=asura"    # Hi, asura
curl "http://localhost:8151/other/properties"          # {"greeting":"Hi"}
```

`/other/properties` 返回的是 JSON 而不是 `String.valueOf(properties)`。后者会把
`OtherProperties[greeting=Hi]` 这种 record 的 `toString()` 当成接口契约：给 record 加个字段、
调个顺序，响应体就跟着变，所有解析方一起崩。字段名才是契约。

## 4. 类与约定

| 类 | 包 | 职责 |
| --- | --- | --- |
| `AsuraAutoConfigurationApplication` | `app` | 启动类，扫描范围只有 `app` |
| `OtherController` | `app` | 演示"业务代码怎么用自动配置的 Bean"，注入 `ObjectProvider` |
| `OtherAutoConfiguration` | `other` | `@AutoConfiguration` + 条件 + `@Bean` |
| `OtherProperties` | `other` | `@ConfigurationProperties("asura.other")`，record 构造绑定，**只有 `greeting` 一个字段** |
| `OtherGreeter` | `other` | 被装配的 Bean，**没有任何 Spring 注解** |

约定：

- 自动配置类放在**启动类扫描范围之外**，否则测不出注册文件到底有没有生效；
- 自动配置类一律用 `@AutoConfiguration`，不用 `@Configuration`——后者不参与自动配置的排序；
- 装配 Bean 时带 `@ConditionalOnMissingBean`，让使用方能用自己的实现覆盖。

## 5. 关键实现说明

**注册文件是唯一入口。** `src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`，一行一个全限定类名，不带反斜杠续行，也不带 `EnableAutoConfiguration=` 前缀。这个文件名是 Boot 规定的完整路径，少一层目录都不生效。

**条件写在类上。** `@ConditionalOnProperty(prefix = "asura.other", name = "enabled", havingValue = "true", matchIfMissing = true)`：`matchIfMissing = true` 让不配置时默认开启，这是自动配置的惯例——引入依赖就该能用，要关再关。

**属性用 record。** `OtherProperties` 是 record，靠构造器绑定，天然不可变；默认值写在 `@DefaultValue` 上，配置文件为空也能起。

**开关不进属性类。** `asura.other.enabled` 由 `@ConditionalOnProperty` 直接读原始属性判断，
`OtherProperties` 里刻意不声明 `enabled`。多一个同名字段就多一处"真值"：属性对象里写着 `true`、
Bean 却没装配，这种自相矛盾的状态迟早会被写进业务代码里当判断依据。属性类只持有真正被业务读取的东西。

**库和可执行包分开出。** 本模块既是被依赖的自动配置库，又是能 `java -jar` 的示例，所以 pom 里给
`spring-boot-maven-plugin` 配了 `<classifier>exec</classifier>`：主 artifact 是普通 jar（类在根目录，
`AutoConfiguration.imports` 也在根目录），`-exec.jar` 才是 fat jar。不配这一项会怎样，见 §8 第 7 条。

**业务侧注入 `ObjectProvider`。** 开关关掉时容器里没有 `OtherGreeter`，如果 `OtherController` 直接注入它，整个应用会启动失败。用 `ObjectProvider.getIfAvailable()` 拿到 `null` 就返回 503，比启动不起来容易排查——这也是"自动配置可关"这个承诺该有的样子。

**删掉了 `main` 里的 Bean 列表打印。** 原来是 `for (String name : getBeanDefinitionNames()) System.out.println(...)`，273 行输出，纯诊断代码，而且 `System.out` 不进日志框架、没有级别、和 traceId 无关。改成启动后一行 `log.info`，只报 bean 总数和最关键的一个判断。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8151` | HTTP 端口 |
| `asura.other.enabled` | `true` | 是否装配 `OtherGreeter`；`false` 时接口返回 503（由条件注解读取，不进 `OtherProperties`） |
| `asura.other.greeting` | `Hello` | 打招呼前缀 |

## 7. 测试

23 条纯单元 + 7 条集成，行覆盖 **27/27 = 100%**，分支 10/10，方法 12/12，类 5/5。

```bash
# 单元测试 23 条（不起服务器）
mvn -pl asura-auto-configuration -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o

# 集成测试（真起 Tomcat，开关打开/关闭各一次）
mvn -pl asura-auto-configuration -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
```

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `OtherAutoConfigurationTest` | 8 | 默认装配、`enabled=false` 不装配、`greeting` 覆盖默认、属性绑定、使用方覆盖时 `@ConditionalOnMissingBean` 让路、`greet` 的空白名回退、属性类只有 `greeting` 一个字段、配置里多写 `enabled` 不影响绑定 |
| `AutoConfigurationRegistrationTest` | 4 | `imports` 文件内容正确、classpath 上所有 `spring.factories` 都不再指向本类、只开自动配置（不做扫描）能装配、开关关闭时确实不装配 |
| `OtherGreeterTest` | 4 | `properties()` 原样返回、属性为 null 时构造即失败、名字去空格与空串/空白回退、全角空格也算空白 |
| `AsuraAutoConfigurationApplicationTest` | 3 | `@SpringBootApplication` 注解与实例化、`main` 打印"自动配置是否生效"（Bean 在/不在两种） |
| `OtherControllerTest` | 4 | Bean 在：`greet`/`properties` 各 200（后者断言 JSON 字段）；Bean 不在：两个接口各 503 且带开关名 |
| `OtherEndpointIT` | 4 | 真应用 + 真 HTTP：Bean 只来自自动配置（`OtherGreeter` 上零注解）、前缀 `Hi` 生效、不传 name 是 world、`/other/properties` 返回 `{"greeting":"Hi"}` 且 Content-Type 是 JSON |
| `OtherEndpointDisabledIT` | 3 | `asura.other.enabled=false` 起得来、容器里没有 Bean、两个接口都是 503 |

`OtherEndpointIT` 的价值在于"完整应用"这一层：启动类只扫 `app` 包，`other` 包完全在扫描范围外，
请求能拿到问候语就说明装配确实来自 `AutoConfiguration.imports`，而不是被组件扫描顺手捡到了。
`OtherEndpointDisabledIT` 守的是控制器注入 `ObjectProvider` 这个决定——改成直接注入，这里先红。

`AutoConfigurationRegistrationTest` 是关键：光测条件注解证明不了"注册文件写对了"。第三条用 `SpringApplicationBuilder` + 只有 `@EnableAutoConfiguration` 的空配置起上下文，走的是真实的 `AutoConfigurationImportSelector`，这才是端到端证据。

## 8. 踩过的坑

1. **`spring.factories` 在 Boot 3+ 静默失效。** 不报错、不警告、应用照常启动，只是你的 Bean 不存在。原来的探针实测就是 `has otherAutoConfiguration = false`。
2. **组件扫描会掩盖问题。** 自动配置类如果和启动类在同一个包下，即使注册文件写错也照样能用——本地开发一切正常，打成 jar 给别人用就全没了。把自动配置包放到扫描范围外，是让测试能说实话的最简单办法。
3. **classpath 上有很多 `spring.factories`。** 断言"这个文件不存在"是错的，Boot 自身和若干依赖都带这个文件。要断言的是"没有任何一份里登记了我的自动配置类"——用 `getResources()` 枚举全部再逐个看。
4. **可关的自动配置要连带考虑业务侧。** Bean 没了，直接注入的地方会在启动期炸。`ObjectProvider` + 明确的 503 比"起不来"好排查得多。
5. **Boot 4 的 `TestRestTemplate` 要引两个依赖。** 只加 `spring-boot-resttestclient` 会在条件评估阶段
   `NoClassDefFoundError: org/springframework/boot/restclient/RestTemplateBuilder`——那个类在
   `spring-boot-restclient` 里，两个都得加（都是 test 作用域）。
6. **`thenReturn(helper())` 里 helper 自己带 stubbing 会 `UnfinishedStubbingException`。** mock 要提前造好再传进去。
7. **库模块不能 repackage 成 fat jar，否则依赖方启动直接失败。** 这是本模块最贵的一课，而且比"静默失效"更糟：
   `spring-boot-maven-plugin` 默认把主 artifact 换成 fat jar，类进 `BOOT-INF/classes/`，但 Boot 4 会把
   `META-INF/spring/...AutoConfiguration.imports` **提升到 jar 根**。于是别人把这个 jar 当依赖时，
   `ImportCandidates` 读得到登记，去加载 `org.asura.auto.configuration.other.OtherAutoConfiguration`
   却找不到——普通 classpath 上没有 `BOOT-INF/classes` 这一层：

   ```
   java.lang.IllegalStateException: Unable to read meta-data for class org.asura.auto.configuration.other.OtherAutoConfiguration
   Caused by: java.io.FileNotFoundException: class path resource
     [org/asura/auto/configuration/other/OtherAutoConfiguration.class] cannot be opened because it does not exist
   ```

   应用**起不来**，而且报错指向的是"classpath 资源不存在"，很容易被误判成"依赖没引上"。
   复现方式：把这个 jar 加进 `-cp`，跑一个只有 `@EnableAutoConfiguration` 的空应用。
   修法是 `<classifier>exec</classifier>`：主 artifact 留普通 jar 给依赖方，可执行包单独叫 `-exec.jar`。
   顺带一提，`mvn package` 之后 `target/` 里会同时有两个 jar，`java -jar` 要挑带 `exec` 的那个。