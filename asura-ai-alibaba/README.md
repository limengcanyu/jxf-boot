# asura-ai-alibaba

演示 Spring AI Alibaba（DashScope）的**接入姿势**、**没有 API Key 时怎么办**，以及**向量检索怎么才算真的检索**。对话、向量、工具路由、对话记忆各自是一个可独立验证的点，其中向量与工具不依赖任何外部服务。

## 1. 这个模块解决什么问题

Spring AI 的坑集中在"看起来跑通了，其实没跑"：

- 依赖传递断了一截，编译能过、启动就 `NoClassDefFoundError`；
- 没有 API Key 时，starter 的自动配置直接把整个应用顶死，连健康检查都起不来；
- 向量检索接口能返回结果，但 query 参数根本没参与计算；
- 图像、语音接口返回 200 + 空数组，客户端以为成功了；
- "已经持久化到 Redis"这句话，代码里其实写的是 `ConcurrentHashMap`。

模块给每个问题一个可验证的答案。最值得看的是 `/api/health`（存储介质是真的还是假的）、`/api/ai/embedding/search`（打分排序是不是真的）和 `/api/ai/agent/chat/tools`（计算器算得对不对）。

> **本机实测的结论**（Java 25 + Spring Boot 4.2 + spring-ai-alibaba 2.1.0.1 + Redis 7）：
> `spring-ai-alibaba-starter-dashscope` 把 `spring-ai-alibaba-dashscope` 标成 `optional`，
> 它下面的 `spring-ai-model` / `spring-ai-client-chat` / `spring-ai-commons` 全都不进 classpath。
> 表现是编译通过、打 jar 成功，**一启动就** `NoClassDefFoundError: org/springframework/ai/chat/model/ChatModel`。
> 必须显式再声明这三个坐标，见第 5 节。

整改前：35 个主类 1896 行，`src/test` 只有 `contextLoads` 一个空壳；端口 8080（被本机 java 进程占着）；没有 README，`HELP.md` 是一份全指向 `localhost:8080` 的 curl 清单；模块**根本起不来**。

## 2. 运行

```bash
mvn -pl asura-ai-alibaba -am -DskipTests=true clean package

# 无 Key 演示档：向量检索、计算器、接口清单、健康检查全部可用，对话类接口返回 503
java -jar asura-ai-alibaba/target/asura-ai-alibaba-1.6.11-SNAPSHOT.jar \
     --spring.profiles.active=local

# 真实模型：必须给 Key，否则启动阶段就失败
AI_DASHSCOPE_API_KEY=sk-xxxx \
java -jar asura-ai-alibaba/target/asura-ai-alibaba-1.6.11-SNAPSHOT.jar
```

端口 **8176**。原来写 8080，本机被 `jxf-cloud/services/athena-order-service` 的 surefire 进程（PID 19040）常驻占用。

**没有 `local` profile 就起不来，这不是设计选择**。dashscope starter 的 `DashScopeChatAutoConfiguration`、`DashScopeAudioSpeechAutoConfiguration` 等在 `api-key` 为空时直接抛 `IllegalArgumentException: DashScope API key must be set`，一个都没法懒加载。`application.yaml` 里排除 8 个本模块用不到的自动配置，`local` profile 再额外排除 Chat 与 Embedding 两个（见第 6 节）。

Redis 可选。`localhost:6379` 连得上就用 Redis，连不上降级内存，两种都能启动，区别只在 `/api/health` 的 `memoryStore` 字段和进程重启后数据是否还在。

## 3. 接口

