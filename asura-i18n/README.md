# asura-i18n

枚举文案的国际化示例：`?lang=zh-CN` / `Accept-Language` 切语言、`MessageFormat` 占位符、业务异常也跟着语言走、以及「非 Web 线程怎么拿到正确的 Locale」。

## 1. 这个模块解决什么问题

业务代码里到处是 `BusinessStatusEnum.SUCCESS.getDesc()`，文案要跟着请求的语言变。这个模块给出可以直接抄的最小实现：

- 枚举实现 `I18nEnum`，`getDesc()` 自动按当前请求的 Locale 取文案
- 语言来源两级：`?lang=zh-CN` 参数优先，其次 `Accept-Language`，都没有用 `en`
- 支持 `{0}` `{1}` 占位符（`getDescWithArgs`）与批量取（`getDescList`）
- 启动时校验每个枚举的编码在资源文件里真的有文案
- `@Async` 线程、`@Scheduled` 定时线程里也能拿到指定语言

> 这个模块在 4.7 批整改前基本是坏的：中文资源整份是乱码问号、英文资源是空文件、切语言不生效、耗时切面从来没拦到过任何调用。下面每一条都有对应的测试。

## 2. 运行

```bash
mvn -pl asura-i18n -am -DskipTests=true clean package
java -jar asura-i18n/target/asura-i18n-1.6.11-SNAPSHOT.jar
# 端口 8164，默认 profile 无（`cache-duration: 3600s`）；开发时加 --spring.profiles.active=dev 让资源改动即时生效
```

## 3. 接口与端点

| 接口 | 作用 |
| --- | --- |
| `GET /enum-desc` | 当前语言下两个枚举的描述 |
| `GET /enum-desc-param?operate=&orderNo=&amount=` | 带占位符的文案 |
| `GET /enum-desc-list` | 批量取描述 |
| `GET /enum-exception` | 抛业务异常，验证异常提示也国际化 |
| `GET /enum-desc-lang?lang=` | 显式指定语言，不影响当前请求 |
| `GET /enum-desc-async` | 在 `@Async` 线程里取文案 |
| `GET /actuator/metrics/i18n.enum.resolve` | 文案解析耗时（Micrometer Timer） |

```bash
curl -s "http://localhost:8164/enum-desc"
# {"code":200,"msg":"success","data":"状态：Success | 类型：Payment"}

curl -s "http://localhost:8164/enum-desc?lang=zh-CN"
# {"code":200,"msg":"success","data":"状态：成功 | 类型：支付"}

curl -s "http://localhost:8164/enum-desc-param?operate=pay&orderNo=20260107001&amount=99&lang=zh-CN"
# {"code":200,"msg":"success","data":"操作pay成功，订单号：20260107001 | 支付金额：99 元"}

curl -s "http://localhost:8164/enum-exception?lang=zh-CN"
# {"code":500,"msg":"参数格式错误","data":null}

curl -s "http://localhost:8164/actuator/metrics/i18n.enum.resolve"
# {"measurements":[{"statistic":"COUNT","value":13.0},{"statistic":"TOTAL_TIME","value":0.003484607},...],"name":"i18n.enum.resolve"}
```

## 4. 类与约定

```
org.asura.i18n
├── enums/        I18nEnum（接口默认方法）、BusinessStatusEnum、BusinessTypeEnum、CommonErrorEnum
├── config/       I18nConfig（LocaleResolver bean）、LangParameterLocaleResolver、I18nResponseHeaderFilter、NonWebI18nConfig
├── startup/      EnumCodeValidator（启动校验编码）
├── service/      AsyncI18nService（@Async 取文案）
├── utils/        I18nEnumUtils（静态入口 + Timer）、Result（record）
├── exception/    BusinessException、GlobalExceptionHandler
└── controller/   EnumI18nController
```

约定：

- 枚举实现 `I18nEnum`，`getMessageCode()` 返回资源 key，不要自己拼文案
- 资源 key 统一 `enum.<域>.<值>`，带参数的加 `.param` 后缀
- 三份资源文件（默认 / en_US / zh_CN）的 key 必须完全一致，有测试在查

## 5. 关键实现说明

**为什么 `spring.messages.basename` 不能带 `classpath:` 前缀**：`MessageSourceAutoConfiguration` 的 `ResourceBundleCondition` 会把它拼成 `classpath*:classpath:i18n/messages.properties` 做存在性检查，检查不过就整个自动配置被跳过，容器里只剩一个空的 `DelegatingMessageSource`，所有文案都取不到。写 `i18n/messages` 才对。

