# asura-pulsar

Pulsar 的**可运行范例**：一个 topic 挂两个互不影响的订阅、Shared 与 Exclusive 两种消费语义、
至少一次投递下的幂等、重试用尽后进死信。演示的不是"能发能收"，而是"消费语义选错了会怎样"。

## 1. 演示什么

| 关注点 | 这里的做法 | 反例 |
| --- | --- | --- |
| 多订阅 | 同一 topic 上 `billing`（Shared）与 `audit`（Exclusive）各自维护游标，各自收全量 | 用队列模型理解 Pulsar，为"多方都收到"建多个 topic 再转投 |
| 消费语义 | 记账要吞吐 → Shared；审计要顺序 → Exclusive | 全用默认 Exclusive，扩容时才发现加不了实例 |
| 幂等 | `(订单号, 序号)` 单调推进，重复/迟到都丢；判断与折叠在同一个 `compute` 里 | 先写幂等表再处理业务，业务失败后重投被当成重复直接 ack |
| 失败处理 | 负确认延迟 500ms 重投，2 次用尽后 broker 转死信 | 默认 nack 延迟 60 秒，等于没有重试 |
| 消息结构 | 显式 `Schema.JSON`，payload 是 record | 默认 BYTES，消费端拿到 byte[] 自己反序列化 |
| 消息 key | 用订单号做 key，同一订单固定落一个消费者 | 不带 key，同订单事件分散到不同实例 |
| 发送 | 同步发送，失败抛异常映射成 503 | 异步发送只打日志，业务方以为发出去了 |
| 可观测 | 每条失败打 warn（带订单号与序号），计数接口暴露两套订阅的 accepted/dropped | 异常被容器吞掉，DLQ 里有消息但应用日志干净 |

## 2. 目录结构

```
src/main/java/org/asura/pulsar/
├── AsuraPulsarApplication.java
├── config/
│   ├── PulsarTopics.java              # topic 与订阅名外部化，构造器校验
│   └── PulsarConsumerConfig.java      # 负确认延迟 + 原生死信策略
├── domain/
│   ├── OrderEvent.java                # 消息体：结构校验在构造器
│   ├── OrderEventType.java            # CREATED/PAID/SHIPPED/CANCELLED
│   ├── BilledOrder.java               # 折叠结果，自带 lastSequence
│   └── OrderStatus.java
├── listener/
│   ├── BillingListener.java           # Shared + RECORD ack + 自定义 consumer
│   └── AuditListener.java             # Exclusive + RECORD ack，不配死信
├── service/
│   ├── OrderEventPublisher.java       # 同步发送、JSON schema、key=订单号
│   ├── BillingProjection.java         # 幂等 + 状态机折叠
│   └── AuditTrail.java                # 去重追加，快照不可变
├── service/IdempotencyStore.java      # 按序号水位去重（与上面三个 service 同层）
├── exception/{OrderEventRejectedException,OrderPublishException,OrderNotFoundException}
└── web/
    ├── OrderController.java
    ├── ApiExceptionHandler.java       # ProblemDetail，发送失败映射 503
    └── dto/{PlaceOrderRequest,OrderEventView,OrderViewResponse,PublishResultResponse,StatsResponse}
```

## 3. 启动

Pulsar 没有内存实现，必须有真实 broker。standalone 容器三合一（broker + bookkeeper + zookeeper）：

```bash
docker run -d --name asura-pulsar-standalone \
  -p 16650:6650 -p 18080:8080 \
  apachepulsar/pulsar:3.3.2 bin/pulsar standalone

PULSAR_SERVICE_URL=pulsar://127.0.0.1:16650 \
PULSAR_ADMIN_URL=http://127.0.0.1:18080 \
java -jar asura-pulsar/target/asura-pulsar-1.6.10-SNAPSHOT.jar
```

端口 8120。没有 broker 时可以用 `PULSAR_LISTENER_ENABLED=false` 启动，但发布接口会返回 503——
`PulsarClient` 建 producer 时才真正连 broker，所以启动本身不会失败。

## 4. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/orders` | 发布事件，返回 **202** + topic/key/messageId |
| GET | `/api/orders` | 全部订单的记账视图 |
| GET | `/api/orders/{orderId}` | 单订单：记账状态 + 审计轨迹；未消费到返回 404 |
| GET | `/api/audit` | 审计流（按订单聚合） |
| GET | `/api/stats` | published / billingAccepted / billingDropped / auditAccepted / auditDropped |
| DELETE | `/api/views` | 只清内存视图，不动 broker 消息与位点 |

