package org.asura.webflux.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class WebfluxPropertiesTest {

    @Test
    void appliesDocumentedDefaults() {
        WebfluxProperties properties = new WebfluxProperties(100, 8, 200, 10, 100);

        assertThat(properties.intervalMillis()).isEqualTo(100);
        assertThat(properties.bufferSize()).isEqualTo(8);
        assertThat(properties.downstreamTimeoutMillis()).isEqualTo(200);
        assertThat(properties.defaultMaxEvents()).isEqualTo(10);
        assertThat(properties.maxEventsLimit()).isEqualTo(100);
    }

    @Test
    void rejectsNonPositiveTimings() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new WebfluxProperties(0, 8, 200, 10, 100))
                .withMessageContaining("interval-millis");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new WebfluxProperties(100, 0, 200, 10, 100))
                .withMessageContaining("buffer-size");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new WebfluxProperties(100, 8, 0, 10, 100))
                .withMessageContaining("downstream-timeout-millis");
    }

    @Test
    void rejectsTimeoutBeyondOneHour() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new WebfluxProperties(100, 8, WebfluxProperties.MAX_TIMEOUT_MILLIS + 1, 10, 100))
                .withMessageContaining("downstream-timeout-millis");
        // 边界：正好一小时要通过
        assertThat(new WebfluxProperties(100, 8, WebfluxProperties.MAX_TIMEOUT_MILLIS, 10, 100)
                .downstreamTimeoutMillis()).isEqualTo(WebfluxProperties.MAX_TIMEOUT_MILLIS);
    }

    @Test
    void rejectsNonPositiveDefaultMaxEvents() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new WebfluxProperties(100, 8, 200, 0, 100))
                .withMessageContaining("max-events 配置不合法");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new WebfluxProperties(100, 8, 200, -1, 100))
                .withMessageContaining("max-events 配置不合法");
    }

    @Test
    void acceptsLimitEqualToDefault() {
        // 默认条数与上限相等是合法配置（"不传 max 就推满上限"）：写成 <= 会把它当成配错
        assertThat(new WebfluxProperties(100, 8, 200, 10, 10).maxEventsLimit()).isEqualTo(10);
    }

    @Test
    void rejectsLimitBelowDefault() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new WebfluxProperties(100, 8, 200, 50, 10))
                .withMessageContaining("max-events 配置不合法");
    }
}
