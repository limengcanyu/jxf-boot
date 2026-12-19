# asura-knife4j

演示 knife4j 4.5.0 在 **Spring Boot 4 + springdoc 3.2.1** 上的真实可用范围：UI 能用，服务端增强不能用，以及不能用的时候报的到底是什么错。

这个模块的价值不在业务接口，而在"版本组合的边界在哪"——接口只是承载 `@Tag` / `@Operation` / `@Parameter` / `@ApiResponse` / `@Schema` 五种注解的壳。

## 1. 这个模块解决什么问题

Spring Boot 4 把 springdoc 推到 3.x，而 knife4j 还停在按 springdoc 2.x 编译的 4.5.0。于是出现一个很容易被误判的状态：

- 应用启动完全正常，`/doc.html` 打得开，页面框架也在；
- 打开文档列表却是空的，或者 `/v3/api-docs` 直接 500；
- 报的是 `NoSuchMethodError`，不是任何配置能修的错。

> **本机实测的结论**（Java 25 + Boot 4.2 + springdoc 3.2.1 + knife4j 4.5.0）：
> `knife4j.enable=false`（默认）时一切正常：`/v3/api-docs` 200、`/doc.html` 200、`/v3/api-docs/swagger-config` 200。
> `knife4j.enable=true` 时 `/v3/api-docs` **必然 500**：
>
> ```
> NoSuchMethodError: 'java.util.List org.springdoc.core.properties.SpringDocConfigProperties.getGroupConfigs()'
> ```
>
> 因为 knife4j 4.5.0 的 `Knife4jOpenApiCustomizer.addOrderExtension()` 按
> `getGroupConfigs()Ljava/util/List;` 调用，而 springdoc 3.2.1 里这个方法的返回值已经变成 `Set`。
> **Maven Central 上 knife4j 最新就是 4.5.0，没有官方声称支持 springdoc 3.x 的版本**，
> 所以这不是"升级一下就好"的问题，是"等上游"或"换官方 springdoc"的二选一。
>
> 本模块选择保留 UI、关掉增强，并把这条限制写成可验证的断言。

整改前：405 行、只有 `contextLoads` 一条测试；端口 8080（本机被占）；两个字段完全相同的响应信封类 `Rest` / `RestMessage` 并存；`logging.level.com.spring.boot.knife4j=DEBUG` 指向一个根本不存在的包；三个 controller 的演示全是复制粘贴的空壳。

## 2. 运行

```bash
mvn -pl asura-knife4j -am -DskipTests=true clean package
java -jar asura-knife4j/target/asura-knife4j-1.4.0-SNAPSHOT.jar
```

端口 **8177**，原来 8080（被本机一个 surefire 进程常驻占用）。

打开 `http://localhost:8177/doc.html` 看 knife4j 的 UI，`http://localhost:8177/v3/api-docs` 看原始 OpenAPI JSON。

**不要加 `--knife4j.enable=true`**，理由见第 5 节。真想复现故障时可以加，`/v3/api-docs` 会立刻 500。

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `GET /doc.html` | knife4j UI |
| `GET /v3/api-docs` | OpenAPI 3.1 文档 |
| `GET /v3/api-docs/swagger-config` | UI 拿文档地址用，**关掉 swagger-ui 就没了** |
| `POST /api/response/person` | 创建人员，`@Valid` 校验 + 回显入参 |
| `PUT /api/response/person` | 更新人员，演示业务异常 → 400 |
| `GET/POST/PUT/DELETE /api/methods/profile` | 同一路径四个 method，验证文档是否按 method 拆分 |
| `GET /api/test/path/{id}` | `@PathVariable` |
| `GET /api/test/query?keyword=&page=&size=` | `@RequestParam` + 默认值 |
| `GET /api/test/header` | `@RequestHeader` |
| `POST /api/test/body` | `@RequestBody`（JSON） |
| `POST /api/test/form` | `@ModelAttribute`（表单） |
| `GET /actuator/health` | 只暴露 health/info |

实测：

