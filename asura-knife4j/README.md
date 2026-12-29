# asura-knife4j

演示 knife4j **5.0.0 的 Boot 4 专用 starter** 在 **Spring Boot 4.2 + springdoc 3.3.x** 上的真实可用范围：
UI 能用、服务端增强也能用。这个结论是换过 artifact 才拿到的，不是升个版本号就来的（见第 5 节）。

这个模块的价值不在业务接口，而在"版本组合的边界在哪"——接口只是承载 `@Tag` / `@Operation` / `@Parameter` / `@ApiResponse` / `@Schema` 五种注解的壳。

## 1. 这个模块解决什么问题

Spring Boot 4 把 springdoc 推到 3.x。knife4j 4.5.0 是按 springdoc 2.x 编译的，装到这套组合上会出现一个很容易被误判的状态：

- 应用启动完全正常，`/doc.html` 打得开，页面框架也在；
- 打开文档列表却是空的，或者 `/v3/api-docs` 直接 500；
- 报的是 `NoSuchMethodError`，不是任何配置能修的错。

> **4.5.0 时代的历史结论**（Java 25 + Boot 4.2 + springdoc 3.3.0 + knife4j 4.5.0）：
> `knife4j.enable=false`（默认）时一切正常：`/v3/api-docs` 200、`/doc.html` 200、`/v3/api-docs/swagger-config` 200。
> `knife4j.enable=true` 时 `/v3/api-docs` **必然 500**：
>
> ```
> NoSuchMethodError: 'java.util.List org.springdoc.core.properties.SpringDocConfigProperties.getGroupConfigs()'
> ```
>
> 因为 `Knife4jOpenApiCustomizer.addOrderExtension()` 按 `getGroupConfigs()Ljava/util/List;` 调用，
> 而 springdoc 3.x 里这个方法返回 `Set`。当时 Maven Central 上最新就是 4.5.0，只能"等上游"。
>
> **上游 2026-12 发了 5.0.0，并且给 Boot 4 单独出了 starter**（`knife4j-openapi3-boot4-spring-boot-starter`，
> 按 springdoc 3.3.0 编译），本模块随即换过去，`knife4j.enable` 恢复成 `true` 并由 IT 钉住。

整改前：405 行、只有 `contextLoads` 一条测试；端口 8080（本机被占）；两个字段完全相同的响应信封类 `Rest` / `RestMessage` 并存；`logging.level.com.spring.boot.knife4j=DEBUG` 指向一个根本不存在的包；三个 controller 的演示全是复制粘贴的空壳。

## 2. 运行

```bash
mvn -pl asura-knife4j -am -DskipTests=true clean package
java -jar asura-knife4j/target/asura-knife4j-1.6.10-SNAPSHOT.jar
```

端口 **8177**，原来 8080（被本机一个 surefire 进程常驻占用）。

打开 `http://localhost:8177/doc.html` 看 knife4j 的 UI，`http://localhost:8177/v3/api-docs` 看原始 OpenAPI JSON。

`knife4j.enable=true` 现在是**默认值**，也是本模块要演示的重点：增强开着时 `/v3/api-docs` 必须仍能生成（`AsuraKnife4jIT.apiDocsGenerated` 钉住）。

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
| `POST /api/test/form` | `@ModelAttribute`（表单），文档里声明为 urlencoded 请求体 |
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

- **不声明 `GroupedOpenApi`**。分组会把文档拆成多个 `/v3/api-docs/{group}`，UI 与增强都要跟着处理分组配置，演示"最小可用组合"时没必要引入这层复杂度。
- **`@Parameter` 必须写在方法参数上**，不要写在方法上。写在方法上时文档里它不归属任何位置，UI 里会显示成一个孤立参数。
- **响应一律 `ApiResult`**，业务码 0 表示成功；HTTP 状态码由异常出口决定，不靠 body 里的 code 表达成败。
- **`doc.html` / `webjars` 是静态资源**，MockMvc 测不到（不在 DispatcherServlet 映射里），只在 IT 里用真容器断言。

## 5. 关键实现说明

**升 5.0.0 换的是 artifact，不是版本号**

