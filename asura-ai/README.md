# asura-ai

一个 RAG 问答服务的**骨架示例**：文档上传 → 解析切块 → 落库 + 进检索索引 → 提问时先检索再拼提示词。

端口 `8132`，数据落在**本机真实 MySQL 8**（库名 `asura_ai`，启动时按 `db/schema.sql` + `db/data.sql` 建表灌种子，脚本幂等）。
需要先有一个 MySQL（本机 Docker 起一个即可，见第 3 节），不再用内存库冒充数据库。

先说清楚边界：**这里的"向量库"是内存里的关键词匹配，不是真向量检索**。
原因写在下面第 6 节第 1 条。把它当"RAG 的骨架 + Spring AI 的接线示例"看，不要当"向量检索范例"。

## 1. 演示什么

| 能力 | 看哪里 |
| --- | --- |
| JWT 登录、注册、改密、登出（登出后 token 立刻失效） | `AuthController`、`JwtAuthenticationFilter` |
| 上传 → 解析（Tika/PDF）→ 切块 → 双写 chunk 表与检索索引 | `DocumentProcessingServiceImpl` |
| 文档分页、全量、关键词、高级搜索 | `DocumentController` |
| 全文单独取（CLOB 不跟着列表走） | `GET /api/documents/{id}/content` |
| RAG 问答：检索 → 拼提示词 → 调模型，可选对话上下文 | `RAGServiceImpl` |
| 没有模型也能跑：降级为"只回检索片段" | `RAGServiceImpl#answer` |
| 统一 401 / 400 响应 | `SecurityConfig`、`GlobalExceptionHandler` |

## 2. 目录结构

```
asura-ai
├── config/          SecurityConfig（JWT 过滤链、健康检查放行）、VectorStoreConfig（内存索引）
├── controller/      auth / documents / rag / categories / admin
├── domain?          没有独立 domain 层，实体兼作响应体（见第 8 节）
├── dto/             AdvancedSearchRequest、PageResponse
├── entity/          User / Document / DocumentChunk / ConversationMemory / ...
├── mapper/          MyBatis-Plus Mapper（一部分走 XML，一部分走注解）
├── security/        JwtTokenProvider、JwtAuthenticationFilter、UserDetailsServiceImpl
├── service/ + impl/ 业务
└── resources/
    ├── application.yaml
    ├── db/          schema.sql / data.sql（MySQL 方言，幂等）
    └── mapper/      Document / User / OperationLog 的 XML
http/                IDE 直接可跑的请求样例（不在 src 下，不会打进 jar）
```

## 3. 启动

先起一个 MySQL（本机已有 MySQL 直接跳过；没有就用 Docker）：

```bash
docker run -d --name asura-ai-mysql -p 3306:3306 \
  -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
```

再打包启动：

```bash
mvn -B -pl asura-ai -am -DskipTests=true clean package
java -jar asura-ai/target/asura-ai-1.6.11-SNAPSHOT.jar
```

默认连 `127.0.0.1:3306/asura_ai`（库不存在会自动建），账号 `root` / `PassW0rd321`。
换库改环境变量即可：`DB_URL` / `DB_USERNAME` / `DB_PASSWORD`。

同步注意：`spring.sql.init.mode=always`，每次启动都会执行 `db/schema.sql` 和 `db/data.sql`，
两个脚本都写成幂等（`CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE`），重启不会清数据、也不会重复灌种子。

要看健康检查：

```bash
curl localhost:8132/actuator/health   # {"groups":["liveness","readiness"],"status":"UP"}
```

**接真模型**（可选）：

```bash
SPRING_AI_MODEL_CHAT=deepseek \
SPRING_AI_DEEPSEEK_API_KEY=sk-xxx \
java -jar asura-ai/target/asura-ai-1.6.11-SNAPSHOT.jar
```

不接模型时问答接口照样可用，只是回答里带一段"未配置模型 + 检索到的片段"。

## 4. 接口

种子库里**没有任何用户**，先注册再登录：

