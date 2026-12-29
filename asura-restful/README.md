# asura-restful

一个能跑通的 RESTful 接口骨架：**统一响应体 + 统一异常出口 + 分页 + OpenAPI 文档 + 规范的状态码**。用户和订单两组资源，内存存储，没有数据库。

## 1. 这个模块解决什么问题

写 CRUD 接口时最容易"看起来能跑、实际处处是坑"的几件事，这里各摆一个正确写法：

- 分页参数越界不该是 500——翻过最后一页是正常操作；
- 统一响应体里 `code` 和 HTTP 状态码必须一致，`HTTP 200 + body code 204` 这种组合会让前端两套判断逻辑打架；
- `LocalDateTime` 的序列化格式不受 `spring.jackson.date-format` 控制；
- 异常兜底写 `@ExceptionHandler(Exception.class)` 会把 404 / 405 / 415 全变成 500；
- OpenAPI 文档要能被真正生成，光有 `/doc.html` 静态页不算。

模块是"参考实现"，不是通用框架。

> 整改前的三个实测故障：
>
> 1. `GET /api/users?page=999&size=10`（列表只有 2 条）返回 `{"code":500,"message":"系统内部错误"}`，
>    日志里是 `IllegalArgumentException: fromIndex(9980) > toIndex(0)` at `UserServiceImpl:92`。
>    `Math.max(0, fromIndex)` 只夹了下界，上界没人管。
> 2. `/api/v3/api-docs` 返回 500，`NoSuchMethodError: SpringDocConfigProperties.getGroupConfigs()`。
>    根因是 `knife4j-openapi3-jakarta-spring-boot-starter:4.5.0`——它针对 springdoc 2.x 编译，
>    却把传递依赖里的 springdoc 拉到了 3.2.1，方法签名对不上。`/api/doc.html` 静态页 200，但拉不到数据。
> 3. 配置里写着 `spring.jackson.date-format: yyyy-MM-dd HH:mm:ss`，接口实际返回
>    `"createdAt":"2026-12-11T10:10:09.75517"`。这个配置只作用于 `java.util.Date`。

## 2. 运行

```bash
mvn -pl asura-restful -am -DskipTests=true clean package
java -jar asura-restful/target/asura-restful-1.6.10-SNAPSHOT.jar
# 端口 8141，context-path 是 /api，所以所有路径都带 /api 前缀
```

Swagger UI：<http://localhost:8141/api/swagger-ui/index.html>

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `GET /users?page=&size=&sortBy=&sortDir=` | 分页列表，`size` 上限 100；`sortBy` 只收 `createdAt/username/email/status`，其他值 400 |
| `GET /users/{id}` | 详情，不存在 404 |
| `POST /users` | 创建，成功 201；用户名或邮箱重复 400（邮箱按大小写不敏感判重） |
| `PUT /users/{id}` | 局部更新，字段非空才改；`null` 表示不改，空白用户名与空串邮箱 400 |
| `DELETE /users/{id}` | 删除，成功 200 + `data: null` |
| `GET /orders?...` | 同上，另支持 `sortBy=orderNo/status/totalAmount`；`sortDir` 大小写都收，其他值 400 |
| `POST /orders` | 创建，订单号 `ORD+yyyyMMdd+6 位流水`，初始状态待支付；金额按 `DECIMAL(14,2)` 校验（最多 12 位整数、2 位小数） |
| `POST /upload` | 单文件上传，上限 `max-file-size=10MB`，超限 413、缺 `file` 部件 400 |
| `POST /upload-multiple` | 多文件上传，部分失败回 207 |
| `PATCH /orders/{id}/status?status=` | 状态流转走白名单：待支付→已支付/已取消、已支付→已发货/已取消、已发货→已完成；终态不可改，重复提交同一状态幂等成功 |
| `GET /health` | 服务标识 + 版本 + 服务器时间 |
| `GET /actuator/health` | 真实健康状态（`actuator`，只暴露 health/info） |
| `GET /v3/api-docs` | OpenAPI 3.1 文档 |

