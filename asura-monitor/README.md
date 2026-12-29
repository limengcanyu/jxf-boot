# asura-monitor

Actuator + Micrometer 的正确暴露姿势：**dev 全开方便看，prod 只留监控系统真正要抓的那几个**。

## 1. 这个模块解决什么问题

Actuator 最容易被复制粘贴错的一行配置是：

```yaml
management.endpoints.web.exposure.include: "*"
```

本地调试很方便，跟着示例代码进生产就是事故。这个模块把两套配置并排放，让差别一眼可见：

| | `dev` | `prod` |
| --- | --- | --- |
| 暴露端点 | 13 个（实测） | 4 个：`health` `info` `metrics` `prometheus` |
| `/actuator/env` | 200，值可见 | 404 |
| `/actuator/beans` `/conditions` `/configprops` `/threaddump` `/mappings` | 200 | 404 |
| `/actuator/health` | 带 `components` 详情 | 只有 `{"status":"UP"}` |

## 2. 运行

```bash
mvn -pl asura-monitor -am clean package -DskipTests=true

# 什么都不带 = prod（收紧）：只开 health/info/metrics/prometheus
java -jar asura-monitor/target/asura-monitor-1.6.10-SNAPSHOT.jar

# 本地要把端点全打开，显式指定
java -jar asura-monitor/target/asura-monitor-1.6.10-SNAPSHOT.jar --spring.profiles.active=dev
```

端口 8156。**默认 profile 是 `prod`**：漏配环境变量时只会少看几个端点，而不是把 `env`/`beans`/`threaddump` 一起交出去。

## 3. 接口与端点

业务接口（用来产生指标）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/company/{id}` | 返回公司信息，`asura.monitor.query{type="company"}` +1，`asura.monitor.query.duration{type="company"}` 记耗时 |
| `GET` | `/api/user/{id}` | 返回用户信息（**没有密码字段**），`type="user"` +1，耗时单独一个 timer |

监控端点：

| 端点 | dev | prod | 说明 |
| --- | --- | --- | --- |
| `/actuator/health` | ✅ 带详情 | ✅ 只有状态 | 含自定义 `demo` 组件 |
| `/actuator/info` | ✅ | ✅ | 自定义 `InfoContributor` 填的内容 |
| `/actuator/metrics` | ✅ | ✅ | Micrometer 指标 |
| `/actuator/prometheus` | ✅ | ✅ | Prometheus 抓取格式 |
| `/actuator/env` | ✅ | ❌ | 环境变量与配置来源 |
| `/actuator/beans` `/conditions` `/mappings` `/threaddump` `/configprops` `/loggers` `/scheduledtasks` `/sbom` | ✅ | ❌ | 内部结构 |

```bash
curl "http://localhost:8156/api/company/1"
curl http://localhost:8156/actuator/health
# {"components":{"demo":{"details":{"module":"asura-monitor","uptime":"15s"},"status":"UP"},...},"status":"UP"}

curl http://localhost:8156/actuator/info
# {"module":{"purpose":"actuator + prometheus 示例","name":"asura-monitor","activeProfiles":["dev"]}}