| 接口 | 说明 |
| --- | --- |
| `GET /api/health` | 服务名、版本、`dashscope` 三态、两个存储介质 |
| `POST /api/ai/chat` | 单轮对话，回填 `conversationId` |
| `POST /api/ai/chat/memory/{id}` | 带记忆的多轮对话 |
| `GET /api/ai/chat/memory/{id}?message=` | 同上，浏览器可直接试 |
| `DELETE /api/ai/chat/memory/{id}` | 清空会话，返回是否真的删掉了 |
| `POST /api/ai/embedding` | 生成向量（本地哈希，不调模型） |
| `POST /api/ai/embedding/store` | 写入向量库，`namespace` 真的参与 key 前缀 |
| `GET /api/ai/embedding/search?query=&topK=&namespace=` | 余弦相似度检索，按分数倒序 |
| `POST /api/ai/agent/chat` | Agent 对话，无工具 |
| `POST /api/ai/agent/chat/tools` | 关键词路由到工具，命中就直接返回工具结果 |
| `GET /api/ai/agent/chat/{id}?message=` | 同上，GET 形式 |
| `GET /api/ai/agent/info` | 能力与工具清单，工具带 `mock` 标记 |
| `POST /api/ai/image/generate` | 固定 501 |
| `POST /api/ai/speech/tts`、`/stt` | 固定 501 |
| `GET /actuator/health` | 真实健康状态（只暴露 health/info） |
| `GET /v3/api-docs` | OpenAPI 文档 |

实测（`--spring.profiles.active=local`，Redis 在线）：

```bash
curl -s http://localhost:8176/api/health
# {"status":"UP","service":"asura-ai-alibaba","version":"1.1.0",
#  "dashscope":"MISSING","memoryStore":"REDIS","vectorStore":"REDIS"}

curl -s -X POST http://localhost:8176/api/ai/embedding/store -H 'Content-Type: application/json' \
     -d '{"texts":["北京今天天气晴","Spring Boot 自动配置","上海明天有雨"],"namespace":"smoke"}'
# {"count":3,"namespace":"smoke"}

curl -s "http://localhost:8176/api/ai/embedding/search?query=北京天气&namespace=smoke"
# {"query":"北京天气","topK":5,"count":2,"results":[
#   {"id":"6e4f…","content":"北京今天天气晴","score":0.6831},
#   {"id":"5dc9…","content":"上海明天有雨","score":0.1260}]}
# 整改前：?query=香蕉 也返回全部三条，分数一个都没有

curl -s -X POST http://localhost:8176/api/ai/agent/chat/tools -H 'Content-Type: application/json' \
     -d '{"message":"帮我算 1-2-3"}'
# {"content":"1-2-3 = -4","model":"qwen-max","totalTokens":null,"conversationId":null}
# 整改前：1-2-3 = 2.00

curl -s -X POST http://localhost:8176/api/ai/embedding/store -H 'Content-Type: application/json' -d '{}'
# {"code":400,"message":"文本列表不能为空"}
# 整改前：500，并把 NPE 原文 "Cannot invoke \"java.util.List.size()\" because \"texts\" is null" 吐给客户端

curl -s -o /dev/null -w "%{http_code}\n" -X POST http://localhost:8176/api/ai/image/generate \
     -H 'Content-Type: application/json' -d '{"prompt":"猫"}'
# 501  整改前是 200 + {"images":[],"prompt":"一只猫","resolution":null}

curl -s -o /dev/null -w "%{http_code}\n" http://localhost:8176/hello
# 404  整改前是 500 + "No static resource hello for request '/hello'."
```

完整的冒烟脚本（含每步预期输出）在 `HELP.md`。

## 4. 类与约定

```
org.asura.ai.alibaba
├── AsuraAiAlibabaApplication   只做启动
├── config/
│   ├── AiConfig                只注册 ResilientStore 一个 bean
│   └── AiProperties            @ConfigurationProperties("asura.ai")，record
├── controller/                 6 个：Agent / Chat / Embedding / Health / Image / Speech
├── dto/
│   ├── request/                6 个 record，默认值写在紧凑构造器
│   └── response/               10 个 record
├── entity/                     ConversationMemory / VectorDocument / VectorMatch，全 record
├── exception/                  BusinessException + GlobalExceptionHandler
├── service/                    9 个接口（含 ResilientStore、TextVectorizer）
│   └── impl/                   9 个实现
└── util/{CosineSimilarity,Calculator}
                                点积 / 模长（零向量返 0 不返 NaN）；递归下降求值
```

