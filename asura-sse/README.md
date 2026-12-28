# asura-sse

服务端推送（Server-Sent Events）的示例：订单状态一变，所有订阅了 `orders` 频道的页面立即收到。
重点不是"能推出去"，而是三个只有上线后才会暴露的问题——心跳、死连接回收、断线补发。

- 端口：**8103**
- 浏览器演示：`http://localhost:8103/`
- 事件流：`GET /api/events/{clientId}?channel=orders`

## 1. 目录结构

```
org.asura.sse
├── AsuraSseApplication             启动类
├── config/
│   ├── SseProperties               sse.timeout / heartbeat-interval / replay-buffer-size
│   └── SseConfig                   CORS（allowed-origins 可配）
├── domain/                         SseEvent、OrderStatus、OrderStatusEvent
├── connection/                     连接侧的全部状态与定时器（横切关注点单独成包）
│   ├── ClientConnection            一条连接（sessionId + channels + emitter）
│   ├── ConnectionRegistry          连接注册表（按 session / channel / clientId 查）
│   ├── EventReplayBuffer           事件回放缓冲（Last-Event-ID 补发的数据来源）
│   └── SseHeartbeat                定时心跳，写失败即注销连接
├── service/
│   ├── SseBroadcaster              建连接、发布、补发、心跳、断开
│   ├── OrderEventService           改状态 → 发布事件
│   └── exception/                  ClientNotFoundException、OrderNotFoundException
└── web/                            Controller + dto + ProblemDetail 处理器
```

## 2. 启动

```bash
mvn -pl asura-sse -am spring-boot:run
```

启动约 3 秒，日志两行：

```
SSE 心跳已启动，间隔 15000ms
Started AsuraSseApplication in 3.03 seconds
```

## 3. 接口

### 建立事件流

```bash
curl -N -H 'Accept: text/event-stream' \
  'localhost:8103/api/events/curl-1?channel=orders'
```

```
event:connected
data: {"sessionId":"59f827f9-...","clientId":"curl-1","heartbeatMillis":15000}

id:1
event:order-status
data: {"orderNo":"ORD-1","status":"PAID","remark":"curl","updatedAt":"2026-12-08T12:00:19Z"}

:keep-alive
```

三条要留意的细节：

- 事件名由服务端指定（`event:order-status`），前端必须用 `addEventListener('order-status', ...)` 接，
  `onmessage` 只收没有 `event:` 行的事件。这是 SSE 最常见的"代码没错但收不到"。
- `id:1` 是全局单调序号。浏览器断线重连时会把它放进 `Last-Event-ID` 请求头，服务端据此补发。
  用 UUID 做不到"从这个之后"，这是序号而不是 UUID 的原因。
- `:keep-alive` 是注释行，前端不触发任何回调，但能让 Nginx/网关认为连接不是空闲。

### 改状态（推送触发点）

```bash
curl -s -X POST localhost:8103/api/orders/ORD-1/status \
  -H 'Content-Type: application/json' \
  -d '{"status":"PAID","remark":"线下已付"}'
```

```json
{"orderNo":"ORD-1","status":"PAID","eventId":1,"delivered":1}
```

`delivered` 是真实送达的连接数：0 表示当前没人订阅，但事件**没有丢**，已进回放缓冲（见第 5 节）。

### 订阅 / 退订 / 断开 / 统计

```bash
curl -X POST localhost:8103/api/events/curl-1/subscribe   -H 'Content-Type: application/json' -d '{"channel":"alerts"}'
curl -X POST localhost:8103/api/events/curl-1/unsubscribe -H 'Content-Type: application/json' -d '{"channel":"alerts"}'
curl -X DELETE localhost:8103/api/events/curl-1
curl -s localhost:8103/api/events/stats
```

```json
{"connections":0,"channels":0,"events":1,"buffered":1,"heartbeats":8,"onlineClient":0}
```

### 错误响应

