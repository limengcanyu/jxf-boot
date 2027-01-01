# asura-basic

Spring 的三件基础设施在同一个进程里各演示一遍：**自定义注解 + 审计切面**、**四种 AOP 切面写法与执行顺序**、**两层参数校验 + 统一异常出口**。

## 1. 这个模块解决什么问题

这三件事几乎每个 Spring 项目都要用，但写法各有各的坑：

- 自定义注解怎么让它真的生效（切点表达式、`@annotation` 的绑定参数）；
- `@Before` / `@AfterReturning` / `@AfterThrowing` / `@Around` 四种通知什么时候触发、`@Order` 谁在外谁在内；
- 校验放在 Controller 层和放在 Service 层分别怎么触发、分组约束怎么才不被静默跳过、校验失败怎么变成统一的 JSON。

模块本身是"能跑通的参考实现"，不是通用框架。

> 整改前这个模块有**三个** `@SpringBootApplication`（annotation / aop / validation 各一个），
> 想用 `--spring.profiles.active` 切换。这件事做不到——profile 换的是配置，换不了启动类：
> jar 的 `mainClass` 只能配一个。实测 `java -jar --spring.profiles.active=annotation`
> 起来的是 `AsuraAopApplication`，端口按 8080 配、扫的却是 `org.asura.aop`，
> 而 8080 被本机另一个项目占着，直接 `Port 8080 was already in use` 启动失败。
> 三个演示里有两个等于不存在。

## 2. 运行

```bash
mvn -pl asura-basic -am -DskipTests=true clean package
java -jar asura-basic/target/asura-basic-1.6.11-SNAPSHOT.jar
# 端口 8174，三组演示都在这个进程里
```

## 3. 接口

| 接口 | 演示什么 |
| --- | --- |
| `GET /audit/add` | 带 `@OperationalAudit(type = ADD)` 的方法，日志里有类型名与耗时 |
| `GET /audit/update` | 另一种操作类型 |
| `GET /audit/slow` | 睡 1200 毫秒，触发"耗时超过 1000 毫秒"的 warn |
| `GET /aop/compute?tenantId=&companyId=&salaryMonth=` | 四层切面全走一遍，可观察顺序；三个参数都必填（`@NotBlank`），`salaryMonth` 还要 `yyyy-MM` |
| `GET /aop/compute/error` | service 抛异常，两组 `AfterThrowing` 都触发 |
| `POST /validation/validate` | Controller 层：`@Valid @RequestBody` |
| `POST /validation/save` | Service 层：进入方法前无框架校验，service 自己调 |

所有失败响应都是 `{"code", "msg", "data"}`，且 `code` 与 HTTP 状态码成对出现：

| 场景 | 状态码 | 例子 |
| --- | --- | --- |
| 字段校验失败（`@Valid`） | 400 | `名称不能为空；年龄不能为空` |
| 缺必填查询参数 | 400 | `缺少必填参数：companyId` |
| 查询参数为空串 | 400 | `租户不能为空` |
| 查询参数格式不对 | 400 | `薪资月份格式应为 yyyy-MM` |
| 字段超长 | 400 | `名称不能超过 64 个字符` |
| 参数类型不对 | 400 | `参数格式不正确：page` |
| 请求体不是合法 JSON | 400 | `请求体格式不正确，需要合法的 JSON` |
| Service 层分组校验失败 | 400 | `新增时不能指定 id` |
| 路径不存在 | 404 | `接口不存在：/no-such-endpoint` |
| 方法不支持 | 405 | `不支持 GET，该路径支持：[POST]` |
| Content-Type 不支持 | 415 | `不支持的 Content-Type：text/plain，请用 application/json` |
| Accept 无可用格式 | 406 | `只支持 JSON 响应，请把 Accept 头改为 application/json` |
| 其它异常 | 500 | `服务器内部错误`（堆栈只进日志） |

```bash
curl -s http://localhost:8174/audit/add
# {"code":200,"msg":"操作成功","data":"success"}

curl -s "http://localhost:8174/aop/compute?tenantId=T1&companyId=C1&salaryMonth=2020-01"
# {"code":200,"msg":"操作成功","data":"compute successfully"}

curl -s -X POST -H "Content-Type: application/json" -d '{}' http://localhost:8174/validation/validate
# HTTP 400 {"code":400,"msg":"名称不能为空；年龄不能为空","data":null}
```

## 4. 类与约定

