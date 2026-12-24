# asura-rabbitmq

RabbitMQ 的生产级用法：durable 拓扑与死信队列、可靠发送（confirm + return）、JSON 序列化、
消费幂等、重试与死信、fanout 广播。

## 1. 目录结构

```
org.asura.rabbitmq
├── AsuraRabbitmqApplication       # 只启动；@ConfigurationPropertiesScan
├── config
│   ├── RabbitTopology             # 交换机/队列/路由键的唯一出处，代码里不写字符串字面量
│   ├── AsuraRabbitProperties      # asura.rabbit.*，目前只有 publish-timeout
│   ├── RabbitTopologyConfig       # 声明拓扑，全部 durable、autoDelete=false
│   ├── RabbitConverterConfig      # JSON 转换器 + 实体包信任名单
│   └── RabbitTemplateConfig       # 给自动配置的模板挂 confirm/returns 回调
├── domain                         # Order / OrderStatus / OrderMessage / StockResult
├── service
│   ├── OrderService               # 落库（示例用内存）后发事件
│   ├── ReliablePublisher          # 发消息并等 confirm，路由不到/被拒就抛异常
│   └── *Exception                 # OrderNotFound / MessagePublish / MessageNotRoutable
├── service/IdempotencyStore       # messageId 去重，先查后写、成功才记
├── listener                       # OrderCreated / StockResult / Notice
└── web                            # OrderController + ProblemDetail 异常处理
```

## 2. 启动

```bash
docker run -d --name asura-rabbit -p 5672:5672 -p 15672:15672 rabbitmq:4-management
mvn -pl asura-rabbitmq -am spring-boot:run
```

端口 8095，管理台 `http://localhost:15672`（guest/guest）。
连接参数走环境变量：`RABBITMQ_HOST`、`RABBITMQ_PORT`、`RABBITMQ_USERNAME`、`RABBITMQ_PASSWORD`、`RABBITMQ_VHOST`。
`RABBITMQ_PASSWORD` 的默认值 `guest` 是 broker 自带的演示账号，只在本地容器里成立，生产必须覆盖。

交换机、队列、绑定在启动时由 `RabbitTopologyConfig` 声明，不用手工建。

## 3. 接口

| 场景 | 命令 |
| :--- | :--- |
| 下单（发订单事件） | `curl -X POST localhost:8095/api/orders -H 'Content-Type: application/json' -d '{"itemName":"机械键盘","quantity":2,"amount":599.00}'` |
| 查订单状态 | `curl localhost:8095/api/orders/{id}` |
| 广播通知 | `curl -X POST "localhost:8095/api/notices?message=系统维护"` |

下单返回 `202` 和初始状态 `CREATED`：库存是异步扣减的，稍后再查通常会变成 `STOCK_CONFIRMED`。

## 4. 容易踩的坑

**队列不能用 `durable=false` + `autoDelete=true`**。原模块所有队列都是这个配置：broker 重启消息全丢，
最后一个消费者断开队列就被删除，而且和 `PERSISTENT` 消息混用毫无意义。本模块全部
`durable=true, autoDelete=false`，配合 `MessageDeliveryMode.PERSISTENT`。

**别改共享 `RabbitTemplate` 的 exchange。** 原 `putRequest2Queue` 用
`rabbitTemplate.setExchange("directExchange")` 改全局单例状态，并发下互相污染；而且完全忽略入参，
永远发硬编码的 `"directExchangeRoutingKey1Message"`。发送一律用
`convertAndSend(exchange, routingKey, payload)` 显式传参。

**开了 `publisher-confirm-type` 就必须消费确认结果。** 只开配置不挂回调等于自欺：
消息发到不存在的 exchange 时 broker 直接丢弃，代码毫无感知。`ReliablePublisher` 每条消息带 UUID
messageId，等 `CorrelationData#getFuture()`，`!isAck()` 抛 `MessagePublishException`；
`correlation.getReturned() != null`（需要 `mandatory=true`）抛 `MessageNotRoutableException`。

**`default-requeue-rejected: false` 与 `listener.retry` 要成对出现。** 只开重试不改 requeue，
消费失败的消息会一直被重投，CPU 打满、日志刷屏；只改 requeue 不开重试，瞬时故障直接进死信。
本模块是"重试 2 次 → 拒绝且不重回队列 → 进 DLQ"。

**幂等要先查后写、成功才记。** 本模块最初写成"进来就把 messageId 标成已见"，测试直接暴露问题：
消费抛异常后容器重试，第二次被自己判成"重复消息"直接 ack，消息既没处理成功也不会进死信队列，
等于静默丢失。现在拆成 `isProcessed()` + `markProcessed()`，只有处理成功才落标记。

