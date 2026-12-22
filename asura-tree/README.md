# asura-tree

扁平列表 ↔ 多根树：建树、组合条件查询、剪枝。

## 1. 这个模块解决什么问题

后端几乎每个管理系统都有树：菜单、组织架构、物料分类、检查项分组。它们的输入都是数据库里的一维列表（`id / parent_id`），前端要的是嵌套结构。这中间有四件容易出错的事：

- 列表里的父节点被删了，子节点成了孤儿；
- 同一批数据里出现重复 id；
- 父子关系成环，遍历直接栈溢出；
- 只命中一个叶子节点时，前端拿不到从根到叶的路径，菜单渲染不出来。

本模块把这四件事各写一遍可用实现，并给出两条取数路径：一次拉全树前端本地过滤，或服务端过滤只回命中分支。

## 2. 运行

```bash
mvn -pl asura-tree -am spring-boot:run
```

端口 **8185**。演示数据固定 3 个根节点、10 个节点。

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/tree/demo` | 完整森林，不做任何过滤 |
| POST | `/api/tree/query` | 按条件过滤，body 为 `TreeCriteria` |

`TreeCriteria` 三个条件都可选，同时给出时取交集：

```json
{ "nameKeyword": "检查单", "folderId": "root02", "type": "checklist" }
```

```bash
curl -s localhost:8185/api/tree/demo

curl -s -X POST localhost:8185/api/tree/query \
  -H 'Content-Type: application/json' \
  -d '{"nameKeyword":"检查单"}'
```

部分命中的返回仍带完整父级路径：

```json
[{"id":"root02","name":"根节点02","type":"folder","parentId":null,
  "children":[{"id":"folder02","name":"文件夹02","type":"folder","parentId":"root02",
    "children":[{"id":"checklist02","name":"检查单02","type":"checklist","parentId":"folder02","children":[]}]}]}]