```bash
curl -s -X POST localhost:8132/api/auth/register -H 'Content-Type: application/json' \
  -d '{"username":"demo","password":"demo1234","email":"demo@asura.local"}'

TOKEN=$(curl -s -X POST localhost:8132/api/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"demo","password":"demo1234"}' | python3 -c 'import sys,json;print(json.load(sys.stdin)["token"])')

# 分页（5 条种子文档）
curl -s -H "Authorization: Bearer $TOKEN" "localhost:8132/api/documents?page=0&size=2"

# 上传：切块后写 chunk 表 + 索引
curl -s -H "Authorization: Bearer $TOKEN" -F "file=@note.txt" localhost:8132/api/documents/upload

# 全文（纯文本）
curl -s -H "Authorization: Bearer $TOKEN" "localhost:8132/api/documents/<id>/content"

# 高级搜索
curl -s -H "Authorization: Bearer $TOKEN" -X POST localhost:8132/api/documents/search \
  -H 'Content-Type: application/json' -d '{"keyword":"架构","author":"赵强"}'

# RAG
curl -s -H "Authorization: Bearer $TOKEN" -X POST localhost:8132/api/rag/ask \
  -H 'Content-Type: application/json' -d '{"question":"机器学习和深度学习的关系"}'

# 带上下文（会落 conversation_memory）
curl -s -H "Authorization: Bearer $TOKEN" -X POST localhost:8132/api/rag/ask \
  -H 'Content-Type: application/json' -d '{"question":"容器化用什么","conversationId":"c-1"}'

# 清上下文 / 登出
curl -s -X DELETE -H "Authorization: Bearer $TOKEN" localhost:8132/api/rag/conversation/c-1
curl -s -X POST -H "Authorization: Bearer $TOKEN" localhost:8132/api/auth/logout
```

错误响应统一是 `{error, status, details?}`（前端拦截器按 `status` 决定踢回登录页 / 弹文案 / 弹通用提示）：

| 场景 | 状态码 | `error` 示例 |
| --- | --- | --- |
| 缺必填查询参数 | 400 | `缺少必要参数：page` |
| 参数类型不对 | 400 | `参数 page 的值无法解析为 int：abc` |
| 请求体坏 JSON / 空 body | 400 | `Unexpected character ('}' (code 125)): expected a value`（`at [Source: ...]` 已裁掉） |
| 请求体校验失败 | 400 | `参数校验失败` + `details` 字段级提示 |
| 上传不是 multipart / 缺文件部件 / 超限 | 400 | `上传请求必须是 multipart/form-data，且需要带文件部件` / `缺少文件部件：file` / `上传文件大小超过限制` |
| 业务规则拒绝（`BusinessException`） | 400 | `用户名已存在`、`旧密码不正确`、`每页数量必须在 1..200 之间：size=99999` |
| 未登录 / token 失效 | 401 | `请先登录` |
| 路径不存在 | 404 | `资源不存在：/api/nope` |
| 按 id 查不到文档/分类/用户 | 404 | `文档不存在：nope-123`（同样带 `status`，不再是空 body 的裸 404） |
| 方法不对 | 405 | `请求方法不支持，该路径支持：[GET]` |
| 服务端故障（NPE、库连不上、模型返回空） | 500 | `系统内部错误`（原始异常只进日志） |

## 5. 关键写法

**JWT 过滤器不该抢着回 401。** 原来的实现在 filter 里判断"没有 token 就 401"，结果
`permitAll()` 完全失效——`/actuator/health` 永远是 401，每加一个免认证路径都得回到 filter 里再写一遍白名单。
正确分工是：filter 只负责"有 token 就解析、无效才拒绝"，没有 token 直接放行，由
`authorizeHttpRequests` 决定要不要拦。401 的响应体用 `authenticationEntryPoint` 统一，才保得住 JSON 形状。

**切块要和索引同源。** 上传时先插 `documents` 拿到主键，再 `processAndStore(file, documentId)`：
每一块既进 `document_chunks` 表，也进索引，两边用**同一个 id**。这样检索命中后能按 id 回查原文，
删文档时也能凭 id 精确地把索引里的条目清掉。

**大字段不要跟着列表走。** `documents.content` 是 LONGTEXT，`@JsonIgnore` 掉，
单独开 `GET /{id}/content`（`text/plain`）。否则一次分页查询可能带出几百 KB 正文。

**密码字段只进不出。** `@JsonProperty(access = WRITE_ONLY)`：注册/改密能传进来，
`/api/auth/me` 之类不会把 bcrypt 哈希吐出去。

**模型是可选的。** 用 `ObjectProvider<ChatModel>` 注入，没有就降级为"只回检索片段"。
同时 `@SpringBootApplication(exclude = ChatClientAutoConfiguration.class)`——Spring AI 的
`ChatClientAutoConfiguration` 会无条件要求一个 `ChatModel`，没有就启动失败，这个自动配置在这里帮不上忙。

