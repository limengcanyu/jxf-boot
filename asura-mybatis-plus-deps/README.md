# asura-mybatis-plus-deps

MyBatis-Plus 依赖聚合 POM。**接入 MP 的模块只引这一个**，不用再逐个声明 starter / extension / jsqlparser，也不用担心少引某个包导致插件静默失效。

```xml
<dependency>
    <groupId>org.asura.mybatis.plus.deps</groupId>
    <artifactId>asura-mybatis-plus-deps</artifactId>
    <version>${project.version}</version>
    <type>pom</type>
</dependency>
```

`<type>pom</type>` 不能省——聚合模块没有 jar，漏了会去仓库找 `asura-mybatis-plus-deps-1.6.11-SNAPSHOT.jar` 然后失败。

## 里面有什么

| 构件 | 为什么在 |
| :--- | :--- |
| `mybatis-plus-spring-boot4-starter` | 自动配置、`SqlSessionFactory`、`BaseMapper`、条件构造器、`@Version`/`@TableLogic` 注解 |
| `mybatis-plus-extension` | `MybatisPlusInterceptor`（装配所有插件的统一入口）、`IService`/`ServiceImpl` |
| `mybatis-plus-jsqlparser` | `PaginationInnerInterceptor`、`OptimisticLockerInnerInterceptor`、`BlockAttackInnerInterceptor`、`IllegalSQLInnerInterceptor` 的实际实现 |

三个都不能省，尤其第三个：MP 3.5.9 起把插件实现拆到了独立的 `mybatis-plus-jsqlparser`，starter 不再传递。**缺它的症状不是报错**，而是 `Page` 参数被忽略、分页查询一次返回全表——很容易当成"分页插件没配"查半天。

## 里面刻意没有什么

| 构件 | 为什么不放 |
| :--- | :--- |
| `mysql-connector-j` | 驱动是运行时按库选的。放进聚合 POM 会让跑 H2 的示例也拖上 MySQL 驱动，还把版本泄漏给所有下游。真连 MySQL 的模块自己声明 `runtime` |
| `mybatis-plus-generator` + `freemarker` | 只有代码生成工具用，还是 compile 作用域，一放进来所有下游都继承。需要生成器的模块自己声明 `test` 作用域（例：`asura-mybatis-plus-sharding-jdbc`） |
| `mybatis-plus-join-boot-starter` | 全仓零引用，且 1.5.9 依赖 MP 3.5.19 已删的 `SelectOne`，一进 classpath 就可能 `NoClassDefFoundError: ...methods/SelectOne`（`asura-ddd-structure` 踩过）。要联表写 XML，见 `asura-mybatis-plus` 的 `UserMapper.xml` |
| `dynamic-datasource-spring-boot-starter` | 动态数据源是 `asura-mybatis-plus-druid-dynamic-datasource` 自己的事，不该成为全仓默认 |
| `mybatis-plus-boot-starter-test` | test 作用域本来就不传递给下游，放在聚合 POM 里只对聚合 POM 自己生效（而它没有测试） |

## 引用之后还要自己声明什么

聚合 POM 只管 MP 本身，下面这些按模块场景来：

- **数据库驱动**：示例用 H2（`runtime`），接 MySQL 用 `mysql-connector-j`（`runtime`）。
- **Web 层**：`asura-webmvc-deps`（和本模块并列引）。
- **参数校验**：`spring-boot-starter-validation`。
- **测试**：`spring-boot-starter-test`，需要切片测试时再加 `@MybatisTest` 相关依赖。

## 每个模块自己的配置（模板）

聚合 POM 不注入任何 bean，`MybatisPlusInterceptor` 和自动填充都由各模块自己声明。原因：分页方言 `DbType` 依库而异（H2 / MySQL / ShardingSphere），自动配置一旦硬编码就会把 H2 方言带给 MySQL 模块；而且多数模块已有自己的 `MybatisPlusConfig`，再叠加自动配置会出现两个 interceptor 重复加分页。

```java
@Configuration
@MapperScan("org.asura.<module>.infrastructure.persistence.mapper")   // 必须是当前包名
public class MybatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.H2));  // 按库改
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());
        interceptor.addInnerInterceptor(new BlockAttackInnerInterceptor());          // 拦无 WHERE 的 update/delete
        return interceptor;
    }

    @Bean
    public MetaObjectHandler metaObjectHandler() { ... }   // createdAt / updatedAt
}
```

几条经验：

- `@MapperScan` 写错包名不会报"扫描不到"，而是启动时 `NoSuchBeanDefinitionException: XxxMapper`——先查这个。
- `BlockAttackInnerInterceptor` 抛的异常会被 mybatis-spring 包成 `MyBatisSystemException`，断言要写 `hasRootCauseInstanceOf(MybatisPlusException.class)`，见 `asura-mybatis-plus` 的 `MapperGuardIT`。
- 手写 XML 不会被 `@TableLogic` 改写，逻辑删除条件要自己带。

## 当前使用方

`asura-mybatis-plus`（8107）、`asura-shardingsphere`、`asura-ai`、`asura-flaw`。后三个原本各自重复声明了 `mybatis-plus-extension` + `mybatis-plus-jsqlparser`，已删除，统一由本模块提供。