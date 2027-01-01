# asura-hutool

Hutool 5.8 在生产里最常用的几件事：发号、脱敏、格式校验、对称加密、JSON 序列化。

真正要学的不是"这些方法能跑"，而是**它们在入参不合法时不会报错，而是返回一个看起来正常的结果**——
本模块把这类边界逐个收掉，README 第 8 节列了踩到的坑。

## 1. 这个模块解决什么问题

业务代码里到处在重复实现这几件事，各家写法不一：订单号怎么拼、手机号怎么遮、`2026-13-45` 这种脏日期
要不要放过、AES 用哪个模式。这里用一个能跑的服务把它们做成对照表——每一条都能在真机上 curl 出来看结果，
包括传错参数时的响应。

适合当作新项目起步时的模板：直接把 `service` 里对应方法拷走，连同它的入参校验一起。

## 2. 运行

```bash
mvn -pl asura-hutool -am clean package
java -jar asura-hutool/target/asura-hutool-1.6.11-SNAPSHOT.jar
```

端口 **8183**。演示用的 AES 密钥有默认值（正好 16 字节），生产必须用环境变量注入：

```bash
ASURA_HUTOOL_AES_KEY=<16/24/32 字节密钥> \
ASURA_HUTOOL_WORKER_ID=3 \
ASURA_HUTOOL_DATACENTER_ID=1 \
java -jar asura-hutool/target/asura-hutool-1.6.11-SNAPSHOT.jar
```

密钥长度不对、workerId 越界、前缀为空，都会让**启动直接失败**（exit 1），不会拖到第一次加密才报错。

## 3. 接口

全部在 `/api/hutool` 下，GET。

| 接口 | 参数 | 返回 | 说明 |
| --- | --- | --- | --- |
| `/order-no` | — | `{"orderNo":"SO2131341814010089472"}` | 前缀来自配置 + 雪花 ID |
| `/mask` | `mobile` | `{"masked":"138****5678"}` | 非合法手机号 → 400 |
| `/mask/id-card` | `idCard` | `{"masked":"110***********1234"}` | 只校验形状，不校验校验位 |
| `/validate` | `value`、`type` | `{"type":"mobile","valid":true}` | type 只认 `mobile`/`email`/`citizen-id`，其它 → 400 |
| `/crypto` | `text` | `{"cipher":"a0ed0f...","plain":"hello"}` | 加密再解回，确认密钥可用 |
| `/summary` | `orderNo`、`mobile` | `{"orderNo":"SO1","mobileMasked":"138****5678"}` | 由 Spring 序列化 |
| `/summary/json` | `orderNo`、`mobile` | 纯文本 `{"orderNo":"SO1",...}` | 由 Hutool 的 `JSONUtil` 序列化 |
| `/days` | `start`、`end` | `{"days":6}` | 入参必须正好 `yyyy-MM-dd`（形状不符、日子不存在都 → 400） |

五类客户端错误共用一个信封 `{"error":"...","message":"..."}`，**包括少传必填参数**：

| 场景 | 状态码 | `error` | `message` 示例 |
| --- | --- | --- | --- |
| 入参不合法 / 少传必填参数 | 400 | `bad-request` | `mobile 不是合法的中国大陆手机号`、`缺少必填参数: mobile` |
| 路径不存在 | 404 | `not-found` | `资源不存在：/api/hutool/nope` |
| 方法不对 | 405 | `method-not-allowed` | `请求方法不支持：POST，该路径支持：[GET]` |
| `Accept` 满足不了 | 406 | `not-acceptable` | `Accept 无法满足：该路径只提供 [text/plain]` |
| `Content-Type` 不对 | 415 | `unsupported-media-type` | `Content-Type 不支持：text/plain，该路径支持：[application/json]` |

406 有一条特殊说明：客户端只收 `text/plain` 时打 JSON 接口，错误响应本身也没法用客户端接受的角度写出去，
整改前 body 是**空的**；现在用字节数组写出，body 一定有内容（`Content-Type` 可能仍是 `application/json`）。