```bash
# 创建用户
curl -s -X POST http://localhost:8141/api/users \
  -H 'Content-Type: application/json' \
  -d '{"username":"zhangsan","email":"z@example.com","password":"password123"}'
# {"code":201,"message":"created","data":{"id":"...","nickname":"zhangsan","status":1,
#   "createdAt":"2026-12-11 10:51:17","updatedAt":"2026-12-11 10:51:17"},"timestamp":...}

# 翻过最后一页：200 + 空列表（整改前是 500）
curl -s "http://localhost:8141/api/users?page=999&size=10"
# {"code":200,"message":"success","data":{"data":[],"page":999,"size":10,"total":2,"pages":1}}

# 路径不存在：404 而不是 500
curl -s http://localhost:8141/api/nope
# {"code":404,"message":"接口不存在: /nope",...}

# 上传超过 10MB：413 而不是 500（整改前落到兜底分支，客户端以为服务端挂了）
head -c 11000000 /dev/zero > big.bin && curl -s -F "file=@big.bin" http://localhost:8141/api/upload
# {"code":413,"message":"上传文件超过大小限制","data":null,...}

# 忘了带 file 部件：400 并点名缺什么（整改前 500）
curl -s -X POST -F "other=x" http://localhost:8141/api/upload
# {"code":400,"message":"缺少文件参数: file",...}

# 邮箱换大小写算同一个：第二个请求 400
curl -s -X POST http://localhost:8141/api/users -H 'Content-Type: application/json' \
  -d '{"username":"case1","email":"Case@Test.com","password":"secret1"}'
curl -s -X POST http://localhost:8141/api/users -H 'Content-Type: application/json' \
  -d '{"username":"case2","email":"case@test.com","password":"secret1"}'
# {"code":400,"message":"邮箱已被注册","data":null,...}

# 更新成空白用户名：400（整改前 200，用户名字面变成三个空格）
curl -s -X PUT http://localhost:8141/api/users/$ID -H 'Content-Type: application/json' -d '{"username":"   "}'
# {"code":400,"message":"参数校验失败","data":{"username":"用户名不能全是空白字符"},...}

# 未知排序字段：400（整改前静默按创建时间排，翻页才发现顺序不对）
curl -s "http://localhost:8141/api/users?sortBy=password"
# {"code":400,"message":"不支持的排序字段: password，可选 createdAt、username、email、status",...}

# Accept 只写 XML：406 仍带 JSON body（整改前状态码对、body 为空）
curl -s -H 'Accept: application/xml' http://localhost:8141/api/users
# {"code":406,"message":"只支持 JSON 响应，请把 Accept 头改为 application/json","data":null}

# 金额 3 位小数：400，不会落成 9.999 元的订单
curl -s -X POST http://localhost:8141/api/orders -H 'Content-Type: application/json' \
  -d '{"userId":"u1","totalAmount":9.999}'
# {"code":400,"message":"参数校验失败","data":{"totalAmount":"订单金额最多 12 位整数、2 位小数"},...}
```

## 4. 类与约定

```
org.asura.restful
├── AsuraRestfulApplication
├── config/
│   ├── OpenApiConfig           文档元信息 + server url（端口与 context-path 都取配置）
│   └── WebConfig               CORS，允许来源从 asura.restful.cors.allowed-origins 读
├── controller/
│   ├── UserController          /users
│   ├── OrderController         /orders
│   └── HealthController        /health，内部 record HealthInfo
├── dto/
│   ├── request/                三个 @Data + @Builder 的可变入参（要绑定表单，不能是 record）
│   └── response/               四个 record 出参：ApiResponse / PageResponse / UserResponse / OrderResponse
├── entity/                     User / Order，@Data + @Builder
├── exception/
│   ├── BusinessException       带 int code，四个静态工厂
│   └── GlobalExceptionHandler  业务异常 / 校验 / 404 / 405 / 415 / 500
├── service/                    UserService / OrderService + impl
└── util/PageSupport           分页下标的唯一出口
```

约定：