```
org.asura.basic
├── AsuraBasicApplication             唯一启动类，扫 org.asura
├── dto/ApiResult                     record (code, msg, data)，统一响应体
├── audit/                            自定义注解 + 审计切面
│   ├── OperationalAudit              注解，type 是枚举
│   ├── OperationalType               枚举 ADD / UPDATE / DELETE，带中文 label
│   ├── OperationalAuditAspect        @Around，记录类型、耗时、慢调用告警
│   ├── AuditTargetService(+Impl)     被审计的示例方法
│   └── AuditController               /audit/**
├── aop/                              四种切面写法
│   ├── ControllerLayerAspect         @Order(-100)，拦整个 controller
│   ├── ControllerMethodAspect        @Order(-50)，拦单个方法 + args() 取参
│   ├── ServiceLayerAspect            @Order(-100)，拦整个 service
│   ├── ServiceMethodAspect           @Order(-50)，拦单个方法
│   ├── SampleController              /aop/**
│   └── SampleService(+Impl)
└── validation/                       两层校验
    ├── Person                        被校验对象，内嵌 Create 分组；name 有 64 字符上限
    ├── BeanValidator(+Impl)          非 Controller 层复用校验，groups 真的传下去
    ├── PersonService(+Impl)          保存前自己校验（Default + Create）
    ├── PersonController              /validation/**
    └── WebValidationExceptionHandler 校验失败 / 400 / 404 / 500 的出口
```

## 5. 关键实现说明

**一个进程装三组演示**

`@SpringBootApplication` 在 `org.asura.basic`，默认扫本包及子包，三个演示恰好都在下面。原来的三个启动类全删了，`spring-boot-maven-plugin` 的 `mainClass` 指向这里。

**`@Order` 决定"谁在外"**

同一批通知，order 值越小越靠外：进入时先执行，返回时后执行。所以 `-100` 的层切面在前、`-50` 的方法切面在后。实测顺序：

```
L1 around 前置 → L1 before → L2 around 前置 → L2 参数 → S1 进入 → S2 进入
→ S2 返回 → S1 返回 → L2 返回 → L2 around 返回值 → L1 返回 → L1 around 返回值
```

原来四个切面全是 `@Order(-100)`，同值之间顺序不确定，演示"执行顺序"却看不出顺序。

**`@Before` 的返回值没人要**

`ControllerMethodAspect.doComputeBeforeAdvice` 原来声明成 `@Before` 却 `return String`。`@Before` 通知没有返回值语义，Spring 直接丢弃——看着像"能改写返回值"，其实什么都没做。改回 `void`。

**审计日志必须是 info**

原来全程 `log.debug`，而 root 是 INFO，整个审计演示跑下来一行都看不到（和 `asura-logstash` 那个模块踩的是同一个坑）。操作审计是业务级事件，改 info；四个 AOP 演示切面仍用 debug，由 `application.yml` 里的 `logging.level.org.asura.basic: DEBUG` 打开——**级别由配置决定，代码不写死**。

**分组校验会跳过 Default 组**

`validator.validate(person, Create.class)` 只校验 Create 组，`@NotNull(name/age)` 这些 Default 组约束**整体不执行**。第一次写测试时踩到了：传 `{}` 到 `/validation/save` 居然返回"保存成功"。正确写法是把两组都传：

```java
beanValidator.validate(person, Default.class, Person.Create.class);
```

`BeanValidatorImpl` 原来声明了 `groups` 可变参数却调用 `validator.validate(object)`，把分组整个丢掉——所有分组约束静默失效，不报错。现在按是否传了 groups 分两条路。

**body 的 code 必须和 HTTP 状态码成对**

整改前 `GlobalExceptionHandler` 三个方法都 `return String`，HTTP 恒 200、body 是纯文本。改完又踩了一次同样的坑：`PersonController.save` 里 `return ApiResult.fail(400, msg)`，body 是 `{"code":400}` 而 HTTP 还是 200。现在返回 `ResponseEntity`，用 `badRequest()` 把状态码一起改掉。

**`required = true` 只保证参数在，不保证有值**

`@RequestParam` 默认 `required = true`，但它的语义只是"URL 里出现这个 key"。
`?tenantId=&companyId=&salaryMonth=` 三个都空着，改前照样 200 —— 一次跨租户边界、
月份为空的薪资计算就这么跑完了，日志里看不出任何异常。加 `@NotBlank` 才把"存在"变成"有值"，
`salaryMonth` 再加 `@Pattern` 挡住 `2020-13` 这种不存在的月份。

**controller 参数约束抛的是 `HandlerMethodValidationException`**

