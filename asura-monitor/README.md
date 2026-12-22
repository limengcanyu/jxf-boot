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
| 暴露端点 | 20 个（实测） | 7 个：`health` `info` `metrics` `prometheus` |
| `/actuator/env` | 200，值可见 | 404 |
| `/actuator/beans` `/conditions` `/configprops` `/threaddump` `/mappings` | 200 | 404 |
| `/actuator/health` | 带 `components` 详情 | 只有 `{"status":"UP"}` |

## 2. 运行

```bash
mvn -pl asura-monitor -am clean package -DskipTests=true

# 默认 dev
java -jar asura-monitor/target/asura-monitor-1.6.0-SNAPSHOT.jar

# 生产配置
java -jar asura-monitor/target/asura-monitor-1.6.0-SNAPSHOT.jar --spring.profiles.active=prod
```

端口 8156。也可以 `PROFILE=prod java -jar ...`。

## 3. 接口与端点

业务接口（用来产生指标）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/company/{id}` | 返回公司信息，`asura.monitor.query{type="company"}` +1 |
| `GET` | `/api/user/{id}` | 返回用户信息（**没有密码字段**），`type="user"` +1 |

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
# {"module":{"purpose":"actuator + prometheus 示例","name":"asura-monitor","profiles":"..."}}

curl -s http://localhost:8156/actuator/prometheus | grep asura_monitor
# asura_monitor_query_total{type="company"} 1.0
# asura_monitor_query_duration_seconds_count 1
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

**`/actuator/info` 默认是空的。** 不是坏了，需要 `InfoContributor` 或 `management.info.env.enabled=true` + `info.*` 属性。

## 6. 配置项

| 配置 | dev | prod | 说明 |
| --- | --- | --- | --- |
| `server.port` | 8156 | 8156 | HTTP 端口 |
| `spring.profiles.active` | `dev` | `prod` | 也可 `PROFILE=prod` 覆盖 |
| `management.endpoints.web.exposure.include` | `*` | `health,info,metrics,prometheus` | 暴露范围 |
| `management.endpoint.health.show-details` | `always` | `when-authorized` | 健康详情 |
| `management.endpoint.env.show-values` | `always` | `never` | env 值可见性 |
| `management.endpoint.configprops.show-values` | `always` | `never` | 同上 |

## 7. 测试

```bash
mvn -pl asura-monitor -am test                      # 15 条单测
mvn -pl asura-monitor -am verify -Pintegration      # + 8 条集成
```

单测（不起容器、不起 Tomcat）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `DemoControllerTest` | 4 | 两个接口的返回值；`asura.monitor.query` 按 `type` 分开计数；计时器每次调用都记；meter 总数 3 个 |
| `DemoHealthIndicatorTest` | 3 | 状态 `UP`、`module` 详情；`uptime` 是「秒 + s」而不是 Unix 时间戳；跨秒调用单调不减 |
| `MonitorInfoContributorTest` | 2 | `module` 详情是**嵌套 Map**（不是拼好的字符串），字段可逐项读；与别的 detail 共存 |
| `MonitorRecordsTest` | 2 | `UserInfoDTO` 的 record 组件集合就是 `recordId`/`username`（用反射钉住，防止密码字段回来） |
| `AsuraMonitorApplicationTest` | 4 | 三个自定义组件各一个、`MeterRegistry` 由 Actuator 提供、`@SpringBootApplication` 存在、`main` 委托 `SpringApplication.run` |

集成（两个 profile 起两个上下文）：

| 测试 | 条数 | 测什么 |
| --- | --- | --- |
| `ProdExposureIT` | 3 | prod 下 `env`/`configprops`/`beans`/`threaddump`/`mappings` 全 404；`health`/`info`/`metrics`/`prometheus` 仍 200；`health` 不含 `components`/`diskSpace`/`path` |
| `DemoEndpointsIT` | 5 | dev 下内部端点可达；自定义 `demo` 健康组件；`/actuator/info` 非空；业务调用让 Counter +1；用户接口无 `password` |

单测用 `SimpleMeterRegistry` 而不是 mock `MeterRegistry`：mock 只能验"increment 被调过"，
验不了 tag 拼错——`type=company` 写成 `type=Company` 之后 Prometheus 查询会全部落空，而单测照样绿。

两个 IT 用不同 `spring.profiles.active` 起两个上下文——`@SpringBootTest(properties = ...)` 是改 profile 的最短路径。

## 8. 踩过的坑

1. **`include: "*"` 一次暴露 20 个端点。** 实测 `beans` `conditions` `configprops` `env` `mappings` `threaddump` `scheduledtasks` `sbom` 全在。`beans` 能推断框架版本，`threaddump` 能看到业务类名和方法名，`configprops` 能列出所有配置 key。
2. **`show-details: always` 把服务器细节给出去了。** 实测 `/actuator/health` 返回 `diskSpace.details.path = /Users/rock/IdeaProjects/jxf-boot/asura-monitor/.`、`total/free` 字节数、SSL 证书链。匿名可访问。
3. **一个模块两个 `@SpringBootApplication`。** `org.asura.actuator` 与 `org.asura.prometheus` 各一个，`mainClass` 只指前者。后者既不是入口，也没被任何 `@ComponentScan` 覆盖，`org.asura.prometheus` 整个包是死代码。
4. **示例接口返回明文密码。** `/userInfo/selectUserInfo` → `{"password":"123456",...}`。一个讲"怎么把系统暴露出去"的模块，反过来教人把密码暴露出去。
5. **`logging.pattern.console` 又抄了带 `%4line` 的 Boot 2 模板。** 同一个复制粘贴问题在本仓库出现四次（configuration-processor、logstash、log、monitor）。
6. **三个不同名字的 `spring.application.name`。** `spring-boot-monitor`（根）、`asura-actuator`（actuator profile）、`spring-boot-prometheus`（prometheus profile），Prometheus 里按应用过滤会漏。
7. **端口 8080 / 8091 / 8081 / 8082 全部与既有模块冲突。** 现在统一 8156。
8. **`DemoHealthIndicator` 里用 `Instant.EPOCH` 算 uptime**，减出来的是 Unix 时间戳（`1796894886s`），不是运行时长。已改成记录启动时间。