curl -s http://localhost:8156/actuator/prometheus | grep asura_monitor
# asura_monitor_query_total{type="company"} 1.0
# asura_monitor_query_duration_seconds_bucket{type="company",le="0.001"} 1
# asura_monitor_query_duration_seconds_count{type="company"} 1
```

## 4. 类与约定

| 类 | 职责 |
| --- | --- |
| `AsuraMonitorApplication` | 唯一启动类（原来有两个） |
| `controller/DemoController` | 两个查询接口，注册并自增 Counter/Timer |
| `health/DemoHealthIndicator` | 自定义健康检查 → `/actuator/health` 的 `demo` 组件 |
| `info/MonitorInfoContributor` | 自定义 `/actuator/info` 内容 |
| `dto/CompanyInfoDTO`、`dto/UserInfoDTO` | record，无密码字段 |

约定：

- **一个模块一个启动类**。两个 `@SpringBootApplication` 只有一个能被 `mainClass` 指定，另一个必然是死代码；
- **端点暴露按 profile 分**，不要靠"记得上线前改一下"；
- **`show-details` 生产给 `when-authorized`**，不要 `always`；
- **示例接口不返回密码**。

## 5. 关键实现说明

**`HealthIndicator` 在 Boot 4 换了包。** 是 `org.springframework.boot.health.contributor.HealthIndicator`，不是 `org.springframework.boot.actuate.health.HealthIndicator`（Boot 3 的位置）。`InfoContributor` 没变，仍在 `org.springframework.boot.actuate.info`。写自定义健康检查时 import 错会编译不过，这点比运行时错误友好。

**组件名 = 类名去掉 `HealthIndicator` 后缀。** `DemoHealthIndicator` → `demo`，出现在 `health.components.demo`。

**`show-details: when-authorized` 在没有配 Security 时的表现**：未认证调用者拿不到 `components`，只有 `{"status":"UP"}`。这正是想要的——磁盘路径、容量、证书链不外露。

**`env` / `configprops` 的 `show-values`。** Boot 3.3 起，`/actuator/env` 默认不显示值（返回 `******`）。要本地方便看，得显式 `management.endpoint.env.show-values: always`；生产必须是 `never`。注意即使 `never`，**属性名照样全暴露**——看到 `spring.datasource.password` 这个 key 存在本身就是信息。
反过来说，prod 里根本没暴露 `env`，所以那边不写 `show-values`：写了也不起作用，只会让人误判"生产是被它保护住的"。

**`/actuator/info` 默认是空的。** 不是坏了，需要 `InfoContributor` 或 `management.info.env.enabled=true` + `info.*` 属性。

**耗时指标带 `type` 标签，两个接口各一个 timer。** 整改前只有一个 `asura.monitor.query.duration`，company 和 user 混在一个 meter 里——`_count` 是 3，但说得出哪次是哪个接口吗？P99 是两者的叠加，慢的到底是谁查不出来。计数器本来就分了 `type`，耗时却没分，这是同一个模块里两套口径。

**耗时 timer 发布直方图。** 没有 `publishPercentileHistogram()` 时，Prometheus 里只有 `_count` / `_sum` / `_max`，能算的只有平均值和最大值——平均值会把长尾抹平，而"偶发 800ms"恰恰是排查时最该看到的。开了之后多出 `_bucket{le=...}`，`histogram_quantile(0.95, ...)` 才有意义。

**`/actuator/info` 里的 profile 要取运行时真值。** 整改前写的是 `"profiles": "dev（全暴露）/ prod（只暴露需要的）"`——一句说明文字，不管这台机器实际跑哪个 profile 都长这样。排障第一件事就是确认"现在跑的是哪套配置"，写死的字符串答不了这个问题。现在注入 `Environment`，输出 `"activeProfiles": ["prod"]`。

## 6. 配置项

| 配置 | dev | prod | 说明 |
| --- | --- | --- | --- |
| `server.port` | 8156 | 8156 | HTTP 端口 |
| `spring.profiles.default` | `prod` | `prod` | 不指定 profile 时生效的那套是 prod；dev 必须显式 `--spring.profiles.active=dev` |
| `management.endpoints.web.exposure.include` | `*` | `health,info,metrics,prometheus` | 暴露范围 |
| `management.endpoint.health.show-details` | `always` | `when-authorized` | 健康详情 |
| `management.endpoint.env.show-values` | `always` | 不配置 | prod 的 `exposure` 里没有 `env`，写了也没用，见下面说明 |
| `management.endpoint.configprops.show-values` | `always` | 不配置 | 同上 |

## 7. 测试

```bash
mvn -pl asura-monitor -am test                      # 17 条单测
mvn -pl asura-monitor -am verify -Pintegration      # + 13 条集成
```

单测（不起容器、不起 Tomcat）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `DemoControllerTest` | 5 | 两个接口的返回值；`asura.monitor.query` 按 `type` 分开计数；耗时也按 `type` 分开；`PrometheusMeterRegistry` 抓取文本里有 `_bucket`；meter 总数 4 个 |
| `DemoHealthIndicatorTest` | 3 | 状态 `UP`、`module` 详情；`uptime` 是「秒 + s」而不是 Unix 时间戳；跨秒调用单调不减 |
| `MonitorInfoContributorTest` | 3 | `module` 详情是**嵌套 Map**（不是拼好的字符串），字段可逐项读；`activeProfiles` 来自 `Environment`；与别的 detail 共存 |
| `MonitorRecordsTest` | 2 | `UserInfoDTO` 的 record 组件集合就是 `recordId`/`username`（用反射钉住，防止密码字段回来） |
| `AsuraMonitorApplicationTest` | 4 | 三个自定义组件各一个、`MeterRegistry` 由 Actuator 提供、`@SpringBootApplication` 存在、`main` 委托 `SpringApplication.run` |

集成（三个上下文：dev、prod、**一个 profile 都不指定**）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `DefaultProfileIT` | 3 | 不传任何 profile 时生效的是 `prod`（`activeProfiles` 为空、`defaultProfiles` 是 `prod`）；内部结构端点 404；`health`/`prometheus` 仍 200 且 `health` 不含 `components` |
| `ProdExposureIT` | 3 | prod 下 `env`/`configprops`/`beans`/`threaddump`/`mappings` 全 404；`health`/`info`/`metrics`/`prometheus` 仍 200；`health` 不含 `components`/`diskSpace`/`path` |
| `DemoEndpointsIT` | 7 | dev 下内部端点可达；自定义 `demo` 健康组件；`/actuator/info` 非空且 `activeProfiles` 是 `dev`；业务调用让 Counter +1；Prometheus 文本里按 `type` 分桶且有 `_bucket`；用户接口无 `password` |

单测用 `SimpleMeterRegistry` 而不是 mock `MeterRegistry`：mock 只能验"increment 被调过"，
验不了 tag 拼错——`type=company` 写成 `type=Company` 之后 Prometheus 查询会全部落空，而单测照样绿。

两个 IT 用不同 `spring.profiles.active` 起两个上下文——`@SpringBootTest(properties = ...)` 是改 profile 的最短路径。

## 8. 踩过的坑

1. **`include: "*"` 一次暴露 13 个端点。** 实测 `beans` `conditions` `configprops` `env` `mappings` `threaddump` `scheduledtasks` `sbom` 全在。`beans` 能推断框架版本，`threaddump` 能看到业务类名和方法名，`configprops` 能列出所有配置 key。
2. **`show-details: always` 把服务器细节给出去了。** 实测 `/actuator/health` 返回 `diskSpace.details.path = /Users/rock/IdeaProjects/jxf-boot/asura-monitor/.`、`total/free` 字节数、SSL 证书链。匿名可访问。
3. **一个模块两个 `@SpringBootApplication`。** `org.asura.actuator` 与 `org.asura.prometheus` 各一个，`mainClass` 只指前者。后者既不是入口，也没被任何 `@ComponentScan` 覆盖，`org.asura.prometheus` 整个包是死代码。
4. **示例接口返回明文密码。** `/userInfo/selectUserInfo` → `{"password":"123456",...}`。一个讲"怎么把系统暴露出去"的模块，反过来教人把密码暴露出去。
5. **`logging.pattern.console` 又抄了带 `%4line` 的 Boot 2 模板。** 同一个复制粘贴问题在本仓库出现四次（configuration-processor、logstash、log、monitor）。
6. **三个不同名字的 `spring.application.name`。** `spring-boot-monitor`（根）、`asura-actuator`（actuator profile）、`spring-boot-prometheus`（prometheus profile），Prometheus 里按应用过滤会漏。
7. **端口 8080 / 8091 / 8081 / 8082 全部与既有模块冲突。** 现在统一 8156。
8. **指标分了 tag，耗时没分。** 计数器有 `type=company` / `type=user`，耗时只有一个 timer——`_count` 是两者之和，P99 是叠加值。同一份数据里两套口径，比都没分更难查。
9. **只发布 `_count`/`_sum` 等于只能看平均值。** Micrometer 的 `Timer` 默认不产直方图，Prometheus 里算不出 P95/P99；要 `publishPercentileHistogram()`。`SimpleMeterRegistry` 也不产 bucket（它只记 count/total/max），验这件事必须换成 `PrometheusMeterRegistry` 看 `scrape()` 文本。
10. **`show-values: never` 写在没暴露的端点上，是自我安慰。** prod 的 `exposure` 里没有 `env`/`configprops`，那两个 `endpoint.env.show-values: never` 一行作用都没有，却让人误以为"生产是靠它脱敏的"。真正起作用的是"端点根本不存在"，取决于 `exposure`。
11. **`DemoHealthIndicator` 里用 `Instant.EPOCH` 算 uptime**，减出来的是 Unix 时间戳（`1796894886s`），不是运行时长。已改成记录启动时间。

12. **默认 profile 指向"全开"那套，等于给自己留了个事故入口。** 原来 `spring.profiles.active: ${PROFILE:dev}`：漏配环境变量的机器直接落进 `include: "*"` + `show-values: always`，正是这个模块开头警告的那件事。现在用 `spring.profiles.default: prod`，没有 `active` 时落进收紧的那套，`DefaultProfileIT` 钉住这个行为（不传 profile → `env` 404、`health` 只有 `{"status":"UP"}`）。
