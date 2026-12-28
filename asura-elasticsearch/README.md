# asura-elasticsearch

Elasticsearch 的生产级用法：索引建模（Text / Keyword 分工）、声明式仓库 + NativeQuery 双轨查询、
全文检索（多字段权重 + 高亮）、结构化过滤、排序分页、聚合统计。

## 1. 目录结构

```
org.asura.elasticsearch
├── AsuraElasticsearchApplication   # 只启动；@ConfigurationPropertiesScan
├── config
│   ├── AsuraElasticsearchProperties # asura.elasticsearch.*：高亮标签、默认页大小、超时
│   └── ElasticsearchJsonMapperConfig # 让 ES 客户端也用 Jackson 3（Boot 4.2 只给到 Jackson 2）
│   └── ProductIndexInitializer      # 启动时建索引（mapping 来自实体注解，已存在就跳过）
├── domain/Product                   # @Document + @Setting + @Field，检索/过滤字段分开
├── repository/ProductRepository     # 派生查询 + @Query 原生 DSL，只放简单场景
├── service
│   ├── ProductSearchService         # 写入/搜索/聚合，复杂查询走 NativeQuery
│   └── exception                    # ProductNotFound / ProductSearch
└── web
    ├── ProductController            # 建索引、搜索、查询、删除、统计、手动刷新
    ├── dto                          # 请求体 + 对外视图（不直接暴露领域对象）
    └── exception/ApiExceptionHandler # 404 / 400 / 503
```

## 2. 启动

```bash
docker run -d --name asura-es -p 9200:9200 \
  -e discovery.type=single-node -e xpack.security.enabled=false \
  -e ES_JAVA_OPTS="-Xms512m -Xmx512m" \
  docker.elastic.co/elasticsearch/elasticsearch:9.2.0
mvn -pl asura-elasticsearch -am spring-boot:run
```

端口 8097，集群地址走 `ELASTICSEARCH_URIS`（默认 `http://127.0.0.1:9200`）。
索引 `asura-products` 在启动时由 `ProductIndexInitializer` 创建，已存在就跳过。

## 3. 接口

| 场景 | 命令 |
| :--- | :--- |
| 建索引 | `curl -X POST localhost:8097/api/products -H 'Content-Type: application/json' -d '{"name":"机械键盘","description":"87 键青轴","category":"外设","tags":["键盘"],"price":599,"stock":10}'` |
| 搜索 | `curl -X POST localhost:8097/api/products/search -H 'Content-Type: application/json' -d '{"keyword":"机械键盘","category":"外设","minPrice":100,"maxPrice":800,"sort":"PRICE_DESC","page":0,"size":10}'` |
| 按 id 查 | `curl localhost:8097/api/products/{id}` |
| 统计 | `curl localhost:8097/api/products/stats` |
| 删除 | `curl -X DELETE localhost:8097/api/products/{id}` |
| 手动刷新 | `curl -X POST localhost:8097/api/products/refresh` |

反馈是实时的：**写完立刻搜不一定能搜到**，ES 默认 1 秒后才可见。测试和“写完要立刻看到”的场景先调 refresh。

所有错误统一返回 `application/problem+json`（RFC 9457），业务错与框架错同一套信封：

| 情况 | 状态码 | `title` |
| :--- | :--- | :--- |
| 商品不存在 | 404 | 商品不存在 |
| 搜索条件自相矛盾（`minPrice > maxPrice`、深翻页） | 400 | 搜索条件非法 |
| 请求体校验失败（漏字段、超范围） | 400 | 参数校验失败（带 `errors` 字段映射） |
| 请求体不是合法 JSON / 值类型不对 / `sort` 拼错 | 400 | 请求体无法解析（`sort` 拼错时列出可选值；类型不对时透出 Jackson 原话第一句，如 `Cannot deserialize value of type java.lang.Double from String "abc"`，不带 `at [Source: ...]`） |
| ES 不可用（写入、查询、删除、刷新、聚合、搜索） | 503 | 搜索失败 |
| 其他未处理异常 | 500 | 服务内部错误（detail 固定「请稍后重试」） |
| 路径不存在 | 404 | 资源不存在（detail「接口不存在：GET /api/nope」） |
| 路径对、方法错 | 405 | 请求方法不支持（另带 `supported`） |
| 请求体 `Content-Type` 不对 | 415 | 请求体类型不支持（另带 `supported`） |
| `Accept` 要的格式产不出来 | 406 | 无法产出客户端要求的格式（另带 `producible`） |

