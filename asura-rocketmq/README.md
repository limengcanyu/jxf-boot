# asura-rocketmq

RocketMQ 的顺序消息范例：同一批运单轨迹，**按运单保序** 投递与消费，同时用 tag 把异常告警
与延迟提醒分流到另一个消费者组。

端口 **8125**。

## 1. 演示什么

四个 RocketMQ 上与「不丢、不乱」直接相关的能力：

- **顺序发送**：`MessageQueueSelector` 按运单号取队列。broker 的顺序投递只保证「同一队列内」有序，
  生产者如果随机选队列，同一运单的消息散到 4 个队列，消费者拿到的仍是乱序。
- **顺序消费**：`MessageListenerOrderly` + `ConsumeOrderlyStatus`。同一队列单线程处理，
  「已签收」不会再被后到的「派送中」覆盖。
- **tag 过滤**：一个 topic 三个 tag（`TRACE` / `ALERT` / `REMINDER`），轨迹消费者只订阅 `TRACE`，
  告警消费者订阅 `ALERT || REMINDER`。过滤在 broker 端完成，不需要的消息不会投过来。
- **延迟消息**：`setDelayTimeLevel`，超时提醒现在发、10 秒后才可见。替代「定时扫表」，
  重启和扩容都不会丢提醒。

## 2. 目录结构

```
src/main/java/org/asura/rocketmq/
├── AsuraRocketmqApplication.java
├── config/
│   ├── RocketMqConfig.java          生产者 + 两个消费组的 @Bean 装配
│   └── RocketMqProperties.java      namesrv / topic / 消费组 / 延迟级别，构造期校验
├── domain/
│   ├── ParcelTrace.java             轨迹（消息体），序号是判重依据
│   ├── ParcelTimeline.java          运单时间线，不可变
│   ├── TraceStatus.java             轨迹状态
│   ├── PublishReceipt.java          发送回执（msgId + queueId + offset）
│   ├── AlertKind.java               ALERT / REMINDER
│   └── ReceivedAlert.java           告警收件箱条目
├── listener/
│   ├── ParcelTraceListener.java     MessageListenerOrderly，顺序消费
│   └── ParcelAlertListener.java     MessageListenerConcurrently，收两个 tag 后分流
├── service/
│   ├── ParcelTracePublisher.java    同步发送 + 显式选队列 + 只认 SEND_OK
│   ├── TraceProjection.java         判重 + 追加，compute 里一次做完
│   └── AlertInbox.java              告警收件箱
├── service/WaybillQueueSelector.java 运单号 → 固定队列
├── util/TraceCodec.java             JSON 编解码（Spring 容器里的 Jackson 3）
├── MessageTags.java                 三个 tag 与两个订阅表达式（模块根常量）
├── exception/                       5 个业务异常
└── web/
    ├── ParcelController.java        /api/parcels/**、/api/alerts、/api/stats
    ├── ApiExceptionHandler.java     ProblemDetail：400 / 404 / 503
    └── dto/                         7 个请求/响应 record
```

## 3. 启动

RocketMQ 需要 NameServer + Broker 两个进程，没有单进程版本：

```bash
docker network create rmq

# NameServer：注意要给网络别名 namesrv，broker 配置里按这个名字找它
docker run -d --name rmq-namesrv --network rmq --network-alias namesrv \
  -p 9876:9876 apache/rocketmq:5.3.1 sh mqnamesrv

# Broker：brokerIP1 必须是客户端能连到的地址，否则客户端拿到容器内网 IP 后连不上
cat > /tmp/broker.conf <<'EOF'
brokerClusterName=DefaultCluster
brokerName=broker-a
brokerId=0
deleteWhen=04
fileReservedTime=48
brokerRole=ASYNC_MASTER
flushDiskType=ASYNC_FLUSH
namesrvAddr=namesrv:9876
brokerIP1=127.0.0.1
autoCreateTopicEnable=true
autoCreateSubscriptionGroup=true
EOF

docker run -d --name rmq-broker --network rmq -p 10911:10911 -p 10909:10909 \
  -v /tmp/broker.conf:/home/rocketmq/broker.conf:ro \
  apache/rocketmq:5.3.1 sh mqbroker -c /home/rocketmq/broker.conf

# 应用
mvn -pl asura-rocketmq -am -DskipTests=true package
java -jar asura-rocketmq/target/asura-rocketmq-1.4.0-SNAPSHOT.jar
```

