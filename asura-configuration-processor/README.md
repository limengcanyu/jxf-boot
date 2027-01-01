# asura-configuration-processor

让自定义配置在 IDE 里有补全：`spring-boot-configuration-processor` 的最小可用示例。

## 1. 这个模块解决什么问题

写 `@ConfigurationProperties` 之后，配置文件里敲 `processor.` 什么提示都没有——因为 IDE 不是靠反射猜的，它读的是编译期生成的
`META-INF/spring-configuration-metadata.json`。这份 JSON 得靠 `spring-boot-configuration-processor` 生成，而它有两个很容易漏掉的点：

- 依赖要加，但**加了不一定生效**：本仓库父 POM 已经声明了 `annotationProcessorPaths`（只含 lombok）。一旦声明，Maven 就不再从 classpath 自动发现注解处理器，必须在 pom 里显式追加；
- 漏了不报错。编译成功、启动正常，只是 IDE 里什么都没有。

这个模块同时演示 `@ConfigurationProperties` 的两条规矩：不要在同一个字段上再写 `@Value`，不要给属性类打 `@Configuration`。

## 2. 运行前提

无外部依赖。

```bash
mvn -pl asura-configuration-processor -am clean package -DskipTests=true
java -jar asura-configuration-processor/target/asura-configuration-processor-1.6.11-SNAPSHOT.jar
```

端口 8152。验证元数据真的生成了：

```bash
cat asura-configuration-processor/target/classes/META-INF/spring-configuration-metadata.json
```

## 3. 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/` | 固定返回 `welcome here` |
| `GET` | `/getProcessorName` | 返回 `processor.name` 的当前值 |
| `GET` | `/task/pool` | 线程池参数与当前活跃线程数 |
| `GET` | `/task/run?count=3` | 提交 N 个任务，返回实际执行线程名；`count` 超出 1~20 返回 400 |

```bash
curl "http://localhost:8152/task/pool"        # core=50 max=60 queue=200 prefix=samuro- active=0
curl "http://localhost:8152/task/run?count=3" # ["samuro-1","samuro-2","samuro-3"]
```

## 4. 类与约定

| 类 | 职责 |
| --- | --- |
| `config/ProcessorProperties` | `@ConfigurationProperties("processor")`，record，字段 `name` |
| `config/AsyncTaskProperties` | `@ConfigurationProperties("async.task")`，record，四个线程池参数，紧凑构造器做校验 |
| `config/AsyncTaskConfig` | `@Configuration`，用上面两个属性建 `asuraTaskExecutor` |
| `controller/IndexController` | 读 `processor.name` |
| `controller/TaskController` | 把任务丢给线程池，返回线程名 |

约定：

- 属性类用 **record + 构造绑定**，默认值写 `@DefaultValue`，不需要 Lombok 的 `@Data`，也不需要 setter；
- 属性类上**不打** `@Configuration`，用 `@EnableConfigurationProperties` 显式注册（本模块在启动类上）；
- 属性类上**不打** `@Component`，避免和 `@EnableConfigurationProperties` 重复注册；
- 属性类的 Javadoc `@param` 会进元数据当 `description`，**不要写 `{@code}`**——processor 不解析 Javadoc 标签，IDE 里会原样显示成 `{@code asura}`。

## 5. 关键实现说明

**为什么必须改 `annotationProcessorPaths`。** 父 POM 的 `maven-compiler-plugin` 里有一份 `annotationProcessorPaths`，只有 lombok。这个配置一旦存在，`javac` 就不再扫 classpath 上的 `META-INF/services/javax.annotation.processing.Processor`，`spring-boot-configuration-processor` 会安安静静地不工作。解法是在本模块的 pom 里把这份列表重新声明一遍并带上它——不是"多此一举"，是唯一生效的方式。

