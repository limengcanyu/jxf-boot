# asura-log

一个 MVC 拦截器，把请求变成三样东西：**一行脱敏日志**、**一组耗时指标**、**一条慢请求告警**。

## 1. 这个模块解决什么问题

线上排障常见"日志有，但没用"：参数里全是密码明文，耗时单位对不上，异常请求日志写 200。这个模块要解决的是**让请求日志可信**。

三件事必须同时成立，缺一件日志就不可信：

- 参数里的敏感值不能进日志；
- 指标单位要和指标名一致（`_seconds` 就是秒）；
- 日志里的状态码要和用户真实拿到的状态码一致。

这三条原来一条都不成立，都有实测记录，见第 8 节。

## 2. 运行

```bash
mvn -pl asura-log -am clean package -DskipTests=true
java -jar asura-log/target/asura-log-1.4.0-SNAPSHOT.jar
```

端口 8155，默认 `dev` profile。

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/test/basic` | 普通请求，验证基础统计 |
| `GET` | `/api/test/with-params?name=&age=&mobile=&password=` | 带敏感参数，验证脱敏 |
| `POST` | `/api/test/form-data?username=&idcard=` | 表单 POST，验证身份证脱敏 |
| `POST` | `/api/test/json-body` | JSON body，验证只有 query/form 参数进日志 |
| `GET` | `/api/test/delay?delayMs=` | 可控耗时（0~5000），验证慢请求告警 |
| `GET` | `/api/test/with-exception?throwException=true` | 抛异常，验证状态码与异常计数 |
| `GET` | `/actuator/prometheus` | 指标 |
| `GET` | `/actuator/health` | 健康检查 |

看脱敏效果：

```bash
curl "http://localhost:8155/api/test/with-params?name=test&age=20&mobile=13800138000&password=123456"
```

日志：

```
请求详情 [GET:/api/test/with-params] 状态:200 IP:0:0:0:0:0:0:0:1 耗时:58.33ms 参数:{age=20, mobile=***, name=test, password=***}
```

参数按 key 排序，同样的请求每次打出来顺序一致，方便对比。

看指标：

```bash
curl -s http://localhost:8155/actuator/prometheus | grep http_request
# http_request_duration_seconds_sum{application="asura-log",request="GET:/api/test/delay"} 0.606827026
# http_request_duration_seconds_count{application="asura-log",request="GET:/api/test/delay"} 1
# http_request_active{application="asura-log"} 0.0
# http_request_exception_total{application="asura-log",request="GET:/api/test/with-exception"} 1.0
```

## 4. 类与约定

| 类 | 职责 |
| --- | --- |
| `interceptor/RequestMonitorInterceptor` | 计时、取状态码、脱敏、记指标、判慢请求 |
| `metrics/RequestMetrics` | 包装 Micrometer：Timer 按接口缓存、异常计数、活跃数 Gauge |
| `util/SensitiveDataUtils` | 按 key 脱敏参数、自由文本兜底掩码、取客户端 IP |
| `alert/SlowRequestEvent` | 慢请求事件（record） |
| `alert/SlowRequestHandler` | 监听事件、打 WARN；接告警渠道只改这里 |
| `config/WebConfig` | 注册拦截器、读 `request.monitor.*` |

约定：

- **脱敏在拼接之前做**，不要先拼字符串再用正则洗；
- **耗时只用纳秒传递**，需要毫秒时在最后展示那一层换算，中间不来回转；
- **状态码以"用户实际收到的"为准**，异常时按 500 兜底；
- **慢请求用 WARN**，慢不等于错；
- **不信任 `X-Forwarded-For`**，除非前面确实有自己的代理。

## 5. 关键实现说明

**开始时间放在 request attribute，不放 ThreadLocal。** 异步请求（`Callable` / `DeferredResult`）第二次 dispatch 会换线程，ThreadLocal 读不到；而原来的 `finally` 还是会 `decrement`，活跃请求数会变成负数。放在 request 上还顺带解决了"异步二次进入 `preHandle` 重复计数"——attribute 已存在就不再计。

**Timer 按接口缓存。** `Timer.builder(...).register(registry)` 本身幂等，但每个请求都去 registry 里查一次 map 是白费。改成 `ConcurrentHashMap.computeIfAbsent` 拿一次。

**参数用 `TreeMap` 排序。** 原来直接 `HashMap.toString()`，同一个接口两次请求的参数顺序可能不同，日志没法 diff。

**`management.metrics.tags.application` 跟 `spring.application.name` 保持一致。** 原来名字是 `spring-boot-log`、tag 值写死 `request-monitor-demo`，Prometheus 里按应用过滤会漏。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8155` | HTTP 端口 |
| `request.monitor.slow-threshold-ms` | `500` | 慢请求阈值（毫秒） |
| `request.monitor.trust-forwarded-headers` | `false` | 是否信任 `X-Forwarded-For` |
| `management.endpoints.web.exposure.include` | `health,info,prometheus` | 暴露的端点 |
| `management.metrics.tags.application` | `asura-log` | 所有指标的 `application` 标签 |