只把 `4.5.0` 改成 `5.0.0` 是不对的：`knife4j-openapi3-jakarta-spring-boot-starter` 这条线在 5.0.0 里
仍然传递 `springdoc 2.10.2`（父 pom 里 `springdoc.boot3.version`），装到 Boot 4 上会和 BOM 顶出来的
springdoc 3.3.0 打架。5.0.0 新增的是另一条坐标：

```
com.github.xiaoymin:knife4j-openapi3-boot4-spring-boot-starter:5.0.0
  └─ org.springdoc:springdoc-openapi-starter-webmvc-ui:${springdoc.boot4.version} = 3.3.0
```

所以根 pom 的 dependencyManagement 与模块 pom 里换的都是 artifactId。判断"到底该用哪条线"的方法很简单：
看 knife4j 父 pom 里的 `springdoc.boot3.version` / `springdoc.boot4.version`，两者对应两个 starter。

历史故障的定位过程留档（4.5.0 时代，仍然值得记，因为换回 `-jakarta-` 那支就会复现）：

1. `mvn dependency:tree` 显示 classpath 里只有 `springdoc-openapi-starter-webmvc-ui:3.3.0`，没有 2.x 残留——不是"版本打架"这种笼统说法。
2. `javap` 看 springdoc 3.3.0：`public java.util.Set<...GroupConfig> getGroupConfigs();`
3. `javap -c` 看 knife4j 4.5.0 的 `Knife4jOpenApiCustomizer.addOrderExtension()`：
   `invokevirtual org/springdoc/core/properties/SpringDocConfigProperties.getGroupConfigs:()Ljava/util/List;`

描述符里的 `List` 与 `Set` 对不上，`invokevirtual` 在链接阶段就抛 `NoSuchMethodError`。**返回类型是方法描述符的一部分**，这就是为什么换包版本、加 `exclusions` 都没用。

**UI 从 Vue2 换成了 Next.js（5.0 的另一个大变化）**

4.5.0 的 `doc.html` 引的是 `webjars/js/app.<hash>.js`（Vue 2 + webpack）。5.0.0 的 UI 整体重写成
Next.js/React，入口仍是 `/doc.html`，但所有资源搬到 `webjars/knife4j/5/_next/static/**`，
HTML 里带着 `_next` 的 RSC 载荷。影响只有一处：原来"抓 `webjars/js/app.xxx.js` 再回取"的
静态资源断言必须改，`AsuraKnife4jIT.docHtmlResourcesReachable` 现在抓的是
`webjars/knife4j/5/_next/static/chunks/webpack-<hash>.js`。

**`doc.html` 依赖 `/v3/api-docs/swagger-config`，别关 swagger-ui**

为了消掉启动时那两条 `SpringDoc /v3/api-docs endpoint is enabled by default` 的 WARN，很自然会写 `springdoc.swagger-ui.enabled=false`。实测后果是 `/v3/api-docs/swagger-config` 变成 **404**——这个端点是随 swagger-ui 一起装配的，而 knife4j 的 UI 正是靠它拿文档地址。UI 页面能打开，但列表是空的，比 500 更难查。

现在配置里显式写 `springdoc.swagger-ui.enabled: true` 并留了注释，`ApiDocsTest.swaggerConfigAvailable` 钉住这条。

**`servers.url` 用相对地址，不拼 `localhost:端口`**

原来 `OpenApiConfig` 把 `${server.port}` 与 context-path 拼成 `http://localhost:8177` 写进文档。
这只在"本机、8177、浏览器直接访问"这一种情形成立：同事在局域网打开文档，"试一试"打到他自己的
localhost；挂在反代 / HTTPS 域名下，这个 `http://` 地址被浏览器按混合内容拦掉；
`server.port=0`（随机端口）时文档里干脆是 `http://localhost:0`——测试环境就是这个值，一眼能看出来。

OpenAPI 允许 `servers[].url` 是相对地址，Swagger UI 按"文档所在页面"解析。现在写 `"/"`，
上面几种情况都对，也顺手删掉了那段拼接与两个 `@Value`。

**控制器要声明 `produces = application/json`**

不声明时 springdoc 把每个响应的 content 写成 `*/*`，等于对调用方说"回什么都可能"：
按文档生成的客户端会退化成字符串类型、响应示例也不渲染。实现只回 JSON，文档就该这么写。
三个控制器在类级 `@RequestMapping` 上统一声明，避免逐个方法重复。