Spring Framework 6.1 起，controller 方法参数上的约束由框架内置校验处理，不需要类上写 `@Validated`，
抛出的异常是 `HandlerMethodValidationException`（`ResponseStatusException` 的子类），**不是**
`ConstraintViolationException`——后者只在走 AOP 方法校验（类上 `@Validated`）时出现。
两条都要接：只接后者的话，加了 `@NotBlank` 的请求会落到 `Exception` 兜底变成 500，
客户端对着一次参数写错的请求去查服务端故障。`ConstraintViolationException` 那条留着给非 controller 的 `@Validated` 类。

**406 不能用 `ResponseEntity<ApiResult>`**

`Accept: application/xml` 时没有任何转换器能写 JSON，框架抛 `HttpMediaTypeNotAcceptableException`。
如果处理器照样返回 `ResponseEntity<ApiResult>`，Spring 写响应时又要按 `Accept` 协商一次，
结果还是失败：`406` + `Content-Length: 0`——调用方拿到一个连状态码含义都没写的空响应。
正确做法是 body 预渲染成 `byte[]` 并显式给 `Content-Type: application/json`：
响应头里已有具体媒体类型时 Spring 直接拿它选转换器，不再走协商。

**`@Valid` 标在 service 接口的方法参数上是装饰**

`PersonService.save(@Valid Person person)`：方法参数校验需要类上有 `@Validated` 且经 Spring 代理调用，这里两个条件都不满足。真正起作用的是方法体里手工调的 `beanValidator.validate(...)`。去掉注解，避免"以为框架在校验"。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | `8174` | Web 端口，可用 `SERVER_PORT` 覆盖 |
| `logging.level.org.asura.basic` | `DEBUG` | 打开切面演示日志；生产环境改成 `INFO` 就只剩审计日志 |
| `management.endpoints.web.exposure.include` | `health,info,metrics` | 只开三个端点 |

已删除 `application.properties`：里面还留着 `spring.profiles.active=aop` 和 `spring.application.name=spring-boot-basic`
——前者激活一个根本不存在的 profile（启动日志固定打 `The following 1 profile is active: "aop"`，容易让人以为
真有一套 aop 配置在生效），后者把应用名从 `asura-basic` 改成了 `spring-boot-basic`（yml 里写的那份被覆盖）。
`.properties` 与 `.yml` 同时存在时 properties 优先，这类"两份配置互相覆盖"的问题从启动参数上看不出来。

更早还删过 `application-annotation.properties` / `application-aop.properties` / `application-validation.properties`：
三份文件除了端口号，主体都是抄 Boot 2 的 console pattern（`%clr`、`%pid`、`%wEx`），
`logging.level.com.spring.boot=DEBUG` 的包名也写错了（实际包是 `org.asura`），配了永远不生效。
## 7. 测试

```bash
mvn -B -pl asura-basic -am test                            # 61 条单元
mvn -B -pl asura-basic -am verify -Pintegration            # 21 条集成
```

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `AsuraBasicApplicationTest` | 4 | 是 Spring Boot 入口、扫描范围覆盖三组演示所在的 `org.asura`；构造器无副作用；`main` 把主类与 args 原样交给 `SpringApplication.run`；`main` 签名可打包启动 |
| `ApiResultTest` | 3 | `success` 固定 200/「操作成功」、无数据时 `data` 为 `null`、`fail` 的 code 由调用方给且 `data` 恒为 `null` |
| `AspectAdviceUnitTest` | 5 | Controller/Service 两层切面的进入与 around、`args(...)` 绑定到业务参数、两层 AfterThrowing 都收到通知且异常继续上抛 |
| `SampleEndpointsTest` | 4 | 控制器只做参数透传与打包、不自己抛异常、不吞 service 异常 |
| `OperationalTypeTest` | 3 | 四种操作类型都有中文名、与常量一一对应、注解的 `type` 无默认值 |
| `OperationalAuditAspectTest` | 5 | 正常返回透传、`name` 留空用「声明类.方法名」兜底、异常先记「异常结束」再抛原异常、超过 1000 毫秒额外 warn、正好 1000 毫秒不算慢 |
| `AuditTargetServiceImplTest` | 3 | 实现类正常返回固定文案、异常方法真的抛 `IllegalStateException`、慢调用睡够后返回 |
| `AuditControllerTest` | 3 | 新增/更新响应形状一致、慢调用不被控制器截断改写 |
| `BeanValidatorTest` | 9 | 合法、双字段缺失（分号拼接）、年龄越界中文文案、Default 组忽略分组约束、只传 Create 组跳过 Default、两组同传、`null` 对象、`groups` 传 `null` 等价于不传 |
| `PersonControllerTest` | 3 | Controller 层校验通过回显、保存成功 200、保存失败 400 且 msg 指到具体项 |
| `PersonServiceImplTest` | 2 | service 层成功与失败路径 |
| `WebValidationExceptionHandlerTest` | 15 | `@RequestBody` 400、表单绑定 400、方法参数约束 400、controller 参数约束（`HandlerMethodValidationException`）400、坏 JSON（不把原始报文回给调用方）、缺参点名、类型不匹配点名、405（方法不支持）、415（Content-Type 不支持）、406 必须带 JSON body、404 带完整路径、兜底 500 只给固定文案 |
| `PointcutDeclarationTest` | 2 | 四个 `@Pointcut` 表达式都能被 AspectJ 解析（写错就安静不生效）、切面能真的代理出 `SampleController`/`SampleService` |
| `AspectOrderIT` | 3 | 四层切面都执行、层切面在外/方法切面在内、异常链路触发两组 AfterThrowing |
| `AuditAspectIT` | 3 | 新增/更新各打自己的类型名、慢调用额外 warn 且接口仍成功 |
| `ValidationEndpointIT` | 15 | Controller 与 Service 两层拒绝/通过、分组约束生效、空串参数拒绝、月份格式拒绝、名称超长拒绝、406 带 body、非法 JSON、404 带完整路径、405 与方法不支持、415 与 Content-Type |

