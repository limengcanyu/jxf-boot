# asura-graphql

GraphQL over HTTP 的**可运行范例**：schema 驱动、双向批量加载（`@BatchMapping`）、
分页上限、错误扩展码。演示的不是"GraphQL 能跑"，而是"GraphQL 上生产会踩什么"。

## 1. 演示什么

| 关注点 | 这里的做法 | 反例（改造前） |
| --- | --- | --- |
| 可访问性 | 引入 `asura-webmvc-deps`，`/graphql` 可 POST | 只有 `starter-graphql`，**启动成功但没有 web 容器**，端口不监听 |
| schema | `resources/graphql/schema.graphqls`，字段与 record 一一对应 | 无 schema，GraphQL 无处可查 |
| N+1 | 两个方向都用 `@BatchMapping`，`stats` 暴露批量次数 | 无 |
| 分页 | `books(page,size)`，`size` 上限 20 | 无 |
| 错误 | 错误码进 `errors[].extensions.code`（`INVALID_INPUT`/`AUTHOR_NOT_FOUND`/`BOOK_NOT_FOUND`） | 异常裸奔，客户端只能看 message |
| 可空性 | 可能失败的字段声明为可空，避免规范噪音错误 | 全 `!`，每个业务错误变成两条 |
| 调试 | `/graphiql` + `/graphql/schema`（SDL） | 无 |
| 端口 | 8100 | 8080（与 admin 冲突，且实际没启动容器） |

## 2. 目录结构

```
src/main/java/org/asura/graphql/
├── AsuraGraphqlApplication.java
├── controller/                      # schema 与 Java 的接缝（Resolver 与 Controller 同层）
│   ├── LibraryQueryController.java  # @QueryMapping：book/books/author/authors/stats
│   ├── LibraryMutationController.java # @MutationMapping：addBook
│   ├── AuthorBooksResolver.java     # @BatchMapping：Author.books（一次批量）
│   ├── BookAuthorResolver.java      # @BatchMapping：Book.author（反方向同样批量）
│   └── dto/{AddBookInput,StatsResponse}
├── config/
│   ├── GraphQlExceptionResolver.java # 异常 → 带 code 的 GraphQLError
│   └── LibrarySeedData.java          # 3 位作者 8 本书，幂等
├── domain/{Author,Book,BookPage}
├── repository/{InMemoryAuthorRepository,InMemoryBookRepository}
├── service/{LibraryService, dto/AddBookCommand}
└── exception/{GraphQlApiException,AuthorNotFoundException,BookNotFoundException}
src/main/resources/graphql/schema.graphqls
```

## 3. 启动

```bash
mvn -B -pl asura-graphql -am -DskipTests clean package
java -jar asura-graphql/target/asura-graphql-1.6.0-SNAPSHOT.jar
```

实测 `Started ... in 3.212 seconds`、`Tomcat started on port 8100`。
浏览器打开 <http://localhost:8100/graphiql> 直接写查询。

## 4. 接口

```
POST /graphql          唯一数据端点
GET  /graphql/schema   打印后的 SDL（spring.graphql.schema.printer.enabled=true）
GET  /graphiql         307 → /graphiql?path=/graphql
GET  /actuator/health
```

```bash
# 查书 + 作者
curl -s localhost:8100/graphql -H 'Content-Type: application/json' \
  -d '{"query":"{ book(id:\"b1\") { title year author { name } } }"}'
# {"data":{"book":{"title":"看不见的城市","year":1972,"author":{"name":"伊塔洛·卡尔维诺"}}}}

# 分页
curl -s localhost:8100/graphql -H 'Content-Type: application/json' \
  -d '{"query":"{ books(page:2, size:3) { total page size items { title } } }"}'
# total=8, page=2, size=3, items=[小径分岔的花园, 虚构集, 倾城之恋]

# 三个作者连带作品（一次批量查询）
curl -s localhost:8100/graphql -H 'Content-Type: application/json' \
  -d '{"query":"{ authors { name books { title } } }"}'

# 新增
curl -s localhost:8100/graphql -H 'Content-Type: application/json' \
  -d '{"query":"mutation { addBook(input:{title:\"新书\", authorId:\"a2\", year:2020, priceCents:1900}) { id title } }"}'

# 错误：错误码在 extensions.code
curl -s localhost:8100/graphql -H 'Content-Type: application/json' \
  -d '{"query":"mutation { addBook(input:{title:\"x\", authorId:\"nobody\", year:2020, priceCents:100}) { id } }"}'
# {"errors":[{"message":"作者不存在：nobody","extensions":{"code":"AUTHOR_NOT_FOUND","classification":"BAD_REQUEST"}}],"data":{"addBook":null}}
```

