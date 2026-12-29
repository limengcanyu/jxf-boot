# asura-skywalking — 接入 SkyWalking 说明

SkyWalking 的 Java Agent 不走 Maven 依赖注入，它是 **JVM 启动参数**上的东西：`-javaagent` 指向一个 jar，agent 在类加载阶段改写字节码。所以这个项目能被正常 `mvn package` 打包，但**打包本身不含任何 agent**，跑起来是"未接入"状态。

本文件讲怎么把 agent 挂上去、以及挂上之后会遇到什么。

---

## 1. 准备 agent

agent 只分发在 Docker 镜像和 GitHub Release 里，Maven Central 上没有。

```bash
# 从官方镜像里取出 agent 目录（约 50MB）
docker create --name sw-agent apache/skywalking-java-agent:9.8.0-java21
docker cp sw-agent:/skywalking/agent ./skywalking-agent
docker rm sw-agent
```

macOS / Linux 都可以用这条路。生成目录里关键是 `skywalking-agent.jar` 和 `config/agent.config`。

---

## 2. 启动 SkyWalking 服务端（可选）

只想看"agent 挂没挂上"，跳过这步——应用侧 `/api/trace` 就能自检。

要看链路拓扑和 UI，需要 OAP + UI。用 Docker 起一套（10.x 用 BanyanDB 做存储，比 Elasticsearch 轻）：

```bash
docker network create skywalking

docker run -d --name banyandb --network skywalking \
  -p 17912:17912 -p 17913:17913 \
  apache/skywalking-banyandb:0.9.0

docker run -d --name oap --network skywalking \
  -p 11800:11800 -p 12800:12800 \
  -e SW_STORAGE=banyandb \
  -e SW_STORAGE_BANYANDB_TARGETS=banyandb:17912 \
  apache/skywalking-oap-server:10.1.0

docker run -d --name skywalking-ui --network skywalking \
  -p 8080:8080 \
  -e SW_OAP_ADDRESS=http://oap:12800 \
  apache/skywalking-ui:10.1.0

# UI: http://127.0.0.1:8080
```

> 本机 8080 若被占用，把最后一条的 `-p 8080:8080` 改成 `-p 18080:8080`。

---

## 3. 挂 agent 启动本项目

```bash
mvn -pl asura-skywalking -am -DskipTests=true clean package

java -javaagent:/path/to/skywalking-agent/skywalking-agent.jar \
     -Dskywalking.agent.service_name=asura-skywalking \
     -Dskywalking.collector.backend_service=127.0.0.1:11800 \
     -jar asura-skywalking/target/asura-skywalking-1.6.10-SNAPSHOT.jar
```

`skywalking.agent.service_name` 决定 UI 里显示的服务名；`collector.backend_service` 是 OAP 的 gRPC 端口（11800，不是 12800）。

不挂 agent 直接 `java -jar` 也能跑，此时所有埋点退化为 no-op —— 见 README 第 5 节。

---

## 4. 挂上之后先看这个

```bash
curl -s http://localhost:8175/api/trace
```

三种返回值，对应三种完全不同的问题方向：

| `tracing` | 含义 | 下一步 |
| --- | --- | --- |
| `AGENT_MISSING` | 没挂 agent | 检查 `-javaagent` 路径是否拼错 |
| `NOT_INSTRUMENTED` | agent 在，但这个请求没被埋点 | **检查 agent 版本有没有适配你的框架版本**（见下） |
| `TRACED` | 正常，`traceId` 是真实值 | 拿它去 UI 里搜 |

---

## 5. 已知问题：agent 9.8.0 不支持 Spring Framework 6/7

本机实测（Java 25 + agent 9.8.0 + Spring Boot 4.2 / Spring Framework 7）：

- agent 正常加载，`/api/trace` 返回 `NOT_INSTRUMENTED`，`traceId` 是 `Ignored_Trace`（被统一拦成 `N/A`）；
- `skywalking-agent/logs/skywalking-api.log` 里 37 条 `is not activated`，全是 Spring 插件：

```
WARN ... HandlerMethodInstrumentation is not activated.
     Witness class org.springframework.beans.annotation.AnnotationBeanUtils does not exist.
WARN ... InvocableHandlerInstrumentation is not activated.
     Witness class org.springframework.web.servlet.view.xslt.AbstractXsltView does not exist.
```

- `skywalking-agent/plugins/` 里 Spring MVC 插件最高只到 `apm-springmvc-annotation-5.x-plugin`，没有 6.x/7.x。

根因：SkyWalking 的插件靠"witness class 存在与否"判断要不要激活，而这些 witness class 在 Spring 6 就被移除了、Spring 7 更彻底。**这不是配置问题，改不了了，只能等 agent 出 6.x/7.x 插件。**

所以在这个仓库里，agent 只能做到"加载成功、不拖累应用"，做不到"自动埋点 HTTP 请求"。手写的 `@Trace` / `ActiveSpan` 同理——它们依赖 agent 的 toolkit activation 在方法上创建 span，但没有 entry span 就没有 trace 可挂。

---

## 6. Windows

上面所有命令在 Windows 的 Git Bash / WSL 里可以直接用。原生 CMD 的写法（路径用 `\`、`;` 分隔 classpath）参考 SkyWalking 官方文档，本仓库不再维护一份只在某台 Windows 机器上成立的路径。

原来这里的 `E:\dev-tools\apache-skywalking-apm-10.1.0\...` 之类硬编码路径已删除——它对别人没有参考价值。