`AuditAspectIT` 与 `AspectOrderIT` 用 `OutputCaptureExtension` 抓日志断言。这个模块的产出就是日志，
只看接口 200 证明不了切面跑过——整改前四个切面全是 debug，接口照样 200，一行日志都没有。

## 8. 踩过的坑

- **profile 换不了启动类**：三个 `@SpringBootApplication` + profile 切换是行不通的组合，
  见第 1 节。多演示共存的正确做法是一个启动类 + 按包划分。
- **`@Order` 相同值顺序不确定**：四个切面都写 `-100` 时，"层切面在外"这个假设不成立。
- **`@Before` 返回值被丢弃**：声明 `String` 返回值不报错，但永远拿不到。
- **指定 groups 就只校验该组**：Default 组不会被隐式带上，见第 5 节。
- **`ApiResult.fail(400, ...)` 不改 HTTP 状态码**：body 与状态码必须成对，用 `ResponseEntity`。
- **`NoResourceFoundException` 不单独接住会变成 500**：路径不存在不是服务器故障。
  它的构造器是 `(HttpMethod, message, resourcePath)`，第三个参数才是路径，且 `getResourcePath()` 不带前导斜杠。
- **`HttpRequestMethodNotSupportedException` / `HttpMediaTypeNotSupportedException` 也要单独接**：
  两条同样是 `ServletException`/框架异常，落到 `Exception` 兜底就是 500。改前 `GET /validation/validate`
  与"不带 Content-Type 发 JSON"都回 500「服务器内部错误」，调用方会当服务故障重试。
- **`@RestControllerAdvice` 要写 `@Order(HIGHEST_PRECEDENCE)`**：兜底那条接的是 `Exception`，
  不抢在 Boot 的 problemdetails 处理器前面，框架异常的归属就不确定（本次表现就是 405/415 被兜成 500）。
- **`HttpMediaTypeNotSupportedException` 的单 String 构造器传的是 message**，`getContentType()` 仍是 `null`；
  要带类型必须用 `(MediaType, List<MediaType>)` 重载。
- **Boot 4 的 `TestRestTemplate` 要单独引依赖**：`spring-boot-resttestclient` + `spring-boot-restclient`，
  并在测试类上加 `@AutoConfigureTestRestTemplate`。
- **`@Valid` 用在 service 方法参数上不生效**：没有 `@Validated`、也没走代理。
- **`@RequestParam` 的 `required` 不管空串**：`?tenantId=` 算"参数存在"，方法照常执行。
  要挡住空值必须加 `@NotBlank`（`@NotNull` 只挡 `null`，空串照样过）。
- **Framework 6.1+ 内置方法校验抛 `HandlerMethodValidationException`**：
  不再需要 `@Validated`，但异常类型变了，只接 `ConstraintViolationException` 会漏成 500。
- **406 处理器返回 `ApiResult` 仍然是空 body**：协商已经失败，再让它协商一次结果一样；
  body 预渲染成 `byte[]` + 显式 `Content-Type` 才能落地。
- **`MethodValidationResult.create(...)` 造的是真对象**：测 `HandlerMethodValidationException`
  不用 mock 那个异常，拼一个 `ParameterValidationResult` 更接近真实调用。