- **返回 `ResponseEntity<ApiResponse<T>>`**，状态码用 `ResponseEntity` 显式给，body 里的 `code` 与之一致。
- **出参用 record**（不可变，无 builder 样板）；**入参用 class + `@Data`**（Spring 需要无参构造 + setter 做数据绑定）。
- **异常只抛 `BusinessException`**，不要在 controller 里自己拼错误响应。
- **`util/` 放纯函数工具**，不注入 Spring。

## 5. 关键实现说明

**分页只在一个地方算下标**

参数越界的错误体统一成 `{"code":400,"message":"约束校验失败","data":{"page":"最小不能小于1"}}`——
**key 就是参数名**，不带方法名前缀。控制器上有没有 `@Validated` 决定 Spring 走哪条校验路径
（`ConstraintViolationException` 还是 `HandlerMethodValidationException`），两条路径原本给的是
`listUsers.page` 和 `page` 两种 key，前一种客户端按字段名取不到消息。

`PageSupport.slice(list, page, size)`：用 `long` 算 `from`，`from >= size` 直接返回 `List.of()`，页码小于 1 按第一页。两个 service 都调它，不再各写一份 `subList`。

**排序的比较器必须是正序基准**

`comparator(sortBy, sortDir)` 里每个分支返回**正序**比较器，最后统一 `"asc".equalsIgnoreCase(sortDir) ? by : by.reversed()`。写成"默认分支已经 `reversed()`、再按方向翻一次"的话，`?sortBy=未知字段&sortDir=asc` 会和改动前结果相反。

**订单状态机用白名单，不是"只要不是终态就随便改"**

只挡终态（3 / -1）是不够的：待支付能直接跳成已完成——跳过支付和发货，凭空造出一笔已履约订单；
已发货还能退回已支付甚至待支付——货物已经出库，状态却回到收钱之前。现在 `ALLOWED_TRANSITIONS`
把每条边写死（`Map<Integer, Set<Integer>>`），非法流转回 400 并点名起点与终点：
`不允许从「已支付」变更为「待支付」`。同一状态重复提交视为幂等成功（调用方重试不该失败）。
已发货之后不开"取消"这条边：真实业务里那是退货/拒收，会生成逆向单据，不是在原单上抹掉。
`status` 为 `null`（`PATCH ...?status=` 传空串时 Spring 会把空串转成 null）也走 400——
`Map.of()` 的 `containsKey(null)` 会抛 NPE。

**订单号用当天流水号，不用时间戳**

原来 `System.currentTimeMillis() + new Random()`，每次 `new Random()` 且同毫秒内可撞号。现在 `AtomicInteger` 流水 + 跨天归零，`ORD20261211000001`，测试里连建 20 单断言无重复。

**`LocalDateTime` 靠 `@JsonFormat`**

`spring.jackson.date-format` 只对 `java.util.Date` 生效；`LocalDateTime` 走 `JavaTimeModule`，默认输出 ISO（带 `T` 和小数秒）。所以格式写在 record 组件上：`@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")`。`HealthInfo.timestamp` 同样处理。

**异常兜底不能一把抓**

`@ExceptionHandler(Exception.class)` 会把 `NoResourceFoundException`（路径不存在）、`HttpRequestMethodNotSupportedException`（405）、`HttpMediaTypeNotSupportedException`（415）全部变成 500 + 一整段堆栈。这三类现在各有分支，返回对应状态码。

`NoResourceFoundException` 是 Spring 6.1 引入的——静态资源找不到时抛这个，而不是返回 404。Boot 3.2 之前的老代码里它可能没被显式处理，升级后就会集体出现"所有 404 变 500"。

**`@RequestParam` 上的约束抛的是第三种异常**

`@RequestBody` 对象的校验失败抛 `MethodArgumentNotValidException`，AOP 的方法校验抛 `ConstraintViolationException`，
而 Framework 6.1+ 给 controller 方法参数做的**内置校验**抛的是 `HandlerMethodValidationException`。
三类异常不各接一个分支，`GET /users?page=0` 就会落到最后的 `Exception` 兜底，返回 500 "系统内部错误"。
Framework 7 里这个异常把 `getAllValidationResults()` 拆成了 `getParameterValidationResults()` 与
`getCrossParameterValidationResults()`（参数名拿不到时 key 回落到「参数」，因为编译没加 `-parameters`）。