| 场景 | 状态码 | `title` |
| :--- | :--- | :--- |
| 订单不存在 | 404 | 订单不存在 |
| 给不在线的 client 订阅/退订 | 404 | 客户端不在线 |
| `status` 枚举写错（如 `SHIPPING`） | 400 | 请求体格式错误 |
| 缺 `status` | 400 | 参数校验失败（带 `errors`） |
| 路径不存在 `/api/nope` | 404 | 资源不存在（`资源不存在：/api/nope`） |
| `PUT /api/events/stats` | 405 | 请求方法不支持（附该路径支持的方法） |
| `Content-Type: text/plain` | 415 | 请求内容类型不支持（附只接受哪些类型） |
| `Accept: application/json` 打 SSE 端点 | 406 | 无法按 Accept 返回（附只产出 `text/event-stream`） |
| `Last-Event-ID: abc` | 400 | 参数类型错误（`参数 Last-Event-ID 的值无法解析为 Long：abc`） |

框架自己抛的 4xx 也走这套中文信封（覆写 `handleExceptionInternal` 逐类给标题与"要改什么"）。
改前它们是英文原文直出，`No static resource api/nope.`、`Failed to convert 'Last-Event-ID' with value: 'abc'`
这种框架内部措辞会直接落到前端提示里。

## 4. 容易踩的坑

1. **没有心跳，连接会被中间层掐掉**。Nginx `proxy_read_timeout` 默认 60 秒，连接空闲超过就断，
   而服务端还认为自己有几十个活跃连接。表现是"用户十分钟后收不到消息，刷新页面才好"。
   心跳间隔必须小于所有中间层的最小空闲超时。
   另一半是**帧被攒住**：响应头缺 `Cache-Control: no-cache`、Nginx 默认 `proxy_buffering on`，
   表现是"连上了却长时间没有任何事件，然后一次来一串"。建流时同时设
   `Cache-Control: no-cache` 与 `X-Accel-Buffering: no` 就不用改 nginx.conf。
2. **SSE 没有"连接是否还活着"的探针**，唯一可靠的信号是**写失败**。所以每处 `send()` 都要 catch
   `IOException` / `IllegalStateException` 并注销连接；漏掉就是死连接堆积 + 内存泄漏。
3. **别为 SSE 自己建线程池**。`SseEmitter.send()` 只是写进容器的响应缓冲，在调用线程上做就够了。
   旧实现每条广播都往 `Executors.newCachedThreadPool()` 丢任务——无界、永不关闭、客户端一多就线程爆炸。
   真要削峰，得有界队列 + 明确拒绝策略，而不是 cached pool。
4. **不要手拼 JSON**。`"{\"sessionId\":\"" + sessionId + "\"}"` 在 clientId 带引号时直接坏掉。
   用 `SseEmitter.event().data(object, MediaType.APPLICATION_JSON)`，交给 Jackson。
5. **`Last-Event-ID` 是浏览器自动发的**，不是自定义约定。服务端要做的是：事件有单调 id、
   保留一段回放缓冲、连接建立时先看这个头。缺任何一环，断线重连就只能全量刷新。
6. **回放是"尽力而为"，不是消息队列**。缓冲区有容量上限，超出就补不回来；
   要严格不丢，事件得先落库/进 MQ，SSE 只做"提醒你去查"。
7. **`@ExceptionHandler(Exception.class)` 兜底会把 400 变 500**（同一个坑在 statemachine 也踩过），
   还会把内部异常消息回给客户端。只翻译自己的业务异常，框架异常交给 `ResponseEntityExceptionHandler`。
   但**"交给父类"不等于"文案就能用"**：父类把框架消息原样塞进 `detail`（英文 + 内部措辞）。
   想统一文案要覆写 `handleExceptionInternal`，一处就能盖住 404/405/406/415/参数类型错全部入口。
8. **`timeout` 到点由容器关闭连接**，浏览器会自动重连——这是设计内的行为，不要以为出故障了。
   反过来，`timeout` 设成 0（永不过期）会让连接与内存只增不减。
