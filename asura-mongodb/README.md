# asura-mongodb

Spring Data MongoDB 的生产级用法：文档建模、金额精度、分页查询、聚合统计、乐观锁、
跨文档事务（副本集）。**Excel 导出已移出本模块**（归到专门的 Excel/Poi 模块），
这里只负责数据本身。

## 1. 目录结构

```
org.asura.mongodb
├── config/MongoConfig        # BigDecimal↔Decimal128、去掉 _class、事务管理器
├── converter                 # 双向转换器
├── domain/Product            # @Document + @Version 乐观锁 + 复合索引
├── repository/ProductRepository  # 派生查询 + 分页（索引靠 auto-index-creation 落地）
├── service
│   ├── ProductService        # 查询、分页、聚合统计
│   └── InventoryService      # 跨文档事务（库存转移 + 回滚）
└── web/ProductController
```

## 2. 启动

事务需要**副本集**，单节点 standalone 不行：

```bash
docker run -d --name asura-mongo -p 27017:27017 mongo:7 --replSet rs0
docker exec -it asura-mongo mongosh --eval 'rs.initiate()'
mvn -pl asura-mongodb -am spring-boot:run
```

连接串用 `MONGODB_URI` 覆盖，默认 `mongodb://127.0.0.1:27017/asura?replicaSet=rs0`。端口 8093，
由 yml 里的 `server.port: ${SERVER_PORT:8093}` 决定（不写就是 8080，会和本机别的服务撞）。

## 3. 接口

| 场景 | 命令 |
| :--- | :--- |
| 新增 | `curl -X POST localhost:8093/mongo/products -H 'Content-Type: application/json' -d '{"name":"键盘","category":"外设","price":399.00,"stock":20,"tags":["hot"]}'` |
| 查询 | `curl localhost:8093/mongo/products/{id}` |
| 分页过滤 | `curl "localhost:8093/mongo/products?category=外设&minPrice=200&page=0&size=10"` |
| 标签查询 | `curl localhost:8093/mongo/products/tags/hot` |
| 聚合统计 | `curl localhost:8093/mongo/products/stats` |
| 库存转移 | `curl -X POST "localhost:8093/mongo/products/transfer?fromId=&toId=&quantity=5"` |

创建成功返回 **201** 与带 `id` 的文档；出错统一返回 `application/problem+json`（RFC 9457）：

| 情况 | 状态码 | `title` |
| :--- | :--- | :--- |
| 商品不存在（含转移的源/目标） | 404 | 商品不存在 |
| 库存不足 | 409 | 库存不足 |
| 并发改同一文档撞乐观锁 / 事务 WriteConflict | 409 | 并发更新冲突 |
| 库存相加溢出 | 409 | 库存溢出 |
| 参数不合法（价格 ≤ 0、数量 ≤ 0、名称为空、源=目标） | 400 | 参数不合法 |
| 路径不存在 | 404 | 接口不存在 |
| 方法写错（`PUT /mongo/products`） | 405 | 请求方法不支持（带 `supported`） |
| `Content-Type` 不是 JSON | 415 | 请求体类型不支持（带 `supported`） |
| `Accept` 只要 XML | 406 | 无法产出客户端要求的格式（带 `producible`） |
| JSON 语法错 / 字段类型错（`"price":"abc"`） | 400 | 请求体无法解析 |
| `?page=abc` | 400 | 参数类型不匹配 |
| 缺必填参数（`transfer` 没给 `quantity`） | 400 | 缺少必需参数 |
| 数据库连不上 | 503 | 数据库暂不可用 |
| 其他未知异常 | 500 | 服务器内部错误（detail 固定「请稍后重试」，堆栈只进日志） |

三条硬约定（改代码时别破）：

1. **必写 `@Order(HIGHEST_PRECEDENCE)`**。Boot 自带的 `ProblemDetailsExceptionHandler` 也是个
   `@ControllerAdvice`，并且声明了 `HttpMessageNotReadableException`；不写 `@Order` 时它是
   `LOWEST_PRECEDENCE` 的对手，结果是坏 JSON 回外文 `"Failed to read request."`，中文提示永远跑不到。
2. **错误响应必须显式写 `application/problem+json`**。不写的话错误体自己要再过一次内容协商，
   `Accept: application/xml` 打 405/406 就是空 body。