## 6. 实测踩过的坑

**① 应用根本起不来：`vectorStore` bean 撞名。**
`VectorStoreConfig` 自己定义了 `vectorStore`，`spring-ai-starter-vector-store-redis` 的自动配置也注册同名 bean，
Boot 4 默认禁止覆盖 → `BeanDefinitionOverrideException`，启动直接失败。
这条依赖在这个模块里本来也装不起来：它要一个 `EmbeddingModel`，而 DeepSeek 只有对话接口。
**删依赖、改 bean 名为 `keywordVectorStore`**，并把这个内存实现改名为 `KeywordMatchingVectorStore`——
它做的是关键词命中数排序，叫 `SimpleVectorStore` 会让人误以为是向量检索。

**② 没 API key 就起不来，等于 clone 下来打不开。**
`spring.ai.model.chat` 的默认语义（matchIfMissing）是"去装配 DeepSeek"，没 key 时抛
`DeepSeek API key must be set`；把 `api-key` 写成 `${DEEPSEEK_API_KEY:}` 更糟——属性存在但为空，
照样进这条路径。最后改成 `chat: ${SPRING_AI_MODEL_CHAT:none}` 默认不装配，再接上第 5 节的降级逻辑。

**③ 表结构和实体对不上，所有查询 500。**
`Document` 有 `title`、`author`，`documents` 表没有这两列，MyBatis-Plus 生成的
`SELECT ... title ...` 直接 `object not found: TITLE`。这个模块此前从没跑通过，所以一直没暴露。
补列 + 补种子数据。

**④ Mapper 方法只有声明，没有 SQL。**
`DocumentChunkMapper.selectByDocumentId`、`ConversationMemoryMapper.selectByConversationId/deleteByConversationId`
都只在接口里写着，既没 XML 也没注解，调用即 `Invalid bound statement (not found)`。
说明这些路径从来没被真正走过（有上下文的问答、按文档取块）。
`DocumentCategoryMapper` 里另外两个方法没人调用，按"名字不能和实现对不上"直接删掉。

**⑤ 删文档只删一行，索引里还在。**
`deleteDocument` 原来只 `deleteById`，chunk 表和索引原封不动，删完还能被 RAG 检索到。
现在是"先按 id 清索引、再清 chunk、最后删文档"。

**⑥ 中文检索等于没检索。**
打分原来是 `query.split("[\\s\\p{Punct}]+")` + `text.contains(word)`。中文没有空格，
切出来只有整句，"什么是机器学习"一条都命中不了，得分全 0；又因为不看分数直接取前 topK，
**问什么都返回固定的前 5 条**，看起来"总有答案"。
改成三层打分（整串命中 + 空白/标点切词 + 中文二元组），并且 0 分不返回。

**⑦ 登出后 token 还能用？** 不会，但要注意 `invalidatedTokens` 是 `ConcurrentHashMap` 静态字段：
单机有效，多实例部署时别的节点不认识这个黑名单——第 8 节写了怎么换。

**⑧ 注册接口能自己封管理员（安全缺陷）。**
`register` 原来写 `user.setRole(user.getRole() != null ? user.getRole() : Role.USER)`，
而 `@RequestBody` 就是 `User` 实体——`POST {"username":"x","password":"123456","role":"ADMIN"}`
直接进管理员组。现在无条件 `Role.USER`，提权只能靠改库或管理端接口。

**⑨ 分页全是假的。**
模块只依赖了 `asura-mybatis-plus-deps`（纯 pom，不含配置），没有 `MybatisPlusInterceptor` bean，
`selectPage` 不拼 `LIMIT`、`total` 恒 0。同时 `getDocuments` 是 `selectList(null)` + 内存 subList，
`page=-1` 会 `get(-10)` 直接 500；`getAllUsers` 声明了 page/size 却返回全表。
现在补 `MybatisPlusConfig`（只装 `PaginationInnerInterceptor(MYSQL)`，**刻意不装 BlockAttack**——
`deleteAllConversations` 是全表删），三个列表接口都走真分页，参数统一由 `PageResponse.requireValidPage` 校验（上限 200）。

**⑩ 日志分页的 0/1 基错位。**
`new Page<>(page, size)` 里 page 是 1 基，接口传的是 0 基。`page=1` 的 offset 仍是 0，
第 0 页和第 1 页返回同一批数据。现在统一 `new Page<>((long) page + 1, size)`。