```bash
curl -X POST localhost:8120/api/orders -H 'Content-Type: application/json' \
  -d '{"orderId":"A1001","sequence":1,"type":"CREATED","amount":99.50}'
curl -X POST localhost:8120/api/orders -H 'Content-Type: application/json' \
  -d '{"orderId":"A1001","sequence":2,"type":"PAID","amount":99.50}'
curl localhost:8120/api/orders/A1001
```

返回 202 而不是 200：事件进 broker 了，两个订阅还没消费完，此刻查视图可能还是旧值。

### 错误响应

统一 RFC 9457 `ProblemDetail`，`title` 中文、`detail` 说清楚下一步：

| 场景 | 状态码 | `title` | `detail` 示例 |
| :--- | :--- | :--- | :--- |
| 订单事件不合法（金额非正、状态跳转非法） | 400 | 订单事件不合法 | `订单 A1 的 PAID 事件金额必须为正数，实际 0` |
| 请求字段校验失败 | 400 | 请求参数不合法 | `orderId 不能为空; sequence 最小不能小于1` |
| 事件类型要金额，但 `amount` 为空/非正 | 400 | 请求参数不合法 | `amountConsistentWithType amount 必须为正数：CREATED / PAID / CANCELLED 都带金额，只有 SHIPPED 可以省略` |
| 请求体缺失/不是合法 JSON | 400 | 请求体不合法 | `请求体缺失或不是合法的 JSON` |
| 订单还没被消费到 | 404 | 订单不存在 | `订单 A1 尚无记账视图，事件可能仍在队列中` |
| 路径不存在 | 404 | 资源不存在 | `资源不存在：/api/nope` |
| 动词不对 | 405 | 请求方法不支持 | `请求方法不支持：DELETE，该路径支持：[GET]` |
| `Content-Type` 不对 | 415 | Content-Type 不支持 | `Content-Type 不支持：text/plain;charset=UTF-8，该路径支持：[application/json, application/*+json]` |
| `Accept` 满足不了 | 406 | 无法满足 Accept | `Accept 无法满足：该路径只提供 [application/json, application/*+json]` |
| broker 不可用 | 503 | 发送失败 | `消息中间件暂时不可用，请稍后重试`（不含 broker 地址） |

后五行（含"请求体不合法"）是这轮补的：在这之前，业务错是 `{title,detail,status}`，而框架 404/405/415 和
坏 JSON 的 400 落到 Spring 默认响应 `{timestamp,status,error,path}`，`error` 是英文 `Not Found` /
`Bad Request`；406 更是**空 body**（错误响应自己也要内容协商）。`ApiExceptionHandler` 逐条接住这几类
并加 `@Order(HIGHEST_PRECEDENCE)`（Boot 自带的 `ProblemDetailsExceptionHandler` 也处理它们，
优先级不定就时中时不中），406 返回 `byte[]` 让协商不再失败。

## 5. 关键写法

**幂等与折叠必须原子。** `BilledOrder` 自带 `lastSequence`，`BillingProjection.apply` 把"判断重复"
和"改状态"放进同一个 `ConcurrentHashMap.compute`：

```java
orders.compute(event.orderId(), (orderId, current) -> {
    BilledOrder base = current == null ? BilledOrder.initial(orderId) : current;
    BilledOrder next = base.apply(event);   // 重复/迟到返回 base 自身
    if (next == base) { duplicate.set(true); return base; }
    return next;                            // 抛异常时 compute 不写入，序号也不推进
});
```

分两步写（先记幂等表、再改状态）会出现"记了幂等但业务失败"的中间态，那条消息的重投会被当成重复丢掉——
**失败的消息静默消失，比进死信危险得多**。生产实现换成数据库事务：
`(order_id, sequence)` 唯一索引 + `update ... where last_sequence < ?`。

**金额只在下单时确认。** `CREATED` 写入总额，`PAID` 只推进状态。把 `PAID` 也当入账累加，
同一笔钱会被记两遍——这是对账里最常见的一类错账。

**死信用原生死信策略，不用 Spring recoverer。** 策略挂在订阅上，`pulsar-admin topics stats` 直接看到；
Spring 的 `DefaultPulsarConsumerErrorHandler` 要在消费线程里再发一次消息，多一条链路就多一种静默失败。

```java
builder.negativeAckRedeliveryDelay(500, TimeUnit.MILLISECONDS)
       .deadLetterPolicy(DeadLetterPolicy.builder()
               .maxRedeliverCount(2)
               .deadLetterTopic(topics.deadLetterTopic())
               .build());
```

**`ackMode = RECORD`。** 默认 BATCH 在一批处理完才统一 ack，第 3 条失败会让前 2 条一起重投。