## 4. 类与约定

```
config/HutoolProperties         全部配置项 + 默认值，由启动类 @EnableConfigurationProperties 引入
service/HutoolDemoService       能力实现，构造期校验配置，方法级校验入参
domain/OrderSummary             普通 POJO（getter/setter），因为 Hutool 的 JSONUtil 只认 JavaBean
dto/*Response                   每个接口一个 record，不用 Map
exception/GlobalExceptionHandler 把 400/404/405/406/415 收敛成同一个信封，不拦 Exception
controller/HutoolDemoController 7 个 GET
```

约定：

- **配置只在 `HutoolProperties`**，不用 `@Value` 散注。
- **接口返回具体 record**，不返回 `Map`：字段名写进类型，改名时编译器会报。
- **错误响应是 400 + `bad-request`**，不带原值（手机号、身份证不回显）。
- **不引入 validation**：`asura-webmvc-deps` 只带 `spring-boot-starter-web`，`@NotBlank` 标了不生效。

## 5. 关键实现说明

**发号**：`IdUtil.getSnowflake(workerId, datacenterId)` 生成的 64 位 ID 由"时间戳 + 机器号 + 序列号"组成，
单机单调递增、可直接做主键。`workerId`/`datacenterId` 各 5 位（0~31），**多实例必须各不相同**，否则同一毫秒
同一序列会发出重复 ID——这是雪花算法唯一的失败模式，且发生时不报错。

**脱敏**：`DesensitizedUtil.mobilePhone` 只在长度正好 11 时把中间四位换成 `*`，其它长度**原样返回**。
所以"传了个 5 位数也返回 200"是它的默认行为，不是 bug——但接口层不能就这么放过去，本模块先校验再脱敏。

**加密**：`new AES(Mode.ECB, Padding.PKCS5Padding, key)`。ECB 下相同明文得到相同密文，能在密文上看出
"两条记录的值相同"，适合字段级加密（能等值查询），不适合需要语义安全的场景。需要随机 IV 就用
`Mode.CBC` 并自己管理 IV 的存储。

**日期**：两道关。先用 `^\\d{4}-\\d{2}-\\d{2}$` 校验形状——带格式的 `DateUtil.parse` 只要求**开头**能匹配，
`"2026-12-07xyz"`、`"2026-12-07 10:30:00"`、`"2026-1-5"` 都会被安静接受；形状过了再交给
`DateUtil.parse(value, "yyyy-MM-dd")` 判日历真实性（13 月、2 月 30 日抛 `DateException`）。
天数差**不能用** `DateUtil.between(..., DateUnit.DAY)`：那是毫秒差除以固定 86400000，
跨夏令时的"整天"只有 23 小时，会少算一天。落在 `LocalDate` 上用 `ChronoUnit.DAYS` 才是日历日。

**JSON**：`JSONUtil` 按 JavaBean 约定取 getter；record 的访问器叫 `name()` 而不是 `getName()`，
交给它只会得到 `{}`。所以 `OrderSummary` 是普通 POJO。

## 6. 配置项

| 配置 | 环境变量 | 默认 | 说明 |
| --- | --- | --- | --- |
| `asura.hutool.aes-key` | `ASURA_HUTOOL_AES_KEY` | `asura-demo-key!!` | UTF-8 后必须 16/24/32 字节 |
| `asura.hutool.worker-id` | `ASURA_HUTOOL_WORKER_ID` | `1` | 0~31，多实例必须不同 |
| `asura.hutool.datacenter-id` | `ASURA_HUTOOL_DATACENTER_ID` | `1` | 0~31 |
| `asura.hutool.order-no-prefix` | — | `SO` | 订单号前缀 |

## 7. 测试

```bash
mvn -pl asura-hutool -am test        # 47 条，全部不依赖外部服务
```