**⑪ 分类能挂成环，后果是"静默消失"。**
`A.parent = B`、`B.parent = A` 之后两个都不是根，`getCategoryTree` 从根往下永远走不到它们：
分类还在库里、文档还挂着，界面上就是没了。现在 `ensureParentIsValid` 拒自身、沿祖先链
（`visited` 防死循环）拒后代，空串/`null` 一律当"没填"。

**⑫ 上传事务回滚了，向量还在索引里。**
`processAndStore` 先写 chunk 表再 `vectorStore.add`，后者不参与数据库事务。
批量上传第 2 个文件失败时，第 1 个文件的块回滚了、索引里还在，RAG 就能检索到"库里不存在"的段落。
现在 `add` 前注册 `TransactionSynchronization#afterCompletion`，非提交状态就按 id 删回来。

**⑬ 短密钥要到第一个请求才炸。**
`jwt.secret` 不足 32 字节时 HS256 会在解析时抛异常，而这个异常发生在"用户提问之后"，
表现为登录莫名失败。加 `@PostConstruct validateSecret()`，启动即失败并报当前字节数。

**⑭ 一个 `RuntimeException` 兜底把"服务故障"和"请求写错"搅在一起。**
原来 `@ExceptionHandler(RuntimeException.class)` 一律回 400 + `e.getMessage()`：
NPE、数据库连不上（实测 `Communications link failure ... 127.0.0.1:3312`）都变成 400，
调用方以为是自己的请求有问题而重试，还把内部连接信息透给了前端。
现在分三类：`BusinessException`（新增，业务规则拒绝）与 `IllegalArgumentException` → 400 原文案；
其余 `RuntimeException` / `Exception` → 500 + `系统内部错误`。登录/注册的六处业务异常已从
`RuntimeException` 迁到 `BusinessException`。

**⑮ 缺参数、坏 JSON、404、405 全被那个兜底吞成 500。**
`GET /api/nope`、`PUT /api/documents`、`?page=abc` 在改造前分别是 500/500/400（400 那条还把
`Method parameter 'page': Failed to convert value of type 'java.lang.String'...` 整句英文吐给前端）。
补四条出口后：404 带路径、405 带支持方法、类型错误只说"参数 page 的值无法解析为 int：abc"、
坏 JSON 裁掉 Jackson 的 `at [Source: ...]`。同样要加 `@Order(HIGHEST_PRECEDENCE)`，
否则 Boot 的 `ProblemDetailsExceptionHandler` 抢先。

**⑯ `Content-Type` 发错也是 500。**
`POST /api/auth/login` 带 `text/plain` 实测回的是 **500 `{"error":"系统内部错误","status":500}`**——
`HttpMediaTypeNotSupportedException` 同样继承 `ServletException`，兜底的 `Exception` 将它收走。
⑮ 补的 404/405 恰好漏了 415，而这正是移动端/第三方接入最常见的手误（少一个 `Content-Type`）。
现在 415 会点名收到的类型与这条路径接受的类型；这条不看 token，登录接口本身就是 `permitAll`，
所以是唯一能不注册、不登录就验证的出口。

**⑰ 半修一半的"补列"。** §6 ③ 说 `title`/`author` 两列补上了，但 `DocumentMapper.xml` 的
`BaseResultMap` 和四条 `SELECT` 里**都没有这两列**。结果是：`GET /api/documents`（走 XML 分页）
和 `GET /api/documents/search`（走 XML 关键词分页）回来 `"title":null,"author":null`，
而同一个库、同一条数据在 `GET /api/documents/all`（走 MyBatis-Plus `selectList`）和
`POST /api/documents/search`（走 `LambdaQueryWrapper`）里标题作者都在。
一个模块里同一条数据两种形状，前端只能当"这两个字段有时没有"处理。
**判定标准：加列/加字段要说清"哪几条查询路径"，XML 的 `resultMap` 与 `SELECT` 列清单必须一起改；
只改 `schema.sql` 等于没改。**