3. **`type` 要显式写 `about:blank`、`instance` 要指回请求路径**。`ProblemDetail.forStatusAndDetail`
   造出来的 `type` 默认是 `null`；`spring.mvc.problemdetails.enabled: true` 只换容器不改内容，
   框架原文仍是英文且不带 `instance`。

## 4. 关键设计说明

**Boot 4 改了配置前缀，但只改了一半**：连接参数（`uri`、`host`、`port`）从
`spring.data.mongodb.*` 挪到 `spring.mongodb.*`；而 Data 层属性（`auto-index-creation`、
`field-naming-strategy`、`gridfs`、`representation`）仍在 `spring.data.mongodb.*`。
两个前缀混用不会有任何提示：写错的那一半静默失效。

**索引注解默认不生效，必须显式开 `auto-index-creation`**。`@Indexed` 与 `@CompoundIndex`
写在实体上不报错也不建索引——Spring Data MongoDB 5.x 的 `MongoMappingContext` 构造器把
`autoIndexCreation` 初始化为 `false`（`javap` 可见 `iconst_0`），Boot 的
`spring.data.mongodb.auto-index-creation` 不配就是 `null`、不会覆盖它。
症状是"代码、注解、文档三处都说有索引，`getIndexInfo()` 里只有 `_id`"，查询全表扫、慢在 `COLLSCAN` 上。
本模块在 `application.yml` 里显式开成 `true`，并用 `ProductIndexIT` 直接问数据库要索引列表。
**注意**：自动建索引只适合开发/演示，生产建议关掉、用迁移脚本建（避免应用启动时随实体变更隐式改索引）。

**不要继承 `AbstractMongoClientConfiguration`**。Boot 已自动配置 `MongoClient`，
再继承一份会把数据库名/连接参数夺走（原模块 `getDatabaseName()` 返回空串，等于自废）。

**金额必须转 Decimal128**。MongoDB 没有 BigDecimal，默认序列化成 String，
聚合 `$sum`/`$avg` 直接算不了。`MongoConfig` 里注册双向转换器，落库是 `Decimal128`，读回精度不丢。

**关掉 `_class`**。用 `DefaultMongoTypeMapper(null)`。留着它会污染文档、影响跨语言读取；
确实需要多态再按集合单独开。

**乐观锁用 `@Version`**。并发改同一文档时版本不匹配会抛 `OptimisticLockingFailureException`，
比"后写覆盖先写"安全。库存类字段一定要加。

**库存转移的三条边界**。①源与目标相同直接拒：同一个文档先扣后加，中间那次 save 会让 `@Version` 自增，
第二次 save 拿到旧版本，要么撞乐观锁、要么白多一次写入；②相加用 `Math.addExact`：
`stock` 是 `int`，溢出后变负数，而"库存不足"检查对负数永远放行，等于凭空造货；
③新建商品时拒绝负库存与非正价格（`Product` 是可变 POJO，只能用 service 层校验）。

**事务只在副本集可用**。`@Transactional` 默认只回滚 `RuntimeException`，抛受检异常要写
`rollbackFor = Exception.class`。事务内不要做远程调用，MongoDB 事务默认 60 秒超时。

**查询条件是"与"，不是"分类优先"**。`search(category, minPrice)` 里两个条件各自独立生效：
只给 `minPrice` 就走 `findByPriceGreaterThanEqual`。早期实现分类为空直接 `findAll`，
把 `minPrice` 静默吞掉——`?minPrice=500` 返回全部商品，页面上完全看不出来。

**聚合的集合名从实体推导**。`mongoTemplate.aggregate(aggregation, Product.class, Document.class)`
里传 `Product.class` 而不是 `"product"`；硬编码字符串时改 `@Document(collection)` 不会报错，
只会让统计静默返回空。

**聚合用 `MongoTemplate` 拼**，不要硬塞进 Repository 方法名；`$avg` 对 Decimal128 返回 Decimal128，
对 Double 返回 Double，结果解析要兼容两种类型。

