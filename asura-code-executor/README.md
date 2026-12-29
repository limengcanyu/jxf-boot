# asura-code-executor

提交一段 Java 源码，编译成 class 并在**独立子进程**里运行，把 stdout 返回。默认关闭。

## 1. 这个模块解决什么问题

很多后台系统想要"写段代码试试"的能力：跑个表达式、验证一段算法、给学生演示。这个模块把它做成一个 HTTP 接口：

- 收源码 → 解析类名 → 静态检查 → `javac` 编译 → `java` 运行 → 回 stdout
- 每一步都在**子进程**里做，超时直接强杀，输出有上限，临时目录用完即删
- 接口默认不注册：`asura.code-executor.enabled=true` 才生效

> 整改前这个模块的两个接口都是空壳：读完参数、解析完类名，直接
> `return ResultDTO.success("")`。提交 `System.out.println("HELLO-FROM-EXECUTOR")`
> 拿回的是 `{"code":200,"data":""}`，服务端日志里一次都没出现过这行字——**代码从来没被执行过**。
> 而真正干活的 `JavaCodeExecutor`（1103 行）在整个 main 代码里零引用。

**这不是安全沙箱。** 子进程仍以当前用户身份运行，能读写文件、能连网络。真正跑不可信代码需要容器或虚拟机级别的隔离。这里只做到三件事：不污染主进程、有超时、有输出上限。

## 2. 运行

```bash
mvn -pl asura-code-executor -am -DskipTests=true clean package

# 默认：接口不注册，只有健康检查
java -jar asura-code-executor/target/asura-code-executor-1.6.10-SNAPSHOT.jar
# → 代码执行接口未开启（asura.code-executor.enabled=false），仅健康检查可用

# 打开接口
java -jar asura-code-executor/target/asura-code-executor-1.6.10-SNAPSHOT.jar --spring.profiles.active=dev
# 端口 8170；dev profile 里 enabled=true、timeout=5s（编译另有 30s 的独立预算）
```

需要 **JDK** 而不是 JRE：编译要调 `javac`。启动时 `SystemUtils.isJdkEnvironment()` 会检查，缺 `javac` 直接退出并说明原因。

## 3. 接口

| 接口 | 作用 |
| --- | --- |
| `POST /api/java/execute/code` | 表单提交 `javaCode`，可选 `className` |
| `POST /api/java/execute/upload` | 上传 `.java` 文件，类名从文件名取 |

```bash
curl -s -X POST http://localhost:8170/api/java/execute/code \
  --data-urlencode 'javaCode=public class Hello { public static void main(String[] a) { System.out.println("HELLO-FROM-EXECUTOR"); } }'
# {"code":200,"msg":"操作成功","data":{"success":true,"output":"HELLO-FROM-EXECUTOR\n","compileError":null,"elapsedMs":3181},...}
```

失败各有各的返回，都带 `code` 与 `msg`。**HTTP 状态码与 body code 永远相等**，客户端只看状态码就够：