## 5. 关键写法

- **`@BatchMapping` 返回 `Map<父对象, 子列表>`**，不是 `List`。引擎靠这个 Map 把结果分回各自的父对象；
  父对象必须是 record 或手写 equals/hashCode 的类，否则匹配不上。
- **N+1 是两个方向的事**：`Author.books` 要批量，`Book.author` 也要批量。只做一边，
  `books { author { name } }` 照样每本查一次作者。
- **把批量次数变成可查询的字段**（`stats`）。N+1 的结果是对的，只是慢，从响应里看不出来；
  只有把"查了几次"暴露出来，测试才能断言它。
- **可能因输入失败的字段声明为可空**（`books: BookPage` 而不是 `BookPage!`）。
  非空字段一旦返回 null，引擎会额外补一条 `NullValueInNonNullableField` 规范错误。
- **`@Argument` 用包装类型**：客户端不传参数时绑定进来的是 `null`，`int` 直接 NPE；
  schema 里的默认值不保证被填进参数。
- **GraphQL 的错误默认走 HTTP 200**：客户端拿不到状态码，只能靠 `extensions.code` 判断。
  所以异常要翻译成带 `code` 的 `GraphQLError`，而不是让它冒泡成 `INTERNAL_ERROR`。
- **`size` 必须有上限**：`books(size:100000)` 是一次内存放大攻击。
- **`page` 只校验下界不够，偏移量要用 `long` 算**：`(page-1)*size` 在 `page=2147483647`、`size=20` 时
  溢出成负数，`subList(负数, ...)` 抛 `IndexOutOfBoundsException`，客户端拿到的是 `INTERNAL_ERROR`——
  一个纯参数问题被报成服务端 bug。换成 `long` 后这种页码自然落到"超出末页"，返回空页 + 正确的 `total`。
- **schema 是自引用的（`Author.books → Book.author → ...`），必须设查询深度上限**：
  `DepthLimitInstrumentation` 在执行前静态检查文档深度，超限直接中止，一个 DataFetcher 都不会被调用；
  中止错误带 `extensions.code = QUERY_TOO_DEEP`，和其余业务错误码同一套契约。Boot 会把容器里所有
  `Instrumentation` Bean 装到 `GraphQlSource` 上，注意它自己也会注册 `graphQlObservationInstrumentation`，
  所以测试里断言"集合中有这一条"而不是"只有一条"。
- **深度上限必须给自省查询留一档**：业务 8 层，自省 20 层。原因见坑 7——GraphiQL 的自省文档就是 13 层。

## 6. 实测踩过的坑

1. **只有 `spring-boot-starter-graphql` 时应用能启动，但没有 web 容器。**
   原 pom 里 `spring-webflux` 是 `test` scope，所以 `java -jar` 起来后端口 8080 不监听、
   `/graphql` 连不上——日志里那行 `Started ... in 1.759 seconds` 是纯误导。
   补 `asura-webmvc-deps` 后才有 Tomcat。
2. **非空字段 + 业务异常 = 两条错误。**
   `addBook: Book!` 返回 null 时，响应里除了 `AUTHOR_NOT_FOUND` 还会跟一条
   `The field at path '/addBook' was declared as a non null type ...`。改成可空后只剩一条，`data.addBook = null`。
3. **`spring-graphql-test` 2.1.0 移除了 `GraphQlTester.create(GraphQlSource)`**，
   只剩 `GraphQlTester.builder(GraphQlTransport)`。与其自己拼 transport 把测试绑死在版本上，
   不如直接用原生 `HttpClient` 断言 HTTP 契约——这也是本模块 IT 的写法和仓库其他模块一致的原因。
4. **`DataFetchingEnvironment` 是 graphql-java 的类**（`graphql.schema`），不是 spring-graphql 的，
   写异常解析器时 import 错了会编译不过。
5. **`stats` 和 `authors` 在同一个请求里并行求值，`stats` 往往先算完。**
   `{ authors { books } stats { bookBatchCalls } }` 读到的批量次数是 0——不是没批量，是还没发生。
   要观测批量次数，必须在批量查询之后再发一次 `stats`（测试里就是这么做的）。
6. **`IndexOutOfBoundsException` 会被报成 `INTERNAL_ERROR`。** `books(page: 2147483647, size: 20)` 在
   `int` 乘法溢出后 `from` 变负，`subList` 直接抛；异常不属于 `GraphQlApiException` /`IllegalArgumentException`，
   解析器返回 null，客户端看到的是一个语焉不详的服务端错误，日志里也只有一条栈。