行覆盖 **96/96 = 100%**，分支 **46/46 = 100%**（`verify -Pcoverage`）。

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `HutoolDemoServiceTest`（纯单元） | 20 | 发号唯一性与前缀可配、手机号/身份证脱敏、脱敏对非法输入报错、身份证形状校验、`maskIdCard(null)` 报参数错误、校验类型白名单、AES 往返、**ECB 同明文同密文**、**24/32 字节密钥各自跑通**、JSON 字段、日期差与绝对值、严格日期解析、**尾随内容/时分秒/单位数月日被拒**、**跨夏令时天数差仍按日历日**、密钥 null/空白/长度、节点号越界、前缀 null/空白 |
| `HutoolDemoControllerTest`（`@SpringBootTest` + MockMvc） | 17 | 7 个接口的正常路径，以及"整改前会返回 200 或 500"的分支——非法手机号 400 且不回显原值、未知校验类型 400、非法日期 400（不是 500）、日期带尾随内容 400、**少传必填参数也是统一信封**；再加 404/405/406 的形状（`error` 码、`message` 内容、`timestamp`/`path` 不出现、406 的 body 不为空） |
| `GlobalExceptionHandlerTest`（纯单元） | 6 | 五条出口的形状：400 原文案透出、缺参数点名、404 四种 path 形态、405 三种（有列表/`null`/空集合）、415 两种、406 必有 body |
| `AsuraHutoolApplicationTest` | 3 | `@SpringBootApplication`、**`@EnableConfigurationProperties(HutoolProperties.class)` 在场**、`main` 委托 `SpringApplication.run`（args 原样透传） |

`AsuraHutoolApplicationTest` 单独存在的理由：`@EnableConfigurationProperties` 掉了之后
`HutoolProperties` 不会被注册，`aes-key` 恒为 null，启动直接失败——而编译、`mvn package` 全都正常，
只有真起一次才知道。所以用"注解存在 + value 里就是这个类"来钉，不依赖启动上下文。

本模块没有 `*IT`：唯一的外部依赖是内存里的 AES 与日期工具，HTTP 层由 `HutoolDemoControllerTest`
用 MockMvc 覆盖（它会真起上下文，请求真过 `DispatcherServlet`），再起一个真端口没有新增信息。
所有断言都在 8183 真端口上用 curl 复核过一遍。

## 8. 踩过的坑

1. **`DateUtil.parse("2026-13-45")` 不报错，返回 2027-02-14。** 不带格式参数时是宽松解析，13 月 45 日
   会被"滚动"成合法日期。接口于是返回一个看起来正常的 `{"days":69}`，调用方完全看不出输入是脏的。
   必须 `parse(value, "yyyy-MM-dd")`，它对 13 月、2 月 30 日都会抛异常。
2. **`DateException` 不是 `IllegalArgumentException`。** 它是 `RuntimeException` 的直接子类，全局 handler
   按 `IllegalArgumentException` 拦 400 的话接不住，会一路冒成 500——调用方以为服务挂了，其实只是自己传错了。
   `CryptoException` 同理。做法是在 service 里显式转成 `IllegalArgumentException`。
3. **`DesensitizedUtil.mobilePhone("123")` 返回 `"123"`。** 只在长度 11 时脱敏，其它原样返回。
   接口于是 200 + 原值回显，等于脱敏没做还告诉调用方成功了。脱敏前必须校验形状。
4. **脱敏不该跟校验位较劲。** `Validator.isCitizenId` 会算校验位，`110101199003071234` 这种校验位错的
   历史数据会被拒。脱敏的职责是遮住，不是判断真假——所以 `maskIdCard` 只校验位数和字符，
   严格校验留给 `/validate?type=citizen-id`。注意这也意味着 `...1234` 与 `...1233` 两个号在 `/mask`
   都能遮，在 `/validate` 只有后者是 true。