**业务错误必须有非 5xx 的出口**。`@ResponseStatus` 只对直接抛到 DispatcherServlet 的异常生效；
本模块把“商品不存在 / 库存不足”做成带 `@ResponseStatus` 的领域异常（404/409），
`OptimisticLockingFailureException`、`ArithmeticException`、`IllegalArgumentException` 交给
`web/ApiExceptionHandler`（`@RestControllerAdvice`）映射成 409/409/400，最后才兜底 500。
没有这层时这些错误全落 `Exception` 兜底回 500，客户端会当成“服务挂了”去重试，而不是“我传错了”。

**乐观锁冲突是 409 而不是 500**。`@Version` 冲突在库存场景里是正常的并发结果（重读即可重试），
映射成 500 会让上游熔断/告警；本模块返回 409 + 「请读取最新数据后重试」。

**事务里的写冲突不是 `OptimisticLockingFailureException`，别只写那一个处理器**。
12 并发打同一对商品，Spring 翻译出来的是 `DataIntegrityViolationException`，消息里带
`error 112 (WriteConflict)` 与 `errorLabels:["TransientTransactionError"]`——Mongo 自己都说"可重试"，
而 `OptimisticLockingFailureException` 的处理器从头到尾没被调用过，10 个请求回 500。
现在按消息里的 `WriteConflict` / `TransientTransactionError` / `error 112` 判可重试 → 409；
唯一键冲突之类也是 409，但文案不同（不引导无脑重试）。数据库连不上单独走 503。

**`problemdetails.enabled` 与 `spring:` 块只能有一份**。`spring.mvc.problemdetails.enabled: true`
是 `ProblemDetail` 被自动 `toProblemDetail()` 的前提；注意同一份 `application.yml` 里出现两个根级
`spring:` 键时 YAML 后写的会整体覆盖前一个，`mongodb.uri` 会静默丢失（表现为连默认 27017 超时）。

**名称为空要在 service 拦**。`name` 不加 `@NotBlank` 也能存进去，结果是 `name: null` 的脏文档，
`findByCategory` 能查出来、按名称展示时却空白；`Product` 是可变 POJO，校验只能放 service。

**创建接口用 DTO 收参，不要 `@RequestBody Product`**。实体上有三个服务端字段，实测全都能被客户端写：
`id` 原来靠 `setId(null)` 挡住了，`version` 没人管——Spring Data 看到非空版本号就认为"这是已存在的文档"、
走 update 路径，而 id 已经清成 null 定位不到，**传一个 `"version":9` 就把创建接口打成 500**，
回的还是「请稍后重试」这种越重试越错的引导；`createdAt` 更是直接落库，商品创建时间能写成 1999 年。
现在入口是 `dto/CreateProductRequest`（五个字段的白名单）+ service 层再清一次 `version`/`createdAt`：
白名单管 HTTP，服务层管内部调用，两层都要有。顺带把 `name` 与 `category` 的 trim 放进来——
`name` 是 `@Indexed` 字段，`"  键盘  "` 与 `"键盘"` 在索引眼里是两个值。

**`@Valid` 生效之后必须补一个校验失败的出口**。这个模块原来没有 `MethodArgumentNotValidException`
的处理器，直接加注解的话框架的 `ProblemDetailsExceptionHandler` 会抢先接走，回英文
`"Invalid request content."` 且不说哪个字段错了——同一个 400 出现两种错误形状。
现在统一成 `{"title":"参数校验失败","errors":{"name":"商品名称不能为空"}}`。

## 5. 测试

```bash
mvn -pl asura-mongodb -am verify -Pintegration
```

> 只跑本模块的容器 IT 时用 `mvn -pl asura-mongodb -Dtest='*IT' -DskipITs=false verify -Pintegration`。
> 带 `-am` 会连 `asura-test` 自己的 `ContainerBaseStartupIT` 一起跑，它要 `rabbitmq:4-management`
> 等镜像，本机没缓存（离线）时会卡 75 秒后失败，与本模块无关。

94 条单元测试（行 267/267、分支 102/102、方法 85/85、类 13/13、指令 1205/1205，**全部 100%**）：

