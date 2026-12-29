# asura-deploy

把同一个 Spring Boot 应用打成容器镜像，并生成 Kubernetes 清单。两条路：Jib 和 Eclipse JKube。

## 1. 这个模块解决什么问题

"Spring Boot 应用怎么上容器"有两种主流做法：

- **Jib**（Google）：不需要 Dockerfile，也不需要本机装 Docker，直接产出镜像 tar 或推到 registry。
  它把 jar 拆成"依赖层 / 资源层 / 应用层"，改一行代码只推最上面那一层。
- **Eclipse JKube**（Red Hat，原 Fabric8）：除了打镜像，还能从 pom 直接生成 Deployment、
  Service 这些 K8s 清单，`kubectl apply` 就能跑。

早期这个模块里有两个包 `org.asura.jib` 和 `org.asura.jkube`，各自一个启动类、
一个内容一模一样的 `HelloController`。但两条路的差别只在构建插件，应用代码一个字都不该不同，
所以合并成 `org.asura.deploy` 一份，两套插件都指向它。

**这个模块被改动最多的地方不是代码，是 pom。** 三个构建插件（spring-boot、jib、jkube）
写在同一个 pom 里，任何一个配置写错都只在执行时才报，而且报的错跟真正的原因隔得很远。
第 8 节记了四处。

## 2. 运行

**本地跑：**

```bash
mvn -B -pl asura-deploy -am -DskipTests=true clean package
java -jar asura-deploy/target/asura-deploy-1.6.10-SNAPSHOT.jar
curl http://localhost:8160/hello
# {"env":"dev","at":"2026-12-10T18:02:37.591294+08:00"}
```

**用 Jib 打镜像：**

```bash
# 默认 jib.skip=true，常规构建不会碰镜像
mvn -B -pl asura-deploy -Djib.skip=false compile
# 产物：target/asura-deploy.tar（约 136M，含 JRE 基础镜像层）

docker load -i asura-deploy/target/asura-deploy.tar
docker run --rm -p 8161:8160 -e PROFILE=prd -e TZ=Asia/Shanghai asura/asura-deploy:1.0.0
curl http://localhost:8161/hello
# {"env":"prd","at":"2026-12-10T18:15:59.794721682+08:00"}
```

拉不到 `registry-1.docker.io` 时（本机就是这样），让 Jib 用本地已有的基础镜像：

```bash
mvn -B -pl asura-deploy -Djib.skip=false \
    -Djib.base.image=docker://eclipse-temurin:25.0.3_9-jre-jammy compile
```

**用 JKube 生成 K8s 清单**（不需要 Docker，也不构建镜像）：

```bash
mvn -B -pl asura-deploy k8s:resource
# 产物：target/classes/META-INF/jkube/kubernetes.yml
#       target/classes/META-INF/jkube/kubernetes/asura-deploy-{deployment,service}.yml
kubectl apply -f asura-deploy/target/classes/META-INF/jkube/kubernetes.yml
```

## 3. 产物与接口

应用只有一个接口：

| 路径 | 说明 |
| --- | --- |
| `GET /hello` | 返回 `{"env":"...","at":"..."}`，`env` 来自 `env.current`，用来验证 profile 生效 |

Jib 产物：

| 文件 | 说明 |
| --- | --- |
| `target/asura-deploy.tar` | 镜像 tar，`docker load` 直接用 |
| `target/asura-deploy.digest` | 镜像 digest |
| `target/asura-deploy.id` | 镜像 ID |
| `target/asura-deploy.json` | 镜像配置 JSON |

JKube 产物（实测）：

```yaml
kind: Deployment
metadata: {name: asura-deploy}
spec:
  template:
    spec:
      containers:
      - image: asura/asura-deploy:1.0.0
        name: asura-deploy
        env:
        - {name: PROFILE, value: prd}
        - {name: SERVER_PORT, value: "8160"}
        - {name: TZ, value: Asia/Shanghai}
---
kind: Service
metadata: {name: asura-deploy}
spec:
  type: ClusterIP
  ports: [{port: 8160, targetPort: 8160, protocol: TCP}]
```