**⑱ 控制器自己拼 `ResponseEntity.notFound()` 会绕过错误信封。**
`GET /api/documents/{id}`、`/{id}/content`、`PUT /{id}`、`GET /api/categories/{id}`、
`GET /api/admin/users/{id}` 原来都是 `notFound().build()`：状态码 404 对了，但**响应没有 body、
也没有 `Content-Type`**，前端按 `{error,status}` 解析拿到空串，只能自己编"操作失败"。
现在统一抛 `ResourceNotFoundException`，由 `GlobalExceptionHandler` 产出同形状的
`{"error":"文档不存在：xxx","status":404}`。**判定标准：控制器里不许出现 `.build()` 造 4xx——
只要绕过 advice，形状就一定和别处不一样。** 单测层面这也是个盲点：`status().isNotFound()` 断不出
"body 是空的"，必须再断 `$.status` / `$.error`。

**⑲ `PUT` 收整个实体，却只写其中三个字段。** `updateDocument` 原来只 set
`originalFilename`/`fileType`/`categoryId`：传 `{"title":"新标题"}` 返回 200 但标题没变（静默不生效）；
更糟的是无条件 set，`{"title":"x"}` 会把 `original_filename`、`file_type` **写成 null**，
前端看不到任何报错，列表里那两列就空了。现在四个字段 + `categoryId` 都改成"传了才改"。
**判定标准：PATCH 语义的接口，"没传"必须是"不改"，不能是"置空"；实体的可写字段要和接口承诺一致，
收下来不用等于说谎。**

**⑳ 注册接口用实体当入参：id 能被客户端指定，`"   "` 能注册，超长直接 500。**
⑧ 只堵了 `role`，入口仍然是 `@RequestBody User`，于是另外三层还在：

```
POST {"id":"forged-id","username":"alice","password":"pw123456","email":"a@b.com"}
  → 200，users.id = "forged-id"          # @TableId(ASSIGN_UUID) 只在 id 为空时生成
POST {"username":"   ","password":"pw","email":"a@b.com"}         → 200，username 是三个空格
POST {"username":"alice","password":"pw","email":"not-an-email"}  → 200
POST {"username":"<120 个 z>",...}       → 500「系统内部错误」    # Data too long
POST {"username":"  alice  ",...}        → 200，与 alice 是两个账号
```

改法是入口换成 DTO（`dto/RegisterRequest`）：只有 username / password / email 三个字段，
`@NotBlank` + `@Size` + `@Email` 在反序列化之后、进控制器之前生效，用户名与邮箱在紧凑构造器里 trim
（唯一键眼里 `" alice "` 与 `"alice"` 是两个值）。服务层再兜一层 trim + 列宽校验，
因为内部调用不走 DTO。重复注册从 400 改成 409（请求合法、撞了已有资源），
并发撞唯一索引时 `DuplicateKeyException` 也翻成 409 而不是 500。

顺带修了 `details` 的文案漂移：`"   "` 同时违反 `@NotBlank` 与 `@Size(min=3)`，
原来 `Map.put` 谁最后谁赢，用户可能收到"至少 3 个字符"这种对他没用的提示。
现在 `preferRootCause` 定死"不能为空优先"。

**㉑ 搜正文搜的是 `documents.content`，而上传路径从不写这一列。**
上传时只 insert 元数据（`filename`/`original_filename`/`file_size`…），正文全部落在
`document_chunks.content`，`documents.content` 对新文档一直是 NULL。于是：

```
上传 b.txt，正文「折扣 100% 全场促销」
GET /api/documents/search?keyword=折扣    → total=0    # 正文明明在库里
GET /api/documents/search?keyword=%       → total=7    # 通配符把整表带出来
GET /api/documents/search?keyword=_       → total=7
```