**为什么不用自定义 `MessageSource`**：原 `I18nConfig` 手写 `ReloadableResourceBundleMessageSource` 写死了 `classpath:i18n/messages` 与 `cacheSeconds(3600)`，把 `spring.messages.*` 全部盖掉——传 `--spring.messages.basename=...` 毫无反应，dev 的 `cache-duration: 0s` 从来没生效。现在只留 `LocaleResolver` bean。

**为什么耗时统计用 Micrometer 而不是切面**：原 `I18nMonitorAspect` 的切点是 `execution(* I18nEnumUtils.getDesc(..)) || execution(* I18nEnum.getDesc(..))`，两个都是 static / default 方法，Spring AOP 基于代理只能拦实例方法。实测 DEBUG 级别连打三次接口，一条耗时日志都没有。现在用 `Timer.record(...)`，没有 actuator 时 `MeterRegistry` 注入为空，只是不计时。

**静态方法怎么拿到 `MessageSource`**：枚举常量不能注入容器，所以 `I18nEnumUtils` 用「单例把自己放进静态字段」的方式（`@PostConstruct` 里 `instance = this`）。容器没启动时 `instance` 为 null，原样返回 code，不抛异常。

**每条响应都要标语言、并声明它随 `Accept-Language` 变化**：`I18nResponseHeaderFilter` 加两个头——
`Vary: Accept-Language` 和 `Content-Language: zh-CN`。同一个 URL 会返回不同语言的 body，但浏览器磁盘缓存、
nginx 的 `proxy_cache`、CDN 都只按 URL 做缓存键：第一个中文客户端把 `{"code":404,"msg":"路径不存在：/x"}`
缓存下来，英文客户端之后拿到的就是中文。这个错**只在有缓存的环境里出现**，本地 `curl` 永远复现不出来。

用 Filter 不用拦截器：`HandlerInterceptor#postHandle` 在 `@ExceptionHandler` 处理 404/500 时不执行，
而这恰恰是最需要标语言的地方；`afterCompletion` 又太晚，`Content-Length` 已写好，头改不动了。
`Vary` 用追加而不是覆盖，已有 `Accept-Encoding` 时不能丢掉。

**非 Web 线程的 Locale**：`LocaleContextHolder` 底层是不可继承的 `ThreadLocal`。正确做法两种，本模块用第一种：

- 显式把 Locale 当参数传，在任务内部 `I18nEnumUtils.withLocale` 包一层（`AsyncI18nService`）
- 用 inheritable context：只对**新建**线程有效，线程池线程是复用的，会继承到上一个任务的残留 Locale，不可靠

`NonWebI18nConfig.wrap(runnable, name)` 把 `LocaleContextHolder.setLocale(...)` 放进新线程的 `run()` 第一行——不能在 `setThreadFactory` 的 lambda 里直接设，那个 lambda 是在**创建线程的线程**上执行的，设的是调用方的 ThreadLocal。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | `8164` | 可用 `SERVER_PORT` 覆盖 |
| `spring.messages.basename` | `i18n/messages` | 不能带 `classpath:` 前缀 |
| `spring.messages.cache-duration` | `3600s` | dev profile 为 `0s` |
| `spring.messages.use-code-as-default-message` | `false` | 缺 key 直接报错，不静默返回 code |
| `asura.i18n.heartbeat-ms` | `60000` | 演示用定时任务间隔 |
| `management.endpoints.web.exposure.include` | `health,info,metrics` | 让耗时指标可见 |

## 7. 测试

```bash
mvn -B -pl asura-i18n -am test                      # 85 条单测
mvn -B -pl asura-i18n -am verify -Pintegration      # + 14 条集成
```

行覆盖 **248/248 = 100%**，分支 **70/70 = 100%**，方法 **88/88**，类 **17/17**（`verify -Pcoverage` 跑 JaCoCo）。