每条错误体都有 `type: about:blank`、`instance` 指回请求路径，响应头写死 `application/problem+json`
——错误响应**不参与内容协商**，否则 `Accept: application/xml` 打 405/406 会拿到空 body。

`sort` 大小写不敏感（`price_asc` 与 `PRICE_ASC` 等价）。按价格/时间排序时 ES 不算相关性得分，
响应里的 `score` 归一成 `0`——直接透 NaN 会被序列化成字符串 `"score":"NaN"`，前端按数字解析就炸。

## 4. 容易踩的坑

**空索引的 avg 桶是 `null`，不是 `NaN`。** `avg().value()` 返回的是 `Double`，没有文档时 ES 给 `"value": null`，
直接拆箱就是 NPE——`GET /api/products/stats` 回 500「服务内部错误」，而这是新部署第一天的必然状态。
归一化要同时接住 `null`、`NaN`、`Infinity` 三种，少一种就是一条 500。

**错误响应自己也要过一次内容协商。** `@ExceptionHandler` 返回 `ProblemDetail` 而不写死 `Content-Type` 时，
这具 body 仍按 `Accept` 协商：`Accept: application/xml` 打 405/406 得到空 body，`Accept: text/html`
得到 Whitelabel 页。`ResponseEntity` 上给了具体 Content-Type 后 Spring 就不再协商——错误一律写死
`application/problem+json`，成功响应才走协商（否则 406 这条分支永远走不到）。

**`ProblemDetail.forStatusAndDetail` 造出来的 `type` 是 `null`。** 序列化时框架会补 `about:blank`，
但自己断言或手写流时就是 `null`，可以 NPE。信封工厂里显式 `setType`。

**Text 和 Keyword 用错，过滤和聚合会静默失效。** `category` 建成 Text 后，`term` 查询拿整串去匹配分词后的词条，
永远查不到；`terms` 聚合同理。判断标准：会分词检索的用 `Text`，会精确过滤/排序/聚合的用 `Keyword`。
本模块 `name` 是 Text（检索），`category`/`tags` 是 Keyword（过滤与聚合）。

**`must` 和 `filter` 不是同义词。** `must` 影响相关性得分且不可缓存，`filter` 不影响得分、可缓存。
关键词放 `must`（要算分），分类/标签/价格放 `filter`（要快）。写反了性能差、排序还乱。

**分页有 10000 条上限。** 深翻页（`from + size > 10000`）会直接报 `result window is too large`，
要用 `search_after`。请求体的 `size` 也必须有上限，否则一个 `size=10000` 就能把节点打满。

**总数默认不准。** 不给 `track_total_hits` 时，超过 10000 条只返回下界。列表页要显示准确总数就得开，
但代价是多扫一遍，只在真正需要总数的接口上开。

**索引 mapping 不可变。** 已有字段想从 Text 改 Keyword，`putMapping` 会被拒绝；
只能新建索引 + `_reindex`。所以本模块把分片/副本放在 `@Setting`、把建索引放在启动器里，
改动都在可 review 的代码中，而不是指望框架自动迁移。

**时间存 `Instant`，别存 `LocalDateTime`。** 踩过：`LocalDateTime` + `date_optional_time` 在 Spring Data
Elasticsearch 6.x 里会被写成纯日期 `2026-12-05`，读回来直接
`Unable to convert value '2026-12-05' to java.time.LocalDateTime`。存 UTC 的 `Instant`（带 `Z`），展示层再转时区。