**统一信封合并**

原来 `Rest<T>` 和 `RestMessage`（`data` 是 `Object`）字段完全相同，`Rest.data()` 里还塞了一套 `errCode=8200` 的编码，全仓没有任何对应约定。合并成 `ApiResult<T>`，`ok(data)` / `fail(code, message)` 两个工厂，业务码 0 表示成功。

`Rest.java` 顶部还带着 "Zhejiang BYCDAO Technology" 的版权声明——它是从 knife4j 官方 demo 整段抄的，现在没了。

**`@RequestMapping` 不带 method 等于"什么方法都接"**

`MethodController` 原来只有一个 `@RequestMapping("/allMethod")`，任何 HTTP 方法都命中同一个方法，而它的 `@Operation` 写的是"针对相同 url，不同 method 类型未展示 bug"。一个 url 只挂一个方法，"同 url 多方法"的演示是空的。现在同一路径上挂了四个明确 method，`ApiDocsTest.sameUrlIsSplitByHttpMethod` 断言文档里 `.get/.post/.put/.delete` 四个键都存在。

**隐式参数绑定在文档里不存在**

`puttest(String code)` 不写 `@RequestParam` 也能跑（Spring 会按名字绑定查询参数），但 OpenAPI 里没有这个参数——文档和实际行为不一致，是"文档看起来对、照着调不通"的典型来源。现在所有参数都显式标注位置。

**`@ModelAttribute` 在文档里会变成一个 `in: query` 的 `request`**

不加说明时，springdoc 把表单对象当成"一个查询参数"，文档里长这样：

```json
"parameters": [{"name": "request", "in": "query"}]
```

调用方按文档填 `?request=...`，服务端按 form 字段绑定，结果 400——文档形状错了比没有文档更糟。
在方法上显式声明 `@RequestBody(content = @Content(mediaType = "application/x-www-form-urlencoded", schema = @Schema(implementation = PersonRequest.class)))`、
在参数上加 `@Parameter(hidden = true)` 关掉自动生成的参数，文档才和真实绑定一致（`ApiDocsTest.formDocumentedAsUrlEncodedBody` 钉住）。

**错误出口的三条补充**

| 场景 | 状态码 | 文案 | 改之前 |
| --- | --- | --- | --- |
| 缺必填请求头 `X-Client-Id` | 400 | `缺少请求头: X-Client-Id` | 500 `服务器内部错误`（`MissingRequestHeaderException` 落到兜底） |
| `Accept: text/plain` | 406 | `Accept 无法满足：该路径只提供 application/json` | 406 但**响应体是空的**（协商失败写不出体） |
| 多个字段都为空 | 400 | `tel 不能为空；name 不能为空`（全部列出） | 只回第一个字段，改完重提再被打回 |
| 路径不存在 | 404 | `接口不存在: /api/not-exists` | `接口不存在: api/not-exists`（少了前导斜杠，不能直接复制） |