**JSON 转换器的信任名单是精确 `equals`，写通配符没用。** 消息头里的 `__TypeId__` 指定反序列化目标类型，
转换器默认只信任 `java.util` / `java.lang`，读自己的实体会抛
`The class ... is not in the trusted packages`。很容易误以为 `org.asura.rabbitmq.*` 能覆盖子包——
4.2 的 Jackson 3 映射器（`DefaultJacksonJavaTypeMapper`）是拿包名做字符串完全比较，
必须把 `org.asura.rabbitmq.domain` 原样列出来。

**转换器 Bean 和"注入 RabbitTemplate 的配置"必须分两个类。** 自动配置创建 `RabbitTemplate` 时要先取
`MessageConverter`；如果转换器 `@Bean` 和"构造器里注入 RabbitTemplate"写同一个配置类，就是构造器循环依赖，
启动直接失败：`Requested bean is currently in creation`。所以拆成 `RabbitConverterConfig` 与
`RabbitTemplateConfig`。

**不要手工 `new RabbitTemplate`。** Boot 4 里没有 `RabbitTemplateCustomizer`，手工 new 会丢掉
`spring.rabbitmq.template.*`（重试、超时、mandatory）。正确做法是注入自动配置的模板再挂回调。

**框架异常不显式接，就会变成 500。** 真端口实测（`GET /orders` 漏了 `/api` 前缀、
`POST /api/orders` 带 `text/plain`）返回的都是 500「服务内部错误」：
`NoResourceFoundException` 与 `HttpMediaTypeNotSupportedException` 都继承 `ServletException`，
只留 `@ExceptionHandler(Exception.class)` 兜底时会被一并吞掉，调用方以为服务端挂了而重试，
监控也跟着告警，实际只是 URL 或 Content-Type 写错。现在按"调用方该怎么办"分开：400 改请求、
404 改 URL、405 改方法（detail 里点名 `PUT` 与支持列表）、415 改 Content-Type、503 稍后重试、500 才是服务故障。
`@Order(HIGHEST_PRECEDENCE)` 一并加上，否则会和 Boot 自带的 problemdetails 处理器抢位置，同一个 400 有时是自己的形状、有时是 Boot 默认的。

**`publish-timeout` 配成 0 或负数，看起来像 broker 挂了。** 实测 `--asura.rabbit.publish-timeout=0s`
时 broker 完全健康（`rabbitmq-diagnostics ping` 正常），下单与广播却全部 503「等待 broker 确认超时」——
`CorrelationData#getFuture().get(0, MILLISECONDS)` 在消息真正发出前就抛 `TimeoutException`，被包成
`MessagePublishException`。这句提示会把排查引向网络、连接池和 broker 性能，实际只是一个配置项写错了。
现在 `AsuraRabbitProperties` 的紧凑构造器要求它必须大于 0，配错时启动直接
`APPLICATION FAILED TO START`，并把当前值与后果（「所有发送接口表现为 503」）写进原因里。

**发布失败必须把落库那一步退回去。** 原来先 `orders.put(...)` 再 publish：broker 拒绝或不可用时接口
503，可订单已经躺在内存里——客户端拿不到 id，这张单永远不会被推进，重试还会再落一张新单（重复下单）。
现在 `catch` 里先 `orders.remove(id)` 再抛：接口说失败，业务就是没发生。真实项目这一步应换成本地消息表
（Outbox）：同一个本地事务写业务行 + 待发送行，后台任务重发；靠内存回滚只适用于这种单实例示例。

**空广播也是「成功」。** `POST /api/notices?message=` 与 `message=%20%20` 原来都返回 202：空串被 fanout
正常投进邮件与推送两个队列，消费端日志里一行「邮件通知: 」，而调用方从 202 看不出自己发了个寂寞。
现在空白直接 400「请求参数不合法 / message: 广播内容不能为空」。注意别用 `@NotBlank` 打在
`@RequestParam` 上——那会抛 `HandlerMethodValidationException`，本模块没有对应出口；缺参本身由
`MissingServletRequestParameterException` 兜成 400，方法里只管「传了但是空白」。

**监听器把「没命中订单」当「已确认」。** `markStockConfirmed` 用的是 `computeIfPresent`，订单不在了
（实例重启丢了内存、消息比落库先到）时静默返回，监听器仍照打「订单库存已确认」——日志与真实状态相反，
排障时会被这条日志带着走。现在两个 `mark*` 返回 `boolean`，`false` 时监听器打
「库存结果没有对应订单，状态未推进」并附 messageId。

**`messageId` 是监听器的可选参数，不是必填。** 两个消费者原来写
`@Header(AmqpHeaders.MESSAGE_ID) String messageId`（默认 `required = true`）。我们自己发的消息都带这个头，
所以测试一路绿；可别的系统直接投的、运维用 shovel 搬回来的消息没有它，容器在**参数解析阶段**就抛
`Required header 'message_id' not present`，重试两次后进死信——一条完全合法的消息被判成失败，
而 `IdempotencyStore` 对空 id 的约定恰恰是「照常处理」。现在两个监听器都写 `required = false`，
`messageId` 为 `null` 时去重直接放行（宁可重复处理，也不丢消息）。