5. **不认识的 `type` 别兜底。** 原实现 `"email".equalsIgnoreCase(type) ? isEmail : isMobile`，
   把 `email` 拼成 `emial` 也会得到 200 + false，看起来像"格式不合法"，实际是自己传错了参数名。
6. **`SecureUtil.aes(key)` 读不出模式。** 它等价于 ECB/PKCS5Padding，但那一行代码里看不到 `ECB` 三个字母，
   后来接手的人容易以为它是带随机 IV 的安全模式。写成 `new AES(Mode.ECB, Padding.PKCS5Padding, key)`
   之后，"同明文同密文"就成了代码写明的契约，也有测试钉住。
7. **`JSONUtil` 序列化 record 得到 `{}`。** record 的访问器是 `orderNo()`，不是 `getOrderNo()`，
   Hutool 按 JavaBean 约定取不到值。本模块的 `OrderSummary` 因此是普通 POJO。
8. **别把 JSON 串塞进 JSON 字段。** 原 `/summary` 返回 `{"json":"{\"orderNo\":\"SO1\"...}"}`，
   客户端拿到的是需要二次 parse 的字符串。现在 `/summary` 直接返回对象，`/summary/json` 用
   `text/plain` 输出 Hutool 的结果——两者对比才是这个模块想演示的东西。
9. **带格式的 `DateUtil.parse` 也只匹配开头。** `"2026-12-07xyz"`、`"2026-12-07 10:30:00"`、
   `" 2026-12-07"`、`"\0"` 结尾都会解析成功（时间部分被直接丢弃），`"2026-1-5"` 这种单位数月日也收。
   全部 200 并给出一个数字，调用方看不出自己传错了。所以"带格式"只解决日历合法性，不解决形状，
   形状得自己用正则先卡一道。
10. **`DateUnit.DAY` 不是"日历天"。** `DateUtil.between(..., DateUnit.DAY)` 算的是毫秒差 ÷ 86400000 再截断。
    美东 2026-03-08 只有 23 小时：`03-08 → 03-09` 答 0、`03-07 → 03-09` 答 1（正确 2）。中国没有夏令时，
    本机永远测不出来，一部署到有夏令时的时区就整片差一天。天数差用 `ChronoUnit.DAYS.between(LocalDate, LocalDate)`。
11. **同一个接口不能有两套错误形状。** 整改前只接了 400 两条，404/405 落到 Spring 默认响应
    `{"timestamp","status","error","path"}`，`error` 还是英文 `Not Found` / `Method Not Allowed`。
    前端按 `error` 判类型就得维护两套映射。四条框架异常（404/405/415/406）显式接住、类上补
    `@Order(HIGHEST_PRECEDENCE)`（否则 Boot 自带的 `ProblemDetailsExceptionHandler` 会抢），形状才统一。
    415 在当前这版打不出来——所有接口都是 GET、没有请求体——所以它只有单测钉形状，README 里写明白这点。
12. **406 的 body 是空的。** `curl -H 'Accept: text/plain' /api/hutool/summary` 整改前回
    `406` 且响应体为空：错误响应的媒体类型是 `application/json`，而客户端说了只收 `text/plain`，
    于是协商再失败一次，框架干脆什么都不写。调用方只看到状态码，还以为服务挂了。
    修法是把 406 的 body 声明成 `byte[]`——字节数组能被任意媒体类型写出，协商不会再失败。
13. **少传 `@RequestParam` 不是 `IllegalArgumentException`。** Spring 抛的是
    `MissingServletRequestParameterException`，状态码虽然也是 400，但 body 换成
    `{"timestamp","status","error","path"}`——和别的错误不是一个结构，也不说少了哪个参数。
    它单独要一个 handler。

## 版本

`hutool-all` 5.8.48，由 `asura-bom` 统一管理。Hutool 6 的包名与 API 有 breaking change，升级前先看官方迁移说明。
`hutool-all` 体积较大（约 2.8 MB），生产上只需单个能力时按模块引入 `hutool-core`、`hutool-crypto` 等。