```bash
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8177/v3/api-docs      # 200
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8177/doc.html         # 200
curl -s http://localhost:8177/v3/api-docs/swagger-config
# {"configUrl":"/v3/api-docs/swagger-config",...,"url":"/v3/api-docs","validatorUrl":""}

# 同一路径四个 method 各自独立
for m in GET POST PUT DELETE; do curl -s -X $m http://localhost:8177/api/methods/profile; echo; done
# {"code":0,"data":"GET","message":"操作成功","success":true}
# {"code":0,"data":"POST",...}  {"code":0,"data":"PUT",...}  {"code":0,"data":"DELETE",...}

# 统一信封 + 状态码分开
curl -s -o /dev/null -w "%{http_code}\n" -X POST -H 'Content-Type: application/json' \
     -d '{"name":"张三"}' http://localhost:8177/api/test/body        # 400
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8177/api/not-exists   # 404
curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8177/api/test/body    # 405
```

## 4. 类与约定

```
org.asura.knife4j
├── AsuraKnife4jApplication   只做启动
├── config/OpenApiConfig      声明 OpenAPI（标题/描述/servers），不碰分组
├── controller/
│   ├── ApiResponseController /api/response，演示 @ApiResponses + 校验
│   ├── MethodController      /api/methods，一个路径四个 method
│   └── TestController        /api/test，五种参数绑定
├── dto/
│   ├── ApiResult             统一信封（泛型）
│   ├── PersonRequest         @Schema 演示 + @NotBlank
│   └── WorkExperience        嵌套数组元素
└── exception/                BusinessException + GlobalExceptionHandler
```

约定：

- **不声明 `GroupedOpenApi`**。分组会把文档拆成多个 `/v3/api-docs/{group}`，而在当前版本组合下这条路只会让"增强失败"更难定位。
- **`@Parameter` 必须写在方法参数上**，不要写在方法上。写在方法上时文档里它不归属任何位置，UI 里会显示成一个孤立参数。
- **响应一律 `ApiResult`**，业务码 0 表示成功；HTTP 状态码由异常出口决定，不靠 body 里的 code 表达成败。
- **`doc.html` / `webjars` 是静态资源**，MockMvc 测不到（不在 DispatcherServlet 映射里），只在 IT 里用真容器断言。

## 5. 关键实现说明

**`knife4j.enable=true` 为什么必然 500**

三步定位，都不需要猜：

1. `mvn dependency:tree` 显示 classpath 里只有 `springdoc-openapi-starter-webmvc-ui:3.2.1`，没有 2.x 残留——所以不是"版本打架"这种笼统说法。
2. `javap` 看 springdoc 3.2.1：`public java.util.Set<...GroupConfig> getGroupConfigs();`
3. `javap -c` 看 knife4j 4.5.0 的 `Knife4jOpenApiCustomizer.addOrderExtension()`：
   `invokevirtual org/springdoc/core/properties/SpringDocConfigProperties.getGroupConfigs:()Ljava/util/List;`

描述符里的 `List` 与 `Set` 对不上，`invokevirtual` 在链接阶段就抛 `NoSuchMethodError`。**返回类型是方法描述符的一部分**，这就是为什么换包版本、加 `exclusions` 都没用。

`customise()` 的第一句是 `if (!knife4jProperties.isEnable()) return;`，所以默认 false 时整段增强早返回，这就是"平时看着好好的"。真实请求下才会炸：

```
--knife4j.enable=true
curl /v3/api-docs  → 500
日志：NoSuchMethodError: 'java.util.List org.springdoc.core.properties.SpringDocConfigProperties.getGroupConfigs()'
```

**`doc.html` 依赖 `/v3/api-docs/swagger-config`，别关 swagger-ui**

为了消掉启动时那两条 `SpringDoc /v3/api-docs endpoint is enabled by default` 的 WARN，很自然会写 `springdoc.swagger-ui.enabled=false`。实测后果是 `/v3/api-docs/swagger-config` 变成 **404**——这个端点是随 swagger-ui 一起装配的，而 knife4j 的 UI 正是靠它拿文档地址。UI 页面能打开，但列表是空的，比 500 更难查。

现在配置里显式写 `springdoc.swagger-ui.enabled: true` 并留了注释，`ApiDocsTest.swaggerConfigAvailable` 钉住这条。

**统一信封合并**