约定：

- **出入参一律 record**，默认值写在紧凑构造器里，不写 `@Data + @Builder`（原因见第 5 节）。
- **存储只走 `ResilientStore`**，业务代码不碰 `StringRedisTemplate`，这样"降级"只有一处实现。
- **接口里不出现 Redis 字样**：`RedisVectorStoreService` 已改名 `VectorStoreService`，`VectorMatch` 取代内部类。
- **未实现的接口抛 501**，不返回空壳成功。

## 5. 关键实现说明

**`spring-ai-alibaba-starter-dashscope` 的 optional 传递**

`mvn dependency:tree` 里只有一堆 `spring-ai-autoconfigure-*`，没有 `spring-ai-model`。原因是 `spring-ai-alibaba-autoconfigure-dashscope` 把 `spring-ai-alibaba-dashscope` 声明为 `optional`，optional 的传递依赖不会再往下传。修法是在本模块显式声明：

```xml
<dependency>
  <groupId>com.alibaba.cloud.ai</groupId>
  <artifactId>spring-ai-alibaba-dashscope</artifactId>
</dependency>
<dependency>
  <groupId>org.springframework.ai</groupId>
  <artifactId>spring-ai-model</artifactId>
</dependency>
<dependency>
  <groupId>org.springframework.ai</groupId>
  <artifactId>spring-ai-client-chat</artifactId>
</dependency>
```

版本由 BOM 管理，不写 `<version>`。少任何一个，症状都是启动时 `Failed to introspect Class [AgentConfig]` + `NoClassDefFoundError: ChatModel`。

**`ResilientStore`：启动 ping 一次，运行期失败即永久降级**

```java
if (redisTemplate != null && ping()) { type = Type.REDIS; } else { type = Type.MEMORY; }
```

`ping()` 用 try-with-resources 关连接（整改前 `getConnection().ping()` 每启动一次泄漏一个连接）。之后每次读写都是 `if (type == REDIS) { try {…} catch (Exception e) { fallback(e); } }`，`fallback` 把 `volatile Type` 改成 MEMORY 并打一条 WARN，**不重试、不回切**。

覆盖 `set/get/delete`、`pushList/trimList/rangeList`、`addToSet/removeFromSet/members` 三类结构，正好够对话记忆（list）和向量文档（set + string）用。降级是"单向"的：Redis 恢复后进程仍走内存，重启才会重新 ping。这是有意为之——回切会让两次请求之间的数据凭空消失，比一直用内存更难查。

**对话记忆存 JSON list，不存 Java 对象**

`MemoryServiceImpl` 把整个会话序列化成一个 JSON 数组存进 `asura:memory:{conversationId}`，`trimList` 靠 `LTRIM` 而不是"读出来改完塞回去"。整改前的写法是 `computeIfAbsent(...new ArrayList<>()).add()` 再 `memoryStore.put(...)`，前者对 `ArrayList` 非线程安全，后者把 list 引用换掉，并发写时对方的追加直接丢。

**`TextVectorizer`：确定性哈希，不是随机数**

中文按单字 + 相邻二字组切，英文数字按整词，每个 token 用 `hash & 0x7fffffff % DIMENSION` 落桶并带符号累加，最后 L2 归一化。同样的文本永远得到同样的向量，`北京天气` 与 `北京今天天气晴` 的相似度 0.68、与 `上海明天有雨` 只有 0.13——这个区分度足够演示"检索是检索而不是遍历"。

整改前是 `Math.random()` 生成向量，`totalTokens=0`，`dimension` 硬编码 1024 且从不使用。那种实现下任何算法都排不出有意义的顺序。

**`Calculator`：递归下降，不是按运算符 split**