**同一字段的多条校验消息不再互相覆盖**

`errors.put(field, msg)` 会让 `username=""` 只剩"长度必须在3-50之间"（`@NotBlank` 被 `@Size` 覆盖），
客户端改完长度再试一次才知道还有一条。现在按字段合并成 `"用户名不能为空; 用户名长度必须在3-50之间"`。

**`HttpStatus.valueOf` 会二次抛异常**

`BusinessException` 的 `code` 如果不在 `HttpStatus` 枚举里（比如 999），`HttpStatus.valueOf(999)` 抛 `IllegalArgumentException`，从一个异常变成另一个异常。`GlobalExceptionHandler.toStatus()` 用 `HttpStatus.resolve()` + 兜底 500。

**OpenAPI：knife4j 换成官方 springdoc**

pom 里删掉 `knife4j-openapi3-jakarta-spring-boot-starter`，改成 `springdoc-openapi-starter-webmvc-ui`（版本由父 POM / `asura-bom` 管，子 pom 不写 `version`）。当时 knife4j 4.5.0 编译时对的是 springdoc 2.x 的 `SpringDocConfigProperties`，而它自己把 springdoc 顶到 3.2.1，于是 `/v3/api-docs` 直接 `NoSuchMethodError`。knife4j 的增强 UI 也一并没了，用官方 `swagger-ui`。

> knife4j 5.0.0 起官方给了 Boot 4 专用 starter（`knife4j-openapi3-boot4-spring-boot-starter`，对齐 springdoc 3.3.0），
> 这条路已经通了，演示在 `asura-knife4j`。本模块仍只用裸 springdoc——RESTful 规范演示不需要那套 UI，
> 少一层依赖少一次"谁顶版本"的排查。

**`/health/detail` 删了**

它返回的 `components` 是硬编码的 `{"memory":"OK","storage":"OK","network":"OK"}`——内存打满也回 OK。假的健康检查比没有更危险。真实状态交给 `/actuator/health`，`show-details: never` 避免对匿名请求吐磁盘路径；业务 `/health` 只回服务标识。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | `8141` | 可用 `SERVER_PORT` 覆盖 |
| `server.servlet.context-path` | `/api` | 所有接口（含 actuator、api-docs）都带这个前缀 |
| `asura.restful.cors.allowed-origins` | `*` | **生产必须收紧到具体域名** |
| `asura.restful.version` | `@project.version@` | `/health` 与 OpenAPI 文档版本；package 时注入，当前为 `1.1.0` |
| `spring.jackson.time-zone` | `Asia/Shanghai` | 影响 `Date` 与部分时区转换 |
| `management.endpoints.web.exposure.include` | `health,info` | 不暴露 env/beans/heapdump |
| `management.endpoint.health.show-details` | `never` | 不向匿名请求吐磁盘路径 |
| `springdoc.swagger-ui.path` | `/swagger-ui.html` | 实际 UI 在 `/swagger-ui/index.html` |
| `logging.level.org.asura.restful` | `DEBUG` | 生产改 `INFO` |

已删除 `knife4j.enable` / `knife4j.setting.language` / `knife4j.cors.enable` 三段——换掉 starter 之后它们不再有任何作用。

## 7. 测试