7. **深度限制把 GraphiQL 自己锁在门外。** 直接挂 `new MaxQueryDepthInstrumentation(8)` 之后，
   `POST /graphql` 里跑 `__schema { ... }` 返回
   `maximum query depth exceeded 13 > 8`（`classification: ExecutionAborted`，无 `data`）。
   13 层是 GraphiQL 打开页面时发的标准 IntrospectionQuery 的深度，于是 `/graphiql` 页面能打开、
   网络请求也是 200，但 schema 面板全空——服务端日志一切正常，只有站在浏览器里的人看得见。
   修法是按操作分两档：**顶层每一个**选择都是 `__` 开头的元字段（含藏在 fragment / inline fragment 里的）
   才按自省算，用 20 层上限；其余一律 8 层。20 这个数不是随手取的——graphql-java 自己也有
   `BadFaithIntrospection` 检查，深度超过 20 直接拒，两档正好衔接。判据为什么必须是"全部"而不是"含有"，
   见下面第 9 条。
9. **自省豁免写宽一个词，深度限制就废了。** 第一版判据是"顶层**含有** `__` 开头的元字段就算自省"，
   而 `__typename` 也是元字段——Apollo / urql 这类客户端每次请求都会自动补上它。实测同一份 9 层查询：
   不带 `__typename` 时 `maximum query depth exceeded 9 > 8`；末尾加一个 `__typename` 后，
   整条请求被当成自省、用 20 层预算**完整执行**，返回几十 KB（3 个作者 × 各自 3 本书 × 4 层递归）。
   请求体只多 12 个字节，深度限制形同虚设，而且从响应里看不出任何异常。
   修法是把判据从"含有"改成"**全部**"：`{ __typename }`、`{ __schema { ... } }` 仍算自省，
   `{ authors { ... } __typename }` 和 `{ __schema { ... } authors { ... } }` 都回到 8 层业务档。
   教训是**白名单式的安全判定不能用 `any`，只能用 `all`**——只要给"混进去一个"留口子，
   客户端默认行为就能把口子撑开。
10. **首版 `StatsResponse` 只有 `authorSingleCalls`**，于是反方向的批量（`Book.author`）在指标上完全看不见：
   实测 `books{items{author{name}}}` 之后 `authorSingleCalls` 仍是 0，看起来像"根本没查"。
   补了 `authorBatchCalls` 才看得到那 1 次批量调用。

## 7. 测试

