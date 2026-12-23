# asura-netty

Netty 服务端 + 客户端的最小闭环：字符串编解码、pipeline 责任链按消息内容路由、临时连接与长连接两种发送方式，以及"发出去的到底有没有回包"。

## 1. 这个模块解决什么问题

Spring Boot 里内嵌一个 Netty TCP 服务，同时用一个 HTTP 接口去连它，演示三件事：

- **pipeline 责任链**：一条消息按 `name` 字段路由到不同的 handler，最后一条兜底
- **临时连接 vs 长连接**：每次新建连接用完就关，和复用一条连接连续发送
- **请求/响应**：发一条消息并等回包，超时或断连都如实报错，不假装成功

> 整改前这个模块有 4 个 `public static void main` 的"测试"（surefire 一条都不跑），
> 服务端端口写死、长连接第二次起静默失败、三个 handler 各 60 行几乎完全重复。

## 2. 运行

```bash
mvn -pl asura-netty -am -DskipTests=true clean package
java -jar asura-netty/target/asura-netty-1.6.1-SNAPSHOT.jar
# Web 端口 8165，Netty TCP 端口 8023
```

## 3. 接口

| 接口 | 作用 |
| --- | --- |
| `GET /netty/send?name=张三` | 临时连接：新建 → 发送 → 等回包 → 关闭 |
| `GET /netty/send/persistent?name=张三` | 长连接：复用启动时建立的那条，断了自动重连一次 |

```bash
curl -s -G --data-urlencode "name=张三" http://localhost:8165/netty/send
# {"mode":"temporary","name":"张三","reply":"{\"name\":\"张三\",\"age\":21,\"address\":\"上海市宝山区\"}"}

curl -s -G --data-urlencode "name=王五" http://localhost:8165/netty/send/persistent
# {"mode":"persistent","name":"王五","reply":"{\"name\":\"王五\",\"age\":21,\"address\":\"上海市宝山区\"}"}
```

`reply` 是服务端 `NameRouteHandler` 回包原文，`address` 由服务端填——客户端编不出这个值，
所以看到它就说明整条链路真的通。

## 4. 类与约定

```
org.asura.netty
├── server/   NettyServerConfig（EventLoopGroup + ServerBootstrap）
│            NettyServerBootstrap（按配置端口 bind）
│            NettyServerInitializer（pipeline 组装，路由规则都在这里）
│            JsonMessageDecoder（JSON → UserMessage，非法报文丢弃）
│            NameRouteHandler（按 name 决定处理还是传给下一个）
├── client/   NettyClientConfig、NettyClientInitializer
│            NettyClientHandler（把回包交给等待者）
│            NettyClientConnection（长连接 + 临时连接）
├── dto/      UserMessage、SendResult
├── properties/ NettyProperties（netty.server.* / netty.client.*）
└── utils/    JsonUtils
```

路由规则全在 `NettyServerInitializer`（前面四个是编解码与帧边界，见第 5 节）：

```java
pipeline.addLast(new LineBasedFrameDecoder(MAX_FRAME_LENGTH, true, true));  // 一条 JSON 一行
pipeline.addLast(new StringDecoder(UTF_8));
pipeline.addLast(new StringEncoder(UTF_8));
pipeline.addLast(new LineEncoder(LineSeparator.UNIX));                     // 回包补行尾
pipeline.addLast(new JsonMessageDecoder());
pipeline.addLast(new NameRouteHandler("张三"));   // 张三 → 这里
pipeline.addLast(new NameRouteHandler("赵四"));   // 赵四 → 这里
pipeline.addLast(NameRouteHandler.fallback());   // 其它 → 兜底
```

客户端 pipeline 与它对称：`LineBasedFrameDecoder → StringDecoder → StringEncoder → LineEncoder → NettyClientHandler`。

## 5. 关键实现说明

**责任链怎么工作**：`SimpleChannelInboundHandler.acceptInboundMessage` 返回 `true` 的 handler 消费消息、不再往后传；返回 `false` 的交给下一个。三个 handler 的顺序就是优先级。

