# asura-webmvc-deps

Spring MVC 依赖的聚合包：`packaging=pom`，内容只有一条 `spring-boot-starter-web`。

## 1. 为什么单独做一个模块

十几个 MVC 模块都要引 `spring-boot-starter-web`。如果直接在各自 pom 里写，将来要统一加一条
（比如统一的 `spring-boot-starter-validation`、或者换掉默认容器）就得改十几处。抽成一个 pom 模块后，
子模块只写：

```xml
<dependency>
    <groupId>org.asura.webmvc.deps</groupId>
    <artifactId>asura-webmvc-deps</artifactId>
</dependency>
```

版本由父 pom 和 `asura-bom` 管，这里不写 `<version>`。

## 2. 里面到底有什么

```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
</dependency>
```

就这一条，没有别的。**不要**往这里加业务公共依赖（工具类、统一返回体），那些放 `asura-common`；
也不要加 Security、JPA 之类只有部分模块用的东西——它们该由用的模块自己引，否则所有 MVC 模块都被拖上。

Spring Boot 4 里这条 starter 带的是 Jackson 3（`tools.jackson`）和 Tomcat 11，这是换不掉的默认组合；
要用 Undertow 或 Jetty，在具体模块里 `exclude` 再引。

## 3. 怎么验证

它没有代码，也就没有测试。改动后跑一次全仓构建即可确认没有模块因为依赖变化编译失败：

```bash
mvn -B -fae -Dmaven.test.failure.ignore=true test
```

## 4. 兄弟模块

- `asura-webflux-deps`：同样思路的 WebFlux 版本，多带一个 `reactor-test`。
- 一个模块**不要同时引这两者**：Boot 会优先按 `spring-boot-starter-web` 走 Servlet 栈，
  WebFlux 的 `WebFluxConfigurer` 静默不生效，排查起来很费时间。