```
expr   := term (('+'|'-') term)*
term   := unary (('*'|'/') unary)*
unary  := '-' unary | primary
primary:= number | '(' expr ')'
```

整改前按 `+ - * /` 顺序 split 再递归求值，等于强制右结合：`1-2-3` 算成 `1-(2-3)=2`；而且 `Double.parseDouble("-5")` 在给 `-5+3` 切出空串片段时抛 `NumberFormatException`，被兜底成"计算错误，请检查表达式"。现在 `1-2-3 = -4`、`-5+3 = -2`，除零和非法字符抛 `IllegalArgumentException`，由调用方转成一句人话。

**Jackson 3 + `-parameters` 会吃掉字段初始值**

`ImageRequest.resolution` 默认 `"1024x1024"`，实测接口回 `null`。原因是 Boot 4 的 Jackson 3 优先用 `-parameters` 编出来的全参构造器反序列化，`@Data` 的字段初始值走的是无参构造器，根本轮不到。`@Builder` 加 `@Builder.Default` 能救 builder，救不了反序列化。统一改 record + 紧凑构造器后默认值稳定生效。

**`ObjectProvider.getIfAvailable()` 在 bean 创建失败时抛异常**

想让无 Key 时 `/api/ai/chat` 返回 503，直觉写法是 `chatClientBuilder.getIfAvailable()` 拿不到就返 503。实际在 bean 定义存在但创建失败（缺 `ChatModel`）时它抛 `UnsatisfiedDependencyException`，503 变成 500。

```java
private ChatClient requireClient() {
    try {
        return builder.getIfAvailable();   // 取 bean 的动作也要包在 try 里
    } catch (Exception e) {
        throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "未配置 AI_DASHSCOPE_API_KEY");
    }
}
```

**未实现的功能必须返回 501**

图像和语音是纯占位。整改前 `/api/ai/image/generate` 返回 `200 + {"images":[]}`，`/api/ai/speech/tts` 返回 200 + 100 个零字节的 Base64（`"AAAA…=="`），客户端拿不到任何错误信号。现在 `ImageServiceImpl` / `SpeechServiceImpl` 直接抛 501，`/api/ai/agent/info` 里这两项标 `NOT_IMPLEMENTED`，天气工具标 `mock: true`。

**`conversationId` 必须回填**

`ChatResponse` 的 builder 少写了一个字段，`/api/ai/chat` 永远返回 `conversationId: null`，客户端没法续聊。现在 service 层生成 id 后原样带出来，`totalTokens` 也从 `getMetadata().getUsage().getTotalTokens()` 取（`Integer`，无 Key 时为 null）。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | `8176` | 原来 8080，被本机进程占用 |
| `spring.ai.dashscope.api-key` | 空 | 来自 `AI_DASHSCOPE_API_KEY`，空则必须用 `local` profile |
| `spring.ai.dashscope.chat.options.model` | `qwen-max` | |
| `spring.ai.dashscope.chat.options.temperature` | `0.7` | |
| `spring.ai.dashscope.chat.options.max-tokens` | `2048` | |
| `spring.data.redis.host` / `port` | `localhost:6379` | 支持 `REDIS_HOST` / `REDIS_PORT`，连不上降级内存 |
| `spring.data.redis.timeout` / `connect-timeout` | `1s` | 太短会误判降级，太长会让启动卡住 |
| `asura.ai.version` | `@project.version@` | `/api/health` 回显；package 时由资源过滤注入，当前为 `1.1.0` |
| `asura.ai.memory.max-history` | `50` | 单会话保留消息数，超出丢最早 |
| `asura.ai.vector.dimension` | `256` | 哈希向量维度，改了历史向量全部失效 |
| `management.endpoints.web.exposure.include` | `health,info` | 不暴露 env/beans |
| `logging.level.org.asura.ai.alibaba` | `DEBUG` | 生产改 `INFO` |