9. **响应头与首个事件之间是"半开"状态**。浏览器要等到第一个字节（或响应头 flush）才认为连接建立，
   所以建连后立刻发一条 `connected` 事件，比"等业务事件再说"体验好得多。
10. **`EventSource` 不能自定义请求头**。要带 token 只能走 cookie、查询参数，或改用 `fetch` + 流式读取。
    后者会失去自动重连，得自己实现。
11. **写失败只从注册表摘掉是不够的**。Servlet 的异步请求还挂在容器里，要等 `timeout` 才回收；
    而 `timeout=0`（永不过期，第 8 条支持这个配置）意味着这条死连接**永远**不释放。
    正确做法是摘表之后立刻 `emitter.completeWithError(cause)`，让容器结束请求（顺带触发 `onError`）。
    容器已经自己结束时它会抛 `IllegalStateException`，属正常竞态，吞掉记 debug 即可。
12. **补发"补不齐"必须说出来**。缓冲有上限，要的那段可能已被淘汰；如果只补还剩下的几条，
    客户端会以为中间没丢过，账目就悄悄错位了。有缺口时先发一条 `event:replay-gap`、
    带上 `requestedFrom` / `oldestAvailable`，并且**不带 `id`**（否则浏览器会把它当 Last-Event-ID 回带），
    客户端收到后做一次全量刷新即可。
13. **客户端的 `Last-Event-ID` 可能比服务端最大序号还大**。服务重启后序号从 1 重新开始、
    多实例部署下重连落到另一个节点，都会出现这种"水位在未来"的情况。此时 `after(id)` 返回空，
    "补发 0 条"看起来像"你没漏"，客户端于是继续拿这个永远不会达到的 id 当基准——静默错下去。
    判定和缺口一样要发 `replay-gap`（`oldestAvailable` 是当前缓冲最老的一条，空缓冲时为 0）。
14. **`Last-Event-ID` 可能是 0 或负数**。`EventSource` polyfill、部分 Java/Go 客户端初始化时把
    `lastEventId` 设成 0 并原样塞进请求头。`after(0)` 会返回缓冲里全部事件——订单页一进来就把
    "已支付"弹 N 次，而服务端日志显示"补发 N 条"，看起来还像正常工作。`hasGap(<=0)` 已经返回 false，
    `replay()` 必须同步短路，否则两处判断口径不一致。
15. **CORS 别只给 SSE 端点开口子**。只映射 `/api/events/**` 时，跨域页面能连上流、能收推送，
    但点"改状态"按钮调 `POST /api/orders/x/status` 时响应里没有任何 `Access-Control-*` 头，
    浏览器直接拦——收得通、发不出去，而 curl 测一切正常。CORS 是接口的横切关注点，
    映射写 `/api/**` 一处即可。
16. **推出去的事件不是存储**。改状态时带了 `remark`、事件里也有 `updatedAt`，但如果只把枚举写进内存表，
    查询接口拿不到备注，只能拿 `Instant.now()` 顶 `updatedAt`——于是每次刷新看到的"最后更新"都等于
    请求时间，改一百次也看不出先后。存的是 `OrderState(status, remark, updatedAt)`，事件只是它的快照。

- **序号在锁内分配、发送在锁外，等于允许乱序**。客户端只有一个 socket，谁先写谁先到；
  id=2 先到、id=1 后到之后，浏览器把 `Last-Event-ID` 记成 2，重连时 `after(2)` 永远不会再补 1
  ——这条事件是**永久丢失**，不是重复。发布与"欢迎事件 + 补发"都要和实时发布互斥。
  代价是发布之间串行（慢客户端会拖住别人），真要隔离得给每条连接配独立队列。
- **测乱序得能卡住"写出去"这一步**：`SseEventBuilderImpl` 没有 `toString`，要看 id 只能
  `builder.build()` 后挑出 `id:` 前缀的字符串；再用一个 `extends SseEmitter` 的测试类覆盖
  `send(SseEventBuilder)`，第一次调用 `await` 住、第二次放行，两线程的先后才可复现。
  `ResponseBodyEmitter.Handler` 是包级私有接口，测试里实现不了，别在这上面浪费时间。

