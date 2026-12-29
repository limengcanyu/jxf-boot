# asura-jackson

Spring Boot 4 有两套 JSON 栈：HTTP 层是 Jackson 3（`tools.jackson`），应用代码里常用的还是 Jackson 2
（`com.fasterxml.jackson`）。本模块把两者各自的配置方式、以及**怎么让它们输出一致**做成能跑起来的对照。

## 1. 这个模块解决什么问题

升级到 Boot 4 之后，最常见的两个误区：

- **以为配了 `spring.jackson.*` 就管所有 JSON。** 它只管 HTTP 层；`@Autowired ObjectMapper`（Jackson 2）
  不读这些属性，日期格式、时区、未知字段策略全是默认值。
- **以为往容器里注册一个 Jackson 2 的 `ObjectMapper` 就能改接口输出。** 改不了——MVC 用的是自动配置的
  Jackson 3，要改必须走 `JsonMapperBuilderCustomizer`。

光看文档很难判断"到底哪一层在生效"。本模块让同一份数据走两条链路，输出放在两个接口上直接对比；
再补上 customizer 让它们对齐。第 8 节是实测踩到的坑，包括一个会把你自己两个接口搞得不兼容的。

## 2. 运行

```bash
mvn -pl asura-jackson -am clean package
java -jar asura-jackson/target/asura-jackson-1.6.10-SNAPSHOT.jar
```

端口 **8184**，无外部依赖。

## 3. 接口

全部在 `/api/jackson` 下。

| 接口 | 方法 | 说明 |
| --- | --- | --- |
| `/http/person` | GET | 返回 `Person`，由 **Jackson 3**（HTTP 层）序列化 |
| `/mapper/person` | GET | 同一份 `Person`，由 **Jackson 2** `ObjectMapper` 序列化后以 `text/plain` 原样输出 |
| `/http/notifications` | GET | 多态集合，观察 `type` 字段 |
| `/http/api-result` | GET | 泛型返回体 `ApiResult<Person>`，观察 `data` 是否保持对象 |
| `/http/person` | POST | 提交 `Person` 报文原样回显，观察反序列化的格式要求 |

两条链路对齐后，`/http/person` 与 `/mapper/person` 的输出**逐字符相同**：

```json
{"name":"rock","date":"2026-12-07 10:30:00","localDateTime":"2026-12-07 10:30:00","localDate":"2026-12-07","localTime":"10:30:00"}
```

错误响应只有一套形状 `{"error":"...","message":"..."}`，`error` 是**稳定的判别码**而不是英文原因短语：

| 什么情况 | 状态码 | `error` | `message` 里有什么 |
| --- | --- | --- | --- |
| 报文读不出来 / 字段类型不匹配 | 400 | `bad-request` | Jackson 的原话，但剥掉了包名、字节偏移、`at [Source: ...]` |
| 路径不存在 | 404 | `not-found` | 是哪个路径 |
| 路径存在但方法不对 | 405 | `method-not-allowed` | 收到的方法 + 该路径支持哪些 |
| `Content-Type` 不在接受范围 | 415 | `unsupported-media-type` | 收到的类型 + 接受哪几种 |
| `Accept` 满足不了 | 406 | `not-acceptable` | 该路径实际只产出什么 |

不接这四条时，404/405/406/415 会落到 Spring 默认响应 `{timestamp,status,error,path}`：
形状与 400 不是一套、`error` 还是英文 `Not Found`，前端按 `error` 判类型得维护两套映射。
`GlobalExceptionHandler` 逐条显式接住，并加 `@Order(HIGHEST_PRECEDENCE)`——Boot 自带的
`ProblemDetailsExceptionHandler` 也处理这几条，优先级不定就会时中时不中。

## 4. 类与约定