```bash
mvn -B -pl asura-restful -am test                 # 119 条单元
mvn -B -pl asura-restful -am verify -Pintegration # + 20 条集成
```

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `PageSupportTest` | 8 | 首页、末页不满、页码越界、页码极大不溢出、页码 < 1、`size<=0` 回空、空源、不改原列表 |
| `PageResponseTest` | 3 | 页数向上取整、`size<=0` 回 0 页、字段透传 |
| `UserControllerTest` | 16 | 创建/查/改/删、用户名重复、邮箱重复（含换大小写）、字段级校验、越界分页、用户名改 1 字符被拒、状态 99 被拒；新增用户名改三个空格被拒、邮箱改空串被拒、只改昵称不受新约束影响 |
| `OrderControllerTest` | 13 | 创建、20 单订单号不重复、金额为 0 被拒、金额 3 位小数与 21 位整数被拒、备注 201 字被拒、越界分页、size>100 被拒、`sortDir` 大小写与非白名单值、状态流转、非法状态、删除 |
| `UserServiceImplTest` | 14 | 改用户名/邮箱的唯一性复查（含"改成自己原来的值"、邮箱大小写不敏感、用户名仍敏感）、四列排序 × 两方向、SHA-256 拿不到时转 500、更新被拒时一个字段都不改、并发注册同名只成功一次、并发改同一用户响应与存储一致、**两个不同用户并发改成同一个用户名只成功一次** |
| `OrderServiceImplTest` | 14 | 状态机 0→1→2→3、终态/跳级/回退/发货后取消被拒、同状态幂等、`status=null`、非法状态、排序白名单、订单号跨天归零、删除后列表为空、并发打同一单不出现"取消后又变已支付" |
| `GlobalExceptionHandlerTest` | 28 | 十五个 handler 分支（新增 406）：业务码映射与 999 回落、字段/类级校验错误归集与同字段合并、`HandlerMethodValidationException`（含无名参数与跨参数约束）、约束违反（key 只留参数名）、**两条参数校验路径 key 形状一致**、缺参与类型不匹配、坏 JSON、404/405/415、上传超限 413（含上限未知）、缺 multipart 部件、multipart 解析失败、兜底 500；另两条钉住"406 带 body"与"每条出口都声明 `Content-Type`" |
| `BusinessExceptionTest` | 2 | 四个工厂的码值、带 cause 的构造器 |
| `FileUploadControllerTest` | 12 | 文件名清洗（穿越、Windows 路径、控制字符、`.`/`..`）、落盘、空文件、多文件 207、磁盘失败、空/null 数组、落盘路径越界被拒 |
| `OpenApiConfigTest` | 1 | 文档元信息：标题、版本、server url 含端口与 context-path |
| `HealthControllerTest` | 2 | 服务名/版本/UP 与时间戳、缺省回 unknown |
| `IdExampleControllerTest` | 3 | hello、UUID v7 与 ULID 可反解时间 |
| `AsuraRestfulApplicationTest` | 3 | 注解、构造器、`main` 委托 `SpringApplication.run` |
| `UploadLimitIT` | 2 | 把 `max-file-size` 压到 1KB 后，4KB 文件回 413、上限内的文件仍 200 |
| `AsuraRestfulIT` | 18 | api-docs 能生成且含 3 组路径、swagger-ui 可访问、越界分页 200、`page=0`/`size=101` 400、**错误 key 就是参数名（走真 `@Validated` AOP 路径）**、日期格式、404、405、415、非法状态流转与空 `status` 400、缺 `file` 部件 400、金额 3 位小数 400、actuator 收紧、/health 无假明细；新增 `Accept: application/xml` 下 406/404 仍带 body、空白用户名 400、未知 `sortBy` 400 |

两个 controller 测试**不再用 `@TestMethodOrder` + `static` 字段**：整改前靠 `static String createdUserId` 把 7 条用例串成一条链，单跑第 2 条直接 404，而第 6 条还把 `HTTP 200 + body code 204` 这个矛盾行为写进了断言。现在每条用例 `@BeforeEach` 自建独享数据（用户名带 UUID 后缀避开唯一约束），顺序随意。

行覆盖 435/435 = 100%，分支 132/132，方法 111/111，类 18/18（行数比上一轮少 5 行：14 个错误出口合并进 `json()` 一个方法）。第一轮补测时改了四处主代码，第二轮又改了四处，第三轮（并发语义）改了三处，第四轮（约定与边界）改了四处，都是"测试逼出来的小缺陷"（第五轮：更新接口的空白值、排序字段白名单、错误信封的 `Content-Type`）：