单测（不起容器、不起 Tomcat）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `MessageBundleTest` | 5 | 直接读三份 properties：key 集合一致、没有问号乱码、中文资源确实是中文、英文与默认一致、占位符索引没丢 |
| `LangParameterLocaleResolverTest` | 17 | 参数优先、`Accept-Language` **按 q 权重取最优**（不是按书写顺序）、缺 q 视为 1.0、同权重保留先出现者、`q=0` 跳过、畸形 `q` 当没写、空白头/空参数回落 en、`zh-TW` 落 `zh_CN`、`"-"`/`"--"` 之类的畸形 `lang` 返回 null 而不抛异常、`setLocale` 不写 session 也不写 ThreadLocal |
| `I18nEnumTest` | 13 | 跟随 `LocaleContextHolder`、占位符填充、`getDesc(Locale)` 真的生效且不污染调用线程、null Locale / null code 抛 NPE、缺 key 与全问号文案都判为无效编码、未标注 `httpStatus()` 的枚举默认 500 |
| `I18nEnumUtilsTest` | 12 | 单例未初始化时原样返回 code、有/无 `MeterRegistry` 两条计时路径、`getDescList` 过滤 null、`withLocale` 执行后恢复原 Locale、解析异常吞掉返回 code |
| `EnumI18nControllerTest` | 8 | 六个端点的返回值；`/enum-desc-param` 三参填占位符；`/enum-desc-lang` 传 `null`/`ja` 落默认；异常端点抛 `BusinessException` |
| `NonWebI18nConfigTest` | 5 | `wrap` 在**新线程**里设 Locale、scheduler 的池大小与前缀、`awaitTerminationSeconds(30)`、async executor 已 `initialize()` |
| `EnumCodeValidatorTest` | 4 | 全通过时打 info、`findMissing` 文案格式、缺文案时抛 `IllegalStateException` |
| `GlobalExceptionHandlerTest` | 6 | 业务异常按当前 Locale 重取文案、**HTTP 状态码真的是 400/404/405/409/415/500**（不是只写在 body 的 code 里）、体里的 code 与状态码一致、405/404 的文案跟着 Locale 走 |
| `AsyncI18nServiceTest` | 2 | `withLocale` 内取文案、返回值已完成 |
| `BusinessExceptionTest` | 3 | 只给枚举时 code 取枚举的 `httpStatus()`（`PARAM_ERROR` 是 400 不是 500）、显式 code 优先、`errorEnum` 保留 |
| `ResultTest` | 2 | `success` 固定 200/"success"，`error` 的 data 为 null |
| `I18nConfigTest` | 1 | 只定义 `localeResolver`，不抢 Boot 的 `MessageSource` 自动配置 |
| `I18nResponseHeaderFilterTest` | 4 | 无 `Vary` 时设成 `Accept-Language`、已有 `Vary` 时**追加而不覆盖**、已有 `accept-language`（大小写不同）不重复追加、空白 `Vary` 视为没有；`Content-Language` 跟随 `lang` 参数 / `Accept-Language` / 默认 en |
| `AsuraI18nApplicationTest` | 3 | 上下文装配、`@SpringBootApplication` 存在、`main` 委托 `SpringApplication.run` |

集成：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `I18nEndpointsIT` | 14 | 默认英文、`?lang=zh-CN` 中文、`Accept-Language` 中文、**按 q 权重选语言**、占位符填充无残留、批量列表、异常提示跟随语言且是 **HTTP 500**、缺参是 **HTTP 400**、`?lang=-` 畸形不 500、显式语言、`@Async` 线程、**200 与 404 的响应都带 `Vary: Accept-Language` 和 `Content-Language`** |

`AsuraI18nApplicationTest.mainDelegatesToSpringApplication` 用 `mockStatic(SpringApplication)` 并
`same(args)` 断言同一个数组被透传——`main` 里手写 `SpringApplication.run(X.class)` 不传 args
（启动参数全丢）是这类骨架最常见的改坏方式，而它跑起来照样能起服务。

## 8. 踩过的坑