```

四类客户端错误共用一个响应形状 `{ error, message }`，`error` 是稳定的机器可读码、`message` 是给人看的中文：

| 场景 | 状态码 | `error` | `message` 示例 |
| --- | --- | --- | --- |
| 请求体读不出来 | 400 | `bad-request` | `请求体不能为空` / `请求体不是合法的 JSON 或字段类型不匹配` |
| 路径不存在 | 404 | `not-found` | `资源不存在：/api/tree/nope` |
| 方法不对 | 405 | `method-not-allowed` | `请求方法不支持：PUT，该路径支持：[GET]` |
| `Accept` 里没有 JSON | 406 | `not-acceptable` | `只支持 JSON 响应，请把 Accept 头改为 application/json` |
| `Content-Type` 不对 | 415 | `unsupported-media-type` | `Content-Type 不支持：text/plain;charset=UTF-8，该路径支持：[application/json]` |

## 4. 类与约定

| 类 | 职责 |
| --- | --- |
| `domain/TreeNode` | 节点：`id / name / type / parentId / children` |
| `domain/TreeCriteria` | 查询条件：`nameKeyword`（模糊）、`folderId`（子树）、`type`（精确） |
| `service/TreeBuilder` | 扁平列表建树，处理孤儿、重复 id、环、超深链；按中文名排序 |
| `service/TreeQueryService` | 先建树再剪枝，返回深拷贝 |
| `service/TreeDemoData` | 固定演示数据 |
| `controller/TreeController` | 上面两个接口 |
| `exception/GlobalExceptionHandler` | 400/404/405/406/415 五条出口，统一成 `ApiErrorResponse` 且都带 `Content-Type`；Jackson 原文换成中文 |
| `dto/ApiErrorResponse` | `error` + `message` 两字段 |

约定：

- **`parentId` 为 `null` 就是根节点**，没有单独的 `isRoot` 字段，避免两处状态可能不一致。
- **`type` 只是标签，不表示"有没有子节点"**。`template`、`plan` 这类节点下面同样可以挂子节点，剪枝时不能用 `type == "folder"` 判断是不是容器——这正是第 8 节那个 bug 的成因。原实现上有个 `isFolder()` 派生方法，整改时删掉了：它既没有调用点，还会被 Jackson 当成属性序列化出去，让接口平白多一个 `folder` 字段。
- 返回的是深拷贝，调用方随便改，源数据不受影响。

## 5. 关键实现说明

**建树是"逐个挂载"而不是"按序扫描"。** 先把所有节点放进 `LinkedHashMap`，再遍历一次把自己的引用塞进父节点的 `children`。这样不要求输入按父在前、子在后排列。

**孤儿按根节点保留。** 父 id 在表里找不到的节点不会静默丢弃，而是当作根节点返回。理由：数据删了一半是最常见的线上状态，静默丢数据会让用户以为"东西没了"，而显示成一个孤立分支至少能看见。

**重复 id 用 `putIfAbsent` 保留第一个并打 warn。** `Collectors.toMap` 默认遇到重复 key 直接抛 `IllegalStateException`，一条脏数据能让整个接口 500。

**环与深度一起算，O(n)。** 建树时不做事前检测，而是在挂载前沿父链向上走一遍：走过的节点把深度记进 `depthOf`，之后遇到同一个节点直接取缓存；本次路径上用 `Set` 判"是否已在栈中"，命中就是环。

改前是每个节点都从自己一路走到根、步数超过节点总数就判环——复杂度 O(n × 深度)，一条一万层的直链要走五千万步。

**树深有上限：64 层。** 只挡环远远不够。一条 5000 层的直链没有环，`detectCycle` 放行，紧接着 `sort` 按层递归就地 `StackOverflowError`；而 `StackOverflowError` 是 `Error` 不是 `Exception`，`@ExceptionHandler(Exception.class)` 接不住，一个脏数据就能打掉请求线程。现在超限抛 `IllegalArgumentException`（文案带实际深度与上限），走 500。64 层对组织架构（一般不到 20）、目录树（不到 50）都够宽，真超过几乎一定是 `parentId` 拼错了。上限是代码常量 `TreeBuilder.DEFAULT_MAX_DEPTH`，`TreeBuilder(int maxDepth)` 这个包内构造器留给测试改小/改大。

**排序用 `Collator.getInstance(Locale.CHINA)`，不用 `String.compareTo`。** 码点序下"乙"（U+4E59）会排在"甲"（U+7532）前面，中文用户一眼就看出不对。实测 demo 数据排序结果是"模版01、文件01、文件夹0101"。

**剪枝保留条件是 `selfMatched || !keptChildren.isEmpty()`。** 不看节点类型、不看有没有 `type=folder`，只要有命中后代就保留自己，从而保住完整路径。

**所有错误响应自己声明 `Content-Type: application/json`。** 不声明的话，Spring 写 body 前还会按请求的 `Accept` 协商一次；客户端写 `Accept: application/xml` 时状态码仍然对、body 却变成 `Content-Length: 0`。406 那条更特殊，必须返回 `byte[]`：协商已经失败，再返回 DTO 还是会协商一次。

## 6. 配置项

`src/main/resources/application.yaml`：

| 键 | 值 | 说明 |
| --- | --- | --- |
| `server.port` | `8185` | 本模块独占端口 |
| `spring.application.name` | `asura-tree` | |
| `logging.level.org.asura.tree` | `DEBUG` | 方便观察建树与剪枝过程 |

没有自定义 `@ConfigurationProperties`：这个模块没有需要外部调整的参数，排序规则、根节点判定、树深上限（`TreeBuilder.DEFAULT_MAX_DEPTH = 64`）都是代码里写死的语义。

## 7. 测试

```bash
mvn -pl asura-tree -am test        # 单元，60 条
mvn -pl asura-tree -Dtest='*IT' verify   # 真起端口，5 条
```

单测 6 个类 60 条，全绿；行覆盖 194/194 = 100%，分支 144/144，方法 42/42，类 9/9。另有 `TreeErrorShapeIT` 5 条（真随机端口）。

- `TreeBuilderTest`（14 条）——建树容错：正常嵌套、孤儿保留、重复 id、成环、中文排序、`id` 为 `null` / 空白、空列表与 `null` 入参、名称缺失节点的排序与同名兜底；新增"65 层抛异常""64 层放行""五千层直链不给栈溢出""乱序扁平列表深度算对"。
- `TreeQueryServiceTest`（12 条）——查询语义：无条件、按名称、按类型、按子树、条件交集、深拷贝、纯空白条件归一，以及那条第 8 节的剪枝回归用例；新增"子树内一个都没命中返回空""名称缺失节点不命中且不 NPE"。
- `TreeControllerTest`（12 条）——接口契约：完整树结构、字段集合、空条件、`null` body、按名称过滤带路径、未知 `folderId`、坏 JSON、空请求体、数字字段、未知路径 404、方法不对 405、`Content-Type` 415。
  这一个类是完整上下文 + `@AutoConfigureMockMvc`，请求真走 `DispatcherServlet`，所以错误形状是在分派层断言的——
  单测直接 `new` 处理器证明不了"框架抛的异常会不会走到这个处理器"。
- `GlobalExceptionHandlerTest`（16 条）——错误文案：剥掉 `at [Source: ...]`、空 body 专用文案、Jackson 双层描述解包、清洗后为空时兜底、根因为空/NPE 防御，以及 404/405/415 三条出口（含 `resourcePath` 为 `null`、支持列表为 `null` / 空集合两种缺数据的兜底）、Jackson 2 与 Jackson 3 各抛一次坏 JSON；新增 406 的 body 与四条出口的 `Content-Type`。
- `TreeNodeTest`（2 条）——无参构造器给出空 `children`、`toString` 不级联子树。
- `AsuraTreeApplicationTest`（3 条）——注解、构造器、`main` 委托 `SpringApplication.run`。
- `TreeErrorShapeIT`（5 条，`@SpringBootTest(RANDOM_PORT)` + `TestRestTemplate`）——demo 正常返回、404 带 body、`Accept: application/xml` 下 406 带 body、DELETE 405 带 body、坏 JSON 400 带 body。
  这五条只能真起端口验：`GlobalExceptionHandlerTest` 直接调方法，看不见"Spring 把它写出去时又协商了一次"。

补测时改了一行主代码：`TreeBuilder.compareId` 里判 `id` 为 `null` 的分支永远走不到（`build` 入口已校验 `id` 非空白），删掉后既少一段死代码，也让分支覆盖能真正到 100%。同时补出一条真缺陷：名称为 `null` 的节点参与排序时，比较器的两个方向原本只有一个被用例走到，补齐后确认排序稳定。

## 8. 踩过的坑

**① 剪枝把整枝子孙丢掉了（真 bug，已修）。** 原实现用 `node.isFolder()`（即 `type == "folder"`）判断"是不是容器"：

```java
boolean keep = selfMatched || (node.isFolder() && !keptChildren.isEmpty());
```

于是 `type` 不是 `folder` 但带子节点的节点（`plan`、`checklist`、`template`），一旦自身不命中条件，它后面命中的子孙就被整枝砍掉。用 `root01 > plan01(plan) > file01(file)` 查 `type=file` 时，修复前返回 **0 个节点**。改成 `selfMatched || !keptChildren.isEmpty()` 后返回完整路径。回归用例：`keepsNonFolderContainerWhenDescendantMatches`。

**② `@RequestBody` 收到 JSON `null` 会 400，不是"无条件"。** body 内容为 `null` 时，Spring 与"没给 body"同样处理（`required=true`），抛 `HttpMessageNotReadableException`。想表达"不过滤"必须传 `{}`，不能传 `null`。测试 `nullBodyIsRejected` 钉住这个行为。

**③ Jackson 默认把数字强转成字符串。** 传 `{"folderId":123}` 不会 400，而是变成 `folderId="123"` 然后查不到、返回空数组。这是 `ALLOW_COERCION_OF_SCALARS` 默认开启的效果，属于全局 JSON 行为，本模块没有为它单独收紧——一旦收紧会影响仓库里所有模块。测试 `numericFolderIdIsCoerced` 把这个现状钉住：哪天变成 400，那是行为变更，需要显式决定。

**④ 返回 `TreeNode` 会直接暴露可写集合。** `children` 是 `ArrayList`，如果把建树结果直接返回给外部，调用方 `add` 一次就污染了缓存/单例里的源数据。`TreeQueryService` 一律返回深拷贝。

**⑤ `target/classes` 里的旧 `application.properties` 会盖掉新配置。** 从 `properties` 换成 `yaml` 后不 `clean` 直接跑，端口仍是 8080，因为两份配置文件同时存在于 classpath。改资源文件后必须 `mvn clean package`。

**⑥ 一个接口两套错误形状（真缺陷，已修）。** 整改前只有 `HttpMessageNotReadableException` 被接住，
404/405/415 落到 Spring 默认响应：`{"timestamp":"...","status":404,"error":"Not Found","path":"/api/nope"}`。
于是同一个接口，400 是 `{error, message}`、404 是 `{timestamp, status, error, path}`，`error` 还是英文 `Not Found`，
前端得为"哪种错误"写两套分支，文案也没法统一交给后端。现在四条出口都返回 `ApiErrorResponse`，
`timestamp` / `path` 不再出现。另外类上补了 `@Order(HIGHEST_PRECEDENCE)`，否则 Boot 自带的
`ProblemDetailsExceptionHandler` 会抢走这几条。

**⑦ 坏 JSON 的中文文案里还夹着 Jackson 的英文（真缺陷，已修）。** 原实现只裁掉 `at [Source: ...]`，
剩下 `Unexpected character ('b' (code 98)): was expecting double-quote to start property name`、
`Cannot deserialize value of type ... from Array value (token `JsonToken.START_ARRAY`)` 这种原文，
`code 98`、`JsonToken` 对调用方毫无意义。现在凡是根因来自 Jackson 就直接给一句
`请求体不是合法的 JSON 或字段类型不匹配`。判定不能写死 `tools.jackson.core.JacksonException`：
Boot 4 的报文转换已经换成 Jackson 3（`tools.jackson`），但这条 classpath 上 Jackson 2 还活着（jjwt 在用），
两个包都会出现，所以按包名前缀沿父类走。单测两条分别让 Jackson 3 与 Jackson 2 各解析一次坏 JSON 来钉住。


**⑧ 深链不报错，直接栈溢出（真 bug，已修）。** 环检测只看"步数有没有超过节点总数"，一条一万层、没有环的直链完全合法，于是 `sort` 与 `TreeQueryService.filter` 的递归就地爆栈。`StackOverflowError` 是 `Error`，任何 `@ExceptionHandler` 都接不住，请求线程直接被打掉。加了 64 层上限，同时把环检测从 O(n × 深度) 改成 O(n)。

**⑨ `Accept: application/xml` 时错误体是空的（真 bug，已修）。** 四条出口的状态码都对，`Content-Length` 全是 0。`curl -H 'Accept: application/xml'` 打 404/405/415/400 各一次，返回的只有响应头。原因是错误处理器返回 `ResponseEntity<ApiErrorResponse>` 却没声明类型，Spring 写出前再协商一次就失败了。现在统一走 `body()` 加 `.contentType(APPLICATION_JSON)`，406 那条单独返 `byte[]`。

## 9. 与旧实现的关系

原模块曾有 `tongyi`、`tongyi2`、`doubao`、`custom` 四套并存实现（其中一份是 `return null` 的半成品），现已合并为上面这一套，`custom` 与三个 demo 的 `main` 方法一并删除。