**别用 `@Document(createIndex = true)` 建生产索引。** 它发生在仓库初始化阶段，失败信息埋在一堆 Bean 创建异常里，
分不清是连不上还是 mapping 错。显式建索引能打日志、能控制顺序，也方便加 ILM/别名。

**Boot 4 把 ES 自动配置拆成了两个模块**（`spring-boot-elasticsearch` + `spring-boot-data-elasticsearch`），
好在 starter 都带上了；但如果手工只引 `spring-data-elasticsearch`，就会重演 kafka 那种“配置齐全但不生效”。

**配置项写了不等于生效。** `asura.elasticsearch.request-timeout` 原来只是躺在 yaml 里，
注释写着“超过就降级”，代码里没有任何一处读它——单次查询根本没有超时。现在 `search()` 把它设到
`NativeQuery.setTimeout(...)` 上，并且有测试断言抓回来的 Query 真带着 3 秒。

**深翻页会以 500 的形式暴露。** `from + size > 10000` 时 ES 抛 `result window is too large`，
这是 unchecked 异常，一路冒到 Spring 默认错误页就是 500——调用方以为服务挂了。
现在发请求前先校验，返回 400 并直接告诉调用方用 `search_after`。

**ES 客户端异常不包一层就是 500。** `operations.search` 抛的是 `DataAccessException` /
co.elastic 的 `ElasticsearchException`，都是 unchecked；原来只有聚合那条路 catch 了 `IOException`，
索引不存在、集群拒绝请求全漏成 500，而接口契约写的是 503。现在统一包成
`ProductSearchException`（`search` 与 `stats` 两条路都包）。

**注释里写着 keyword 子字段，注解里却没有。** `name` 的 javadoc 一直说“同时提供 keyword 子字段用于精确匹配/排序”，
但 `@Field(type = Text)` 没有 `fields`。照着注释写 `Sort.by("name.keyword")`，ES 回
`No mapping found for [name.keyword]`。改用 `@MultiField(mainField=…, otherFields=@InnerField(suffix="keyword",…))`，
并在 `ProductSearchIT` 里真按它排了一次序。**注意这会改 mapping**：已有索引要按第 6 节的做法 reindex。

**建索引失败原来只打一行日志就继续启动。** 进程活着、索引不存在，之后每次写入/查询都报
`index_not_found`，报错点离根因很远。现在 `createWithMapping()` 返回 false 或抛异常都直接
`IllegalStateException` 终止启动。

**`default-page-size: 0` 会在第一次请求时才炸。** 由 `PageRequest.of` 抛
`IllegalArgumentException`，再被 `ApiExceptionHandler` 翻成 400「搜索条件非法」——
明明是配置写错，却让调用方背锅。现在在 `AsuraElasticsearchProperties` 的紧凑构造器里校验
（页大小 1~100、超时必须为正）。

**自定义异常出口必须 `@Order(HIGHEST_PRECEDENCE)`。** Boot 自带的
`ProblemDetailsExceptionHandler` 也是个 `@ControllerAdvice`，并且把
`MethodArgumentNotValidException`、`HttpMessageNotReadableException` 都声明成了处理器。
自己的 advice 不写 `@Order` 时是 `LOWEST_PRECEDENCE`，后者的 "Invalid request content."
"Failed to read request" 会先命中——精心拼的字段级提示永远跑不到，而且没有编译期/启动期报错。

## 4.1 为什么 ES 客户端也用 Jackson 3

Boot 4.2 的 `ElasticsearchClientConfigurations` 只提供 `JacksonJsonpMapper`（Jackson 2）、JSON-B、Simple 三种选择，
**没有 Jackson 3 的选项**——它按 classpath 里存在哪个类来决定，不读配置属性。想统一就只能自己声明
`JsonpMapper` bean（`ElasticsearchJsonMapperConfig`）：Boot 那几个内部配置都带 `@ConditionalOnMissingBean`，
用户配置先于自动配置生效，声明了就不再建 Jackson 2 那个。