```
config/JacksonConfig        Jackson 2 的 ObjectMapper，供应用代码注入（MQ、缓存、签名）
config/JacksonHttpConfig    JsonMapperBuilderCustomizer，把 HTTP 层的 java.time / Date 格式对齐到 Jackson 2
consts/DateTimeConstants    三个格式 + 严格 formatter 工厂 strict()，两条链路共用
time/DateTimes              java.util.Date ↔ 报文文本，两条链路共用的一套严格口径
dto/Person, Notification…   报文对象；SampleData 提供固定样例，便于两次 curl 逐字符对比
dto/ApiResult               泛型返回体
controller/JacksonDemoController  5 个接口 = 两条链路 + 多态 + 泛型 + 反序列化
exception/GlobalExceptionHandler  400 + 框架 404/405/406/415，统一成 {error,message}
```

约定：

- **`dto` 而非 `entity`**：这些是报文对象，不是持久化实体。
- **`/mapper/*` 必须返回 `String` + `text/plain`**：返回对象的话 Spring 会再用 Jackson 3 序列化一遍，
  就看不到 Jackson 2 的真实输出了。
- **格式常量只放一处**（`DateTimeConstants`），两条链路引用同一批字符串。

## 5. 关键实现说明

**两套栈的分工**：HTTP 层（`@RestController` 出入参）由 Boot 自动配置的 Jackson 3 处理，规则来自
`spring.jackson.*`；`JacksonConfig` 里的 `ObjectMapper` 是 Jackson 2 实例，只在应用代码显式注入时用到。
两者互不影响——注入的那个不会参与 MVC。

**HTTP 层怎么改**：实现 `JsonMapperBuilderCustomizer`，往 `JsonMapper.Builder` 里注册一个
`SimpleModule`，给 `LocalDateTime` / `LocalDate` / `LocalTime` 换上指定 `DateTimeFormatter` 的
序列化器与反序列化器。这是 Boot 4 里唯一正确的入口。

**关掉时间戳**：Jackson 2 侧 `disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)`，
否则 `Date` 会输出毫秒数。

**解析必须是 STRICT**：`yyyy-MM-dd` 这类 pattern 用默认的 `DateTimeFormatter.ofPattern` 会走
`ResolverStyle.SMART`，`2026-02-31` 不报错、直接夹成 `2026-02-28`；`java.util.Date` 那边更糟，
`SimpleDateFormat` 默认 lenient，同一份 `2026-02-31 10:30:00` 会滚到 `2026-03-03`。
两条链路都不报错，同一份报文给出两个不同的日期。所以：

- `DateTimeConstants.strict(pattern)` 负责把展示格式转成严格解析用的 formatter
  （`yyyy` → `uuuu`，因为 `yyyy` 是 year-of-era，STRICT 下不给 era 会报错），两条链路都用它；
- `Date` 由各自的 `StrictDateDeserializer` 接管，用不可变的 `DateTimeFormatter` 代替
  `SimpleDateFormat`（顺带解决它非线程安全的问题），仍然接受毫秒时间戳，空字符串按未填处理。

**多态**：`Notification` 是 sealed interface，靠 `@JsonTypeInfo` + `@JsonSubTypes` 用 `type` 字段区分。
序列化集合时类型擦除会让 `type` 消失，必须 `writerFor(TypeReference<List<Notification>>)` 固定声明类型。

**泛型**：`ApiResult<T>` 反序列化必须 `TypeReference`，否则 `data` 退化成 `LinkedHashMap`。

## 6. 配置项

| 配置 | 作用域 | 值 | 说明 |
| --- | --- | --- | --- |
| `server.port` | — | `8184` | |
| `spring.jackson.time-zone` | HTTP 层 | `Asia/Shanghai` | 只影响 `Date` 这类带时区的类型 |
| `spring.jackson.date-format` | HTTP 层 | `yyyy-MM-dd HH:mm:ss` | 本模块里 `Date` 已由自定义严格序列化器接管，这一项只对 `Calendar` 之类生效 |
| `spring.jackson.deserialization.fail-on-unknown-properties` | HTTP 层 | `false` | 上游加字段不炸 |

Jackson 2 的 `ObjectMapper` 不读上表，它在 `JacksonConfig` 里写死同一套规则。

## 7. 测试

```bash
mvn -pl asura-jackson -am test          # 63 条单元
mvn -pl asura-jackson verify -Pintegration   # + JacksonWiringIT(2)
```