| 测试类 | 条数 | 钉住什么 |
| :--- | ---: | :--- |
| `ProductTest` | 3 | 构造器自动填 `createdAt`；`version` 必须是 `Long` 而非 `long`（新建时为 `null`） |
| `CreateProductRequestTest` | 8 | 白名单（转出来的实体没有 id/version）、trim 发生在校验之前（`"  ab  "` 按 2 个字符算）、全空白名称变 null、名称/标签超长被拦、价格 0 与负库存、标签归一（null 与空白元素丢掉） |
| `ProductServiceTest` | 19 | 四个查询分支（含"只有 minPrice"）、`page/size` 夹取、`create` 拒空价/零价/负库存/**空名称**/超长名称/超长分类/整包为空、清掉客户端给的 `version`、用服务端时间覆盖 `createdAt`、trim 名称与分类、标签归一、`$avg` 的 Decimal128/Double/BigDecimal/`null` 四形态 |
| `InventoryServiceTest` | 8 | 非法数量/源目标相同/源不存在/库存不足/相加溢出都在第一次写之前拦下；目标不存在时确认已扣减（靠事务回滚）；抛的是 404/409 的领域异常 |
| `ProductControllerTest` | 14 | 路由与参数绑定；`minPrice=abc` 必须 400；创建回 201；请求体里的 `id`/`version`/`createdAt` 进不了实体；名称两侧空格在 DTO 里就 trim；缺名称/价格非正/负库存四种非法体都 400 且不落库；库存不足 409 与参数错误 400 区分 |
| `ApiExceptionHandlerTest` | 32 | 信封三件套（problem+json/`about:blank`/`instance`）；业务 7 条（404/409 库存/409 乐观锁/409 WriteConflict/409 唯一键/503/409 溢出/400）；框架 10 条（404 路径、404 无处理器、405 带 `supported`、405 无列表、415、406、坏 JSON、字段类型错、`?page=abc`、缺参数）；**校验失败 1 条**（400 + `errors` 指明字段）；兜底 2 条（保留 ErrorResponse 状态码并汉化标题、未知异常不漏原文）；分支补足 8 条（Content-Type 为 null 与有值两态、非标准状态码 999、业务自定义标题不被覆盖、无请求上下文、只带 `TransientTransactionError` / 只带 `error 112`、cause 自引用不死循环、根因无 message 退回类名、JSON 提前结束） |
| `Decimal128ConverterTest` | 4 | 金额往返不丢精度（`0.10` 不能变成 `0.100000000000000005`），标度保留 |
| `MongoConfigTest` | 4 | 直接看 `MappingMongoConverter` 写出的 BSON：无 `_class`、价格是 Decimal128、`Instant` 落成 `Date`；读回无损 |
| `AsuraMongodbApplicationTest` | 2 | `@EnableTransactionManagement` 没被删（删了 `@Transactional` 静默失效） |

31 条集成测试，继承 `AbstractMongoIntegrationTest`（Testcontainers 起**单节点副本集**，
否则事务跑不了）：
- `ProductRepositoryIT`：保存/查询、分页+价格过滤、只按最低价过滤、标签查询与分类计数
- `ProductIndexIT`：**直接问库要索引列表**——`name` 单字段索引存在、`idx_category_price` 的两列顺序与方向正确
  （这条只能靠真库验证，单测里 `MongoMappingContext` 是手搭的，永远"看起来正常"）
- `ProductStatsIT`：按分类聚合（数量/库存/均价）、空集合、404 语义
- `InventoryTransactionIT`：转移成功、目标不存在整体回滚、库存不足不产生写入、**抛 409 而不是 500**
- `MongoConversionIT`：无 `_class`、金额是 Decimal128、版本号自增
- `HttpEnvelopeIT`：真打端口 14 条——未知路径（含 `Accept: text/html`）、405（含 `Accept: application/xml`）、
  415、406、坏 JSON、字段类型错、`?page=abc`、缺 `quantity`、业务 404、**字段越界 400 带 `errors`**、
  **`version`/`createdAt` 伪造后仍是服务端值**、**名称空格被 trim**；每条都断言 problem+json +
  中文标题 + `type=about:blank` + `instance`。**只看单元测试发现不了 `Accept: application/xml` 打 405 是空 body**
- `ConcurrentTransferIT`：8 并发转移同一对商品，失败只能是 `OptimisticLockingFailureException` 或
  `DataIntegrityViolationException`（都是可重试冲突），且"源减少量 = 目标增加量 = 成功次数"

## 6. 上生产前请自查

- 索引：查询条件要有对应索引（本模块 `category + price` 复合索引），用 `explain("executionStats")` 验证；
  生产环境关掉 `auto-index-creation`，改用迁移脚本建索引（应用启动时隐式改索引容易在大集合上长时间锁表）。