为什么值得换：`JacksonJsonpMapper` 内部是**另一套** Jackson 2 `ObjectMapper`，默认值和 HTTP 层不同
（未知字段在 2 里默认报错、在 3 里默认忽略）。同一个进程两套 JSON 栈，"为什么 HTTP 收下的字段在 ES 里丢了"
会非常难查。注意这不会让 Jackson 2 从 classpath 消失：`elasticsearch-java` 的 pom 自己依赖它，排除不掉；
换的是**运行时到底用哪套**。

这一条唯一的证据是 `ProductSearchIT.clientUsesJackson3Mapper` 断言 `JsonpMapper` 的真实类型——
如果 bean 没生效，读写照样正常，其他用例一条都不会红。

## 5. 测试

```bash
mvn -pl asura-elasticsearch -am test                    # 单元测试，不需要 Docker
mvn -pl asura-elasticsearch -am verify -Pintegration     # 集成测试，Testcontainers 起 ES 9.2.0
```

107 条单元 + 20 条集成。纯单测口径行 **294/294 = 100%**、分支 **147/147 = 100%**、方法 90/90；
PIT 变异 **98.8%（killed 161/163）**，存活 2 个都是 `originalJacksonMessage` 里两个 `!` 取反的等价变异（已逐条登记）。

跑 IT 前先 `export TESTCONTAINERS_HOST_OVERRIDE=127.0.0.1`：macOS 上 `localhost` 优先解析成 IPv6 `::1`，
而 Docker Desktop 的端口只发布在 `127.0.0.1`，不加这一行 19 条会全红且报错像"随机端口没人监听"。

- `ProductMappingTest`（3）：索引名与分片副本、Text/Keyword 分工、`name.keyword` 子字段、日期格式——防“悄悄改坏 mapping”
- `ProductSearchServiceTest`（34）：查询构造本身的契约——关键词进 `must`（参与打分）、
  分类/标签/价格进 `filter`（可缓存）、range 单边边界、空条件不加子句、聚合请求 `size=0` 且带两个聚合；
  外加超时真的设上了、深翻页被拒、ES 的 unchecked 异常（`DataAccessException` 与客户端
  `ElasticsearchException` 两种）在**写入/查询/删除/刷新**上都包成 503、聚合桶缺失/类型不符/NaN/Infinity 的归一、
  排序时 `NaN` 得分归一成 0、高亮查询真的挂到 ES 请求上（前后缀 + `name`/`description` 两字段）、`minPrice == maxPrice` 这种单点区间放行
- `ProductControllerTest`（18）/ `ProductControllerDirectTest`（3，直接调 Controller 方法本体：`@WebMvcTest` 在 PIT 下不构成判据）/ `ApiExceptionHandlerTest`（35）/ `ProductSearchRequestTest`（3）/
  `ProductIndexInitializerTest`（4）/ `AsuraElasticsearchPropertiesTest`（4）/ `ProductViewTest`（1）/ `ElasticsearchJsonMapperConfigTest`（1，直接调 `jsonpMapper()` 钉住 Jackson 3）/ 启动类：
  HTTP 状态码与错误体（含漏传 `price` 时点名 `price`、`sort` 小写可用、`sort` 拼错列可选值）、
  业务五类出口 + 框架四条（404/405/415/406）各自的 `title`/`detail`、信封三件套（problem+json / `type` / `instance`）、
  `sort` 的解析约定、建索引幂等与失败快速退出、配置下界与两个合法端点（1 / `MAX_PAGE_SIZE`）、tags 为 null 的视图、Jackson 2 与 Jackson 3 两套异常都能取到原话（含 `getOriginalMessage` 自己抛时的兜底、消息以 `at [Source` 开头的边界）
- `ProductSearchIT`（12）：写入读回、关键词命中 + 高亮、分类 + 价格过滤、标签 terms 过滤、
  **客户端 JsonpMapper 是 Jackson 3**（`Jackson3JsonpMapper`，不是 Boot 默认的 `JacksonJsonpMapper`）、
  价格倒序分页、分类聚合与均价、查不到抛异常、区间参数传反被拒，
  以及三条只有真 ES 才能验证的：声明式 Repository 的派生方法与 `@Query` 真能跑、
  `name.keyword` 能排序、深翻页在服务层被拒