`application.yml` 里 namesrv 默认 `127.0.0.1:9876`，换环境用 `ROCKETMQ_NAMESRV` 覆盖。
`listener-enabled=false` 可以只启动生产者（压测发送时用）。

## 4. 接口

```bash
# 上报正常轨迹（按运单顺序入队）
curl -X POST localhost:8125/api/parcels/WB-1/traces -H 'Content-Type: application/json' \
  -d '{"sequence":1,"status":"PICKED_UP","location":"南阳中转场"}'

# 上报异常（走 ALERT 标签，轨迹接口会拒绝 EXCEPTION 状态）
curl -X POST localhost:8125/api/parcels/WB-1/alerts -H 'Content-Type: application/json' \
  -d '{"sequence":6,"status":"EXCEPTION","location":"郑州分拨"}'

# 延迟提醒（现在发，10 秒后到）
curl -X POST localhost:8125/api/parcels/WB-2/reminders -H 'Content-Type: application/json' \
  -d '{"sequence":1,"status":"IN_TRANSIT","location":"滞留预警"}'

curl localhost:8125/api/parcels            # 运单列表
curl localhost:8125/api/parcels/WB-1       # 时间线
curl localhost:8125/api/alerts             # 告警收件箱（含真实延迟毫秒）
curl localhost:8125/api/stats              # 计数：接收 / 判重 / 告警 / 提醒 / 已发送
```

写接口返回 **202**：消息进 broker 就算成功，时间线要等消费完才查得到。

## 5. 关键写法

**顺序的两半在客户端**。broker 只保证同一队列内按 offset 投递，所以发送端必须自己把同一运单
钉在同一个队列：

```java
producer.send(message, WaybillQueueSelector.INSTANCE, trace.waybillNo());
// 选择器内部：queues.get(Math.floorMod(waybillNo.hashCode(), queues.size()))
```

**顺序消费的失败处理要分清两类**。返回 `SUCCESS` 等于把消息吞掉，队列还会继续往后走：

```java
} catch (TraceDecodeException e) {
    // 毒消息：重试永远不会成功，跳过并告警，否则整条队列被一条坏消息堵死
    log.error("毒消息，跳过: msgId={}", raw.getMsgId(), e);
} catch (RuntimeException e) {
    // 可重试：挂起当前队列，broker 稍后重投同一条
    return ConsumeOrderlyStatus.SUSPEND_CURRENT_QUEUE_A_MOMENT;
}
```

**判重要放在 compute 里**，不能「先查再写」——重投是常态，查与写之间的窗口会让同一条轨迹进两次。
判重依据是 `sequence` 而不是 `msgId`：业务方重复提交时 msgId 不同，只有序号能看出「这条我已经有了」。

**只认 SEND_OK**。`FLUSH_DISK_TIMEOUT`、`SLAVE_NOT_AVAILABLE` 这些状态码也是失败，
只看「没抛异常」会丢消息。

## 6. 实测踩过的坑

- **brokerIP1**：不配或配成容器 IP，broker 会把自己在容器内的 `172.x` 注册到 NameServer，
  宿主机客户端拿到后连不上，表现为「发送超时」而不是明显的连接错误。写死 `brokerIP1=127.0.0.1`
  并要求宿主端口与容器端口一致（本模块用固定 10911）。
- **NameServer 的 DNS 名**：`docker run --name rmq-namesrv` 只提供 `rmq-namesrv` 这个域名，
  不是 `namesrv`。broker 配置里写 `namesrvAddr=namesrv:9876` 而没加
  `--network-alias namesrv`，broker 起得来、日志也打印 `boot success`，但注册失败，
  客户端发消息报 **`No route info for this topic`**——看着像 topic 没建，其实是 broker 没注册上。
- **Testcontainers 里固定端口**：用 `withCreateContainerCmdModifier` 里 `new HostConfig()`
  覆盖会丢掉 Testcontainers 设置好的网络配置，容器起得来但不在自建网络里，症状同上是
  `No route info`。改用 `FixedHostPortGenericContainer.withFixedExposedPort(10911, 10911)`。
- **consumer 先于 topic 存在**：消费者启动时 topic 还没有，订阅关系不会立即建立，
  要等一个 rebalance 周期（约 20 秒）才开始消费。IT 里先用 `mqadmin updateTopic` 建好 topic，
  否则每个用例凭空慢半分钟。
- **延迟级别只有 1~18**，第 19 级会被 broker 直接拒绝。级别表：1=1s、2=5s、3=10s、4=30s、
  5=1m、…、18=2h。本模块用 3。