```bash
# 单元 85 条
mvn -B -pl asura-graphql -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成 18 条（RANDOM_PORT + 原生 HttpClient），不启任何容器
mvn -B -pl asura-graphql -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **207/207 = 100%**、分支 **86/86**、方法 73/73、类 21/21（`verify -Pcoverage` 读 `target/site/jacoco/jacoco.xml`）。

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `controller/AuthorBooksResolverTest` | 5 | 3 个作者只查 1 次库、无书作者映射成空列表、结果按入参顺序、书不串门、空入参不查库 |
| `controller/BookAuthorResolverTest` | 5 | 同作者去重成 1 个 id、每本书独立 key、作者缺失整批失败并点名书与 authorId、空入参 |
| `controller/LibraryQueryControllerTest` | 5 | 五个查询全是纯转发：id 原样下传、null 不被控制器填默认值、返回值原样上抛 |
| `controller/LibraryMutationControllerTest` | 4 | `input=null` 提前拒且不碰服务层、四个字段按位置映射、价格单位不做换算、服务层异常原样冒出 |
| `config/GraphQlExceptionResolverTest` | 5 | 业务异常码进 `extensions.code`、两个码互不相同、`IllegalArgumentException` 归 `INVALID_INPUT`、认不出的返回 null、extensions 只有 code |
| `config/LibrarySeedDataTest` | 5 | 空库播种 3 作者 8 书、跑两次不重复、已有数据整体跳过、每本书的 authorId 都真实存在、种子数据过得了 `Book` 校验 |
| `service/LibraryServiceTest` | 13 | 分页默认值/上限/下界、`page` 取 int 上限返回空页、书与作者不存在、三个字段校验、写入后可查、分组、去重、stats 分列、authors |
| `repository/InMemoryBookRepositoryTest` | 9 | 插入顺序、页码越界仍给正确 total、巨大页号不溢出、最后一页截断、批量计一次、空/null 集合不计、单/批分离、`nextId`、`findAll` |
| `repository/InMemoryAuthorRepositoryTest` | 6 | 批量/单条计数分离、空/null 集合、`existsById` 不污染计数、`findAll` 顺序与快照 |
| `domain/DomainValidationTest` | 7 | 空白与 null 的 id/名称/authorId 都被拒、`year` 上界与 `priceCents` 下界、record 按值相等、`BookPage` 复制并冻结 items |
| `config/GraphQlQueryLimitConfigTest` | 2 | 容器里真的有 `DepthLimitInstrumentation` Bean（没注册成 Bean 时限制静默失效）、自省上限高于 GraphiQL 的 13 层 |
| `config/DepthLimitInstrumentationTest` | 12 | 自省判定的每条分支（纯元字段 / 具名 fragment / inline fragment / 找不到的 fragment / 套娃超 4 层 / 没有元字段的 fragment / **业务查询夹带 `__typename` 不算自省** / 自省与业务混在顶层也不算）、真跑一次执行验证超限错误码与自省豁免（含 `__typename` 绕过手法必须被拦） |
| `exception/GraphQlApiExceptionTest` | 3 | 码与消息分离、子类各带稳定码、是 unchecked |
| `AsuraGraphqlApplicationTest` | 4 | `@SpringBootApplication`、默认构造器无副作用、`main` 委托给 `SpringApplication.run` 且 `args` 透传 |

| 集成测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `GraphQlApiIT` | 18 | 查询带出作者、分页元信息、`size` 超限只一条错且 `data.books=null`、巨大页号返回空页、深嵌套查询被深度限制挡住且一次库查询都没发、夹带 `__typename` 不能绕过深度限制、第 8 层放行第 9 层拦住的边界、GraphiQL 标准自省查询（深度 13）放行、两个方向的批量差值=1、mutation 后总数 +1 且能查回、两个业务错误码、字段越界、查不到的书 data 不为 null、字段名写错仍 200、`/graphql/schema`、`/graphiql` 307、非 JSON 400 |

三条值得单独说明的：

- **解析器的断言重点是"调用了几次"，不是"数据对不对"**。把 `@BatchMapping` 换成 `@SchemaMapping`，
  结果一模一样，只有仓储计数会从 1 变 3。单元层面用 `verify(service).booksByAuthorIds(List.of(...))`
  加 `verifyNoMoreInteractions` 钉住，集成层面用 `stats` 的前后差值钉住。
- **空列表 ≠ null**。`Author.books` 是 `[Book!]!`，一个没书的作者如果映射成 `null`，
  整个 `data` 会变成 `null`，客户端只看到"cannot return null for non-nullable field"。
  `BookAuthorResolver` 反方向更进一步：作者数据坏了主动抛 `IllegalStateException` 并带上书 id 与 authorId，
  半成功比整批失败更难查。
- **`GraphQlExceptionResolver` 用子类把 `protected resolveToSingleError` 提成 public 来测**，
  而不是走公开的 `resolveException(环境, 异常)`：后者要造 `DataFetchingEnvironment`，
  而实现压根不读它，为不读的参数造 mock 只是把测试绑在 Spring GraphQL 的内部分发逻辑上。

## 8. 上生产前要补的

- **分页换成 Cursor（Relay Connection）**：offset 分页在数据增长后越翻越慢，而且插入会被翻页重复。
- **查询复杂度限制**：深度已经有了（`DepthLimitInstrumentation`，业务 8 层 / 自省 20 层），但复杂度还没有——
  `{ a: book(id:"b1"){...} b: book(id:"b2"){...} ... }` 一次上千个别名同样能拖垮服务，
  补 `MaxQueryComplexityInstrumentation` 需要先按 schema 标定每个字段的权重。
- **mutation 用结果联合类型**（`AddBookResult = Book | UserError`）代替"异常 + 可空"，
  这是 Relay 风格的做法，客户端能显式处理失败分支。
- **鉴权**：字段级授权（`@PreAuthorize` + `SecurityContext`），现在接口完全开放。
- **生产关掉 `/graphiql` 与 `/graphql/schema`**：`spring.graphql.graphiql.enabled=false`、`schema.printer.enabled=false`。
- **`stats` 挪出业务 schema**：诊断数据应该在 actuator 或在非生产 profile 下才暴露。
- **换成真正的 DataLoader 配置**：现在靠 `@BatchMapping` 的默认行为；有跨多个关联的复杂图时，
  需要显式注册 `DataLoader` 并控制 per-request 缓存与批量窗口。
- **订阅（Subscription）**：需要 WebSocket 或 SSE，本模块未启用。