**为什么把 JSON 解析前移**：原来三个 handler 各自的 `acceptInboundMessage` 里都做一次 `json2Object`，同一份报文解析三遍；而且报文不合法时抛 `RuntimeException`，整条 pipeline 被打断，后面的 handler 一个都收不到。现在 `JsonMessageDecoder` 只解析一次，失败就 `warn` 后丢弃。

**为什么 handler 里不关连接**：原来每条回完就 `ctx.close()`，于是"长连接"只活到第一次发送之后——客户端第二次往后全在往已关闭的 channel 写，`writeAndFlush` 的失败 future 没人看，接口照样返回成功。现在关连接的时机交给发起方：临时连接的客户端自己关，长连接保持。

**为什么两端都要帧解码器**：TCP 是字节流，"一条消息"在网络上没有边界。只挂 `StringDecoder` 时，
一次读到 `{"name":"张三"}{"name":"赵四"}` 会被当成一个字符串交给 Jackson。Jackson 2 时代这里更糟：
`readValue` 默认 `FAIL_ON_TRAILING_TOKENS=false`，**只解析第一个对象、后面的静默丢掉，连日志都没有**；
迁移到 Jackson 3 后这个默认值翻成了 `true`，粘包会抛 `MismatchedInputException`，
`JsonMessageDecoder` 能记一条 warn——但报文依然整帧丢弃，第二条照样丢。反过来一条 JSON 被 TCP 拆成两段，
两段各自解析失败、各记一条 warn，消息同样凭空消失。
本机 loopback 的报文小、几乎总是一包到，示例因此一直"能跑"。
现在协议定死"一条 JSON 一行"：入站 `LineBasedFrameDecoder`、出站 `LineEncoder`，
单帧上限 1MB（两端必须一致，超了直接断开而不是把缓冲区撑爆）。
客户端发送前还会把报文里的 `\r` / `\n` 压成空格——`sendPersistent(String)` 是公开方法，
调用方传一份格式化过的 JSON 进来就会被对端按行切成好几帧。

**回包怎么拿到**：`NettyClientHandler` 在 channel 上挂一个 `AttributeKey<CompletableFuture<String>>`，发送方 `reply.get(3, SECONDS)`。连接断开时 `channelInactive` 里 `completeExceptionally`，不会让 HTTP 线程一直挂着。

**三个 EventLoopGroup 怎么区分**：服务端 `bossGroup` / `workerGroup`、客户端 `clientGroup` 类型完全相同，原来靠字段名兜底匹配。现在改成方法参数 + `@Qualifier`，关系写在签名上；线程也起了名字（`netty-boss` / `netty-worker` / `netty-client`），日志里能分辨。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `netty.server.port` | `8023` | 服务端监听端口，环境变量 `NETTY_PORT` |
| `netty.client.host` | `127.0.0.1` | 客户端要连的地址，`NETTY_HOST` |
| `netty.client.port` | 跟随 `netty.server.port` | 客户端要连的端口，`NETTY_CLIENT_PORT` |
| `server.port` | `8165` | Web 端口，`SERVER_PORT` |

服务端与客户端端口拆开之后，可以配"本机服务端听 8023、客户端连另一台机器的 9000"。

## 7. 测试