- `JacksonConfigTest`（19，纯单元）：日期格式与时区、往返、未知字段忽略与按需收紧、多态、泛型，
  8 条**严格解析**用例（2 月 31 日、13 月、25:61:61、24:00:00、对象/布尔塞给日期、毫秒时间戳、空字符串），
  以及 3 条**钉住错误做法**的反向断言——误用 `ApiResult.class` 会让 `data` 变 `LinkedHashMap`；
  直接 `writeValueAsString(list)` 会丢 `type`；`Date` 只认配置格式、ISO-8601 反而解析失败。
- `JacksonHttpLayerTest`（22，MockMvc）：两条链路输出逐字符相同、`/mapper/person` 的输出能原样回灌给
  `/http/person`、多态与泛型的 HTTP 表现、未知字段、空 body 与坏 JSON 的错误消息里不带包名/方法签名/字节偏移、
  `Date` 与 `LocalTime` 的输入边界，以及非法日期在 HTTP 层是 400 而不是"悄悄改成另一天"。
  另有 4 条专门钉**错误形状**（404/405/415/406）：断言的是 `error` 判别码 + 文案内容 +
  `jsonPath("$.timestamp").doesNotExist()`——最后这条是关键，框架默认响应一回来它就挂。
  行覆盖 147/147、分支 34/34。
- `GlobalExceptionHandlerTest`（16，纯单元）：报文解析失败对外只说人话。断言的是**不许漏出什么**——
  `at [Source: ...]`、`line:` / `column:` 偏移、`(error: ...)` 外层包装、controller 方法完整签名都要被清掉；
  另一半是三条兜底：根因没有 message、message 全空白、剥完位置信息什么都不剩（此时必须给「报文格式不合法」，
  不能返回空串）。404/405/415/406 各自有用例，包括三条"信息拿不到时"的边界：`getResourcePath()` 为 null、
  支持方法集合为 null / 为空、单 String 构造的 415，都必须写「未知」而不是 `null`，更不能抛 NPE。
- `AsuraJacksonApplicationTest`（3，纯单元）：`@SpringBootApplication` 存在性、`main` 把参数原样交给
  `SpringApplication.run`（`same(args)`）、启动类可实例化。
- `JacksonWiringIT`（2，集成）：确认容器里注入的是自定义过的 `ObjectMapper`，不是 Boot 默认实例，
  且它同样是严格口径（`2026-02-31` 直接拒绝）。

## 8. 踩过的坑

1. **`spring.jackson.date-format` 只管 `java.util.Date`，不管 `LocalDateTime`。** 配了它之后，
   同一份数据两条链路分别输出 `2026-12-07 10:30:00` 和 `2026-12-07T10:30:00`——一个空格、一个 `T`。
   更严重的是反方向：把 `/mapper/person` 的输出原样 POST 给 `/http/person` 会 **400**，
   因为 Jackson 3 只认 ISO-8601。本模块自己两个接口都不兼容，这就是"两套栈没对齐"的真实后果。
2. **对齐必须写 `JsonMapperBuilderCustomizer`。** 往容器里注册 Jackson 2 的 `ObjectMapper` 改不了
   HTTP 输出（实测：加 customizer 前是 ISO、加了才变空格）。`spring.jackson` 里也没有配 JSR-310 格式的键。
3. **格式即契约，配严了输入容忍度就下降。** 把 `LocalDateTime` 定为 `yyyy-MM-dd HH:mm:ss` 后，
   `"10:30"`（少秒）、`"2026-12-07"`（只有日期）都会被拒，报 `could not be parsed at index 5`。
   这是可接受的——但要让调用方知道，否则他们会以为是服务端 bug。
4. **设了 `date-format`，`java.util.Date` 就只认那个格式。** 上游发标准 `2026-12-07T02:30:00Z` 会 400，
   报 `Unparseable date`。要同时兼容两种输入，得自己写 deserializer——多数时候更划算的做法是
   **不要用 `java.util.Date`**，统一用 `LocalDateTime` + ISO-8601。