- `HttpEnvelopeIT`（8）：真打随机端口验「框架 4xx 与业务错同形状」——未知路径（含 `Accept: text/html`）、
  405（含 `Accept: application/xml`）、415、406、坏 JSON、商品不存在。

集成测试继承 `asura-test` 的 `AbstractElasticsearchIntegrationTest`（GenericContainer 起单节点、关 security）。
这个基类有两个必须保留的启动参数：`ES_JAVA_OPTS=-Xms1g -Xmx1g`（512m 时 ES 9 起得来但分片永远不 active）
和 `-Ecluster.routing.allocation.disk.threshold_enabled=false`（宿主机 Docker 虚拟盘常年 95%+ 时会触发
flood 水位，索引直接 red，写入全回 `primary shard is not active`）。

## 6. 真实端口实测记录（ES 9.2.0 单节点，端口 8097）

| 场景 | 改造前 | 改造后 |
| :--- | :--- | :--- |
| 漏传 `price` | 400「JSON parse error: Cannot map null into type double」 | 400「price: 价格不能为空」+ `errors.price` |
| 价格 `-1` / 名称为空白 / `size=1000` | 400，`{timestamp,status,error,path}`，不说哪个字段 | 400「参数校验失败」+ 字段级 detail |
| `sort: price_asc` | 400「not one of the values」 | 200（大小写不敏感） |
| `sort: cheap` | 400 同上 | 400「请求体无法解析」+ 列出可选值 |
| `"price":"abc"` | 400「请求体不是合法 JSON，或字段类型不匹配（…必填）」（通用兜底，不提 abc） | 400「请求体无法解析」+ Jackson 原话：`Cannot deserialize value of type java.lang.Double from String "abc"` |
| ES 挂掉时 `POST /`、`GET /{id}`、`DELETE /{id}`、`refresh` | 500 默认错误体 | 503「搜索服务暂时不可用」 |
| 按价格排序的 `score` | `"score":"NaN"`（字符串，前端解析失败） | `0.0` |
| 未知路径 / 错误 method | Spring 带英文 `ProblemDetail`：`Method 'PUT' is not supported.`、`No static resource api/nope.`，无 `supported`/`instance` | 404 / 405 中文信封 + `supported` + `instance` |
| 同上 + `Accept: application/xml` | 405 空 body | 405 全量 JSON |
| `Accept: application/xml` 打 `/stats` | 406 空 body | 406 中文信封 + `producible` |
| `Content-Type: text/plain` 打 `POST /` | 415 英文 `Content-type 'text/plain' is not supported` | 415 中文 + `supported` |
| 空索引打 `/stats` | **500**（avg 桶 `value` 是 `null`，拆箱 NPE） | 200 `{"byCategory":{},"averagePrice":0.0}` |

## 7. 上生产前请自查

- **开 security**：账号密码走环境变量或密钥管理，本模块演示里关掉了 TLS 和认证，别照抄到生产。
- **至少 3 个节点、副本数 ≥ 1**：单节点 + 0 副本挂一台就全没了，`@Setting` 里的值只是为了让本地跑得动。
- **写路径不要 refresh**：本模块的 `refresh()` 是给测试和运维用的；生产靠 1 秒的近实时刷新。
- **中文分词要装插件**：标准分词器把中文按字切，搜索质量和预期差距很大，生产用 IK 等 analyzer 并在 `@Field` 上指定。
- **聚合结果别在应用里全量拉回**：`terms` 的 `size` 要给上限，超大基数聚合考虑 `composite` 分页。
- **慢查询要能查**：打开慢日志（`index.search.slowlog.threshold`），否则线上慢了只能猜。
- **删除是物理删除**：ES 没有事务，删了就是删了；需要软删除就用状态字段，查询时过滤。
- **别名 + reindex**：改 mapping 的标准姿势是新建索引、`_reindex`、切别名，不要让应用直连物理索引名。