```bash
# 纯单元 61 条，不开端口、不起容器
mvn -B -pl asura-netty -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test
# 集成 7 条：真起服务端（19023 走应用内客户端、19025 用裸 Socket 造粘包/拆包）+ 真连自己
mvn -B -pl asura-netty -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **191/193 = 98.97%**、分支 **44/44 = 100%**、方法 59/60、类 17/17。
未覆盖的 2 行是 `AsuraNettyApplication.main`——长驻进程入口，测试里去调用它会留下一个不退出的 JVM，
所以不测，不是漏测。

| 测试类 | 条数 | 钉住的是什么 |
| :--- | :--- | :--- |
| `NettyClientHandlerTest` | 6 | 回包交给等待者；没有等待者时静默；连接断开让 pending 失败并带"未收到回包"；`fireExceptionCaught` 时 pending 拿到**原始** cause |
| `NettyClientConnectionTest` | 8 | 临时连接用完必关（失败也关）；长连接复用同一条；**复用前发现连接已断就直接换新的**；发送失败重连一次；连不上也重试一次；启动连不上只 warn |
| `NettyClientControllerTest` | 5 | 回包原样返回；超时 → 504、打断 → 503 且保留中断标记、断连 → 502 带根因 |
| `NettyClientInitializerTest` | 3 | 客户端 pipeline 顺序 `LineBasedFrameDecoder → StringDecoder → StringEncoder → LineEncoder → NettyClientHandler`；回包真能到 handler；**回包粘在一起时按行切开，不拼成脏字符串** |
| `NettyClientConfigTest` | 1 | `Bootstrap` 用的是同一个 `clientGroup`，channel 是 `NioSocketChannel` |
| `NettyServerInitializerTest` | 5 | 服务端 pipeline 顺序（切帧 → 编解码 → JSON → 两条具名路由 → 兜底）；按这条链能真回包，张三/赵四各走自己那条；**一次读到两条各回一条**；**一条拆两段能拼回** |
| `NettyServerBootstrapTest` | 3 | 按 `netty.server.port` 监听；关闭后端口**真的释放**；没启动就关不 NPE |
| `NettyServerConfigTest` | 2 | boss 只有 1 个线程；`ServerBootstrap` 用的是同一个 boss/worker，子链交给 initializer |
| `JsonMessageDecoderTest` | 3 | 合法报文解成 `UserMessage`；非法 JSON 丢弃且连接不断；缺 name / 全空白丢弃 |
| `NameRouteHandlerFailureTest` | 3 | 非 `UserMessage` 不认领；回写失败关连接；链路异常记 warn 并关闭、异常不再上冒 |
| `NameRouteHandlerTest` | 7 | 三条路由规则各命中一次、非法报文丢弃、**回包后连接仍 active**、同连接连发三条 |
| `JsonUtilsTest` | 7 | 往返、缺字段、非法报文带原文、类型不匹配、序列化失败带对象、未知字段被忽略、`withAddress` 不改原对象 |
| `NettyPropertiesTest` | 6 | 默认值、客户端端口跟随服务端、两端独立、越界端口快速失败、空白 host 回退、null host 也回退 |
| `SendResultTest` | 2 | 出参字段就是 JSON key，同值相等 |
| `AsuraNettyApplicationTest` | 1 | 整上下文能起：Spring + 服务端监听 + 客户端连上（端口全取空闲端口） |
| `NettyRoundTripIT` | 4 | 临时连接三个名字都拿到带地址的回包；长连接连发三次；回包来自服务端；不传 name 走默认值 |
| `NettyFramingIT` | 3 | 裸 `Socket` 造真实 TCP 行为：单条正常回；**一次写两条回两条**；**一条分两段写仍能回**（端口 19025） |

`EmbeddedChannel` 是这组测试的关键：不用开端口、不用等网络，路由责任链的每条分支都能单独钉死。
注意它**不能**直接吃 `ChannelInitializer`（见第 8 节第 9 条），要自己调 `initChannel`。

## 8. 踩过的坑

1. **长连接第二次起是假成功**。服务端处理完就 `close()`，客户端 `writeAndFlush` 失败但没人看 future，接口无条件返回"发送消息成功"。实测连打 5 次 `/sendMessage2`，服务端一条都没收到，接口 5 次全绿。
2. **`closeChannel` 里 `ch.closeFuture().sync()` 是"等别人关"**，不是"我来关"。对端不关就永久挂住，而且这个方法自己从不调用 `close()`。
3. **服务端端口写死 `static final int PORT = 8023`**，`NettyProperties` 里那个 `netty.port` 只有客户端在读。实测改 yml 服务端毫无反应。
4. **`assertThat(channel.readOutbound()).isNull()` 编译不过**：`readOutbound()` 是泛型 `<T> T`，直接传给 `assertThat` 会让重载解析在 `IntPredicate` 和 `Predicate<T>` 之间歧义，必须先落成 `Object`。
5. **手工 `UriComponentsBuilder.encode()` 拼的 URL 会被 RestTemplate 再编码一次**：中文 `name` 到服务端变成 `%E5%BC%A0%E4%B8%89`，路由直接失效。用 `"/netty/send?name={name}"` 模板变量。
6. **`spring-boot-configuration-processor` 加了也不生成元数据**：父 POM 声明了 `annotationProcessorPaths`（只含 lombok），一旦声明就不自动发现 classpath 上的处理器。必须在模块 pom 里**整份重写**这个列表——注意是覆盖不是合并，lombok 也得自己再写一遍，否则 `@Slf4j` 全部失效。
7. **`spring-boot-starter-quartz` 之类的"顺手依赖"不要留**：本模块的定时能力用的是 `@Scheduled`，`spring-context` 自带。
8. **`logging.pattern.console` 里抄来的 `%pid` 已经无效**：实测输出为空（日志里那段是 `---` 后面直接跟着 PID 的 `${PID}` 占位）。`%line` 每次取行号也有开销，直接删掉用默认格式更省事。
9. **`new EmbeddedChannel(new XxxInitializer())` 不会执行 `initChannel`**：那条路要求 channel 真是
   `SocketChannel`，转换失败后 pipeline 里只剩 tail，断言只会得到"空列表"（看起来像 initializer 没写 handler）。
   正确做法：`new EmbeddedChannel()` 后 `mock(SocketChannel.class)` 并让 `pipeline()` 返回它，
   再直接 `new XxxInitializer().initChannel(socket)`（protected，同包可见）。
10. **Netty 4.2 的 `EmbeddedChannel.checkException()` 返回 `void`**（4.1 是 `<T extends Throwable> T`）。
   `assertThat(channel.checkException()).isNull()` 直接编译报"此处不允许使用'空'类型"，
   改成 `assertThatCode(channel::checkException).doesNotThrowAnyException()`。
11. **`readInbound()` / `readOutbound()` 是 `<T> T`**：直接喂给 `assertThat(...)` 会撞
   `IntPredicate` 与 `Predicate<T>` 的重载歧义，必须先落成 `Object` 再断言。
12. **`Attribute.set(...)` 返回 `void`**，`when(pending.set(any()))` 编译不过，要用 `doAnswer(...).when(pending).set(any())`。
13. **`thenReturn(helper())` 里 helper 自己 `when(...)` 会 `UnfinishedStubbingException`**：
   桩要提前算好变量，或用 `mock(ChannelFuture.class, invocation -> ...)` 这种 Answer 写法（本模块 `connected()` 如此）。
14. **TCP 没有消息边界，`StringDecoder` 不是帧解码器**：只挂 `StringDecoder` 时，粘包（一次读到两条 JSON）
    会被 Jackson 只解析第一条、其余静默丢弃（`FAIL_ON_TRAILING_TOKENS` 默认 `false`，无异常无日志）；
    拆包（一条 JSON 分两段到）则两段都解析失败、各记一条 warn，消息直接消失。loopback 小报文几乎总是一包到，
    所以这个洞在示例里长期"看起来是好的"。实测：一次写两条 → 只回 1 条；一条拆两段 → 没有正常回包。
    两端 pipeline 都要 `LineBasedFrameDecoder` + `LineEncoder`，并且发送前把报文里的换行压掉。
15. **`SpringApplicationBuilder.properties(...)` 的优先级低于 `application.yml`**：本模块 yml 里也有
   `netty.server.port`，测试里传 properties 会静默回落到 8023、撞上本机在跑的实例。要用 `.run("--netty.server.port=...")`。