## 4. 类与约定

```
org.asura.deploy
├── AsuraDeployApplication       唯一入口，spring-boot / jib / jkube 三个插件都指向它
└── controller/HelloController   回显 env.current，用来证明 profile 进了容器
```

## 5. 关键实现说明

**为什么 `finalName` 是 `asura-deploy-${project.version}`。** JKube 的 `entryPoint` 写的是
`java -jar maven/asura-deploy-${project.version}.jar`——镜像里的 jar 路径是按 `finalName`
拼的。改了 `finalName` 忘了改 entryPoint，镜像能构建成功，但 `docker run` 起来立刻
`Unable to access jarfile`。

**为什么 `env.current` 要回显出来。** 原来 `application-dev.properties` /
`application-prd.properties` 各写一行 `env.current=dev|prd`，但没有任何代码读它，
profile 配没配对从外部完全看不出来。现在 `HelloController` 把它读进来返回，
`-e PROFILE=prd` 一行就能验证整条链路（镜像里的 jar 有没有读到容器环境变量）。

**为什么 `<resources>` 里要显式写 Service。** JKube 只在能推断出端口时才自动生成 Service，
而端口写在 `application.properties` 里，插件看不到。不写的结果是只产出 Deployment——
Pod 起着，集群内外都访问不到，排查时会误以为是网络策略问题。

**两条路的环境变量必须一样。** Jib 那条路是 `docker run -e PROFILE=prd -e TZ=Asia/Shanghai`，
K8s 那条路的环境变量来自 pom 里的 `<resources><env>`。这两份清单没人保证同步：
`TZ` 一度只写在 README 的 `docker run` 命令里，pom 里没有，于是同一个镜像本地跑是 `+08:00`、
上 K8s 变 `Z`，看日志时容易误判成时钟错了。现在 `<env>` 里补上了 `TZ`，
`DeployConfigConsistencyTest` 会断言它存在。

**为什么根 POM 里补了 `<scm>`。** 不写的话它从 `spring-boot-starter-parent` 继承，
JKube 把它拼成 `https://github.com/spring-projects/spring-boot/asura-boot/asura-deploy`
写进 Deployment 的注解里，一个不存在的仓库地址。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `SERVER_PORT` | `8160` | 服务端口 |
| `PROFILE` | `dev` | Spring profile，决定 `env.current` 是 `dev` 还是 `prd` |
| `TZ` | 容器默认 UTC | 不加时区，返回的时间是 `...Z`；设 `Asia/Shanghai` 才是本地时间。Jib 走 `docker run -e`，K8s 走 pom 的 `<env>`，两处都写了 |
| `jib.skip` | `true` | 改成 `false` 才在 `compile` 阶段产出镜像 |
| `jib.base.image` | `eclipse-temurin:25.0.3_9-jre-jammy` | 基础镜像，可换 `docker://...` 走本地缓存 |

## 7. 测试

```bash
mvn -pl asura-deploy -am test                 # 12 条单元
mvn -pl asura-deploy -am verify -Pintegration # + DeployProfilesIT(4)
```

- `HelloControllerTest`（3，纯单元）：`env` 原样回显且时间戳带 offset；`env.current` 缺失时给
  `unknown` 而不是启动失败；属性源里有值时读到的就是那个值。后两条用
  `AnnotationConfigApplicationContext` + `PropertySourcesPlaceholderConfigurer` 手搓一个只有两个 bean
  的上下文，200 毫秒跑完，不必起 Boot。
- `DeployConfigConsistencyTest`（6，纯单元）：**端口、profile、jar 名在四个地方各写了一遍**，
  这六条把它们钉在一起（详见下方"为什么测的是文件而不是代码"）。