原来 `Rest<T>` 和 `RestMessage`（`data` 是 `Object`）字段完全相同，`Rest.data()` 里还塞了一套 `errCode=8200` 的编码，全仓没有任何对应约定。合并成 `ApiResult<T>`，`ok(data)` / `fail(code, message)` 两个工厂，业务码 0 表示成功。

`Rest.java` 顶部还带着 "Zhejiang BYCDAO Technology" 的版权声明——它是从 knife4j 官方 demo 整段抄的，现在没了。

**`@RequestMapping` 不带 method 等于"什么方法都接"**

`MethodController` 原来只有一个 `@RequestMapping("/allMethod")`，任何 HTTP 方法都命中同一个方法，而它的 `@Operation` 写的是"针对相同 url，不同 method 类型未展示 bug"。一个 url 只挂一个方法，"同 url 多方法"的演示是空的。现在同一路径上挂了四个明确 method，`ApiDocsTest.sameUrlIsSplitByHttpMethod` 断言文档里 `.get/.post/.put/.delete` 四个键都存在。

**隐式参数绑定在文档里不存在**

`puttest(String code)` 不写 `@RequestParam` 也能跑（Spring 会按名字绑定查询参数），但 OpenAPI 里没有这个参数——文档和实际行为不一致，是"文档看起来对、照着调不通"的典型来源。现在所有参数都显式标注位置。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | `8177` | 原来 8080，被本机进程占用 |
| `knife4j.enable` | `false` | **必须 false**，true 会让 `/v3/api-docs` 500 |
| `springdoc.api-docs.path` | `/v3/api-docs` | |
| `springdoc.swagger-ui.enabled` | `true` | **不能关**，关了 `swagger-config` 404，UI 列表空 |
| `management.endpoints.web.exposure.include` | `health,info` | 不暴露 env/beans |
| `logging.level.org.asura.knife4j` | `DEBUG` | 原来是 `com.spring.boot.knife4j`，那个包不存在 |

配置文件从两个 `.properties`（`application.properties` 只有一行 `spring.profiles.active=dev`，真正的配置在 `application-dev.properties`）合并成一个 `application.yaml`，去掉了没有第二个 profile 的 `dev` 档。

## 7. 测试

```bash
# 纯单元（含 MockMvc，不启真实端口）：43 条
mvn -B -ntp -pl asura-knife4j -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
# 覆盖率：127/127 = 100%（分支 8/8，指令 446/446）
mvn -B -ntp -pl asura-knife4j -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify -Pcoverage -o
# 集成（RANDOM_PORT 真端口）：6 条，IT 归 failsafe，必须走 -Pintegration
mvn -B -ntp -pl asura-knife4j -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false -DskipITs=false verify -Pintegration -o
```

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `controller/ApiDocsTest` | 15 | api-docs 生成、同 url 四 method 都在、swagger-config、五种参数绑定、校验 400、业务异常状态码、404/405/415、PUT 回显且不覆盖自带工作经历、坏 JSON 400 固定文案、`workExperiences: null` 按未填处理、`?page=abc` 与缺参各 400 |
| `exception/GlobalExceptionHandlerTest` | 11 | 九个 handler 各自的状态码 + 信封 code + 文案；校验异常的两个分支（有字段错误 / 无字段错误）；`requiredType` 为 null 时不拼"合法的 null" |
| `exception/BusinessExceptionTest` | 3 | `badRequest` / `notFound` 的状态码与消息、通用构造器不丢 cause 为 null 的事实 |
| `dto/ApiResultTest` | 5 | `ok` / `fail` 两个工厂、默认值（`success=true`）、四个 setter、`ok(null)` |
| `dto/WorkExperienceTest` | 3 | 全参构造、无参构造 + setter、空实例 |
| `dto/PersonRequestTest` | 3 | `workExperiences` 默认是空列表、三个 setter、显式置 null 归一成空列表 |
| `AsuraKnife4jApplicationTest` | 3 | `@SpringBootApplication`、构造器、`main` 把主类与 args 原样传给 `SpringApplication.run` |
| `AsuraKnife4jIT` | 6 | 真容器：api-docs、swagger-config、doc.html 与 webjars 可取、四 method 独立、actuator 收紧、doc.html 引用的 JS 能取到 |

