package org.asura.redisson.interfaces.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.exc.ValueInstantiationException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 契约里的 DTO 能不能被服务端那套 ObjectMapper 设置处理。
 *
 * <p>远程调用把参数当 JSON 走 Redis，中间没有 controller、没有参数绑定日志，
 * 序列化出问题时的表现是"客户端拿到 null 或一串数字，服务端什么也没打印"。所以这里逐条钉住：</p>
 *
 * <ol>
 *   <li>时间类型必须是 ISO-8601 字符串，往返后<b>相等</b>——服务端的
 *       {@code RedissonConfig} 用 Jackson 3 的 {@code Jackson3Codec}，
 *       而 Jackson 3 把 {@code java.time} 内建进了 databind，不再需要 {@code JavaTimeModule}；</li>
 *   <li>同一个 DTO 用裸 mapper（不做任何配置）也必须能往返——这是 Jackson 3 相对 Jackson 2 的变化，
 *       老经验"必须装 JavaTimeModule"在这条链路上已经不成立；</li>
 *   <li>多出来的字段不炸：跨版本升级时新服务端要能读旧客户端发的数据；</li>
 *   <li>非法入参从 JSON 反序列化时同样被拒——校验写在 record 的紧凑构造器里，两端跑的是同一份判断。</li>
 * </ol>
 */
class DtoJsonTest {

    /** 与服务端 {@code RedissonConfig#objectMapper()} 完全一致的设置。 */
    private static ObjectMapper serverLikeMapper() {
        return JsonMapper.builder()
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    @Test
    @DisplayName("HelloReply 往返相等，时间序列化成 ISO-8601 字符串而不是数字")
    void replyRoundTripsWithIsoInstant() {
        ObjectMapper mapper = serverLikeMapper();
        HelloReply source = new HelloReply("你好 asura", "instance-1", Instant.parse("2026-12-15T02:30:00Z"));

        String json = mapper.writeValueAsString(source);
        HelloReply restored = mapper.readValue(json, HelloReply.class);

        assertThat(json).contains("\"servedAt\":\"2026-12-15T02:30:00Z\"");
        assertThat(restored).isEqualTo(source);
        assertThat(restored.servedAt()).isEqualTo(Instant.parse("2026-12-15T02:30:00Z"));
    }

    @Test
    @DisplayName("裸 JsonMapper 就能处理 Instant：Jackson 3 内建 java.time，不再需要 JavaTimeModule")
    void bareMapperHandlesInstantOnJackson3() {
        HelloReply reply = new HelloReply("hi", "instance-1", Instant.parse("2026-12-15T02:30:00Z"));

        // Jackson 2 时代这里会抛 "Java 8 date/time type not supported by default"，
        // 于是每个用 codec 的地方都得记得装 JavaTimeModule；Jackson 3 把这块收进 databind，
        // 默认就是 ISO 字符串。保留这条测试是为了钉住"默认行为没被换回去"。
        String json = JsonMapper.builder().build().writeValueAsString(reply);

        assertThat(json).contains("\"servedAt\":\"2026-12-15T02:30:00Z\"");
    }

    @Test
    @DisplayName("HelloRequest 往返：name 已经 strip 过，再走一遍不会二次变化")
    void requestRoundTrips() {
        ObjectMapper mapper = serverLikeMapper();
        HelloRequest source = new HelloRequest("  asura  ", 3);

        HelloRequest restored = mapper.readValue(mapper.writeValueAsString(source), HelloRequest.class);

        assertThat(restored).isEqualTo(source);
        assertThat(restored.name()).isEqualTo("asura");
        assertThat(restored.repeat()).isEqualTo(3);
    }

    @Test
    @DisplayName("多出来的字段不炸：新服务端能读旧客户端发的报文")
    void unknownFieldsAreTolerated() {
        ObjectMapper mapper = serverLikeMapper();
        // 模拟"客户端还是老版本，多了/少了字段"
        String json = "{\"name\":\"asura\",\"repeat\":2,\"priority\":\"high\"}";

        HelloRequest request = mapper.readValue(json, HelloRequest.class);

        assertThat(request).isEqualTo(new HelloRequest("asura", 2));
    }

    @Test
    @DisplayName("非法入参从 JSON 反序列化时同样被拒：两端跑的是同一份校验")
    void validationAlsoRunsOnDeserialization() {
        ObjectMapper mapper = serverLikeMapper();
        // 服务端拿到的是 JSON，不会经过客户端的构造调用；如果校验只在调用方跑，
        // 一个手写报文就能把 repeat=100000 塞进来。
        String json = "{\"name\":\"   \",\"repeat\":100000}";

        assertThatThrownBy(() -> mapper.readValue(json, HelloRequest.class))
                .isInstanceOf(ValueInstantiationException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .rootCause()
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("泛型位置上的 DTO 也能往返：远程调用常把返回值塞进集合")
    void replyRoundTripsInsideGenerics() {
        ObjectMapper mapper = serverLikeMapper();
        var source = java.util.List.of(
                new HelloReply("a", "instance-1", Instant.parse("2026-12-15T02:30:00Z")),
                new HelloReply("b", "instance-2", Instant.parse("2026-12-15T03:00:00Z")));

        String json = mapper.writeValueAsString(source);
        var restored = mapper.readValue(json, new TypeReference<java.util.List<HelloReply>>() {
        });

        // 泛型擦除是这类 DTO 的经典坑：不传 TypeReference 会得到 List<LinkedHashMap>
        assertThat(restored).isEqualTo(source);
        assertThat(restored.get(0)).isInstanceOf(HelloReply.class);
    }

}