- `DeployProfilesIT`（4，集成）：在同一个测试里用 `SpringApplicationBuilder` 起独立上下文，
  断言 `/hello` 回显的 `env` 与传入的 profile 对应。前两条走 `--spring.profiles.active=dev|prd`；
  后两条走 **`PROFILE` 环境变量**（`System.setProperty` 模拟），一条验它真能切到 `prd`，
  一条验传了不存在的名字时应用照起、`env` 回落 `unknown`。
  不用 `@SpringBootTest` + `@ActiveProfiles` 是因为一个类只能配一个 profile，跑两套要两个类。

  **为什么环境变量那两条是必需的。** 容器里注入的是 `-e PROFILE=prd`，它要先经过
  `application.properties` 里的 `${PROFILE:dev}` 才变成 active profile；而命令行参数那条路
  直接就是 `spring.profiles.active`，**绕开了占位符**。只测命令行的话，把占位符键名拼错
  （`${PROFILE_X:dev}`）所有测试依然全绿，容器里却永远停在 `dev`——实测过：
  改坏占位符后只有 `profileEnvironmentVariableIsHonoured` 会红（`expected "prd" but was "dev"`）。

**为什么测的是文件而不是代码。** 这个模块的应用代码只有 8 行可执行语句（一个 `main` 委托、一个
getter、一个 record），覆盖率天生就能到 100%，真正会出事的地方全在配置里：`server.port` 的默认值、
JKube 注入的 `SERVER_PORT`、Service 的 `port`/`targetPort`、`<finalName>` 与 `entryPoint` 里那段
`maven/asura-deploy-${project.version}.jar`。这四处没有编译期约束，不一致时**都不会构建失败**——
镜像照打、Pod 照起，然后 Service 指向一个没人监听的端口，或者 `java -jar` 直接 `Unable to access jarfile`。
`DeployConfigConsistencyTest` 直接读 `src/main/resources/*.properties` 和 `pom.xml`（DOM，
关掉 namespaceAware 按标签名找），改一处漏一处，`mvn test` 就红。

**镜像和清单本身不在测试里构建。** 它们依赖 Docker daemon 和 registry，CI 上不一定有；
README 第 2 节给了完整命令，实测输出贴在第 3 节。

## 8. 踩过的坑

**Jib 拉不到基础镜像。** 报 `I/O error for image [registry-1.docker.io/library/eclipse-temurin]:
java.net.NoRouteToHostException`。本机 Docker 配了阿里云 mirror，但 Jib 不走 daemon 的
mirror 配置，它自己直连 registry。解法是 `-Djib.base.image=docker://...` 前缀，
让 Jib 从本地 Docker 已有的镜像构建。

**JKube 的 `ResourceConfig` 里没有 `name`。** 原来写的是
`<resources><controllerName>...</controllerName><name>${project.artifactId}</name></resources>`，
`k8s:resource` 一执行就报 `Cannot find 'name' in class ... ResourceConfig`。
也就是说这个模块号称演示"生成 K8s 清单"，那条命令从来没跑通过。删掉就行——
资源名默认取 `controllerName`。

**`ServiceConfig` 也没有 `port`。** 想加 Service 时第一反应是写
`<service><port>8160</port></service>`，报 `Cannot find 'port' in class ... ServiceConfig`。
正确写法是 `<ports><port><port>8160</port><targetPort>8160</targetPort></port></ports>`。

**只生成了 Deployment，没有 Service。** 见第 5 节。JKube 没有报错也没有警告，
`k8s:resource` 显示 BUILD SUCCESS，事后不 `cat` 一下清单根本发现不了。

**K8s 那条路的 `TZ` 漏了。** 见第 5 节：`docker run` 里写了 `-e TZ=Asia/Shanghai`，pom 的 `<env>` 里没有，
同一个镜像两条路的时间戳不一致。清单里补上即可，`k8s:resource` 之后 `grep TZ kubernetes.yml` 能确认。

**容器里时间是 UTC。** 镜像默认时区是 UTC，`OffsetDateTime` 返回 `...T10:09:32Z`，
本地看是 18:09，容易误判成"时钟错了"。加 `-e TZ=Asia/Shanghai` 即可，
JKube 清单里也可以这样配。