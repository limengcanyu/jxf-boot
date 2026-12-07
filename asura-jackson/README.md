# asura-jackson

Jackson 2 的**非 HTTP** 用法示例：消息体、缓存值、第三方 SDK 报文。

## 为什么单独说明

Spring Boot 4 起 HTTP 层默认使用 Jackson 3（`tools.jackson`），`@RestController` 的出入参不再由 `com.fasterxml.jackson.databind.ObjectMapper` 处理。
本模块的 `ObjectMapper` 是给应用代码显式注入用的，例如 MQ 序列化、Redis 缓存、签名校验；它不会影响接口的 JSON 行为。

HTTP 层的格式统一用 `spring.jackson.*` 配置（见 `application-dev.properties`）。如果 HTTP 也要用这里的规则，正确做法是实现 `JsonMapperBuilderCustomizer`，而不是往容器里放一个 Jackson 2 的 `ObjectMapper`。

## 覆盖内容

- 日期时间：`Date`、`LocalDateTime`、`LocalDate`、`LocalTime` 统一格式与 `Asia/Shanghai` 时区
- 未知字段：默认忽略，避免上游加字段导致反序列化失败
- 多态：`Notification` 按 `type` 字段还原为 `EmailNotification` / `SmsNotification`；序列化集合时必须 `writerFor(TypeReference)` 固定声明类型，否则 `type` 字段会丢
- 泛型：`ApiResult<T>` 必须用 `TypeReference` 反序列化，否则 `data` 会退化成 `LinkedHashMap`
- record 与全参构造：依赖 `ParameterNamesModule`

## 测试

- `JacksonConfigTest`：纯单元，毫秒级，覆盖格式、时区、未知字段、多态、泛型
- `JacksonWiringIT`：验证容器里的 Bean 确实带自定义配置，`mvn verify -Pintegration` 执行

## 运行

```bash
mvn -pl asura-jackson -am spring-boot:run
```