406 那条要注意写法：handler 必须显式 `contentType(MediaType.APPLICATION_JSON)`。只 `ResponseEntity.status(406).body(...)`
的话，Spring 会拿客户端的 `Accept` 再协商这个错误响应本身，协商再次失败，最终写不出任何内容。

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
# 纯单元（含 MockMvc，不启真实端口）：50 条单元
mvn -B -ntp -pl asura-knife4j -o -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test
# 覆盖率：133/133 = 100%（分支 12/12，方法 65/65，类 10/10）
mvn -B -ntp -pl asura-knife4j -o -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify -Pcoverage
# 集成（RANDOM_PORT 真端口）：11 条集成，IT 归 failsafe，必须走 -Pintegration
mvn -B -ntp -pl asura-knife4j -o -DskipTests -DskipITs=false -Pintegration verify
```

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `controller/ApiDocsTest` | 17 | api-docs 生成、同 url 四 method 都在、swagger-config、五种参数绑定、**参数位置（path/query/header）与 `required`/`default`**、**表单声明为 urlencoded 请求体而非 `request` 参数**、校验 400、业务异常状态码、404/405/415、PUT 回显且不覆盖自带工作经历、坏 JSON 400 固定文案、`workExperiences: null` 按未填处理、`?page=abc` 与缺参各 400 |
| `exception/GlobalExceptionHandlerTest` | 14 | 十一个 handler 各自的状态码 + 信封 code + 文案；**多字段校验全部列出**；**缺请求头 400**；**406 带 JSON 体与显式 `Content-Type`**；404 文案的前导斜杠（带与不带两条）；校验异常的两个分支（有字段错误 / 无字段错误）；`requiredType` 为 null 时不拼"合法的 null" |
| `exception/BusinessExceptionTest` | 3 | `badRequest` / `notFound` 的状态码与消息、通用构造器不丢 cause 为 null 的事实 |
| `dto/ApiResultTest` | 5 | `ok` / `fail` 两个工厂、默认值（`success=true`）、四个 setter、`ok(null)` |
| `dto/WorkExperienceTest` | 3 | 全参构造、无参构造 + setter、空实例 |
| `dto/PersonRequestTest` | 3 | `workExperiences` 默认是空列表、三个 setter、显式置 null 归一成空列表 |
| `AsuraKnife4jApplicationTest` | 3 | `@SpringBootApplication`、构造器、`main` 把主类与 args 原样传给 `SpringApplication.run` |
| `AsuraKnife4jIT` | 11 | 真容器：api-docs、swagger-config、doc.html 与 webjars 可取、四 method 独立、actuator 收紧、doc.html 引用的 JS 能取到、**缺请求头 400 带信封**、**406 在真端口上仍有 JSON 体**、**404 文案带前导斜杠**、**`servers[0].url` 是相对地址 `/`**、**每个响应的 content 都是 `application/json` 而不是 `*/*`** |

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

- **knife4j 4.5.0 与 springdoc 3.3.0 的方法描述符不兼容**：`getGroupConfigs()` 从 `List` 变 `Set`，`invokevirtual` 直接 `NoSuchMethodError`。
- **"升级 knife4j 就好"在 2026-12 之前不成立**：当时 Central 上最新是 4.5.0，且它整条线都锁 springdoc 2.x。
- **5.0.0 要换 artifact 而不是版本号**：`-jakarta-` 那支升到 5.0.0 仍是 springdoc 2.10.2，必须改用
  `knife4j-openapi3-boot4-spring-boot-starter`（对应父 pom 里的 `springdoc.boot4.version` = 3.3.0）。
- **默认 `knife4j.enable=false` 会把故障藏起来**：启动正常、`/doc.html` 200，只有真正请求文档时才炸。所以现在配置里显式写 `true`，让 IT 每次都走到增强代码。
- **5.0 的 UI 是 Next.js 不是 Vue2**：静态资源断言不能再找 `webjars/js/app.*.js`，要抓 `webjars/knife4j/5/_next/static/**`。
- **`springdoc.swagger-ui.enabled=false` 会打断 knife4j UI**：`swagger-config` 404，页面打开但列表为空。
- **`@Parameter` 挂在方法上等于白写**：文档里它不归属任何参数位置，必须挂在参数上。
- **`@ModelAttribute` 不加说明就是一个 `in: query` 的 `request` 参数**：文档里看着"有个参数"，按它填必然 400；
  必须显式声明成 urlencoded 请求体，并把自动生成的参数 `@Parameter(hidden = true)` 掉。
- **406 不显式写 `Content-Type` 就是空体**：错误响应本身要参与协商，协商失败连错误信息都写不出去。
- **`MissingRequestHeaderException` 不在校验异常家族里**：`@RequestHeader` 缺头会落到 `Exception` 兜底，
  表现是调用方少传一个头、服务端回 500 并打一条"未预期异常"日志。
- **文档里的 `servers.url` 不要拼 `localhost:端口`**：换台机器、加个反代、端口随机，文档里的"试一试"
  就指向别处（随机端口时是 `http://localhost:0`），而页面本身看着完全正常。相对地址 `/` 才是同源。
- **不写 `produces` 的响应在文档里是 `*/*`**：生成客户端会退化成 `String`，示例也不渲染。
  这不是"文档小瑕疵"——调用方按它写代码会拿不到结构化数据。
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