**审计不配死信。** 审计落盘失败宁可卡住位点，也不能把事件丢进死信——审计缺一条，事后无法证明发生了什么。

## 6. 实测踩过的坑

- **`@PulsarListener(consumerCustomizer = "...")` 要的是 `PulsarListenerConsumerBuilderCustomizer`**，
  不是 `ConsumerBuilderCustomizer`。两者方法签名一样，类型不对会在创建 listener bean 时报
  `Bean named 'x' is expected to be of type ... but was actually of type ...$$Lambda`。
- **先建消费者探测 DLQ 会污染 topic。** 消费者订阅一个不存在的 topic 时 broker 会把 schema 登记成
  消费者声明的类型，之后投递端换 schema 就被拒。检查死信用 `PulsarAdmin` 的 `getStats` + `peekMessages`。
- **`DefaultPulsarConsumerErrorHandler` + `PulsarDeadLetterPublishingRecoverer` 在测试里静默失败**：
  重试间隔生效（说明 handler 在跑）、`destination` 解析出了正确 topic、消息却没落地，也没有任何日志。
  同样代码用 `java -jar` 手工跑是成功的。换成原生死信策略后测试稳定通过。
- **Pulsar 默认 `negativeAckRedeliveryDelay` 是 60 秒**，不配的话"重试 3 次"在测试里表现为"只试了 1 次"。
- **`Schema.JSON` 的 ObjectMapper 没注册 JavaTimeModule**，消息体里的时间字段用 `long` 毫秒戳，
  不要用 `Instant`。
- **重启应用不会重放历史消息**：`subscriptionInitialPosition=earliest` 只在**新建订阅**时生效，
  已有位点会接着上次的位置。所以内存视图重启是空的，broker 里却还有历史消息——这是正常的。
- **`202` 不等于"能处理"**：只校验请求形状的话，一条 `CREATED` 不带 `amount` 也能拿到 202，
  然后消费端拒绝、重试两次、进死信——调用方一点错都没看到。能在边界判死的事件必须拦在边界，
  这类校验不要求"当前状态"，只看请求体就够（`PlaceOrderRequest.isAmountConsistentWithType`）。
  消费端的同类校验不要因此删掉：topic 里还有别人的消息。
- **两个监听器的订阅名撞车，消息会静默少一半**：同一 topic 上若 `billing-subscription` 与
  `audit-subscription` 写成同一个名字，两个监听器等于共用一个订阅，消息在它们之间分摊，
  记账拿到单数条、审计拿到双数条，两边都不报错。`PulsarTopics` 构造器直接拒绝这种配置。

## 7. 测试