5. **Jackson 的异常消息默认会泄露实现细节。** 空请求体时 message 里是
   `Required request body is missing: public org.asura.jackson.dto.Person org.asura.jackson.controller.JacksonDemoController.echoPerson(...)`
   ——完整包名、类名、方法签名；日期解析失败时带 `through reference chain: org.asura.jackson.dto.Person["date"]`
   和 `byte offset: #22`。这些对调用方没用，对外还是信息泄露。`GlobalExceptionHandler` 里做了裁剪：
   截掉 ` at [Source: ...]`、剥掉 `(error: ...)` 外层、空 body 换成固定文案。
6. **`writeValueAsString(list)` 会丢多态 `type` 字段。** 它按运行时类型序列化，而 `@JsonTypeInfo` 标在
   `Notification` 接口上、实现类没有，于是 `type` 不输出。反序列化那边拿到没有 `type` 的报文会直接失败。
   必须 `writerFor(new TypeReference<List<Notification>>() {})`。
7. **`readValue(json, ApiResult.class)` 让 `data` 变成 `LinkedHashMap`。** 这不是报错，是静默降级：
   你拿到 `code=200`、`data` 里也有值，但 `data instanceof Person` 是 false。之后 `getName()` 直接
   `ClassCastException`，且报错位置离真正的原因很远。
8. **record 的反序列化依赖 `ParameterNamesModule`。** record 只有全参构造、没有 setter，Jackson 只能靠
   构造器参数名绑定；不注册这个模块，`@JsonCreator` 又没有的话，`Notification` 这类 record 无法反序列化。
   `JacksonConfig` 里那行 `registerModule(new ParameterNamesModule())` 就是为它准备的。

9. **`return (Date) context.handleUnexpectedToken(...)` 这一行永远是"未覆盖"。** 它被调用必抛
   `MismatchedInputException`，`return` 位置的 `checkcast`/`areturn` 永远执行不到，JaCoCo 就把整行记成未覆盖
   ——不是"调用不可达"，覆盖率报告会误导人去删这段兜底。自己 `throw MismatchedInputException.from(...)`
   更清楚，文案也能顺便中文化（原来那句是 `Cannot deserialize value of type `java.util.Date` from Boolean value`，
   带 Java 类型名，正是本模块一直在躲的东西）。
10. **`NoResourceFoundException.getResourcePath()` 的前导斜杠不确定。** 真端口抛出来的带
   `/api/jackson/nope`，按 `resourcePath` 语义传裸路径的地方不带。无条件 `"/" + path` 会拼出
   `//api/jackson/nope`（这条是被单测当场抓到的）。先判有没有再补。
11. **`DateTimeFormatter.ofPattern` 默认是 SMART，会"就近修正"非法日期。** `2026-02-31` 不抛异常，
   得到 `2026-02-28`；`24:00:00` 得到 `00:00`。这类静默修正最危险：数据入库后就再也说不清原本填的是什么。
   要用 `.withResolverStyle(ResolverStyle.STRICT)`，并且 pattern 里的 `yyyy` 必须换成 `uuuu`
   （`yyyy` 是 year-of-era，STRICT 下缺 era 会报 "Unable to obtain LocalDate"）。
   注意常量不能直接改成 `uuuu`：`spring.jackson.date-format` 是 `SimpleDateFormat`，它不认 `uuuu`，启动就炸。
12. **`SimpleDateFormat` 默认 lenient，且不是线程安全的。** 同一份 `2026-02-31 10:30:00`，
    `LocalDateTime` 得到 2 月 28 日、`Date` 得到 3 月 3 日，两条链路互相打架还都返回 200。
    `setLenient(false)` 能修语义，但线程安全问题仍在（Jackson 的序列化器是全局单例）。
    正解是 `Date` 也走 `DateTimeFormatter`（不可变），本模块的 `time/DateTimes` 就是干这个的。

## 版本

Jackson 2 由 `asura-bom` 管理，HTTP 层的 Jackson 3 由 Spring Boot 4 管理。本模块同时引
`jackson-databind`（2.x）、`jackson-module-parameter-names`、`jackson-datatype-jsr310`——
它们只在 `JacksonConfig` 里用，不会被 MVC 采到。