两条并发存在：查错了列，加上 `LIKE` 没转义。`searchByKeyword*` 与 `countByKeyword` 改成
`original_filename LIKE … OR content LIKE … OR EXISTS (SELECT 1 FROM document_chunks c WHERE c.document_id = d.id AND c.content LIKE …)`——
`documents.content` 不能删，种子数据与老文档的正文只在那儿；`document_chunks` 是上传路径的真源，两个都要查。
关键词统一过 `utils/LikePatterns.escape`（`\`→`\\` 先换，再 `%`→`\%`、`_`→`\_`），
MySQL/PG 的 `LIKE` 默认 escape 就是反斜杠，SQL 里不用再写 `ESCAPE`。
`advancedSearch` 的 POST 入口同样处理（它对 `content` 做 `like`、对作者也 `like`，两处都会放大）。

**判定标准：一个"搜索"接口必须先确认正文到底存在哪一列/哪张表；`LIKE` 的入参不转义，
`%` 与 `_` 就是两个免费的全表开关，而且不报错。**

**㉒ `ORDER BY created_at DESC` 不唯一：同一秒的记录翻页会重复、也会丢。**
`documents.created_at` 是 `TIMESTAMP`（秒精度，没有小数位），批量上传的多个文件常常落在同一秒。
排序键相同时行的先后由执行计划决定（这里走了 `idx_documents_created_at` 二级索引，同值内按主键、
而主键是 UUID），LIMIT 一切页就对不上：

```
同秒 6 条 pg-1..pg-6，size=2
page=0: pg-6, pg-2
page=1: pg-2, pg-3      ← pg-2 重复
page=2: pg-3, pg-4      ← pg-3 重复
page=3: pg-5, pg-6      ← pg-6 重复，且 a.txt / b.txt 从未出现
```

修法是给排序补唯一键：`ORDER BY created_at DESC, id DESC`（列表、搜索、高级搜索三处），
翻页才满足"不重不漏"。**分页 SQL 的排序键必须能唯一确定全序**，时间列除非确认精度足够、
否则都要再带一个主键。加 `TIMESTAMP(3)` 是另一半修法，但对已经建好的表不会自动生效
（`CREATE TABLE IF NOT EXISTS` 不改列），所以排序兜底是必须的那一半。

## 7. 测试

```bash
mvn -B -pl asura-ai -am test                          # 285 条单测，行/分支/方法 100%
mvn -B -pl asura-ai -am -Pintegration verify           # 再加 20 条 IT（真 MySQL 容器）
```

单测口径（1.4.0 第五轮 + 第七轮注册 DTO + 4.6.134 浮点截断 + 4.6.163 文档检索 + 4.6.271 变异补断言）：**285 条 / 行 1037 全中 / 分支 343 全中 / 方法 291 全中**。

变异测试（`scripts/mutation-check.sh asura-ai`）：**99.0%（483/488）**，5 条等价登记在 `scripts/mutation-equivalents.txt`。
`SecurityBeansTest`（3 条）是不启 Spring 的：`SecurityConfig` 三个 `@Bean` 改成 `return null` 时，
PIT 只看得到 `AsuraAiAgentApplicationTest` 那一处覆盖，`@WebMvcTest` 的上下文装配不构成判据，所以直接调方法本体来钉。
起点是 166 条、行 875/875 但分支 214/235——第一轮把行刷满了，分支还留着 21 个没走。

- `DocumentServiceImplTest`（30 条）、`AdminControllerTest`（9 条）：分页是真分页。
  走 `selectByPage`/`countByCategory` 而不是「`selectList(null)` + 内存 subList」后，
  负数页、越界 size、`offset` 溢出、空白关键词都得单独钉住。
- `DocumentProcessingServiceImplTest`（25 条）、`DocumentChunkSplitTest`（7 条）：切块 + 落表 + 写向量三件事同一份 id；
  事务回滚要删向量、提交不能删。
- `CategoryServiceImplTest`（20 条）：父子环校验的每一半——挂自己、挂后代、空串当没填、
  祖先链本来就成环时靠 `visited` 兜住。
- `AuthServiceImplTest`（26 条）：注册强制 USER、改密时用户已被删、登出黑名单带过期时间；
  第七轮补：用户名/邮箱 trim 后再查重、全空白用户名被拦、超列宽在入库前拒、
  `DuplicateKeyException → 409`、重复按 409 抛、密码不 trim。
- `RegisterRequestTest`（8 条）：DTO 自身的契约——trim 发生在校验之前（`"  ab  "` 落库只有 2 个字符）、
  全空白/坏邮箱/短密码/超长各自拦得住、`toUser()` 只带三个字段。
- `RAGServiceImplTest`（16 条）：问空问题抛 `IllegalArgumentException`（不再被吞成 200 + "查询失败"）、
  异常无 message 时退回类名。
- `KeywordVectorStoreTest`（14 条）、`JwtAuthenticationFilterTest`（13 条）、
  `JwtTokenProviderTest`（9 条）、`SecurityConfigTest`（6 条）、`GlobalExceptionHandlerTest`（30 条，
  含 `details` 同字段多 violation 的取舍规则）、
  `MybatisPlusConfigTest`（1 条，断言拦截器链里有分页插件且方言是 MySQL）。
- IT（`mapper/DocumentMapperIT` 9 条 + `service/impl/PagingIT` 3 条 + `HttpErrorShapeIT` 8 条）：
  `AbstractMySQLIntegrationTest` 起 Testcontainers MySQL。`PagingIT` 是专门用来证明"分页插件真的装上了"的——
  `Page.total` 不再是 0、`records` 被 LIMIT 住。**没有 IT 的话，插件漏装这类问题单测永远发现不了**：
  假分页不报错，只是把整表塞进内存。
- `HttpErrorShapeIT`（8 条，完整上下文 + MockMvc，过滤链也在）：415 / 405 / 404 / 401 四条出口一起钉住，
  第七轮加：带空格用户名撞唯一键是 409、请求体里的 `id`/`role` 落不了库、超长与坏邮箱是 400 + `details`，
  外加"按 id 查不到文档"的 404 也必须带 `{error,status}`（改前是空 body 的裸 404，状态码对、形状错）。
  为什么要这一层：`GlobalExceptionHandlerTest` 是直接 `new` 处理器调方法，它证明不了"框架抛的异常会不会
  被这个处理器接住"——兜底 `Exception` 接走的 415 在单测里看起来"没毛病"。
  两个写法坑：①**`@WithMockUser` 在这条链路上不管用**，`SecurityConfig` 显式挂了
  `SecurityContextRepository`，`SecurityContextHolderFilter` 会用仓库里的空上下文覆盖测试塞进去的认证对象，
  结果是 401 而不是 404；要 404 就得真注册 + 真登录拿 token（`registerAndLogin()`）。
  ②**上下文起来后连不上库**时先看宿主余量：这台机器上还跑着别的项目的构建与容器时，
  `mysql:8.4` 偶发在 `Container started` 之后立刻退出，报 `Communications link failure`，
  重跑一遍就好——不是代码问题，别去改数据源配置。

三个新增的写测试坑：
- `support` 是禁包。给分页参数建 `org.asura.ai.support.PageParams` 会被根 pom 的
  `check-skeleton-packages` 判死（`support`/`common`/`api` 在禁名列，`utils` 允许但不要与 `util` 并存），
  校验逻辑最后放进 `dto/PageResponse` 的静态方法。
- `Document` 的构造器有非空断言：`new Document(text, null)` 直接抛 `metadata cannot be null`。
  要测"解析器给回空 metadata"只能用 `mock(Document.class)`。
- `operation_log.user_id` 是 `VARCHAR(36)`，测试里拿 `"it-" + UUID` 当 userId 会超长
  （39 字符），真库上直接 `Data too long`——H2 才不会管这个。

## 8. 上生产前要补的## 8. 上生产前要补的

- **换掉内存索引**：补 embedding 模型（`spring-ai-starter-model-openai-embedding` 或自建服务），
  把 `keywordVectorStore` 换成 `RedisVectorStore`/`PgVectorStore`，检索改成按余弦距离阈值过滤。
  当前的"关键词打分"只是为了在没有模型时也能演示整条链路。
- **切块参数要按语料调**：400/80 是拍的，中文长文档建议 300~500 字 + 10%~20% 重叠，并用真实问题集回归。
- **token 黑名单要外置**：现在的 `ConcurrentHashMap` 是进程内状态，多实例下不互通、也不会过期回收。
  换 Redis（带 TTL = token 剩余有效期）。
- **`jwt.secret` 必须从环境变量注入**：yaml 里的默认值只够本地跑，等于把签名密钥提交进了仓库。
- **对话历史没有截断策略**：`conversation_memory` 会无限增长，`MAX_HISTORY_SIZE=10` 只影响拼 prompt 的条数。
  要么定期归档，要么按会话 TTL 清理。
- **实体直接当响应体**：`Document`/`User` 都在直接从 controller 出去，加字段就会意外暴露。
  生产上应有独立 response DTO。
- **分页上限 200 是拍的**：`PageResponse.MAX_PAGE_SIZE` 只防"一次拉全表"，真实语料应该配游标分页或导出通道。
- **删分类不校验子分类**：删父节点会让子分类变孤儿（从树上消失，和第 ⑪ 条同一个症状）。
  要么级联、要么拒绝，现在两者都没做。
- **`getDocuments` 的列表 SQL 仍 select `content`**：响应里被 `@JsonIgnore` 掉了，
  但传输量和内存是实打实付了，长文档列表要改成只查元数据列。
- **没有限流和超时**：上传 50MB、问答要调外部模型，两者都需要独立超时与并发上限，否则一个慢请求能拖住线程池。