1. **中文资源整份是问号**。`file` 命令显示 `ASCII text`、272 字节，连注释都是 `????`。而启动校验一直是「全部通过」，因为 `isCodeValid()` 只判断「文案 != code」，`??` 也通过。现在 `isCodeValid` 额外排除全问号，`MessageBundleTest` 直接对文件断言。
2. **`basename: classpath:i18n/messages` 让整个自动配置失效**。表现为启动即 `NoSuchMessageException`，堆栈里是 `DelegatingMessageSource.getMessage`。
3. **`ThreadPoolTaskExecutor not initialized`**。`AsyncConfigurer` 返回的 executor 不是 Spring bean，容器不会替它调 `afterPropertiesSet()`，必须自己 `initialize()`。漏了这行，第一次调 `@Async` 报 `IllegalStateException`，被异常处理器兜成「系统繁忙」，看起来像业务错误。
4. **不提供 `TaskScheduler` bean 时 `@Scheduled` 用的是 Spring 自建的 `scheduling-1`**。实测补上之前，日志里打的是 `scheduling-1` 加 JVM 默认的 `zh_CN_#Hans`——`@Scheduled` 根本没走这个类配的 threadFactory。现在显式提供 `ThreadPoolTaskScheduler`，日志里是 `scheduled-i18n-task` / `zh_CN`。
5. **`getDesc(Locale)` 原来先恢复 Locale 再取文案**：`withLocale(locale, this::getDesc)` 之后 `return this.getDesc()`，取文案时 Locale 已经被还原，指定语言完全无效。
6. **`"-".split("-")` 返回的是空数组，不是 `[""]`**。`tag.split("-")[0]` 在 `?lang=-`、`?lang=--` 上直接
   `ArrayIndexOutOfBoundsException`，被兜底处理器包成 500。已改成 `indexOf('-') + substring`，没有数组就没有越界。
   （用 jshell 实测过：`"-".split("-").length == 0`、`"--"` 同样是 0。）
7. **`BusinessException` 单参构造器把参数错报成了 500**。`new BusinessException(CommonErrorEnum.PARAM_ERROR)`
   走的是写死的 `DEFAULT_CODE = 500`，`GET /enum-exception` 实测返回 HTTP 500 + `code:500`，文案却是"参数格式错误"——
   调用方看到 500 会重试，监控会告警，而问题在请求本身。状态码现在上收到枚举（`I18nEnum#httpStatus()`，
   默认 500，`CommonErrorEnum` 逐条标 400/404/405/415/500），异常和处理器都读同一处。
8. **`NoResourceFoundException` 会让"URL 写错"变成 500**。`GET /nope` 实测是 500「系统繁忙」，
   因为它继承 `ServletException`，没被显式接住就落进 `Exception` 兜底。同类还有 `HttpMediaTypeNotSupportedException`（415）。
   现在两条都显式接住了；本模块没有接收请求体的接口，415 在真端口上打不出来（先被判 405），只有单测钉住形状。
9. **硬编码中文的 405 文案在一个 i18n 模块里很扎眼**。原实现 `"请求方法不支持：" + method`，
   带 `Accept-Language: en` 依旧回中文。现在走资源 key `enum.error.method`（`{0}` 填方法名），
   404/415 同理（`enum.error.path-not-found`、`enum.error.media-type`）。
10. **`Accept-Language` 的 `q` 是权重，不是装饰**。原实现按书写顺序取第一个能匹配的，于是
   `en;q=0.1,zh-CN;q=0.9` 返回 en——和客户端的意思正好相反。现在按 RFC 9110 §12.5.4 取权重最高者，
   缺 q 视为 1.0，同权重保留先出现者，`q=0` 仍然跳过。
8. **`@ExceptionHandler` 返回裸对象时 HTTP 状态是 200**。类注释写着「状态码必须是 400/405，否则调用方会
   当成服务端故障去重试」，但四个方法都返回 `Result`，响应行一直是 200——网关和客户端看到 200 就当成功。
   改成 `ResponseEntity.status(code).body(...)` 后，体里的 `code` 与响应行状态码一致。
9. **`Locale.getDefault()` 在本机是 `zh_CN_#Hans`**（JDK 21+ CLDR 的 script 扩展），资源仍能正常回退到 `messages_zh_CN`。而 `Locale.of("zh","CN").toString()` 是 `zh_CN`，测试断言看的是后者。
7. **8080 可能被别的项目占着**。原模块没有 `server.port`，实测被另一个项目的 surefire 进程占用，启动直接 `Port 8080 was already in use`。现在固定 8164。
10. **响应随 `Accept-Language` 变语言，但没告诉任何缓存这件事**。同一个 URL，`curl -H 'Accept-Language: en'`
    与 `-H 'Accept-Language: zh-CN'` 拿到的是 `"状态：Success"` 和 `"状态：成功"`，而响应头里只有
    `Content-Type`——没有 `Vary`，也没有 `Content-Language`。浏览器磁盘缓存、`proxy_cache`、CDN 全都按 URL
    做缓存键，于是第一个中文客户端的响应会被原样发给英文客户端。这个错只在「中间有缓存」时出现，
    本地直连永远复现不出来，所以最容易被漏掉。现在 `I18nResponseHeaderFilter` 给每个响应（含 404）加
    `Vary: Accept-Language` 与 `Content-Language`。