`ApiDocsTest.sameUrlIsSplitByHttpMethod` 是这个模块最该抄的一条：它断言的不是"路径存在"，而是"这个路径下 get/post/put/delete 四个键都存在"。只断言路径存在的话，退回成单个 `@RequestMapping` 也能过——而这正是整改前的状态。

`AsuraKnife4jIT.docHtmlResourcesReachable` 从 `doc.html` 里正则抠出 `webjars/js/app.*.js` 再请求一次，用来区分"静态页在"和"静态页引用的资源也在"。

本模块不碰数据库/MQ/Redis，**不需要 Testcontainers**，跑完不会有 `label=org.testcontainers=true` 的容器残留。

补测时踩到的两个点：

1. **`HttpMessageNotReadableException` 没有单参构造器**。它要求 `(String message, HttpInputMessage)` 或
   `(String, Throwable, HttpInputMessage)` 成对给；纯单元只想验证出口行为时，把 `HttpInputMessage` 传 null 即可
   （handler 只读 message）。同理 `HttpMediaTypeNotSupportedException` 用 `(MediaType, List<MediaType>)`，
   `NoResourceFoundException` 用 `(HttpMethod, String, String)`。
2. **`MethodArgumentNotValidException` 能纯单测造出来**：`BeanPropertyBindingResult` + 手搓 `FieldError`
   + `new MethodParameter(带 1 个参数的方法, 0)`。注意 `MethodParameter(method, 0)` 要求该方法确实有第 0 个参数，
   拿 `String.class.getMethod("equals", Object.class)` 这种"借来的方法"最省事；无字段错误的场景直接给空 bindingResult，
   正好覆盖"请求参数不合法"的兜底分支。

## 8. 踩过的坑

- **knife4j 4.5.0 与 springdoc 3.2.1 的方法描述符不兼容**：`getGroupConfigs()` 从 `List` 变 `Set`，`invokevirtual` 直接 `NoSuchMethodError`。
- **knife4j 没有支持 springdoc 3.x 的版本**：Maven Central 上最新是 4.5.0，`4.6.0` 不存在。所谓"升级 knife4j 就好"不成立。
- **默认 `knife4j.enable=false` 掩盖了故障**：启动正常、`/doc.html` 200，只有真正请求文档时才炸。
- **`springdoc.swagger-ui.enabled=false` 会打断 knife4j UI**：`swagger-config` 404，页面打开但列表为空。
- **`@Parameter` 挂在方法上等于白写**：文档里它不归属任何参数位置，必须挂在参数上。
- **`@RequestMapping` 不带 method**：所有 HTTP 方法都命中，演示"多 method"时一个路径只能看到一个操作。
- **隐式参数绑定不进文档**：`String code` 不写 `@RequestParam` 能跑，但 OpenAPI 里没有它。
- **`logging.level.com.spring.boot.knife4j`**：包名是抄 demo 留下的，实际包是 `org.asura.knife4j`，这条配置从来没生效过。
- **两个字段完全相同的信封类并存**：`Rest<T>` 与 `RestMessage`，加一套没有出处的 `errCode=8200`。
- **端口 8080 被占**：改 8177。
- **静态资源在 MockMvc 下 404**：`/doc.html` 不在 DispatcherServlet 映射里，只能在 IT 里用 `RANDOM_PORT` 断言。
- **`"workExperiences": null` 让同一种报文在两条路上一个 200 一个 500**：DTO 原样存 null，展开经历的接口直接 NPE。
  列表字段的 setter 应当把 null 归一成空列表，"没填"和"填 null"在 JSON 里没有区别。
- **`MethodArgumentTypeMismatchException` / `MissingServletRequestParameterException` 不是校验异常**：
  `@Valid` 的 `MethodArgumentNotValidException` 有 handler 不代表它们有；缺了就是 `Exception` 兜底 500。
  注意 knife4j 这类"文档演示"模块最容易漏，因为演示接口平时只用手写好的合法参数调。
- **既有测试会把 bug 钉成契约**：`settingNullListIsAllowed` 断言的就是 `getWorkExperiences() == null`，
  修 bug 时必须连它一起改，否则测试反而拦住修复。