## 5. 断线补发是怎么工作的

```java
// 连接建立时
if (lastEventId != null) {
    replay(connection, lastEventId);   // 取缓冲里 id > lastEventId 的事件，按频道过滤后补发
}                                      // lastEventId <= 0 直接返回 0：0 不等于"从第一条补"
```

用 `curl` 手工验证：

```bash
# 1. 连上并收到 id:1
curl -N 'localhost:8103/api/events/replay-demo?channel=orders'
# 2. 另开窗口改状态 → 收到 id:2（或者断开后再改，模拟"断线期间发生"）
# 3. 带 Last-Event-ID 重连
curl -N -H 'Last-Event-ID: 1' 'localhost:8103/api/events/replay-demo?channel=orders'
# 只会重放 id:2 之后的事件，不会重复 id:1
```

有缺口时（要的 id 已被淘汰）不装作补齐，先发一条提示再补剩下的：

```
event: replay-gap
data: {"requestedFrom":1,"oldestAvailable":11}
```

这条提示本身不带 `id`——它不属于事件流，客户端不能用它回带 `Last-Event-ID`。

`SseStreamIT.replayMissedEventsOnReconnect` 与 `SseStreamIT.replayAnnouncesGapWhenBufferOverflowed`
把这两条路径都做成了自动测试。

## 6. 测试

```bash
mvn -B -pl asura-sse -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false verify   # 97 条单元
mvn -B -pl asura-sse -am verify -Pintegration                                           # + 20 条集成（9 真流 + 11 HTTP）
```

行覆盖 **356/356 = 100%**，分支 **106/106 = 100%**，方法 **108/108**，类 **28/28**（`verify -Pcoverage`）。
本模块不需要 Docker：集成测试起真实 Tomcat、用 JDK `HttpClient` 读真流。

单元：

| 测试 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `SseBroadcasterTest` | 22 | 建连接/欢迎事件、按频道过滤、`Last-Event-ID` 补发、**水位为 0/负数按首次连接短路**、发送失败即注销、**发送/心跳失败都要 `completeWithError`**、**容器已关闭时的 `IllegalStateException` 不外溢**、**有缺口先发 `replay-gap`**、**补发时通道已断返回 0**、**type 为 null/空白时不写 event 行**、订阅退订、主动断开、心跳、三个回调与重复注销、**并发发布必须按 id 递增到达（锁内分配序号 + 锁内写出）** |
| `ConnectionRegistryTest` | 5 | 注销幂等、频道过滤精确、一个 client 多连接（多标签页） |
| `OrderEventServiceTest` | 7 | 订单状态流转与 404 语义、**`updatedAt` 是变更时刻不是查询时刻**、**`remark` 随状态落库** |
| `EventReplayBufferTest` | 6 | id 单调递增、容量满淘汰最旧、`after(id)` 严格取之后、清空归零、**`hasGap` 识别已淘汰区间**、**`isAhead` 识别超前水位** |
| `ClientConnectionTest` | 4 | `open` 时 blank channel 不入集合、`subscribedTo` 对 null/blank 视为全局 |
| `SseHeartbeatTest` | 6 | 定时执行、异常不终止调度、`count()` 计数、`stop()` 后可重启容器、**间隔 ≤ 0 时只告警不调度（否则应用起不来）**、**`stop()` 返回后再触发一轮也不写心跳（先关闸门再关调度器）** |
| `SsePropertiesTest` | 4 | 四个字段缺省兜底（5 分钟 / 15 秒 / 100 / `*`） |
| `SseConfigTest` | 2 | `SseProperties` 绑定、CORS 覆盖整个 `/api/**`（不含只给 events 开的口子） |
| `SseControllerTest` | 5 | 订阅、退订、断开的返回体、**建流时设 `no-cache` + `X-Accel-Buffering: no`** |
| `OrderControllerTest` | 3 | 查询、更新状态、404 |
| `ApiExceptionHandlerTest` | 13 | 404 映射、校验失败 `errors` 结构、**框架 4xx 中文文案（路径/方法/内容类型/Accept/参数类型/缺参）**、**未登记异常走通用兜底且不外泄消息**、**路径前导斜杠不重复** |
| `RequestValidationTest` | 2 | 缺字段、枚举写错的校验 |
| `ViewRecordsTest` | 4 | 五个视图 record 的组件集合（钉住返回字段名） |
| `DomainModelTest` | 3 | `OrderStatusEvent`/`SseEvent` 的不变量 |
| `BusinessExceptionsTest` | 2 | 两个领域异常的 code 与 message |
| `AsuraSseApplicationTest` | 4 | 注解、`main` 签名、**main 委托 `SpringApplication.run`（args 原样透传）**、可实例化 |

