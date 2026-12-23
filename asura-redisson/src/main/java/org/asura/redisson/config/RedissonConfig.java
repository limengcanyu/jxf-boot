package org.asura.redisson.config;

import org.redisson.codec.JsonJackson3Codec;
import org.redisson.config.Config;
import org.redisson.spring.starter.RedissonAutoConfigurationCustomizer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 定制。
 *
 * <p>连接地址、密码、数据库号、超时仍由 {@code spring.data.redis.*} 决定（starter 会读取），
 * 这里只放 Redisson 特有的东西：编解码器与线程数。</p>
 *
 * <p>为什么换 codec：Redisson 默认用 Kryo，写进 Redis 的内容是二进制，出问题只能靠猜；
 * JSON 编解码可读、可用 {@code redis-cli} 核对，代价是序列化体积略大。</p>
 *
 * <p><b>用 Jackson 3 的 {@code JsonJackson3Codec}，和 Web 层同一套}（{@code tools.jackson}）。
 * 这里<b>不能传自己的 ObjectMapper</b>：{@code JsonJackson3Codec(ObjectMapper)} 只是把 mapper 存下来，
 * 不会启用 Redisson 需要的 default typing，而远程调用把参数放在 {@code Object[]} 里传输，
 * 没有类型信息时服务端反序列化成一堆 {@code LinkedHashMap}，方法一调用就炸
 * （实测：RemoteServiceIT 四条全红，服务端 {@code Can't process the remote service request}）。
 * 无参构造器自己 build 的 mapper 带了 typing 与 {@code UuidMixin}/{@code ThrowableMixIn}，才是这条链路的正确起点。
 * Jackson 3 把 {@code java.time} 内建进 databind，默认就把 {@code Instant} 写成 ISO-8601 字符串、
 * 默认忽略未知字段，所以"时间必须是可读字符串""跨版本多字段不炸"这两条契约依旧成立，不需要再装 {@code JavaTimeModule}。</p>
 *
 * <p>Redisson 4.8.0 同时提供 {@code JsonJacksonCodec}（Jackson 2）与 {@code JsonJackson3Codec}（Jackson 3），
 * 选后者之后本模块不再需要 {@code com.fasterxml.jackson} 的 databind/jsr310 依赖。
 * 注意别误用 {@code Jackson3Codec}：那个是 Redisson 新 JSON API（{@code JsonCodec}）体系的类，
 * 不实现 {@code Config#setCodec} 要求的 {@code org.redisson.client.codec.Codec}。</p>
 */
@Configuration
@EnableConfigurationProperties(AsuraLockProperties.class)
public class RedissonConfig {

    @Bean
    public RedissonAutoConfigurationCustomizer redissonCustomizer() {
        return config -> {
            config.setCodec(new JsonJackson3Codec());
            // 业务线程数（处理命令回调）与 Netty IO 线程数，按 CPU 核数适度放大
            config.setThreads(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));
            config.setNettyThreads(Math.max(4, Runtime.getRuntime().availableProcessors() * 2));
        };
    }
}