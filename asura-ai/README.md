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
java -jar asura-ai/target/asura-ai-1.3.0-SNAPSHOT.jar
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
java -jar asura-ai/target/asura-ai-1.3.0-SNAPSHOT.jar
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

## 7. 测试

```bash
mvn -B -pl asura-ai -am test      # 27 条，全部纯单元 / Web 切片，不启 Spring Boot 全上下文
```

- `DocumentControllerTest`（10 条）、`RAGControllerTest`（4 条）：`@WebMvcTest` 切片。
  两个坑写在类注释里：`JwtAuthenticationFilter` 是 `Filter` 类型会被切片捞进容器，
  必须 mock 掉 `JwtTokenProvider`；上传接口的 `MultipartFile` 会被 Spring 重新包装，
  用 `when(service.uploadDocument(file, null))` 永远匹配不上，必须用匹配器。
- `KeywordVectorStoreTest`（5 条）：中文能命中、不相关的不返回、整串命中排在部分命中前面、删除生效。
- `DocumentChunkSplitTest`（5 条）：切块边界——短文本一块、长文本带 80 字重叠、优先在换行断、换行太靠前就不切。
- `JwtAuthenticationFilterTest`（3 条）：测试 token 开关默认关闭、关闭时按无效 token 处理、开启才认。

## 8. 上生产前要补的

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
- **没有限流和超时**：上传 50MB、问答要调外部模型，两者都需要独立超时与并发上限，否则一个慢请求能拖住线程池。