- `@Version` 冲突要重试而不是直接报错：并发改库存时 `OptimisticLockingFailureException` 是正常现象。
- 不要 `findAll()` 扫全表；分页要有上限（本模块限制 size ≤ 100）。
- 文档大小控制在 16MB 以内；无界数组（如日志列表）要拆分集合。
- 事务尽量短，且只包裹必要的写操作。
- 连接串、账号密码走环境变量，不要写进配置文件。

## 7. 实测记录（真实 mongo:7 单节点副本集，端口 8093）

| 场景 | 改造前 | 改造后 |
| :--- | :--- | :--- |
| 价格 0 / 负库存 / 数量 0 / 源=目标 | 500 | 400 |
| 转移源不存在 / 目标不存在 | 500 | 404 |
| 库存不足 | 500 | 409 |
| 12 并发各转移 1 件 | 3×200 + 9×500 | 成功若干 + 冲突全部 409，数据守恒 |
| 缺 `price` | 500 | 400 |
| 缺 `name` | 200 且落库 `name: null` | 400 |
| `POST` 创建 | 200 | 201 |
| 未知路径 | 404 + `No static resource mongo/nope.`（英文、无 `instance`） | 404「接口不存在：GET /mongo/nope」+ `instance` |
| 未知路径 + `Accept: text/html` | 同上，英文 | 同上，problem+json |
| `PUT /mongo/products` | 405 + `Method 'PUT' is not supported.`（英文） | 405「该接口只支持 GET/POST，收到 PUT」+ `supported:["GET","POST"]` |
| `PUT` + `Accept: application/xml` | 405，body 为空 | 405，body 完整 |
| `Content-Type: text/plain` | 415 + `Content-Type 'text/plain;charset=UTF-8' is not supported.` | 415「请求体只接受 application/json…」+ `supported` |
| `Accept: application/xml` 打 `/stats` | 406，body 为空 | 406「本接口只能产出 application/json…」+ `producible` |
| 坏 JSON `{bad` | 400 + `Failed to read request`（等于没说） | 400「请求体不是合法 JSON，请检查引号、括号与逗号」 |
| `"price":"abc"` | 400 + `Failed to read request` | 400「字段类型与接口定义不一致：Cannot deserialize … BigDecimal」 |
| `?page=abc` | 400 + `Failed to convert 'page' with value: 'abc'`（英文） | 400「参数 page 的值 abc 无法转换为需要的类型」 |
| 缺 `quantity` | 400 + `Required parameter 'quantity' is not present.`（英文） | 400「缺少必需参数 quantity（int）」 |
| 12 并发各转移 1 件（第二轮） | 2×200 + 10×500（`DataIntegrityViolationException`/WriteConflict） | 1×200 + 11×409，库存 99/1 守恒 |
| `{"version":9,...}` 创建 | 500「服务器内部错误」（引导重试，但永远失败） | 201，落库 `version:0` |
| `{"createdAt":"1999-01-01T00:00:00Z",...}` 创建 | 201，创建时间是 1999 年 | 201，`createdAt` 是服务端当前时间 |
| `{"name":"  空格键盘  ",...}` 创建 | 201，库里就是带空格的值 | 201，库里是 `空格键盘` |
| `{"name":"   ","price":0,"stock":-1}` | 201，落库三个空格 + 0 价 + 负库存 | 400 `errors:{name:"商品名称不能为空",price:"价格必须大于 0",stock:"库存不能为负数"}` |
| `{"name":"<201 个 z>",...}` | 201 | 400 `errors.name = 商品名称不能超过 200 个字符` |
| 起服务 | 8093 连不上（yml 没配 `server.port`，实际在 8080） | 8093 正常（`server.port: ${SERVER_PORT:8093}`） |

探针容器（用完即删）：`mongo:7 --replSet rs0`，`rs.initiate` 的 member host 必须写**容器内 hostname**，
填 `127.0.0.1:27027` 或容器名都会报 `No host described in new configuration ... maps to this node`。
本地起应用连探针容器时 `MONGODB_URI` 要带 `?replicaSet=rs0`，不然驱动按 standalone 连，
第一个事务就报 `Transaction numbers are only allowed on a replica set member or mongos`。