1. `GlobalExceptionHandler.handleNoResource` 原来直接 `"接口不存在: /" + getResourcePath()`。手工构造的异常（或换 Spring 版本）路径自带前导斜杠时会拼成 `//nope`；改成先砍掉所有前导斜杠再补一个，`null` 也不 NPE。
2. `FileUploadController.safeName` 里 `name.isBlank()` 是死判断——入口已排除全空白，替换只会产出下划线，`trim()` 后不可能为空；删掉后只剩 `.` / `..` 两个真正需要挡的名字。
3. `FileUploadController.store` 的"落盘路径必须在上传根目录内"校验原来和 `safeName` 缠在一起，任何输入都走不到失败分支。抽成包级方法 `resolveTarget(String)`，第二道防线变成可单独验证的方法（`resolveTarget("../../etc/passwd")` 必须抛 `IllegalArgumentException`）。
4. `UserServiceImpl.existsByUsername/Email` 原来是 `equals && !id.equals(excludeId)`，把"排除自己"塞进第二个条件。改成先 `filter` 掉自己再 `anyMatch`，语义直白，也不用为了覆盖那个组合去构造不可能的 id。

第二轮（语义审计）改了四处：

5. `PageSupport.slice` 在 `size <= 0` 时 `to` 被夹成负数，`subList(0, 负数)` 抛 `IllegalArgumentException`。controller 上有 `@Min(1)` 兜着，但它是公共工具，定时任务之类内部调用传 0 不该炸 → 直接返回空列表。
6. `OrderServiceImpl.updateOrder` 加了转移白名单（见第 5 节），并把 `status == null` 归一成 400：原来 `Map.of().containsKey(null)` 直接 NPE。
7. `GlobalExceptionHandler` 补 `HandlerMethodValidationException` 分支：`GET /users?page=0` 原来落到 `Exception` 兜底变 500。
8. 校验错误改为按字段合并消息（`; ` 连接），不再后一条盖前一条。

第三轮（并发语义审计）改了三处：

9. `UserServiceImpl.updateUser` 改成"先把所有校验跑完，再统一赋值"，整段放进 `synchronized (user)`。
   原来是改一个字段、查下一个字段：请求 `{username: alice2, email: 别人在用的}` 会返回 400「邮箱已被注册」，
   但用户名**已经被改掉了**——客户端以为整单失败，实际数据改了一半。真实端口复验：整改前 400 之后
   `GET` 到 `username=alice2`，整改后仍是 `alice`。
10. `UserServiceImpl.createUser` 把"查重 + 落库"合成一个 `synchronized (userStorage)` 临界区。
    原来是锁外查重、锁外 `put`，64 线程同时注册同一个用户名实测**全部成功**（第二次之后的查重都发生在
    别人 `put` 之前），用户名唯一性等于没做。
11. `OrderServiceImpl.updateOrder` 把"读当前状态 → 查转移白名单 → 写新状态"放进 `synchronized (order)`。
    三步各自独立时，两个线程可以同时读到 `0`，一个写 `1`、一个写 `-1`，支付与取消各拿到一个 200。
    锁加在订单对象上：同一张单据串行流转，不同订单互不阻塞。
    另外 `getUserById` / `getOrderById` / 两个列表映射都改成锁内取快照（`snapshot(...)`），
    避免读到"新状态配旧时间"这种半更新组合。

第四轮（约定与边界审计）改了四处 —— 全是"HTTP 能通、状态码却是错的"：

12. `GlobalExceptionHandler` 补 `MaxUploadSizeExceededException` → **413**。超过
    `spring.servlet.multipart.max-file-size`（10MB）的文件原来落到 `Exception` 兜底，回
    `500 系统内部错误`：调用方以为是服务端故障，于是原样重试、继续失败。实测 11MB 上传整改前 500、
    整改后 413。上限值不总是有值（请求体超 `max-request-size` 时 `getMaxUploadSize()` 是 `-1`），
    所以只在 `> 0` 时把字节数写进提示，避免出现"上限 -1 字节"。