集成（随机端口，不需要 Docker）：

- `SseStreamIT`（9 条）：JDK `HttpClient` 读真流。`connected` 事件、业务推送带 id 与结构化 data、
  未订阅频道收不到、心跳按间隔到达、**`Last-Event-ID` 重连补发**、**缓冲溢出后重连先收 `replay-gap` 再收剩余**、**水位超前（重启/跨节点）同样收 `replay-gap`**、**水位为 0/负数不重放历史**。
- `SseApiIT`（11 条）：统计、订单查询、404（订单/客户端）、`delivered=0` 时事件仍进缓冲、**跨域对整个 `/api/**` 生效（订单接口也回 `Access-Control-Allow-Origin`）**、
  **框架 4xx 中文信封（404/405/415 走真 MockMvc）**、
  枚举写错 400、缺字段 400 带 `errors`、断开离线客户端幂等、**改状态带的备注能查回且 `updatedAt` 不漂移**。

读流必须放在独立线程（`SseTestClient` 里的 reader），否则 `readLine()` 会把测试线程挂死；
所有等待都用超时 + 断言，不靠 `sleep` 猜。

`SseBroadcasterTest` 用 `SseEmitter` 的 `earlySendAttempts` 当观测点：没有 handler 时每次发送都暂存在这里，
既能断言业务数据体，也能断言真正写进流的 `id:` / `event:` 行——这比 mock `SseEmitter` 更接近真实。

## 7. 上生产前请自查

1. **连接数是有上限的资源**。一条连接占一个 Tomcat 线程（MVC 默认不是虚拟线程）或一个 NIO 连接。
   几千个在线用户就要算清楚：线程数、内存、`server.tomcat.max-connections`，以及是否需要 WebFlux。
2. **多实例要决定"事件怎么跨节点"**。本模块的连接表在单机内存里，用户连到 A 节点、状态变更发生在 B 节点
   就收不到。生产要么用 Redis Pub/Sub / MQ 广播给所有节点，要么把连接粘到同一实例（网关一致性哈希）。
3. **`allowed-origins: "*"` 只适合演示**。写具体域名；如果要用 cookie 鉴权，`*` 与凭证不能共存，浏览器直接拒。
4. **鉴权在建立连接时做一次**。SSE 长连接期间 token 过期不会被重新校验，
   要么设短 `timeout` 让浏览器定期重连，要么在服务端主动断开需要重新鉴权的连接。
5. **心跳间隔要小于最外层网关的空闲超时**，并留出余量（网关 60s，心跳 15~20s）。
6. **`SseHeartbeat` 的异常必须自己兜住**：`scheduleAtFixedRate` 里抛出的异常会让后续调度**静默停止**，
   心跳一停就是全量连接在某次网关超时后集体失效。
7. **监控四个数**：连接数、事件发布数、送达数、回放缓冲命中。送达数长期为 0 而事件数在涨，
   说明下发路径已经坏了；连接数只增不减，说明注销逻辑有漏。
8. **要不要用 SSE**：只需要"服务端单向推"就用它，比 WebSocket 简单得多（HTTP/1.1、自动重连、走普通网关）；
   需要双向交互（协作编辑、游戏）、或二进制，用 WebSocket。