## 7. 测试

```bash
mvn -pl asura-log -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test   # 46 条单元
mvn -pl asura-log -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test    # + 6 条 IT
```

纯单元行覆盖 **145/145 = 100%**（jacoco 只看 `src/main`，IT 不计入这一口径）。本模块不依赖任何容器。

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `RequestMonitorInterceptorTest` | 10 | 异步二次 `preHandle` 只计一次活跃数；没有开始时间的子请求直接跳过；异常时响应码 200 按 500 记、已显式 4xx 则保留；慢请求才发事件、事件里带的是脱敏参数；指标抛异常也一定减活跃数；`X-Forwarded-For` 默认不信任 |
| `SensitiveDataUtilsTest` | 12 | 密码/手机号/身份证/token 的值整个消失；key 大小写不敏感；顺序稳定；自由文本兜底（手机号/身份证/邮箱）；空白内容返回空串；超长串截断；`X-Forwarded-For` 只取第一段、塞非 IP 内容时拒绝 |
| `TestMonitorControllerTest` | 8 | `delayMs` 越界 400、边界内正常返回、线程被中断时 503 且归还中断标记；异常端点开关；敏感参数不回显 |
| `RequestMetricsTest` | 5 | 602ms 记成 0.602 秒（不是 602）；亚毫秒不丢；同一接口累加；只有失败才计异常；活跃数进出成对 |
| `TraceIdFilterTest` | 5 | 无上游 `X-Trace-Id` 时生成 ULID 并回写；上游透传沿用；空白当没传；链路抛异常也清 MDC；每个请求 ID 不同 |
| `WebConfigTest` | 3 | 注册的是同一个拦截器实例；`/**` 含入、`/actuator/**` 与 `/error` 排除；阈值/信任开关从配置注入 |
| `SlowRequestHandlerTest` | 2 | 事件四个字段原样可读；慢请求打 WARN 且耗时保留两位小数 |
| `AsuraLogApplicationTest` | 1 | `main` 把启动类交给 `SpringApplication.run`（mock 静态方法，不起端口） |
| `RequestMonitorIT` | 6 | 端到端：耗时单位、慢请求是 WARN、异常请求日志写 500、活跃数归零、密码不进日志、`delayMs` 越界 400 |

两处分工需要说明：`RequestMonitorInterceptor` 与 `SlowRequestHandler` 的日志用 logback `ListAppender` 抓日志行来断言——"日志里到底写了什么"只测返回值测不到；`WebConfig.addInterceptors` 的注册结果 Spring 没给公开读接口（`getInterceptors()` 是 protected），用 `ReflectionTestUtils` 读 `registrations` / `includePatterns` / `excludePatterns` 字段，升级 Spring 后若失败应优先怀疑框架改名。

## 8. 踩过的坑

1. **脱敏只换了 key，没换值。** 原实现把参数 `Map.toString()` 成 `{password=123456}`，再用正则 `(password|pwd|...)[:=].*?[\"']?` 替换。`.*?` 是惰性的、引号又可选，正则只吃到 `password=` 就停，替换成 `password=***`，后面的 `123456` 原样留着。实测日志 `参数:{password=***123456, ...}`——**看起来脱敏了，密码是明文**。这类"掩码痕迹"比完全不脱敏更危险，因为 review 时一眼扫过去以为没问题。
2. **毫秒当秒。** `Timer.record(Duration.ofSeconds((long) costMs))`，602ms 的请求记成 **602 秒**，放大 1000 倍；不到 1ms 的被 `(long)` 截成 0 直接丢失。Prometheus 上 `_sum` 一直在涨，没有对照根本发现不了。
3. **异常请求日志写 200。** `afterCompletion` 里直接读 `response.getStatus()`，异常还在往上抛时它仍是 200。实测：用户拿到 500，日志写 `状态:200`。这种"日志说成功、用户拿到 500"的错位比没有日志更坏。
4. **`logging.file.name=/var/log/${spring.application.name}/...`。** 普通用户没有 `/var/log` 写权限，启动时直接抛一屏 `FileNotFoundException` 堆栈，日志文件一个字节都没写。
5. **`logging.level.com.spring.boot=DEBUG`。** 包名不存在，想开 DEBUG 什么也没开。同一个复制粘贴问题在这个仓库里出现过三次（configuration-processor、logstash、这里）。
6. **无条件信任 `X-Forwarded-For`。** 实测 `-H "X-Forwarded-For: 9.9.9.9"` 之后日志里 `IP:9.9.9.9`——任何人能往日志里写任意 IP，还能塞换行伪造日志行。现在默认关，只在前面有自己的代理时打开。
7. **慢请求打 ERROR。** 慢不等于错，ERROR 会污染错误率、触发不该触发的告警。现在 WARN。
8. **`/delay?delayMs=` 无上限。** 一个 `delayMs=600000` 就能占住 Tomcat 线程 10 分钟。现在上限 5000，越界 400。