13. 同一个出口补 `MissingServletRequestPartException` → **400**、`MultipartException` → **400**。
    `POST /upload` 不带 `file` 部件、或部件名拼成 `other`，原来也是 500；现在回
    `400 缺少文件参数: file`，完全不是 multipart 的请求回 `400 上传请求格式错误`。
14. `UserServiceImpl.existsByEmail` 改成大小写不敏感（用户名仍敏感）。实测
    `Alice@Example.com` 与 `alice@example.com` 能注册成两个账号——同一个邮箱被注册了两次，
    找回密码、发通知都会撞上"一个邮箱对应多个用户"。用户名保持敏感是有意的（同 Unix 账号习惯），
    这一点在 JavaDoc 里写明了，避免以后有人"顺手统一"。
15. `OrderCreateRequest.totalAmount` 补 `@Digits(integer = 12, fraction = 2)`，按 `DECIMAL(14,2)` 收口。
    原来只有 `@DecimalMin(0.01)`：实测 `9.999` 与 21 位整数都能创建成功，落成"9.999 元的订单"。
    另外两个 controller 的 `sortDir` 正则从 `^(asc|desc)$` 放宽成 `^(?i:asc|desc)$`：service 层一直
    写着 `equalsIgnoreCase`，而接口层把 `ASC` 当非法值回 400，两头口径不一致；现在统一成大小写都收，
    非白名单值回 400 且提示用注解上的 message（原来冒出来的是正则原文）。

第 11 条的证据强度要如实说明：内存实现下竞态窗口只有几十纳秒，30 轮 × 16 并发在真实端口**没有**复现出
"最终已支付、取消也返回 200"的非法组合；单元测试在旧代码上也不一定变红。它是按"读-判-写必须原子"
的语义缺陷修的，测试以语义不变量的形式守着（`concurrentStatusUpdatesDoNotResurrectCancelledOrder`）。
第 9、10 条则是硬证据：第 9 条旧代码下单元测试必红、真实端口可直接观察，第 10 条旧代码下 64 线程全部注册成功。

第六轮（唯一性的临界区范围）改了一处：

16. `UserServiceImpl.updateUser` 的临界区从"锁用户对象"扩成"锁 `userStorage` + 锁用户对象"。
    第 9 条把校验和赋值合进 `synchronized (user)` 之后，"同一个用户的并发修改"确实串行化了，
    但**两个不同用户**同时改成同一个用户名时，各自持有自己的 `user` 锁，都能扫到"这个名字没人用"，
    然后各自写进去——用户名/邮箱唯一性在这条路径上等于没做。实测：垫 300 个存量用户把查重扫描拖长，
    8 个用户并发改同一个名字，一轮里出现 **2 个 200**（`concurrentUpdateAcrossUsersKeepsUsernameUnique`
    在旧代码上必红）。现在外层与 `createUser` 共用同一把 `userStorage` 锁，创建与更新之间也互斥；
    `find` 也挪进了这把锁，已被删除的用户不会在并发更新里"复活"成 200。内层 `user` 锁保留，
    因为读路径（`snapshot`）拿的是它，字段是逐个 set 的。

**唯一性检查的临界区必须是"被检查的那个集合"本身**：检查扫的是全库，锁就必须是全库级的。
只锁被修改的那一行，挡住的只是"同一行被改两次"，挡不住"两行改成同一个值"。

## 8. 踩过的坑