**`@Value` 和 `@ConfigurationProperties` 不能并存。** 原来的 `DefaultAsyncTaskConfig` 两个都用了：类上是 `@ConfigurationProperties(prefix = "async.task")`，字段上又是 `@Value("${corePoolSize: 10}")`。`@Value` 的键是顶层的 `corePoolSize`，根本没有前缀，等于在绑一个不存在的属性；它先注入，随后 `@ConfigurationProperties` 绑定再覆盖。看起来能用，实际依赖两个 `BeanPostProcessor` 的固定执行顺序。更糟的是少配一个键不会报错，会被 `@Value` 的默认值悄悄补上——配置漏写从此查不出来。

**属性类不要打 `@Configuration`。** `@Configuration` 的类会被 CGLIB 代理、并且更早实例化用于解析 `@Bean` 方法；`@ConfigurationProperties` 的绑定是在 `BeanPostProcessor` 阶段做的。两者叠在一起，绑定时序就落到了框架实现细节上。标准做法是普通类 + `@EnableConfigurationProperties` 或 `@ConfigurationPropertiesScan`。

**四个参数在属性类里校验，不留给 `ThreadPoolExecutor`。** 交给它有两个后果：`core-pool-size`/`max-pool-size`
越界时抛的是 `maximumPoolSize must be positive` 这种英文，既不说哪个键错了也不带实际值；
`queue-capacity` 为负数时它**根本不报错**——`ThreadPoolTaskExecutor` 把负数当 0 处理，队列静默变成
`SynchronousQueue`，本该排队的任务直接撞上拒绝策略。现在越界一律在绑定阶段失败：

```
Reason: java.lang.IllegalArgumentException: async.task.queue-capacity 不能为负（0 表示不排队、直接扩到 max-pool-size），实际为：-1
Reason: java.lang.IllegalArgumentException: async.task.max-pool-size（5）不能小于 async.task.core-pool-size（10）
```

`queue-capacity=0` 仍然合法，它的语义是"不排队、满了直接扩到 `max-pool-size`"，和负数不是一回事。

**配置项要有人读。** 原来那四个线程池参数没有任何消费者——写在那儿没人用，改错了也看不出来。现在 `AsyncTaskConfig` 真的建了一个 `ThreadPoolTaskExecutor`，`/task/pool` 和 `/task/run` 让参数和线程名前缀肉眼可验。

**删掉了自定义 `logging.pattern.console`。** 原来那行带 `%clr`、`%pid`、`%wEx`，是 Boot 2 时代的默认 pattern 抄过来的。Boot 4 的 logback 已经没有 `%pid` 的 conversion supplier，一旦某个模块没引入 Boot 的 logback 扩展就会启动失败（`asura-ssl` 踩过同一个坑）。用框架默认 pattern 就好。顺带删了 `logging.level.com.spring.boot=DEBUG`——这个包名根本不存在。

## 6. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `server.port` | `8152` | HTTP 端口 |
| `processor.name` | `asura` | 处理器名字，`/getProcessorName` 返回它 |
| `async.task.core-pool-size` | `10` | 核心线程数 |
| `async.task.max-pool-size` | `200` | 最大线程数 |
| `async.task.queue-capacity` | `10` | 队列容量；`0` 表示不排队、直接扩到 `max-pool-size`，负数启动失败 |
| `async.task.thread-name-prefix` | `asura-` | 线程名前缀 |

kebab-case 与 camelCase 都能绑（`core-pool-size` / `corePoolSize`），推荐前者。

## 7. 测试

```bash
mvn -pl asura-configuration-processor -am test
```

32 条纯单元 + 7 条集成，行覆盖 **56/56 = 100%**，分支 20/20。

