# asura-webflux-deps

WebFlux 依赖的聚合包：`packaging=pom`，内容只有一条 `spring-boot-starter-webflux`。

## 1. 为什么单独做一个模块

和 `asura-webmvc-deps` 同一个理由：把"响应式模块该引什么"收在一处。
`asura-webflux`、`asura-redis-reactive` 都通过它引 WebFlux，子模块只写：

```xml
<dependency>
    <groupId>org.asura.webflux.deps</groupId>
    <artifactId>asura-webflux-deps</artifactId>
    <version>${project.version}</version>
    <type>pom</type>
</dependency>
```

## 2. 里面有什么，以及为什么没有 `reactor-test`

只有一条：

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-webflux</artifactId>
</dependency>
```

`reactor-test` 曾经也放在这里（想省掉各模块重复声明），但**它传不出去**：
`<type>pom</type>` 的依赖是"展开这个 pom 的 `<dependencies>`"，展开时 `test` scope 依赖被丢掉，
结果 `asura-webflux` 的测试编译报 `程序包reactor.test不存在`。所以 `reactor-test` 由各响应式模块
自己引（test scope），这里只管运行时依赖。

这个细节值得记住：**pom 类型依赖不是"父 pom"，test/provided 依赖不会跟过去**。
`asura-webmvc-deps` 没踩到这个坑，只是因为它里面只有一条 compile 依赖。

## 3. 使用时注意

- **不要和 `asura-webmvc-deps` 同时引**。两个 starter 都在 classpath 时，Boot 判定为 Servlet 应用，
  Netty 不启动，`WebFluxConfigurer` 静默失效——表现是"接口能通但全程阻塞"，很难发现。
- 响应式链路里的阻塞调用要显式挪到 `Schedulers.boundedElastic()`，否则会占满事件循环线程。
  `asura-webflux` 的 `DiagnosisService#inspect` 就是这么做的，README 里有实测打印的线程名。
- r2dbc 驱动（`r2dbc-postgresql`、`jasync-r2dbc-mysql`）的版本在 `asura-bom` 里管，但**不要**加进本模块——
  不是每个响应式模块都用数据库。

## 4. 怎么验证

没有代码，没有测试。改动后跑引用它的模块：

```bash
mvn -B -pl asura-webflux,asura-redis-reactive test
```

当前基线：`asura-webflux` 36 条、`asura-redis-reactive` 16 条，全绿。