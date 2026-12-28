# 测试 JVM 的参数到底归谁管

这篇只回答一个问题：测试跑起来时 JVM 的那些参数（堆大小、`-D`、`-javaagent`）是谁塞进去的、写在哪才会生效、
为什么有些写法"看起来设了其实没设"。结论以本仓库实测为准，涉及的文件路径可直接核对。

## 1. 四个角色，归属不同

| 东西 | 归谁 | 查哪份资料 |
| :--- | :--- | :--- |
| `-Xmx2g` 这类开关 | **JVM / OpenJDK** 标准启动参数 | `java -X`、JVM 启动参数文档。与 Maven、Spring、JaCoCo 都无关 |
| `argLine` 这个参数名 | **maven-surefire-plugin / maven-failsafe-plugin** | Surefire / Failsafe 的 `argLine` 参数页：user property `argLine`，默认值 `${argLine}` |
| `<properties>` 里的 `<argLine>` | **Maven 核心**的属性机制 | Maven POM 参考。属性本身没有语义，只决定"谁能读到它" |
| `propertyName=argLine` | **JaCoCo** 的 `prepare-agent` 参数 | JaCoCo `prepare-agent` 文档。它只负责把 agent 串写进这个属性 |

一句话：JVM 认 `-Xmx`，Surefire 认 `argLine`，Maven 认属性名，JaCoCo 借同一个属性名往里写 agent。
本仓库把堆上限统一放在根 POM 的属性里：

```xml
<properties>
  <argLine>-Xmx2g</argLine>
</properties>
```

## 2. 生效链（三步）

1. 根 POM 的属性区定义 `argLine`；
2. Surefire / Failsafe 的参数 `argLine` 默认值就是 `${argLine}`，于是它拿到了值（单测与 IT 共用一处配置）；
3. 插件 fork 出测试 JVM 时，把这个值拼进 `java` 命令行。

实测抓到的进程命令（`mvn -X` 的 DEBUG 输出，`asura-completablefuture`）：

```
Forking command line: /bin/sh -c cd '.../asura-completablefuture' && '.../bin/java' '-Xmx2g' '-jar' '.../surefirebooter-....jar' ...
```

注意 `-Xmx2g` 在 `java` 之后、`-jar` 之前——参数位置错了会被当成程序参数，仓库根 README"踩坑"那节讲的就是这件事。

## 3. 与 JaCoCo 的关系：拼接，不是覆盖

`jacoco:prepare-agent` 读属性现值，把 agent 参数拼在前面再写回。开 `-Pcoverage` 时日志是：

```
argLine set to -javaagent:.../org.jacoco.agent-0.8.16-runtime.jar=destfile=.../jacoco.exec -Xmx2g
```

agent 在左、`-Xmx2g` 在右，两者共存。所以**不需要 `@{argLine}` 这种晚绑定写法**。

## 4. `${...}` 与 `@{...}` 什么时候非用不可

- `${argLine}`：Maven **建模型阶段**就解析。那时 JaCoCo 还没写值，解析结果是空串。
- `@{argLine}`：**执行期**才解析，能看到 JaCoCo 写入的值。

只有一种场景需要 `@{argLine}`：你在 Surefire 的 `<configuration>` 里**手写** `<argLine>` 时，必须写成
`<argLine>@{argLine} -Xmx2g</argLine>`，否则会把 `-javaagent` 覆盖掉、覆盖率静默变 0。本仓库不手写，所以不用。

## 5. 怎么覆盖、怎么自查

| 目的 | 做法 |
| :--- | :--- |
| 临时放大到 4G | `mvn ... test -DargLine="-Xmx4g"`（命令行 user property 覆盖 POM 属性；JaCoCo 仍会拼上 agent） |
| 看实际传了什么 | `mvn -X ... test 2>&1 \| grep "argLine ="` |
| 看解析后的有效 POM | `mvn help:effective-pom \| grep -A2 maven-surefire-plugin` |
| 在测试里自证 | 断言 `Runtime.getRuntime().maxMemory() / 1024 / 1024` 约 2048（临时用，别提交） |

边界：这个属性**只管 fork 出来的测试 JVM**，不管 Maven 自身；Maven 本体要内存设 `MAVEN_OPTS`，两码事。

## 6. 反例：写了但从不生效的那一行

`4.6.308` 之前，根 POM 里唯一提到堆的地方是：

```xml
<execution>
  <id>prepare-agent</id>
  <goals><goal>prepare-agent</goal></goals>
  <configuration>
    <argLine>@{argLine} -Xmx1g</argLine>   <!-- 静默忽略：jacoco:prepare-agent 没有 argLine 参数 -->
  </configuration>
</execution>
```

`jacoco:prepare-agent` 的参数只有 `propertyName`、`destFile`、`append`、`excludes`、`includes`、`sessionId` 这些，
`argLine` 不在其中，所以这段配置从头到尾没被读过——测试 JVM 一直吃 JVM 默认堆（物理内存的 1/4）。
教训：**参数要写在"认它的那个插件"名下**，写在别的插件里不会报错，只会静默失效。

## 7. 换构建工具的对照

| 构建工具 | 对应的东西 |
| :--- | :--- |
| Maven + Surefire/Failsafe | 属性 `argLine`（或插件参数 `argLine`） |
| Gradle | `test { maxHeapSize = "2g" }`、`jvmArgs("-Xmx2g")`；**没有 `argLine` 这个概念** |

所以这类知识写在"工具归属"这个层面才有迁移价值，写成"`argLine` 怎么用"换个构建工具就废了。