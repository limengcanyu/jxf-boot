# asura-bom

全仓第三方依赖的版本总闸。`packaging=pom`，只有 `dependencyManagement`，没有一行代码。

## 1. 这个模块解决什么问题

75 个模块要用到几十个第三方库。如果各模块自己写 `<version>`，同一个库很快会漂出三四个版本，
排查问题时连"到底跑的是哪个版本"都说不清。这里把版本集中声明一次，子模块引用时不写版本号。

## 2. 怎么用

子模块的 `pom.xml` 里引一次（`asura-boot` 根 pom 已经引好，一般不用再动）：

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.asura.bom</groupId>
            <artifactId>asura-bom</artifactId>
            <version>${project.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

`asura-bom` 的坐标是 `org.asura.bom:asura-bom`，**groupId 与仓库根 pom（`io.github.jiangxingfeng:asura-boot`）不同**，
这是历史遗留；`version` 用 `${project.version}` 跟随根 pom，别写死。

之后子模块里写依赖就不用带版本：

```xml
<dependency>
    <groupId>org.redisson</groupId>
    <artifactId>redisson-spring-boot-starter</artifactId>
</dependency>
```

版本冲突排查用 `mvn dependency:tree -Dincludes=<groupId>:<artifactId>`；想确认某个库最终用的版本，
`mvn help:effective-pom -pl <module>` 比翻 pom 快。

## 3. 收录了什么

按 pom 里的分组，主要是：

| 分组 | 内容 |
| --- | --- |
| 平台 BOM | Spring Cloud 2026.0.0、Spring Cloud Alibaba 2025.1.0.0、Spring Modulith 2.2.0、Spring AI 2.1.1、Spring AI Alibaba 2.1.0.1、Testcontainers 2.0.5、springdoc 3.3.0、Spring Statemachine 4.0.2、Spring Boot Admin 4.2.0 |
| 数据访问 | MySQL 驱动、H2、Druid、MyBatis-Plus 3.5.19 全家桶、dynamic-datasource 4.6.0、ShardingSphere 5.5.3、p6spy、jedis 8.1.0、redisson 4.9.0 |
| 流程引擎 | Camunda 7.24.0（含 `camunda-bpm-assert`，社区版最后一个 Central 发行版）、Flowable 8.0.0 |
| Excel | EasyExcel 4.0.3、FastExcel 1.3.0、POI 6.0.1 |
| JWT | jjwt 0.13.0 三件套、auth0 java-jwt 4.6.2 + jwks-rsa |
| 工具 | Guava、Hutool、commons-lang3/pool2/collections4/text/compress/io/codec、fastjson2、Gson、Jsoup、Caffeine、Disruptor |
| 其它 | Netty 4.2.22、LiteFlow 2.16.3.1、Arthas 4.3.6、Temporal 1.42.0、RocketMQ 5.5.1、Elasticsearch Java 9.5.7、Kubernetes client 28.0.0、SkyWalking 9.8.0 |

## 4. 维护约定

- **升级依赖只改这里一处**，改完跑全仓 `mvn -B -fae -Dmaven.test.failure.ignore=true test`。
- 只放 `dependencyManagement`，不要在 BOM 里加 `<dependencies>`——否则所有模块都会被强行拖上这个库。
- Spring Boot 自身管的依赖（`spring-boot-dependencies`）不重复声明，父 pom 已经 import 了；这里只管 Boot 没管的第三方。

## 5. 踩过的坑

1. **ShardingSphere 5.5.3 不是一个 jar 能跑起来的**。`shardingsphere-jdbc` 只有 driver 和 infra，
   分片规则、单机模式、内存元数据仓库、权限、MySQL 方言 parser、读写分离、广播表、单表、加密
   各是一个独立构件。缺哪个，启动或执行 SQL 时报 `SPI-00001`，而错误信息只说"找不到实现"，
   不说缺哪个包。清单见 pom 里 `shardingsphere-*` 那一段的注释。
2. **`temporal-sdk` 与 `temporal-testing` 版本必须严格一致**。`TestWorkflowEnvironment` 是进程内
   测试服务端，两边协议版本对不上会在测试启动时就炸，不是运行期才发现。
3. **Camunda 的 starter 有两个坐标**：`camunda-bpm-spring-boot-starter`（引擎）与
   `-webapp`（自带管理界面）。只要引擎就别引 webapp，那会把一堆前端资源打进 jar。
4. **MyBatis-Plus 在 Boot 4 下的 starter 坐标是 `mybatis-plus-spring-boot4-starter`**，
   不是 `spring-boot3-starter`。Boot 3 的坐标还在，但自动配置不生效——这个坑吃过一次。
5. **`error_prone_core`、`spotbugs` 这类只在构建期用的库也放在 BOM 里**，`scope` 由引用方决定。
   BOM 里写成 `compile` 只为统一版本，不代表每个模块都会真的把它打进产物。