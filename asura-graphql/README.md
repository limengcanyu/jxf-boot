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
java -jar asura-graphql/target/asura-graphql-1.2.0-SNAPSHOT.jar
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
6. **首版 `StatsResponse` 只有 `authorSingleCalls`**，于是反方向的批量（`Book.author`）在指标上完全看不见：
   实测 `books{items{author{name}}}` 之后 `authorSingleCalls` 仍是 0，看起来像"根本没查"。
   补了 `authorBatchCalls` 才看得到那 1 次批量调用。

## 7. 测试

单元 20 条，全部不启 Spring：

- `InMemoryBookRepositoryTest`（7）：插入顺序、页码越界仍返回正确 total、最后一页截断、
  批量只计一次、空集合不计、单条与批量分开计数、`nextId` 不重复。
- `InMemoryAuthorRepositoryTest`（3）：批量/单条计数分离、空集合、`existsById` 不污染计数。
- `LibraryServiceTest`（10）：`page`/`size` 默认值、上限 20、下界、书不存在、作者不存在、
  三个字段校验（书名/year/price）、写入后可查、分组、去重、stats 分列。

集成 13 条（`GraphQlApiIT`，`RANDOM_PORT` + 原生 `HttpClient`）：
查询与关联、分页元信息、`size` 超限只一条错误且 `data.books=null`、
`authors.books` 批量差值为 1、`Book.author` 批量差值为 1、mutation 后总数 +1 且能查回、
两个业务错误码、`BOOK_NOT_FOUND` 且 data 不为 null、字段名写错仍是 HTTP 200、
`/graphql/schema` 有 SDL、`/graphiql` 307 且带 `path=/graphql`、非 JSON body 返回 400。

```bash
mvn -B -pl asura-graphql -am test
mvn -B -pl asura-graphql -am verify -Pintegration
```

关键用例是 `batchesAuthorBooks` / `batchesBookAuthors`：断言的是**执行前后计数差值等于 1**，
把解析器换成 `@SchemaMapping` 后会立刻变成 3 而红——这是 N+1 唯一的自动化防线。

## 8. 上生产前要补的

- **分页换成 Cursor（Relay Connection）**：offset 分页在数据增长后越翻越慢，而且插入会被翻页重复。
- **查询复杂度与深度限制**：`graphql-java` 提供 `MaxQueryComplexityInstrumentation` / `MaxQueryDepthInstrumentation`，
  现在没有，一个深嵌套查询就能拖垮服务。
- **mutation 用结果联合类型**（`AddBookResult = Book | UserError`）代替"异常 + 可空"，
  这是 Relay 风格的做法，客户端能显式处理失败分支。
- **鉴权**：字段级授权（`@PreAuthorize` + `SecurityContext`），现在接口完全开放。
- **生产关掉 `/graphiql` 与 `/graphql/schema`**：`spring.graphql.graphiql.enabled=false`、`schema.printer.enabled=false`。
- **`stats` 挪出业务 schema**：诊断数据应该在 actuator 或在非生产 profile 下才暴露。
- **换成真正的 DataLoader 配置**：现在靠 `@BatchMapping` 的默认行为；有跨多个关联的复杂图时，
  需要显式注册 `DataLoader` 并控制 per-request 缓存与批量窗口。
- **订阅（Subscription）**：需要 WebSocket 或 SSE，本模块未启用。