`spring.autoconfigure.exclude` 排除了 8 个 dashscope 自动配置：`AudioSpeech`、`AudioTranscription`、`Image`、`Video`、`Rag`、`Rerank`、`Agent`、`MultimodalEmbedding`。`local` profile 再排除 `DashScopeChatAutoConfiguration` 与 `DashScopeEmbeddingAutoConfiguration`。

整改前还排除了 `ElasticsearchVectorStoreAutoConfiguration`——本模块根本没引 Elasticsearch。

## 7. 测试

```bash
mvn -B -pl asura-ai-alibaba -am test                 # 182 条
mvn -B -pl asura-ai-alibaba -am verify -Pintegration # + 10 条
```

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `CalculatorTest` | 14 | 左结合、一元正负号、括号嵌套、小数、除零、非法字符、空串、运算符与符号之间的空格 |
| `TextVectorizerTest` | 12 | 同文本同向量、维度固定、L2 归一化、空串零向量（含维度）、哈希落桶与符号、CJK 区间两端、中英边界截断、null 文本 |
| `CosineSimilarityTest` | 4 | 维度不一致返回 0、零向量返回 0、自身相似度为 1、模长不为 1 的点积除法 |
| `MemoryServiceImplTest` | 11 | 追加、trim 上限、删除返回值、未知/空白会话返回空、坏 JSON 跳过、存储介质上报、limit 非正不查存储 |
| `VectorStoreServiceImplTest` | 19 | 写入计数、namespace 隔离（含中文名不撞库）、排序、topK 截断、空库、显式 id/向量、null query、clear 计数、删除/清空落到存储、零向量不算命中 |
| `AgentServiceImplTest` | 17 | 三个工具路由、最长算式、等长取首个、除零、小数、Infinity、超 long 范围不饱和、噪声词回退、命中编号、空向量库、能力清单 |
| `ChatServiceImplTest` | 14 | 无 Key 503、历史拼接、token 回填、model/temperature/maxTokens 真的下发、空结果、UUID 生成、Builder 失败回落 ChatModel |
| `ResilientStoreTest` | 22 | Redis 三态（成功/异常降级/内存）、list/set/string 语义、trim/range/members 透传、内存 list 并发写不丢元素 |
| `EmbeddingServiceImplTest` | 4 | 回显条数/维度/模型、落库时把文本与向量一起交出去、检索原样转发、空列表不炸 |
| `GlobalExceptionHandlerTest` | 11 | 业务码透传、字段校验拼接与兜底、方法级校验、缺参、类型不符、405/415、500 固定文案 |
| `BusinessExceptionTest` | 2 | 状态码与文案构造 |
| `AgentControllerTest` | 4 | `/info` 与工具清单、缺会话 ID 时生成并回填 |
| `ChatControllerTest` | 4 | POST/GET 两个入口、记忆开关、默认模型、返回值原样透出 |
| `HealthControllerTest` | 2 | Key 配置/缺失两种状态 |
| `StubCapabilityControllerTest` | 6 | 图片/语音三入口的 501 透传与正常返回透传 |
| `AiPropertiesTest` | 4 | 配置前缀与默认值、0 值边界兜底 |
| `AiConfigTest` | 2 | 没有/连不上 Redis 时 Bean 仍是可用的内存版存储 |
| `RequestDefaultsTest` | 8 | 6 个请求 record 的紧凑构造器默认值、显式值保留、`jakarta.validation` 实际消息 |
| `ResponseRecordsTest` | 4 | 响应 record 形态 |
| `VectorDocumentTest` | 3 | id 为空生成 UUID、维度与元数据 |
| `AiApiTest` | 13 | 400 五类、404、405、415、501 两个、health 字段、info 的 mock 标记 |
| `AsuraAiAlibabaApplicationTest` | 2 | 上下文加载 |
| `AsuraAiAlibabaIT` | 10 | 真启动：health、store→search 端到端、中文 namespace 隔离、计算器两个算式、501、404、无 Key 503 |