**消息里有对象就必须关掉 JDK 序列化。** 默认 `SimpleMessageConverter` 走 JDK 序列化：要求实体
`implements Serializable`、体积大、跨语言不可读。本模块统一 JSON。

## 5. 测试

```bash
mvn -pl asura-rabbitmq -am test                    # 单元测试，不需要 Docker
mvn -pl asura-rabbitmq -am verify -Pintegration    # 集成测试，Testcontainers 起 rabbitmq:4-management
```

**86 条单元测试**（行覆盖 207/207 = 100%，分支 48/48 = 100%，方法 85/85 = 100%）+ **8 条集成测试**，
集成测试统一继承 `AbstractRabbitIntegrationTest`（Testcontainers 起 `rabbitmq:4-management`）：

| 测试类 | 条数 | 钉住什么 |
| --- | --- | --- |
| `RabbitTopologyConfigTest` | 8 | 队列 durable 且不自动删除、DLX 参数、交换机 durable |
| `ReliablePublisherTest` | 7 | messageId 唯一、PERSISTENT（入参故意设成 NON_PERSISTENT，才能测出处理器真的改了投递模式）、ack 前不算成功、五种 await 失败路径 |
| `ApiExceptionHandlerTest` | 11 | 业务与框架异常到 HTTP 状态码的映射（含 404 路径、415、405 中文 detail、空白广播 400） |
| `OrderControllerWebTest` | 11 | MockMvc 下的下单与查询契约，含漏前缀 404 / text-plain 415 / PUT 405 的响应体 / 空白广播 400 |
| `IdempotencyStoreTest` | 6 | 见下（含非零 `size()` 断言：只断言 `isZero()` 时把它写成 `return 0` 也照样绿） |
| `OrderServiceTest` | 5 | 订单状态机推进 |
| `OrderCreatedListenerTest` / `StockResultListenerTest` | 4 / 6 | 消费端幂等与重试边界；库存结果没命中订单时不许当成功（并断言 WARN 文案，成功路径不许打这句） |
| `RabbitTemplateConfigTest` | 4 | mandatory 打开；nack 才刷 WARN 且带 messageId（correlation 为 null 打 `id=null`）、退回日志带 exchange/routingKey/replyCode/replyText |
| 其余（属性绑定、转换器、控制器、领域模型、业务异常、通知监听、启动类） | 26 | 各自契约；属性绑定含 0/负数/1ms 边界、500ms 仍合法 |

- `OrderFlowIT`（3）：下单 → 两跳 → `STOCK_CONFIRMED`；消费端直接拿到对象（JSON 生效）；
  不带 `messageId` 头的消息照常处理（3 秒观察窗口内死信队列必须一直是空的，否则就是被误判成失败）
- `PublishFailureIT`（2）：路由不到抛 `MessageNotRoutableException`、交换机不存在抛 `MessagePublishException`
- `DeadLetterIT`（2）：非法订单重试后进 DLQ 且带 `x-death`（`reason=rejected`）、失败路径不产生库存结果
- `FanoutIT`（1）：一条广播被邮件与推送两个队列各消费一次

**`IdempotencyStore` 的六条**是这个模块最值得抄的部分。它把"去重"拆成 `isProcessed` 与
`markProcessed` 两步，所以能测出三类很容易写反的行为：

- 处理失败（没调 `markProcessed`）时重投必须能重新处理，不能被自己判成重复；
- `messageId` 缺失时一律放行——因为少一个标识就丢一条消息，比重复处理更糟；
- **记录过期但还没被清理时，必须按"未处理"算**。清理是十分钟一次的杂活，不是查询的副作用；
  如果反过来让过期记录继续"算重复"，24 小时后的重投消息会被直接 ack 掉，等于静默丢消息。

## 6. 上生产前请自查

- **消费者用独立账号**，只给需要的 vhost/队列权限；不要用 guest，也不要给 `administrator`。
- **DLQ 要有人看**：接监控告警（队列堆积深度、`x-death` 增长），否则死信队列就是个黑洞。
- **prefetch 按处理耗时调**：处理越慢越小，否则单消费者囤一堆消息，重启全变 unacked。本模块 20 起。
- **幂等存储换成共享存储**：内存版只在单实例下有效，多实例/重启就失效，生产用 Redis `SET NX EX`
  （见 `asura-redis`）或数据库唯一约束。
- **大消息别进队列**：超过几十 KB 就存对象存储，消息里只放引用，broker 内存和网络都会被拖垮。
- **发送侧要 Outbox，不是内存回滚**：本模块 publish 失败就撤回内存订单，保证接口说失败业务就没发生；
  生产换成「业务行 + 待发送行同事务落库 + 后台重发」，否则进程在落库后、发送前挂掉，消息仍然丢。
- **延迟/定时消息用插件或业务表**，不要靠 `x-message-ttl` + 死信倒腾，排查成本极高。