- **`rocketmq-spring-boot-starter` 2.x 在 Boot 4 下不自动装配**：它的自动配置还写在
  `META-INF/spring.factories`，Boot 4 只认 `AutoConfiguration.imports`。用它会出现
  「依赖在、Bean 不在」，不如直接用裸客户端加两个 `@Bean`。

## 7. 测试

```bash
# 单元 108 条：不启 Spring、不连 broker
mvn -B -pl asura-rocketmq -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成 17 条：起 namesrv + broker 两个容器（首次拉镜像 370MB，broker 约 15 秒）
mvn -B -pl asura-rocketmq -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **324/335 = 96.72%**。未覆盖的 11 行分两类，都不是漏测：

- `RocketMqConfig:57-60 / 75-78`——消费者**启动成功**之后的日志与返回。名字服务不可达时
  `start()` 会直接抛异常，走不到这几行；要走到就必须有真实 broker，由 `*IT` 覆盖。
  单测反过来只钉"namesrv 不可达就快速失败"，避免组件悄悄起一个永远收不到消息的消费者。
- `AsuraRocketmqApplication:7,10-11`——长驻进程入口，测试里调用会留下不退出的 JVM。

| 单测类 | 条数 | 钉住的是什么 |
| :--- | :--- | :--- |
| `ParcelTracePublisherTest` | 9 | 只有 `SEND_OK` 才回执；`FLUSH_DISK_TIMEOUT` 当失败；tag/key/delayLevel 写对；失败带运单号与 namesrv；被中断恢复中断标记 |
| `ParcelTraceListenerTest` | 5 | 新轨迹 SUCCESS、重复也 SUCCESS、毒消息跳过不堵队列、业务失败 SUSPEND、一条坏消息不影响后一条 |
| `ParcelAlertListenerTest` | 6 | ALERT/REMINDER 分流；重投延迟压到 10 秒级；未知 tag 重投；解析失败重投；订阅表达式 `ALERT \|\| REMINDER` |
| `ParcelControllerTest` | 10 | 三个写接口都是 202 且 tag 对应；EXCEPTION 与 `/traces` 互斥（双向）；列表/详情/告警/计数 |
| `ApiExceptionHandlerTest` | 13 | 400/404/503 的划分；校验错误逐条拼接；503 不泄露 namesrv；**枚举取值非法时点名字段、收到的值并列出全部合法取值**（不再和坏 JSON 共用一句话）、框架 404/405/415 与 406 的形状 |
| `ResponseMappingTest` | 9 | 六个响应 DTO 的字段映射；地点去空白；时间缺省取当前；统计字段顺序 |
| `RocketMqConfigTest` | 3 | 生产者 group/namesrv/超时/重试次数确实生效；namesrv 不可达时消费者快速失败 |
| `ModuleExceptionTest` | 4 | 异常消息带运单号等定位要素，根因不被吞 |
| 既有 7 个类 | 49 | `ParcelTrace` 校验、`ParcelTimeline` 不可变、判重与乱序计数、队列选择、配置绑定、请求校验、编解码往返 |

集成测试（容器基类在 `asura-test` 的 `AbstractRocketMqIntegrationTest`）：

| 用例 | 验证点 |
| --- | --- |
| `TraceOrderingIT` | 8 条同运单轨迹落同一队列、按序进时间线；重复序号被忽略；ALERT 不进时间线 |
| `DelayedReminderIT` | 提醒刚发出不可见、约 10 秒后到达，`deliveryDelayMillis` ≥ 9 秒 |
| `ParcelApiIT` | 202/400/404 的边界：EXCEPTION 走 `traces` 被拒、非 EXCEPTION 走 `alerts` 被拒、序号 0 被拒；框架 404/405/415 与 406 的形状（都断"没有 `timestamp`"），`status=BOGUS` 断"列出全部合法取值" |

### 错误响应

统一 RFC 9457 `ProblemDetail`，`title` 中文、`detail` 说清楚该怎么改：

| 场景 | 状态码 | `title` | `detail` 示例 |
| :--- | :--- | :--- | :--- |
| 轨迹违反业务规则（如 EXCEPTION 走 `/traces`） | 400 | 轨迹不合法 | `EXCEPTION 状态请走 /alerts 接口` |
| 字段校验失败 | 400 | 请求参数不合法 | `sequence 最小不能小于1` |
| `status` 传了枚举里没有的值 | 400 | 参数取值不合法 | `参数 status 的取值不合法：BOGUS，只接受：PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERED, EXCEPTION`（另有 `parameter`、`rejectedValue` 字段） |
| 请求体不是合法 JSON / 缺 body | 400 | 请求体不合法 | `请求体缺失或不是合法的 JSON` |
| 运单不存在 | 404 | 运单不存在 | `运单不存在: NOPE-1` |
| 路径不存在 | 404 | 资源不存在 | `资源不存在：/api/nope` |
| 动词不对 | 405 | 请求方法不支持 | `请求方法不支持：DELETE，该路径支持：[GET]` |
| `Content-Type` 不对 | 415 | Content-Type 不支持 | `Content-Type 不支持：text/plain;charset=UTF-8，该路径支持：[application/json, application/*+json]` |
| `Accept` 满足不了 | 406 | 无法满足 Accept | `Accept 无法满足：该路径只提供 [application/json, application/*+json]` |
| broker 不可用 | 503 | 发送失败 | `消息中间件暂时不可用，请稍后重试`（不含 namesrv 地址） |

改之前只有前三行和最后一行是这套形状：框架 404/405/415 落到 Spring 默认响应
`{timestamp,status,error,path}`（`error` 是英文 `Not Found` / `Unsupported Media Type`），
406 的 body 直接是空的；而且"`status` 传了 BOGUS"与"JSON 语法错"共用一句
"请求体无法解析，请检查 JSON 结构与 status 取值"——调用方知道有问题，但不知道该填什么。
`ApiExceptionHandler` 现在逐条接住这几类、加 `@Order(HIGHEST_PRECEDENCE)`，
并从 Jackson 的 `InvalidFormatException` 里取出字段名、收到的值与目标枚举，直接列出合法取值。

测试约定：每个用例用自己的运单号，计数断言一律用「前后差值」——上一轮的消息可能还在路上。

写单元测试时撞到的四个坑（都跟 RocketMQ 客户端 API 的形状有关）：

1. **`DefaultMQProducer.send` 有 12 个重载**，`any(), any()` 会同时匹配
   `send(Message, MessageQueue, SendCallback)`（返回 void）与 `send(Message, MessageQueueSelector, Object)`
   （返回 `SendResult`），报"对 send 的引用不明确"外加"此处不允许使用'空'类型"。
   必须写全 `any(Message.class), any(MessageQueueSelector.class), any(Object.class)`。
2. **`SendResult` 没有四参构造器**：`(SendStatus, String msgId, String offsetMsgId, MessageQueue, long)`，
   第二个和第三个都是 id，少了它编译能过（换成 `setMsgId` 那条路），但断言 msgId 会拿到 null。
3. **`DefaultMQPushConsumer` 只有 `getSubscription()`**，没有 `subscriptions()`；
   订阅表达式要按 `Map<topic, tagExpression>` 断言。
4. **消费者 `start()` 在 namesrv 不可达时会真抛异常**（`RemotingConnectException` 包在中层异常里）。
   这本身是有价值的断言，但断言"消息里能看出连的是哪个 namesrv"必须遍历整条 cause 链，
   顶层异常消息只有一句 `connect to 127.0.0.1:9876 failed`。

## 8. 上生产前要补的

- **内存投影换成库表**：`TraceProjection` / `AlertInbox` 是 `ConcurrentHashMap` 与
  `CopyOnWriteArrayList`，只适合单实例演示。生产上落 `(waybill_no, sequence)` 唯一索引，
  判重交给数据库，语义完全一致。
- **消费组要跟着环境命名**：`asura-parcel-trace-consumer` 这种固定名字在灰度时会和旧实例
  抢同一批队列。按环境/版本加前缀，否则滚动发布期间两代代码会同时消费。
- **`maxReconsumeTimes` + 死信监控**：顺序消费的重试默认没有上限保障（会一直挂起队列），
  并发消费默认 16 次后进 `%DLQ%<consumerGroup>`。生产上给死信配告警，否则消息悄悄躺在那里。
- **消费幂等不能只靠内存**：进程重启后内存清空，重投的消息会被当成新消息。库表唯一索引
  是兜底，也是唯一可靠的一层。
- **broker 高可用**：现在是单 master `ASYNC_MASTER`，broker 挂了就不能发也不能消费。
  生产至少主从 + `SYNC_MASTER`，或直接上 DLedger / Controller 模式。
- **发送重试要有上限**：`setRetryTimesWhenSendFailed(2)` 之后仍然失败就返回 503，
  不要让请求线程无限重试把 Tomcat 线程池拖满。