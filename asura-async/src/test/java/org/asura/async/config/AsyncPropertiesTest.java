package org.asura.async.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置默认值。
 *
 * <p>record 的紧凑构造器是"配置项漏写时兜底"的唯一位置——这里给 null 兜底，
 * 不写的话 `async.pool` 缺一段就会在创建线程池时 NPE，报错点离配置十万八千里。
 */
class AsyncPropertiesTest {

    @Test
    @DisplayName("pool 与 downstream 都缺省时给可用的默认值")
    void nullSectionsFallBackToDefaults() {
        AsyncProperties properties = new AsyncProperties(null, null);

        assertThat(properties.pool().coreSize()).isEqualTo(4);
        assertThat(properties.pool().maxSize()).isEqualTo(8);
        assertThat(properties.pool().queueCapacity()).isEqualTo(100);
        assertThat(properties.pool().threadNamePrefix()).isEqualTo("asura-async-");
        assertThat(properties.pool().keepAlive()).isEqualTo(Duration.ofSeconds(60));

        assertThat(properties.downstream().customerDelay()).isEqualTo(Duration.ofMillis(60));
        assertThat(properties.downstream().stockDelay()).isEqualTo(Duration.ofMillis(90));
        assertThat(properties.downstream().shippingDelay()).isEqualTo(Duration.ofMillis(120));
        assertThat(properties.downstream().shippingTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("配了值就原样保留，不被默认值覆盖")
    void explicitValuesAreKept() {
        AsyncProperties.Pool pool = new AsyncProperties.Pool(1, 2, 3, "t-", Duration.ofSeconds(1));
        AsyncProperties.Downstream downstream = new AsyncProperties.Downstream(
                Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ofMillis(10));

        AsyncProperties properties = new AsyncProperties(pool, downstream);

        assertThat(properties.pool()).isSameAs(pool);
        assertThat(properties.downstream()).isSameAs(downstream);
    }
}
