# asura-redisson-interface

Redisson **远程服务（RemoteService）的调用契约**：一个接口 + 两个 DTO，没有实现、没有框架依赖、不打可执行 jar。

被 `asura-redisson` 以 `compile` scope 引入，也被任何"想调用它"的服务以同样方式引入——
这就是它单独成模块的全部理由。

## 1. 为什么必须单独一个模块

Redisson 的远程服务靠"调用方和服务端共享同一个接口"来对齐方法签名：调用方用动态代理调 `hello(...)`，
请求经 Redis 发出去，服务端按接口+方法签名找到实现执行。

所以调用方**必须**拿到这个接口。如果接口和服务端实现放在同一个模块（或者干脆直接依赖服务端应用），
调用方为了一个方法签名就得把服务端整个 jar 拉进来——它的 Web 层、它的数据库驱动、它的领域模型全跟着进来，
两个服务在编译期被绑死，一方升级依赖另一方也得跟着升。

把接口和 DTO 拆成独立模块之后，契约模块只有 JDK 依赖，两端各自依赖它，升级互不影响。

## 2. 目录结构

```
asura-redisson-interface/src/main/java/org/asura/redisson/interfaces/
├── HelloService.java          远程调用契约（两个方法：hello / ping）
└── dto/
    ├── HelloRequest.java     入参：record + 紧凑构造器自校验
    └── HelloReply.java       返回值：文本 + 执行实例 + 服务端时刻
```

## 3. 契约长什么样

```java
public interface HelloService {
    HelloReply hello(HelloRequest request);
    long ping();
}
```

`HelloRequest(name, repeat)`：`name` 先 `strip` 再校验——不能空白、最长 `MAX_NAME_LENGTH`（64）个字符、
不能含控制字符；`repeat` 限制在 1~10。

三个上限对着两头：`repeat` 防"一次请求把服务端 CPU 打满"，`name` 的长度防"一次请求把 Redis 和响应打满"
（这个 DTO 要进 Redis 请求队列再原样回显到 `HelloReply.text`，1MB 的 name 配 `repeat=10` 就是 10MB 响应），
控制字符防日志伪造（`\n` 会让服务端日志一行变两行）。只给 `repeat` 设上限、放开 `name`，等于把同一类风险留了一半。
`HelloReply(text, servedBy, servedAt)`：`servedBy` 是执行这次调用的实例标识，多实例部署时用它确认"被谁接走了"；
`servedAt` 是 `Instant`。

调用方（`asura-redisson` 的 controller）：

```java
return redissonClient.getRemoteService()
        .get(HelloService.class)
        .hello(new HelloRequest(name, repeat));
```

## 4. 契约设计的三条硬约束

**1）参数不要用 `Map<String, Object>`。**
这是本模块改造前的写法：`String hello(Map<String, Object> map)`。看着灵活，实际问题全在跨进程之后才暴露——
客户端把键名写错（`"nmae"`），编译期无事，服务端 `map.getOrDefault("name", "unknown")` 静默返回默认值，
接口 200、返回看着正常、业务数据是错的。中间没有栈、没有类型提示，只有一条 Redis 命令。
换成 record 之后，改字段名会让两端一起编译失败。

**2）DTO 里不要出现服务端特有的类型。**
不能返回 JPA 实体或 MyBatis 实体。那不只是"耦合"问题：实体上带 `@TableName`、懒加载代理、循环引用，
序列化时要么炸要么把半个对象图写进 Redis。DTO 是 DTO，字段只放这次调用真正需要的。

**3）时间类型要提前确认 codec 支持。**
本模块的 `HelloReply.servedAt` 是 `Instant`。Redisson 默认 codec 是 Kryo（二进制），本项目换成了
`JsonJacksonCodec`，而 `new JsonJacksonCodec()` 内部是**裸的 Jackson ObjectMapper**，没装 `JavaTimeModule`。
结果见下一节——一个字段的序列化失败，客户端看到的是**超时**。

## 5. 实测踩到的坑

**服务端序列化失败 → 客户端只看到超时，完全看不出根因。**

把 `RedissonConfig` 临时改回 `new JsonJacksonCodec()`，`RemoteServiceIT` 四条全红：

```
java.lang.IllegalArgumentException: com.fasterxml.jackson.databind.exc.InvalidDefinitionException:
  Java 8 date/time type `java.time.Instant` not supported by default:
  add Module "com.fasterxml.jackson.datatype:jackson-datatype-jsr310" to enable handling
  (through reference chain: org.redisson.remote.RemoteServiceResponse["result"]->HelloReply["servedAt"])
```

服务端确实抛了异常，但**这个异常没回到调用方**，回到调用方的是：

```
org.redisson.remote.RemoteServiceTimeoutException: No response after 30000ms for request: ...
org.redisson.remote.RemoteServiceAckTimeoutException: No ACK response after 1000ms for request: ...
```

