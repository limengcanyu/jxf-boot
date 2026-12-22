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
    <type>pom</type>
</dependency>
```

两件事容易踩：

- **`<type>pom</type>` 不能省。** 它是聚合 POM，没有 jar；漏了 Maven 按默认类型 `jar` 去找，
  报 `Could not find artifact org.asura.webmvc.deps:asura-webmvc-deps:jar:...`（实测）。
- **`<version>` 可以不写，条件是坐标被管理。** 仓库内的模块都以根 pom 为 parent，根 pom 的
  `<dependencyManagement>` 里有一条 `org.asura.webmvc.deps:asura-webmvc-deps`（`<type>pom</type>`、
  版本 `${project.version}`）；外部项目 `import` `asura-bom` 后同样能省。
  注意 `dependencyManagement` 是按 `groupId:artifactId:type` 匹配的，**管理条目是 `pom`，
  使用方也必须写 `pom`**，否则匹配不上、版本照样缺。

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

它没有代码，所以没有单元测试；验证靠两件事：

1. **全仓构建**：改动后跑一次，确认没有模块因为依赖变化编译失败（`-pl` 只带自己看不出影响面）。

   ```bash
   mvn -B -o -DskipTests install
   ```

2. **探针工程**：在仓库外建一个最小 pom，"照 README 抄一遍"，然后真的解析依赖。
   `mvn validate` 不够——它不解析 artifact，状态码全绿但依赖其实拿不到；要用
   `mvn dependency:resolve`。写这份 README 时就靠这个探针抓到两条：
   漏 `<type>pom</type>` 报 `Could not find artifact ...:jar`，漏 `<version>` 报
   `dependencies.dependency.version is missing`。

   ```xml
   <dependencyManagement>
     <dependencies>
       <dependency>
         <groupId>org.asura.bom</groupId><artifactId>asura-bom</artifactId>
         <version>1.5.0-SNAPSHOT</version><type>pom</type><scope>import</scope>
       </dependency>
     </dependencies>
   </dependencyManagement>
   ```

   `./scripts/check-bom-coverage.sh` 把上面两条钉成了自动检查（随 `verify` 执行）：
   每个 `asura-*` 模块在根 `<dependencyManagement>` 里都要有条目、`<type>` 与 packaging 一致、
   模块 pom 里引用内部坐标不许写死 `<version>`。

## 4. 兄弟模块

- `asura-webflux-deps`：同样思路的 WebFlux 版本，多带一个 `reactor-test`。
- 一个模块**不要同时引这两者**：Boot 会优先按 `spring-boot-starter-web` 走 Servlet 栈，
  WebFlux 的 `WebFluxConfigurer` 静默不生效，排查起来很费时间。