| 场景 | HTTP / body code | msg |
| --- | --- | --- |
| 接口未开启 / 路径写错 | 404 / 404 | 接口不存在或未开启：/api/java/execute/code |
| 缺 `javaCode` 参数 | 400 / 400 | 缺少必要参数：javaCode |
| 方法写错（如 `GET` 打 `/code`） | 405 / 405 | 请求方法不支持，该接口支持：[POST] |
| 拿 JSON/文本打上传接口 | 415 / 415 | 该接口只接受 multipart/form-data（含 file 字段），收到的是：application/json |
| 上传接口没带 `Content-Type` | 415 / 415 | 该接口只接受 multipart/form-data（含 file 字段），请求没有指定 Content-Type |
| multipart 里没有 `file` | 400 / 400 | 缺少必要参数：file |
| 上传超限 | 413 / 413 | 上传文件超过大小限制 |
| `Accept` 只收 XML | 406 / 406 | Accept 无法满足：该路径只产出 [application/json, application/*+json] |
| 源码为空 | 400 / 400 | Java 源码不能为空 |
| 语法错误 | 400 / 400 | 源码未通过校验：语法错误：(line 1,col 64) ... |
| 命中黑名单 | 400 / 400 | 源码未通过校验：禁止调用 System.exit（实际出现：System.exit） |
| `javac` 编译失败 | 400 / 400 | 编译失败，`data.compileError` 里是 javac 原文 |
| 超时 / 非零退出 | 400 / 400 | 执行超时（3 秒），子进程已被强制结束 + 超时前已产生的输出 |
| 源码里有注释 `// class X` | 200 / 200 | 按真实类型建文件（注释里的名字不参与） |

**错误体一定是 JSON，不管 `Accept` 写了什么。** 处理器与 controller 的错误分支都显式写
`Content-Type: application/json`：不写的话错误响应自己要走一遍内容协商，实测 `Accept: application/xml`
打 404/405 是 404/405 + **空 body**，`Accept: text/html` 打未知路径是 Boot 的 Whitelabel HTML 页。
成功响应**不写** Content-Type——写了就等于无视 `Accept`，客户端要 XML 时连 406 都拿不到。

## 4. 类与约定

```
org.asura.code.executor
├── AsuraCodeExecutorApplication    启动类，启动后打印开关状态与真实端口
├── config/CodeExecutorProperties   enabled / timeout / maxOutputBytes / maxSourceBytes
├── controller/JavaCodeExecuteController  两个接口，类上挂 @ConditionalOnProperty
├── core/JavaSourceRunner           子进程编译 + 运行 + 超时强杀 + 输出截断
├── core/JavaCodeValidator          javaparser AST 黑名单检查
├── dto/ExecuteResult               record，(success, output, compileError, elapsedMs)
├── dto/ResultDTO                   record，统一响应体
├── exception/BusinessException     业务异常，code 只读
├── exception/GlobalExceptionHandler  每类异常都定 body code 与 HTTP 状态码
└── util/ClassNameResolver / SystemUtils
```

已删除（零引用）：`core/JavaCodeExecutor`（1103 行，进程内执行）、`core/JavaCodeFormatter`（59 行）、`enums/CodeType`，以及 `src/test` 下 12 个 `*Example`/`MainMethodTest` 实验类——它们没有一条 `@Test`，surefire 跑出来是 0。

## 5. 关键实现说明

**为什么必须是子进程**

原实现是进程内反射调用，靠 `System.setOut/System.setErr` 把标准输出劫持到本次请求的缓冲区，再加上 JUL root logger 的全局 handler。三个躲不掉的问题：

1. 两个请求同时来，彼此的输出现场互相污染；
2. 提交 `while(true){}` 之后 `future.cancel(true)` 杀不掉不响应中断的线程，`finally` 永远不执行，**整个应用的 `System.out` 就永久指向那个 Buffer**，从此日志全丢；
3. 提交 `System.exit(0)` 直接把 Web 应用关掉。

子进程一次解决三件：输出走管道、超时 `destroyForcibly()`、退出码只影响子进程。

**输出必须一边跑一边读**

`ProcessBuilder` 的管道缓冲区通常 64KB。先 `waitFor` 再读流，遇到输出多的程序双方互等直接死锁。所以 `capture()` 里用 `CompletableFuture` 起一个线程 `readLimited()`，主线程同时 `waitFor(阶段自己的超时)`。

**超时也要把"死之前的输出"带回来**

`capture()` 强杀进程后会尽力补读一段尾巴（`reader.get(2, SECONDS)`），但最初两个超时分支都把这个返回值扔了：
调用方只看到「执行超时（10 秒）」，而 `while(true)` 之前打印的 `tick0/tick1` 全丢——那几行正是判断"卡在哪一步"的唯一线索。
现在 `withDiagnostics()` 把尾巴附在消息后面：

```
执行超时（10 秒），子进程已被强制结束
--- 超时前已产生的输出 ---
tick0
tick1
tick2
```

`capture()` 在拿不到尾巴时会返回自己合成的文案（`执行被中断`、`读取输出失败：…`），
那两句不是子进程的输出，前缀不同，单独成段附上，不套"已产生的输出"这个标题——否则等于替子进程"伪造"了一行输出。

**类名不能拿正则从源码里捞**

`resolveClassName()` 原来用 `(public\s+)?class\s+(\w+)` 找第一处 `class`：注释里的
`// class Helper`、字符串里的 `"class Foo"` 一样命中。命中的后果不是"类名不准"这么轻——
源码会被写进以这个名字命名的文件，对方提交的是 `T3`，收到的却是

```
Helper.java:2: 错误: 类 T3 是公共的, 应在名为 T3.java 的文件中声明
```

带 `// TODO 参考 class OrderService` 这类注释的源码几乎必然踩到。改成与 `JavaCodeValidator` 同一个解析器
（javaparser）取 AST：`unit.getTypes()` 只看顶层声明，注释、字符串、嵌套类天然排除；`interface` 也排除
（它能编译，但 `java X` 会报 `Main method not found`）。顺带把 controller 的顺序调成**先校验、后取类名**——
反过来的话语法错误会先在取类名那步被拦成"源码有语法错误，无法确定类名"，把「第几行第几列期望什么」挤掉。

**`run(..., args)` 的 args 必须真的传进命令行**

签名写着"传给 main 的参数"，实现里 `ProcessBuilder` 却没带上去：`run("X", src, "a", "b")` 的子进程 `args.length`
还是 0。没有调用方传参，所以这个洞一直没暴露。现在 `command.addAll(Arrays.asList(args))`，`args == null` 按无参处理。

**编译超时与运行超时是两个预算**

`capture()` 的第三个参数就是这个阶段的超时上限：编译传 `compile-timeout`（默认 30s），运行传 `timeout`（默认 10s）。两者共用一个预算会出一个很隐蔽的错：把 `timeout` 调到 2 秒再跑一个死循环，机器满载时 `javac` 冷启动就要 2 秒以上，于是返回的其实是"编译超时"，而调用方以为自己在测"执行超时"。编译的是调用方提交的源码，它的耗时与"这段代码能跑多久"没有关系，不该占用那份预算。

**按字符而不是字节截断**

`readLimited()` 用 `InputStreamReader(UTF-8)` 按字符读，超过 `maxOutputBytes` 后继续读但丢弃，末尾追加 `...（输出超过 N 字符，已截断）`。按字节截断会把多字节汉字切成半个，前端拿到乱码。

**编译报错要抹掉服务器路径**

`javac` 的报错自带完整路径（`/var/folders/.../asura-code-123/Typ.java:1: 错误`）。`scrub()` 把临时目录前缀换成空，只留 `Typ.java:1`——调用方不需要知道服务器目录结构。

**黑名单不是安全边界**

`JavaCodeValidator` 用 javaparser 走 AST，拦 `System.exit` / `Runtime.exec` / `Files.write` / `new Socket` 这类明显写法。反射、字符串拼接、动态生成字节码都能绕过。它的作用是让误提交的代码早点拿到明确提示，而不是防止有人把服务器上的文件删了。

**`@EventListener` 方法只能有一个参数**

第一版写成 `@EventListener(ApplicationReadyEvent.class)` + 参数 `ApplicationContext`，启动即崩：注解里声明的事件类型和参数类型不一致，Spring 抛 `argument type mismatch`。正确写法是参数收 `ApplicationReadyEvent`，再从 `event.getApplicationContext()` 取容器。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `asura.code-executor.enabled` | `false` | 是否注册执行接口 |
| `asura.code-executor.timeout` | `10s` | **运行阶段**的时长上限，不含编译 |
| `asura.code-executor.compile-timeout` | `30s` | 编译阶段上限，与运行超时各自独立 |
| `asura.code-executor.max-output-bytes` | `16384` | 输出字符上限，超出截断 |
| `asura.code-executor.max-source-bytes` | `65536` | 提交源码的字节上限 |
| `spring.servlet.multipart.max-file-size` | `256KB` | 上传文件上限 |
| `server.port` | `8170` | Web 端口 |

已删除 `java.runner.security.allow-keywords` / `deny-keywords`：YAML 里写 `false` 是布尔字面量，绑到 `String` 之后变成字符串 `"false"`，导致任何含 `false` 的源码都被拒；而 `allowKeywords` 从头到尾没人读。规则现在写在 `JavaCodeValidator` 里，不留"看起来能配其实配不对"的配置。

## 7. 测试

```bash
# 单元测试 120 条（其中 JavaSourceRunnerTest 会起真子进程，类约 20 秒）
mvn -B -pl asura-code-executor -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 16 条，起真实 Web 服务（随机端口），不启任何容器
mvn -B -pl asura-code-executor -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

单元 120 条 + 集成 16 条，行 **332/332**、分支 **136/136**、指令 **1668/1668**、方法 **74/74**，四口径全 100%
（`verify -Pcoverage` 读 `target/site/jacoco/jacoco.xml`）。原先记成"环境不可达"的两处都拿掉了：
`main` 的 JRE 兜底改成抛 `IllegalStateException`（退出码一样是 1），`isJdkEnvironment()` 的 null 侧
用 `mockStatic(ToolProvider)` 让 `getSystemJavaCompiler()` 返回 null。

`JavaSourceRunner` 的中断、读取超时、读流 IOException、`toolPath` 退化这些，原来记成"要注入故障"，
实际把 `capture`/`readLimited`/`toolPath`/`deleteQuietly`/`scrub` 放到包级之后，用桩 `Process`
（`waitFor` 抛中断 / 立即返回 / 永不返回）和桩 `InputStream`（先吐一段再抛 / 卡 N 秒）就能直接打进去。

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `core/JavaSourceRunnerTest` | 25 | 正常输出（含中文）、编译失败抹路径、package 类、输出截断、死循环超时、运行预算与编译预算互不侵占、非零退出、非法类名回结构化失败；**桩进程/桩流打的六条意外路径**：读输出被中断、进程退了但流迟迟不 EOF（文案不能出现 `null`）、超时强杀后拿不到尾巴、读流读到一半 IOException 保留前半段、`java.home` 下没有可执行 `javac` 退化成裸命令名、`deleteQuietly(null)`/`scrub(null, ...)` 空操作；**超时把尾巴带回来**（`tick0` + 标题）、**`args` 真传给 main**（`count=2 first=alpha`）、`args == null` 按无参、`withDiagnostics` 三态（空尾巴 / 真尾巴 / capture 合成文案）；**变异补强**：`elapsedMs` 夹在 1~60s（减法换加法、除法换乘法都过不去）、跑完 `asura-code-*` 临时目录计数必须不变、`deleteQuietly` 删得掉带子目录的整棵树（少了倒序排序就会撞"目录非空"）、`readLimited` 在 limit 与 limit+1 之间精确截断 |
| `core/JavaCodeValidatorTest` | 16 | 干净源码放过、方法/类型两类黑名单（**短名 `System.exit` 与全限定 `java.nio.file.Files.write` 两种写法**）、普通对象创建不误报、语法错误消息裁剪（>300 截断 / 短消息不截断 / 不带解析器堆栈）、空源码不算语法错、多违规去重、**嵌在 `new` 参数里的危险类型也能拦**（对象创建节点要接着往下 visit） |
| `util/ClassNameResolverTest` | 16 | 文件名去后缀、非 `.java`、`.java` 空名、源码取类名、带 package；**注释里的 `class` 不算、字符串字面量里的不算、嵌套类不算、语法错误直接报"语法错误"** |
| `util/SystemUtilsTest` | 7 | 进程 ID 与 RuntimeMXBean 一致、JVM 参数与 `RuntimeMXBean` 逐项相等（不只是"非 null"）、JDK 环境探测、**拿不到编译器就判定为 JRE**（`mockStatic(ToolProvider)`）、系统信息字段完整、`Max Memory` 必须是 MB 数（两次除以 1024 任一处换成乘都会被查出来） |
| `config/CodeExecutorPropertiesTest` | 5 | 显式值保留、三类兜底 |
| `controller/JavaCodeExecuteControllerTest` | 19 | 文本/文件两条入口的全部早退分支：空白源码与 **null 源码**、UTF-8 字节数与字符数的差别、**空白类名回落解析**、校验拦截、编译失败与运行失败的文案区分、**非标准业务码按 500 出去**、上传的空/非 `.java`/超限/读流失败；**注释里先出现 `class` 时仍按真实类型建文件**；**文件/文本正好等于 `maxSourceBytes` 时必须放行**（上限是"不超过"） |
| `exception/GlobalExceptionHandlerTest` | 22 | 业务码与 HTTP 状态码相等（含非法业务码按 500）；404 未开启（并补回前导斜杠）；缺参数 400、方法不支持 405、缺 part 400、超限 413；非 multipart → 415（有/无 `Content-Type` 两种文案）、真 multipart 解析失败 → 400 且不回显英文、`consumes` 不匹配 → 415、`Accept` 不满足 → 406；每条都断 `Content-Type` 是 JSON；兜底只回 requestId 且不外泄异常消息；**`Content-Type` 为空白串按没指定处理**；**业务码 400 就是 400**（`code < 400` 的 `<=` 侧）、**以分号开头的 `Content-Type` 主类型是空串**（`semicolon < 0` 的 `<=` 侧） |
| `dto/ResponseModelTest` | 4 | `ResultDTO` 三个工厂、requestId 唯一、`BusinessException` 三种构造 |
| `AsuraCodeExecutorApplicationTest` | 6 | 启动类注解、`main` 委托给 `SpringApplication.run`、**JRE 环境下抛 `IllegalStateException` 且 `SpringApplication` 一次都没被调**、就绪日志的开关两态与端口取值 |

| 集成测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `ExecuteEndpointIT` | 14 | 真跑起来、语法错误、`System.exit` 被拦、超时后接口仍可用、空源码（断 400 + body 400）、上传 `.java`、拒非 `.java`，**以及五条框架错误：JSON 打上传 → 415、未知路径 + `Accept: text/html` 仍是 JSON 404、方法错 + `Accept: application/xml` 仍有 body、缺参数 + `Accept: application/xml` 仍有 body、成功但 `Accept` 只收 XML → 406 且有 body**；**注释里带 `class` 照常跑通、超时响应的 `data.output` 里有超时前打印的内容** |
| `ExecuteDisabledIT` | 2 | 默认关闭时 `/code` 返回 404、健康检查仍 UP |

原先把这两处记成"永久不可达"，2026-12-29 那轮都消掉了，两处的改法值得留个记录：

- `AsuraCodeExecutorApplication:19-21`：JRE 兜底原来写 `log.error` + `System.exit(1)`，测它就是关掉测试 JVM。
  现在改成 `throw new IllegalStateException(...)`——**JVM 退出码同样是 1**（未捕获异常 → 非零退出），
  但这条判断从此每次构建都会跑到，堆栈里还直接指出死在哪一行；顺带把 `log.error` 也去掉了（异常消息就是那条提示，不必打两遍）。
  测试用 `mockStatic(SystemUtils)` 让它走 false 侧，断言异常消息，再 `spring.verifyNoInteractions()`
  钉住"失败之前不许已经把上下文拉起来"。
- `SystemUtils:39` 的 `!= null` false 侧：`mockStatic(ToolProvider.class)` 让 `getSystemJavaCompiler()` 返回 `null` 即可，
  不用真去换 JRE。

4.6.136 那轮记的"读残留输出、捕获线程中断、读流失败、删临时目录失败"12 行，已靠把 `capture`/`readLimited`
放开到包级 + 桩 `Process`/桩 `InputStream` 全部覆盖；`while(true)` 这类时序敏感的路径仍不写断言，
避免把负载敏感的 flaky 引回来。

## 8. 踩过的坑

- **`@EventListener` 多写一个参数就启动失败**：`argument type mismatch`，见第 5 节。
- **只有一个 `@ExceptionHandler(Exception.class)` 时，客户端错误全变 500**：真端口实测，缺 `javaCode`、`PUT` 打到 POST 接口、
  非 multipart 打 `/upload`、multipart 里没带 `file`，四种都是 `code=500` + requestId，
  运维翻日志才发现是调用方传错。现在 `MissingServletRequestParameterException` / `MissingServletRequestPartException` /
  `MultipartException` / `HttpRequestMethodNotSupportedException` 各有 400、405 分支，兜底收窄成 `RuntimeException`。
  **注意 `MaxUploadSizeExceededException` 是 `MultipartException` 的子类**，更具体的分支必须写在前面，否则 413 会被 400 顶掉。
- **接口关掉后返回 500 而不是 404**：路径没有映射，Spring 抛 `NoResourceFoundException`，被兜底 `@ExceptionHandler(Exception.class)` 吞成 500。要单独接住它标 404——"未开启"不是服务器故障。
- **兜底处理器回 `e.getMessage()`** 等于把类名、路径、SQL 送给外部。现在只回一个 `requestId`，堆栈留在日志。
- **`IllegalArgumentException` 没标状态码**：body 里 `code=400`，HTTP 却是 200。
- **"业务码自己带、HTTP 一律 200"这条约定只覆盖了一半路径**：同一个接口，缺 `javaCode` 是 HTTP 400（框架分支），
  源码为空却是 HTTP 200 + body `code:400`（controller 早退）。前端按状态码分支会把失败当成功。
  现在 controller 返回 `ResponseEntity`，`code` 直接当状态码用——一条规矩取代两套。
- **错误体不显式指定 Content-Type 时会被 `Accept` 卡死**：`Accept: application/xml` 打 404/405 是**空 body**，
  `Accept: text/html` 拿 Whitelabel HTML 页。错误分支写死 `application/json`；但**成功分支不能写**——
  写了 Spring 就跳过内容协商，客户端要 XML 也拿不到 406，只会得到 200 + JSON。
- **这个模块的信封自带 `timestamp` 字段**：写"错误响应里不该有 `timestamp`"这种通用断言会误判
  （Boot 默认体也有 `timestamp`）。这里判"有没有 `requestId`、是不是 HTML 页"更准。
- **只传文件名 `.java`**：`endsWith(".java")` 能过，切出来是空类名，接着会去创建 `.java` 文件。`resolveFromFileName` 现在拒掉空名。
- **`source.length()` 比 `maxSourceBytes`**：一个是字符一个是字节，中文源码会被提前拒。现在统一按 UTF-8 字节数比。
- **`spring-boot-configuration-processor` 必须写进 `annotationProcessorPaths`**：父 POM 已声明该列表（只含 lombok），一旦声明，classpath 上的 processor 就不再自动发现；而且子模块覆盖是整份覆盖，lombok 也得自己再写一遍，否则 `@Slf4j` 全部失效。
- **超时分支把补读回来的尾巴扔了**：`capture()` 明明 `reader.get(2, SECONDS)` 尽力拿到"死之前的输出"，
  两个 `if (timedOut)` 却只返回一句"执行超时"。调用方唯一的线索是 `while(true)` 之前那几行 `println`，
  丢掉它等于让人去猜。现在 `withDiagnostics()` 附在消息后面，并用前缀区分"真尾巴"与 capture 自己合成的文案。
- **正则从源码里捞类名会捞到注释里的**：`// class Helper` 命中后，源码被写进 `Helper.java`，
  javac 回一句"类 T3 是公共的, 应在名为 T3.java 的文件中声明"，用户看到的是从没写过的文件名。
  改用 javaparser 取 AST 的顶层类型声明；`interface` 也排除（能编译，但 `java X` 报 `Main method not found`）。
  同时把 controller 的顺序调成"先校验后取类名"，否则语法错误的精确提示会被"无法确定类名"挤掉。
- **`String... args` 写在签名上但没进命令行**：`run(className, source, args)` 的子进程 `main` 收到的永远是空数组。
  这类"参数收下了但没用"的洞不会被编译器和 static analysis 发现，只有一条 `count=args.length` 的断言能钉住。
- **`TestRestTemplate` 在 Boot 4 是独立模块**：`org.springframework.boot.resttestclient`，还要引 `spring-boot-restclient` 提供 `RestTemplateBuilder`，并加 `@AutoConfigureTestRestTemplate`。