更麻烦的是后续请求也被拖死：连返回值只有 `long` 的 `ping()` 都报 `No ACK response`。
一次 DTO 序列化失败会把整条远程服务通道打成不可用，而客户端日志里只有"超时"两个字。
所以这类问题必须靠**集成测试**发现，单元测试和"看看代码"都发现不了。

修法是给 codec 显式装配 ObjectMapper（见 `asura-redisson` 的 `RedissonConfig`）：
注册 `JavaTimeModule`、关掉 `WRITE_DATES_AS_TIMESTAMPS`（否则写进 Redis 的是浮点秒数，`redis-cli` 里看不出是人能读的时间）。
注意 Redisson 走的是 Jackson 2（`com.fasterxml.jackson`），和本项目 Web 层的 Jackson 3（`tools.jackson`）不是同一套。

**参数校验放在 DTO 里，两端共用。**
`HelloRequest` 的紧凑构造器既在客户端构造时执行，也在服务端反序列化时执行。不用担心"客户端绕过校验"，
也不用把校验规则复制一份到服务端。

**校验只防一半等于没防。** `repeat` 一开始就有 1~10 的上限（理由是"别让一句请求把服务端 CPU 打满"），
而 `name` 完全没有上限——实测 `new HelloRequest("x".repeat(1_000_000), 10)` 一路通过。
这个 DTO 要进 Redis 请求队列、再由服务端拼进 `HelloReply.text` 回显，一个 1MB 的 name 配 `repeat=10`
就是 10MB 的响应，`repeat` 那道上限白设了。同理，`"ro\nck"` 和带 NUL 的 name 也能通过，
服务端把它打进日志就是两行（日志伪造）。现在三个都拦：长度 ≤ 64、不含 `Character.isISOControl` 字符，
且长度在 `strip` **之后**量——否则"64 个字符 + 首尾空格"会被误判超长。

## 6. 测试

22 条单元测试，行覆盖 14/14 = 100%，分支 16/16 = 100%：

```
mvn -B -pl asura-redisson-interface -am test
```

- `HelloRequestTest`（10）：默认 repeat、`strip`、空白名、null 名、repeat 越界、超长 name 被拒、
  刚好等于上限能用、长度在 `strip` 之后量（首尾空格不算进上限）、换行/制表符/NUL 被拒、全角空格 strip 后算空白。
- `DtoJsonTest`（6）：用**与服务端完全相同的 mapper 设置**（`JavaTimeModule` + 关 `WRITE_DATES_AS_TIMESTAMPS`
  + 关 `FAIL_ON_UNKNOWN_PROPERTIES`）跑 JSON 往返——`Instant` 输出 ISO-8601 字符串且往返相等；
  裸 `ObjectMapper` 处理 `Instant` 会抛 `InvalidDefinitionException`（反向钉住"为什么必须装模块"）；
  未知字段不炸（跨版本通信）；非法入参从 JSON 反序列化时**同样被拒**（校验在 record 构造器里，
  两端跑同一份判断，手写报文塞不进 `repeat=100000`）；泛型位置（`List<HelloReply>`）往返。
- `HelloServiceContractTest`（6）：契约形状——必须是接口、不能有 default/static 方法（它们在**客户端本地**执行，
  看起来通了其实一次网络都没走）、方法签名固定、不声明 checked 异常、DTO 是 record 且字段类型在 codec 白名单内、无 setter。

为了跑 `DtoJsonTest`，本模块的 pom 里加了一个 **test scope** 的 `redisson-spring-boot-starter`：
用 starter 而不是裸 `redisson` 是为了跟服务端实际运行的版本一致（版本由根 POM 统一管理）。
调用方依赖本模块时不会带上它，这仍然是"只要接口"的模块。

真正的端到端在 `asura-redisson` 的 `RemoteServiceIT`（4 条）——那里才有 Redis 和服务端实现，
能验证"DTO 全部字段往返不丢"这件事。

## 7. 上生产前要补的

- **契约版本化**。Redisson 按"接口全限定名 + 方法名 + 参数签名"找实现，没有版本概念。
  两端不能滚动发布同一个接口的不同签名——服务端升级、老客户端还在调，请求会因为签名对不上而超时。
  真要演进，得新增方法而不是改签名，等所有客户端升级完再删旧方法。
- **没有超时与重试策略的声明处**。`RemoteInvocationOptions`（ack 超时、执行超时）是**调用方**设置的，
  契约里写不进去，也就无法在接口上表达"这个方法可能跑 30 秒"。只能靠文档约定。
- **`ping()` 现在是纯本地的**。真要探测对端实例存活，需要配合 `RRemoteService` 的实例注册信息，
  单纯返回 `currentTimeMillis()` 只能证明"有实例接了这个请求"。