- **`Math.max(0, fromIndex)` 只夹了一半**：上界不夹，`subList(9980, 0)` 直接抛异常。
- **`(page - 1) * size` 用 `int` 会溢出**：`page=Integer.MAX_VALUE` 时变负数，`subList` 再抛 `IndexOutOfBounds`。
- **`spring.jackson.date-format` 不管 `LocalDateTime`**：必须 `@JsonFormat`。
- **knife4j 4.5.0 + springdoc 3.x 是 `NoSuchMethodError`**：两个依赖的编译基线不同，且它顶版本。5.0.0 有 Boot 4 专用 starter 可解，见 `asura-knife4j`。
- **`@ExceptionHandler(Exception.class)` 吃掉 404/405/415**：路径拼错被报成"系统内部错误"。
- **`HttpStatus.valueOf` 对未知 code 抛异常**：异常处理器自己炸了就是 500 无响应体。
- **`ResponseEntity.ok(ApiResponse.noContent())`**：HTTP 200 + body 204，前端两套判断都会错。
- **`Map.of()` 的 `containsKey(null)` 抛 NPE**：不可变集合不做 null 判断，`?status=` 空串正好喂进来。
- **`@RequestParam` 约束失败抛 `HandlerMethodValidationException`**：不接住就是 500；Framework 7 还把这个异常的结果拆成参数级 + 跨参数两组。
- **"先查后写"在并发下不是唯一性**：锁外 `existsByUsername` + 锁外 `put`，64 个线程能全部注册成功。
- **锁住被改的那一行，不等于锁住了唯一性**：两个不同用户改成同一个名字，各自的行锁互不阻塞，查重都能通过。检查的范围是全库，锁就得是全库。
- **多字段更新不是原子操作**：改一个字段查下一个字段，后一个字段校验失败时前一个已经落库，客户端收到 400 但数据改了一半。
- **状态机的"读-判-写"三步必须同锁**：分开写时两个线程能同时读到旧状态、各自通过白名单，支付和取消都能成功。
- **上传超限的异常没人接**：`MaxUploadSizeExceededException` 落在 `Exception` 兜底里就是 500，客户端会当成服务端故障重试。
- **`MaxUploadSizeExceededException.getMaxUploadSize()` 可能是 `-1`**：请求体超 `max-request-size`、或嵌套解析时拿不到具体上限，直接拼进提示会写成"上限 -1 字节"。
- **`@RequestParam MultipartFile` 缺部件抛的是 `MissingServletRequestPartException`**：不是 `MissingServletRequestParameterException`，接错了照样 500。
- **超限请求用 chunked 客户端测不出来**：JDK HttpClient 发 multipart 走 chunked，服务端读到上限就断开，客户端只看到 I/O error；要稳定读到 413 得用带定长 `Content-Length` 的客户端（`SimpleClientHttpRequestFactory`），或者用 `curl -F`。
- **`HttpStatus.PAYLOAD_TOO_LARGE` 在 Framework 7 里换了名字**：413 现在叫 `CONTENT_TOO_LARGE`（RFC 9110），旧名是废弃别名，断言里比较枚举会挂。
- **`TestRestTemplate` 不支持 PATCH**：默认 `SimpleClientHttpRequestFactory` 会报无效方法，IT 里改用 JDK `HttpClient`，根地址从 `restTemplate.getRootUri()` 取（已含 context-path）。
- **`TestRestTemplate` 用 `String` 当 body 会发 `text/plain`**：`@RequestBody` 拿不到，返回 415。要自己塞 `HttpHeaders`。
- **`@Size(min = 3)` 对 `"   "` 是合法的**：三个空格长度就是 3，更新接口能把用户名改成空白；创建接口有 `@NotBlank` 挡住，两边约束不对称。
- **`@Email` 对空串返回 `true`**：`{"email":""}` 能把邮箱清空，之后第二个用户再清空会被判成"邮箱已被注册"。更新语义是"null 表示不改"，所以不能用 `@NotBlank`（它会连 null 一起判违规），要用对 null 放行的 `@Pattern` / `@Size(min = 1)`。
- **排序字段的白名单不能靠 `default` 兜**：未知 `sortBy` 静默回落成 `createdAt`，接口 200、排序没生效，只有翻到第二页才看得出来；同一份接口 JSON 侧开着 `fail-on-unknown-properties`，两套脾气。
- **错误信封不声明 `Content-Type`，`Accept` 一写 XML 就只剩状态码**：实测 406/404/405 全是 `Content-Length: 0`。
- **Boot 4 的 `TestRestTemplate` 在 `org.springframework.boot.resttestclient`**：需引 `spring-boot-resttestclient` + `spring-boot-restclient`，并加 `@AutoConfigureTestRestTemplate`。