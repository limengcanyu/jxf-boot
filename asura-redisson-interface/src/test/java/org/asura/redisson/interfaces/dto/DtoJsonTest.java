package org.asura.redisson.interfaces.dto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.exc.InvalidDefinitionException;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
 *       {@code RedissonConfig} 装了 {@code JavaTimeModule} 且关了
 *       {@code WRITE_DATES_AS_TIMESTAMPS}，这里用同一套设置；</li>
 *   <li>裸 mapper 处理 {@link Instant} 会直接失败（见第 4 条），这正是"必须装模块"的理由；</li>
 *   <li>多出来的字段不炸：跨版本升级时新服务端要能读旧客户端发的数据；</li>
 *   <li>非法入参从 JSON 反序列化时同样被拒——校验写在 record 的紧凑构造器里，两端跑的是同一份判断。</li>
 * </ol>
 */
class DtoJsonTest {

    /** 与服务端 {@code RedissonConfig#objectMapper()} 完全一致的设置。 */
    private static ObjectMapper serverLikeMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @Test
    @DisplayName("HelloReply 往返相等，时间序列化成 ISO-8601 字符串而不是数字")
    void replyRoundTripsWithIsoInstant() throws Exception {
        ObjectMapper mapper = serverLikeMapper();
        HelloReply source = new HelloReply("你好 asura", "instance-1", Instant.parse("2026-12-15T02:30:00Z"));

        String json = mapper.writeValueAsString(source);
        HelloReply restored = mapper.readValue(json, HelloReply.class);

        assertThat(json).contains("\"servedAt\":\"2026-12-15T02:30:00Z\"");
        assertThat(restored).isEqualTo(source);
        assertThat(restored.servedAt()).isEqualTo(Instant.parse("2026-12-15T02:30:00Z"));
    }

    @Test
    @DisplayName("裸 ObjectMapper 处理 Instant 直接抛：这就是 RedissonConfig 必须装 JavaTimeModule 的理由")
    void bareMapperRejectsInstant() {
        HelloReply reply = new HelloReply("hi", "instance-1", Instant.now());

        // 早期版本这里会写成 1765763... 这样的浮点秒数，随后服务端反序列化失败；
        // 现在的 Jackson 更直接：序列化阶段就报"Java 8 date/time type not supported by default"。
        // 两种表现的共同点是——不装 JavaTimeModule，契约里的 Instant 就是坏的。
        assertThatThrownBy(() -> new ObjectMapper().writeValueAsString(reply))
                .isInstanceOf(InvalidDefinitionException.class)
                .hasMessageContaining("Java 8 date/time type")
                .hasMessageContaining("java.time.Instant");
    }

    @Test
    @DisplayName("HelloRequest 往返：name 已经 strip 过，再走一遍不会二次变化")
    void requestRoundTrips() throws Exception {
        ObjectMapper mapper = serverLikeMapper();
        HelloRequest source = new HelloRequest("  asura  ", 3);

        HelloRequest restored = mapper.readValue(mapper.writeValueAsString(source), HelloRequest.class);

        assertThat(restored).isEqualTo(source);
        assertThat(restored.name()).isEqualTo("asura");
        assertThat(restored.repeat()).isEqualTo(3);
    }

    @Test
    @DisplayName("多出来的字段不炸：新服务端能读旧客户端发的报文")
    void unknownFieldsAreTolerated() throws Exception {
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
    void replyRoundTripsInsideGenerics() throws Exception {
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