单测行覆盖 **677/677 = 100%**，分支 **346/346 = 100%**，方法 **162/162 = 100%**（`verify -Pcoverage`，排除 `*IT`）。

变异测试（`scripts/mutation-check.sh asura-ai-alibaba`）：**96.4%（349/362）**，13 条等价登记在 `scripts/mutation-equivalents.txt`。
起点是 89.8%（325/362，37 条存活），全部按"纯单测 + 100% 行覆盖"补齐：

- **`skipSpaces()` 有一处冗余就有一条杀不掉的变异**：`Calculator` 里六处跳过空白，只有 `parseUnary` 开头那处是必需的
  （`2 * - 3` 少了它就当成"缺少数字"）。其余五处被相邻的 `parseTerm` 循环／`parsePrimary`／`parseNumber` 兜住，删掉任一处
  测试都绿，实测五处一起删掉仍绿，全部登记为等价。
- **只验"是空"验不出返回什么**：`search` 的 `matches.size() > topK` 在 size == topK 时两个分支逐元素相同；`rangeList`
  的 `start >= size` 在相等时 `subList(size, size)` 也是空。边界变异只有真正会改变返回内容的才值得补用例。
- **`clear` 的两个清理动作互为兜底**：`removeFromSet` 逐个 SREM 与最后 `delete(idsKey)` 谁在都行，只删一行实测 19 条全绿；
  两行都删才会留下孤儿索引。为此专门补了 `deleteAndClearTouchUnderlyingStore`——只验 `search` 是看不见半截删除的，
  因为 id 索引里没有这个 id 时检索本来就不会去读文档。
- **零向量文档不算命中**：命中判据是 `score > 0`（开区间），放宽成 `>=` 会把空白文本（全零向量）当命中返回。
- **`formatted` 里的编号要连行首一起锚定**：`i + 1` 改成 `i - 1` 时第一条是 `-1. [`，而 `-1. [` 里同样含 `1. [`
  这个子串，只断言 `contains("1. [")` 是杀不掉的。
- **`@Bean` 方法体写成 `return null` 在 PIT 下几乎无感**：`AiConfig.resilientStore` 由上下文加载覆盖，但容器里"有这个 Bean"
  不等于"它是对的"，所以 `AiConfigTest` 直接调工厂方法，再把存储介质（MEMORY）也断言掉。
- **`storeEmbeddings` 不写库也能"成功"**：返回值是自己算的条数、日志自己打"已写入 N 条"，只有 `verify(addDocuments)`
  能发现没落库。这个模块此前根本没有 `EmbeddingServiceImpl` 的测试类。

`VectorStoreServiceImplTest` 和 `AsuraAiAlibabaIT` 是这一批里最值得抄的：前者钉住"分数必须按相似度降序，不相关的必须被过滤"，后者钉住"没有 API Key 时应用能起来，且对话类接口是 503 不是 500"——这两条正好是整改前最容易假装通过的地方。

单测和 IT 都加 `@ActiveProfiles("local")`，否则 CI 上没有 Key 时整个测试套件起不来。

## 8. 踩过的坑