```bash
# 单元测试 36 条（不起服务器）
mvn -pl asura-configuration-processor -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o

# 集成测试 7 条（真起 Tomcat，走 application.properties 里的值）
mvn -pl asura-configuration-processor -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test -o
```

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `PropertiesBindingTest` | 4 | 默认值、kebab-case 覆盖、camelCase 也能绑、线程池参数确实来自绑定结果 |
| `AsyncTaskPropertiesTest` | 7 | 默认值合法、`queue-capacity=0` 允许、负数/`max=0`/`max<core` 各自失败并点名键、`thread-name-prefix` 空白与 null、直接构造也受校验 |
| `AsyncTaskConfigTest` | 3 | 任务的线程名带配置前缀、Bean 名固定可注入、这个池顶掉了 Boot 的 `applicationTaskExecutor` |
| `ConfigurationMetadataTest` | 4 | 元数据里有 `processor.name` 与 `async.task.*` 四个键、类型与默认值正确、两个 group 都注册、描述里没有残留 Javadoc 标签 |
| `IndexControllerTest` | 2 | `/` 固定问候语、`/getProcessorName` 读的是绑定结果 |
| `TaskControllerTest` | 9 | count 上下越界各 400、正常返回三条线程名、提交被拒直接上抛、中断（500 且返还中断标记）、执行异常、超时、`/task/pool` 输出绑定值、只用带超时的 `get` |
| `AsuraConfigurationProcessorApplicationTest` | 3 | 注解与实例化、`@EnableConfigurationProperties` 注册的两个类、`main` 委托 `SpringApplication.run` |
| `ConfigurationEndpointsIT` | 7 | 配置进 Environment、`/getProcessorName` 是 rock、`/`、`/task/pool` 是 50/60/200/samuro-、`/task/run` 线程名带 samuro-、count=0 是 400、默认 count=3 可跑 |

`TaskControllerTest` 是本轮补的重点：三条失败路径（中断/执行异常/超时）用真线程池几乎造不出来，只能 mock `Future.get` 让它直接抛。
`ConfigurationEndpointsIT` 覆盖的是"配置文件 → 绑定 → 线程池 → 线程名"这条完整链，最后一步的线程名前缀是线程池参数的最终产物，一眼能看出配置有没有生效。

`ConfigurationMetadataTest` 是这模块的核心测试：元数据没生成时编译和启动都不报错，只有读一眼 JSON 才知道 processor 到底跑没跑。`camelCaseAlsoBinds` 那条是给"`@Value` 抢键"这个问题留的岗——如果哪天有人又加回 `@Value`，绑定会被污染。

## 8. 踩过的坑

1. **`annotationProcessorPaths` 一存在，classpath 自动发现就失效。** 依赖加了、编译过了、IDE 里还是没有提示，就是这一条。
2. **`@Value` 和 `@ConfigurationProperties` 打架不会报错。** 谁赢取决于后处理器顺序，而且 `@Value` 的默认值会把"配置漏写"变成"看起来正常"。
3. **Javadoc 标签会原样进元数据。** `{@code asura}` 在 IDE 的提示框里就是这七个字符，写 `asura` 才对。
4. **`@Configuration` 上的 `@ConfigurationProperties` 是老代码的常见写法，不是推荐写法。** 能跑，但绑定时序依赖框架内部顺序。
5. **模块有 `main` 不一定能 `java -jar`。** 父 POM 只在 `pluginManagement` 里配了 `spring-boot-maven-plugin`，子模块不显式声明就不会 `repackage`，打出来的 jar 没有 `Main-Class`/`Start-Class`。
6. **`ThreadPoolExecutor` 不校验 `queueCapacity` 的负数。** `ThreadPoolTaskExecutor` 见 `queueCapacity < 0` 直接换成
   `SynchronousQueue`，队列凭空消失、启动一点错都不报。另外三个参数虽然会失败，但消息是英文且不提键名——
   所以要自己校验，别指望框架兜底。
7. **注册任何 `Executor` 都会顶掉 Boot 的 `applicationTaskExecutor`。** `TaskExecutionAutoConfiguration` 上的条件是
   `@ConditionalOnMissingBean(Executor.class)`，`asuraTaskExecutor` 一存在它就不建了。于是
   `spring.task.execution.*` 全部失效（`AsyncTaskConfigTest.bootDefaultExecutorIsReplaced` 钉住了这一点），
   `@Async` 也会跑在这个池上。不是缺陷，但要写清楚——否则配了 `spring.task.execution.pool.core-size` 却发现没反应。
8. **`thenReturn(helper())` 里的 helper 不能自带 stubbing。** 写 `when(executor.submit(..)).thenReturn(futureReturning("x"))` 会 `UnfinishedStubbingException`——helper 内部的 `when(...)` 把外层挂断了。先把 future 造成局部变量再传。