```bash
# 单元测试 96 条，不启 Spring、不连 broker
mvn -B -pl asura-pulsar -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 18 条，起 apachepulsar/pulsar:3.3.2 容器（首次 30~60 秒，镜像约 440MB）
mvn -B -pl asura-pulsar -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **275/275 = 100%**、分支 **80/80 = 100%**、方法 **85/85**（`verify -Pcoverage` 读 `target/site/jacoco/jacoco.xml`）。

最后 6 行是这么补上的，两处都不是"补个断言"那么表面：

- `AsuraPulsarApplication:23-24`（`main`）：长驻进程入口，真调用会留下退不出的 JVM。
  用 `mockStatic(SpringApplication.class)` 调 `main(args)`，断言主类与 `args` 原样传给 `SpringApplication.run`
  （`same(args)`，不是相等——参数对象被换掉也会被判红）。
- `BilledOrder:47,50,53,55` 原来是"三元表达式里 `: illegal(...)`"，异常确实抛了、`illegal` 方法体也被覆盖，
  但 JaCoCo 把抛异常的调用归到被调方法那一行，四行永远显示 0。**改结构而不是绕过指标**：
  `nextStatus` 从嵌套三元改成 `switch` 各分支 `if (...) throw illegal(type); yield ...`，
  `illegal()` 从"抛异常的 `OrderStatus`"改成"返回 `OrderEventRejectedException`"。
  行为一模一样（消息文本未变，5 条状态机用例照样绿），可读性更好，四行也真的被记上了。
- 两个空值分支（`PulsarTopics` 的订阅名、`OrderEvent` 的 `orderId`）原来只测了空白串，
  `value == null ||` 这半边没人走过：各补一条 `null` 用例——配置漏项与外部系统少发字段给的都是 `null`。

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `domain/OrderEventTest` | 7 | 结构校验（谁、第几件、什么事、时间戳）；`orderId` 的空白与 `null` 两条短路分支各一条；金额故意不在结构层校验，留给消费端 |
| `domain/BilledOrderTest` | 12 | 金额只计一次、完整状态机、重复/迟到序号返回自身、四类非法跳转（重复下单、未下单就支付、重复支付、越过支付发货）、未下单直接取消 |
| `service/IdempotencyStoreTest` | 6 | 重复与迟到丢弃、水位不回退、计数 |
| `service/BillingProjectionTest` | 7 | 折叠、重复丢弃、**失败事件不被记为已处理**、乱序 |
| `service/AuditTrailTest` | 5 | 顺序、去重、快照不可变 |
| `service/OrderEventPublisherTest` | 6 | 返回 broker 的 messageId、topic 来自配置、schema 是 JSON 而非 BYTES、消息 key 是订单号、发送失败包成 `OrderPublishException` 且不计数 |
| `config/PulsarTopicsTest` | 8 | 配置为空白与 `null` 两条分支、死信 topic 与业务 topic 相同、记账与审计共用订阅名被拒 |
| `config/PulsarConsumerConfigTest` | 3 | 负确认延迟 500ms（不是默认 60 秒）、死信策略的最大重投次数与目标 topic 都来自配置 |
| `listener/OrderListenersTest` | 5 | 两个消费者的注解契约（Shared/Exclusive、`AckMode.RECORD`、审计侧不挂错误处理器）、业务失败原样抛出、审计去重 |
| `web/OrderControllerTest` | 8 | 202 而非 200、请求到领域事件的翻译、列表排序、单订单视图、404、`/audit` 去重与 `initial` 兜底、统计、清空视图 |
| `web/ApiExceptionHandlerTest` | 10 | 400/404/503 与标题、多字段错误拼接、默认文案、503 不泄露 broker 地址；**框架 404/405/415 与坏 JSON 400 也走同一套 ProblemDetail**，406 返 `byte[]` 保住 body |
| `web/PlaceOrderRequestValidationTest` | 7 | 请求形状校验（`Validator`，不启 Spring）；事件类型要金额时 `amount` 必须为正（四种类型的空/零/负数组合），`SHIPPED` 可以不带 |
| `web/dto/ResponseMappingTest` | 4 | 枚举输出用名字而不是序号、事件轨迹映射、空轨迹不给 null |
| `exception/ModuleExceptionTest` | 4 | 三个异常的消息语义与 cause 保留、都是非受检 |
| `AsuraPulsarApplicationTest` | 4 | `@ConfigurationPropertiesScan` 在位（record 否则不成 bean）、包层级、可实例化、`main` 原样委托给 `SpringApplication.run` |

| 集成测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `listener/OrderFlowIT` | 2 | 端到端折叠到 SHIPPED、两个订阅各收一份 |
| `listener/DuplicateEventIT` | 2 | 重复投递、迟到事件（计数用差值，避免顺序依赖） |
| `listener/DeadLetterIT` | 3 | 重试用尽进死信、死信保留原 key、失败不留半成品 |
| `web/OrderApiIT` | 11 | 202/404/400、统计接口；`CREATED` 缺金额是 400 且 `published` 计数不动（事件没进 broker）；**路径不存在/动词不对/`Content-Type` 不对/坏 JSON 四条框架错误的形状**（都断 `$.error` 不存在，防退回 Spring 默认体）、406 带 body |

集成测试的 topic 名带随机后缀，本地反复跑不会读到上一次的位点。

## 8. 上生产前要补的

- **幂等存储换成持久化**：现在是进程内 Map，重启即失效。用 `(order_id, sequence)` 唯一索引的表
  或 Redis `SETNX`，并与业务状态更新放在同一事务。
- **租户与命名空间**：示例用 `public/default`，生产按环境划分 tenant/namespace，配额（存储、速率）在命名空间上设。
- **重试分级**：瞬时故障（DB 抖动）值得重投，业务错误重投 2 次也没用。现在一刀切 2 次，
  生产可以按异常类型区分：业务错误直接进死信，基础设施异常才重投。
- **死信的消费方**：DLQ 不是垃圾桶。需要一个补偿程序定时读 DLQ、按 key 捞回、写入告警。
- **消息大小上限**：订单事件小，若以后带快照/附件，要设 `maxMessageSize` 并考虑引用大对象存储。
- **监控**：暴露订阅 backlog 与 DLQ 堆积量（`pulsar-admin topics stats` → `msgBacklog`），
  而不是只看应用内计数。
- **鉴权**：示例不配认证。生产开启 TLS + token/OAuth2，并把 `serviceUrl` 换成 `pulsar+ssl://`。