- **`spring-ai-alibaba-dashscope` 是 optional**：编译过、打包过、启动 `NoClassDefFoundError: ChatModel`。必须显式声明 3 个坐标。
- **dashscope 自动配置强制要 Key**：`DashScopeAudioSpeechAutoConfiguration` 等 11 个类在 key 空时抛异常，一个用不到的语音配置也能顶死整个应用。
- **`ObjectProvider.getIfAvailable()` 会抛异常**：bean 定义在、创建失败时不返回 null，503 会变成 500。
- **Jackson 3 + `-parameters` 丢字段初始值**：`@Data`/`@Builder` 都救不了反序列化，用 record + 紧凑构造器。
- **`@RequestBody Map<String,Object>` 强转**：少个字段就是 NPE，而且 NPE 原文会漏给客户端。
- **`@NotBlank` 不生效**：controller 漏了 `@Valid`，校验注解是纯装饰。
- **`Exception.class` 兜底吞 `NoResourceFoundException`**：路径写错被报成 500"系统内部错误"，`/hello` 就是这么来的。
- **向量用 `Math.random()`**：看着有结果，实际是随机排序，任何算法都验不出来。
- **检索接口把 query 扔掉**：只打了一条日志，然后取 `members` 前 topK 个。`?query=香蕉` 返回全部三条。
- **`namespace` 读了不用**：所有数据挤在一个 key 空间里。
- **按运算符 split 求值**：`1-2-3` 得 2，`-5+3` 直接抛异常。
- **`ScriptEngineManager.getEngineByName("JavaScript")`**：Java 15 起没有 Nashorn，返回 null 后紧跟 NPE，而且是个没人调用的私有方法。
- **假持久化**：`storageType` 字段写 REDIS，数据全在 `ConcurrentHashMap`，重启就没了。
- **`getConnection().ping()` 不关连接**：每启动一次泄漏一个。
- **`computeIfAbsent(...new ArrayList<>()).add()`**：对 `ArrayList` 非线程安全，高并发下会丢消息。
- **`trimHistory` 用 `put` 换 list 引用**：并发追加的那条会凭空消失。
- **未实现功能返回 200 + 空壳**：图像回空数组、语音回零字节 Base64，客户端无法感知失败。
- **`((ChatServiceImpl) chatService).chatWithMemory(...)`**：接口没声明方法，controller 里硬转实现类。
- **端口 8080 被占**：本机一个 surefire 进程常驻，改 8176。
- **`model` / `temperature` / `maxTokens` 只回显不下发**：请求里声明了，代码里却只把它们塞进响应，
  真正的调用走的是 starter 的默认模型与默认温度——调用方以为切到了 `qwen-turbo`、以为限制了 128 token，账单和效果都没变。
  现在用 `ChatOptions.builder()` 显式下发。
- **Spring AI 2.x 的 `options()` 收的是 `Builder`，不是 `ChatOptions`**：1.x 是 `options(T extends ChatOptions)`，
  2.x 改成 `options(B extends ChatOptions.Builder<?>)`。按 1.x 的写法编译会报"推论变量具有不兼容的上限"，
  那句报错完全看不出是版本签名变了。
- **代理入口没回填 `conversationId`**：`/api/ai/chat` 已经改成"没带就由服务端生成"，但
  `/api/ai/agent/chat` 与 `/chat/tools` 仍把 `null` 原样透出去——模型把历史记在空会话上，客户端也拿不到 ID 续聊。
- **`(long) 大数` 会静默饱和**：`formatNumber` 原来对任何整数值都强转 `long`，`1e21` 会输出
  `9223372036854775807` 这种"看起来很精确"的错数。只有"转过去再转回来还是原值"才用整数形式。
- **模型回空串也被写进历史**：`save` 原来只挡 `null`，空串会变成下一轮提示词里的一行 `assistant: `。
- **`namespace` 只做字符替换会把不同的中文名压成一个 key**：`replaceAll("[^a-z0-9_-]", "_")` 之后
  "产品" 与 "订单" 都是 `__`，两个业务的数据混在一个库里——实测在"产品"库能搜到"订单"库的文档
  （`count=1`，内容正是别人的单据），而英文 namespace 正常隔离。现在清洗后若与原串不同，
  补一段原串哈希（`__-1a2b3c4d`）：既保住可读前缀，又能区分。已有的纯英文 namespace 归一化结果不变，
  Redis 里的旧 key 不受影响。
- **内存 list 的写入没加锁**：`pushList` 用 `computeIfAbsent(...).addFirst()`，而 `ArrayDeque` 不是
  线程安全的，`trimList`/`rangeList` 却都加了 `synchronized`。并发写会丢元素、甚至把内部数组写坏。
  现在写入与读、截断共用同一把锁（`synchronized (deque)`）。
